package com.swiftcheck.aml.plugins.intpep.coe;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * Extraction du parser <b>int_pep_coe</b> – Conseil de l'Europe, organes de suivi (Story 14, liens 52 à 64, 148 et 149 ;
 * Classe H) : Bureau du GRECO, Secrétaire exécutif de MONEYVAL et de l'ECRI (Level 3), membres du CPT, de l'ECRI et
 * leurs suppléants, du Comité européen des droits sociaux, du GREVIO et du GRETA (experts indépendants, Level 4).
 * Les listes d'États (GRECO, MONEYVAL), le hub des organes de suivi et les pages de la Conférence des OING (société
 * civile, HORS-PEP) sont des hubs.
 *
 * <ul>
 *   <li>Bureau du GRECO : la fonction (« President », « Vice-President », « Members »), puis « Mr Prénom NOM »,
 *       l'institution et le pays ;</li>
 *   <li>Secrétaires exécutifs : « Lado LALICIC is the Executive Secretary of MONEYVAL since 1 June 2024 » ;
 *       « Prénom NOM » puis « Secrétaire exécutif » ;</li>
 *   <li>membres des comités : « Prénom NOM (Pays) » (ou « NOM Prénom (Pays) », ou la nationalité), suivi le cas
 *       échéant de la fonction au comité (President, 1st Vice-President, Membre du Bureau…) ;</li>
 *   <li>suppléants de l'ECRI : « Prénom NOM, Pays ».</li>
 * </ul>
 */
final class MonitoringPages {

    private MonitoringPages() {
    }


    private static final Pattern TITLED = Pattern.compile("^(?:Mr|Ms|Mrs|Dr|Prof)\\.?\\s+(.+)$");
    private static final Pattern GRECO_ROLE = Pattern.compile("^(President|Vice-President|Members)(?: of GRECO)?$");
    private static final Pattern EXECUTIVE = Pattern.compile("^(.+?) is the Executive Secretary of ([A-Z]+) since (\\d{1,2} \\p{L}+ \\d{4})");
    private static final Pattern NAME_COUNTRY = Pattern.compile("^(.+?) \\(([^()]+)\\)$");
    private static final Pattern NAME_COMMA_COUNTRY = Pattern.compile("^(.+?), ([\\p{L} -]+)$");
    private static final Pattern COMMITTEE_ROLE = Pattern.compile("^(President|Présidente?|(?:1st|2nd|First|Second|1er|1ère|2ème) Vice[- ]Présidente?|"
            + "(?:1st|2nd|First|Second) Vice[- ]President|Vice-President|Vice-Présidente?|General rapporteur|Membre du Bureau|Bureau member)$");



    static List<Member> extract(Page page) {
        String url = page.spec().fetchUrl();
        List<String> lines = Text.lines(page.doc());
        if (url.contains("/greco/structure/bureau")) {
            return grecoBureau(lines);
        }
        if (url.contains("secretariat")) {
            return executiveSecretary(lines);
        }
        if (url.contains("deputies-to-the-ecri-members")) {
            return substitutes(lines);
        }
        return committee(lines);
    }

    /** Bureau du GRECO : fonction, « Mr Prénom NOM », institution, pays. */
    static List<Member> grecoBureau(List<String> lines) {
        List<Member> out = new ArrayList<>();
        String role = null;
        for (int i = 0; i < lines.size(); i++) {
            Matcher r = GRECO_ROLE.matcher(lines.get(i));
            if (r.matches()) {
                role = r.group(1).equals("Members") ? "Member of the GRECO Bureau" : r.group(1) + " of GRECO";
                continue;
            }
            Matcher t = TITLED.matcher(lines.get(i));
            if (role == null || !t.matches() || !Text.UPPER_NAME.matcher(t.group(1)).matches()) {
                continue;
            }
            String country = null;
            List<String> institution = new ArrayList<>();
            for (int j = i + 1; j < Math.min(lines.size(), i + 6); j++) {
                String l = lines.get(j);
                if (Text.country(l) != null) {
                    country = l;
                    break;
                }
                if (TITLED.matcher(l).matches() || GRECO_ROLE.matcher(l).matches()) {
                    break;
                }
                institution.add(l);
            }
            out.add(new Member(t.group(1), role, country, institution.isEmpty() ? null : String.join(", ", institution),
                    null, 3));
            // « President » et « Vice-President » ne valent que pour la personne qui suit
            role = "Member of the GRECO Bureau";
        }
        return out;
    }

    /** Secrétaire exécutif (MONEYVAL : phrase ; ECRI : nom puis « Secrétaire exécutif »). */
    static List<Member> executiveSecretary(List<String> lines) {
        List<Member> out = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Matcher m = EXECUTIVE.matcher(lines.get(i));
            if (m.find() && Text.UPPER_NAME.matcher(m.group(1)).matches()) {
                out.add(Member.of(m.group(1), "Executive Secretary of " + m.group(2)).withTerm(Text.isoDate(m.group(3)), null));
                return out;
            }
            if (i + 1 < lines.size() && lines.get(i + 1).matches("Secrétaire exécutif|Secrétaire exécutive|Executive Secretary")
                    && Text.UPPER_NAME.matcher(lines.get(i)).matches()) {
                out.add(Member.of(lines.get(i), "Executive Secretary"));
                return out;
            }
        }
        return out;
    }

    /** Membres d'un comité : « Nom (Pays) » puis la fonction éventuelle. */
    static List<Member> committee(List<String> lines) {
        List<Member> out = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Matcher m = NAME_COUNTRY.matcher(lines.get(i));
            if (!m.matches()) {
                continue;
            }
            String name = upperFirst(m.group(1));
            if (!Names.looksLikePerson(name) || name.matches(".*\\b(of|for|the)\\b.*")) {
                continue;
            }
            String role = "Member";
            if (i + 1 < lines.size()) {
                Matcher r = COMMITTEE_ROLE.matcher(lines.get(i + 1));
                if (r.matches()) {
                    role = english(r.group(1));
                }
            }
            out.add(new Member(name, role, m.group(2), null, null, null));
        }
        return out;
    }

    /** Suppléants de l'ECRI : « Prénom NOM, Pays ». */
    static List<Member> substitutes(List<String> lines) {
        List<Member> out = new ArrayList<>();
        for (String l : lines) {
            Matcher m = NAME_COMMA_COUNTRY.matcher(l);
            if (m.matches() && Text.country(m.group(2)) != null && Names.looksLikePerson(m.group(1))) {
                out.add(new Member(m.group(1), "Substitute member", m.group(2), null, null, null));
            }
        }
        return out;
    }

    /** « COTTIER Bertil » : « Bertil COTTIER » (le nom en majuscules en tête, comme sur les pages de l'ECRI). */
    static String upperFirst(String full) {
        String[] t = Names.clean(full).split(" ");
        int i = 0;
        while (i < t.length - 1 && t[i].replaceAll("[^\\p{L}]", "").length() > 1
                && t[i].equals(t[i].toUpperCase(java.util.Locale.ROOT))) {
            i++;
        }
        if (i == 0 || i == t.length) {
            return Names.clean(full);
        }
        return String.join(" ", java.util.Arrays.copyOfRange(t, i, t.length)) + " "
                + String.join(" ", java.util.Arrays.copyOfRange(t, 0, i));
    }

    private static String english(String role) {
        String r = role.toLowerCase(java.util.Locale.ROOT);
        if (r.startsWith("président") || r.equals("president")) {
            return "President";
        }
        if (r.startsWith("1") || r.startsWith("first")) {
            return "First Vice-President";
        }
        if (r.startsWith("2") || r.startsWith("second")) {
            return "Second Vice-President";
        }
        if (r.startsWith("vice")) {
            return "Vice-President";
        }
        if (r.contains("bureau")) {
            return "Bureau member";
        }
        return role;
    }
}
