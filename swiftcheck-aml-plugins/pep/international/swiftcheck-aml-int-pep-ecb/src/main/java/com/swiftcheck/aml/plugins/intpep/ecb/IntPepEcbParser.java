package com.swiftcheck.aml.plugins.intpep.ecb;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jsoup.nodes.Element;
import org.pf4j.Extension;


/**
 * <b>int_pep_ecb</b> – Banque centrale européenne et mécanisme de surveillance unique (référentiel 11 entités,
 * Story 3) : directoire et conseil des gouverneurs (Classe D, Level 1), conseil général et conseil de surveillance
 * prudentielle (Classe D, Level 2). Sites {@code ecb.europa.eu} et {@code bankingsupervision.europa.eu}, lus dans le
 * même parser : les CV du SSM concernent les mêmes personnes que le conseil de surveillance.
 *
 * <ul>
 *   <li>directoire, conseil des gouverneurs, conseil général : cartes {@code div.box} (nom, fonction) ;</li>
 *   <li>conseil de surveillance : tableau « fonction ou pays | Nom (autorité nationale) » ;</li>
 *   <li>CV du SSM : nom en {@code h1}, fonction en premier sous-titre.</li>
 * </ul>
 */
@Extension
public class IntPepEcbParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-ecb";

    /** « Mark Branson (Bundesanstalt …) » : nom suivi de son autorité nationale entre parenthèses. */
    private static final Pattern NAME_AUTHORITY = Pattern.compile("([^()]+?)\\s*\\(([^()]+)\\)");

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "European Central Bank (ECB)";
    }

    @Override
    protected List<Member> extract(Page page) {
        String url = page.spec().fetchUrl();
        if (url.contains("bankingsupervision.europa.eu") && url.matches(".*/cv[^/]*\\.html$")) {
            return cv(page);
        }
        if (url.contains("/decisions/ssm/")) {
            return supervisoryBoard(page);
        }
        List<Member> boxes = boxes(page);
        if (!boxes.isEmpty()) {
            return boxes;
        }
        List<Member> out = new ArrayList<>();
        for (Element table : page.doc().select("main table, #main-wrapper table")) {
            out.addAll(Extractors.tableMembers(table, null));
        }
        return out;
    }

    /** Cartes du directoire et des conseils : {@code div.box} > titre (nom) + paragraphe (fonction, institution). */
    static List<Member> boxes(Page page) {
        List<Member> out = new ArrayList<>();
        for (Element box : page.doc().select(".box")) {
            Element title = box.selectFirst(".header .title");
            Element role = box.selectFirst(".content-box p");
            if (title == null || role == null || !Names.looksLikePerson(title.text())) {
                continue;
            }
            String roleText = Names.clean(role.text());
            String institution = null;
            int comma = roleText.indexOf(',');
            if (comma > 0) {
                institution = Names.clean(roleText.substring(comma + 1));
            }
            String href = box.tagName().equals("a") ? box.absUrl("href") : null;
            out.add(new Member(Names.clean(title.text()), roleText, null, institution,
                    href == null || href.isBlank() ? null : href, null));
        }
        return out;
    }

    /**
     * Conseil de surveillance prudentielle : chaque ligne donne une fonction (« Présidente », « Représentante de la
     * BCE ») ou un pays, puis un ou deux noms suivis de leur autorité nationale. Les postes vacants sont ignorés.
     */
    static List<Member> supervisoryBoard(Page page) {
        List<Member> out = new ArrayList<>();
        for (Element table : page.doc().select("table")) {
            for (List<Element> row : Extractors.grid(table)) {
                if (row.size() < 2) {
                    continue;
                }
                String label = Extractors.text(row.get(0));
                String cell = Extractors.text(row.get(row.size() - 1));
                if (label.isEmpty() || cell.isEmpty() || row.get(0) == row.get(row.size() - 1)) {
                    continue;
                }
                boolean country = com.swiftcheck.aml.sdk.CountryNormalizer.toIsoCode(label) != null;
                String role = country ? "Représentant(e) d'une autorité nationale de surveillance" : label;
                Matcher m = NAME_AUTHORITY.matcher(cell);
                boolean any = false;
                while (m.find()) {
                    any = true;
                    String name = Names.clean(m.group(1));
                    if (Names.looksLikePerson(name)) {
                        out.add(new Member(name, role, country ? label : null, Names.clean(m.group(2)), null, null));
                    }
                }
                if (!any && Names.looksLikePerson(cell)) {
                    Element a = row.get(row.size() - 1).selectFirst("a[href]");
                    out.add(new Member(cell, role, country ? label : null, null, a == null ? null : a.absUrl("href"), null));
                }
            }
        }
        return out;
    }

    /** CV d'un membre du SSM : nom en titre de page, fonction dans le premier sous-titre. */
    static List<Member> cv(Page page) {
        Element h1 = page.doc().selectFirst(".title h1, h1");
        if (h1 == null || !Names.looksLikePerson(h1.text())) {
            return List.of();
        }
        Element h3 = page.doc().selectFirst(".content-box h3, main h3");
        String role = h3 == null ? null : Names.clean(h3.text());
        return List.of(new Member(Names.clean(h1.text()), role, null, null, page.spec().url(), null));
    }
}
