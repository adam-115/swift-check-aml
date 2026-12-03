package com.swiftcheck.aml.plugins.intpep.caricom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import com.swiftcheck.aml.sdk.FtmEntity;

/**
 * Pages réelles archivées le 03/12/2026 (allégées des scripts et styles) : src/test/resources/pages, lues sans réseau.
 * Le site du CCAT n'a pas de page de composition : l'accueil et « About us » sont des hubs, les noms sont lus dans
 * trois communiqués (lancement de 2020, présidence de 2022, webinaire d'avril 2026). Le test live
 * ({@code -Dlive=true}) relit les mêmes pages sur le site.
 */
class IntPepCaricomParserTest {

    static final Path PAGES = Path.of("src/test/resources/pages");

    private static IntlPepParser.Result run() throws Exception {
        return IntlPepTestSupport.run(new IntPepCaricomParser(), PAGES);
    }

    private static FtmEntity person(IntlPepParser.Result r, String name) {
        FtmEntity p = IntlPepTestSupport.person(r, name);
        assertNotNull(p, name + " absent : " + r.message());
        return p;
    }

    private static String positions(IntlPepParser.Result r, String name) {
        return String.join(" ; ", person(r, name).getValues("position"));
    }

    private static List<FtmEntity> occupancies(IntlPepParser.Result r, FtmEntity holder) {
        return r.dataset().entities().stream().filter(e -> "Occupancy".equals(e.getSchema()))
                .filter(e -> e.getValues("holder").contains(holder.getId())).toList();
    }

    @Test
    void printAll() throws Exception {
        IntlPepParser.Result r = run();
        System.out.println(r.message());
        if (Boolean.getBoolean("print")) {
            IntlPepTestSupport.persons(r).forEach(p -> System.out.println(IntlPepTestSupport.describe(p)));
        }
    }

    @Test
    void everyPersonHasClassLevelAndEvidenceAndNoTitleInTheName() throws Exception {
        for (FtmEntity p : IntlPepTestSupport.persons(run())) {
            Set<String> n = p.getValues("notes");
            String who = String.join("", p.getValues("name"));
            assertTrue(n.stream().anyMatch(x -> x.startsWith("pep_class: ")), who);
            assertTrue(n.stream().anyMatch(x -> x.matches("pep_level: [1-4]")), who);
            assertTrue(n.stream().anyMatch(x -> x.matches("source: https?://\\S+ ; extracted_at: \\S+Z ; sha256: [0-9a-f]{64}")), who);
            assertFalse(who.matches("(?i)^(dr|prof|mr|ms|mrs|mme|sir|judge|justice|hon|h\\.e)\\.? .*"), who);
            assertFalse(p.getValues("position").isEmpty(), who);
        }
    }

    @Test
    void aBrokenPageIsReportedAndTheOthersAreStillRead() throws Exception {
        List<PageSpec> specs = PageSpec.parse(Files.readString(PAGES.resolve("pages.json"), StandardCharsets.UTF_8));
        IntlPepParser.Fetcher offline = IntlPepParser.offline(PAGES, specs);
        String first = specs.stream().filter(s -> !s.hub()).findFirst().orElseThrow().fetchUrl();
        IntlPepParser.Result r;
        try {
            r = new IntPepCaricomParser().convert(specs, url -> {
                if (url.equals(first)) {
                    throw new java.io.IOException("HTTP 503");
                }
                return offline.get(url);
            }, Files.createTempDirectory("intpep"), 0);
        } catch (IllegalStateException e) {
            // seule page avec des personnes en erreur : l'exécution échoue, la publication précédente est gardée
            assertTrue(e.getMessage().contains("SOURCE_BROKEN " + first) && e.getMessage().contains("HTTP 503"), e.getMessage());
            return;
        }
        assertTrue(r.broken().stream().anyMatch(b -> b.startsWith("SOURCE_BROKEN " + first) && b.contains("HTTP 503")),
                r.message());
    }

    @Test
    @EnabledIfSystemProperty(named = "live", matches = "true")
    void live() throws Exception {
        List<PageSpec> specs = PageSpec.parse(Files.readString(PAGES.resolve("pages.json"), StandardCharsets.UTF_8));
        IntlPepParser.Result r = new IntPepCaricomParser().convert(specs, IntlPepParser.http(IntlPepParser.DEFAULT_USER_AGENT),
                Files.createTempDirectory("intpep-live"), 2000);
        System.out.println(r.message());
        assertTrue(r.persons() > 0, r.message());
    }

    // --- Contenu propre au site ---------------------------------------------------------------------------------

    private static final String TRIBUNAL = "Caribbean Community Administrative Tribunal";

    private static String one(FtmEntity e, String prop) {
        Set<String> v = e.getValues(prop);
        return v.isEmpty() ? null : v.iterator().next();
    }

    /** Mandat d'une personne dont la fonction commence par {@code label} et qui a le statut donné. */
    private static FtmEntity occupancy(IntlPepParser.Result r, String name, String status, String start) {
        return occupancies(r, person(r, name)).stream()
                .filter(o -> status.equals(one(o, "status")))
                .filter(o -> start == null ? o.getValues("startDate").isEmpty() : start.equals(one(o, "startDate")))
                .findFirst().orElseThrow(() -> new AssertionError(name + " : aucun mandat " + status + " " + start
                        + " dans " + occupancies(r, person(r, name))));
    }

    @Test
    void sixPersonsAreReadFromTheThreePressReleases() throws Exception {
        IntlPepParser.Result r = run();
        assertEquals(6, r.persons(), r.message());
        assertTrue(r.broken().isEmpty(), r.message());
    }

    @Test
    void judgesAndRegistrarNamedIn2026AreCurrent() throws Exception {
        IntlPepParser.Result r = run();
        assertNotNull(occupancy(r, "Westmin James", "current", null));
        assertNotNull(occupancy(r, "Dancia Penn", "current", null));
        assertEquals(Set.of("Registrar – " + TRIBUNAL), person(r, "Noel Inniss").getValues("position"));
        assertEquals("current", one(occupancy(r, "Noel Inniss", "current", null), "status"));
        // titres isolés du nom (« Justice », « Madam », « Mr. »)
        assertEquals("Justice", one(person(r, "Westmin James"), "title"));
        assertEquals("Madam", one(person(r, "Dancia Penn"), "title"));
        assertNull(IntlPepTestSupport.person(r, "Madam Dancia Penn"));
    }

    @Test
    void theFirstFiveMembersHaveTheirFourYearTermFrom2020() throws Exception {
        IntlPepParser.Result r = run();
        for (String name : List.of("Patterson Cheltenham", "Lisa M Shoman", "Westmin James", "Dancia Penn",
                "J. Emile Ferdinand")) {
            FtmEntity o = occupancy(r, name, "ended", "2020-02-17");
            assertEquals("2024-02-17", one(o, "endDate"), name);
        }
    }

    @Test
    void theTwoPresidentsHaveTheirTwoYearTerms() throws Exception {
        IntlPepParser.Result r = run();
        FtmEntity cheltenham = occupancy(r, "Patterson Cheltenham", "ended", "2020-04-20");
        assertEquals("2022-04-20", one(cheltenham, "endDate"));
        assertEquals(Set.of("bb"), person(r, "Patterson Cheltenham").getValues("country"));
        assertEquals("Sir", one(person(r, "Patterson Cheltenham"), "title"));

        FtmEntity shoman = occupancy(r, "Lisa M Shoman", "ended", "2022-04-20");
        assertEquals("2024-04-20", one(shoman, "endDate"));
        assertEquals(Set.of("bz"), person(r, "Lisa M Shoman").getValues("country"));
        assertTrue(person(r, "Lisa M Shoman").getValues("position").stream()
                .anyMatch(p -> p.startsWith("President – " + TRIBUNAL)));
    }

    @Test
    void thePresidentOfTheCaribbeanCourtOfJusticeIsNotReadAsAMember() throws Exception {
        // le communiqué de 2020 cite aussi le Président de la CCJ, qui fait prêter serment : hors section
        assertNull(IntlPepTestSupport.person(run(), "Adrian Saunders"));
    }

}
