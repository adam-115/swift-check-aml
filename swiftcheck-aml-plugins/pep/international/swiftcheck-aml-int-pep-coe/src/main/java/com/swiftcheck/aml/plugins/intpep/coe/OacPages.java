package com.swiftcheck.aml.plugins.intpep.coe;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * Extraction du parser <b>int_pep_coe</b> – Conseil de l'Europe, Comité consultatif de surveillance (Oversight Advisory Committee,
 * Story 14, lien 45 ; Classe H, Level 3) : président et membres.
 *
 * <p>La page liste les membres sous la phrase « The Oversight Advisory Committee is composed of 5 members… » :
 * « Mr. Adan Ruiz Villalba, Chair », « Ms. Maxine Manditsch »… ; les biographies qui suivent donnent « OAC member
 * since October 2023 » (début du mandat).
 */
final class OacPages {

    private OacPages() {
    }


    private static final Pattern MEMBER = Pattern.compile("^(?:Mr|Ms|Mrs|Dr|Prof)\\.?\\s+(.+?)(?:,\\s*(Chair|Vice-Chair))?$");
    private static final Pattern BIO_HEAD = Pattern.compile("^(.+?)(?:\\s+-\\s+(?:Chair|Vice-Chair))?$");
    private static final Pattern SINCE = Pattern.compile("^OAC member since (\\p{L}+) (\\d{4})$");



    static List<Member> extract(Page page) {
        return members(Text.lines(page.doc()));
    }

    static List<Member> members(List<String> lines) {
        java.util.Map<String, String> since = new java.util.HashMap<>();
        for (int i = 0; i + 1 < lines.size(); i++) {
            Matcher s = SINCE.matcher(lines.get(i + 1));
            Matcher h = BIO_HEAD.matcher(lines.get(i));
            if (s.matches() && h.matches()) {
                since.put(Names.key(h.group(1)), month(s.group(1), s.group(2)));
            }
        }
        List<Member> out = new ArrayList<>();
        boolean inList = false;
        for (String l : lines) {
            if (l.startsWith("The Oversight Advisory Committee is composed of")) {
                inList = true;
                continue;
            }
            if (!inList) {
                continue;
            }
            Matcher m = MEMBER.matcher(l);
            if (!m.matches() || !Names.looksLikePerson(m.group(1))) {
                break;
            }
            String role = m.group(2) == null ? "Member" : m.group(2);
            out.add(Member.of(m.group(1), role).withTerm(since.get(Names.key(m.group(1))), null));
        }
        return out;
    }

    /** « October 2023 » : « 2023-10 ». */
    private static String month(String name, String year) {
        try {
            int m = java.time.Month.valueOf(name.toUpperCase(java.util.Locale.ROOT)).getValue();
            return String.format("%s-%02d", year, m);
        } catch (IllegalArgumentException e) {
            return year;
        }
    }
}
