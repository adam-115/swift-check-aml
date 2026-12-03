package com.swiftcheck.aml.plugins.depep.ob.sh;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Extraction par règles, décrite dans le paramètre {@code pages} (champ {@code rules} d'une page) : le texte de la
 * page, une ligne par paragraphe (HTML) ou par ligne (PDF), est parcouru par des expressions régulières où
 * {@code {NAME}}, {@code {ROLE}}, {@code {COUNTRY}} et {@code {DATE}} désignent le nom, la fonction, le pays et une
 * date. Une règle par forme de bloc :
 * <pre>{"pattern": "^{NAME}\\n{ROLE}$", "role": "Member", "level": 3, "lastFirst": false,
 *  "from": "^Board of Directors$", "until": "^Contact$", "ended": false}</pre>
 * <ul>
 *   <li>{@code pattern} : expression appliquée au texte entier (mode multiligne : {@code ^} et {@code $} bornent une
 *       ligne, {@code \n} sépare deux lignes) ; chaque correspondance donne une personne ;</li>
 *   <li>{@code role} : fonction quand le motif n'a pas de {@code {ROLE}} ; avec un {@code {ROLE}}, préfixe éventuel
 *       ({@code "role": "Judge – "}) ;</li>
 *   <li>{@code level} : Level propre aux personnes de la règle (sinon celui de la page) ;</li>
 *   <li>{@code lastFirst} : nom écrit « NOM Prénom » (remis dans l'ordre « Prénom NOM ») ;</li>
 *   <li>{@code surnameFirst} : nom écrit « Nom Prénom » sans majuscules (« Sorré Jürgen » : « Jürgen Sorré ») ;
 *       {@code {LNAME}} lit la forme « Nom, Prénom » ;</li>
 *   <li>{@code from} / {@code until} : ne lire que le texte entre ces deux lignes (premières occurrences) ;</li>
 *   <li>{@code ended} : fonction terminée (anciens titulaires) ; {@code {DATE}} ou {@code {START}} / {@code {END}}
 *       donnent les dates du mandat (année ou date en lettres).</li>
 * </ul>
 */
public final class Rules {

    /** Nom de personne sur une ligne : titres admis en tête, 2 à 6 mots, particules en minuscules. */
    static final String NAME = "(?<name>(?:(?:Mr|Ms|Mrs|Mme|M|Dr\\.-Ing|Dr|Prof|Professor|H\\.E\\.|S\\.E\\.|Sir|Dame|Judge|Justice|Ambassador|Amb|Right Honourable|Honourable|Hon|Lady"
            + "|His Majesty King|His Majesty|His Excellency|Her Excellency|jur|phil|rer|nat|pol|med|oec)\\.?\\s+)*"
            + "\\p{Lu}[\\p{L}\\p{M}’'.-]*(?:[ ](?:\\p{Lu}[\\p{L}\\p{M}’'.-]*|van|von|de|der|den|del|della|di|da|du|la|le|bin|al|el|dos|das|y|e|af|zu)){1,5})";
    static final String ROLE = "(?<role>[^\\n]+?)";
    static final String COUNTRY = "(?<country>[\\p{L}][\\p{L} ,.’'()-]*?)";
    static final String DATE = "(?<date>[^\\n]*?\\d{4})";
    static final String START = "(?<start>(?:\\d{1,2}(?:er)? )?(?:\\p{L}+ )?\\d{4})";
    static final String END = "(?<end>(?:\\d{1,2}(?:er)? )?(?:\\p{L}+ )?\\d{4})";
    /** Nom écrit « Nom, Prénom » (annuaires des villes : « Morast, Nico », « Gröger, Dr. Simon ») : remis dans l'ordre. */
    static final String LNAME = "(?<name>\\p{Lu}[\\p{L}\\p{M}’'-]+(?:[ -]\\p{Lu}[\\p{L}\\p{M}’'-]+)? ?, (?:(?:Dr|Prof)\\.(?:-Ing\\.)? )*"
            + "\\p{Lu}[\\p{L}\\p{M}’'.-]+(?: \\p{Lu}[\\p{L}\\p{M}’'.-]+)?)";
    private static final Pattern LAST_COMMA_FIRST = Pattern.compile("^([^,]+?) ?, (.+)$");
    /** Fin de phrase (« Boris Palmer. Bild: … ») : le nom s'arrête au point. */
    private static final Pattern SENTENCE_END = Pattern.compile("(?<=\\b(?!Prof|Dipl|Ing)\\p{Lu}\\p{Ll}{2,30})\\. .*$");
    /** Mots collés par des balises en ligne (« Gert-Uwe MendeWiesbadens Oberbürgermeister ») : le nom s'arrête à la jointure. */
    private static final Pattern GLUED = Pattern.compile("(?<=\\p{L}{2}\\p{Ll})(?=\\p{Lu}\\p{Ll}{2}).*$");

    private Rules() {
    }

    /** Personnes de la page d'après ses règles (liste vide si la page n'en a pas). */
    public static List<Member> apply(Page page) {
        JsonNode rules = page.spec().rules();
        if (rules == null || !rules.isArray() || rules.isEmpty()) {
            return List.of();
        }
        List<String> lines = page.doc().childNodeSize() == 0 && page.path() != null ? Text.pdfLines(page.path())
                : Text.lines(page.doc());
        String text = String.join("\n", lines);
        List<Member> out = new ArrayList<>();
        for (JsonNode rule : rules) {
            out.addAll(apply(rule, text));
        }
        return out;
    }

    static List<Member> apply(JsonNode rule, String fullText) {
        String text = section(fullText, rule.path("from").asText(null), rule.path("until").asText(null));
        Pattern p = Pattern.compile(rule.path("pattern").asText()
                .replace("{LNAME}", LNAME).replace("{NAME}", NAME).replace("{ROLE}", ROLE).replace("{COUNTRY}", COUNTRY)
                .replace("{DATE}", DATE).replace("{START}", START).replace("{END}", END), Pattern.MULTILINE);
        String fixedRole = rule.path("role").asText("");
        Integer level = rule.hasNonNull("level") ? rule.path("level").asInt() : null;
        boolean lastFirst = rule.path("lastFirst").asBoolean(false);
        boolean surnameFirst = rule.path("surnameFirst").asBoolean(false);
        boolean ended = rule.path("ended").asBoolean(false);
        List<Member> out = new ArrayList<>();
        Matcher m = p.matcher(text);
        while (m.find()) {
            // surnom entre parenthèses (« Suthasinee (Alex) Nimitkul ») retiré
            // point final d'une phrase (« … Caldeira Brant. ») retiré, pas celui d'une initiale (« John C. »)
            String name = Names.clean(group(m, "name").replaceAll("\\s*\\([^)]*\\)", " ")).replaceAll("(?<=\\p{L}{3})\\.$", "");
            name = GLUED.matcher(SENTENCE_END.matcher(name).replaceFirst("")).replaceFirst("").trim();
            Matcher comma = LAST_COMMA_FIRST.matcher(name);
            if (comma.matches()) {
                name = comma.group(2) + " " + comma.group(1);
            }
            if (lastFirst) {
                name = lastFirst(name);
            }
            if (surnameFirst) {
                name = surnameFirst(name);
            }
            if (!Names.looksLikePerson(name)) {
                continue;
            }
            String role = group(m, "role");
            role = role == null ? fixedRole : (fixedRole + Names.clean(role)).trim();
            String country = group(m, "country");
            String start = date(group(m, "start"));
            String end = date(group(m, "end"));
            String date = date(group(m, "date"));
            if (ended && end == null) {
                end = date;
            } else if (!ended && start == null) {
                start = date;
            }
            Member member = new Member(name, role.isEmpty() ? null : role, country == null ? null : Names.clean(country),
                    null, null, level);
            out.add(ended && end != null ? member.withTerm(start, end) : member.withTerm(start, null));
        }
        return out;
    }

    private static String group(Matcher m, String name) {
        try {
            return m.group(name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Date en lettres au format ISO, ou année seule ; null si rien n'est lisible. */
    private static String date(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String iso = Text.isoDate(raw);
        if (iso != null) {
            return iso;
        }
        Matcher dmy = Pattern.compile("\\b(\\d{1,2})[./](\\d{1,2})[./](\\d{4})\\b").matcher(raw);
        if (dmy.find()) {
            return String.format("%s-%02d-%02d", dmy.group(3), Integer.parseInt(dmy.group(2)), Integer.parseInt(dmy.group(1)));
        }
        Matcher my = Pattern.compile("\\b(\\d{1,2})/(\\d{4})\\b").matcher(raw);
        if (my.find()) {
            return String.format("%s-%02d", my.group(2), Integer.parseInt(my.group(1)));
        }
        Matcher y = Pattern.compile("(\\d{4})(?!.*\\d{4})").matcher(raw);
        return y.find() ? y.group(1) : null;
    }

    /** Texte entre la première ligne qui correspond à {@code from} et la suivante qui correspond à {@code until}. */
    private static String section(String text, String from, String until) {
        int start = 0;
        if (from != null && !from.isBlank()) {
            Matcher f = Pattern.compile(from, Pattern.MULTILINE).matcher(text);
            if (!f.find()) {
                return "";
            }
            start = f.end();
        }
        int end = text.length();
        if (until != null && !until.isBlank()) {
            Matcher u = Pattern.compile(until, Pattern.MULTILINE).matcher(text);
            if (u.find(start)) {
                end = u.start();
            }
        }
        return text.substring(start, end);
    }

    /** « Nom Prénom » sans virgule ni majuscules (annuaires : « Sorré Jürgen ») : « Prénom Nom ». */
    static String surnameFirst(String full) {
        String[] t = Names.clean(full).split(" ");
        if (t.length < 2) {
            return Names.clean(full);
        }
        return String.join(" ", java.util.Arrays.copyOfRange(t, 1, t.length)) + " " + t[0];
    }

    /** « NOM COMPOSÉ Prénom » : « Prénom NOM COMPOSÉ ». */
    static String lastFirst(String full) {
        String[] t = Names.clean(full).split(" ");
        int i = 0;
        while (i < t.length - 1 && t[i].replaceAll("[^\\p{L}]", "").length() > 1
                && t[i].equals(t[i].toUpperCase(java.util.Locale.ROOT))) {
            i++;
        }
        if (i == 0) {
            return Names.clean(full);
        }
        return String.join(" ", java.util.Arrays.copyOfRange(t, i, t.length)) + " "
                + String.join(" ", java.util.Arrays.copyOfRange(t, 0, i));
    }
}
