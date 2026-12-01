package com.swiftcheck.aml.plugins.intpep.commonwealth;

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
public final class IntlPepTestSupport {

    private IntlPepTestSupport() {
    }

    /** Convertit les pages du dossier, dans un dossier brut temporaire. */
    public static IntlPepParser.Result run(IntlPepParser parser, Path pagesDir) throws Exception {
        List<PageSpec> specs = PageSpec.parse(Files.readString(pagesDir.resolve("pages.json"), StandardCharsets.UTF_8));
        Path raw = Files.createTempDirectory("intpep-test");
        return parser.convert(specs, IntlPepParser.offline(pagesDir, specs), raw, 0);
    }

    public static List<FtmEntity> persons(IntlPepParser.Result result) {
        List<FtmEntity> out = new ArrayList<>();
        for (FtmEntity e : result.dataset().entities()) {
            if ("Person".equals(e.getSchema())) {
                out.add(e);
            }
        }
        return out;
    }

    /** Fiche dont le nom est exactement {@code name}, ou null. */
    public static FtmEntity person(IntlPepParser.Result result, String name) {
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
