package com.swiftcheck.aml.plugins.depep.ob.bw;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Banc de mesure des règles communes (hors build normal) : {@code -Dcoverage=<dossier>} où le dossier contient
 * {@code mayor-pages.json} (pages et maires attendus), {@code rules.json} (règles à mesurer) et {@code mayors/}
 * (pages téléchargées, {@code status.json}). Écrit {@code coverage.txt} dans le dossier.
 */
class RulesCoverageCheck {

    @Test
    @EnabledIfSystemProperty(named = "coverage", matches = ".+")
    void measure() throws Exception {
        Path dir = Path.of(System.getProperty("coverage"));
        ObjectMapper json = new ObjectMapper();
        JsonNode pages = json.readTree(dir.resolve("mayor-pages.json").toFile());
        JsonNode status = json.readTree(dir.resolve("mayors/status.json").toFile());
        String rules = Files.readString(dir.resolve("rules.json"), StandardCharsets.UTF_8);
        // règles propres à certaines pages (par ville), facultatives
        JsonNode pageRules = Files.exists(dir.resolve("page-rules.json"))
                ? json.readTree(dir.resolve("page-rules.json").toFile()) : json.createObjectNode();
        Map<String, int[]> byLand = new TreeMap<>(); // ok, faux, rien, inaccessible
        List<String> report = new ArrayList<>();
        Map<String, String> read = new TreeMap<>(); // fichier -> nom lu \t fonction (read.json, pour les tests des plugins)
        for (int i = 0; i < status.size(); i++) {
            JsonNode s = status.get(i);
            JsonNode p = pages.get(s.path("i").asInt() - 1);
            String land = p.path("land").asText();
            int[] c = byLand.computeIfAbsent(land, k -> new int[4]);
            String expected = p.path("mayor").asText();
            if (s.path("code").asInt() != 200 || s.path("file").isNull()) {
                c[3]++;
                report.add("INACCESSIBLE\t" + land + "\t" + p.path("city").asText() + "\t" + s.path("code").asText()
                        + " " + s.path("error").asText("") + "\t" + p.path("url").asText());
                continue;
            }
            Path file = dir.resolve("mayors").resolve(s.path("file").asText());
            JsonNode own = pageRules.get(p.path("city").asText());
            String spec = "[{\"url\":" + json.writeValueAsString(p.path("url").asText()) + ",\"organ\":"
                    + json.writeValueAsString(p.path("city").asText() + " (" + land + ")") + ",\"class\":\"B\",\"level\":"
                    + p.path("level").asInt() + (own == null ? "" : ",\"rules\":" + json.writeValueAsString(own)) + "}]";
            PageSpec ps = PageSpec.parse(spec, rules).get(0);
            Document doc = MayorPepParser.isPdf(file) ? new Document(ps.url())
                    : Jsoup.parse(file.toFile(), null, ps.url());
            List<Member> got;
            try {
                got = new DePepObBwParser().extract(new Page(ps, doc, "x", file.getFileName().toString(), file));
            } catch (RuntimeException e) {
                System.out.println("EXCEPTION " + file.getFileName() + " " + e);
                got = List.of();
            }
            if (List.of(System.getProperty("debug", "").split(",")).contains(file.getFileName().toString())) {
                System.out.println("FICHIER " + file.getFileName() + " " + p.path("city").asText());
                String last = fold(expected).replaceAll(".* ", "");
                List<String> lines = Text.lines(doc);
                for (int k = 0; k < lines.size(); k++) {
                    if (fold(lines.get(k)).contains(last)) {
                        System.out.println("LIGNES " + lines.subList(Math.max(0, k - 2), Math.min(lines.size(), k + 2)));
                    }
                }
                System.out.println("REGLES " + Rules.apply(new Page(ps, doc, "x", "x", file)));
            }
            if (!got.isEmpty()) {
                read.put(file.getFileName().toString(), got.get(0).name() + "\t" + got.get(0).role());
            }
            if (got.isEmpty()) {
                c[2]++;
                report.add("RIEN\t" + land + "\t" + p.path("city").asText() + "\tattendu " + expected + "\t" + file.getFileName());
            } else if (same(got.get(0).name(), expected)) {
                c[0]++;
            } else {
                c[1]++;
                report.add("FAUX\t" + land + "\t" + p.path("city").asText() + "\tlu « " + got.get(0).name() + " » ("
                        + got.get(0).role() + ") attendu " + expected + "\t" + file.getFileName());
            }
        }
        StringBuilder out = new StringBuilder();
        int[] t = new int[4];
        byLand.forEach((land, c) -> {
            out.append(String.format("%-24s ok %3d  faux %3d  rien %3d  inaccessible %3d", land, c[0], c[1], c[2], c[3]))
                    .append('\n');
            for (int k = 0; k < 4; k++) {
                t[k] += c[k];
            }
        });
        out.append(String.format("%-24s ok %3d  faux %3d  rien %3d  inaccessible %3d", "TOTAL", t[0], t[1], t[2], t[3]))
                .append("\n\n");
        report.forEach(r -> out.append(r).append('\n'));
        Files.writeString(dir.resolve("coverage.txt"), out.toString(), StandardCharsets.UTF_8);
        json.writerWithDefaultPrettyPrinter().writeValue(dir.resolve("read.json").toFile(), read);
        System.out.println(out.substring(0, out.indexOf("\n\n")));
    }

    /** Même nom de famille (accents, ß et titres ignorés). */
    static boolean same(String got, String expected) {
        String g = fold(Names.withoutTitle(got));
        String[] e = fold(expected.replaceAll("^(?:(?:Prof|Dr)\\.?(?:-Ing\\.)?\\s+)+", "")).split(" ");
        return g.contains(e[e.length - 1]);
    }

    static String fold(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").replace("ß", "ss")
                .toLowerCase(Locale.ROOT);
    }
}
