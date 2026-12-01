package com.swiftcheck.aml.plugins.intpep.coe;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;



/**
 * Extraction du parser <b>int_pep_coe</b> – Conseil de l'Europe, Comité des Ministres (Story 14, liens 14 à 19) : les 46 ministres des
 * Affaires étrangères (Level 1), les 46 Représentants permanents (Délégués des Ministres, Level 2), le Bureau des
 * Délégués, la présidence en exercice (ministre et Présidente des Délégués) et le Secrétaire du Comité et ses adjoints.
 *
 * <ul>
 *   <li>ministres et Représentants permanents : le pays sur une ligne, puis « Mr Prénom Nom, fonction » ;</li>
 *   <li>Bureau : même forme, suivie le cas échéant de la fonction au Bureau (President, First Vice-President…) ;</li>
 *   <li>présidence (page française) : la fonction (« Président du Comité des Ministres », « Présidente des Délégués
 *       des Ministres ») précède le nom de quelques lignes ;</li>
 *   <li>Secrétariat : « Mr Prénom NOM » puis la fonction ; seuls le Secrétaire du Comité et ses adjoints sont repris
 *       (les assistants et les administrateurs ne sont pas PEP).</li>
 * </ul>
 * La page de la présidence monténégrine ne nomme personne : hub.
 */
final class CommitteeOfMinistersPages {

    private CommitteeOfMinistersPages() {
    }


    /** « Mr Prénom Nom, fonction ». */
    private static final Pattern TITLED = Pattern.compile("^(?:Mr|Ms|Mrs|Dr|H\\.E\\.)\\.?\\s+([^,]+?)(?:,\\s*(.+))?$");
    private static final Pattern BUREAU_ROLE = Pattern.compile("^(President|(?:First |Second )?Vice-President)$");
    private static final Pattern PRESIDENCY_ROLE = Pattern.compile(
            "^(Président(?:e)? du Comité des Ministres|Président(?:e)? des Délégués des Ministres)$");
    private static final Pattern SECRETARY = Pattern.compile("^((?:Deputy (?:to the )?)?Secretary to the Committee of Ministers)$");



    static List<Member> extract(Page page) {
        String url = page.spec().fetchUrl();
        List<String> lines = Text.lines(page.doc());
        if (url.endsWith("/cm-presidency")) {
            return presidency(lines);
        }
        if (url.endsWith("/seccm")) {
            return secretariat(lines);
        }
        if (url.endsWith("/bureau")) {
            return bureau(lines);
        }
        return byCountry(lines);
    }

    /** Pays, puis « Mr Prénom Nom, fonction » (ministres, Représentants permanents). */
    static List<Member> byCountry(List<String> lines) {
        List<Member> out = new ArrayList<>();
        String country = null;
        for (String l : lines) {
            if (Text.country(l) != null) {
                country = l;
                continue;
            }
            Matcher m = TITLED.matcher(l);
            if (country != null && m.matches() && m.group(2) != null && Names.looksLikePerson(m.group(1))) {
                out.add(new Member(m.group(1), m.group(2), country, null, null, null));
                country = null;
            }
        }
        return out;
    }

    /** Bureau des Délégués : pays, « Mr Nom, Ambassador… », fonction au Bureau éventuelle. */
    static List<Member> bureau(List<String> lines) {
        List<Member> out = new ArrayList<>();
        String country = null;
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            if (Text.country(l) != null) {
                country = l;
                continue;
            }
            Matcher m = TITLED.matcher(l);
            if (country != null && m.matches() && Names.looksLikePerson(m.group(1))) {
                Matcher r = i + 1 < lines.size() ? BUREAU_ROLE.matcher(lines.get(i + 1)) : null;
                String role = r != null && r.matches() ? r.group(1) + " of the Ministers' Deputies"
                        : "Member of the Bureau of the Ministers' Deputies";
                out.add(new Member(m.group(1), role, country, null, null, null));
                country = null;
            }
        }
        return out;
    }

    /** Présidence : la fonction, puis le premier nom de personne dans les trois lignes suivantes. */
    static List<Member> presidency(List<String> lines) {
        List<Member> out = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Matcher r = PRESIDENCY_ROLE.matcher(lines.get(i));
            if (!r.matches()) {
                continue;
            }
            for (int j = i + 1; j < Math.min(lines.size(), i + 4); j++) {
                if (Names.looksLikePerson(lines.get(j))) {
                    boolean minister = r.group(1).contains("Comité");
                    out.add(Member.of(lines.get(j), minister ? "President of the Committee of Ministers"
                            : "Chair of the Ministers' Deputies").withLevel(minister ? 1 : 2));
                    break;
                }
            }
        }
        return out;
    }

    /** Secrétariat : « Mr Prénom NOM » puis « Secretary to the Committee of Ministers » ou un adjoint. */
    static List<Member> secretariat(List<String> lines) {
        List<Member> out = new ArrayList<>();
        for (int i = 0; i + 1 < lines.size(); i++) {
            Matcher m = TITLED.matcher(lines.get(i));
            Matcher r = SECRETARY.matcher(lines.get(i + 1));
            if (m.matches() && m.group(2) == null && r.matches() && Names.looksLikePerson(m.group(1))) {
                out.add(Member.of(m.group(1), r.group(1)));
            }
        }
        return out;
    }
}
