package com.swiftcheck.aml.plugins.intpep.satcen;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.List;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.pf4j.Extension;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * <b>int_pep_satcen</b> – European Union Satellite Centre (SatCen) (Story 14, lien 90).
 * <p>
 * satcen.europa.eu est une application Angular : la page d'accueil ne contient pas de texte. Le site lit ses
 * articles sur sa propre API publique, {@code /api/ArticlePerma/<permalink>}, qui renvoie un objet JSON dont le
 * champ {@code text} est le HTML de l'article (ex. {@code director}, {@code deputy_director}). Le parser lit ce champ,
 * puis applique les règles du paramètre {@code pages} (voir {@link Rules}).
 */
@Extension
public class IntPepSatcenParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-satcen";

    private static final ObjectMapper JSON = new ObjectMapper();

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "European Union Satellite Centre (SatCen)";
    }

    @Override
    protected List<Member> extract(Page page) {
        return Rules.apply(article(page));
    }

    /** Page dont le document est le HTML du champ {@code text} de l'article JSON (la page telle quelle sinon). */
    static Page article(Page page) {
        String body;
        try {
            body = Files.readString(page.path()).strip();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (!body.startsWith("{")) {
            return page;
        }
        JsonNode node;
        try {
            node = JSON.readTree(body);
        } catch (IOException e) {
            throw new IllegalStateException("article JSON illisible : " + e.getMessage(), e);
        }
        String html = node.path("text").asText("");
        if (html.isBlank()) {
            throw new IllegalStateException("article JSON sans champ « text »");
        }
        Document doc = Jsoup.parseBodyFragment(dayFirst(html), page.spec().fetchUrl());
        return new Page(page.spec(), doc, page.sha256(), page.rawFile(), page.path());
    }

    private static final java.util.regex.Pattern MONTH_FIRST = java.util.regex.Pattern.compile(
            "\\b(January|February|March|April|May|June|July|August|September|October|November|December)"
                    + "\\s+(\\d{1,2})\\s*(?:<sup>\\s*)?(?:st|nd|rd|th)?(?:\\s*</sup>)?,?\\s+(\\d{4})\\b");

    /** « June 1<sup>st</sup> 2024 » ou « June 1, 2024 » : « 1 June 2024 », forme lue par {@link Text#isoDate}. */
    static String dayFirst(String html) {
        return MONTH_FIRST.matcher(html.replace("&nbsp;", " ")).replaceAll("$2 $1 $3");
    }
}
