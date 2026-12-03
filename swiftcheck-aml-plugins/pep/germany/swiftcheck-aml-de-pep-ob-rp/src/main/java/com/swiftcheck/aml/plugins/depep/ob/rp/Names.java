package com.swiftcheck.aml.plugins.depep.ob.rp;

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
            "^((?:(?:Prof\\.?|Professor|Dr\\.-Ing\\.|Dr\\.?|Mr\\.?|Mrs\\.?|Ms\\.?|Mme\\.?|Mlle|M\\.|Sir|Dame|Lord|Ambassador|H\\.E\\.|Right Honourable|Honourable|Hon\\.?|Lady|Justice|Judge|S\\.E\\.|His Majesty King|His Majesty|His Excellency|Her Excellency|Amb\\.|"
                    + "Admiral|Vice[- ]Admiral|General|Lieutenant General|Major General|Brigadier General|Colonel|"
                    + "Dipl\\.-[\\p{L}]+\\.?|Mag\\.|Ing\\.|Dott\\.(?:ssa)?|jur\\.|phil\\.|rer\\.|nat\\.|pol\\.|med\\.|oec\\.)\\s+)+)");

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
                    + "agenda|minutes|annual|ccp|jmm|smsg|calendar|meeting|meetings|documents|cv|doi|officer|chief|counsel|"
                    + "affairs|corporate|treasury|lending|compliance|legal|policy|strategy|operations|programme|programmes|"
                    + "manager|adviser|advisor|secretary|registrar|tribunal|court|judges|view|details|biography|contact)\\b");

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
            String rest = s.substring(m.end());
            String[] titles = m.group(1).trim().split("\\s+");
            // « Ms. M. Thyrring » : le dernier « titre » (« M. ») est l'initiale du prénom quand il ne reste qu'un mot
            s = rest.split(" ").length < 2 && titles.length >= 2 && titles[titles.length - 1].matches("\\p{Lu}\\.")
                    ? titles[titles.length - 1] + " " + rest : rest;
        }
        s = TRAILING_QUALIFICATIONS.matcher(s).replaceAll("");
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
