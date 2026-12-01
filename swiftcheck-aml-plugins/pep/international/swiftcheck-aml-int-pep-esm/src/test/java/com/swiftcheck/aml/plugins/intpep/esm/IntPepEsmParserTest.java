package com.swiftcheck.aml.plugins.intpep.esm;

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
class IntPepEsmParserTest {

    static final Path PAGES = Path.of("src/test/resources/pages");

    private static IntlPepParser.Result run() throws Exception {
        return IntlPepTestSupport.run(new IntPepEsmParser(), PAGES);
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
        // 48 membres des trois conseils + direction de l'organigramme et ancien directeur général (Story 14)
        assertEquals(68, r.persons(), r.message());
        assertTrue(r.broken().isEmpty(), r.message());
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
        assertTrue(notes(r, "Lars Klingbeil").contains("pep_level: 1"));
        assertEquals(Set.of("de"), IntlPepTestSupport.person(r, "Lars Klingbeil").getValues("country"));
        assertEquals("Chairperson – Board of Governors", positions(r, "Kyriakos Pierrakakis"));
        assertTrue(positions(r, "Pierre Gramegna").contains("Managing Director – Board of Directors"));
        assertTrue(notes(r, "Pierre Gramegna").contains("pep_level: 1"));
        assertTrue(positions(r, "Klaus Regling").contains("Former Managing Director (2012 - 2022)"));
        assertTrue(positions(r, "Christophe Frankel").contains("Deputy Managing Director / Chief Risk Officer – Management"));
        assertTrue(notes(r, "Jeanette Schwamberger").contains("pep_level: 2"));
        assertEquals("Vice-Chairperson – Board of Auditors", positions(r, "Helmut Berger"));
    }

    @Test
    void theOnlyPageDownStopsTheRunSoThePreviousPublicationIsKept() throws Exception {
        List<PageSpec> specs = PageSpec.parse(Files.readString(PAGES.resolve("pages.json"), StandardCharsets.UTF_8));
        IllegalStateException e = org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> new IntPepEsmParser().convert(specs, url -> {
                    throw new java.io.IOException("HTTP 503");
                }, Files.createTempDirectory("intpep"), 0));
        assertTrue(e.getMessage().contains("SOURCE_BROKEN") && e.getMessage().contains("HTTP 503"), e.getMessage());
    }

    @Test
    @EnabledIfSystemProperty(named = "live", matches = "true")
    void live() throws Exception {
        List<PageSpec> specs = PageSpec.parse(Files.readString(PAGES.resolve("pages.json"), StandardCharsets.UTF_8));
        IntlPepParser.Result r = new IntPepEsmParser().convert(specs, IntlPepParser.http(IntlPepParser.DEFAULT_USER_AGENT),
                Files.createTempDirectory("intpep-live"), 300);
        System.out.println(r.message());
        assertTrue(r.persons() > 0, r.message());
    }
}
