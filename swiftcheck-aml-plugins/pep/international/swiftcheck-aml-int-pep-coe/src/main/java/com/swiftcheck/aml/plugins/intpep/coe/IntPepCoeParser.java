package com.swiftcheck.aml.plugins.intpep.coe;

import java.util.List;

import org.pf4j.Extension;

/**
 * <b>int_pep_coe</b> – Conseil de l'Europe (Story 14, liens 1 à 38 et 43 à 64, 148 à 156) : un parser pour le site
 * {@code coe.int} et ses sous-domaines ({@code rm.coe.int} pour les PDF, {@code echr.coe.int}, {@code venice.coe.int},
 * {@code pace.coe.int}) et l'API publique {@code congress-connect-public-api.coe.int} que les pages du Congrès lisent.
 * La Banque de développement ({@code coebank.org}) a son propre parser, {@code int_pep_ceb}.
 *
 * <p>Chaque page est confiée à l'extraction de son organe, choisie d'après l'adresse :
 * <ul>
 *   <li>{@link SecretariatPages} : Secrétaire Général et adjointe, anciens SG, Cabinet, organigramme, directeurs
 *       généraux, Envoyée spéciale, bureaux extérieurs ;</li>
 *   <li>{@link CommitteeOfMinistersPages} : ministres, Représentants permanents, Bureau, présidence, Secrétariat ;</li>
 *   <li>{@link CongressPages} : membres, Bureau, chambres, membres honoraires, Secrétaire Général, GIE ;</li>
 *   <li>{@link EchrPages} : juges, juges depuis 1959, Greffe, ancienne Présidente ;</li>
 *   <li>{@link CommissionerPages} : Commissaire, anciens Commissaires, direction du Bureau ;</li>
 *   <li>{@link TribunalPages} : Tribunal administratif et compositions depuis 1965 ;</li>
 *   <li>{@link OacPages} : Comité consultatif de surveillance ;</li>
 *   <li>{@link VenicePages} : Commission de Venise ;</li>
 *   <li>{@link MonitoringPages} : GRECO, MONEYVAL, CPT, ECRI, CEDS, GREVIO, GRETA.</li>
 * </ul>
 * Les pages de l'APCE ({@code pace.coe.int}) renvoient un défi anti-robot : elles ne sont pas dans le paramètre
 * {@code pages} tant qu'aucune source lisible n'existe.
 */
@Extension
public class IntPepCoeParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-coe";

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "Council of Europe";
    }

    @Override
    protected List<Member> extract(Page page) {
        String url = page.spec().fetchUrl();
        if (url.contains("echr.coe.int")) {
            return EchrPages.extract(page);
        }
        if (url.contains("/web/congress/") || url.contains("congress-connect-public-api.coe.int")) {
            return CongressPages.extract(page);
        }
        if (url.contains("/web/cm/") || url.contains("/web/presidency/")) {
            return CommitteeOfMinistersPages.extract(page);
        }
        if (url.contains("/web/commissioner")) {
            return CommissionerPages.extract(page);
        }
        if (url.contains("/web/tribunal/") || url.contains("rm.coe.int/differentes-compositions")) {
            return TribunalPages.extract(page);
        }
        if (url.contains("/oversight-advisory-committee/")) {
            return OacPages.extract(page);
        }
        if (url.contains("/venice-commission/") || url.contains("venice.coe.int")) {
            return VenicePages.extract(page);
        }
        if (url.matches(".*/web/(greco|moneyval|cpt|european-commission-against-racism-and-intolerance|european-social-charter"
                + "|istanbul-convention|anti-human-trafficking|ingo)(/.*)?$") || url.endsWith("/monitoring-bodies")) {
            return MonitoringPages.extract(page);
        }
        return SecretariatPages.extract(page);
    }
}
