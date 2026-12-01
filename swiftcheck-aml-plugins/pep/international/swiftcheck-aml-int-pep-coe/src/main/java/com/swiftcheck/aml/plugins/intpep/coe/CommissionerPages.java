package com.swiftcheck.aml.plugins.intpep.coe;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * Extraction du parser <b>int_pep_coe</b> – Conseil de l'Europe, Commissaire aux droits de l'homme (Story 14, liens 35 à 38) :
 * le Commissaire (Level 1), les anciens Commissaires depuis 1999 (mandats terminés, avec dates), le directeur du
 * Bureau et ses adjoints (Level 2).
 *
 * <ul>
 *   <li>biographie : « Dr. Michael O'Flaherty was elected by the Parliamentary Assembly… in January 2024 » ;</li>
 *   <li>page de présentation (française) : « Le Commissaire » puis le nom ;</li>
 *   <li>anciens Commissaires : « Dunja Mijatović (Bosnie-Herzégovine) a été la Commissaire aux droits de l'homme du
 *       1er avril 2018 au 31 mars 2024 » (« premier Commissaire…, exerçant cette fonction du … au … ») ;</li>
 *   <li>« Who is who » : « Prénom NOM » puis « Director of the Office » ou « Deputy to the Director » (conseillers et
 *       assistants non repris).</li>
 * </ul>
 */
final class CommissionerPages {

    private CommissionerPages() {
    }


    private static final String NAME = "((?:(?:Dr|Prof)\\.?\\s+)?\\p{Lu}[\\p{L}\\p{M}’'.-]*(?:\\s+(?:\\p{Lu}[\\p{L}\\p{M}’'.-]*|van|von|de|der|di|da|du|la|le)){1,5})";
    private static final Pattern ELECTED = Pattern.compile("^" + NAME + " was elected by the Parliamentary Assembly[^.]*? in (\\p{L}+ \\d{4})");
    private static final Pattern PREVIOUS = Pattern.compile("^" + NAME + " \\(([^)]+)\\) a été (?:la |le )?(?:premier |première )?"
            + "Commissaire aux droits de l.homme,?(?: exerçant cette fonction)? du (\\d{1,2}(?:er)? \\p{L}+ \\d{4}) au (\\d{1,2}(?:er)? \\p{L}+ \\d{4,5})");
    private static final Pattern OFFICE_ROLE = Pattern.compile("^(Director of the Office|Deputy to the Director)$");



    static List<Member> extract(Page page) {
        String url = page.spec().fetchUrl();
        List<String> lines = Text.lines(page.doc());
        if (url.endsWith("/previous-commissioners")) {
            return previous(lines);
        }
        if (url.endsWith("/who-is-who")) {
            return office(lines);
        }
        return commissioner(lines);
    }

    /** Commissaire en poste : biographie (« … was elected … ») ou page de présentation (« Le Commissaire » puis le nom). */
    static List<Member> commissioner(List<String> lines) {
        for (int i = 0; i < lines.size(); i++) {
            Matcher m = ELECTED.matcher(lines.get(i));
            if (m.find()) {
                return List.of(Member.of(m.group(1), "Commissioner for Human Rights"));
            }
            if ((lines.get(i).equals("Le Commissaire") || lines.get(i).equals("La Commissaire")
                    || lines.get(i).equals("The Commissioner")) && i + 1 < lines.size()
                    && Names.looksLikePerson(lines.get(i + 1))) {
                return List.of(Member.of(lines.get(i + 1), "Commissioner for Human Rights"));
            }
        }
        return List.of();
    }

    /** Anciens Commissaires : une phrase par mandat. */
    static List<Member> previous(List<String> lines) {
        List<Member> out = new ArrayList<>();
        for (String l : lines) {
            Matcher m = PREVIOUS.matcher(l);
            if (m.find()) {
                out.add(new Member(m.group(1), "Commissioner for Human Rights", m.group(2), null, null, null)
                        .withTerm(Text.isoDate(m.group(3)), Text.isoDate(m.group(4))));
            }
        }
        return out;
    }

    /** Direction du Bureau du Commissaire. */
    static List<Member> office(List<String> lines) {
        List<Member> out = new ArrayList<>();
        for (int i = 0; i + 1 < lines.size(); i++) {
            Matcher r = OFFICE_ROLE.matcher(lines.get(i + 1));
            if (r.matches() && Text.UPPER_NAME.matcher(lines.get(i)).matches()) {
                out.add(Member.of(lines.get(i), r.group(1).startsWith("Deputy") ? "Deputy to the Director of the Office of the Commissioner for Human Rights" : "Director of the Office of the Commissioner for Human Rights"));
            }
        }
        return out;
    }
}
