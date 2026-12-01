package com.swiftcheck.aml.plugins.intpep.commonwealth;

/**
 * Une personne lue sur une page, avec sa fonction dans l'organe de la page.
 *
 * @param name        nom tel qu'affiché (titres compris : ils sont isolés à l'écriture)
 * @param role        fonction dans l'organe, libellé d'origine (ex. « Vice-Chair », « Alternate »), ou null
 * @param country     pays représenté ou de rattachement (libellé ou code), ou null
 * @param institution institution d'origine (ex. autorité nationale), ou null
 * @param profileUrl  page de profil ou CV de la personne, ou null
 * @param level       Level propre à cette personne s'il diffère de celui de la page, ou null
 * @param startDate   début du mandat (« 2019 », « 2019-09 » ou « 2019-09-18 »), ou null
 * @param endDate     fin du mandat, ou null si le mandat est en cours : une fonction terminée est écrite
 *                    {@code status: ended} et le core en déduit COOLING (moins de 12 mois) ou ancien PEP
 */
public record Member(String name, String role, String country, String institution, String profileUrl, Integer level,
        String startDate, String endDate) {

    public Member(String name, String role, String country, String institution, String profileUrl, Integer level) {
        this(name, role, country, institution, profileUrl, level, null, null);
    }

    public static Member of(String name, String role) {
        return new Member(name, role, null, null, null, null);
    }

    public Member withRole(String newRole) {
        return new Member(name, newRole, country, institution, profileUrl, level, startDate, endDate);
    }

    public Member withLevel(Integer newLevel) {
        return new Member(name, role, country, institution, profileUrl, newLevel, startDate, endDate);
    }

    public Member withTerm(String start, String end) {
        return new Member(name, role, country, institution, profileUrl, level, start, end);
    }

    /** Vrai si le mandat est terminé (date de fin connue). */
    public boolean ended() {
        return endDate != null && !endDate.isBlank();
    }
}
