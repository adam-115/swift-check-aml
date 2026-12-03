package com.swiftcheck.aml.plugins.depep.ob.bb;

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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.swiftcheck.aml.plugin.Iparser;
import com.swiftcheck.aml.plugin.ParserContext;
import com.swiftcheck.aml.plugin.ParserResult;
import com.swiftcheck.aml.plugin.SourceRecord;
import com.swiftcheck.aml.sdk.CountryNormalizer;
import com.swiftcheck.aml.sdk.FtmDatasetBuilder;
import com.swiftcheck.aml.sdk.FtmEntity;

/**
 * Base du parser des Oberbürgermeister(innen) d'un Land (Story 17 : une page officielle par ville, sur le site de la
 * ville ; copie propre à ce plugin, aucun code partagé avec les autres Länder).
 *
 * <p>Paramètres : {@code pages} (une page par ville : {@code url}, {@code organ} « Ville (Land) », {@code class} B,
 * {@code level} 2 ou 3, {@code rules} facultatives) et {@code rules} (règles communes, appliquées aux pages sans règles
 * propres). Fiches FtM : Person (pays « de »), Position « Oberbürgermeister von Ville (Land) » (topic gov.muni) et
 * Occupancy.
 *
 * <p>À chaque exécution :
 * <ol>
 *   <li>chaque page du paramètre {@code pages} est téléchargée (une fois par adresse sans ancre) et archivée dans le
 *       dossier brut ({@code page-01.html}…) avec son SHA-256 ;</li>
 *   <li>une page en erreur 4xx/5xx, illisible, ou sans aucune personne alors qu'elle devrait en avoir, est notée
 *       {@code SOURCE_BROKEN} et n'arrête pas les autres ;</li>
 *   <li>l'extracteur propre au site ({@link #extract}) lit les personnes de chaque page ;</li>
 *   <li>une personne présente sur plusieurs pages donne une seule fiche, avec une fonction par organe.</li>
 * </ol>
 * Si aucune personne n'est lue, l'exécution échoue : la publication précédente est gardée (aucune donnée active
 * écrasée). Une personne qui disparaît d'une page est gérée par le core (rétention 12 mois, statut COOLING).
 *
 * <p>Notes écrites sur chaque fiche (FtM refuse les propriétés inconnues) : {@code pep_class: D / H} (lettre de la
 * spec), {@code pep_level: 2} (le plus élevé des organes de la personne, 1 étant le plus haut),
 * {@code pep_candidate: true (…)} quand toutes ses fonctions sont dans des groupes consultatifs, et une ligne
 * {@code source: <url> ; extracted_at: <instant UTC> ; sha256: <empreinte du HTML brut>} par page.
 *
 * <p>Si le paramètre de contexte {@code inputFile} est un dossier, les pages y sont lues au lieu du réseau, sous les
 * mêmes noms que dans le dossier brut ({@code page-01.html}…) : tests et relecture d'une exécution archivée.
 */
public abstract class MayorPepParser implements Iparser {

    private static final Logger log = LoggerFactory.getLogger(MayorPepParser.class);

    public static final String TOPIC = "role.pep";
    static final String DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36";

    /** Accès aux pages, remplaçable dans les tests. */
    @FunctionalInterface
    public interface Fetcher {
        byte[] get(String url) throws IOException, InterruptedException;

        /**
         * Page dont le contenu est écrit par JavaScript : en ligne, lue par le service navigateur (HTML rendu) ;
         * hors ligne (tests, relecture), lue comme les autres.
         */
        default byte[] render(String url) throws IOException, InterruptedException {
            return get(url);
        }
    }

    /** Résultat d'une conversion : jeu de données et message d'exécution. */
    public record Result(FtmDatasetBuilder dataset, String message, int persons, List<String> broken) {
    }

    /** Préfixe des identifiants FtM (ex. {@code int-pep-ecb}). */
    protected abstract String idPrefix();

    /** Nom de l'institution, écrit dans {@code organization} des fonctions (ex. « European Central Bank (ECB) »). */
    protected abstract String organization();

    /** Personnes d'une page (jamais null). Une page hub n'est pas passée ici. */
    protected abstract List<Member> extract(Page page);

    @Override
    public ParserResult parse(ParserContext ctx) throws Exception {
        Map<String, String> p = ctx.parameters() == null ? Map.of() : ctx.parameters();
        if (ctx.rawDir() == null) {
            throw new IllegalStateException("Aucun dossier de données brutes.");
        }
        Files.createDirectories(ctx.rawDir());
        Result result = convert(PageSpec.parse(p.get("pages"), p.get("rules")), fetcher(ctx, p), ctx.rawDir(), delay(p));
        result.dataset().writeNdjsonFile(ctx.outputFile());
        return result.dataset().toConversionResult().withMessage(result.message());
    }

    /**
     * Test du parser : relit les pages vers un dossier temporaire (la source archivée n'est pas touchée) et renvoie
     * chaque personne avec l'ID et le nom que Yente doit connaître.
     */
    @Override
    public List<SourceRecord> readSourceRecords(ParserContext ctx) throws Exception {
        Map<String, String> p = ctx.parameters() == null ? Map.of() : ctx.parameters();
        Path tmp = Files.createTempDirectory("obpep-src");
        try {
            Result result = convert(PageSpec.parse(p.get("pages"), p.get("rules")), fetcher(ctx, p), tmp, delay(p));
            List<SourceRecord> records = new ArrayList<>();
            for (FtmEntity e : result.dataset().entities()) {
                if ("Person".equals(e.getSchema())) {
                    records.add(new SourceRecord(e.getId(), "Person", e.getValues("name").iterator().next(),
                            String.join(", ", e.getValues("sourceUrl"))));
                }
            }
            return records;
        } finally {
            try (var walk = Files.walk(tmp)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
            }
        }
    }

    /** Lit les pages, extrait les personnes et écrit le jeu de données. */
    public Result convert(List<PageSpec> specs, Fetcher fetcher, Path rawDir, long delayMs) throws Exception {
        String extractedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
        Map<String, String[]> downloaded = new LinkedHashMap<>(); // url sans ancre -> {fichier, sha256} ou {null, erreur}
        List<String> broken = new ArrayList<>();
        Map<String, Person> persons = new LinkedHashMap<>();
        int pagesRead = 0;

        for (PageSpec spec : specs) {
            String url = spec.fetchUrl();
            String[] got = downloaded.get(url);
            if (got == null) {
                String file = String.format("page-%02d.html", downloaded.size() + 1);
                try {
                    if (!downloaded.isEmpty() && delayMs > 0) {
                        Thread.sleep(delayMs);
                    }
                    byte[] body = spec.render() ? fetcher.render(url) : fetcher.get(url);
                    if (body == null || body.length == 0) {
                        throw new IOException("réponse vide");
                    }
                    Files.write(rawDir.resolve(file), body);
                    got = new String[] {file, sha256(body)};
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw e;
                } catch (Exception e) {
                    got = new String[] {null, e.getMessage()};
                }
                downloaded.put(url, got);
            }
            if (got[0] == null) {
                broken.add("SOURCE_BROKEN " + spec.url() + " : " + got[1]);
                continue;
            }
            pagesRead++;
            if (spec.hub()) {
                continue;
            }
            Path path = rawDir.resolve(got[0]);
            Document doc = isPdf(path) ? new Document(url)
                    : Jsoup.parse(path.toFile(), null, url); // encodage lu dans la page (UTF-8 ou ISO-8859-1)
            Page page = new Page(spec, doc, got[1], got[0], path);
            List<Member> members;
            try {
                members = extract(page);
            } catch (RuntimeException e) {
                log.warn("Lecture impossible de {} : {}", spec.url(), e.toString());
                broken.add("SOURCE_BROKEN " + spec.url() + " : structure illisible (" + e.getMessage() + ")");
                continue;
            }
            if (members.isEmpty()) {
                broken.add("SOURCE_BROKEN " + spec.url() + " : aucune personne lue (structure de la page changée ?)");
                continue;
            }
            for (Member m : members) {
                String key = Names.key(m.name());
                if (key.isEmpty()) {
                    continue;
                }
                persons.computeIfAbsent(key, k -> new Person(m.name())).add(m, page, extractedAt);
            }
        }

        if (persons.isEmpty()) {
            throw new IllegalStateException("Aucune personne lue sur les " + specs.size() + " pages"
                    + (broken.isEmpty() ? "." : " : " + String.join(" ; ", broken)));
        }

        FtmDatasetBuilder dataset = new FtmDatasetBuilder(idPrefix(), TOPIC);
        Map<Integer, Integer> byLevel = new TreeMap<>();
        int candidates = 0;
        int functions = 0;
        for (Map.Entry<String, Person> e : persons.entrySet()) {
            Person person = e.getValue();
            functions += write(e.getKey(), person, dataset);
            byLevel.merge(person.level(), 1, Integer::sum);
            if (person.candidate()) {
                candidates++;
            }
        }
        StringBuilder msg = new StringBuilder(String.format("%d personnes (%d fonctions) lues sur %d pages de %s",
                persons.size(), functions, pagesRead, organization()));
        msg.append(" ; par Level : ").append(byLevel);
        if (candidates > 0) {
            msg.append(" ; ").append(candidates).append(" pep_candidate");
        }
        msg.append('.');
        if (!broken.isEmpty()) {
            msg.append(' ').append(broken.size()).append(" page(s) en erreur : ").append(String.join(" ; ", broken))
                    .append('.');
        }
        return new Result(dataset, msg.toString(), persons.size(), broken);
    }

    private int write(String key, Person p, FtmDatasetBuilder dataset) {
        FtmEntity person = dataset.newEntity("Person", key);
        String name = Names.withoutTitle(p.displayName);
        person.addValue("name", name);
        person.addValue("title", Names.title(p.displayName));
        String[] fl = Names.firstLast(name);
        person.addValue("firstName", fl[0]);
        person.addValue("lastName", fl[1]);
        for (String country : p.countries) {
            person.addValue("country", country);
        }
        if (p.countries.isEmpty()) {
            person.addValue("country", "de");
        }
        Set<String> sources = new LinkedHashSet<>();
        for (Function f : p.functions) {
            person.addValue("position", f.member.ended() ? f.label() + " (" + term(f.member) + ")" : f.label());
            sources.add(f.profileUrl != null ? f.profileUrl : f.page.spec().url());
        }
        sources.forEach(s -> person.addValue("sourceUrl", s));
        Set<String> classes = new LinkedHashSet<>();
        p.functions.forEach(f -> classes.add(f.page.spec().pepClass()));
        classes.forEach(c -> person.addValue("notes", "pep_class: " + c));
        person.addValue("notes", "pep_level: " + p.level());
        if (p.candidate()) {
            person.addValue("notes", "pep_candidate: true (membre d'un groupe consultatif, secteur privé possible : à confirmer)");
        }
        p.evidence.forEach(ev -> person.addValue("notes", ev));
        dataset.addEntity(person);

        int count = 0;
        Set<String> seen = new LinkedHashSet<>();
        for (Function f : p.functions) {
            String start = f.member.startDate();
            if (!seen.add(f.label() + "|" + start + "|" + f.member.endDate())) {
                continue;
            }
            FtmEntity position = dataset.newEntity("Position", f.label());
            position.addValue("name", f.label());
            position.addValue("organization", organization());
            position.addValue("topics", "gov.muni");
            dataset.addEntity(position);

            FtmEntity occ = start == null ? dataset.newEntity("Occupancy", key, f.label())
                    : dataset.newEntity("Occupancy", key, f.label(), start);
            occ.addValue("holder", person.getId());
            occ.addValue("post", position.getId());
            occ.addValue("status", f.member.ended() ? "ended" : "current");
            if (start != null) {
                occ.addValue("startDate", start);
            }
            if (f.member.ended()) {
                occ.addValue("endDate", f.member.endDate());
            }
            String desc = String.join(", ", nonBlank(f.member.institution(), f.member.country()));
            if (!desc.isEmpty()) {
                occ.addValue("description", desc);
            }
            occ.addValue("sourceUrl", f.page.spec().url());
            dataset.addEntity(occ);
            count++;
        }
        return count;
    }

    /** « 2019–2024 », « until 2024 ». */
    private static String term(Member m) {
        return m.startDate() == null ? "until " + m.endDate() : m.startDate() + "–" + m.endDate();
    }

    private static List<String> nonBlank(String... values) {
        List<String> out = new ArrayList<>();
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                out.add(v);
            }
        }
        return out;
    }

    /** Une fonction d'une personne : la personne lue, la page et l'organe. */
    private record Function(Member member, Page page, String profileUrl) {
        String label() {
            String organ = page.spec().organ();
            String role = member.role();
            if (role == null || role.isBlank()) {
                return organ;
            }
            if (organ == null || organ.isBlank() || role.toLowerCase().contains(organ.toLowerCase())) {
                return role;
            }
            return role + " von " + organ;
        }

        int level() {
            return member.level() != null ? member.level() : page.spec().level();
        }
    }

    /** Une personne, avec toutes ses fonctions lues sur les pages du site. */
    private static final class Person {
        private String displayName;
        private final List<Function> functions = new ArrayList<>();
        private final Set<String> countries = new LinkedHashSet<>();
        private final Set<String> evidence = new LinkedHashSet<>();

        Person(String displayName) {
            this.displayName = Names.clean(displayName);
        }

        void add(Member m, Page page, String extractedAt) {
            // Garder la forme du nom qui porte un titre (« Dr. … ») : le titre est isolé à l'écriture.
            if (Names.title(displayName) == null && Names.title(m.name()) != null) {
                displayName = Names.clean(m.name());
            }
            functions.add(new Function(m, page, m.profileUrl()));
            String iso = m.country() == null ? null : iso(m.country());
            if (iso != null) {
                countries.add(iso);
            }
            evidence.add("source: " + page.spec().url() + " ; extracted_at: " + extractedAt + " ; sha256: " + page.sha256());
        }

        int level() {
            return functions.stream().mapToInt(Function::level).min().orElse(4);
        }

        boolean candidate() {
            return functions.stream().allMatch(f -> f.page.spec().candidate());
        }
    }

    /** Code ISO-2 d'un pays écrit en toutes lettres (« Germany », « Allemagne ») ou en code (« DE », « Chairperson GR »). */
    static String iso(String country) {
        String c = Names.clean(country);
        String code = Text.country(c);
        if (code == null) {
            code = CountryNormalizer.toIsoCode(c);
        }
        if (code != null) {
            return code;
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\b([A-Z]{2})$").matcher(c);
        return m.find() ? CountryNormalizer.toIsoCode(m.group(1)) : null;
    }

    // --- Téléchargement -------------------------------------------------------------------------------------------

    private Fetcher fetcher(ParserContext ctx, Map<String, String> p) {
        if (ctx.inputFile() != null && Files.isDirectory(ctx.inputFile())) {
            return offline(ctx.inputFile(), PageSpec.parse(p.get("pages"), p.get("rules")));
        }
        return http(p.getOrDefault("userAgent", DEFAULT_USER_AGENT));
    }

    /** Pages lues dans un dossier, sous les noms donnés à l'archivage (page-01.html dans l'ordre des adresses). */
    public static Fetcher offline(Path dir, List<PageSpec> specs) {
        Map<String, Path> files = new LinkedHashMap<>();
        for (PageSpec s : specs) {
            files.computeIfAbsent(s.fetchUrl(), u -> dir.resolve(String.format("page-%02d.html", files.size() + 1)));
        }
        return url -> {
            Path f = files.get(url);
            if (f == null || !Files.isRegularFile(f)) {
                throw new IOException("page absente du dossier : " + url);
            }
            return Files.readAllBytes(f);
        };
    }

    /**
     * Téléchargement direct uniquement (deux essais). Un site qui refuse l'accès (erreur, page de défi anti-robot) n'est
     * pas contourné : la page est notée SOURCE_BROKEN.
     */
    public static Fetcher http(String userAgent) {
        HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(30)).build();
        return url -> {
            String direct = null;
            for (int attempt = 1; attempt <= 2; attempt++) {
                try {
                    HttpResponse<byte[]> resp = client.send(HttpRequest.newBuilder(URI.create(url))
                                    .timeout(Duration.ofSeconds(90)).header("User-Agent", userAgent)
                                    .header("Accept", "text/html,application/xhtml+xml,application/pdf")
                                    .header("Accept-Language", "de-DE,de;q=0.9").GET().build(),
                            HttpResponse.BodyHandlers.ofByteArray());
                    if (resp.statusCode() == 200) {
                        if (isChallenge(resp.body())) {
                            throw new IOException("page de défi anti-robot (accès refusé, non contourné)");
                        }
                        return resp.body();
                    }
                    direct = "HTTP " + resp.statusCode();
                    if (resp.statusCode() >= 400 && resp.statusCode() < 500) {
                        throw new IOException(direct);
                    }
                } catch (IOException e) {
                    if (e.getMessage() != null && (e.getMessage().startsWith("HTTP 4") || e.getMessage().startsWith("page de défi"))) {
                        throw e;
                    }
                    direct = e.getMessage();
                }
            }
            throw new IOException(direct);
        };
    }

    /** Page de défi anti-robot servie avec un code 200 (Cloudflare « Just a moment… », pare-feu applicatif). */
    static boolean isChallenge(byte[] body) {
        if (body == null || body.length > 60_000) {
            return false;
        }
        String head = new String(body, 0, Math.min(body.length, 8000), StandardCharsets.UTF_8).toLowerCase(java.util.Locale.ROOT);
        return head.contains("<title>just a moment") || head.contains("cf-chl-") || head.contains("attention required! | cloudflare")
                || head.contains("/.enodia/") || head.contains("request rejected");
    }

    private static long delay(Map<String, String> p) {
        try {
            return Long.parseLong(p.getOrDefault("delayMs", "500").trim());
        } catch (NumberFormatException e) {
            return 500;
        }
    }

    /** PDF reconnu à son en-tête (« %PDF »), quelle que soit l'adresse (rm.coe.int n'a pas d'extension). */
    static boolean isPdf(Path file) throws IOException {
        try (var in = Files.newInputStream(file)) {
            byte[] head = in.readNBytes(4);
            return head.length == 4 && head[0] == '%' && head[1] == 'P' && head[2] == 'D' && head[3] == 'F';
        }
    }

    public static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
