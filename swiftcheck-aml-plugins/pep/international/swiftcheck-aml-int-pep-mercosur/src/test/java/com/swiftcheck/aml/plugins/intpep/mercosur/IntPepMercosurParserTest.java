package com.swiftcheck.aml.plugins.intpep.mercosur;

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
 * Pages réelles archivées le 03/12/2026 : src/test/resources/pages (page du TAL allégée des scripts et styles, puis
 * les 7 résolutions GMC de désignation telles que publiées), lues sans réseau. Les résolutions 51/10 et 31/15 ont une
 * couche texte ; les 5 suivantes (31/16, 58/18, 27/21, 01/26, 37/26) sont des scans. Le test live
 * ({@code -Dlive=true}) relit les mêmes adresses sur le site.
 */
class IntPepMercosurParserTest {

    static final Path PAGES = Path.of("src/test/resources/pages");

    private static IntlPepParser.Result run() throws Exception {
        return IntlPepTestSupport.run(new IntPepMercosurParser(), PAGES);
    }

    private static FtmEntity person(IntlPepParser.Result r, String name) {
        FtmEntity p = IntlPepTestSupport.person(r, name);
        assertNotNull(p, name + " absent : " + r.message());
        return p;
    }

    private static List<FtmEntity> occupancies(IntlPepParser.Result r, FtmEntity holder) {
        return r.dataset().entities().stream().filter(e -> "Occupancy".equals(e.getSchema()))
                .filter(e -> e.getValues("holder").contains(holder.getId())).toList();
    }

    /** L'unique mandat d'une personne. */
    private static FtmEntity occupancy(IntlPepParser.Result r, String name) {
        List<FtmEntity> occ = occupancies(r, person(r, name));
        assertEquals(1, occ.size(), name + " : " + occ);
        return occ.get(0);
    }

    private static String one(FtmEntity e, String prop) {
        Set<String> v = e.getValues(prop);
        return v.isEmpty() ? null : v.iterator().next();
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
            assertTrue(n.contains("pep_class: J"), who);
            assertTrue(n.contains("pep_level: 2"), who);
            assertTrue(n.stream().anyMatch(x -> x.matches(
                    "source: https://www\\.tprmercosur\\.org/es/docum/adm/RES_\\S+\\.pdf ; extracted_at: \\S+Z ; sha256: [0-9a-f]{64}")), who);
            assertFalse(who.matches("(?i)^(dr|prof|mr|ms|mrs|sr|sra|señor|señora)\\.? .*"), who);
            assertFalse(p.getValues("position").isEmpty(), who);
            assertEquals(1, p.getValues("country").size(), who);
        }
    }

    @Test
    void theTwoTextResolutionsGiveFourteenPersons() throws Exception {
        IntlPepParser.Result r = run();
        // 2010 : 4 titulaires + 4 suppléants ; 2015 : 5 + 5, dont 4 déjà désignés en 2010
        assertEquals(14, r.persons(), r.message());
    }

    @Test
    void scannedResolutionsAreReportedAsBrokenWithoutStoppingTheOthers() throws Exception {
        IntlPepParser.Result r = run();
        assertEquals(5, r.broken().size(), r.message());
        for (String scan : List.of("RES_31_16", "RES_58_18", "RES_27_21", "RES_01_26", "RES_37_26")) {
            assertTrue(r.broken().stream().anyMatch(b -> b.startsWith("SOURCE_BROKEN ") && b.contains(scan)
                    && b.contains("OCR requis")), scan + " : " + r.message());
        }
    }

    @Test
    void aMemberReplacedByALaterResolutionHasAnEndedTerm() throws Exception {
        IntlPepParser.Result r = run();
        FtmEntity boldorini = occupancy(r, "María Cristina Boldorini");
        assertEquals("ended", one(boldorini, "status"));
        assertEquals("2010-06-01", one(boldorini, "startDate"));
        assertEquals("2015-07-15", one(boldorini, "endDate"));
        assertEquals("GMC/RES Nº 51/10, Argentina", one(boldorini, "description"));

        FtmEntity sahores = occupancy(r, "Leopoldo Sahores");
        assertEquals("current", one(sahores, "status"));
        assertEquals("2015-07-15", one(sahores, "startDate"));
        assertEquals(Set.of("ar"), person(r, "Leopoldo Sahores").getValues("country"));
        assertEquals(Set.of(Resolutions.MEMBER), person(r, "Leopoldo Sahores").getValues("position"));
    }

    @Test
    void aMemberDesignatedAgainKeepsOneTermSinceTheFirstDesignation() throws Exception {
        IntlPepParser.Result r = run();
        FtmEntity cachapuz = occupancy(r, "Antonio Paulo Cachapuz de Medeiros");
        assertEquals("current", one(cachapuz, "status"));
        assertEquals("2010-06-01", one(cachapuz, "startDate"));
        assertEquals(Set.of("br"), person(r, "Antonio Paulo Cachapuz de Medeiros").getValues("country"));

        FtmEntity dono = occupancy(r, "Liliana Dono");
        assertEquals("current", one(dono, "status"));
        assertEquals(Set.of(Resolutions.ALTERNATE), person(r, "Liliana Dono").getValues("position"));
    }

    @Test
    void alternatesAreReadSeparatelyFromMembers() throws Exception {
        IntlPepParser.Result r = run();
        assertEquals("ended", one(occupancy(r, "Cristovão Tavares de Macedo Soares Guimarães"), "status"));
        assertEquals("current", one(occupancy(r, "Marcelo Böhlke"), "status"));
        assertEquals(Set.of(Resolutions.ALTERNATE), person(r, "Gisela Ramírez de Rodríguez").getValues("position"));
        assertEquals(Set.of("ve"), person(r, "Gisela Ramírez de Rodríguez").getValues("country"));
    }

    @Test
    void theSentenceFormOfLaterResolutionsIsRead() {
        // forme des résolutions récentes (texte de la Rés. 37/26, lu sur le scan)
        List<Member> m = Resolutions.read(List.of(
                "MERCOSUR/GMC/RES. Nº 37/26",
                "TRIBUNAL ADMINISTRATIVO-LABORAL DEL MERCOSUR",
                "VISTO: El Tratado de Asunción, el Protocolo de Ouro Preto, la Decisión N° 15/15 del Consejo del Mercado",
                "Común y las Resoluciones Nº 54/03 y 32/15 del Grupo Mercado Común.",
                "CONSIDERANDO: Que el mandato de los miembros titular y suplente de cada Estado Parte se considerará",
                "renovado si no hubiere, antes de su finalización, indicación en contrario y propuesta de nuevos candidatos.",
                "Art. 1 - Designar, por un período de dos (2) años contados a partir de la fecha de aprobación de la",
                "presente Resolución, al señor Flavio Chomnalez (Argentina) como miembro titular del Tribunal",
                "Administrativo-Laboral del MERCOSUR (TAL).",
                "Art. 2 - Designar, por un período de dos (2) años contados a partir de la fecha de aprobación de la",
                "presente Resolución, a la señora Anabella Zunini (Argentina) como miembro suplente del TAL para actuar",
                "en caso de ausencia de su respectivo miembro titular.",
                "Art. 3 - Esta Resolución no necesita ser incorporada al ordenamiento jurídico de los Estados Partes.",
                "CXL GMC -Montevideo, 10/IX/26"));
        assertEquals(2, m.size(), m.toString());
        assertEquals(new Member("Flavio Chomnalez", Resolutions.MEMBER, "Argentina", "GMC/RES Nº 37/26", null, null,
                "2026-09-10", null), m.get(0));
        assertEquals(new Member("Anabella Zunini", Resolutions.ALTERNATE, "Argentina", "GMC/RES Nº 37/26", null, null,
                "2026-09-10", null), m.get(1));
    }

    @Test
    void aBrokenPageIsReportedAndTheOthersAreStillRead() throws Exception {
        List<PageSpec> specs = PageSpec.parse(Files.readString(PAGES.resolve("pages.json"), StandardCharsets.UTF_8));
        IntlPepParser.Fetcher offline = IntlPepParser.offline(PAGES, specs);
        String first = specs.stream().filter(s -> !s.hub()).findFirst().orElseThrow().fetchUrl();
        IntlPepParser.Result r = new IntPepMercosurParser().convert(specs, url -> {
            if (url.equals(first)) {
                throw new java.io.IOException("HTTP 503");
            }
            return offline.get(url);
        }, Files.createTempDirectory("intpep"), 0);
        assertTrue(r.broken().stream().anyMatch(b -> b.startsWith("SOURCE_BROKEN " + first) && b.contains("HTTP 503")),
                r.message());
        // la Rés. 31/15 reste lue : sans la 51/10, ses 10 membres sont tous en cours
        assertEquals(10, r.persons(), r.message());
        assertEquals("current", one(occupancy(r, "Leopoldo Sahores"), "status"));
    }

    @Test
    @EnabledIfSystemProperty(named = "live", matches = "true")
    void live() throws Exception {
        List<PageSpec> specs = PageSpec.parse(Files.readString(PAGES.resolve("pages.json"), StandardCharsets.UTF_8));
        IntlPepParser.Result r = new IntPepMercosurParser().convert(specs,
                IntlPepParser.http(IntlPepParser.DEFAULT_USER_AGENT), Files.createTempDirectory("intpep-live"), 2000);
        System.out.println(r.message());
        assertTrue(r.persons() > 0, r.message());
    }
}
