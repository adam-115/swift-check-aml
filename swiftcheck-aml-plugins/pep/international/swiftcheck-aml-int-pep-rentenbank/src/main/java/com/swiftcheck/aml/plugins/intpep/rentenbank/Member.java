package com.swiftcheck.aml.plugins.intpep.rentenbank;

/**
 * Une personne lue sur une page, avec sa fonction dans l'organe de la page.
 *
 * @param name        nom tel qu'affiché (titres compris : ils sont isolés à l'écriture)
 * @param role        fonction dans l'organe, libellé d'origine (ex. « Vice-Chair », « Alternate »), ou null
 * @param country     pays représenté ou de rattachement (libellé ou code), ou null
 * @param institution institution d'origine (ex. autorité nationale), ou null
 * @param profileUrl  page de profil ou CV de la personne, ou null
 * @param level       Level propre à cette personne s'il diffère de celui de la page, ou null
 */
public record Member(String name, String role, String country, String institution, String profileUrl, Integer level) {

    public static Member of(String name, String role) {
        return new Member(name, role, null, null, null, null);
    }

    public Member withRole(String newRole) {
        return new Member(name, newRole, country, institution, profileUrl, level);
    }

    public Member withLevel(Integer newLevel) {
        return new Member(name, role, country, institution, profileUrl, newLevel);
    }
}
