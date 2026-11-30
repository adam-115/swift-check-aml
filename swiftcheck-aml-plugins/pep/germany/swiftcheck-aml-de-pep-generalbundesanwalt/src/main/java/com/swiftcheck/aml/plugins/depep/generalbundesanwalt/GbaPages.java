package com.swiftcheck.aml.plugins.depep.generalbundesanwalt;

import java.util.List;

/**
 * Les 20 liens de la Story 13, avec leur rôle dans la lecture, leur Classe PEP et leur Level.
 *
 * <ul>
 *   <li>{@link Kind#HOLDER} : page du Generalbundesanwalt en poste (fait foi pour le titulaire) ;</li>
 *   <li>{@link Kind#HUB} : liste des anciens titulaires (sert à trouver les fiches et à contrôler les dates) ;</li>
 *   <li>{@link Kind#PROFILE} : fiche d'un ancien titulaire (fait foi pour les dates de mandat) ;</li>
 *   <li>{@link Kind#STRUCTURE} : organigramme et Leitung und Verwaltung, Level 3, sans nom (empreinte suivie,
 *       apparition de noms signalée) ;</li>
 *   <li>{@link Kind#INSTITUTION} : pages institutionnelles, presse et accueil, HORS-PEP Level 4 (empreinte seule).</li>
 * </ul>
 */
public final class GbaPages {

    public enum Kind { HOLDER, HUB, PROFILE, STRUCTURE, INSTITUTION }

    public record Spec(String url, Kind kind, String pepClass, int level, String label) {
    }

    static final String BASE = "https://www.generalbundesanwalt.de/DE/";

    public static final List<Spec> DEFAULT = List.of(
            new Spec(BASE + "Generalbundesanwalt/generalbundesanwalt_node.html", Kind.HOLDER, "J", 2,
                    "Generalbundesanwalt en poste"),
            new Spec(BASE + "Wir-ueber-uns/ehemalige-Generalbundesanwaelte/ehemalige-anwaelte-node.html", Kind.HUB, "J", 2,
                    "Anciens Generalbundesanwälte"),
            profile("PeterFrank/Dr-Peter-Frank.html"),
            profile("HaraldRange/HaraldRange-node.html"),
            profile("MonikaHarms/MonikaHarms-node.html"),
            profile("KayNehm/KayNehm-node.html"),
            profile("AlexandervonStahl/AlexandervonStahl-node.html"),
            profile("KurtRebmann/kurt-rebamann-node.html"),
            profile("SiegfriedBuback/siegfried-buback-node.html"),
            profile("LudwigMartin/LudwigMartin-node.html"),
            profile("WolfgangFraenkel/WolfgangFraenkel-node.html"),
            profile("MaxGuede/MaxGuede-node.html"),
            profile("CarlWiechmann/CarlWiechmann-node.html"),
            new Spec(BASE + "Wir-ueber-uns/Organigramm/Organigramm-node.html", Kind.STRUCTURE, "J", 3, "Organigramme"),
            new Spec("https://www.generalbundesanwalt.de/SharedDocs/ueber-uns-Organigramm.png?__blob=publicationFile&v=14",
                    Kind.STRUCTURE, "J", 3, "Organigramme (image)"),
            new Spec(BASE + "Wir-ueber-uns/Leitung_und_Verwaltung/Leitung_und_Verwaltung_node.html", Kind.STRUCTURE, "J", 3,
                    "Leitung und Verwaltung"),
            new Spec(BASE + "Generalbundesanwalt/Stellung-Generalbundesanwalt/Stellung-Generalbundesanwalt-node.html",
                    Kind.INSTITUTION, "HORS-PEP", 4, "Rechtliche Stellung"),
            new Spec(BASE + "Generalbundesanwalt/Unsere_Zustaendigkeit/unsere-zustaendigkeit_node.html", Kind.INSTITUTION,
                    "HORS-PEP", 4, "Zuständigkeit"),
            new Spec(BASE + "Presse/Pressestelle/pressestelle-node.html", Kind.INSTITUTION, "HORS-PEP", 4, "Pressestelle"),
            new Spec(BASE + "Home/home_node.html", Kind.INSTITUTION, "HORS-PEP", 4, "Accueil"));

    private static Spec profile(String path) {
        return new Spec(BASE + "Wir-ueber-uns/" + path, Kind.PROFILE, "J", 2, "Ancien Generalbundesanwalt");
    }

    /** Nom du fichier brut d'une page : dernier segment du chemin, sans paramètres. */
    public static String fileName(String url) {
        String path = url.replaceFirst("[?#].*$", "");
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private GbaPages() {
    }
}
