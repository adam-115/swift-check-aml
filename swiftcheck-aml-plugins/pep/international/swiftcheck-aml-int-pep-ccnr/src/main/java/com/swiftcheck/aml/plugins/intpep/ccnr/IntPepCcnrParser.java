package com.swiftcheck.aml.plugins.intpep.ccnr;

import java.util.List;

import org.pf4j.Extension;

/**
 * <b>int_pep_ccnr</b> – Central Commission for the Navigation of the Rhine (CCNR) (Story 14, organisations internationales listées par le Tribunal
 * administratif du Conseil de l'Europe). Les personnes sont lues par les règles du paramètre {@code pages} (voir
 * {@link Rules}) : une expression par forme de bloc de chaque page.
 *
 * <p>Site ccr-zkr.org (Story 14, lien 147, accueil suivi comme hub). Les juges, juges suppléants et la greffière sont
 * lus sur la page de la Chambre des appels ; le comité de direction du Secrétariat (Secrétaire général, adjoint,
 * Ingénieur en chef) dans le PDF « Composition du Secrétariat » lié depuis la page du Secrétariat. Le président de la
 * réunion plénière (présidence tournante entre États membres) n'est nommé sur aucune page.
 */
@Extension
public class IntPepCcnrParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-ccnr";

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "Central Commission for the Navigation of the Rhine (CCNR)";
    }

    @Override
    protected List<Member> extract(Page page) {
        return Rules.apply(page);
    }
}
