package com.swiftcheck.aml.plugins.depep.ob.ni;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/**
 * Texte des pages, ligne par ligne : HTML (contenu principal, sans menus ni scripts) ou PDF (PDFBox). Les pages du
 * Conseil de l'Europe (Liferay) écrivent une personne sur une ligne et sa fonction sur la suivante : les extracteurs
 * lisent ces lignes plutôt que des sélecteurs CSS propres à chaque gabarit.
 */
public final class Text {

    /** « Prénom NOM » : prénom(s) en minuscules, nom en majuscules, « a.i. » éventuel (organigramme, cabinet). */
    public static final Pattern UPPER_NAME = Pattern.compile(
            "^((?:(?:\\p{Lu}[\\p{Ll}\\p{M}’'-]+|\\p{Lu}\\.)[ -]?)+?)\\s+(\\p{Lu}{1,3}[’']?\\p{Lu}[\\p{Lu}\\p{M}’'-]*(?:\\s+\\p{Lu}[\\p{Lu}\\p{M}’'-]*)*)"
                    + "(\\s+a\\.i\\.)?$");

    /** « 18 September 2024 », « 1er avril 2018 » ; une année à cinq chiffres (« 20024 », coquille du site) est lue « 2024 ». */
    private static final Pattern DAY_MONTH_YEAR = Pattern.compile("(\\d{1,2})(?:er)? (\\p{L}+) (\\d{4}|20\\d{3})(?!\\d)");

    /** Fonction collée au nom par des balises en ligne (« Herr Lennart SiefertOberbürgermeister ») : un espace est remis. */
    private static final Pattern GLUED_ROLE = Pattern.compile("(?<=\\p{Ll})(?=Oberbürgermeister|Bürgermeister|Beigeordnete)");

    private Text() {
    }

    /** Lignes non vides du contenu principal d'une page HTML. */
    public static List<String> lines(Document doc) {
        Document copy = doc.clone();
        copy.select("script, style, noscript, nav, .portlet-navigation, .breadcrumb").remove();
        // en-tête et pied de page retirés ; pas ceux d'un bloc de contenu (« frame-header » TYPO3 : titre
        // « Oberbürgermeister » et nom du maire en sous-titre ; carte de contact : fonction dans le <footer> de l'<address>)
        for (Element h : copy.select("header, footer")) {
            if (!h.hasClass("frame-header") && h.parents().stream().noneMatch(p -> p.is("main, article, address, .card"))) {
                h.remove();
            }
        }
        // parties du nom dans des <span> voisins séparés par une marge CSS (« Dr. Silvia Ristow »)
        copy.select("span + span").before(" ");
        // le corps entier (sans en-tête, menus ni pied de page) : sur les sites des villes, le titre « Oberbürgermeister »
        // est souvent hors du bloc de contenu
        return lines(copy.body());
    }

    /** Lignes non vides d'un élément (un saut de ligne par paragraphe, cellule, titre ou {@code <br>}). */
    public static List<String> lines(Element root) {
        Element e = root.clone();
        e.select("br").after("\n");
        e.select("p, div, li, h1, h2, h3, h4, h5, h6, tr, td, th, dt, dd, span.small").after("\n");
        return split(e.wholeText());
    }

    /** Lignes non vides du texte d'un PDF. */
    public static List<String> pdfLines(Path pdf) {
        try (PDDocument d = PDDocument.load(pdf.toFile())) {
            return split(new PDFTextStripper().getText(d));
        } catch (IOException e) {
            throw new IllegalStateException("PDF illisible : " + e.getMessage(), e);
        }
    }

    private static List<String> split(String text) {
        List<String> out = new ArrayList<>();
        for (String l : text.split("\\R")) {
            // Unicode composé (« Oberbürgermeister » décomposé sur certains sites) ; trait d'union conditionnel
            // (« Oberbürger&shy;meister ») retiré
            String t = Names.clean(GLUED_ROLE.matcher(java.text.Normalizer.normalize(l, java.text.Normalizer.Form.NFC)
                    .replace("­", "")).replaceAll(" "));
            if (!t.isEmpty()) {
                out.add(t);
            }
        }
        return out;
    }

    /** Libellés de pays des sites du Conseil de l'Europe que le normaliseur commun ne connaît pas. */
    private static final java.util.Map<String, String> COUNTRY_ALIASES = java.util.Map.ofEntries(
            java.util.Map.entry("slovak republic", "sk"), java.util.Map.entry("république slovaque", "sk"),
            java.util.Map.entry("türkiye", "tr"), java.util.Map.entry("turkiye", "tr"),
            java.util.Map.entry("azerbaïjan", "az"), java.util.Map.entry("azerbaïdjan", "az"),
            java.util.Map.entry("kosovo", "xk"), java.util.Map.entry("kosovo*", "xk"),
            java.util.Map.entry("north macedonia", "mk"), java.util.Map.entry("macédoine du nord", "mk"),
            java.util.Map.entry("republic of moldova", "md"), java.util.Map.entry("république de moldova", "md"),
            java.util.Map.entry("holy see", "va"), java.util.Map.entry("saint-siège", "va"),
            java.util.Map.entry("czech republic", "cz"), java.util.Map.entry("tchéquie", "cz"),
            java.util.Map.entry("usa", "us"), java.util.Map.entry("u.s.a.", "us"), java.util.Map.entry("uk", "gb"),
            java.util.Map.entry("kyrgyz republic", "kg"), java.util.Map.entry("côte d’ivoire", "ci"),
            java.util.Map.entry("côte d'ivoire", "ci"), java.util.Map.entry("republic of korea", "kr"));

    /**
     * Code ISO-2 d'une ligne qui n'est qu'un nom de pays (« Slovak Republic », « Türkiye », « France »), ou null. Les
     * lignes de deux lettres ne sont pas prises pour des codes (« Mr », « Ms »).
     */
    public static String country(String line) {
        String l = Names.clean(line);
        String alias = COUNTRY_ALIASES.get(l.toLowerCase(Locale.ROOT));
        if (alias != null) {
            return alias;
        }
        if (l.length() < 4 || l.length() > 40) {
            return null;
        }
        return alias != null ? alias : com.swiftcheck.aml.sdk.CountryNormalizer.toIsoCode(l);
    }

    /** Date « 18 September 2024 » / « 1er septembre 2026 » au format ISO, ou null. */
    public static String isoDate(String text) {
        if (text == null) {
            return null;
        }
        Matcher m = DAY_MONTH_YEAR.matcher(text);
        if (!m.find()) {
            return null;
        }
        String year = m.group(3).length() == 5 ? "20" + m.group(3).substring(3) : m.group(3);
        String raw = m.group(1) + " " + m.group(2) + " " + year;
        for (Locale l : new Locale[] {Locale.ENGLISH, Locale.FRENCH}) {
            try {
                return LocalDate.parse(raw, DateTimeFormatter.ofPattern("d MMMM yyyy", l)).toString();
            } catch (DateTimeParseException e) {
                // langue suivante
            }
        }
        return null;
    }
}
