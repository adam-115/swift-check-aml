package com.swiftcheck.aml.plugins.intpep.eib;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
 * Pages réelles archivées le 29/11/2026 (allégées des scripts et styles) : src/test/resources/pages, lues sans réseau.
 * Le test live ({@code -Dlive=true}) relit les mêmes pages sur le site.
 */
class IntPepEibParserTest {

    static final Path PAGES = Path.of("src/test/resources/pages");

    private static IntlPepParser.Result run() throws Exception {
        return IntlPepTestSupport.run(new IntPepEibParser(), PAGES);
    }

    private static Set<String> notes(IntlPepParser.Result r, String name) {
        FtmEntity p = IntlPepTestSupport.person(r, name);
        assertNotNull(p, name + " absent");
        return p.getValues("notes");
    }

    private static String positions(IntlPepParser.Result r, String name) {
        return String.join(" ; ", IntlPepTestSupport.person(r, name).getValues("position"));
    }

    @Test
    void readsEveryMemberWithoutBrokenPage() throws Exception {
        IntlPepParser.Result r = run();
        assertEquals(107, r.persons(), r.message());
        // Les 3 URL du référentiel à double domaine (control-evaluation/www.eib.org/…) répondent 404 : SOURCE_BROKEN.
        assertEquals(3, r.broken().size(), r.message());
        assertTrue(r.broken().stream().allMatch(b -> b.startsWith("SOURCE_BROKEN ") && b.contains("control-evaluation/www.eib.org")),
                r.message());
    }

    @Test
    void everyPersonHasClassLevelAndEvidenceAndNoTitleInTheName() throws Exception {
        for (FtmEntity p : IntlPepTestSupport.persons(run())) {
            Set<String> n = p.getValues("notes");
            String who = String.join("", p.getValues("name"));
            assertTrue(n.stream().anyMatch(x -> x.startsWith("pep_class: ")), who);
            assertTrue(n.stream().anyMatch(x -> x.matches("pep_level: [1-4]")), who);
            assertTrue(n.stream().anyMatch(x -> x.matches("source: https?://\\S+ ; extracted_at: \\S+Z ; sha256: [0-9a-f]{64}")), who);
            assertFalse(who.matches("(?i)^(dr|prof|mr|ms|mrs)\\.? .*"), who);
            assertFalse(p.getValues("position").isEmpty(), who);
        }
    }

    @Test
    void specificMembers() throws Exception {
        IntlPepParser.Result r = run();
        assertTrue(notes(r, "Jakob ENGEL-SCHMIDT").contains("pep_level: 1"));
        assertEquals("Président du Conseil des gouverneurs – Board of Governors", positions(r, "Jakob ENGEL-SCHMIDT"));
        assertEquals(Set.of("de"), IntlPepTestSupport.person(r, "Lars KLINGBEIL").getValues("country"));
        assertEquals(Set.of("KLINGBEIL"), IntlPepTestSupport.person(r, "Lars KLINGBEIL").getValues("lastName"));
        assertEquals("Présidente – Management Committee", positions(r, "Nadia Calviño"));
        assertTrue(notes(r, "Nadia Calviño").contains("pep_level: 2"));
        assertEquals("Présidente – Audit Committee", positions(r, "Tereza ROGIĆ LUGARIĆ"));
        assertEquals("Secretary General, General Secretariat", positions(r, "Barbara BALKE"));
        assertTrue(notes(r, "Barbara BALKE").contains("pep_level: 3"));
        assertEquals("Ombudsperson, Office of the Ombudsperson", positions(r, "Bálint BALASSA"));
    }

    @Test
    void aBrokenPageIsReportedAndTheOthersAreStillRead() throws Exception {
        List<PageSpec> specs = PageSpec.parse(Files.readString(PAGES.resolve("pages.json"), StandardCharsets.UTF_8));
        IntlPepParser.Fetcher offline = IntlPepParser.offline(PAGES, specs);
        String first = specs.stream().filter(s -> !s.hub()).findFirst().orElseThrow().fetchUrl();
        IntlPepParser.Result r = new IntPepEibParser().convert(specs, url -> {
            if (url.equals(first)) {
                throw new java.io.IOException("HTTP 503");
            }
            return offline.get(url);
        }, Files.createTempDirectory("intpep"), 0);
        assertTrue(r.broken().stream().anyMatch(b -> b.startsWith("SOURCE_BROKEN " + first) && b.contains("HTTP 503")),
                r.message());
        assertTrue(r.persons() > 0);
    }

    @Test
    @EnabledIfSystemProperty(named = "live", matches = "true")
    void live() throws Exception {
        List<PageSpec> specs = PageSpec.parse(Files.readString(PAGES.resolve("pages.json"), StandardCharsets.UTF_8));
        IntlPepParser.Result r = new IntPepEibParser().convert(specs, IntlPepParser.http(IntlPepParser.DEFAULT_USER_AGENT),
                Files.createTempDirectory("intpep-live"), 300);
        System.out.println(r.message());
        assertTrue(r.persons() > 0, r.message());
    }
}
