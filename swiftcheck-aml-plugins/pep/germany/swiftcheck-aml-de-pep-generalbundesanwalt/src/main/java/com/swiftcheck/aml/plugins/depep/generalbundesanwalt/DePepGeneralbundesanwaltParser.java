package com.swiftcheck.aml.plugins.depep.generalbundesanwalt;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.pf4j.Extension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.swiftcheck.aml.plugin.Iparser;
import com.swiftcheck.aml.plugin.ParserContext;
import com.swiftcheck.aml.plugin.ParserResult;
import com.swiftcheck.aml.plugin.SourceRecord;
import com.swiftcheck.aml.plugins.depep.generalbundesanwalt.GbaPages.Kind;
import com.swiftcheck.aml.plugins.depep.generalbundesanwalt.GbaPages.Spec;
import com.swiftcheck.aml.sdk.FtmDatasetBuilder;
import com.swiftcheck.aml.sdk.FtmEntity;

/**
 * <b>de_pep_generalbundesanwalt</b> – Generalbundesanwalt beim Bundesgerichtshof (Story 13) : titulaire en poste et
 * anciens titulaires depuis 1950 (Classe J, Level 2), pages de structure de la Bundesanwaltschaft (Classe J, Level 3)
 * et pages institutionnelles (HORS-PEP, Level 4).
 *
 * <p>Règles :
 * <ul>
 *   <li>la page du Generalbundesanwalt fait foi pour le titulaire en poste ; la liste des anciens titulaires sert de
 *       hub vers les fiches, et une fiche liée depuis le hub mais absente de la configuration est lue aussi
 *       (nouveau sortant) ;</li>
 *   <li>les dates de mandat viennent de la fiche (« 05.10.2015-21.12.2023 Generalbundesanwalt beim
 *       Bundesgerichtshof ») ; un écart avec le hub est écrit en note {@code date_mismatch} et dans le message ;</li>
 *   <li>statut : mandat sans fin = {@code ACTIVE_PEP} ; fin depuis moins de {@code coolingMonths} (12) mois =
 *       {@code COOLING} ; au-delà = {@code FORMER} (ancien PEP, fiche conservée) ;</li>
 *   <li>une fonction occupée après le mandat (ligne du CV, ou paragraphe d'introduction qui cite le Bundestag, la Cour
 *       constitutionnelle…) donne {@code pep_other_function: true (…)}, sans changer le statut ;</li>
 *   <li>titres (Dr., Prof., Prof. Dr., Dr. jur. h.c.) dans {@code title}, jamais dans les noms ; « von » reste dans
 *       {@code lastName} ;</li>
 *   <li>une page en erreur (HTTP 4xx/5xx, bloc de contenu absent) est signalée {@code SOURCE_BROKEN} sans arrêter les
 *       autres ; une fiche illisible est remplacée par la ligne du hub. Seule la page du titulaire en poste arrête
 *       l'exécution (la publication précédente est conservée, le titulaire n'est jamais retiré par erreur) ;</li>
 *   <li>pages de structure : empreinte SHA-256 du contenu (octets bruts pour l'image) comparée au paramètre
 *       {@code structureSha} ({@code {"fichier": "sha256"}}), et apparition d'un nom de personne signalée :
 *       alerte {@code REVIEW} dans le message ;</li>
 *   <li>preuve par fiche : {@code source: <url> ; extracted_at: <instant UTC> ; sha256: <HTML brut>}. Deux secondes
 *       entre les requêtes ({@code delayMs}).</li>
 * </ul>
 */
@Extension
public class DePepGeneralbundesanwaltParser implements Iparser {

    private static final Logger log = LoggerFactory.getLogger(DePepGeneralbundesanwaltParser.class);

    static final String ID_PREFIX = "de-pep-generalbundesanwalt";
    static final String TOPIC = "role.pep";
    static final String POSITION = "Generalbundesanwalt beim Bundesgerichtshof";
    static final String ORGANIZATION = "Der Generalbundesanwalt beim Bundesgerichtshof";
    static final String USER_AGENT = "SwiftCheck-AML/1.0 (liste PEP Allemagne - Generalbundesanwalt)";
    static final long DEFAULT_DELAY_MS = 2000;
    static final int DEFAULT_COOLING_MONTHS = 12;
    static final String PHOTO_LICENCE = "© Der Generalbundesanwalt beim Bundesgerichtshof (droits indiqués sur la page)";

    private static final DateTimeFormatter DE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final String D = "(\\d{1,2}\\.\\d{1,2}\\.\\d{4})";
    private static final Pattern RANGE = Pattern.compile("^(?:seit\\s+)?" + D + "(?:\\s*[-–]\\s*(" + D.substring(1, D.length() - 1)
            + "|heute))?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern FULL_DATE = Pattern.compile(D);
    private static final Pattern MANDATE = Pattern.compile("(?iu)\\b(general|ober)bundesanw(alt|ältin|aeltin)\\b.*\\bbundesgerichtshof\\b");
    private static final Pattern TITLE = Pattern.compile("^((?:(?:Prof\\.|Dr\\.(?:\\s*jur\\.)?(?:\\s*h\\.\\s*c\\.)?|Dr\\.-Ing\\.)\\s*)+)");
    private static final Pattern HOLDER_PREFIX = Pattern.compile("^(?:Der Generalbundesanwalt|Die Generalbundesanwältin)\\s*");
    /** Paragraphe d'introduction qui cite une autre fonction PEP (Güde : « … in den Bundestag ein »). */
    private static final Pattern OTHER_PEP = Pattern.compile("(?iu)(bundestag|bundesverfassungsgericht|bundesminister|"
            + "staatssekretär|landtag|europäische[nm]? (parlament|gerichtshof|kommission)|botschafter|richter(in)? (am|des) )");
    /** Nom de personne sur une page de structure : titre suivi d'un nom, ou fonction de direction suivie d'un nom. */
    private static final Pattern NAME_ON_STRUCTURE = Pattern.compile("(?u)(?:(?:Dr\\.|Prof\\.)\\s+\\p{Lu}\\p{Ll}+(?:\\s+\\p{Lu}[\\p{L}-]+)+)|"
            + "(?:(?:[Ll]eiter(?:in)?|[Pp]räsident(?:in)?|[Vv]ertreter(?:in)?|[Bb]undesanwalt|[Bb]undesanwältin)\\s*:?\\s+"
            + "\\p{Lu}\\p{Ll}+\\s+\\p{Lu}[\\p{L}-]+)");

    /** Page téléchargée : octets bruts et leur empreinte, ou erreur. */
    record Fetched(Spec spec, byte[] body, String sha256, String error) {
        boolean ok() {
            return error == null;
        }
    }

    /** Ligne du hub (anciens titulaires). */
    record HubEntry(String url, String name, LocalDate from, LocalDate to) {
    }

    /** Titulaire lu sur sa fiche (ou sur le hub si la fiche est illisible). */
    record Holder(String fullName, String title, String firstName, String lastName, LocalDate birthDate, String birthPlace,
            LocalDate deathDate, LocalDate from, LocalDate to, List<String> otherFunctions, String pageUrl, String pageSha,
            String photo, List<String> remarks) {
    }

    public record Result(FtmDatasetBuilder dataset, String message, int persons, List<String> broken, List<String> reviews) {
    }

    /** Lecture d'une adresse : octets de la réponse, ou {@link IOException} (HTTP 4xx/5xx, réseau). */
    public interface Fetcher {
        byte[] get(String url) throws IOException;
    }

    @Override
    public ParserResult parse(ParserContext ctx) throws Exception {
        Map<String, String> p = ctx.parameters() == null ? Map.of() : ctx.parameters();
        Path raw = ctx.rawDir() != null ? ctx.rawDir() : Files.createTempDirectory("gba-raw");
        Files.createDirectories(raw);
        Result r = convert(GbaPages.DEFAULT, http(delay(p)), raw, today(p), coolingMonths(p), structureSha(p));
        r.dataset().writeNdjsonFile(ctx.outputFile());
        return r.dataset().toConversionResult().withMessage(r.message());
    }

    @Override
    public List<SourceRecord> readSourceRecords(ParserContext ctx) throws Exception {
        Map<String, String> p = ctx.parameters() == null ? Map.of() : ctx.parameters();
        Result r = convert(GbaPages.DEFAULT, http(delay(p)), Files.createTempDirectory("gba-records"), today(p),
                coolingMonths(p), structureSha(p));
        List<SourceRecord> out = new ArrayList<>();
        for (FtmEntity e : r.dataset().entities()) {
            if ("Person".equals(e.getSchema())) {
                out.add(new SourceRecord(e.getId(), "Person", String.join(" ", e.getValues("name")),
                        String.join(" ", e.getValues("sourceUrl"))));
            }
        }
        return out;
    }

    /**
     * Lit les pages, construit les fiches et le message de l'exécution.
     *
     * @param expectedSha empreintes de référence des pages de structure, par nom de fichier
     */
    public Result convert(List<Spec> specs, Fetcher fetcher, Path rawDir, LocalDate today, int coolingMonths,
            Map<String, String> expectedSha) throws Exception {
        String extractedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
        List<String> broken = new ArrayList<>();
        List<String> reviews = new ArrayList<>();
        List<String> mismatches = new ArrayList<>();
        Map<String, Fetched> pages = new LinkedHashMap<>();
        for (Spec spec : specs) {
            pages.put(spec.url(), fetch(spec, fetcher, rawDir));
        }

        // 1. Titulaire en poste : sans lui, rien n'est publié (la publication précédente reste en place).
        Spec holderSpec = specs.stream().filter(s -> s.kind() == Kind.HOLDER).findFirst()
                .orElseThrow(() -> new IllegalStateException("Configuration sans page du Generalbundesanwalt en poste"));
        Fetched holderPage = pages.get(holderSpec.url());
        Holder current;
        try {
            if (!holderPage.ok()) {
                throw new IOException(holderPage.error());
            }
            current = readProfile(holderPage);
        } catch (Exception e) {
            throw new IllegalStateException("SOURCE_BROKEN " + holderSpec.url() + " : " + e.getMessage()
                    + " ; titulaire en poste illisible, publication précédente conservée.", e);
        }

        // 2. Hub : lignes « nom, dates » et liens vers les fiches.
        Map<String, HubEntry> hub = new LinkedHashMap<>();
        for (Spec spec : specs) {
            if (spec.kind() != Kind.HUB) {
                continue;
            }
            Fetched f = pages.get(spec.url());
            if (!f.ok()) {
                broken.add("SOURCE_BROKEN " + spec.url() + " : " + f.error());
                continue;
            }
            List<HubEntry> entries = readHub(f);
            if (entries.isEmpty()) {
                broken.add("SOURCE_BROKEN " + spec.url() + " : aucune ligne d'ancien titulaire (structure de la page changée ?)");
            }
            entries.forEach(h -> hub.put(h.url(), h));
        }

        // 3. Fiches : celles de la configuration, puis celles du hub absentes de la configuration (nouveau sortant).
        List<Spec> profiles = new ArrayList<>(specs.stream().filter(s -> s.kind() == Kind.PROFILE).toList());
        for (HubEntry h : hub.values()) {
            if (profiles.stream().noneMatch(s -> s.url().equals(h.url())) && !h.url().equals(holderSpec.url())) {
                Spec extra = new Spec(h.url(), Kind.PROFILE, "J", 2, "Ancien Generalbundesanwalt (lien du hub)");
                profiles.add(extra);
                pages.put(extra.url(), fetch(extra, fetcher, rawDir));
            }
        }
        Map<String, Holder> byName = new LinkedHashMap<>();
        byName.put(key(current.fullName()), current);
        for (Spec spec : profiles) {
            Fetched f = pages.get(spec.url());
            HubEntry line = hub.get(spec.url());
            Holder h;
            try {
                if (!f.ok()) {
                    throw new IOException(f.error());
                }
                h = readProfile(f);
            } catch (Exception e) {
                broken.add("SOURCE_BROKEN " + spec.url() + " : " + e.getMessage());
                if (line == null) {
                    continue;
                }
                h = fromHub(line, f);
            }
            if (line != null && (!same(line.from(), h.from()) || !same(line.to(), h.to()))) {
                String m = "hub " + range(line.from(), line.to()) + " / fiche " + range(h.from(), h.to());
                h.remarks().add("date_mismatch: " + m + " (la fiche prévaut)");
                mismatches.add(h.fullName() + " (" + m + ")");
                log.info("Écart de dates pour {} : {}", h.fullName(), m);
            }
            Holder known = byName.get(key(h.fullName()));
            // Même personne sur la page du titulaire et sur une fiche : la fiche qui donne une fin de mandat prévaut.
            if (known == null || h.to() != null) {
                byName.put(key(h.fullName()), h);
            }
        }

        // 4. Pages de structure et pages institutionnelles : empreintes, noms apparus.
        List<String> baselines = new ArrayList<>();
        for (Spec spec : specs) {
            if (spec.kind() != Kind.STRUCTURE && spec.kind() != Kind.INSTITUTION) {
                continue;
            }
            Fetched f = pages.get(spec.url());
            if (!f.ok()) {
                broken.add("SOURCE_BROKEN " + spec.url() + " : " + f.error());
                continue;
            }
            if (spec.kind() == Kind.INSTITUTION) {
                continue;
            }
            String file = GbaPages.fileName(spec.url());
            String fingerprint;
            if (file.toLowerCase(Locale.ROOT).endsWith(".png")) {
                fingerprint = f.sha256();
            } else {
                Element content = Jsoup.parse(new String(f.body(), StandardCharsets.UTF_8), spec.url()).getElementById("content");
                if (content == null) {
                    broken.add("SOURCE_BROKEN " + spec.url() + " : bloc de contenu absent (structure de la page changée ?)");
                    continue;
                }
                String text = content.text().replace('­', ' ').replaceAll("\\s+", " ").trim();
                fingerprint = sha256(text.getBytes(StandardCharsets.UTF_8));
                Matcher names = NAME_ON_STRUCTURE.matcher(text);
                if (names.find()) {
                    reviews.add("REVIEW " + spec.label() + " : nom de personne apparu (« " + names.group().trim() + " »)");
                }
            }
            String expected = expectedSha == null ? null : expectedSha.get(file);
            if (expected == null) {
                baselines.add(file + "=" + fingerprint);
            } else if (!expected.equalsIgnoreCase(fingerprint)) {
                reviews.add("REVIEW " + spec.label() + " : empreinte changée (référence " + expected.substring(0, 12)
                        + "…, lue " + fingerprint.substring(0, 12) + "…)");
            }
        }

        // 5. Fiches FtM.
        FtmDatasetBuilder dataset = new FtmDatasetBuilder(ID_PREFIX, TOPIC);
        FtmEntity post = dataset.newEntity("Position", "generalbundesanwalt");
        post.addValue("name", POSITION);
        post.addValue("country", "de");
        post.addValue("organization", ORGANIZATION);
        post.addValue("topics", "gov.national");
        post.addValue("topics", "gov.judicial");
        dataset.addEntity(post);
        int active = 0;
        int cooling = 0;
        int former = 0;
        for (Holder h : byName.values()) {
            String status = status(h, today, coolingMonths);
            if (status.startsWith("ACTIVE")) {
                active++;
            } else if (status.startsWith("COOLING")) {
                cooling++;
            } else {
                former++;
            }
            addPerson(dataset, post, h, status, extractedAt);
        }

        StringBuilder msg = new StringBuilder();
        msg.append(byName.size()).append(" personnes (").append(active).append(" en fonction, ").append(cooling)
                .append(" en COOLING, ").append(former).append(" anciens) : Generalbundesanwalt en poste ")
                .append(current.fullName()).append(" depuis ").append(fmt(current.from())).append('.');
        if (!mismatches.isEmpty()) {
            msg.append(" Écarts hub / fiche (fiche retenue) : ").append(String.join(" ; ", mismatches)).append('.');
        }
        if (!reviews.isEmpty()) {
            msg.append(' ').append(reviews.size()).append(" alerte(s) de revue : ").append(String.join(" ; ", reviews)).append('.');
        }
        if (!baselines.isEmpty()) {
            msg.append(" Empreintes de référence à enregistrer (paramètre structureSha) : ").append(String.join(", ", baselines)).append('.');
        }
        if (!broken.isEmpty()) {
            msg.append(' ').append(broken.size()).append(" page(s) en erreur : ").append(String.join(" ; ", broken)).append('.');
        }
        return new Result(dataset, msg.toString(), byName.size(), broken, reviews);
    }

    private static void addPerson(FtmDatasetBuilder dataset, FtmEntity post, Holder h, String status, String extractedAt) {
        FtmEntity person = dataset.newEntity("Person", h.fullName());
        person.addValue("name", h.fullName());
        if (h.title() != null) {
            person.addValue("title", h.title());
        }
        person.addValue("firstName", h.firstName());
        if (h.lastName() != null) {
            person.addValue("lastName", h.lastName());
        }
        if (h.birthDate() != null) {
            person.addValue("birthDate", h.birthDate().toString());
        }
        if (h.birthPlace() != null) {
            person.addValue("birthPlace", h.birthPlace());
        }
        if (h.deathDate() != null) {
            person.addValue("deathDate", h.deathDate().toString());
        }
        person.addValue("country", "de");
        person.addValue("nationality", "de");
        person.addValue("position", POSITION + " (" + range(h.from(), h.to()) + ")");
        person.addValue("sourceUrl", h.pageUrl());
        person.addValue("notes", "pep_class: J");
        person.addValue("notes", "pep_level: 2");
        person.addValue("notes", "pep_status: " + status);
        if (!h.otherFunctions().isEmpty()) {
            person.addValue("notes", "pep_other_function: true (" + String.join(" ; ", h.otherFunctions()) + ")");
        }
        h.remarks().forEach(r -> person.addValue("notes", r));
        person.addValue("notes", "source: " + h.pageUrl() + " ; extracted_at: " + extractedAt + " ; sha256: " + h.pageSha());
        dataset.addEntity(person);
        if (h.photo() != null) {
            dataset.addMedia(person.getId(), h.photo(), h.pageUrl(), PHOTO_LICENCE);
        }

        FtmEntity occupancy = dataset.newEntity("Occupancy", h.fullName(), "generalbundesanwalt",
                h.from() != null ? h.from().toString() : "?");
        occupancy.addValue("holder", person.getId());
        occupancy.addValue("post", post.getId());
        if (h.from() != null) {
            occupancy.addValue("startDate", h.from().toString());
        }
        if (h.to() != null) {
            occupancy.addValue("endDate", h.to().toString());
        }
        occupancy.addValue("status", h.to() == null ? "current" : "ended");
        occupancy.addValue("sourceUrl", h.pageUrl());
        dataset.addEntity(occupancy);
    }

    /** ACTIVE_PEP, COOLING (fin + délai encore à venir) ou FORMER. */
    static String status(Holder h, LocalDate today, int coolingMonths) {
        if (h.to() == null) {
            return "ACTIVE_PEP";
        }
        LocalDate until = h.to().plusMonths(coolingMonths);
        return today.isBefore(until)
                ? "COOLING (Funktion beendet " + h.to() + ", bis " + until + ")"
                : "FORMER (Funktion beendet " + h.to() + ")";
    }

    /** Fiche (page du titulaire ou d'un ancien titulaire) : nom, titre, CV en tableau « date | texte ». */
    static Holder readProfile(Fetched f) {
        Document doc = Jsoup.parse(new String(f.body(), StandardCharsets.UTF_8), f.spec().url());
        Element content = doc.getElementById("content");
        if (content == null || content.selectFirst("h1") == null) {
            throw new IllegalStateException("bloc de contenu ou titre absent (structure de la page changée ?)");
        }
        String heading = clean(content.selectFirst("h1").text());
        heading = HOLDER_PREFIX.matcher(heading).replaceFirst("").trim();
        String[] n = splitName(heading);
        if (n[1].isEmpty() || !n[1].matches("(?u)\\p{Lu}[\\p{L}'.-]+(?:\\s+[\\p{L}'.-]+)+")) {
            throw new IllegalStateException("nom illisible dans le titre (« " + heading + " »)");
        }
        LocalDate birth = null;
        String birthPlace = null;
        LocalDate death = null;
        LocalDate from = null;
        LocalDate to = null;
        boolean mandateFound = false;
        List<String> other = new ArrayList<>();
        for (Element tr : content.select("table tr")) {
            List<Element> tds = tr.children().stream().filter(c -> c.tagName().equals("td")).toList();
            if (tds.size() < 2) {
                continue;
            }
            String when = clean(tds.get(0).text());
            String what = clean(tds.get(1).text());
            if (what.startsWith("geboren")) {
                birth = firstDate(when);
                birthPlace = what.replaceFirst("^geboren\\s+(?:in\\s+)?", "").trim();
                birthPlace = birthPlace.isEmpty() ? null : birthPlace;
            } else if (what.startsWith("verstorben")) {
                death = firstDate(when);
            } else if (!mandateFound && MANDATE.matcher(what).find() && RANGE.matcher(when).matches()) {
                Matcher m = RANGE.matcher(when);
                m.matches();
                from = date(m.group(1));
                to = m.group(2) == null || m.group(2).equalsIgnoreCase("heute") ? null : date(m.group(2));
                // « 2015 Generalstaatsanwalt » puis « seit 04.03.2024 Generalbundesanwalt » : une seule date et pas
                // de « seit » = un seul jour (rare) ; on garde la date comme début, sans fin.
                mandateFound = true;
            } else if (mandateFound && !what.matches("(?i)^(ruhestand|eintritt in den ruhestand).*")) {
                other.add(when + ": " + what);
            }
        }
        if (!mandateFound) {
            throw new IllegalStateException("ligne de mandat introuvable dans le CV (structure de la page changée ?)");
        }
        for (Element p : content.select("> p")) {
            String t = clean(p.text());
            if (t.length() > 40 && !t.startsWith("Lebenslauf") && OTHER_PEP.matcher(t).find()) {
                other.add(t.length() > 200 ? t.substring(0, 200) + "…" : t);
            }
        }
        Element img = content.selectFirst("p.picture img[src]");
        String photo = img == null ? null : img.absUrl("src");
        return new Holder(n[1], n[0], n[2], n[3], birth, birthPlace, death, from, to, other, f.spec().url(), f.sha256(),
                photo == null || photo.isEmpty() ? null : photo, new ArrayList<>());
    }

    /** Ligne du hub prise à la place d'une fiche illisible (noms et dates de la liste). */
    static Holder fromHub(HubEntry line, Fetched f) {
        String[] n = splitName(line.name());
        List<String> remarks = new ArrayList<>();
        remarks.add("fiche indisponible : nom et dates repris de la liste des anciens titulaires");
        return new Holder(n[1], n[0], n[2], n[3], null, null, null, line.from(), line.to(), new ArrayList<>(), line.url(),
                f.sha256() != null ? f.sha256() : "-", null, remarks);
    }

    static List<HubEntry> readHub(Fetched f) {
        Document doc = Jsoup.parse(new String(f.body(), StandardCharsets.UTF_8), f.spec().url());
        List<HubEntry> out = new ArrayList<>();
        for (Element a : doc.select("a.c-timeline-item[href]")) {
            Element name = a.selectFirst(".c-timeline-item__name");
            Element duration = a.selectFirst(".c-timeline-item__duration");
            if (name == null || duration == null) {
                continue;
            }
            Matcher m = RANGE.matcher(clean(duration.text()));
            LocalDate from = null;
            LocalDate to = null;
            if (m.matches()) {
                from = date(m.group(1));
                to = m.group(2) == null || m.group(2).equalsIgnoreCase("heute") ? null : date(m.group(2));
            }
            out.add(new HubEntry(a.absUrl("href"), clean(name.text()), from, to));
        }
        return out;
    }

    /** {titre ou null, nom sans titre, prénom, nom de famille (particule comprise) ou null}. */
    static String[] splitName(String raw) {
        String s = clean(raw);
        String title = null;
        Matcher t = TITLE.matcher(s);
        if (t.find()) {
            title = t.group(1).trim().replaceAll("\\s+", " ");
            s = s.substring(t.end()).trim();
        }
        int space = s.indexOf(' ');
        String first = space < 0 ? s : s.substring(0, space);
        String last = space < 0 ? null : s.substring(space + 1).trim();
        return new String[] {title, s, first, last};
    }

    private static Fetched fetch(Spec spec, Fetcher fetcher, Path rawDir) {
        try {
            byte[] body = fetcher.get(spec.url());
            if (body == null || body.length == 0) {
                return new Fetched(spec, null, null, "réponse vide");
            }
            Files.write(rawDir.resolve(GbaPages.fileName(spec.url())), body);
            return new Fetched(spec, body, sha256(body), null);
        } catch (Exception e) {
            log.warn("SOURCE_BROKEN {} : {}", spec.url(), e.getMessage());
            return new Fetched(spec, null, null, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    /** Lecture HTTP, {@code delayMs} entre deux requêtes. */
    public static Fetcher http(long delayMs) {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL).build();
        long[] last = {0};
        return url -> {
            long wait = last[0] + delayMs - System.currentTimeMillis();
            if (last[0] > 0 && wait > 0) {
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrompu", e);
                }
            }
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
                        .header("User-Agent", USER_AGENT).GET().build();
                // Coupure réseau passagère (« Remote host terminated the handshake ») : trois essais, 5 s puis 10 s
                // d'attente. Une réponse HTTP 4xx/5xx n'est pas réessayée.
                IOException lastError = null;
                for (int attempt = 1; attempt <= 3; attempt++) {
                    try {
                        HttpResponse<byte[]> resp = client.send(req, HttpResponse.BodyHandlers.ofByteArray());
                        if (resp.statusCode() >= 400) {
                            throw new HttpStatusException(resp.statusCode());
                        }
                        return resp.body();
                    } catch (HttpStatusException e) {
                        throw e;
                    } catch (IOException e) {
                        lastError = e;
                        log.info("Essai {} échoué pour {} : {}", attempt, url, e.getMessage());
                        if (attempt < 3) {
                            Thread.sleep(5000L * attempt);
                        }
                    }
                }
                throw lastError;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("interrompu", e);
            } finally {
                last[0] = System.currentTimeMillis();
            }
        };
    }

    /** Réponse HTTP 4xx/5xx : erreur de la source, pas de nouvel essai. */
    static final class HttpStatusException extends IOException {
        HttpStatusException(int status) {
            super("HTTP " + status);
        }
    }

    /** Pages archivées d'un dossier (nom de fichier = {@link GbaPages#fileName}) : tests sans réseau. */
    public static Fetcher offline(Path dir) {
        return url -> {
            Path f = dir.resolve(GbaPages.fileName(url));
            if (!Files.isRegularFile(f)) {
                throw new IOException("HTTP 404");
            }
            return Files.readAllBytes(f);
        };
    }

    static long delay(Map<String, String> p) {
        String v = p.get("delayMs");
        return v == null || v.isBlank() ? DEFAULT_DELAY_MS : Long.parseLong(v.trim());
    }

    static int coolingMonths(Map<String, String> p) {
        String v = p.get("coolingMonths");
        return v == null || v.isBlank() ? DEFAULT_COOLING_MONTHS : Integer.parseInt(v.trim());
    }

    static LocalDate today(Map<String, String> p) {
        String v = p.get("today");
        return v == null || v.isBlank() ? LocalDate.now(ZoneOffset.UTC) : LocalDate.parse(v.trim());
    }

    static Map<String, String> structureSha(Map<String, String> p) throws IOException {
        String v = p.get("structureSha");
        Map<String, String> out = new LinkedHashMap<>();
        if (v == null || v.isBlank()) {
            return out;
        }
        JsonNode node = new ObjectMapper().readTree(v);
        node.fields().forEachRemaining(e -> out.put(e.getKey(), e.getValue().asText()));
        return out;
    }

    private static LocalDate firstDate(String s) {
        Matcher m = FULL_DATE.matcher(s);
        return m.find() ? date(m.group(1)) : null;
    }

    private static LocalDate date(String s) {
        String[] p = s.split("\\.");
        return LocalDate.of(Integer.parseInt(p[2]), Integer.parseInt(p[1]), Integer.parseInt(p[0]));
    }

    private static boolean same(LocalDate a, LocalDate b) {
        return a == null ? b == null : a.equals(b);
    }

    static String range(LocalDate from, LocalDate to) {
        return fmt(from) + " - " + (to == null ? "heute" : fmt(to));
    }

    private static String fmt(LocalDate d) {
        return d == null ? "?" : d.format(DE);
    }

    private static String key(String name) {
        return clean(name).toLowerCase(Locale.ROOT);
    }

    /** Espaces insécables et traits d'union conditionnels (« Pe­ter ») retirés, espaces réduits. */
    static String clean(String s) {
        return s == null ? "" : s.replace(' ', ' ').replace("­", "").replaceAll("\\s+", " ").trim();
    }

    public static String sha256(byte[] bytes) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
