package com.swiftcheck.aml.plugins.intpep.caricom;

import java.util.List;

import org.pf4j.Extension;

/**
 * <b>int_pep_caricom</b> – Caribbean Community Administrative Tribunal (CCAT) (Story 14, organisations internationales listées par le Tribunal
 * administratif du Conseil de l'Europe). Les personnes sont lues par les règles du paramètre {@code pages} (voir
 * {@link Rules}) : une expression par forme de bloc de chaque page.
 *
 * <p>Site ccat.caricom.org (Story 14, lien 87). Il n'a pas de page de composition : l'accueil et « About us » sont
 * des hubs, et les juges, présidents et greffier sont lus dans les communiqués du site (lancement de 2020 avec les
 * cinq premiers membres, mandat de quatre ans ; élection de la présidente en 2022, mandat de deux ans ; webinaire
 * d'avril 2026). Les durées de mandat écrites en toutes lettres sont portées par les dates fixes des règles.
 */
@Extension
public class IntPepCaricomParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-caricom";

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "Caribbean Community Administrative Tribunal (CCAT)";
    }

    @Override
    protected List<Member> extract(Page page) {
        return Rules.apply(page);
    }
}
