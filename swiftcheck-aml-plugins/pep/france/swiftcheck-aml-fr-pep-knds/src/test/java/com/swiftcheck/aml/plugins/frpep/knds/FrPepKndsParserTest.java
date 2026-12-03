package com.swiftcheck.aml.plugins.frpep.knds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.swiftcheck.aml.sdk.FtmEntity;

/**
 * Page officielle « Governance – Structure » de knds.com archivée le 03/12/2026 (page-01.html) : 10 membres du
 * conseil d'administration, dont le président (Tom Enders) et le directeur général (Jean-Paul Alary), puis le comité
 * exécutif (17 personnes, non repris).
 */
class FrPepKndsParserTest {

    private static final Path PAGE = Path.of("src/test/resources/pages/page-01.html");
    private static final String URL = FrPepKndsParser.DEFAULT_BOARD_URL;

    @Test
    void readsTheBoardOfDirectorsOnly(@TempDir Path raw) throws Exception {
        FrPepKndsParser.Result r = convert(raw);

        assertEquals(10, r.persons(), r.message());
        assertEquals(Set.of("Président du conseil d'administration – KNDS N.V."),
                person(r, "Tom Enders").getValues("position"));
        assertEquals(Set.of("Membre du conseil d'administration – KNDS N.V.", "Directeur général (CEO) – KNDS N.V."),
                person(r, "Jean-Paul Alary").getValues("position"));
        assertEquals(Set.of("Membre du conseil d'administration – KNDS N.V."),
                person(r, "Benoît Laroche de Roussane").getValues("position"));
        assertTrue(persons(r).stream().noneMatch(p -> p.getValues("name").contains("Philippe Balducchi")),
                "directeur financier : comité exécutif seulement");
    }

    @Test
    void separatesTheTitleAndTheNames(@TempDir Path raw) throws Exception {
        FtmEntity cammann = person(convert(raw), "Jürgen Cammann");

        assertEquals(Set.of("Dr."), cammann.getValues("title"));
        assertEquals(Set.of("Jürgen"), cammann.getValues("firstName"));
        assertEquals(Set.of("Cammann"), cammann.getValues("lastName"));
        assertEquals(Set.of("Laroche de Roussane"), person(convert(raw), "Benoît Laroche de Roussane").getValues("lastName"));
    }

    @Test
    void writesClassLevelEvidenceAndTheCompany(@TempDir Path raw) throws Exception {
        FrPepKndsParser.Result r = convert(raw);

        String sha = FrPepKndsParser.sha256(Files.readAllBytes(PAGE));
        Set<String> notes = person(r, "Jean-Paul Alary").getValues("notes");
        assertTrue(notes.containsAll(Set.of("pep_class: E", "pep_level: 2", "category: membre du conseil",
                "category: dirigeant")), notes.toString());
        assertTrue(notes.stream().anyMatch(n -> n.startsWith("source: " + URL) && n.endsWith("sha256: " + sha)));
        FtmEntity company = r.dataset().entities().stream().filter(e -> "Company".equals(e.getSchema())).findFirst()
                .orElseThrow();
        assertEquals(Set.of("nl"), company.getValues("jurisdiction"));
        assertEquals(11, r.dataset().entities().stream().filter(e -> "Directorship".equals(e.getSchema())).count(),
                "10 membres + la fonction de directeur général");
        assertTrue(Files.exists(raw.resolve("page-01.html")));
    }

    @Test
    void aBrokenOrChangedPageFailsWithoutPublishing(@TempDir Path raw) {
        IllegalStateException http = assertThrows(IllegalStateException.class,
                () -> new FrPepKndsParser().convert(URL, url -> { throw new IOException("HTTP 403"); }, raw));
        assertTrue(http.getMessage().startsWith("SOURCE_BROKEN " + URL + " : HTTP 403"));
        IllegalStateException changed = assertThrows(IllegalStateException.class,
                () -> new FrPepKndsParser().convert(URL, url -> "<html><body><h3>Tom Enders</h3></body></html>".getBytes(), raw));
        assertTrue(changed.getMessage().contains("aucun membre du conseil lu"));
    }

    @Test
    void readsTheLivePage(@TempDir Path raw) throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(Boolean.getBoolean("live"), "réseau : -Dlive=true");
        FrPepKndsParser.Result r = new FrPepKndsParser().convert(URL, FrPepKndsParser.http(FrPepKndsParser.USER_AGENT), raw);
        assertTrue(r.persons() >= 8, r.message());
    }

    private static FrPepKndsParser.Result convert(Path raw) throws Exception {
        return new FrPepKndsParser().convert(URL, url -> Files.readAllBytes(PAGE), raw);
    }

    private static List<FtmEntity> persons(FrPepKndsParser.Result r) {
        return r.dataset().entities().stream().filter(e -> "Person".equals(e.getSchema())).toList();
    }

    private static FtmEntity person(FrPepKndsParser.Result r, String name) {
        return persons(r).stream().filter(p -> p.getValues("name").contains(name)).findFirst()
                .orElseThrow(() -> new AssertionError(name + " absent : " + r.message()));
    }
}
