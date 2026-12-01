package com.swiftcheck.aml.plugins.intpep.coe;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jsoup.nodes.Element;

/**
 * Extraction du parser <b>int_pep_coe</b> – Cour européenne des droits de l'homme (Story 14, liens 31 à 34) : les 46 juges par ordre de
 * préséance (Président, vice-présidents, présidents de section, juges : Classe J, Level 2, le Président Level 1), le
 * Greffier et le Greffier adjoint, les anciens greffiers, tous les juges depuis 1959 (PDF : mandats terminés, avec les
 * dates de présidence) et l'ancienne Présidente.
 *
 * <ul>
 *   <li>composition : une carte {@code .echr-card} par juge (prénom, nom, fonctions {@code .fonction}, pays) ;</li>
 *   <li>Greffe : « Registrar » / « Deputy Registrar » puis le nom ; anciens greffiers : nom, « (British) », puis
 *       « Registrar from 2015 to 2020 » / « Deputy Registrar from 2002 to 2005 » ;</li>
 *   <li>juges depuis 1959 : le pays en titre (« BELGIUM / BELGIQUE »), puis « 1959 – 1973 Henri ROLIN (President:
 *       27.09.1968-05.05.1971) » ; un mandat sans fin est en cours (repris de la composition) ;</li>
 *   <li>ancienne Présidente : le nom sous le titre, puis « President of the Court from … to … ».</li>
 * </ul>
 */
final class EchrPages {

    private EchrPages() {
    }


    /** « BELGIUM / BELGIQUE », « FRANCE », « AZERBAIJAN /AZERBAÏDJAN ». */
    private static final Pattern COUNTRY_HEADER = Pattern.compile("^([\\p{Lu} ]+?)\\s*(?:/\\s*[\\p{Lu}\\p{M} ’'-]+)?$");
    private static final Pattern TERM = Pattern.compile(
            "^(\\d{4})\\s*–\\s*(\\d{4})?\\s+(.+?)(?:\\s*\\(President:\\s*([\\d.]+)-([\\d.]*)\\))?\\s*$");
    private static final Pattern REGISTRAR_TERM = Pattern.compile(
            "^(Deputy Registrar|Registrar)(?: of the European Court of Human Rights)?(?:,| from| in)\\s*(\\d{4})(?:\\s*(?:to|-)\\s*(\\d{4}))?$");
    private static final Pattern NATIONALITY = Pattern.compile("^\\(([\\p{L} ]+)\\)$");
    private static final Pattern PRESIDENT_TERM = Pattern.compile(
            "^President of the Court from (\\d{1,2} \\p{L}+ \\d{4}) to (\\d{1,2} \\p{L}+ \\d{4})");



    static List<Member> extract(Page page) {
        String url = page.spec().fetchUrl();
        if (url.contains("list_judges_since_1959")) {
            return judgesSince1959(Text.pdfLines(page.path()));
        }
        if (url.endsWith("/composition-of-the-court")) {
            return composition(page);
        }
        List<String> lines = Text.lines(page.doc());
        if (url.endsWith("/the-registry")) {
            return registry(lines);
        }
        return formerPresident(lines);
    }

    /** Cartes des juges : prénom et nom sur deux lignes, fonctions, pays. */
    static List<Member> composition(Page page) {
        List<Member> out = new ArrayList<>();
        for (Element card : page.doc().select(".echr-card")) {
            Element nameEl = card.selectFirst(".judge-name");
            if (nameEl == null) {
                continue;
            }
            Element fonction = nameEl.selectFirst(".fonction");
            List<String> roles = fonction == null ? List.of("Judge") : Text.lines(fonction);
            Element copy = nameEl.clone();
            copy.select(".fonction").remove();
            String name = String.join(" ", Text.lines(copy));
            Element countryEl = card.selectFirst(".country");
            String country = countryEl == null ? null : Names.clean(countryEl.text());
            Element link = card.selectFirst("a[href]");
            String profile = link == null ? null : link.absUrl("href");
            if (!Names.looksLikePerson(name)) {
                continue;
            }
            for (String role : roles) {
                String r = switch (role) {
                    case "President" -> "President of the Court";
                    case "Vice-President" -> "Vice-President of the Court";
                    case "Judge" -> "Judge";
                    default -> role;
                };
                out.add(new Member(name, r, country, null, profile, r.equals("President of the Court") ? 1 : null));
            }
        }
        return out;
    }

    /** Greffier et adjoint en poste, puis anciens greffiers et adjoints (« Registrar from 2015 to 2020 »). */
    static List<Member> registry(List<String> lines) {
        List<Member> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int i = 0; i + 1 < lines.size(); i++) {
            String l = lines.get(i);
            String next = lines.get(i + 1);
            if ((l.equals("Registrar") || l.equals("Deputy Registrar")) && Names.looksLikePerson(next)
                    && i + 2 < lines.size() && lines.get(i + 2).startsWith("Born on")) {
                if (seen.add(next + "|" + l)) {
                    out.add(Member.of(next, l));
                }
                continue;
            }
            if (Names.looksLikePerson(l) && NATIONALITY.matcher(next).matches()) {
                for (int j = i + 2; j < Math.min(lines.size(), i + 6); j++) {
                    Matcher t = REGISTRAR_TERM.matcher(lines.get(j));
                    if (t.matches()) {
                        String end = t.group(3) != null ? t.group(3) : t.group(2);
                        if (seen.add(l + "|" + t.group(1) + "|" + t.group(2))) {
                            out.add(Member.of(l, t.group(1)).withTerm(t.group(2), end));
                        }
                    }
                }
            }
        }
        return out;
    }

    /** Juges depuis 1959, par pays ; mandats terminés et présidences. */
    static List<Member> judgesSince1959(List<String> lines) {
        List<Member> out = new ArrayList<>();
        String country = null;
        for (String l : lines) {
            Matcher c = COUNTRY_HEADER.matcher(l);
            if (c.matches() && Text.country(c.group(1)) != null) {
                country = Names.clean(c.group(1));
                continue;
            }
            Matcher t = TERM.matcher(l);
            if (!t.matches() || !Names.looksLikePerson(t.group(3))) {
                continue;
            }
            String name = t.group(3);
            Member judge = new Member(name, "Judge", country, null, null, null).withTerm(t.group(1), t.group(2));
            out.add(judge);
            if (t.group(4) != null) {
                String end = t.group(5) == null || t.group(5).isEmpty() ? null : dotted(t.group(5));
                out.add(new Member(name, "President of the Court", country, null, null, 1).withTerm(dotted(t.group(4)), end));
            }
        }
        return out;
    }

    /** « 27.09.1968 » : « 1968-09-27 ». */
    private static String dotted(String d) {
        String[] p = d.split("\\.");
        return p.length == 3 ? p[2] + "-" + p[1] + "-" + p[0] : d;
    }

    /** Ancienne Présidente : le nom sous le titre de la page, et ses dates de présidence. */
    static List<Member> formerPresident(List<String> lines) {
        for (int i = 0; i + 1 < lines.size(); i++) {
            if (lines.get(i).startsWith("Former President") && Names.looksLikePerson(lines.get(i + 1))) {
                String name = lines.get(i + 1);
                for (int j = i + 2; j < Math.min(lines.size(), i + 40); j++) {
                    Matcher m = PRESIDENT_TERM.matcher(lines.get(j));
                    if (m.find()) {
                        return List.of(Member.of(name, "President of the Court").withLevel(1)
                                .withTerm(Text.isoDate(m.group(1)), Text.isoDate(m.group(2))));
                    }
                }
                return List.of(Member.of(name, "Former President of the Court").withLevel(1));
            }
        }
        return List.of();
    }
}
