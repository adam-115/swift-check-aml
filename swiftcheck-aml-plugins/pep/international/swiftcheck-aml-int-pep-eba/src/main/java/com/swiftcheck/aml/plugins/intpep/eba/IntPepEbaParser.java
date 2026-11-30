package com.swiftcheck.aml.plugins.intpep.eba;

import java.util.ArrayList;
import java.util.List;

import org.jsoup.nodes.Element;
import org.pf4j.Extension;


/**
 * <b>int_pep_eba</b> – Autorité bancaire européenne (référentiel 11 entités, Story 5) : président, conseil
 * d'administration (Management Board), conseil des autorités de surveillance (membres votants et observateurs) en
 * Classe D / H, Level 2 ; Banking Stakeholder Group en Level 3, {@code pep_candidate}. Site {@code eba.europa.eu}.
 *
 * <p>Les membres sont dans des tableaux Pays | Institution | Nom (ou Membre | Nationalité | Institution) ; la ligne
 * « Chair of the EBA » donne la fonction dans la colonne des pays. Le titre de section qui précède un tableau
 * (« Voting Members », « Observers ») devient la fonction des personnes qui n'en ont pas d'autre.
 */
@Extension
public class IntPepEbaParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-eba";

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "European Banking Authority (EBA)";
    }

    @Override
    protected List<Member> extract(Page page) {
        List<Member> out = new ArrayList<>();
        for (Element table : page.doc().select("table")) {
            String heading = Extractors.precedingHeading(table);
            String defaultRole = Extractors.roleFromHeading(heading);
            out.addAll(Extractors.tableMembers(table, defaultRole));
        }
        return out;
    }
}
