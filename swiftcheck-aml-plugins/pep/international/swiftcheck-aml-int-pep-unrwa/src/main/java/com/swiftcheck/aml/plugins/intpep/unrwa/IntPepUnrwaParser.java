package com.swiftcheck.aml.plugins.intpep.unrwa;

import java.util.List;

import org.pf4j.Extension;

/**
 * <b>int_pep_unrwa</b> – United Nations Relief and Works Agency (UNRWA) (Story 14, organisations internationales listées par le Tribunal
 * administratif du Conseil de l'Europe). Les personnes sont lues par les règles du paramètre {@code pages} (voir
 * {@link Rules}) : une expression par forme de bloc de chaque page.
 */
@Extension
public class IntPepUnrwaParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-unrwa";

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "United Nations Relief and Works Agency (UNRWA)";
    }

    @Override
    protected List<Member> extract(Page page) {
        return Rules.apply(page);
    }
}
