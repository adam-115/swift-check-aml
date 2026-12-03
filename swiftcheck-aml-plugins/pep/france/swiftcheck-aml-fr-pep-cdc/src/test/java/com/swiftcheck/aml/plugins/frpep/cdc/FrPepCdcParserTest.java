package com.swiftcheck.aml.plugins.frpep.cdc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.swiftcheck.aml.sdk.FtmEntity;

/**
 * Pages officielles de caissedesdepots.fr archivées le 03/12/2026 : Commission de surveillance (page-01.html, 16
 * membres dont le président) et comité exécutif (page-02.html : directeur général, directrice générale déléguée et
 * 11 autres membres, non repris).
 */
class FrPepCdcParserTest {

    private static final Path PAGES = Path.of("src/test/resources/pages");
    private static final List<String> URLS = FrPepCdcParser.pages(Map.of());

    @Test
    void readsTheSupervisoryCommissionAndTheGeneralManagement(@TempDir Path raw) throws Exception {
        FrPepCdcParser.Result r = new FrPepCdcParser().convert(URLS, FrPepCdcParser.offline(PAGES, URLS), raw, 0);

        assertEquals(18, r.persons(), r.message());
        assertTrue(r.broken().isEmpty(), r.message());
        assertEquals(Set.of("Président de la Commission de surveillance – Caisse des Dépôts"),
                person(r, "Jean-René Cazeneuve").getValues("position"));
        assertEquals(Set.of("Directeur général – Caisse des Dépôts"), person(r, "Olivier Sichel").getValues("position"));
        assertEquals(Set.of("Directrice générale déléguée – Caisse des Dépôts"),
                person(r, "Catherine Mayenobe").getValues("position"));
        assertEquals("Membre de la Commission de surveillance – Caisse des Dépôts",
                person(r, "Marc Le Fur").getValues("position").iterator().next());
        assertEquals(Set.of("Marc"), person(r, "Marc Le Fur").getValues("firstName"));
        assertEquals(Set.of("Le Fur"), person(r, "Marc Le Fur").getValues("lastName"));
    }

    @Test
    void otherExecutiveCommitteeMembersAreNotKept(@TempDir Path raw) throws Exception {
        FrPepCdcParser.Result r = new FrPepCdcParser().convert(URLS, FrPepCdcParser.offline(PAGES, URLS), raw, 0);

        Set<String> names = persons(r).stream().map(p -> p.getValues("name").iterator().next()).collect(Collectors.toSet());
        assertTrue(!names.contains("Nicolas Dufourcq"), "directeur général de Bpifrance (filiale)");
        assertTrue(!names.contains("Olivier Mareuse"), "directeur général adjoint");
        assertTrue(!names.contains("Julie-Agathe Bakalowicz"), "directrice de cabinet du directeur général");
    }

    @Test
    void writesClassLevelAndTheBoardFlags(@TempDir Path raw) throws Exception {
        FrPepCdcParser.Result r = new FrPepCdcParser().convert(URLS, FrPepCdcParser.offline(PAGES, URLS), raw, 0);

        Set<String> leBihan = person(r, "Estelle Le Bihan").getValues("notes");
        assertTrue(leBihan.containsAll(Set.of("pep_class: E", "pep_level: 2", "category: membre du conseil",
                "employee_director: true", "state_representative: false")), leBihan.toString());
        assertTrue(person(r, "Pierre Allegret").getValues("notes").contains("state_representative: true"),
                "représentant du directeur général du Trésor");
        assertTrue(person(r, "Jean-Marc Janaillac").getValues("notes")
                .contains("state_appointed: true (personnalité qualifiée nommée par l'État)"));
        assertTrue(person(r, "Olivier Sichel").getValues("notes").containsAll(Set.of("category: dirigeant",
                "employee_director: false")));
        assertEquals(2, persons(r).stream().filter(p -> p.getValues("notes").contains("employee_director: true")).count());
    }

    @Test
    void keepsTheEvidenceAndTheCompany(@TempDir Path raw) throws Exception {
        FrPepCdcParser.Result r = new FrPepCdcParser().convert(URLS, FrPepCdcParser.offline(PAGES, URLS), raw, 0);

        String sha = FrPepCdcParser.sha256(Files.readAllBytes(PAGES.resolve("page-01.html")));
        assertTrue(person(r, "David Blé").getValues("notes").stream()
                .anyMatch(n -> n.startsWith("source: " + URLS.get(0)) && n.endsWith("sha256: " + sha)));
        assertTrue(Files.exists(raw.resolve("page-01.html")) && Files.exists(raw.resolve("page-02.html")));
        FtmEntity company = r.dataset().entities().stream().filter(e -> "Company".equals(e.getSchema())).findFirst()
                .orElseThrow();
        assertEquals(Set.of("180020026"), company.getValues("registrationNumber"));
        assertEquals(18, r.dataset().entities().stream().filter(e -> "Directorship".equals(e.getSchema())).count());
    }

    @Test
    void aBrokenPageIsReportedAndTheOtherIsRead(@TempDir Path raw) throws Exception {
        FrPepCdcParser.Fetcher offline = FrPepCdcParser.offline(PAGES, URLS);
        FrPepCdcParser.Fetcher fetcher = url -> {
            if (url.equals(URLS.get(1))) {
                throw new IOException("HTTP 503");
            }
            return offline.get(url);
        };

        FrPepCdcParser.Result r = new FrPepCdcParser().convert(URLS, fetcher, raw, 0);

        assertEquals(16, r.persons());
        assertEquals(1, r.broken().size());
        assertTrue(r.broken().get(0).startsWith("SOURCE_BROKEN " + URLS.get(1) + " : HTTP 503"));
        assertThrows(IllegalStateException.class,
                () -> new FrPepCdcParser().convert(URLS, url -> "<html><body>vide</body></html>".getBytes(), raw, 0),
                "aucune personne : la publication précédente est gardée");
    }

    @Test
    void readsTheLivePages(@TempDir Path raw) throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(Boolean.getBoolean("live"), "réseau : -Dlive=true");
        FrPepCdcParser.Result r = new FrPepCdcParser().convert(URLS, FrPepCdcParser.http(FrPepCdcParser.USER_AGENT), raw, 2000);
        assertTrue(r.persons() >= 15, r.message());
    }

    private static List<FtmEntity> persons(FrPepCdcParser.Result r) {
        return r.dataset().entities().stream().filter(e -> "Person".equals(e.getSchema())).toList();
    }

    private static FtmEntity person(FrPepCdcParser.Result r, String name) {
        return persons(r).stream().filter(p -> p.getValues("name").contains(name)).findFirst()
                .orElseThrow(() -> new AssertionError(name + " absent : " + r.message()));
    }
}
