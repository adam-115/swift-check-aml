package com.swiftcheck.aml.plugins.intpep.ccnr;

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
 * L'accueil et la page du Secrétariat sont des hubs ; les juges sont lus sur la page de la Chambre des appels, le
 * comité de direction dans le PDF « Composition du Secrétariat » (21/05/2026). Le test live ({@code -Dlive=true})
 * relit les mêmes pages sur le site.
 */
class IntPepCcnrParserTest {

    static final Path PAGES = Path.of("src/test/resources/pages");

    private static IntlPepParser.Result run() throws Exception {
        return IntlPepTestSupport.run(new IntPepCcnrParser(), PAGES);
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
            r = new IntPepCcnrParser().convert(specs, url -> {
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
        IntlPepParser.Result r = new IntPepCcnrParser().convert(specs, IntlPepParser.http(IntlPepParser.DEFAULT_USER_AGENT),
                Files.createTempDirectory("intpep-live"), 2000);
        System.out.println(r.message());
        assertTrue(r.persons() > 0, r.message());
    }

    // --- Contenu propre au site ---------------------------------------------------------------------------------

    private static Set<String> positionsOf(IntlPepParser.Result r, String name) {
        return person(r, name).getValues("position");
    }

    private static String level(IntlPepParser.Result r, String name) {
        return person(r, name).getValues("notes").stream().filter(n -> n.startsWith("pep_level: ")).findFirst()
                .orElseThrow();
    }

    @Test
    void fourteenPersonsAreReadOnTheChamberOfAppealPageAndTheSecretariatPdf() throws Exception {
        IntlPepParser.Result r = run();
        assertEquals(14, r.persons(), r.message());
        assertTrue(r.broken().isEmpty(), r.message());
    }

    @Test
    void theChamberOfAppealHasFiveJudgesFiveAlternatesAndARegistrar() throws Exception {
        IntlPepParser.Result r = run();
        assertEquals(Set.of("President – Chamber of Appeal"), positionsOf(r, "Wolfgang BALL"));
        assertEquals(Set.of("Vice-President – Chamber of Appeal"), positionsOf(r, "Jean-Marie WOEHRLING"));
        for (String judge : List.of("Paul DE BAETS", "Bart J. LENSELINK", "Marie-Louise STAMM")) {
            assertEquals(Set.of("Judge – Chamber of Appeal"), positionsOf(r, judge), judge);
        }
        // Willem P. SPRENGER n'a pas de lien « cv » : la règle ne l'exige pas
        for (String alternate : List.of("Alfred Adelbert GÖBEL", "Björn BULLYNCK", "Dominique VONAU",
                "Willem P. SPRENGER", "Bruno LÖTSCHER-STEIGER")) {
            assertEquals(Set.of("Alternate Judge – Chamber of Appeal"), positionsOf(r, alternate), alternate);
        }
        assertEquals(Set.of("Registrar – Chamber of Appeal"), positionsOf(r, "Bente BRAAT"));
        assertTrue(person(r, "Wolfgang BALL").getValues("notes").contains("pep_class: J"));
    }

    @Test
    void theSecretariatManagementIsReadFromThePdf() throws Exception {
        IntlPepParser.Result r = run();
        assertEquals(Set.of("Secretary General – Secretariat"), positionsOf(r, "Hester DUURSEMA"));
        assertEquals("pep_level: 1", level(r, "Hester DUURSEMA"));
        assertEquals(Set.of("Deputy Secretary General – Secretariat"), positionsOf(r, "Jörg RUSCHE"));
        assertEquals(Set.of("Chief Engineer – Secretariat"), positionsOf(r, "Raphaël WISSELMANN"));
        assertEquals("pep_level: 2", level(r, "Raphaël WISSELMANN"));
        assertTrue(person(r, "Hester DUURSEMA").getValues("notes").contains("pep_class: H"));
        assertEquals("Hester", one(person(r, "Hester DUURSEMA"), "firstName"));
        assertEquals("DUURSEMA", one(person(r, "Hester DUURSEMA"), "lastName"));
    }

    @Test
    void secretariatStaffBelowTheManagementCommitteeIsNotRead() throws Exception {
        // administrateurs, chargés de mission, traducteurs : pas des fonctions PEP
        IntlPepParser.Result r = run();
        for (String staff : List.of("Caroline LERIS", "Laure ROUX", "Gérard GUTH")) {
            assertNull(IntlPepTestSupport.person(r, staff), staff);
        }
    }

    private static String one(FtmEntity e, String prop) {
        Set<String> v = e.getValues(prop);
        return v.isEmpty() ? null : v.iterator().next();
    }

}
