package com.swiftcheck.aml.plugins.intpep.eiopa;

import java.util.ArrayList;
import java.util.List;

import org.jsoup.nodes.Element;
import org.pf4j.Extension;


/**
 * <b>int_pep_eiopa</b> – Autorité européenne des assurances et des pensions professionnelles (référentiel 11 entités,
 * Story 11) : conseil des autorités de surveillance, conseil d'administration, chambre de recours et comité mixte en
 * Classe D / H, Level 2 ; organisation interne, groupes de travail et de parties prenantes en Level 3. Site
 * {@code eiopa.europa.eu}.
 *
 * <ul>
 *   <li>conseil des autorités de surveillance : tableau Pays | Nom | Institution | Statut (votant ou non) ;</li>
 *   <li>conseil d'administration : fiches {@code ecl-list-illustration} (nom, fonction, lieu, institution) ;</li>
 *   <li>organisation interne : blocs {@code ecl-content-block} (fonction, nom).</li>
 * </ul>
 */
@Extension
public class IntPepEiopaParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-eiopa";

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "European Insurance and Occupational Pensions Authority (EIOPA)";
    }

    @Override
    protected List<Member> extract(Page page) {
        List<Member> out = new ArrayList<>();
        for (Element table : page.doc().select("table")) {
            for (Member m : Extractors.tableMembers(table, "Member")) {
                String role = m.role();
                if (role != null && role.matches("(?i)(non-)?voting")) {
                    role = role.substring(0, 1).toUpperCase() + role.substring(1).toLowerCase() + " member";
                }
                out.add(m.withRole(role));
            }
        }
        out.addAll(cards(page));
        out.addAll(contentBlocks(page));
        return out;
    }

    /** Fiches du conseil d'administration : nom, fonction en italique gras, « Location: », « Institution: ». */
    static List<Member> cards(Page page) {
        List<Member> out = new ArrayList<>();
        for (Element item : page.doc().select(".ecl-list-illustration__item")) {
            Element title = item.selectFirst(".ecl-list-illustration__title");
            if (title == null || !Names.looksLikePerson(title.text())) {
                continue;
            }
            Element role = item.selectFirst("em strong, strong em, em");
            String location = labelled(item, "Location:");
            String institution = labelled(item, "Institution:");
            Element other = item.selectFirst("a[href$=_en]");
            out.add(new Member(Names.clean(title.text()), role == null ? null : Names.clean(role.text()),
                    location == null || location.equals("EU") ? null : location, institution,
                    other == null ? null : other.absUrl("href"), null));
        }
        return out;
    }

    /** Valeur d'un paragraphe « <strong>Libellé:</strong> valeur ». */
    private static String labelled(Element item, String label) {
        for (Element p : item.select("p")) {
            Element strong = p.selectFirst("strong");
            if (strong != null && Names.clean(strong.text()).equalsIgnoreCase(label)) {
                String v = Names.clean(p.text().substring(Math.min(p.text().length(), strong.text().length())));
                return v.isEmpty() ? null : v;
            }
        }
        return null;
    }

    /** Blocs « fonction (méta) + nom (titre lien) » de l'organisation interne. */
    static List<Member> contentBlocks(Page page) {
        List<Member> out = new ArrayList<>();
        for (Element block : page.doc().select(".ecl-content-block")) {
            Element title = block.selectFirst(".ecl-content-block__title");
            Element meta = block.selectFirst(".ecl-content-block__primary-meta-item");
            if (title == null || meta == null || !Names.looksLikePerson(title.text())) {
                continue;
            }
            Element a = title.selectFirst("a[href]");
            out.add(new Member(Names.clean(title.text()), Names.clean(meta.text()), null, null,
                    a == null ? null : a.absUrl("href"), null));
        }
        return out;
    }
}
