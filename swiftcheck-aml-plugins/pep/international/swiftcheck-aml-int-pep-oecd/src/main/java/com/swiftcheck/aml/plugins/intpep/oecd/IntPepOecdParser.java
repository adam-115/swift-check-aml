package com.swiftcheck.aml.plugins.intpep.oecd;

import java.util.List;

import org.pf4j.Extension;

/**
 * <b>int_pep_oecd</b> – Organisation for Economic Co-operation and Development (OECD) (Story 14, organisations internationales listées par le Tribunal
 * administratif du Conseil de l'Europe). Les personnes sont lues par les règles du paramètre {@code pages} (voir
 * {@link Rules}) : une expression par forme de bloc de chaque page.
 */
@Extension
public class IntPepOecdParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-oecd";

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "Organisation for Economic Co-operation and Development (OECD)";
    }

    @Override
    protected List<Member> extract(Page page) {
        return Rules.apply(page);
    }
}
