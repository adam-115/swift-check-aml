package com.swiftcheck.aml.plugins.frpep.cdc;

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
 * <b>fr_pep_cdc</b> – Caisse des Dépôts (Story 20, « Dirigeants des entreprises publiques françaises ») : membres de la
 * Commission de surveillance, directeur général et directeurs généraux délégués. Classe E, Level 2.
 *
 * <p>La Caisse des Dépôts n'a aucun dirigeant inscrit au registre des entreprises (SIREN 180020026) : elle manque donc
 * à {@code fr_pep_state_enterprises}. Sources, deux pages officielles de caissedesdepots.fr :
 * <ul>
 *   <li>{@code commissionUrl} : la Commission de surveillance, chaque membre étant un lien vers sa fiche suivi de sa
 *       qualité (« Estelle Le Bihan, Représentante du personnel de la Caisse des Dépôts élue par le CMIC ») ;</li>
 *   <li>{@code executiveUrl} : le comité exécutif, dont seuls le directeur général et les directeurs généraux délégués
 *       sont repris (les autres membres ne sont pas membres d'un organe de direction au sens de la story).</li>
 * </ul>
 *
 * <p>Téléchargement direct, 2 s entre deux pages ({@code delayMs}), jamais de contournement d'un contrôle anti-robot.
 * Une page en erreur ou sans personne lisible est notée {@code SOURCE_BROKEN} et n'arrête pas l'autre ; si aucune
 * personne n'est lue, l'exécution échoue et la publication précédente est gardée. Chaque page est archivée dans le
 * dossier brut ({@code page-01.html}, {@code page-02.html}) avec son SHA-256. Si {@code inputFile} est un dossier, les
 * pages y sont lues sous ces noms (tests, relecture).
 *
 * <p>Notes écrites sur chaque personne : {@code pep_class: E}, {@code pep_level: 2}, {@code category} (membre du
 * conseil ou dirigeant), {@code employee_director}, {@code state_representative}, {@code state_appointed} pour une
 * personnalité qualifiée nommée par l'État, et la preuve {@code source: … ; extracted_at: … ; sha256: …}.
 */
@Extension
public class FrPepCdcParser implements Iparser {

    /** Préfixe des identifiants FtM : ne jamais le changer, les alertes y sont rattachées. */
    static final String ID_PREFIX = "fr-pep-cdc";
    static final String TOPIC = "role.pep";
    static final String SOE_TOPIC = "gov.soe";
    static final String COMPANY = "Caisse des Dépôts";
    static final String SIREN = "180020026";

    static final String DEFAULT_COMMISSION_URL =
            "https://www.caissedesdepots.fr/nous-connaitre/notre-fonctionnement/la-commission-de-surveillance";
    static final String DEFAULT_EXECUTIVE_URL =
            "https://www.caissedesdepots.fr/nous-connaitre/notre-fonctionnement/le-comite-executif";
    static final String USER_AGENT = "SwiftCheck-AML/1.0 (liste PEP France - entreprises publiques)";

    static final String BOARD = "membre du conseil";
    static final String EXECUTIVE = "dirigeant";

    private static final Pattern EMPLOYEE = Pattern.compile("(?i)représentante? du personnel|représentant(e)? des salariés");
    private static final Pattern STATE_REPRESENTATIVE =
            Pattern.compile("(?i)représentante? (de l['’][ÉE]tat|du directeur général du Trésor)");
    private static final Pattern STATE_APPOINTED = Pattern.compile("(?i)nommée? par l['’][ÉE]tat");
    private static final Pattern GENERAL_MANAGER =
            Pattern.compile("(?i)^(directeur général du groupe|directeur général délégué|directrice générale déléguée)\\b.*");

    /**
     * Liens de personnes : dans une liste ou dans le paragraphe d'en-tête ({@code p.chapo}) du contenu éditorial.
     * L'adresse du lien n'est pas fiable (« /jean-francois-husson » à côté de « /notre-commission-de-surveillance/… »).
     */
    static final String PERSON_LINKS = ".ck-content li > a, .ck-content p.chapo > a";

    /** Lecture d'une adresse ; remplacée dans les tests. */
    interface Fetcher {
        byte[] get(String url) throws IOException, InterruptedException;
    }

    /** Une fonction lue sur une page. */
    record Member(String name, String function, String detail, String category, String url, String sha256) {
    }

    /** Résultat d'une conversion. */
    record Result(FtmDatasetBuilder dataset, String message, int persons, List<String> broken) {
    }

    @Override
    public ParserResult parse(ParserContext ctx) throws Exception {
        Map<String, String> p = ctx.parameters() == null ? Map.of() : ctx.parameters();
        if (ctx.rawDir() == null) {
            throw new IllegalStateException("Aucun dossier de données brutes.");
        }
        Files.createDirectories(ctx.rawDir());
        Result result = convert(pages(p), fetcher(ctx, p), ctx.rawDir(), delay(p));
        result.dataset().writeNdjsonFile(ctx.outputFile());
        return result.dataset().toConversionResult().withMessage(result.message());
    }

    /** Test du parser : relit les pages vers un dossier temporaire et renvoie chaque personne (ID et nom pour Yente). */
    @Override
    public List<SourceRecord> readSourceRecords(ParserContext ctx) throws Exception {
        Map<String, String> p = ctx.parameters() == null ? Map.of() : ctx.parameters();
        Path tmp = Files.createTempDirectory("fr-pep-cdc");
        try {
            Result result = convert(pages(p), fetcher(ctx, p), tmp, delay(p));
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

    /** Adresses des deux pages, dans l'ordre d'archivage (page-01 : commission, page-02 : comité exécutif). */
    static List<String> pages(Map<String, String> p) {
        return List.of(value(p, "commissionUrl", DEFAULT_COMMISSION_URL), value(p, "executiveUrl", DEFAULT_EXECUTIVE_URL));
    }

    Result convert(List<String> urls, Fetcher fetcher, Path rawDir, long delayMs) throws Exception {
        String extractedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
        List<String> broken = new ArrayList<>();
        Map<String, List<Member>> persons = new LinkedHashMap<>();
        for (int i = 0; i < urls.size(); i++) {
            String url = urls.get(i);
            String file = String.format("page-%02d.html", i + 1);
            byte[] body;
            try {
                if (i > 0 && delayMs > 0) {
                    Thread.sleep(delayMs);
                }
                body = fetcher.get(url);
                if (body == null || body.length == 0) {
                    throw new IOException("réponse vide");
                }
                Files.write(rawDir.resolve(file), body);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw e;
            } catch (Exception e) {
                broken.add("SOURCE_BROKEN " + url + " : " + e.getMessage());
                continue;
            }
            Document doc = Jsoup.parse(new String(body, StandardCharsets.UTF_8), url);
            String sha = sha256(body);
            List<Member> members = i == 0 ? commission(doc, url, sha) : executive(doc, url, sha);
            if (members.isEmpty()) {
                broken.add("SOURCE_BROKEN " + url + " : aucune personne lue (structure de la page changée ?)");
                continue;
            }
            for (Member m : members) {
                persons.computeIfAbsent(key(m.name()), k -> new ArrayList<>()).add(m);
            }
        }
        if (persons.isEmpty()) {
            throw new IllegalStateException("Aucune personne lue" + (broken.isEmpty() ? "." : " : " + String.join(" ; ", broken)));
        }
        FtmDatasetBuilder dataset = new FtmDatasetBuilder(ID_PREFIX, TOPIC);
        FtmEntity company = company(dataset);
        int board = 0;
        int executives = 0;
        for (Map.Entry<String, List<Member>> e : persons.entrySet()) {
            write(e.getKey(), e.getValue(), company, extractedAt, dataset);
            for (Member m : e.getValue()) {
                if (BOARD.equals(m.category())) {
                    board++;
                } else {
                    executives++;
                }
            }
        }
        StringBuilder msg = new StringBuilder(String.format("%d personnes de la %s : %d membres de la Commission de "
                + "surveillance, %d dirigeants (directeur général, directeurs généraux délégués).", persons.size(), COMPANY,
                board, executives));
        if (!broken.isEmpty()) {
            msg.append(' ').append(broken.size()).append(" page(s) en erreur : ").append(String.join(" ; ", broken)).append('.');
        }
        return new Result(dataset, msg.toString(), persons.size(), broken);
    }

    /** Commission de surveillance : un lien vers la fiche de chaque membre, suivi de sa qualité. */
    static List<Member> commission(Document doc, String url, String sha) {
        Map<String, Member> out = new LinkedHashMap<>();
        for (Element a : doc.select(PERSON_LINKS)) {
            String name = clean(a.text());
            if (!looksLikeName(name)) {
                continue;
            }
            String detail = detail(a, name);
            String function = detail != null && detail.toLowerCase(Locale.ROOT).startsWith("président")
                    ? "Président de la Commission de surveillance" : "Membre de la Commission de surveillance";
            out.putIfAbsent(key(name), new Member(name, function, detail, BOARD, url, sha));
        }
        return new ArrayList<>(out.values());
    }

    /** Comité exécutif : seuls le directeur général et les directeurs généraux délégués sont repris. */
    static List<Member> executive(Document doc, String url, String sha) {
        Map<String, Member> out = new LinkedHashMap<>();
        for (Element a : doc.select(PERSON_LINKS)) {
            String name = clean(a.text());
            String detail = looksLikeName(name) ? detail(a, name) : null;
            if (detail == null || !GENERAL_MANAGER.matcher(detail).matches()) {
                continue;                       // directeur général adjoint, directeur général d'une filiale, etc.
            }
            String head = detail.split(",")[0].trim();
            String function = head.toLowerCase(Locale.ROOT).startsWith("directeur général du groupe") ? "Directeur général"
                    : Character.toUpperCase(head.charAt(0)) + head.substring(1);
            out.putIfAbsent(key(name), new Member(name, function, detail, EXECUTIVE, url, sha));
        }
        return new ArrayList<>(out.values());
    }

    /**
     * Qualité écrite après le nom : dans le même élément (« Nom, Députée du Gers ») ou, si le nom est seul dans son
     * paragraphe, dans le paragraphe suivant.
     */
    static String detail(Element a, String name) {
        Element parent = a.parent();
        if (parent == null) {
            return null;
        }
        String own = clean(parent.text());
        int at = own.indexOf(name);
        String rest = at < 0 ? "" : own.substring(at + name.length());
        rest = rest.replaceFirst("^[\\s,–\\-:]+", "").trim();
        if (rest.isEmpty()) {
            Element next = parent.nextElementSibling();
            rest = next == null ? "" : clean(next.text());
        }
        rest = rest.replaceFirst("\\.$", "").trim();
        return rest.isEmpty() ? null : rest;
    }

    private static FtmEntity company(FtmDatasetBuilder dataset) {
        FtmEntity org = dataset.newEntity("Company", "company", SIREN);
        org.addValue("name", COMPANY);
        org.addValue("alias", "Caisse des dépôts et consignations");
        org.addValue("registrationNumber", SIREN);
        org.addValue("jurisdiction", "fr");
        org.addValue("description", "Établissement public (loi du 28 avril 1816, code monétaire et financier)");
        org.addValue("topics", SOE_TOPIC);
        org.addValue("sourceUrl", DEFAULT_COMMISSION_URL);
        dataset.addEntity(org);
        return org;
    }

    private static void write(String key, List<Member> functions, FtmEntity company, String extractedAt,
            FtmDatasetBuilder dataset) {
        Member first = functions.get(0);
        String[] fl = firstLast(first.name());
        FtmEntity person = dataset.newEntity("Person", key);
        person.addValue("name", first.name());
        person.addValue("firstName", fl[0]);
        person.addValue("lastName", fl[1]);
        person.addValue("country", "fr");
        person.addValue("topics", TOPIC);
        person.addValue("notes", "pep_class: E");
        person.addValue("notes", "pep_level: 2");
        boolean employee = false;
        boolean stateRepresentative = false;
        boolean stateAppointed = false;
        for (Member m : functions) {
            String detail = m.detail() == null ? "" : m.detail();
            employee |= EMPLOYEE.matcher(detail).find();
            stateRepresentative |= STATE_REPRESENTATIVE.matcher(detail).find();
            stateAppointed |= STATE_APPOINTED.matcher(detail).find();
            person.addValue("position", m.function() + " – " + COMPANY);
            person.addValue("sourceUrl", m.url());
            person.addValue("notes", "category: " + m.category());
            person.addValue("notes", "source: " + m.url() + " ; extracted_at: " + extractedAt + " ; sha256: " + m.sha256());
        }
        person.addValue("notes", "employee_director: " + employee);
        person.addValue("notes", "state_representative: " + stateRepresentative);
        if (stateAppointed) {
            person.addValue("notes", "state_appointed: true (personnalité qualifiée nommée par l'État)");
        }
        dataset.addEntity(person);

        for (Member m : functions) {
            String title = m.function() + " – " + COMPANY;
            FtmEntity position = dataset.newEntity("Position", SIREN, m.function());
            position.addValue("name", title);
            position.addValue("organization", COMPANY);
            position.addValue("country", "fr");
            position.addValue("topics", SOE_TOPIC);
            dataset.addEntity(position);

            FtmEntity occupancy = dataset.newEntity("Occupancy", key, SIREN, m.function());
            occupancy.addValue("holder", person.getId());
            occupancy.addValue("post", position.getId());
            occupancy.addValue("status", "current");
            occupancy.addValue("description", m.detail());
            occupancy.addValue("sourceUrl", m.url());
            dataset.addEntity(occupancy);

            FtmEntity directorship = dataset.newEntity("Directorship", key, SIREN, m.function(), "board");
            directorship.addValue("director", person.getId());
            directorship.addValue("organization", company.getId());
            directorship.addValue("role", m.function());
            dataset.addEntity(directorship);
        }
    }

    // --- Noms ----------------------------------------------------------------------------------------------------

    static String clean(String s) {
        return s == null ? "" : s.replace(' ', ' ').replaceAll("\\s+", " ").trim();
    }

    private static final Set<String> PARTICLES = Set.of("de", "du", "des", "d'", "la", "le", "von", "van", "der");

    /**
     * « Jean-René Cazeneuve », « Marc Le Fur » : 2 à 6 mots, chacun avec une majuscule initiale sauf les particules,
     * ni chiffre ni ponctuation de phrase (« Le Comité du fonds d'épargne » est écarté).
     */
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

    /** Prénom (premier mot) et nom (le reste : « Le Fur », « Chapron-du Jeu »). */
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
            return offline(ctx.inputFile(), pages(p));
        }
        return http(value(p, "userAgent", USER_AGENT));
    }

    /** Pages lues dans un dossier, sous les noms de l'archivage (page-01.html, page-02.html). */
    static Fetcher offline(Path dir, List<String> urls) {
        return url -> {
            int i = urls.indexOf(url);
            Path f = i < 0 ? null : dir.resolve(String.format("page-%02d.html", i + 1));
            if (f == null || !Files.isRegularFile(f)) {
                throw new IOException("page absente du dossier : " + url);
            }
            return Files.readAllBytes(f);
        };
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
                            .header("Accept", "text/html,application/xhtml+xml").header("Accept-Language", "fr")
                            .GET().build(), HttpResponse.BodyHandlers.ofByteArray());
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

    private static String value(Map<String, String> p, String key, String fallback) {
        String v = p.get(key);
        return v == null || v.isBlank() ? fallback : v.trim();
    }

    private static long delay(Map<String, String> p) {
        try {
            return Long.parseLong(value(p, "delayMs", "2000"));
        } catch (NumberFormatException e) {
            return 2000;
        }
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
