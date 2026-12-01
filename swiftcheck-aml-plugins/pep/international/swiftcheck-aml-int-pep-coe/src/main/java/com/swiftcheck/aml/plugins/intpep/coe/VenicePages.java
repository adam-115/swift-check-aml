package com.swiftcheck.aml.plugins.intpep.coe;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * Extraction du parser <b>int_pep_coe</b> – Conseil de l'Europe, Commission européenne pour la démocratie par le droit (Commission
 * de Venise, Story 14, liens 46 à 51 ; Classe J) : membres individuels, suppléants et observateurs par État (Level 3),
 * présidence, vice-présidents, Bureau et présidents de sous-commission (Level 2), Secrétaire de la Commission et
 * adjointe (Level 2). Pages françaises de {@code coe.int/fr/web/venice-commission}.
 *
 * <ul>
 *   <li>membres : le pays, puis « Prénom NOM, Membre » (ou « Membre suppléant », « Observateur »), puis sa fonction
 *       nationale (juge constitutionnel, ancien ministre…) gardée comme institution ;</li>
 *   <li>présidence et Bureau : un titre (« Présidente », « Vice-Présidents », « Présidents honoraires »…) puis les
 *       noms « Prénom NOM » ; sous-commissions : le titre en majuscules puis « Présidente : Prénom NOM » ;</li>
 *   <li>Secrétariat : « Prénom NOM, Directrice, Secrétaire de la Commission de Venise ».</li>
 * </ul>
 * La liste des États membres est un hub ; l'ancien site {@code venice.coe.int} refuse les robots (défi anti-robot) et
 * reste noté SOURCE_BROKEN : son contenu est celui des pages {@code coe.int}.
 */
final class VenicePages {

    private VenicePages() {
    }


    private static final Pattern MEMBER = Pattern.compile("^(.+?), (Membre suppléant|Membre|Observateur suppléant|Observateur|Membre associé)$");
    private static final Map<String, String> MEMBER_ROLES = Map.of("Membre", "Member", "Membre suppléant", "Substitute member",
            "Observateur", "Observer", "Observateur suppléant", "Substitute observer", "Membre associé", "Associate member");
    private static final Map<String, String> HEADINGS = Map.ofEntries(
            Map.entry("Présidente", "President of the Venice Commission"),
            Map.entry("Président", "President of the Venice Commission"),
            Map.entry("Présidente de la Commission de Venise", "President of the Venice Commission"),
            Map.entry("Président de la Commission de Venise", "President of the Venice Commission"),
            Map.entry("Vice-Présidents", "Vice-President of the Venice Commission"),
            Map.entry("Vice-Présidents de la Commission de Venise", "Vice-President of the Venice Commission"),
            Map.entry("Président émérite, Représentant spécial", "President Emeritus and Special Representative of the Venice Commission"),
            Map.entry("Présidents honoraires", "Honorary President of the Venice Commission"),
            Map.entry("Autres membres de la Commission de Venise", "Member of the Bureau of the Venice Commission"));
    private static final Pattern SUB_CHAIR = Pattern.compile("^(Président(?:e)?|Vice-Président(?:e)?) : (.+)$");
    private static final Pattern SUB_TITLE = Pattern.compile("^[\\p{Lu}\\p{M} ,'’-]{4,}$");
    private static final Pattern SECRETARIAT = Pattern.compile("^(.+?), ((?:Directrice|Directeur|Secrétaire)[^,]*(?:, Secrétaire[^,]*)?).*$");



    static List<Member> extract(Page page) {
        String url = page.spec().fetchUrl();
        List<String> lines = Text.lines(page.doc());
        if (url.endsWith("/individual-members")) {
            return members(lines);
        }
        if (url.endsWith("/secretariat")) {
            return secretariat(lines);
        }
        return officers(lines);
    }

    /** Membres individuels : pays, « Prénom NOM, Membre », fonction nationale. */
    static List<Member> members(List<String> lines) {
        List<Member> out = new ArrayList<>();
        String country = null;
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            if (Text.country(l) != null) {
                country = l;
                continue;
            }
            Matcher m = MEMBER.matcher(l);
            if (m.matches() && Names.looksLikePerson(m.group(1))) {
                String next = i + 1 < lines.size() ? lines.get(i + 1) : null;
                String institution = next == null || MEMBER.matcher(next).matches() || Text.country(next) != null ? null : next;
                out.add(new Member(m.group(1), MEMBER_ROLES.get(m.group(2)), country, institution, null, null));
            }
        }
        return out;
    }

    /** Présidence, Bureau et sous-commissions. */
    static List<Member> officers(List<String> lines) {
        List<Member> out = new ArrayList<>();
        String role = null;
        String subCommission = null;
        for (String l : lines) {
            if (HEADINGS.containsKey(l)) {
                role = HEADINGS.get(l);
                continue;
            }
            Matcher s = SUB_CHAIR.matcher(l);
            if (s.matches() && subCommission != null && Names.looksLikePerson(s.group(2))) {
                String r = (s.group(1).startsWith("Vice") ? "Vice-Chair" : "Chair") + " of the Sub-Commission on " + subCommission;
                out.add(Member.of(s.group(2), r));
                continue;
            }
            if (SUB_TITLE.matcher(l).matches() && !Text.UPPER_NAME.matcher(l).matches()) {
                subCommission = l.startsWith("SOUS-COMMISSION") || l.startsWith("BUREAU") ? null : title(l);
                role = null;
                continue;
            }
            if (role != null && Text.UPPER_NAME.matcher(l).matches()) {
                out.add(Member.of(l, role));
            } else if (role != null && !l.isBlank()) {
                role = null;
            }
        }
        return out;
    }

    /** « DROITS FONDAMENTAUX » : « Droits fondamentaux ». */
    private static String title(String upper) {
        String s = upper.toLowerCase(java.util.Locale.FRENCH);
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** Secrétariat : « Prénom NOM, Directrice, Secrétaire de la Commission de Venise ». */
    static List<Member> secretariat(List<String> lines) {
        List<Member> out = new ArrayList<>();
        for (String l : lines) {
            Matcher m = SECRETARIAT.matcher(l);
            if (m.matches() && Text.UPPER_NAME.matcher(m.group(1)).matches()) {
                String role = m.group(2).contains("adjoint") ? "Deputy Secretary of the Venice Commission"
                        : "Director, Secretary of the Venice Commission";
                out.add(Member.of(m.group(1), role));
            }
        }
        return out;
    }
}
