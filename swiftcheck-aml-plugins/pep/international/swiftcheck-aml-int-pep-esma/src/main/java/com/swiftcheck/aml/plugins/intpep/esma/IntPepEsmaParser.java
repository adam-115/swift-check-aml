package com.swiftcheck.aml.plugins.intpep.esma;

import java.util.ArrayList;
import java.util.List;

import org.jsoup.nodes.Element;
import org.pf4j.Extension;


/**
 * <b>int_pep_esma</b> – Autorité européenne des marchés financiers (référentiel 11 entités, Story 10) : présidence,
 * conseil d'administration, direction, comités CCP (surveillance et résolution), chambre de recours en Classe D / H,
 * Level 2 ; comités permanents, mécanisme de suivi conjoint, comité d'éthique et SMSG en Level 3
 * ({@code pep_candidate} pour les groupes consultatifs). Site {@code esma.europa.eu}.
 *
 * <ul>
 *   <li>tableaux de membres, avec ou sans en-tête (« Chair | Nom », « Pays | Autorité | Nom », « Nom (Member) ») ;</li>
 *   <li>titres « Chair - Nom », « Executive Director – Nom », « Chair of the CCP Supervisory Committee - Nom ».</li>
 * </ul>
 */
@Extension
public class IntPepEsmaParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-esma";

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "European Securities and Markets Authority (ESMA)";
    }

    @Override
    protected List<Member> extract(Page page) {
        List<Member> out = new ArrayList<>();
        Element main = page.doc().selectFirst("main");
        Element root = main != null ? main : page.doc().body();
        for (Element table : root.select("table")) {
            String heading = Extractors.precedingHeading(table);
            String defaultRole = Extractors.roleFromHeading(heading);
            out.addAll(Extractors.tableMembers(table, defaultRole));
        }
        out.addAll(Extractors.dashHeadings(root));
        return out;
    }
}
