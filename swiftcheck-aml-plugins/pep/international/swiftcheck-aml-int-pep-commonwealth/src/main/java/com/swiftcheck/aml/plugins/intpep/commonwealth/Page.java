package com.swiftcheck.aml.plugins.intpep.commonwealth;

import org.jsoup.nodes.Document;

/**
 * Une page téléchargée : sa ligne du référentiel, le HTML lu par jsoup (adresses relatives résolues ; document vide pour un PDF), l'empreinte
 * SHA-256 du contenu brut et le nom du fichier archivé dans le dossier brut de l'exécution.
 */
public record Page(PageSpec spec, Document doc, String sha256, String rawFile, java.nio.file.Path path) {
}
