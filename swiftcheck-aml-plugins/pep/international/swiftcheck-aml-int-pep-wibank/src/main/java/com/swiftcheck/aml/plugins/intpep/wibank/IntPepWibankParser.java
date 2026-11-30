package com.swiftcheck.aml.plugins.intpep.wibank;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jsoup.nodes.Element;
import org.pf4j.Extension;

/**
 * <b>int_pep_wibank</b> – WIBank (Wirtschafts- und Infrastrukturbank Hessen) (référentiel 11 entités, Story 2 « Banques publiques allemandes ») : Geschäftsleitung (Impressum), Organe (Geschäftsbericht 2025).
 * Classe E, Level 2 pour les organes (Vorstand, Aufsichtsrat, Verwaltungsrat), Level 3 pour les pages d'organisation.
 * Site(s) : www.wibank.de.
 *
 * <p>Lecture, dans l'ordre : tableaux de membres ; noms mis en avant suivis de leur fonction
 * ({@code <strong>Nom</strong><br>Fonction}, titres de cartes) avec la fonction donnée par le titre de section
 * (« Chair: », « Vorsitzender ») ; noms listés dans {@code <meta name="keywords">} ; texte des images
 * (« Nom, Chairman of the Board… »). Une personne présente plusieurs fois sur une page n'est gardée qu'une fois.
 */
@Extension
public class IntPepWibankParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-wibank";

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "Wirtschafts- und Infrastrukturbank Hessen (WIBank)";
    }

    @Override
    protected List<Member> extract(Page page) {
        if (page.spec().fetchUrl().toLowerCase(java.util.Locale.ROOT).matches(".*\\.pdf(\\?.*)?$")) {
            return pdf(page);
        }
        Map<String, Member> byName = new LinkedHashMap<>();
        for (Element table : page.doc().select("table")) {
            List<Member> cells = cellPersons(table);
            List<Member> members = !cells.isEmpty() ? cells
                    : Extractors.tableMembers(table, PersonBlocks.headingRole(Extractors.precedingHeading(table)));
            for (Member m : members) {
                byName.putIfAbsent(Names.key(m.name()), m);
            }
        }
        for (Member m : PersonBlocks.extract(page.doc().body(), page.spec().organ())) {
            byName.putIfAbsent(Names.key(m.name()), m);
        }
        for (Member m : metaKeywords(page)) {
            byName.putIfAbsent(Names.key(m.name()), m);
        }
        // WIBank, mentions légales : « <strong>Management:</strong> » puis « Nom (Fonction)<br>Nom<br>Nom ».
        for (Element label : page.doc().select("p > strong")) {
            if (!Names.clean(label.text()).matches("(?i)(management|geschäftsleitung)\\s*:")) {
                continue;
            }
            Element list = label.parent().nextElementSibling();
            if (list == null) {
                continue;
            }
            for (String line : list.html().split("(?i)<br\\s*/?>")) {
                String t = Names.clean(org.jsoup.Jsoup.parse(line).text());
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(.+?)\\s*\\(([^)]+)\\)$").matcher(t);
                String name = m.matches() ? Names.clean(m.group(1)) : t;
                if (Names.looksLikePerson(name)) {
                    byName.putIfAbsent(Names.key(name), new Member(name, m.matches() ? m.group(2) : "Mitglied der Geschäftsleitung",
                            null, null, null, null));
                }
            }
        }
        for (Member m : imageCaptions(page)) {
            Member known = byName.get(Names.key(m.name()));
            if (known == null || known.role() == null) {
                byName.put(Names.key(m.name()), m);
            }
        }
        return new ArrayList<>(byName.values());
    }

    /**
     * Document PDF (organigramme, liste des membres, rapport) : texte lu ligne à ligne ; une ligne « Nom » suivie
     * d'une ligne de fonction, ou une ligne « Nom, Fonction » / « Nom – Fonction ». Sans PDFBox dans le JAR (plugin
     * sans document PDF dans sa configuration), le PDF est signalé comme illisible.
     */
    static List<Member> pdf(Page page) {
        String text;
        try {
            Class<?> doc = Class.forName("org.apache.pdfbox.pdmodel.PDDocument");
            Object pdf = doc.getMethod("load", java.io.File.class).invoke(null, page.path().toFile());
            try {
                Object stripper = Class.forName("org.apache.pdfbox.text.PDFTextStripper").getConstructor().newInstance();
                text = (String) stripper.getClass().getMethod("getText", doc).invoke(stripper, pdf);
            } finally {
                doc.getMethod("close").invoke(pdf);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("PDF illisible : " + (e.getCause() != null ? e.getCause().getMessage() : e));
        }
        return pdfText(text);
    }

    static List<Member> pdfText(String text) {
        Map<String, Member> byName = new LinkedHashMap<>();
        String[] lines = text.split("\\R");
        for (int i = 0; i < lines.length; i++) {
            String line = Names.clean(lines[i]);
            if (line.isEmpty()) {
                continue;
            }
            // Texte libre d'un PDF : une personne n'est gardée que si un titre ou un mot de fonction l'accompagne.
            Member dashed = Extractors.dashed(line);
            if (dashed != null && PersonBlocks.credible(dashed.name(), dashed.role(), null, null)) {
                byName.putIfAbsent(Names.key(dashed.name()), dashed);
                continue;
            }
            int comma = line.indexOf(',');
            if (comma > 0 && Names.looksLikePerson(line.substring(0, comma))) {
                String rest = Names.clean(line.substring(comma + 1));
                if (PersonBlocks.credible(line.substring(0, comma), rest, null, null)) {
                    byName.putIfAbsent(Names.key(line.substring(0, comma)),
                            new Member(Names.clean(line.substring(0, comma)), rest.isEmpty() ? null : rest, null, null, null, null));
                }
                continue;
            }
            if (Names.looksLikePerson(line)) {
                String next = i + 1 < lines.length ? Names.clean(lines[i + 1]) : "";
                String role = next.isEmpty() || Names.looksLikePerson(next) || next.length() > 120 ? null : next;
                if (PersonBlocks.credible(line, role, null, null)) {
                    byName.putIfAbsent(Names.key(line), new Member(line, role, null, null, null, null));
                }
            }
        }
        return new ArrayList<>(byName.values());
    }

    /**
     * Tableau dont chaque cellule est une personne : « Nom<br>Fonction<br>Organisme » (une ou plusieurs colonnes).
     * Vide si moins de la moitié des cellules remplies sont de cette forme (tableau ordinaire, lu par colonnes).
     */
    static List<Member> cellPersons(Element table) {
        List<Member> out = new ArrayList<>();
        int filled = 0;
        String section = Extractors.precedingHeading(table);
        String tableRole = PersonBlocks.headingRole(section);
        // En-têtes de colonnes qui sont des fonctions (« Chairman | Vice Chairwoman | Members »).
        List<String> columnRoles = new ArrayList<>();
        Element headRow = table.selectFirst("tr:has(th)");
        if (headRow != null) {
            for (Element th : headRow.select("th")) {
                String h = Names.clean(th.text());
                String r = PersonBlocks.headingRole(h);
                columnRoles.add(r != null ? r : h.isEmpty() ? null : h);
            }
        }
        for (Element td : table.select("td")) {
            int col = td.elementSiblingIndex();
            String role = col < columnRoles.size() && columnRoles.get(col) != null
                    ? columnRoles.get(col) + (section != null && tableRole == null ? " (" + Names.clean(section) + ")" : "")
                    : tableRole;
            List<String> lines = new ArrayList<>();
            for (String part : td.html().split("(?i)<br\\s*/?>|</p>")) {
                String t = Names.clean(org.jsoup.Jsoup.parse(part).text());
                if (!t.isEmpty()) {
                    lines.add(t);
                }
            }
            if (lines.isEmpty()) {
                continue;
            }
            filled++;
            if (lines.stream().allMatch(Names::looksLikePerson) && (lines.size() >= 2 || !columnRoles.isEmpty())) {
                // Cellule de noms seuls (titulaire et suppléant, un par ligne) : une personne par ligne.
                lines.forEach(l -> out.add(new Member(l, role, null, null, null, null)));
                continue;
            }
            if (lines.size() >= 2 && Names.looksLikePerson(lines.get(0))) {
                String function = lines.get(1);
                String org = lines.size() > 2 ? String.join(", ", lines.subList(2, lines.size())) : null;
                out.add(role != null ? new Member(lines.get(0), role, null, function + (org == null ? "" : ", " + org), null, null)
                        : new Member(lines.get(0), function, null, org, null, null));
            }
        }
        return out.size() * 2 >= filled && !out.isEmpty() ? out : List.of();
    }

    /** {@code <meta name="keywords" content="Executive Board: Stefan Wintels (CEO), Melanie Kehr, …">}. */
    static List<Member> metaKeywords(Page page) {
        List<Member> out = new ArrayList<>();
        Element meta = page.doc().selectFirst("meta[name=keywords]");
        if (meta == null) {
            return out;
        }
        for (String part : meta.attr("content").split(",")) {
            String p = Names.clean(part.replaceFirst("^[^:]*:", ""));
            String role = null;
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(.+?)\\s*\\(([^)]+)\\)$").matcher(p);
            if (m.matches()) {
                p = Names.clean(m.group(1));
                role = Names.clean(m.group(2));
            }
            if (Names.looksLikePerson(p)) {
                out.add(new Member(p, role, null, null, null, null));
            }
        }
        return out;
    }

    /** {@code <img alt="Rainer Neske, Chairman of the Board of Managing Directors of LBBW">}. */
    static List<Member> imageCaptions(Page page) {
        List<Member> out = new ArrayList<>();
        for (Element img : page.doc().select("img[alt]")) {
            String alt = Names.clean(img.attr("alt"))
                    .replaceFirst("^(?i)(portraitfoto|porträtfoto|foto|photo|bild|portrait|porträt) (von|of)\\s+", "");
            int comma = alt.indexOf(',');
            if (comma < 0) {
                continue;
            }
            String name = Names.clean(alt.substring(0, comma));
            String role = Names.clean(alt.substring(comma + 1));
            if (Names.looksLikePerson(name) && role.matches("(?i).*(board|vorstand|chair|vorsitz|sprecher|direktor|"
                    + "director|officer|geschäftsführ|member|mitglied).*")) {
                out.add(new Member(name, role, null, null, null, null));
            }
        }
        return out;
    }
}
