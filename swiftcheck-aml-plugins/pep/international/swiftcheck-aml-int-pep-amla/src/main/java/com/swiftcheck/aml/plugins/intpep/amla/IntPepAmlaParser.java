package com.swiftcheck.aml.plugins.intpep.amla;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.jsoup.nodes.Element;
import org.pf4j.Extension;


/**
 * <b>int_pep_amla</b> – Autorité européenne de lutte contre le blanchiment (référentiel 11 entités, Story 4) : présidente,
 * conseil exécutif, directeur exécutif, et conseil général dans ses deux compositions (superviseurs, CRF), titulaires
 * et suppléants. Classe D / H, Level 2. Site {@code amla.europa.eu}.
 *
 * <ul>
 *   <li>page gouvernance : liens vers les profils, rangés sous les titres « The Chair », « The Executive Board »,
 *       « The Executive Director » ;</li>
 *   <li>compositions du conseil général : tableaux Pays | Autorité | Représentant | Suppléant (cellule pays fusionnée
 *       vers le bas : le pays de la ligne précédente est repris).</li>
 * </ul>
 */
@Extension
public class IntPepAmlaParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-amla";

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "Anti-Money Laundering Authority (AMLA)";
    }

    @Override
    protected List<Member> extract(Page page) {
        List<Member> out = new ArrayList<>();
        for (Element table : page.doc().select("table")) {
            out.addAll(Extractors.tableMembers(table, "Member"));
        }
        if (out.isEmpty()) {
            out.addAll(governance(page));
        }
        return out;
    }

    /** Personnes de la page gouvernance : liens vers un profil, fonction d'après le titre de section. */
    static List<Member> governance(Page page) {
        Map<String, Member> byName = new LinkedHashMap<>();
        for (Element a : page.doc().select("main a[href], #main-content a[href], .ecl a[href]")) {
            String name = Names.clean(a.text());
            String href = a.absUrl("href");
            if (!Names.looksLikePerson(name) || href.contains("/document/") || href.contains("/system/files/")) {
                continue;
            }
            String heading = Extractors.precedingHeading(a);
            String role = role(heading);
            if (role == null) {
                continue;
            }
            Element block = a.parent();
            if (block != null && block.text().contains("Vice-Chair")) {
                role = "Vice-Chair";
            }
            Member previous = byName.get(Names.key(name));
            if (previous == null || "Vice-Chair".equals(role)) {
                byName.put(Names.key(name), new Member(name, role, null, null, href, null));
            }
        }
        return new ArrayList<>(byName.values());
    }

    private static String role(String heading) {
        if (heading == null) {
            return null;
        }
        String h = heading.toLowerCase(Locale.ROOT);
        if (h.contains("executive director")) {
            return "Executive Director";
        }
        if (h.contains("executive board")) {
            return "Member of the Executive Board";
        }
        if (h.contains("chair")) {
            return "Chair";
        }
        return null;
    }
}
