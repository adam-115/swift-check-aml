package com.swiftcheck.aml.plugins.intpep.ceb;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.pf4j.Extension;

/**
 * <b>int_pep_ceb</b> – Banque de développement du Conseil de l'Europe (Story 14, liens 39 à 42 ; Classe D) :
 * Gouverneur (Level 1) et vice-gouverneurs, Conseil de direction et Conseil d'administration (un représentant par
 * État, président et vice-président), Comité de surveillance (Level 2). Site {@code coebank.org}, pages françaises.
 *
 * <ul>
 *   <li>Gouverneur : « Gouverneur » puis le nom ; vice-gouverneurs : « assisté par le Vice-Gouverneur Tomáš Boček
 *       (Pays du Groupe Cible), Sandrine Gaudin (Stratégie Financière) et … » ;</li>
 *   <li>conseils : « PRÉSIDENT » / « VICE-PRÉSIDENTE » puis « Prénom NOM, fonction » ou « Prénom NOM (Pays) » ; puis
 *       pour chaque État : le pays, « Prénom NOM », la fonction nationale (institution) ; « En attente de nomination »
 *       est ignoré ;</li>
 *   <li>Comité de surveillance : « Pays : Prénom NOM, fonction nationale ».</li>
 * </ul>
 */
@Extension
public class IntPepCebParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-ceb";

    private static final String NAME = "(\\p{Lu}[\\p{L}\\p{M}’'.-]*(?:\\s+(?:\\p{Lu}[\\p{L}\\p{M}’'.-]*|van|von|de|der|di|da|du|la|le)){1,5})";
    private static final Pattern VICE_GOVERNOR = Pattern.compile(NAME + " \\(([^)]+)\\)");
    private static final Pattern CHAIR_HEADER = Pattern.compile("^(PRÉSIDENTE?|VICE-PRÉSIDENTE?)$");
    private static final Pattern NAME_COUNTRY = Pattern.compile("^(.+?) \\(([^)]+)\\)$");
    private static final Pattern AUDITOR = Pattern.compile("^([\\p{L} -]+?) : (.+?), (.+)$");

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "Council of Europe Development Bank (CEB)";
    }

    @Override
    protected List<Member> extract(Page page) {
        String url = page.spec().fetchUrl();
        List<String> lines = Text.lines(page.doc());
        if (url.contains("/governor/")) {
            return governor(lines);
        }
        if (url.contains("/auditing-board/")) {
            return auditingBoard(lines);
        }
        String board = url.contains("/governing-board/") ? "Governing Board" : "Administrative Council";
        return board(lines, board);
    }

    /** Gouverneur et vice-gouverneurs. */
    static List<Member> governor(List<String> lines) {
        List<Member> out = new ArrayList<>();
        for (int i = 0; i + 1 < lines.size(); i++) {
            String l = lines.get(i);
            if (l.equals("Gouverneur") && Names.looksLikePerson(lines.get(i + 1)) && out.isEmpty()) {
                out.add(Member.of(lines.get(i + 1), "Governor").withLevel(1));
            }
            int at = l.indexOf("Vice-Gouverneur ");
            if (at >= 0) {
                Matcher m = VICE_GOVERNOR.matcher(l.substring(at + "Vice-Gouverneur ".length()));
                while (m.find()) {
                    String name = m.group(1).replaceFirst("^(?:et|and)\\s+", "");
                    if (Names.looksLikePerson(name)) {
                        out.add(Member.of(name, "Vice-Governor (" + m.group(2) + ")").withLevel(2));
                    }
                }
            }
        }
        return out;
    }

    /** Conseil de direction ou Conseil d'administration : présidence, puis un représentant par État. */
    static List<Member> board(List<String> lines, String board) {
        List<Member> out = new ArrayList<>();
        for (int i = 0; i + 1 < lines.size(); i++) {
            String l = lines.get(i);
            Matcher chair = CHAIR_HEADER.matcher(l);
            if (chair.matches()) {
                String role = (chair.group(1).startsWith("VICE") ? "Vice-Chair of the " : "Chair of the ") + board;
                String next = lines.get(i + 1);
                String name = next;
                String country = null;
                String institution = null;
                int comma = next.indexOf(", ");
                Matcher nc = NAME_COUNTRY.matcher(next);
                if (nc.matches() && Names.looksLikePerson(nc.group(1))) {
                    name = nc.group(1);
                    country = nc.group(2);
                    institution = i + 2 < lines.size() ? lines.get(i + 2) : null;
                } else if (comma > 0) {
                    name = next.substring(0, comma);
                    institution = next.substring(comma + 2);
                }
                if (Names.looksLikePerson(name)) {
                    out.add(new Member(name, role, country, institution, null, null));
                }
                continue;
            }
            if (Text.country(l) != null && Text.UPPER_NAME.matcher(lines.get(i + 1)).matches()) {
                String institution = i + 2 < lines.size() && Text.country(lines.get(i + 2)) == null ? lines.get(i + 2) : null;
                out.add(new Member(lines.get(i + 1), "Member of the " + board, l, institution, null, null));
            }
        }
        return out;
    }

    /** Comité de surveillance : « Pays : Prénom NOM, fonction ». */
    static List<Member> auditingBoard(List<String> lines) {
        List<Member> out = new ArrayList<>();
        for (String l : lines) {
            Matcher m = AUDITOR.matcher(l);
            if (m.matches() && Text.country(m.group(1)) != null && Names.looksLikePerson(m.group(2))) {
                out.add(new Member(m.group(2), "Member of the Auditing Board", m.group(1), m.group(3), null, null));
            }
        }
        return out;
    }
}
