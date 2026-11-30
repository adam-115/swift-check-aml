package com.swiftcheck.aml.plugins.intpep.rentenbank;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Noms de personnes lus sur les pages : titres isolés dans {@code title} (correctif UAT : jamais dans firstName /
 * lastName), reconnaissance d'un nom de personne, découpage prénom / nom, clé de rapprochement.
 */
public final class Names {

    /** Titres civils, académiques, diplomatiques et grades placés devant un nom. */
    private static final Pattern LEADING_TITLES = Pattern.compile(
            "(?i)^((?:(?:Prof\\.?|Professor|Dr\\.?|Herr|Frau|PSt|Dr\\.-Ing\\.?|Mr\\.?|Mrs\\.?|Ms\\.?|Mme\\.?|Mlle|M\\.|Sir|Dame|Lord|Ambassador|H\\.E\\.|"
                    + "Admiral|Vice[- ]Admiral|General|Lieutenant General|Major General|Brigadier General|Colonel|"
                    + "Dipl\\.-[\\p{L}]+\\.?|Mag\\.|Ing\\.|Dott\\.(?:ssa)?)\\s+)+)");

    /** Particules de nom, en minuscules dans un nom propre. */
    private static final Set<String> PARTICLES = Set.of("van", "von", "de", "der", "den", "del", "della", "di", "da",
            "du", "af", "le", "la", "y", "e", "zu", "ten", "ter", "dos", "das", "des", "do", "el", "al", "op", "het", "of");

    /** Mots qui ne figurent pas dans un nom de personne (organes, institutions, fonctions, cellules vides). */
    private static final Pattern NOT_A_PERSON = Pattern.compile(
            "(?i)\\b(vacant|vacancy|tbc|tbd|n/a|authority|authorities|bank|banque|banca|banco|ministry|ministère|minister|"
                    + "committee|board|commission|european|union|department|office|agency|chair|chairperson|member|"
                    + "members|alternate|representative|observer|observers|council|institution|government|federal|"
                    + "national|république|republic|kingdom|secretariat|directorate|unit|division|group|association|"
                    + "federation|university|school|services|supervisory|supervision|financial|finance|insurance|"
                    + "markets|securities|declaration|interests|download|read|more|country|name|position|status|"
                    + "voting|non-voting|vice|president|director|head|deputy|executive|general|governor|"
                    + "poste|représentant|représentante|conseil|membres|terms|reference|rules|procedure|report|"
                    + "agenda|minutes|annual|ccp|jmm|smsg|calendar|meeting|meetings|documents|cv|doi|sparkasse|sparkassen|"
                    + "ministerium|staatsministerium|abteilungsleiter|google|analytics|maps|mouse|mask|highlighting|"
                    + "reading|inhalt|themensuche|zum|zur|unternehmen|holding|gmbh|ag|eg|kg|se|kommission|"
                    + "vertrieb|vertriebsmanagement|strategische|entwicklung|beratung|kredite|immobilien|wirtschaft|"
                    + "landesbank|förderbank|investitionsbank|aufbaubank|bundesrepublik|freistaat|land|stadt|"
                    + "history|geschichte|überblick|overview|organigramm|organisation|struktur|chief|officer|"
                    + "portraitfoto|porträtfoto|foto|portrait|porträt|areas|responsibility|beauftragte|personen|"
                    + "pôle|franco|allemand|cross|successful|investing|erneuerbare|energien|international|team|"
                    + "ansprechpartner|kontakte?|team|leitung|leitungen|gremien|organe|bereich|bereiche|"
                    + "vorsitzende[rn]?|vorstand|vorstands|vorstandes|mitglied|mitglieder|aufsichtsrat|aufsichtsrates|"
                    + "verwaltungsrat|verwaltungsrates|stellvertretende[rn]?|sprecher(in)?|geschäftsführer(in)?|"
                    + "präsident(in)?|ministerin|staatssekretär(in)?|oberbürgermeister(in)?|landrat|landrätin|"
                    + "bankangestellte[rn]?|personalrat|gewerkschaftssekretär(in)?|generalbevollmächtigte[rn]?|"
                    + "portals?|banking|online|customer|internetfiliale|partenaires|entreprises|untergremien|"
                    + "managementkomitees?|einheiten|compliance|leverage|ratio|governance|compensation|überprüfung|"
                    + "vergütung\\p{L}*|ermittlung|risikoträger|ressorts?|zentrale|repräsentanz|components|cookies|"
                    + "verwendung|konferenz|sprache|folgen|laufenden|bleiben|immer|service|adresse|vorstandsmitglied|"
                    + "e\\. ?v\\.|former|district|administrator|mitarbeitende|risikorelevante|meldung|jugendwerk|"
                    + "jugendaustausch|rotes|kreuz|stiftung|partner|sachsen-anhalt|sicht|barwertige|sts)\\b");

    /** Titres et qualifications placés après le nom (« , PhD », « , FICRS », « , MBA »). */
    private static final Pattern TRAILING_QUALIFICATIONS = Pattern.compile(
            "(?:\\s*,\\s*(?:PhD|Ph\\.D\\.?|MBA|CFA|FCA|FICRS|LLM|LL\\.M\\.?|MSc|MA|BA|Esq\\.?|Jr\\.?|Sr\\.?))+\\s*$");

    private static final Pattern WHITESPACE = Pattern.compile("[\\s\\u00A0\\u2007\\u202F]+");

    private Names() {
    }

    /** Texte nettoyé : espaces insécables, tirets conditionnels et espaces multiples. */
    public static String clean(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.replace("­", "").replace("​", "");
        s = s.replaceFirst("^\\s*(?i:porträtaufnahme|portraitaufnahme|portaitfoto|portraitfoto|porträtfoto|vita)(?:\\s+(?i:von|of))?\\s+", "");
        return WHITESPACE.matcher(s).replaceAll(" ").trim();
    }

    /** Titres en tête du nom (ex. « Dr. », « Prof. Dr. », « Mr »), ou null. */
    public static String title(String raw) {
        Matcher m = LEADING_TITLES.matcher(clean(raw));
        return m.find() ? m.group(1).trim() : null;
    }

    /** Nom sans ses titres de tête ni ponctuation de fin. */
    public static String withoutTitle(String raw) {
        String s = clean(raw);
        Matcher m = LEADING_TITLES.matcher(s);
        if (m.find()) {
            s = s.substring(m.end());
        }
        s = TRAILING_QUALIFICATIONS.matcher(s).replaceAll("");
        s = s.replaceAll("(?:\\s+(?:MdL|MdB|MdEP|a\\. ?D\\.|Diplom[- ](?:Kaufmann|Kauffrau|Volkswirt(?:in)?|Ingenieur(?:in)?)|Dipl\\.-Kfm\\.?))+$", "");
        return s.replaceAll("[\\s,;:\\-–]+$", "").replaceAll("^[\\s,;:\\-–]+", "").trim();
    }

    /**
     * Vrai si le texte ressemble à un nom de personne : 2 à 6 mots, sans chiffre ni mot d'organe ou de fonction,
     * chaque mot commençant par une majuscule (hors particules).
     */
    public static boolean looksLikePerson(String raw) {
        String s = withoutTitle(raw);
        if (s.length() < 4 || s.length() > 70 || s.matches(".*\\d.*") || NOT_A_PERSON.matcher(s).find()) {
            return false;
        }
        if (s.contains("(") || s.contains(")") || s.contains("@") || s.contains("/") || s.contains(":") || s.contains(",")) {
            return false;
        }
        String[] tokens = s.split(" ");
        if (tokens.length < 2 || tokens.length > 6) {
            return false;
        }
        if (s.matches("(?i)^n\\.? ?n\\.?$") || PARTICLES.contains(tokens[0])) {
            return false; // « N. N. » (poste vacant) ; nom qui commence par une particule (« des Landes … »)
        }
        int capitalised = 0;
        for (String t : tokens) {
            String bare = t.replaceAll("^[’'\"]+|[’'\",.]+$", "");
            if (bare.isEmpty()) {
                return false;
            }
            if (PARTICLES.contains(bare) || bare.matches("d[’']\\p{L}+")) {
                continue;
            }
            if (!Character.isUpperCase(bare.codePointAt(0))) {
                return false;
            }
            capitalised++;
        }
        return capitalised >= 2;
    }

    /**
     * Prénom et nom. Si une partie du nom est en majuscules (« Anne AF URSIN », « Hans D’HONDT »), elle forme le nom
     * de famille ; sinon le premier mot est le prénom et le reste le nom.
     */
    public static String[] firstLast(String name) {
        String s = withoutTitle(name);
        String[] tokens = s.split(" ");
        if (tokens.length < 2) {
            return new String[] {null, s};
        }
        List<String> upper = new ArrayList<>();
        List<String> other = new ArrayList<>();
        for (String t : tokens) {
            String letters = t.replaceAll("[^\\p{L}]", "");
            if (letters.length() > 1 && letters.equals(letters.toUpperCase(Locale.ROOT))) {
                upper.add(t);
            } else {
                other.add(t);
            }
        }
        if (!upper.isEmpty() && !other.isEmpty() && s.endsWith(upper.get(upper.size() - 1))) {
            return new String[] {String.join(" ", other), String.join(" ", upper)};
        }
        // Prénom, puis initiales des autres prénoms (« Alexus G. Grynkewich », « Philip R. Lane ») ; le reste est le nom.
        int first = 1;
        while (first < tokens.length - 1 && tokens[first].length() <= 2 && Character.isUpperCase(tokens[first].charAt(0))
                && (tokens[first].length() == 1 || tokens[first].charAt(1) == '.')) {
            first++;
        }
        return new String[] {String.join(" ", java.util.Arrays.copyOfRange(tokens, 0, first)),
                String.join(" ", java.util.Arrays.copyOfRange(tokens, first, tokens.length))};
    }

    /** Clé de rapprochement : minuscules, sans accents ni titres ni ponctuation. Deux pages, même personne. */
    public static String key(String name) {
        String s = Normalizer.normalize(withoutTitle(name), Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .replace("ß", "ss").replace("ø", "o").replace("Ø", "O").replace("æ", "ae").replace("ł", "l")
                .replace("Ł", "L").replace("đ", "d").replace("Đ", "D");
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }
}
