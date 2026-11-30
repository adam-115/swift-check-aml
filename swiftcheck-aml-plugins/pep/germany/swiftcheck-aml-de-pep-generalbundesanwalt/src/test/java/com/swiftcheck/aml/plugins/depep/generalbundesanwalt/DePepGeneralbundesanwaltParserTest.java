package com.swiftcheck.aml.plugins.depep.generalbundesanwalt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import com.swiftcheck.aml.plugins.depep.generalbundesanwalt.DePepGeneralbundesanwaltParser.Fetcher;
import com.swiftcheck.aml.plugins.depep.generalbundesanwalt.DePepGeneralbundesanwaltParser.Result;
import com.swiftcheck.aml.sdk.FtmEntity;

/**
 * Les 20 pages de la Story 13 archivées le 30/11/2026 (src/test/resources/pages), lues sans réseau.
 * Test réel : {@code mvn test -Dlive=true -Dtest=DePepGeneralbundesanwaltParserTest#live}.
 */
class DePepGeneralbundesanwaltParserTest {

    static final Path PAGES = Path.of("src/test/resources/pages");
    static final LocalDate TODAY = LocalDate.of(2026, 11, 30);

    private static Result run(Fetcher fetcher, LocalDate today, Map<String, String> sha) throws Exception {
        return new DePepGeneralbundesanwaltParser().convert(GbaPages.DEFAULT, fetcher, Files.createTempDirectory("gba"), today,
                12, sha);
    }

    private static Result run() throws Exception {
        return run(DePepGeneralbundesanwaltParser.offline(PAGES), TODAY, Map.of());
    }

    private static FtmEntity person(Result r, String name) {
        FtmEntity p = r.dataset().entities().stream()
                .filter(e -> "Person".equals(e.getSchema()) && e.getValues("name").contains(name)).findFirst().orElse(null);
        assertNotNull(p, name + " absent");
        return p;
    }

    private static String one(FtmEntity e, String prop) {
        return String.join(" | ", e.getValues(prop));
    }

    private static boolean note(FtmEntity e, String prefix) {
        return e.getValues("notes").stream().anyMatch(n -> n.startsWith(prefix));
    }

    private static String noteValue(FtmEntity e, String prefix) {
        return e.getValues("notes").stream().filter(n -> n.startsWith(prefix)).findFirst().orElse("");
    }

    @Test
    void readsTheHolderAndTheElevenFormerHolders() throws Exception {
        Result r = run();
        assertEquals(12, r.persons(), r.message());
        assertEquals(List.of(), r.broken(), r.message());
        assertTrue(r.message().startsWith("12 personnes (1 en fonction, 0 en COOLING, 11 anciens)"), r.message());
    }

    @Test
    void holderInOfficeIsActive() throws Exception {
        FtmEntity rommel = person(run(), "Jens Rommel");
        assertEquals("ACTIVE_PEP", noteValue(rommel, "pep_status: ").substring("pep_status: ".length()));
        assertEquals("1972-09-13", one(rommel, "birthDate"));
        assertEquals("Generalbundesanwalt beim Bundesgerichtshof (04.03.2024 - heute)", one(rommel, "position"));
        assertTrue(rommel.getValues("title").isEmpty());
    }

    /** Correctif UAT : la fiche (fin au 21.12.2023) prévaut sur le hub (« heute »), l'écart est noté. */
    @Test
    void mandateDatesComeFromTheProfileAndMismatchIsLogged() throws Exception {
        Result r = run();
        FtmEntity frank = person(r, "Peter Frank");
        assertEquals("Generalbundesanwalt beim Bundesgerichtshof (05.10.2015 - 21.12.2023)", one(frank, "position"));
        assertEquals("pep_status: FORMER (Funktion beendet 2023-12-21)", noteValue(frank, "pep_status: "));
        assertEquals("date_mismatch: hub 05.10.2015 - heute / fiche 05.10.2015 - 21.12.2023 (la fiche prévaut)",
                noteValue(frank, "date_mismatch: "));
        assertTrue(r.message().contains("Peter Frank (hub 05.10.2015 - heute / fiche 05.10.2015 - 21.12.2023)"), r.message());
        // Harald Range : la liste donne 01.11.2011 - 01.09.2015, la fiche 17.11.2011 - 26.08.2015.
        assertEquals("Generalbundesanwalt beim Bundesgerichtshof (17.11.2011 - 26.08.2015)",
                one(person(r, "Harald Range"), "position"));
        assertTrue(note(person(r, "Harald Range"), "date_mismatch: "));
        assertFalse(note(person(r, "Kay Nehm"), "date_mismatch: "));
    }

    @Test
    void laterPepFunctionIsFlaggedWithoutChangingTheStatus() throws Exception {
        Result r = run();
        assertEquals("pep_other_function: true (seit 21.12.2023: Richter des Bundesverfassungsgerichts)",
                noteValue(person(r, "Peter Frank"), "pep_other_function: "));
        // Max Güde : entrée au Bundestag citée dans le paragraphe d'introduction.
        assertTrue(noteValue(person(r, "Max Güde"), "pep_other_function: ").contains("Bundestag"));
        assertFalse(note(person(r, "Kay Nehm"), "pep_other_function: "));
        assertFalse(note(person(r, "Jens Rommel"), "pep_other_function: "));
    }

    /** Correctif UAT : titres dans title, particule dans lastName. */
    @Test
    void titlesAreIsolatedAndParticleStaysInLastName() throws Exception {
        Result r = run();
        Map<String, String[]> expected = new LinkedHashMap<>();
        expected.put("Peter Frank", new String[] {"Dr.", "Peter", "Frank"});
        expected.put("Monika Harms", new String[] {"Prof.", "Monika", "Harms"});
        expected.put("Kurt Rebmann", new String[] {"Prof. Dr.", "Kurt", "Rebmann"});
        expected.put("Max Güde", new String[] {"Dr. jur. h.c.", "Max", "Güde"});
        expected.put("Carl Wiechmann", new String[] {"Dr.", "Carl", "Wiechmann"});
        expected.put("Alexander von Stahl", new String[] {"", "Alexander", "von Stahl"});
        expected.forEach((name, v) -> {
            FtmEntity p = person(r, name);
            assertEquals(v[0], one(p, "title"), name);
            assertEquals(v[1], one(p, "firstName"), name);
            assertEquals(v[2], one(p, "lastName"), name);
        });
        for (FtmEntity p : r.dataset().entities()) {
            if ("Person".equals(p.getSchema())) {
                String all = one(p, "name") + " " + one(p, "firstName") + " " + one(p, "lastName");
                assertFalse(all.matches("(?s).*\\b(Dr|Prof|jur|h\\.c)\\..*"), all);
            }
        }
    }

    @Test
    void everyPersonHasClassLevelAndEvidence() throws Exception {
        Pattern evidence = Pattern.compile("source: (https://www\\.generalbundesanwalt\\.de/\\S+) ; extracted_at: \\S+Z ; sha256: ([0-9a-f]{64})");
        for (FtmEntity p : run().dataset().entities()) {
            if (!"Person".equals(p.getSchema())) {
                continue;
            }
            Set<String> notes = p.getValues("notes");
            assertTrue(notes.contains("pep_class: J"), one(p, "name"));
            assertTrue(notes.contains("pep_level: 2"), one(p, "name"));
            Matcher m = evidence.matcher(noteValue(p, "source: "));
            assertTrue(m.matches(), noteValue(p, "source: "));
            byte[] raw = Files.readAllBytes(PAGES.resolve(GbaPages.fileName(m.group(1))));
            assertEquals(DePepGeneralbundesanwaltParser.sha256(raw), m.group(2), one(p, "name"));
        }
    }

    @Test
    void deceasedFormerHoldersKeepTheirDeathDate() throws Exception {
        Result r = run();
        assertEquals("1977-04-07", one(person(r, "Siegfried Buback"), "deathDate"));
        assertEquals("1959-03-01", one(person(r, "Carl Wiechmann"), "deathDate"));
        assertEquals("Generalbundesanwalt beim Bundesgerichtshof (07.10.1950 - 31.03.1956)",
                one(person(r, "Carl Wiechmann"), "position"));
    }

    /** AC3 : moins de 12 mois après la fin du mandat, le sortant est en COOLING. */
    @Test
    void outgoingHolderIsCoolingDuringTwelveMonths() throws Exception {
        Result r = run(DePepGeneralbundesanwaltParser.offline(PAGES), LocalDate.of(2024, 6, 1), Map.of());
        assertEquals("pep_status: COOLING (Funktion beendet 2023-12-21, bis 2024-12-21)",
                noteValue(person(r, "Peter Frank"), "pep_status: "));
        assertEquals("pep_status: FORMER (Funktion beendet 2015-08-26)", noteValue(person(r, "Harald Range"), "pep_status: "));
    }

    /** AC4 : une fiche en erreur n'arrête pas les autres ; la ligne du hub la remplace. */
    @Test
    void brokenProfileDoesNotStopTheRun() throws Exception {
        Fetcher offline = DePepGeneralbundesanwaltParser.offline(PAGES);
        Result r = run(url -> {
            if (url.contains("MonikaHarms")) {
                throw new IOException("HTTP 503");
            }
            return offline.get(url);
        }, TODAY, Map.of());
        assertEquals(12, r.persons(), r.message());
        assertEquals(1, r.broken().size(), r.message());
        assertTrue(r.broken().get(0).startsWith("SOURCE_BROKEN https://www.generalbundesanwalt.de/DE/Wir-ueber-uns/MonikaHarms/"));
        FtmEntity harms = person(r, "Monika Harms");
        assertEquals("Prof.", one(harms, "title"));
        assertEquals("Generalbundesanwalt beim Bundesgerichtshof (01.06.2006 - 30.09.2011)", one(harms, "position"));
        assertTrue(note(harms, "fiche indisponible"));
    }

    @Test
    void brokenHolderPageStopsWithoutPublishing() {
        Fetcher offline = DePepGeneralbundesanwaltParser.offline(PAGES);
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> run(url -> {
            if (url.endsWith("generalbundesanwalt_node.html")) {
                throw new IOException("HTTP 500");
            }
            return offline.get(url);
        }, TODAY, Map.of()));
        assertTrue(e.getMessage().startsWith("SOURCE_BROKEN"), e.getMessage());
    }

    /** AC4 : changement d'empreinte de l'organigramme = alerte de revue ; empreinte inchangée = rien. */
    @Test
    void structureChangeRaisesAReviewAlert() throws Exception {
        Result first = run();
        assertEquals(List.of(), first.reviews(), first.message());
        Matcher m = Pattern.compile("(\\S+\\.(?:html|png))=([0-9a-f]{64})").matcher(first.message());
        Map<String, String> sha = new LinkedHashMap<>();
        while (m.find()) {
            sha.put(m.group(1), m.group(2));
        }
        assertEquals(Set.of("Organigramm-node.html", "ueber-uns-Organigramm.png", "Leitung_und_Verwaltung_node.html"),
                sha.keySet(), first.message());
        assertEquals(List.of(), run(DePepGeneralbundesanwaltParser.offline(PAGES), TODAY, sha).reviews());
        sha.put("ueber-uns-Organigramm.png", "0".repeat(64));
        Result changed = run(DePepGeneralbundesanwaltParser.offline(PAGES), TODAY, sha);
        assertEquals(1, changed.reviews().size(), changed.message());
        assertTrue(changed.reviews().get(0).startsWith("REVIEW Organigramme (image) : empreinte changée"));
    }

    @Test
    void nameAppearingOnAStructurePageIsReported() throws Exception {
        Fetcher offline = DePepGeneralbundesanwaltParser.offline(PAGES);
        Result r = run(url -> {
            byte[] b = offline.get(url);
            if (url.contains("Leitung_und_Verwaltung")) {
                return new String(b, java.nio.charset.StandardCharsets.UTF_8)
                        .replace("<h1 class=\"isFirstInSlot\">Leitung und Verwaltung</h1>",
                                "<h1 class=\"isFirstInSlot\">Leitung und Verwaltung</h1><p>Leiterin: Anna Beispiel</p>")
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            }
            return b;
        }, TODAY, Map.of());
        assertTrue(r.reviews().stream().anyMatch(x -> x.contains("Leitung und Verwaltung : nom de personne apparu")), r.message());
    }

    @Test
    @EnabledIfSystemProperty(named = "live", matches = "true")
    void live() throws Exception {
        Result r = new DePepGeneralbundesanwaltParser().convert(GbaPages.DEFAULT,
                DePepGeneralbundesanwaltParser.http(DePepGeneralbundesanwaltParser.DEFAULT_DELAY_MS),
                Files.createTempDirectory("gba-live"), LocalDate.now(), 12, Map.of());
        System.out.println(r.message());
        assertTrue(r.persons() >= 12, r.message());
    }
}
