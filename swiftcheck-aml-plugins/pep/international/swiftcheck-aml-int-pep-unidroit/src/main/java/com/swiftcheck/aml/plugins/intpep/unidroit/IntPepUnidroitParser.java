package com.swiftcheck.aml.plugins.intpep.unidroit;

import java.util.List;

import org.pf4j.Extension;

/**
 * <b>int_pep_unidroit</b> – International Institute for the Unification of Private Law (UNIDROIT) (Story 14, organisations internationales listées par le Tribunal
 * administratif du Conseil de l'Europe). Les personnes sont lues par les règles du paramètre {@code pages} (voir
 * {@link Rules}) : une expression par forme de bloc de chaque page.
 */
@Extension
public class IntPepUnidroitParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-unidroit";

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "International Institute for the Unification of Private Law (UNIDROIT)";
    }

    @Override
    protected List<Member> extract(Page page) {
        return Rules.apply(page);
    }
}
