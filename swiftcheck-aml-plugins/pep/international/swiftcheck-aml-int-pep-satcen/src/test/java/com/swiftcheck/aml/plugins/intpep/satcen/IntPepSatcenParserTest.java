package com.swiftcheck.aml.plugins.intpep.satcen;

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
 * Pages réelles archivées le 01/12/2026 (allégées des scripts et styles) : src/test/resources/pages, lues sans réseau.
 * Le test live ({@code -Dlive=true}) relit les mêmes pages sur le site.
 */
class IntPepSatcenParserTest {

    static final Path PAGES = Path.of("src/test/resources/pages");

    private static IntlPepParser.Result run() throws Exception {
        return IntlPepTestSupport.run(new IntPepSatcenParser(), PAGES);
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
            r = new IntPepSatcenParser().convert(specs, url -> {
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
        IntlPepParser.Result r = new IntPepSatcenParser().convert(specs, IntlPepParser.http(IntlPepParser.DEFAULT_USER_AGENT),
                Files.createTempDirectory("intpep-live"), 2000);
        System.out.println(r.message());
        assertTrue(r.persons() > 0, r.message());
    }

    // --- Contenu propre au site ---------------------------------------------------------------------------------

    @Test
    void theDirectorIsReadFromTheJsonArticleWithoutHisRankAndWithHisStartDate() throws Exception {
        IntlPepParser.Result r = run();
        assertEquals(2, r.persons(), r.message());
        FtmEntity director = person(r, "Louis Tillier");
        assertEquals("Director of the European Union Satellite Centre", positions(r, "Louis Tillier"));
        assertTrue(director.getValues("notes").contains("pep_level: 2"));
        List<FtmEntity> occ = occupancies(r, director);
        assertEquals(1, occ.size());
        assertEquals(Set.of("2024-06-01"), occ.get(0).getValues("startDate"));
        assertTrue(occ.get(0).getValues("endDate").isEmpty());
    }

    @Test
    void theDeputyDirectorIsReadWithoutTheAbbreviatedRank() throws Exception {
        IntlPepParser.Result r = run();
        FtmEntity deputy = person(r, "Jorge Farré Basurte");
        assertEquals("Deputy Director of the European Union Satellite Centre", positions(r, "Jorge Farré Basurte"));
        assertTrue(deputy.getValues("notes").contains("pep_level: 3"));
        assertEquals(Set.of("2024-10-01"), occupancies(r, deputy).get(0).getValues("startDate"));
    }

    @Test
    void monthFirstDatesAreRewrittenDayFirst() {
        assertEquals("since 1 June 2024.", IntPepSatcenParser.dayFirst("since June 1<sup>st</sup> 2024."));
        assertEquals("on 15 March 2025", IntPepSatcenParser.dayFirst("on March 15, 2025"));
    }

}
