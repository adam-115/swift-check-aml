package com.swiftcheck.aml.plugins.depep.ob.hb;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.swiftcheck.aml.sdk.FtmEntity;

/**
 * Aide aux tests des plugins : relit un dossier de pages archivées ({@code pages.json} + {@code page-01.html}…) sans
 * réseau, et donne accès aux fiches produites.
 */
public final class MayorPepTestSupport {

    private MayorPepTestSupport() {
    }

    /** Convertit les pages du dossier, dans un dossier brut temporaire. */
    public static MayorPepParser.Result run(MayorPepParser parser, Path pagesDir) throws Exception {
        List<PageSpec> specs = specs(pagesDir);
        Path raw = Files.createTempDirectory("obpep-test");
        return parser.convert(specs, MayorPepParser.offline(pagesDir, specs), raw, 0);
    }

    /** Pages du dossier ({@code pages.json}) avec les règles communes ({@code rules.json}, paramètre {@code rules}). */
    public static List<PageSpec> specs(Path pagesDir) throws java.io.IOException {
        Path rules = pagesDir.resolve("rules.json");
        return PageSpec.parse(Files.readString(pagesDir.resolve("pages.json"), StandardCharsets.UTF_8),
                Files.exists(rules) ? Files.readString(rules, StandardCharsets.UTF_8) : null);
    }

    public static List<FtmEntity> persons(MayorPepParser.Result result) {
        List<FtmEntity> out = new ArrayList<>();
        for (FtmEntity e : result.dataset().entities()) {
            if ("Person".equals(e.getSchema())) {
                out.add(e);
            }
        }
        return out;
    }

    /** Fiche dont le nom est exactement {@code name}, ou null. */
    public static FtmEntity person(MayorPepParser.Result result, String name) {
        for (FtmEntity e : persons(result)) {
            if (e.getValues("name").contains(name)) {
                return e;
            }
        }
        return null;
    }

    /** Résumé lisible d'une fiche (nom | titre | pays | fonctions | notes de classe). */
    public static String describe(FtmEntity p) {
        List<String> notes = new ArrayList<>();
        for (String n : p.getValues("notes")) {
            if (!n.startsWith("source:")) {
                notes.add(n);
            }
        }
        return String.join(" ", p.getValues("name")) + " | " + String.join(",", p.getValues("title")) + " | "
                + String.join(",", p.getValues("country")) + " | " + String.join(" ; ", p.getValues("position")) + " | "
                + String.join(" ; ", notes);
    }
}
