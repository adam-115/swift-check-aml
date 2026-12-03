package com.swiftcheck.aml.plugins.depep.ob.nw;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import com.swiftcheck.aml.sdk.FtmEntity;

/**
 * Pages officielles de villes du Land Nordrhein-Westfalen archivées le 03/12/2026 (allégées des scripts et styles) :
 * src/test/resources/pages, lues sans réseau. {@code rules.json} est le paramètre {@code rules} du parser (règles
 * communes). Le test live ({@code -Dlive=true}) relit les mêmes pages sur les sites des villes.
 */
class DePepObNwParserTest {

    static final Path PAGES = Path.of("src/test/resources/pages");

    /** Maire attendu, dans l'ordre de pages.json : nom, fonction, organe (« Ville (Land) »), level. */
    static final String[][] EXPECTED = {
        {"Michael Ziemons", "Oberbürgermeister", "Aachen (Nordrhein-Westfalen)", "3"},
        {"Sören Link", "Oberbürgermeister", "Duisburg (Nordrhein-Westfalen)", "2"},
        {"Marc Herter", "Oberbürgermeister", "Hamm (Nordrhein-Westfalen)", "2"},
        {"Felix Heinrichs", "Oberbürgermeister", "Mönchengladbach (Nordrhein-Westfalen)", "2"}
    };

    private static MayorPepParser.Result run() throws Exception {
        return MayorPepTestSupport.run(new DePepObNwParser(), PAGES);
    }

    @Test
    void printAll() throws Exception {
        MayorPepParser.Result r = run();
        System.out.println(r.message());
        if (Boolean.getBoolean("print")) {
            MayorPepTestSupport.persons(r).forEach(p -> System.out.println(MayorPepTestSupport.describe(p)));
        }
    }

    @Test
    void eachPageGivesItsMayorWithPositionClassAndLevel() throws Exception {
        MayorPepParser.Result r = run();
        assertEquals(EXPECTED.length, r.persons(), r.message());
        for (String[] e : EXPECTED) {
            FtmEntity p = MayorPepTestSupport.person(r, e[0]);
            assertNotNull(p, e[0] + " absent : " + r.message());
            assertEquals(Set.of(e[1] + " von " + e[2]), p.getValues("position"), e[0]);
            assertTrue(p.getValues("notes").contains("pep_class: B"), e[0]);
            assertTrue(p.getValues("notes").contains("pep_level: " + e[3]), e[0]);
            assertEquals(Set.of("de"), p.getValues("country"), e[0]);
        }
    }

    @Test
    void everyPersonHasEvidenceAndNoTitleInTheName() throws Exception {
        for (FtmEntity p : MayorPepTestSupport.persons(run())) {
            String who = String.join("", p.getValues("name"));
            assertTrue(p.getValues("notes").stream()
                    .anyMatch(x -> x.matches("source: https?://\\S+ ; extracted_at: \\S+Z ; sha256: [0-9a-f]{64}")), who);
            assertFalse(who.matches("(?i)^(dr|prof|herr|frau)\\.? .*"), who);
        }
    }

    @Test
    void aBrokenPageIsReportedAndTheOthersAreStillRead() throws Exception {
        List<PageSpec> specs = MayorPepTestSupport.specs(PAGES);
        MayorPepParser.Fetcher offline = MayorPepParser.offline(PAGES, specs);
        String first = specs.get(0).fetchUrl();
        MayorPepParser.Result r;
        try {
            r = new DePepObNwParser().convert(specs, url -> {
                if (url.equals(first)) {
                    throw new java.io.IOException("HTTP 503");
                }
                return offline.get(url);
            }, Files.createTempDirectory("obpep"), 0);
        } catch (IllegalStateException e) {
            // seule page avec un maire en erreur : l'exécution échoue, la publication précédente est gardée
            assertTrue(e.getMessage().contains("SOURCE_BROKEN " + first) && e.getMessage().contains("HTTP 503"), e.getMessage());
            return;
        }
        assertTrue(r.broken().stream().anyMatch(b -> b.startsWith("SOURCE_BROKEN " + first) && b.contains("HTTP 503")),
                r.message());
        assertEquals(EXPECTED.length - 1, r.persons(), r.message());
    }

    @Test
    @EnabledIfSystemProperty(named = "live", matches = "true")
    void live() throws Exception {
        MayorPepParser.Result r = new DePepObNwParser().convert(MayorPepTestSupport.specs(PAGES),
                MayorPepParser.http(MayorPepParser.DEFAULT_USER_AGENT), Files.createTempDirectory("obpep-live"), 2000);
        System.out.println(r.message());
        assertTrue(r.persons() > 0, r.message());
    }

    // --- Choix du maire sur sa page ------------------------------------------------------------------------------

    @Test
    void formerMayorsAreSkippedAndTheMayorInOfficeComesFirst() {
        String page = "Dr. jur. Michael Kern (CSU)\nOberbürgermeister der Stadt seit 1. März 2025\n"
                + "2020 - 2025\nDr. Christian Scharpf, Oberbürgermeister\n2014 - 2020\n"
                + "1972 - 1978\nPeter Schnell, Oberbürgermeister\n1978 - 1984\nPeter Schnell, Oberbürgermeister";
        List<Member> found = List.of(member("Peter Schnell"), member("Dr. Christian Scharpf"), member("Dr. jur. Michael Kern"));
        assertEquals("Dr. jur. Michael Kern", DePepObNwParser.Mayors.best(found, page).get(0).name());
    }

    @Test
    void wordsOfThePageAreNotNamesButSurnamesLikeGrosseAre() {
        assertFalse(DePepObNwParser.Mayors.isName("Vier Jahre"));
        assertFalse(DePepObNwParser.Mayors.isName("Bürgeramt Verwaltung"));
        assertTrue(DePepObNwParser.Mayors.isName("Prof. Dr. Holm Große"));
        assertTrue(DePepObNwParser.Mayors.isName("Alexander Mittag"));
    }

    @Test
    void namesWrittenSurnameFirstAreReordered() {
        assertEquals("Jürgen Sorré", Rules.surnameFirst("Sorré Jürgen"));
    }

    private static Member member(String name) {
        return new Member(name, "Oberbürgermeister", null, null, null, null);
    }
}
