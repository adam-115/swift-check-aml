package com.swiftcheck.aml.plugins.frpep.localexecutives;

import static com.swiftcheck.aml.sdk.DateNormalizer.toIsoDate;
import static com.swiftcheck.aml.sdk.TextUtils.joinNonBlank;
import static com.swiftcheck.aml.sdk.TextUtils.toFtmGender;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.pf4j.Extension;

import com.swiftcheck.aml.plugin.Iparser;
import com.swiftcheck.aml.plugin.ParserContext;
import com.swiftcheck.aml.plugin.ParserResult;
import com.swiftcheck.aml.plugin.SourceRecord;
import com.swiftcheck.aml.sdk.CsvRecordReader;
import com.swiftcheck.aml.sdk.CsvRow;
import com.swiftcheck.aml.sdk.FtmDatasetBuilder;
import com.swiftcheck.aml.sdk.FtmEntity;

/**
 * <b>fr_pep_local_executives</b> – dirigeants des collectivités territoriales d'au moins 50 000 habitants : maires,
 * présidents d'intercommunalité, de conseil départemental, de conseil régional et des collectivités à statut
 * particulier (catégorie FR-AMLR ; règlement (UE) 2024/1624, applicable le 10 juillet 2027).
 *
 * <p>Sources (data.gouv.fr, Licence ouverte) : le Répertoire national des élus du ministère de l'Intérieur, un fichier
 * CSV par mandat (séparateur {@code ;}, UTF-8), et les populations municipales Insee des communes, via l'API
 * Découpage administratif (voir {@link Populations}). Type {@code PLUGIN_MANAGED} : six fichiers, que le plugin
 * télécharge et dépose dans {@code rawDir}. Paramètres :
 * <pre>{@code
 * {"populationsUrl": "https://geo.api.gouv.fr/communes?fields=code,nom,population,codeDepartement,codeRegion,codeEpci&format=json",
 *  "mayorsUrl": "…/elus-maires-mai.csv", "epciUrl": "…/elus-conseillers-communautaires-epci.csv",
 *  "departmentsUrl": "…/elus-conseillers-departementaux-cd.csv", "regionsUrl": "…/elus-conseillers-regionaux-cr.csv",
 *  "specialUrl": "…/elus-membres-assemblee-ma.csv", "minPopulation": "50000",
 *  "nuanceRound1Url": "https://www.data.gouv.fr/api/1/datasets/r/bc9bca84-beb4-4525-b79a-23ecca48d86e",
 *  "nuanceRound2Url": "https://www.data.gouv.fr/api/1/datasets/r/ddd5a822-0cb1-4ebd-9da3-193411ab4d30"}
 * }</pre>
 *
 * <p>Seul le chef de l'exécutif est repris (maire, président), pas les adjoints ni les vice-présidents. Le RNE donne
 * la date de naissance : l'ID est le nom, le prénom et la date de naissance, comme dans les autres parsers.
 *
 * <p>Maires (Story 18) : fonction « Maire de Lyon (Rhône) » ; notes {@code pep_class: B} et {@code pep_level: 2}
 * (100 000 habitants ou plus) ou {@code 3} (50 000 à 100 000) ; nuance de la liste aux municipales 2026, d'après les
 * fichiers facultatifs des candidats élus ({@code nuanceRound1Url}, {@code nuanceRound2Url}), rapprochés du RNE sur
 * le nom, le prénom, la date de naissance et la commune.
 */
@Extension
public class FrPepLocalExecutivesParser implements Iparser {

    /** Préfixe des identifiants FtM : ne jamais le changer, les alertes y sont rattachées. */
    static final String ID_PREFIX = "fr-pep-local-executives";

    /** Catégorie de risque ajoutée à chaque personne. */
    static final String TOPIC = "role.pep";

    static final long DEFAULT_MIN_POPULATION = 50_000;

    private static final String USER_AGENT = "SwiftCheck-AML/1.0 (liste PEP France - executifs locaux)";

    /** Paramètre d'adresse → fichier déposé dans {@code rawDir}. */
    static final Map<String, String> FILES = new LinkedHashMap<>();
    static {
        FILES.put("populationsUrl", "populations.json");
        FILES.put("mayorsUrl", "maires.csv");
        FILES.put("epciUrl", "epci.csv");
        FILES.put("departmentsUrl", "departements.csv");
        FILES.put("regionsUrl", "regions.csv");
        FILES.put("specialUrl", "collectivites.csv");
    }

    /**
     * Fichiers facultatifs : candidats élus des municipales 2026 (ministère de l'Intérieur, data.gouv.fr), un par tour,
     * pour la nuance de la liste du maire. Sans ces paramètres, aucune nuance n'est écrite.
     */
    static final Map<String, String> NUANCE_FILES = new LinkedHashMap<>();
    static {
        NUANCE_FILES.put("nuanceRound1Url", "candidats-elus-t1.csv");
        NUANCE_FILES.put("nuanceRound2Url", "candidats-elus-t2.csv");
    }

    /**
     * Grille officielle des nuances de listes des municipales 2026 (ministère de l'Intérieur, « Rappel nuances »,
     * resultats-elections.interieur.gouv.fr/municipales2026/referentiel.html ; circulaire du 2 février 2026).
     */
    static final Map<String, String> NUANCES = Map.ofEntries(
            Map.entry("LEXG", "Liste d'extrême-gauche"), Map.entry("LFI", "Liste de La France insoumise"),
            Map.entry("LCOM", "Liste du Parti communiste français"), Map.entry("LSOC", "Liste du Parti socialiste"),
            Map.entry("LVEC", "Liste Les Ecologistes"), Map.entry("LUG", "Liste d'union à gauche"),
            Map.entry("LDVG", "Liste divers gauche"), Map.entry("LECO", "Liste écologiste"),
            Map.entry("LREG", "Liste régionaliste"), Map.entry("LDIV", "Liste Divers"),
            Map.entry("LREN", "Liste Renaissance"), Map.entry("LMDM", "Liste Mouvement démocrate (MoDem)"),
            Map.entry("LHOR", "Liste Horizons"), Map.entry("LUDI", "Liste de l'Union des Démocrates et des Indépendants"),
            Map.entry("LUC", "Liste d'union au centre"), Map.entry("LDVC", "Liste divers centre"),
            Map.entry("LLR", "Liste des Républicains"), Map.entry("LUD", "Liste d'union à droite"),
            Map.entry("LDVD", "Liste divers droite"), Map.entry("LDSV", "Liste de droite souverainiste"),
            Map.entry("LUDR", "Liste d'union des droites pour la République"),
            Map.entry("LRN", "Liste du Rassemblement National"), Map.entry("LREC", "Liste Reconquête !"),
            Map.entry("LUXD", "Liste d'union à l'extrême-droite"), Map.entry("LEXD", "Liste d'extrême droite"));

    /** Seuil du Level 2 (Classe B) : maire d'une commune de 100 000 habitants ou plus ; Level 3 entre 50 000 et 100 000. */
    static final long LEVEL_2_POPULATION = 100_000;

    /** Lecture d'une adresse ; remplacée dans les tests. */
    interface Fetcher {
        byte[] get(String url) throws IOException, InterruptedException;
    }

    /** Un dirigeant gardé. */
    record Executive(String lastName, String firstName, String sex, String birthDate, String function,
            String collectivity, String collectivityCode, long population, String startDate, String topic,
            String area, String nuance) {

        Executive withNuance(String code) {
            return new Executive(lastName, firstName, sex, birthDate, function, collectivity, collectivityCode, population,
                    startDate, topic, area, code);
        }
    }

    /** Bilan, pour le message de l'exécution. */
    record Report(int mayors, int epciPresidents, int departmentPresidents, int regionPresidents, int specialPresidents,
            long minPopulation, int mayorsWithNuance) {

        String message() {
            return String.format("Collectivités de %d habitants ou plus : %d maires (%d avec la nuance des municipales "
                    + "2026), %d présidents d'intercommunalité, %d présidents de conseil départemental, %d présidents de "
                    + "conseil régional, %d présidents de collectivité à statut particulier.", minPopulation, mayors,
                    mayorsWithNuance, epciPresidents, departmentPresidents, regionPresidents, specialPresidents);
        }
    }

    @Override
    public ParserResult parse(ParserContext ctx) throws Exception {
        Map<String, String> p = ctx.parameters() == null ? Map.of() : ctx.parameters();
        download(httpFetcher(), p, ctx.rawDir());
        FtmDatasetBuilder dataset = new FtmDatasetBuilder(ID_PREFIX, TOPIC);
        Report report = convert(ctx.rawDir(), minPopulation(p), dataset);
        dataset.writeNdjsonFile(ctx.outputFile());
        return dataset.toConversionResult().withMessage(report.message());
    }

    /** Test du parser : chaque dirigeant gardé, avec l'ID et le nom que Yente doit connaître (sans réseau). */
    @Override
    public List<SourceRecord> readSourceRecords(ParserContext ctx) throws Exception {
        Map<String, String> p = ctx.parameters() == null ? Map.of() : ctx.parameters();
        FtmDatasetBuilder dataset = new FtmDatasetBuilder(ID_PREFIX, TOPIC);
        convert(ctx.rawDir(), minPopulation(p), dataset);
        List<SourceRecord> records = new ArrayList<>();
        for (FtmEntity e : dataset.entities()) {
            if ("Person".equals(e.getSchema())) {
                records.add(new SourceRecord(e.getId(), "Person", e.getValues("name").iterator().next(),
                        String.join(", ", e.getValues("position"))));
            }
        }
        return records;
    }

    static void download(Fetcher fetcher, Map<String, String> p, Path rawDir) throws IOException, InterruptedException {
        Files.createDirectories(rawDir);
        for (Map.Entry<String, String> file : FILES.entrySet()) {
            String url = p.get(file.getKey());
            if (url == null || url.isBlank()) {
                throw new IllegalStateException("Paramètre « " + file.getKey() + " » manquant dans la configuration du "
                        + "parser (voir le README du plugin).");
            }
            Files.write(rawDir.resolve(file.getValue()), fetcher.get(url.trim()));
        }
        for (Map.Entry<String, String> file : NUANCE_FILES.entrySet()) {
            String url = p.get(file.getKey());
            Path target = rawDir.resolve(file.getValue());
            if (url == null || url.isBlank()) {
                Files.deleteIfExists(target);          // pas de nuance d'une exécution précédente
            } else {
                Files.write(target, fetcher.get(url.trim()));
            }
        }
    }

    /** Lit les six fichiers de {@code rawDir} et écrit les dirigeants. Séparé de {@link #parse} pour les tests. */
    Report convert(Path rawDir, long minPopulation, FtmDatasetBuilder dataset) throws Exception {
        Populations pop = Populations.read(file(rawDir, "populationsUrl"));
        List<Executive> mayors = new ArrayList<>();
        CsvRecordReader.readEach(file(rawDir, "mayorsUrl"), ';', row -> {
            long n = pop.commune(row.get("Code de la commune"));
            if (n >= minPopulation) {
                // département (« Bouches-Du-Rhône » dans le RNE) ; à défaut la collectivité (Martinique, Guyane…)
                String dept = row.get("Libellé du département");
                String area = placeName(dept == null || dept.isBlank()
                        ? row.get("Libellé de la collectivité à statut particulier") : dept);
                // commune : « Aix-En-Provence » dans le RNE → « Aix-en-Provence »
                Executive e = executive(row, "Maire", placeName(row.get("Libellé de la commune")), row.get("Code de la commune"), n,
                        row.get("Date de début de la fonction"), "gov.muni");
                mayors.add(new Executive(e.lastName(), e.firstName(), e.sex(), e.birthDate(), e.function(),
                        e.collectivity(), e.collectivityCode(), n, e.startDate(), e.topic(), area, null));
            }
        });
        Map<String, String> nuances = nuances(rawDir, mayors);
        mayors.replaceAll(m -> m.withNuance(nuances.get(nuanceKey(m.lastName(), m.firstName(), m.birthDate(),
                m.collectivityCode()))));
        List<Executive> epci = presidents(file(rawDir, "epciUrl"), "Président du conseil communautaire",
                "Libellé de l'EPCI", "N° SIREN", pop::epci, minPopulation, "gov.muni");
        List<Executive> departments = presidents(file(rawDir, "departmentsUrl"), "Président du conseil départemental",
                "Libellé du département", "Code du département", pop::department, minPopulation, "gov.state");
        List<Executive> regions = presidents(file(rawDir, "regionsUrl"), "Président du conseil régional",
                "Libellé de la région", "Code de la région", pop::region, minPopulation, "gov.state");
        List<Executive> special = new ArrayList<>();
        CsvRecordReader.readEach(file(rawDir, "specialUrl"), ';', row -> {
            String function = row.get("Libellé de la fonction");
            String code = row.get("Code de la collectivité à statut particulier");
            if (function != null && function.startsWith("Président de l'") && code != null
                    && pop.specialCollectivity(code) >= minPopulation) {
                special.add(executive(row, function, row.get("Libellé de la collectivité à statut particulier"), code,
                        pop.specialCollectivity(code), row.get("Date de début de la fonction"), "gov.state"));
            }
        });
        if (mayors.isEmpty()) {
            throw new IllegalStateException("Aucun maire d'une commune de " + minPopulation + " habitants ou plus : "
                    + "fichiers incomplets ou format changé.");
        }
        for (List<Executive> list : List.of(mayors, epci, departments, regions, special)) {
            list.forEach(e -> write(e, dataset));
        }
        return new Report(mayors.size(), epci.size(), departments.size(), regions.size(), special.size(), minPopulation,
                (int) mayors.stream().filter(m -> m.nuance() != null).count());
    }

    /**
     * Nuance de la liste de chaque maire, d'après les candidats élus des municipales 2026 (premier puis second tour) :
     * même nom, prénom, date de naissance et commune. Seules les lignes des maires gardés sont retenues.
     */
    static Map<String, String> nuances(Path rawDir, List<Executive> mayors) throws Exception {
        java.util.Set<String> wanted = new java.util.HashSet<>();
        mayors.forEach(m -> wanted.add(nuanceKey(m.lastName(), m.firstName(), m.birthDate(), m.collectivityCode())));
        Map<String, String> out = new java.util.HashMap<>();
        for (String name : NUANCE_FILES.values()) {
            Path f = rawDir.resolve(name);
            if (!Files.exists(f)) {
                continue;
            }
            CsvRecordReader.readEach(f, ';', row -> {
                String key = nuanceKey(row.get("NOMPSN"), row.get("PREPSN"), toIsoDate(row.get("DATNAIPSN")), row.get("CODCOM"));
                String code = row.get("CODE_NUANCE_DE_LISTE");
                if (wanted.contains(key) && code != null && !code.isBlank()) {
                    out.put(key, code.trim());
                }
            });
        }
        return out;
    }

    /** Clé de rapprochement RNE / candidats élus : nom et prénom sans accents ni ponctuation, naissance, commune. */
    static String nuanceKey(String lastName, String firstName, String birthDate, String commune) {
        return fold(lastName) + "|" + fold(firstName) + "|" + birthDate + "|" + (commune == null ? "" : commune.trim());
    }

    private static String fold(String s) {
        return s == null ? "" : java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toUpperCase(java.util.Locale.ROOT).replaceAll("[^A-Z]+", " ").trim();
    }

    private static final java.util.regex.Pattern PARTICLE =
            java.util.regex.Pattern.compile("(?<=[- ])(Du|De|Des|Et|La|Le|Les|Sur|Sous|En|Aux)(?=[- ])|(?<=[- ])(D'|L')(?=\\p{L})");

    /**
     * Nom de lieu du RNE à la française : « Bouches-Du-Rhône » → « Bouches-du-Rhône », « Côte-D'Or » → « Côte-d'Or »,
     * « Territoire De Belfort » → « Territoire de Belfort », « Aulnay-Sous-Bois » → « Aulnay-sous-Bois ».
     */
    static String placeName(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        // particule en minuscules, sauf en tête (« La Réunion »)
        java.util.regex.Matcher m = PARTICLE.matcher(raw.trim());
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            m.appendReplacement(sb, m.group().toLowerCase(java.util.Locale.ROOT));
        }
        return m.appendTail(sb).toString();
    }

    /**
     * « Maire de Lyon », « Maire d'Annecy », « Maire du Havre », « Maire des Abymes ». Pas d'élision devant « H »
     * (Haguenau : h aspiré).
     */
    static String mayorOf(String commune) {
        if (commune.startsWith("Le ")) {
            return "Maire du " + commune.substring(3);
        }
        if (commune.startsWith("Les ")) {
            return "Maire des " + commune.substring(4);
        }
        String first = java.text.Normalizer.normalize(commune.substring(0, 1), java.text.Normalizer.Form.NFD).substring(0, 1);
        return ("AEIOUYaeiouy".contains(first) ? "Maire d'" : "Maire de ") + commune;
    }

    private interface PopulationOf {
        long of(String code);
    }

    /** Lignes dont la fonction est exactement {@code function}, pour une collectivité assez peuplée. */
    private static List<Executive> presidents(Path csv, String function, String labelColumn, String codeColumn,
            PopulationOf population, long minPopulation, String topic) throws Exception {
        List<Executive> list = new ArrayList<>();
        CsvRecordReader.readEach(csv, ';', row -> {
            long n = population.of(row.get(codeColumn));
            if (function.equals(row.get("Libellé de la fonction")) && n >= minPopulation) {
                list.add(executive(row, function, row.get(labelColumn), row.get(codeColumn), n,
                        row.get("Date de début de la fonction"), topic));
            }
        });
        return list;
    }

    private static Executive executive(CsvRow row, String function, String collectivity, String code, long population,
            String start, String topic) {
        return new Executive(row.get("Nom de l'élu"), row.get("Prénom de l'élu"), row.get("Code sexe"),
                toIsoDate(row.get("Date de naissance")), function, collectivity, code, population, toIsoDate(start), topic,
                null, null);
    }

    /** Fonction écrite : « Maire de Marseille (Bouches-du-Rhône) » ; « Président du conseil régional – … » sinon. */
    static String title(Executive e) {
        if ("Maire".equals(e.function())) {
            return mayorOf(e.collectivity()) + (e.area() == null ? "" : " (" + e.area() + ")");
        }
        return e.function() + " – " + e.collectivity();
    }

    private static void write(Executive e, FtmDatasetBuilder dataset) {
        String title = title(e);

        // ID = nom + prénom + date de naissance : le RNE ne donne pas d'identifiant d'élu
        FtmEntity person = dataset.newEntity("Person", e.lastName(), e.firstName(), e.birthDate());
        person.addValue("name", joinNonBlank(" ", e.firstName(), e.lastName()));
        person.addValue("firstName", e.firstName());
        person.addValue("lastName", e.lastName());
        person.addValue("birthDate", e.birthDate());
        person.addValue("gender", toFtmGender(e.sex()));                       // « F » → female
        person.addValue("country", "fr");
        person.addValue("position", title);
        if ("Maire".equals(e.function()) && e.population() >= DEFAULT_MIN_POPULATION) {
            // Classe B (élus) ; Level 2 à partir de 100 000 habitants, 3 entre 50 000 et 100 000 (Story 18). Les
            // communes plus petites (couche fr_pep_local_executives_all) n'ont ni Classe ni Level.
            person.addValue("notes", "pep_class: B");
            person.addValue("notes", "pep_level: " + (e.population() >= LEVEL_2_POPULATION ? 2 : 3));
        }
        if (e.nuance() != null) {
            // nuance attribuée à la liste par le ministère de l'Intérieur : ce n'est pas l'appartenance à un parti
            String label = NUANCES.get(e.nuance());
            person.addValue("notes", "nuance: " + e.nuance() + (label == null ? "" : " (" + label + ")")
                    + " – municipales 2026, nuance de la liste");
        }
        dataset.addEntity(person);

        FtmEntity position = dataset.newEntity("Position", e.function(), e.collectivityCode());
        position.addValue("name", title);
        position.addValue("country", "fr");
        position.addValue("subnationalArea", e.collectivity());
        position.addValue("description", "Collectivité de " + e.population() + " habitants (population municipale Insee)");
        position.addValue("topics", e.topic());
        position.addValue("topics", "gov.executive");
        dataset.addEntity(position);

        FtmEntity occupancy = dataset.newEntity("Occupancy", e.lastName(), e.firstName(), e.birthDate(), e.function(),
                e.collectivityCode());
        occupancy.addValue("holder", person.getId());
        occupancy.addValue("post", position.getId());
        occupancy.addValue("startDate", e.startDate());
        occupancy.addValue("status", "current");
        dataset.addEntity(occupancy);
    }

    private static Path file(Path rawDir, String key) {
        Path path = rawDir.resolve(FILES.get(key));
        if (!Files.exists(path)) {
            throw new IllegalStateException(FILES.get(key) + " absent de " + rawDir + " : le téléchargement n'a pas eu lieu.");
        }
        return path;
    }

    static long minPopulation(Map<String, String> p) {
        String value = p.get("minPopulation");
        if (value == null || value.isBlank()) {
            return DEFAULT_MIN_POPULATION;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Paramètre « minPopulation » invalide : « " + value + " » (nombre attendu).");
        }
    }

    private static Fetcher httpFetcher() {
        HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(30))
                .build();
        return url -> {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(5))
                    .header("User-Agent", USER_AGENT).GET().build();
            HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw new IOException("HTTP " + response.statusCode() + " : " + url);
            }
            return response.body();
        };
    }
}
