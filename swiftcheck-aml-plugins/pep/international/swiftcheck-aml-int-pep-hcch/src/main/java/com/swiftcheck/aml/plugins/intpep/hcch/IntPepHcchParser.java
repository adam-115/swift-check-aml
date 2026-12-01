package com.swiftcheck.aml.plugins.intpep.hcch;

import java.util.List;

import org.pf4j.Extension;

/**
 * <b>int_pep_hcch</b> – Hague Conference on Private International Law (HCCH) (Story 14, organisations internationales listées par le Tribunal
 * administratif du Conseil de l'Europe). Les personnes sont lues par les règles du paramètre {@code pages} (voir
 * {@link Rules}) : une expression par forme de bloc de chaque page.
 */
@Extension
public class IntPepHcchParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-hcch";

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "Hague Conference on Private International Law (HCCH)";
    }

    @Override
    protected List<Member> extract(Page page) {
        return Rules.apply(page);
    }
}
