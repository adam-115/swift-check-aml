package com.swiftcheck.aml.plugins.depep.ob.st;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Une page du référentiel de liens, telle que le paramètre {@code pages} du parser la décrit (tableau JSON) :
 * <pre>{"url": "...", "organ": "Executive Board", "class": "D", "level": 1, "candidate": false, "hub": false}</pre>
 * <ul>
 *   <li>{@code organ} : organe affiché dans la fonction (ex. « Board of Supervisors ») ;</li>
 *   <li>{@code class} et {@code level} : Classe PEP (lettre) et Level (1 à 4) de la spec, stockés séparément ;</li>
 *   <li>{@code candidate} : membres à marquer {@code pep_candidate: true} (secteur privé des groupes consultatifs) ;</li>
 *   <li>{@code hub} : page de navigation ou de présentation sans liste de personnes (suivie, sans extraction).</li>
 *   <li>{@code render} : page dont le contenu est écrit par JavaScript, lue par le service navigateur ;</li>
 *   <li>{@code rules} : règles d'extraction de la page (voir {@link Rules}), pour les parsers qui les lisent.</li>
 * </ul>
 * L'URL est gardée à l'identique (ancre comprise) : l'ancre choisit la section lue quand le site en a.
 */
public record PageSpec(String url, String organ, String pepClass, int level, boolean candidate, boolean hub,
        boolean render, JsonNode rules) {

    private static final ObjectMapper JSON = new ObjectMapper();

    public static List<PageSpec> parse(String json) {
        return parse(json, null);
    }

    /**
     * Pages du paramètre {@code pages} ; une page sans {@code rules} reçoit les règles communes {@code defaultRules}
     * (paramètre {@code rules} du parser, tableau JSON), si elles sont données.
     */
    public static List<PageSpec> parse(String json, String defaultRules) {
        JsonNode common = null;
        if (defaultRules != null && !defaultRules.isBlank()) {
            try {
                common = JSON.readTree(defaultRules);
            } catch (Exception e) {
                throw new IllegalStateException("Paramètre « rules » illisible (tableau JSON attendu) : " + e.getMessage(), e);
            }
        }
        List<PageSpec> pages = parsePages(json);
        if (common == null) {
            return pages;
        }
        List<PageSpec> out = new ArrayList<>();
        for (PageSpec s : pages) {
            out.add(s.rules() != null || s.hub() ? s
                    : new PageSpec(s.url(), s.organ(), s.pepClass(), s.level(), s.candidate(), s.hub(), s.render(), common));
        }
        return out;
    }

    private static List<PageSpec> parsePages(String json) {
        if (json == null || json.isBlank()) {
            throw new IllegalStateException("Paramètre « pages » manquant : tableau JSON des pages à lire.");
        }
        try {
            List<PageSpec> pages = new ArrayList<>();
            for (JsonNode n : JSON.readTree(json)) {
                String url = n.path("url").asText("").trim();
                if (url.isEmpty()) {
                    throw new IllegalStateException("Page sans « url » dans le paramètre « pages » : " + n);
                }
                pages.add(new PageSpec(url, n.path("organ").asText("").trim(), n.path("class").asText("H").trim(),
                        n.path("level").asInt(2), n.path("candidate").asBoolean(false), n.path("hub").asBoolean(false),
                        n.path("render").asBoolean(false), n.has("rules") ? n.get("rules") : null));
            }
            if (pages.isEmpty()) {
                throw new IllegalStateException("Paramètre « pages » vide.");
            }
            return pages;
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Paramètre « pages » illisible (tableau JSON attendu) : " + e.getMessage(), e);
        }
    }

    /** Adresse sans ancre : deux pages qui ne diffèrent que par l'ancre ne sont téléchargées qu'une fois. */
    public String fetchUrl() {
        int i = url.indexOf('#');
        return i < 0 ? url : url.substring(0, i);
    }

    /** Ancre de l'URL (sans le #), ou chaîne vide. */
    public String fragment() {
        int i = url.indexOf('#');
        return i < 0 ? "" : url.substring(i + 1);
    }
}
