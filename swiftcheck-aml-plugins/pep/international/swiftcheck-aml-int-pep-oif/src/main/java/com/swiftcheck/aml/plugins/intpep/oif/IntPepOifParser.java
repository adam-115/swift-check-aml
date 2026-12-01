package com.swiftcheck.aml.plugins.intpep.oif;

import java.util.List;

import org.pf4j.Extension;

/**
 * <b>int_pep_oif</b> – Organisation internationale de la Francophonie (OIF) (Story 14, organisations internationales listées par le Tribunal
 * administratif du Conseil de l'Europe). Les personnes sont lues par les règles du paramètre {@code pages} (voir
 * {@link Rules}) : une expression par forme de bloc de chaque page.
 */
@Extension
public class IntPepOifParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-oif";

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "Organisation internationale de la Francophonie (OIF)";
    }

    @Override
    protected List<Member> extract(Page page) {
        return Rules.apply(page);
    }
}
