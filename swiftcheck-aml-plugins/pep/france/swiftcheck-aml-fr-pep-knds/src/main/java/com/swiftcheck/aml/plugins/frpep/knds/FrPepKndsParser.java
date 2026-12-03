package com.swiftcheck.aml.plugins.frpep.knds;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.pf4j.Extension;

import com.swiftcheck.aml.plugin.Iparser;
import com.swiftcheck.aml.plugin.ParserContext;
import com.swiftcheck.aml.plugin.ParserResult;
import com.swiftcheck.aml.plugin.SourceRecord;
import com.swiftcheck.aml.sdk.FtmDatasetBuilder;
import com.swiftcheck.aml.sdk.FtmEntity;

/**
 * <b>fr_pep_knds</b> – KNDS N.V. (Story 20, « Dirigeants des entreprises publiques françaises ») : membres du conseil
 * d'administration (Board of Directors), dont le président et le directeur général. Classe E, Level 2.
 *
 * <p>KNDS N.V. est une société de droit néerlandais détenue à parts égales par l'État français et la famille Wegmann ;
 * elle figure au portefeuille de l'APE mais n'a pas de SIREN : elle manque donc à {@code fr_pep_state_enterprises}.
 * Source : la page officielle « Governance – Structure » de knds.com ({@code boardUrl}), section
 * {@code sections.board-of-directors} (une carte par membre : nom, puis fonction s'il en a une). Le comité exécutif
 * de la même page n'est pas repris : ce n'est pas un organe d'administration ou de direction au sens de la story (le
 * directeur général, seul membre commun, est repris par le conseil).
 *
 * <p>Téléchargement direct, jamais de contournement d'un contrôle anti-robot. Une page en erreur ou sans membre
 * lisible fait échouer l'exécution (une seule page) : la publication précédente est gardée. La page est archivée dans
 * le dossier brut ({@code page-01.html}) avec son SHA-256 ; si {@code inputFile} est un dossier, elle y est lue sous ce
 * nom (tests, relecture).
 *
 * <p>Notes écrites sur chaque personne : {@code pep_class: E}, {@code pep_level: 2}, {@code category} et la preuve
 * {@code source: … ; extracted_at: … ; sha256: …}. La page ne dit ni qui représente l'État ni qui représente les
 * salariés : ces deux indicateurs ne sont pas écrits.
 */
@Extension
public class FrPepKndsParser implements Iparser {

    /** Préfixe des identifiants FtM : ne jamais le changer, les alertes y sont rattachées. */
    static final String ID_PREFIX = "fr-pep-knds";
    static final String TOPIC = "role.pep";
    static final String SOE_TOPIC = "gov.soe";
    static final String COMPANY = "KNDS N.V.";
    static final String DEFAULT_BOARD_URL = "https://knds.com/en/about-us/governance/structure";
    static final String USER_AGENT = "SwiftCheck-AML/1.0 (liste PEP France - entreprises publiques)";

    static final String BOARD_SECTION = "[data-section-component=sections.board-of-directors]";
    static final String CHAIR = "Président du conseil d'administration";
    static final String MEMBER = "Membre du conseil d'administration";
    static final String CEO = "Directeur général (CEO)";

    private static final Pattern TITLE = Pattern.compile("^((?:(?:Prof|Dr|Dipl\\.-Ing)\\.?\\s+)+)(.+)$");

    /** Lecture d'une adresse ; remplacée dans les tests. */
    interface Fetcher {
        byte[] get(String url) throws IOException, InterruptedException;
    }

    /** Un membre du conseil lu sur la page. */
    record Member(String name, String title, String role, List<String> functions) {
    }

    /** Résultat d'une conversion. */
    record Result(FtmDatasetBuilder dataset, String message, int persons) {
    }

    @Override
    public ParserResult parse(ParserContext ctx) throws Exception {
        Map<String, String> p = ctx.parameters() == null ? Map.of() : ctx.parameters();
        if (ctx.rawDir() == null) {
            throw new IllegalStateException("Aucun dossier de données brutes.");
        }
        Files.createDirectories(ctx.rawDir());
        Result result = convert(boardUrl(p), fetcher(ctx, p), ctx.rawDir());
        result.dataset().writeNdjsonFile(ctx.outputFile());
        return result.dataset().toConversionResult().withMessage(result.message());
    }

    /** Test du parser : relit la page vers un dossier temporaire et renvoie chaque personne (ID et nom pour Yente). */
    @Override
    public List<SourceRecord> readSourceRecords(ParserContext ctx) throws Exception {
        Map<String, String> p = ctx.parameters() == null ? Map.of() : ctx.parameters();
        Path tmp = Files.createTempDirectory("fr-pep-knds");
        try {
            Result result = convert(boardUrl(p), fetcher(ctx, p), tmp);
            List<SourceRecord> records = new ArrayList<>();
            for (FtmEntity e : result.dataset().entities()) {
                if ("Person".equals(e.getSchema())) {
                    records.add(new SourceRecord(e.getId(), "Person", e.getValues("name").iterator().next(),
                            String.join(", ", e.getValues("position"))));
                }
            }
            return records;
        } finally {
            try (var walk = Files.walk(tmp)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
            }
        }
    }

    static String boardUrl(Map<String, String> p) {
        String v = p.get("boardUrl");
        return v == null || v.isBlank() ? DEFAULT_BOARD_URL : v.trim();
    }

    Result convert(String url, Fetcher fetcher, Path rawDir) throws Exception {
        String extractedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
        byte[] body;
        try {
            body = fetcher.get(url);
            if (body == null || body.length == 0) {
                throw new IOException("réponse vide");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("SOURCE_BROKEN " + url + " : " + e.getMessage(), e);
        }
        Files.write(rawDir.resolve("page-01.html"), body);
        String sha = sha256(body);
        List<Member> members = board(Jsoup.parse(new String(body, StandardCharsets.UTF_8), url));
        if (members.isEmpty()) {
            throw new IllegalStateException("SOURCE_BROKEN " + url + " : aucun membre du conseil lu (structure de la page "
                    + "changée ?)");
        }
        FtmDatasetBuilder dataset = new FtmDatasetBuilder(ID_PREFIX, TOPIC);
        FtmEntity company = company(dataset, url);
        for (Member m : members) {
            write(m, company, url, sha, extractedAt, dataset);
        }
        long executives = members.stream().filter(m -> m.functions().contains(CEO)).count();
        String msg = String.format("%d membres du conseil d'administration de %s (dont %d directeur général).",
                members.size(), COMPANY, executives);
        return new Result(dataset, msg, members.size());
    }

    /** Une carte par membre dans la section du conseil : nom en titre ({@code h3}), fonction éventuelle en dessous. */
    static List<Member> board(Document doc) {
        Map<String, Member> out = new LinkedHashMap<>();
        Element section = doc.selectFirst(BOARD_SECTION);
        if (section == null) {
            return List.of();
        }
        for (Element card : section.select("article")) {
            Element h = card.selectFirst("h3");
            if (h == null) {
                continue;
            }
            String raw = clean(h.text());
            String title = null;
            Matcher t = TITLE.matcher(raw);
            if (t.matches()) {
                title = t.group(1).trim();
                raw = t.group(2).trim();
            }
            if (!looksLikeName(raw)) {
                continue;
            }
            Element p = card.selectFirst("p");
            String role = p == null ? null : clean(p.text());
            role = role == null || role.isEmpty() ? null : role;
            List<String> functions = new ArrayList<>();
            String lower = role == null ? "" : role.toLowerCase(Locale.ROOT);
            functions.add(lower.contains("chair") ? CHAIR : MEMBER);
            if (lower.matches(".*\\bceo\\b.*")) {
                functions.add(CEO);
            }
            out.putIfAbsent(key(raw), new Member(raw, title, role, functions));
        }
        return new ArrayList<>(out.values());
    }

    private static FtmEntity company(FtmDatasetBuilder dataset, String url) {
        FtmEntity org = dataset.newEntity("Company", "company", "knds-nv");
        org.addValue("name", COMPANY);
        org.addValue("alias", "KNDS");
        org.addValue("jurisdiction", "nl");
        org.addValue("description", "Société de droit néerlandais détenue à 50 % par l'État français (portefeuille de "
                + "l'Agence des participations de l'État)");
        org.addValue("topics", SOE_TOPIC);
        org.addValue("sourceUrl", url);
        dataset.addEntity(org);
        return org;
    }

    private static void write(Member m, FtmEntity company, String url, String sha, String extractedAt,
            FtmDatasetBuilder dataset) {
        String key = key(m.name());
        String[] fl = firstLast(m.name());
        FtmEntity person = dataset.newEntity("Person", key);
        person.addValue("name", m.name());
        person.addValue("title", m.title());
        person.addValue("firstName", fl[0]);
        person.addValue("lastName", fl[1]);
        person.addValue("topics", TOPIC);
        person.addValue("sourceUrl", url);
        person.addValue("notes", "pep_class: E");
        person.addValue("notes", "pep_level: 2");
        person.addValue("notes", "category: membre du conseil");
        if (m.functions().contains(CEO)) {
            person.addValue("notes", "category: dirigeant");
        }
        person.addValue("notes", "source: " + url + " ; extracted_at: " + extractedAt + " ; sha256: " + sha);
        for (String f : m.functions()) {
            person.addValue("position", f + " – " + COMPANY);
        }
        dataset.addEntity(person);

        for (String f : m.functions()) {
            FtmEntity position = dataset.newEntity("Position", "knds-nv", f);
            position.addValue("name", f + " – " + COMPANY);
            position.addValue("organization", COMPANY);
            position.addValue("topics", SOE_TOPIC);
            dataset.addEntity(position);

            FtmEntity occupancy = dataset.newEntity("Occupancy", key, "knds-nv", f);
            occupancy.addValue("holder", person.getId());
            occupancy.addValue("post", position.getId());
            occupancy.addValue("status", "current");
            occupancy.addValue("description", m.role());
            occupancy.addValue("sourceUrl", url);
            dataset.addEntity(occupancy);

            FtmEntity directorship = dataset.newEntity("Directorship", key, "knds-nv", f, "board");
            directorship.addValue("director", person.getId());
            directorship.addValue("organization", company.getId());
            directorship.addValue("role", f);
            dataset.addEntity(directorship);
        }
    }

    // --- Noms ----------------------------------------------------------------------------------------------------

    static String clean(String s) {
        return s == null ? "" : s.replace(' ', ' ').replaceAll("\\s+", " ").trim();
    }

    private static final Set<String> PARTICLES = Set.of("de", "du", "des", "d'", "la", "le", "von", "van", "der", "zu");

    /** 2 à 6 mots, chacun avec une majuscule initiale sauf les particules (« Benoît Laroche de Roussane »). */
    static boolean looksLikeName(String s) {
        String[] words = s.split(" ");
        if (words.length < 2 || words.length > 6 || s.length() > 60 || s.matches(".*[0-9,;:()@/].*")) {
            return false;
        }
        for (String w : words) {
            if (!PARTICLES.contains(w.toLowerCase(Locale.ROOT)) && !Character.isUpperCase(w.charAt(0))) {
                return false;
            }
        }
        return Character.isUpperCase(s.charAt(0));
    }

    /** Prénom (premier mot) et nom (le reste : « Laroche de Roussane »). */
    static String[] firstLast(String name) {
        int sp = name.indexOf(' ');
        return sp < 0 ? new String[] {null, name} : new String[] {name.substring(0, sp), name.substring(sp + 1)};
    }

    /** Clé d'identité : nom sans accents ni ponctuation. */
    static String key(String name) {
        return java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z]+", " ").trim();
    }

    // --- Téléchargement ------------------------------------------------------------------------------------------

    private static Fetcher fetcher(ParserContext ctx, Map<String, String> p) {
        if (ctx.inputFile() != null && Files.isDirectory(ctx.inputFile())) {
            Path f = ctx.inputFile().resolve("page-01.html");
            return url -> {
                if (!Files.isRegularFile(f)) {
                    throw new IOException("page absente du dossier : " + f);
                }
                return Files.readAllBytes(f);
            };
        }
        String ua = p.get("userAgent");
        return http(ua == null || ua.isBlank() ? USER_AGENT : ua.trim());
    }

    /** Téléchargement direct, deux essais ; une réponse autre que 200 est une erreur (pas de contournement). */
    static Fetcher http(String userAgent) {
        HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(30)).build();
        return url -> {
            IOException last = null;
            for (int attempt = 1; attempt <= 2; attempt++) {
                try {
                    HttpResponse<byte[]> resp = client.send(HttpRequest.newBuilder(URI.create(url))
                            .timeout(Duration.ofSeconds(60)).header("User-Agent", userAgent)
                            .header("Accept", "text/html,application/xhtml+xml").GET().build(),
                            HttpResponse.BodyHandlers.ofByteArray());
                    if (resp.statusCode() == 200) {
                        return resp.body();
                    }
                    last = new IOException("HTTP " + resp.statusCode());
                    if (resp.statusCode() >= 400 && resp.statusCode() < 500) {
                        break;
                    }
                } catch (IOException e) {
                    last = e;
                }
            }
            throw last;
        };
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
