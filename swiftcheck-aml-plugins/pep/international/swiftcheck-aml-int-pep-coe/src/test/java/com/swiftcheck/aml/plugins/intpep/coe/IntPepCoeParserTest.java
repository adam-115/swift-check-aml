package com.swiftcheck.aml.plugins.intpep.coe;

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
class IntPepCoeParserTest {

    static final Path PAGES = Path.of("src/test/resources/pages");

    private static IntlPepParser.Result run() throws Exception {
        return IntlPepTestSupport.run(new IntPepCoeParser(), PAGES);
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
            assertFalse(who.matches("(?i)^(dr|prof|mr|ms|mrs|m|mme)\\.? .*"), who);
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
            r = new IntPepCoeParser().convert(specs, url -> {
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
        IntlPepParser.Result r = new IntPepCoeParser().convert(specs, IntlPepParser.http(IntlPepParser.DEFAULT_USER_AGENT),
                Files.createTempDirectory("intpep-live"), 2000);
        System.out.println(r.message());
        assertTrue(r.persons() > 0, r.message());
    }

    // --- Contenu propre au site ---------------------------------------------------------------------------------

    @Test
    void onlyTheHistoricalVeniceSiteIsBroken() throws Exception {
        IntlPepParser.Result r = run();
        assertEquals(1, r.broken().size(), r.message());
        assertTrue(r.broken().get(0).contains("venice.coe.int"), r.message());
        assertTrue(r.persons() >= 1400, r.message());
    }

    // --- Secrétariat ---------------------------------------------------------------------------------------------

    @Test
    void secretariat() throws Exception {
        IntlPepParser.Result r = run();
        FtmEntity sg = person(r, "Alain Berset");
        assertTrue(sg.getValues("notes").contains("pep_level: 1"));
        assertTrue(occupancies(r, sg).stream().anyMatch(o -> o.getValues("startDate").contains("2024-09-18")));
        FtmEntity dsg = person(r, "Tanja Gonggrijp");
        assertTrue(occupancies(r, dsg).stream().anyMatch(o -> o.getValues("startDate").contains("2026-09-01")));
        FtmEntity buric = person(r, "Marija Pejčinović Burić");
        assertEquals(Set.of("hr"), buric.getValues("country"));
        assertTrue(positions(r, "Marija Pejčinović Burić").contains("Secretary General (2019–2024)"));
        assertTrue(occupancies(r, buric).stream().anyMatch(o -> o.getValues("status").contains("ended")));
        FtmEntity director = person(r, "Stefano PIEDIMONTE BODINI");
        assertEquals("PIEDIMONTE BODINI", director.getValues("lastName").iterator().next());
        assertTrue(positions(r, "Stefano PIEDIMONTE BODINI").contains("Director – Office of the Secretary General"));
        assertNull(IntlPepTestSupport.person(r, "Karen CAFFREY-OLIVEIRA"), "les assistants ne sont pas PEP");
        assertTrue(positions(r, "Benno KILIAN").contains("(a.i.)"));
        assertTrue(positions(r, "Miroslav PAPA").contains("Special Representative of the Secretary General to the United Nations"));
        assertTrue(positions(r, "Thórdís Kolbrún Reykfjörd Gylfadóttir").contains("Special Envoy"));
        assertTrue(positions(r, "Marja RUOTANEN").contains("Director General of Democracy and Human Dignity"));
        assertEquals(Set.of("tr"), person(r, "Margherita Zuin").getValues("country"));
    }

    // --- Comité des Ministres ------------------------------------------------------------------------------------

    @Test
    void committeeOfMinisters() throws Exception {
        IntlPepParser.Result r = run();
        long ministers = IntlPepTestSupport.persons(r).stream()
                .filter(p -> p.getValues("position").stream().anyMatch(x -> x.endsWith("– Committee of Ministers"))).count();
        long deputies = IntlPepTestSupport.persons(r).stream()
                .filter(p -> p.getValues("position").stream().anyMatch(x -> x.endsWith("– Permanent Representative to the Council of Europe"))).count();
        assertEquals(46, ministers, r.message());
        assertEquals(46, deputies, r.message());
        FtmEntity bettel = person(r, "Xavier Bettel");
        assertEquals(Set.of("lu"), bettel.getValues("country"));
        assertTrue(bettel.getValues("notes").contains("pep_class: G"));
        assertEquals(Set.of("sk"), person(r, "Juraj Blanár").getValues("country"));
        assertTrue(positions(r, "Ervin Ibrahimović").contains("President of the Committee of Ministers"));
        assertTrue(positions(r, "Dragana Šćepanović").contains("President of the Ministers' Deputies"));
        // même personne dans l'organigramme (Zoltán) et au Secrétariat du Comité (Zoltan) : une seule fiche
        assertTrue(positions(r, "Zoltán TAUBNER").contains("Secretary to the Committee of Ministers"));
        assertNull(IntlPepTestSupport.person(r, "Agathe ANDRE-WILSON"), "les assistants ne sont pas PEP");
    }

    // --- Congrès -------------------------------------------------------------------------------------------------

    @Test
    void congress() throws Exception {
        IntlPepParser.Result r = run();
        long seats = IntlPepTestSupport.persons(r).stream()
                .filter(p -> p.getValues("position").stream().anyMatch(x -> x.matches("(Representative|Substitute) member, Chamber of .*")))
                .count();
        assertEquals(588, seats, r.message());
        FtmEntity aaltonen = person(r, "Mikko AALTONEN");
        assertEquals(Set.of("fi"), aaltonen.getValues("country"));
        assertTrue(aaltonen.getValues("sourceUrl").contains("https://www.coe.int/web/congress/member?id=3708"));
        assertTrue(positions(r, "Jordi ALCOBE FONT").contains("Member of the Chamber of Local Authorities"));
        assertTrue(person(r, "Gunn Marit HELGESEN").getValues("notes").contains("pep_level: 1"));
        assertTrue(positions(r, "Konstantinos KOUKAS").contains("President of the Chamber of Local Authorities"));
        assertTrue(positions(r, "Mathieu MORI").contains("Secretary General of the Congress"));
        assertTrue(person(r, "Angel Manuel MORENO MOLINA").getValues("notes").contains("pep_level: 4"));
        FtmEntity harman = person(r, "John HARMAN");
        assertEquals(Set.of("Sir"), harman.getValues("title"));
        assertTrue(occupancies(r, harman).stream().anyMatch(o -> o.getValues("endDate").contains("2001-05-29")));
    }

    // --- CEDH ----------------------------------------------------------------------------------------------------

    @Test
    void europeanCourtOfHumanRights() throws Exception {
        IntlPepParser.Result r = run();
        long judges = IntlPepTestSupport.persons(r).stream()
                .filter(p -> p.getValues("position").contains("Judge – European Court of Human Rights")).count();
        assertTrue(judges >= 45, r.message() + " : " + judges);
        FtmEntity guyomar = person(r, "Mattias Guyomar");
        assertEquals(Set.of("fr"), guyomar.getValues("country"));
        assertTrue(guyomar.getValues("notes").contains("pep_level: 1"));
        assertTrue(positions(r, "Mattias Guyomar").contains("President of the Court – European Court of Human Rights"));
        assertTrue(positions(r, "Arnfinn Bårdsen").contains("Section President"));
        FtmEntity rolin = person(r, "Henri ROLIN");
        assertEquals(Set.of("be"), rolin.getValues("country"));
        assertTrue(occupancies(r, rolin).stream().anyMatch(o -> o.getValues("endDate").contains("1971-05-05")));
        assertTrue(occupancies(r, person(r, "Síofra O’LEARY")).stream().anyMatch(o -> o.getValues("endDate").contains("2024-07-01")));
        assertTrue(positions(r, "Erik Fribergh").contains("Registrar – European Court of Human Rights (2005–2015)"));
        assertTrue(positions(r, "Abel Campos").contains("Deputy Registrar"));
    }

    // --- Commissaire, Tribunal, OAC ------------------------------------------------------------------------------

    @Test
    void commissionerTribunalAndOversightCommittee() throws Exception {
        IntlPepParser.Result r = run();
        FtmEntity oflaherty = person(r, "Michael O'Flaherty");
        assertEquals(Set.of("Dr."), oflaherty.getValues("title"));
        assertTrue(occupancies(r, person(r, "Dunja Mijatović")).stream().anyMatch(o -> o.getValues("endDate").contains("2024-03-31")));
        assertNotNull(person(r, "Álvaro Gil-Robles"));
        assertTrue(positions(r, "Giancarlo CARDINALE").contains("Director of the Office of the Commissioner for Human Rights"));
        assertNull(IntlPepTestSupport.person(r, "Sandra FERREIRA"), "les assistants ne sont pas PEP");

        assertTrue(positions(r, "Paul LEMMENS").contains("President of the Administrative Tribunal"));
        assertTrue(positions(r, "Christina Olsen").contains("Registrar of the Administrative Tribunal"));
        assertTrue(occupancies(r, person(r, "Nina VAJIĆ")).stream().anyMatch(o -> o.getValues("startDate").contains("2021-04-01")
                && o.getValues("endDate").contains("2024-03-31")));
        assertTrue(occupancies(r, person(r, "Carlo RUSSO")).stream().anyMatch(o -> o.getValues("startDate").contains("1996-09-25")
                && o.getValues("endDate").contains("2000-04-01")));

        assertTrue(positions(r, "Adan Ruiz Villalba").contains("Chair – Oversight Advisory Committee"));
    }

    // --- Commission de Venise et organes de suivi ----------------------------------------------------------------

    @Test
    void veniceCommissionAndMonitoringBodies() throws Exception {
        IntlPepParser.Result r = run();
        assertEquals(Set.of("al"), person(r, "Etilda GJONAJ").getValues("country"));
        assertTrue(positions(r, "Marta CARTABIA").contains("President of the Venice Commission"));
        assertTrue(positions(r, "Angelika NUSSBERGER").contains("Chair of the Sub-Commission on Droits fondamentaux"));
        assertTrue(positions(r, "Simona GRANATA-MENGHINI").contains("Secretary of the Venice Commission"));

        assertTrue(positions(r, "David MEYER").contains("President of GRECO"));
        assertTrue(positions(r, "Lise CHIPAULT").contains("Member of the GRECO Bureau"));
        assertTrue(positions(r, "Lado LALICIC").contains("Executive Secretary of MONEYVAL"));
        assertTrue(positions(r, "Johan FRIESTEDT").contains("Executive Secretary"));
        assertEquals(Set.of("ch"), person(r, "Bertil COTTIER").getValues("country"));
        assertTrue(positions(r, "Conny Rijken").contains("President – GRETA"));
        assertNull(IntlPepTestSupport.person(r, "Human Rights Defender of Armenia"));
        assertNull(IntlPepTestSupport.person(r, "Gerhard Ermischer"), "Conférence des OING : HORS-PEP");
    }

}
