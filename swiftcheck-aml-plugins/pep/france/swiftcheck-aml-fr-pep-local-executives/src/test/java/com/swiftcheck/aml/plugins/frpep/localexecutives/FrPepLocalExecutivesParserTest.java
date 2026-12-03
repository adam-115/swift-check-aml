package com.swiftcheck.aml.plugins.frpep.localexecutives;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.swiftcheck.aml.plugin.ParserContext;
import com.swiftcheck.aml.plugin.SourceRecord;
import com.swiftcheck.aml.sdk.FtmDatasetBuilder;
import com.swiftcheck.aml.sdk.FtmEntity;

/**
 * Extraits réels du Répertoire national des élus (11/08/2026) et des populations de l'API Découpage administratif :
 * Lyon et L'Abergement-Clémenciat (maires), Métropole européenne de Lille et une communauté de communes de l'Ain
 * (présidents et un vice-président), conseil départemental de l'Ain, conseil régional Auvergne-Rhône-Alpes, Corse,
 * Métropole de Lyon et Saint-Pierre-et-Miquelon ; maires de Cholet, Annecy et Le Havre (Story 18). Le fichier des
 * populations ne contient que neuf communes : les sommes par département ou région sont donc celles de ces communes.
 * Candidats élus des municipales 2026 (data.gouv.fr) : les lignes réelles de ces maires ; celle d'Antoine Armand
 * (Annecy) donne le 19/09/1991, le RNE le 10/09/1991.
 */
class FrPepLocalExecutivesParserTest {

    @Test
    void keepsOnlyTheHeadsOfCollectivitiesAboveTheThreshold(@TempDir Path rawDir) throws Exception {
        copyFixture(rawDir);
        FtmDatasetBuilder dataset = dataset();

        FrPepLocalExecutivesParser.Report report = new FrPepLocalExecutivesParser().convert(rawDir, 50_000, dataset);

        assertEquals(4, report.mayors(), "Lyon, Le Havre, Annecy, Cholet ; pas L'Abergement-Clémenciat (860)");
        assertEquals(3, report.mayorsWithNuance(), "Annecy : date de naissance différente dans les deux fichiers");
        assertEquals(1, report.epciPresidents(), "Métropole européenne de Lille ; ni le vice-président ni la CC de l'Ain");
        assertEquals(0, report.departmentPresidents(), "Ain : une seule commune dans l'extrait (860 habitants)");
        assertEquals(1, report.regionPresidents(), "Auvergne-Rhône-Alpes : Lyon, Annecy + 2 communes");
        assertEquals(3, report.specialPresidents(), "Corse (assemblée et exécutif) et Métropole de Lyon ; pas Saint-Pierre-et-Miquelon");
        assertEquals(0, dataset.qualityReport().getTotalRejected());
    }

    @Test
    void writesThePersonWithBirthDateAndTheCollectivity(@TempDir Path rawDir) throws Exception {
        copyFixture(rawDir);
        FtmDatasetBuilder dataset = dataset();
        new FrPepLocalExecutivesParser().convert(rawDir, 50_000, dataset);

        FtmEntity mayor = dataset.entities().stream()
                .filter(e -> "Person".equals(e.getSchema()) && e.getValues("position").contains("Maire de Lyon (Rhône)"))
                .findFirst().orElseThrow();
        assertEquals(1, mayor.getValues("birthDate").size());
        assertEquals(1, mayor.getValues("gender").size());
        assertEquals(Set.of("role.pep"), mayor.getValues("topics"));
        FtmEntity position = dataset.entities().stream()
                .filter(e -> "Position".equals(e.getSchema()) && e.getValues("name").contains("Maire de Lyon (Rhône)"))
                .findFirst().orElseThrow();
        assertEquals(Set.of("Lyon"), position.getValues("subnationalArea"));
        assertTrue(position.getValues("topics").contains("gov.muni"));
    }

    @Test
    void theThresholdIsAParameter(@TempDir Path rawDir) throws Exception {
        copyFixture(rawDir);

        FrPepLocalExecutivesParser.Report report = new FrPepLocalExecutivesParser().convert(rawDir, 500, dataset());

        assertEquals(5, report.mayors());
        assertEquals(1, report.departmentPresidents());
        assertEquals(4, report.specialPresidents(), "Saint-Pierre-et-Miquelon (5 194 habitants) au-dessus de 500");
        assertEquals(50_000, FrPepLocalExecutivesParser.minPopulation(Map.of()));
        assertThrows(IllegalArgumentException.class, () -> FrPepLocalExecutivesParser.minPopulation(Map.of("minPopulation", "50k")));
    }

    @Test
    void downloadsTheSixFilesAndListsSourceRecords(@TempDir Path rawDir) throws Exception {
        Map<String, String> params = new HashMap<>();
        FrPepLocalExecutivesParser.FILES.forEach((key, file) -> params.put(key, "https://example.org/" + file));
        FrPepLocalExecutivesParser.NUANCE_FILES.forEach((key, file) -> params.put(key, "https://example.org/" + file));

        FrPepLocalExecutivesParser.download(url -> bytes(url.substring(url.lastIndexOf('/') + 1)), params, rawDir);

        List<SourceRecord> records = new FrPepLocalExecutivesParser()
                .readSourceRecords(new ParserContext("fr_pep_local_executives", null, rawDir, null, Map.of()));
        assertEquals(9, records.size(), "4 maires et 5 présidents");
        assertTrue(Files.exists(rawDir.resolve("candidats-elus-t2.csv")));
        params.remove("epciUrl");
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> FrPepLocalExecutivesParser.download(url -> new byte[0], params, rawDir));
        assertTrue(e.getMessage().contains("epciUrl"));
    }

    @Test
    void withoutNuanceParametersThePreviousFilesAreRemoved(@TempDir Path rawDir) throws Exception {
        copyFixture(rawDir);
        Map<String, String> params = new HashMap<>();
        FrPepLocalExecutivesParser.FILES.forEach((key, file) -> params.put(key, "https://example.org/" + file));

        FrPepLocalExecutivesParser.download(url -> bytes(url.substring(url.lastIndexOf('/') + 1)), params, rawDir);
        FrPepLocalExecutivesParser.Report report = new FrPepLocalExecutivesParser().convert(rawDir, 50_000, dataset());

        assertTrue(Files.notExists(rawDir.resolve("candidats-elus-t1.csv")));
        assertEquals(4, report.mayors());
        assertEquals(0, report.mayorsWithNuance());
    }

    @Test
    void theMayorHasClassBAndLevelByPopulation(@TempDir Path rawDir) throws Exception {
        copyFixture(rawDir);
        FtmDatasetBuilder dataset = dataset();
        new FrPepLocalExecutivesParser().convert(rawDir, 500, dataset);

        assertEquals(Set.of("pep_class: B", "pep_level: 2",
                "nuance: LDVG (Liste divers gauche) – municipales 2026, nuance de la liste"),
                notes(dataset, "Maire de Lyon (Rhône)"));
        assertEquals(Set.of("pep_class: B", "pep_level: 2",
                "nuance: LUC (Liste d'union au centre) – municipales 2026, nuance de la liste"),
                notes(dataset, "Maire du Havre (Seine-Maritime)"));
        assertEquals(Set.of("pep_class: B", "pep_level: 3",
                "nuance: LDVC (Liste divers centre) – municipales 2026, nuance de la liste"),
                notes(dataset, "Maire de Cholet (Maine-et-Loire)"));
        assertEquals(Set.of("pep_class: B", "pep_level: 2"), notes(dataset, "Maire d'Annecy (Haute-Savoie)"),
                "pas de nuance : la date de naissance diffère entre le RNE et les candidats élus");
        assertEquals(Set.of(), notes(dataset, "Maire de L'Abergement-Clémenciat (Ain)"),
                "860 habitants (seuil à 500) : ni Classe ni Level ; élue sans nuance");
    }

    @Test
    void namesTheDepartmentAndTheMayorAsInFrench() {
        assertEquals("Bouches-du-Rhône", FrPepLocalExecutivesParser.placeName("Bouches-Du-Rhône"));
        assertEquals("Côte-d'Or", FrPepLocalExecutivesParser.placeName("Côte-D'Or"));
        assertEquals("Territoire de Belfort", FrPepLocalExecutivesParser.placeName("Territoire De Belfort"));
        assertEquals("Maine-et-Loire", FrPepLocalExecutivesParser.placeName("Maine-Et-Loire"));
        assertEquals("La Réunion", FrPepLocalExecutivesParser.placeName("La Réunion"));
        assertEquals("Aulnay-sous-Bois", FrPepLocalExecutivesParser.placeName("Aulnay-Sous-Bois"));
        assertEquals("Villeneuve-d'Ascq", FrPepLocalExecutivesParser.placeName("Villeneuve-D'Ascq"));
        assertEquals("Issy-les-Moulineaux", FrPepLocalExecutivesParser.placeName("Issy-Les-Moulineaux"));
        assertEquals("La Roche-sur-Yon", FrPepLocalExecutivesParser.placeName("La Roche-Sur-Yon"));
        assertEquals("Maire du Havre", FrPepLocalExecutivesParser.mayorOf("Le Havre"));
        assertEquals("Maire des Abymes", FrPepLocalExecutivesParser.mayorOf("Les Abymes"));
        assertEquals("Maire de La Rochelle", FrPepLocalExecutivesParser.mayorOf("La Rochelle"));
        assertEquals("Maire d'Annecy", FrPepLocalExecutivesParser.mayorOf("Annecy"));
        assertEquals("Maire d'Évry-Courcouronnes", FrPepLocalExecutivesParser.mayorOf("Évry-Courcouronnes"));
        assertEquals("Maire de Haguenau", FrPepLocalExecutivesParser.mayorOf("Haguenau"));
    }

    private static Set<String> notes(FtmDatasetBuilder dataset, String position) {
        return dataset.entities().stream()
                .filter(e -> "Person".equals(e.getSchema()) && e.getValues("position").contains(position))
                .findFirst().orElseThrow(() -> new AssertionError(position)).getValues("notes");
    }

    private static FtmDatasetBuilder dataset() {
        return new FtmDatasetBuilder(FrPepLocalExecutivesParser.ID_PREFIX, FrPepLocalExecutivesParser.TOPIC);
    }

    private static void copyFixture(Path rawDir) throws IOException {
        for (String file : FrPepLocalExecutivesParser.FILES.values()) {
            Files.write(rawDir.resolve(file), bytes(file));
        }
        for (String file : FrPepLocalExecutivesParser.NUANCE_FILES.values()) {
            Files.write(rawDir.resolve(file), bytes(file));
        }
    }

    private static byte[] bytes(String file) throws IOException {
        try (InputStream in = FrPepLocalExecutivesParserTest.class.getResourceAsStream("/rne/" + file)) {
            return in.readAllBytes();
        }
    }
}
