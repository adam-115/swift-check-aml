package com.swiftcheck.aml.plugins.intpep.otif;

import java.util.List;

import org.pf4j.Extension;

/**
 * <b>int_pep_otif</b> – Intergovernmental Organisation for International Carriage by Rail (OTIF) (Story 14, organisations internationales listées par le Tribunal
 * administratif du Conseil de l'Europe). Les personnes sont lues par les règles du paramètre {@code pages} (voir
 * {@link Rules}) : une expression par forme de bloc de chaque page.
 */
@Extension
public class IntPepOtifParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-otif";

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "Intergovernmental Organisation for International Carriage by Rail (OTIF)";
    }

    @Override
    protected List<Member> extract(Page page) {
        return Rules.apply(page);
    }
}
