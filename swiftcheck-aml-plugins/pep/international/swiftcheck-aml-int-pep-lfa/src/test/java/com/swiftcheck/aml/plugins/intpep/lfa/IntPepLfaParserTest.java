package com.swiftcheck.aml.plugins.intpep.lfa;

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
 * Pages réelles archivées le 30/11/2026 (allégées des scripts et styles ; pages écrites en JavaScript enregistrées
 * après rendu par le service navigateur) : src/test/resources/pages, lues sans réseau. Le test live
 * ({@code -Dlive=true}) relit les mêmes pages sur le site.
 */
class IntPepLfaParserTest {

    static final Path PAGES = Path.of("src/test/resources/pages");

    private static IntlPepParser.Result run() throws Exception {
        return IntlPepTestSupport.run(new IntPepLfaParser(), PAGES);
    }

    private static String positions(IntlPepParser.Result r, String name) {
        FtmEntity p = IntlPepTestSupport.person(r, name);
        assertNotNull(p, name + " absent");
        return String.join(" ; ", p.getValues("position"));
    }

    @Test
    void readsTheMembersOfTheBodies() throws Exception {
        IntlPepParser.Result r = run();
        assertEquals(5, r.persons(), r.message());
        assertEquals(0, r.broken().size(), r.message());
    }

    @Test
    void everyPersonHasClassLevelAndEvidenceAndNoTitleInTheName() throws Exception {
        for (FtmEntity p : IntlPepTestSupport.persons(run())) {
            Set<String> n = p.getValues("notes");
            String who = String.join("", p.getValues("name"));
            assertTrue(n.stream().anyMatch(x -> x.startsWith("pep_class: ")), who);
            assertTrue(n.stream().anyMatch(x -> x.matches("pep_level: [1-4]")), who);
            assertTrue(n.stream().anyMatch(x -> x.matches("source: https?://\\S+ ; extracted_at: \\S+Z ; sha256: [0-9a-f]{64}")), who);
            assertFalse(who.matches("(?i)^(dr|prof|herr|frau)\\.? .*"), who);
        }
    }

    @Test
    void specificMembers() throws Exception {
        IntlPepParser.Result r = run();
        assertTrue(positions(r, "Bernhard Schwab").contains("Chairman of the Management Board – Board of Management (Vorstand)"), positions(r, "Bernhard Schwab"));
        assertTrue(positions(r, "Thomas Langer").contains("Member of the Management Board – Board of Management (Vorstand)"), positions(r, "Thomas Langer"));
        assertTrue(positions(r, "Michael Dandorfer").contains("Member – Board of Directors (Verwaltungsrat)"), positions(r, "Michael Dandorfer"));
    }

    @Test
    @EnabledIfSystemProperty(named = "live", matches = "true")
    void live() throws Exception {
        List<PageSpec> specs = PageSpec.parse(Files.readString(PAGES.resolve("pages.json"), StandardCharsets.UTF_8));
        IntlPepParser.Result r = new IntPepLfaParser().convert(specs, IntlPepParser.http(IntlPepParser.DEFAULT_USER_AGENT),
                Files.createTempDirectory("intpep-live"), 300);
        System.out.println(r.message());
        assertTrue(r.persons() > 0, r.message());
    }
}
