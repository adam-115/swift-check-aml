package com.swiftcheck.aml.plugins.intpep.rentenbank;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jsoup.nodes.Element;


import com.swiftcheck.aml.sdk.CountryNormalizer;

/**
 * Extracteurs réutilisables par les plugins : tableaux de membres (avec fusion de lignes et de colonnes), titres
 * « Fonction – Nom » et cellules « Nom (Fonction) ».
 */
public final class Extractors {

    /** Colonnes qui portent un nom de personne. */
    private static final Pattern NAME_HEADER = Pattern.compile(
            "(?i)^(name|names|member|members|member\\s*/\\s*alternate|authority representative|representative|"
                    + "alternate|alternates|nom|membre)$");
    private static final Pattern COUNTRY_HEADER = Pattern.compile("(?i)^(country|nationality|location|pays|state)$");
    private static final Pattern INSTITUTION_HEADER = Pattern.compile(
            "(?i)^(institution|authority|member authority|organisation|organization|institution / authority|position|professional experience)$");
    private static final Pattern ROLE_HEADER = Pattern.compile("(?i)^(status|role|function|fonction)$");

    /** « Nom (Member) », plusieurs fois dans une même cellule. */
    private static final Pattern NAME_WITH_ROLE = Pattern.compile("([^()]+?)\\s*\\(([^()]*)\\)");

    /** Séparateur « Fonction – Nom » ou « Nom – Fonction » (tiret long ou court entouré d'espaces). */
    private static final Pattern DASH = Pattern.compile("\\s+[–—-]\\s+");

    private Extractors() {
    }

    // --- Tableaux -------------------------------------------------------------------------------------------------

    /**
     * Grille d'un tableau, cellules fusionnées ({@code rowspan}, {@code colspan}) recopiées dans chaque case qu'elles
     * couvrent. Chaque ligne a autant de cases que la plus longue.
     */
    public static List<List<Element>> grid(Element table) {
        List<List<Element>> rows = new ArrayList<>();
        List<int[]> pending = new ArrayList<>(); // {col, rowsLeft} par colonne fusionnée vers le bas
        List<Element> pendingCell = new ArrayList<>();
        for (Element tr : table.select("tr")) {
            if (tr.closest("table") != table) {
                continue; // ligne d'un tableau imbriqué
            }
            List<Element> row = new ArrayList<>();
            int col = 0;
            List<Element> cells = new ArrayList<>();
            for (Element child : tr.children()) {
                if (child.tagName().equals("td") || child.tagName().equals("th")) {
                    cells.add(child);
                }
            }
            int c = 0;
            while (c < cells.size() || hasPending(pending, col)) {
                int p = pendingIndex(pending, col);
                if (p >= 0) {
                    row.add(pendingCell.get(p));
                    if (--pending.get(p)[1] == 0) {
                        pending.remove(p);
                        pendingCell.remove(p);
                    }
                    col++;
                    continue;
                }
                if (c >= cells.size()) {
                    break;
                }
                Element cell = cells.get(c++);
                int colspan = span(cell, "colspan");
                int rowspan = span(cell, "rowspan");
                for (int i = 0; i < colspan; i++) {
                    row.add(cell);
                    if (rowspan > 1) {
                        pending.add(new int[] {col, rowspan - 1});
                        pendingCell.add(cell);
                    }
                    col++;
                }
            }
            if (!row.isEmpty()) {
                rows.add(row);
            }
        }
        return rows;
    }

    private static boolean hasPending(List<int[]> pending, int col) {
        return pendingIndex(pending, col) >= 0;
    }

    private static int pendingIndex(List<int[]> pending, int col) {
        for (int i = 0; i < pending.size(); i++) {
            if (pending.get(i)[0] == col) {
                return i;
            }
        }
        return -1;
    }

    private static int span(Element cell, String attr) {
        try {
            return Math.max(1, Math.min(50, Integer.parseInt(cell.attr(attr).trim())));
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    /** Texte d'une cellule, nettoyé. */
    public static String text(Element cell) {
        return cell == null ? "" : Names.clean(cell.text());
    }

    /**
     * Personnes d'un tableau. Avec un en-tête (cellules {@code th}, ou première ligne en gras) : colonnes de noms
     * (Name, Member, Representative, Alternate…), pays, institution et fonction. Sans en-tête : dans chaque ligne, la
     * dernière cellule qui ressemble à un nom, la première cellule servant de fonction (ou de pays si c'en est un).
     * Une cellule pays vide reprend le pays de la ligne précédente (cellule fusionnée vers le bas).
     *
     * @param defaultRole fonction donnée aux personnes sans fonction lue (ex. « Member »)
     */
    public static List<Member> tableMembers(Element table, String defaultRole) {
        List<List<Element>> rows = grid(table);
        List<Member> out = new ArrayList<>();
        if (rows.isEmpty()) {
            return out;
        }
        int headerRow = -1;
        for (int r = 0; r < Math.min(3, rows.size()); r++) {
            if (isHeader(rows.get(r))) {
                headerRow = r;
                break;
            }
        }
        if (headerRow < 0) {
            return headerlessMembers(rows, defaultRole);
        }
        List<Element> header = rows.get(headerRow);
        List<Integer> nameCols = new ArrayList<>();
        int countryCol = -1;
        int institutionCol = -1;
        int roleCol = -1;
        for (int i = 0; i < header.size(); i++) {
            String h = text(header.get(i)).replaceAll("\\s*:$", "");
            if (NAME_HEADER.matcher(h).matches()) {
                nameCols.add(i);
            } else if (countryCol < 0 && COUNTRY_HEADER.matcher(h).matches()) {
                countryCol = i;
            } else if (institutionCol < 0 && INSTITUTION_HEADER.matcher(h).matches()) {
                institutionCol = i;
            } else if (roleCol < 0 && ROLE_HEADER.matcher(h).matches()) {
                roleCol = i;
            }
        }
        if (nameCols.isEmpty()) {
            return headerlessMembers(rows.subList(headerRow + 1, rows.size()), defaultRole);
        }
        String lastCountry = null;
        for (int r = headerRow + 1; r < rows.size(); r++) {
            List<Element> row = rows.get(r);
            // Ligne plus courte que l'en-tête (« Chair of the EBA | Nom ») : fonction puis nom.
            if (row.size() >= 2 && row.size() < header.size() && nameCols.stream().allMatch(c -> c >= row.size())) {
                String label = text(row.get(0));
                for (String[] nr : namesInCell(row.get(row.size() - 1))) {
                    boolean isCountry = CountryNormalizer.toIsoCode(label) != null;
                    out.add(new Member(nr[0], nr[1] != null ? nr[1] : isCountry || label.isEmpty() ? defaultRole : label,
                            isCountry ? label : null, null, link(row.get(row.size() - 1)), null));
                }
                continue;
            }
            String cell = countryCol >= 0 && countryCol < row.size() ? text(row.get(countryCol)) : "";
            String country;
            String roleFromCountryCell = null;
            if (cell.isEmpty() || cell.equals("_")) {
                country = lastCountry;
            } else if (CountryNormalizer.toIsoCode(cell) != null || cell.matches(".*\\b[A-Z]{2}$")) {
                country = cell;
                lastCountry = cell;
            } else {
                // Ligne « Chair of the EBA » dans la colonne des pays : c'est la fonction, pas un pays.
                country = null;
                roleFromCountryCell = cell;
            }
            String institution = institutionCol >= 0 && institutionCol < row.size() ? text(row.get(institutionCol)) : null;
            String rowRole = roleCol >= 0 && roleCol < row.size() ? text(row.get(roleCol)) : null;
            // « | Chair of the EBA | Nom » : la colonne Institution porte la fonction.
            if (roleFromCountryCell == null && institution != null
                    && institution.matches("(?i)^(chair|chairperson|vice[- ]chair(person)?|president|vice[- ]president|"
                            + "executive director)\\b.*")) {
                roleFromCountryCell = institution;
                institution = null;
                if (cell.isEmpty()) {
                    country = null;
                }
            }
            for (int col : nameCols) {
                if (col >= row.size() || (countryCol >= 0 && row.get(col) == row.get(countryCol))) {
                    continue;
                }
                String headerName = text(header.get(col)).replaceAll("\\s*:$", "");
                String columnRole = headerName.matches("(?i)name|names|member|members|nom|membre") ? null
                        : headerName.matches("(?i)member\\s*/\\s*alternate") ? "Member" : headerName;
                for (String[] nr : namesInCell(row.get(col))) {
                    String role = nr[1] != null ? nr[1]
                            : roleFromCountryCell != null ? roleFromCountryCell
                            : columnRole != null ? columnRole
                            : rowRole != null && !rowRole.isBlank() ? rowRole : defaultRole;
                    out.add(new Member(nr[0], role, country, blankToNull(institution), link(row.get(col)), null));
                }
            }
        }
        return out;
    }

    private static boolean isHeader(List<Element> row) {
        boolean anyText = false;
        for (Element cell : row) {
            String t = text(cell).replaceAll("\\s*:$", "");
            if (t.isEmpty()) {
                continue;
            }
            anyText = true;
            boolean bold = cell.tagName().equals("th")
                    || (!cell.select("strong, b").isEmpty() && text(cell).equals(Names.clean(cell.select("strong, b").text())));
            if (!bold) {
                return false;
            }
        }
        if (!anyText) {
            return false;
        }
        // Au moins une colonne reconnue, sinon ce n'est qu'une ligne en gras (ex. intertitre « Academics »).
        for (Element cell : row) {
            String t = text(cell).replaceAll("\\s*:$", "");
            if (NAME_HEADER.matcher(t).matches() || COUNTRY_HEADER.matcher(t).matches()
                    || INSTITUTION_HEADER.matcher(t).matches() || ROLE_HEADER.matcher(t).matches()) {
                return true;
            }
        }
        return false;
    }

    private static List<Member> headerlessMembers(List<List<Element>> rows, String defaultRole) {
        List<Member> out = new ArrayList<>();
        for (List<Element> row : rows) {
            int nameCol = -1;
            for (int i = row.size() - 1; i >= 0; i--) {
                if (!namesInCell(row.get(i)).isEmpty() && (i == 0 || row.get(i) != row.get(0))) {
                    nameCol = i;
                    break;
                }
            }
            if (nameCol < 0) {
                continue;
            }
            String first = nameCol > 0 ? text(row.get(0)) : "";
            String country = null;
            String role = defaultRole;
            String institution = null;
            if (!first.isEmpty() && CountryNormalizer.toIsoCode(first) != null) {
                country = first;
                if (nameCol > 1) {
                    institution = text(row.get(1));
                }
            } else if (!first.isEmpty() && !Names.looksLikePerson(first)) {
                role = first;
            }
            for (String[] nr : namesInCell(row.get(nameCol))) {
                out.add(new Member(nr[0], nr[1] != null ? nr[1] : role, country, blankToNull(institution),
                        link(row.get(nameCol)), null));
            }
        }
        return out;
    }

    /**
     * Noms d'une cellule : « Nom », « Nom (Member) », plusieurs « Nom (Autorité) » à la suite, ou plusieurs noms
     * sur des lignes séparées. Chaque résultat : {nom, fonction entre parenthèses si c'en est une, sinon null}.
     */
    public static List<String[]> namesInCell(Element cell) {
        List<String[]> out = new ArrayList<>();
        List<String> lines = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        for (org.jsoup.nodes.Node n : cell.childNodes()) {
            collectLines(n, sb, lines);
        }
        if (sb.length() > 0) {
            lines.add(sb.toString());
        }
        for (String rawLine : lines) {
            String line = Names.clean(rawLine);
            if (line.isEmpty()) {
                continue;
            }
            Member dashedLine = dashed(line);
            if (dashedLine != null) {
                out.add(new String[] {dashedLine.name(), dashedLine.role()});
                continue;
            }
            Matcher m = NAME_WITH_ROLE.matcher(line);
            boolean matched = false;
            int end = 0;
            while (m.find()) {
                matched = true;
                end = m.end();
                String name = Names.clean(m.group(1));
                String inParens = Names.clean(m.group(2));
                if (Names.looksLikePerson(name)) {
                    out.add(new String[] {name, isRoleWord(inParens) ? inParens : null});
                }
            }
            String rest = matched ? Names.clean(line.substring(end)) : line;
            if (!rest.isEmpty() && Names.looksLikePerson(rest)) {
                out.add(new String[] {rest, null});
            } else if (!rest.isEmpty()) {
                // « Ugo Bassi, Almoro Rubin de Cervin » ou « A and B » : plusieurs noms dans une même ligne.
                String[] parts = rest.split("\\s*(?:,|;| and | & )\\s*");
                List<String> names = new ArrayList<>();
                for (String part : parts) {
                    if (Names.looksLikePerson(part)) {
                        names.add(Names.clean(part));
                    } else if (!Names.clean(part).isEmpty()) {
                        names.clear();
                        break;
                    }
                }
                if (names.size() > 1) {
                    names.forEach(n -> out.add(new String[] {n, null}));
                }
            }
        }
        // Une cellule « Nom » suivie d'une ligne « (Member) » : la fonction est sur la ligne suivante.
        if (out.size() == 1 && out.get(0)[1] == null) {
            Matcher m = Pattern.compile("\\(([^()]*)\\)\\s*$").matcher(Names.clean(cell.text()));
            if (m.find() && isRoleWord(m.group(1))) {
                out.get(0)[1] = Names.clean(m.group(1));
            }
        }
        return out;
    }

    private static void collectLines(org.jsoup.nodes.Node n, StringBuilder sb, List<String> lines) {
        if (n instanceof org.jsoup.nodes.TextNode t) {
            sb.append(t.getWholeText());
        } else if (n instanceof Element e) {
            boolean block = e.tagName().equals("br") || e.tagName().equals("p") || e.tagName().equals("li")
                    || e.tagName().equals("div");
            if (block && sb.length() > 0 && !Names.clean(sb.toString()).isEmpty() && !e.tagName().equals("br")) {
                lines.add(sb.toString());
                sb.setLength(0);
            }
            for (org.jsoup.nodes.Node c : e.childNodes()) {
                collectLines(c, sb, lines);
            }
            if (block) {
                lines.add(sb.toString());
                sb.setLength(0);
            }
        }
    }

    /** Fonction entre parenthèses (« Member », « Alternate », « Chair »…) plutôt qu'une institution. */
    private static boolean isRoleWord(String s) {
        return s != null && s.matches("(?i)(member|alternate|chair|chairperson|vice[- ]chair(person)?|president|"
                + "vice[- ]president|observer|deputy|substitute|membre|suppléant|suppléante|président|présidente)");
    }

    private static String link(Element cell) {
        Element a = cell.selectFirst("a[href]");
        if (a == null) {
            return null;
        }
        String href = a.absUrl("href");
        return href.isBlank() || href.toLowerCase(Locale.ROOT).startsWith("mailto:") ? null : href;
    }

    // --- Titres « Fonction – Nom » --------------------------------------------------------------------------------

    /**
     * Titres ({@code h2} à {@code h6}, {@code strong} seuls dans leur paragraphe) de la forme « Fonction – Nom » ou
     * « Nom – Fonction ».
     */
    public static List<Member> dashHeadings(Element root) {
        List<Member> out = new ArrayList<>();
        for (Element h : root.select("h2, h3, h4, h5, h6")) {
            Member m = dashed(text(h));
            if (m != null) {
                out.add(m);
            }
        }
        return out;
    }

    /** « Fonction – Nom » ou « Nom – Fonction, institution, pays » : la partie qui ressemble à un nom est le nom. */
    public static Member dashed(String text) {
        String[] parts = DASH.split(Names.clean(text), 2);
        if (parts.length != 2) {
            return null;
        }
        if (Names.looksLikePerson(parts[1]) && !Names.looksLikePerson(parts[0])) {
            return Member.of(Names.clean(parts[1]), Names.clean(parts[0]));
        }
        if (Names.looksLikePerson(parts[0])) {
            return Member.of(Names.clean(parts[0]), Names.clean(parts[1]));
        }
        return null;
    }

    /** Dernier segment d'une description « …, Ministry of Finance, Finland » s'il désigne un pays. */
    public static String trailingCountry(String description) {
        if (description == null) {
            return null;
        }
        String[] parts = description.split(",");
        String last = Names.clean(parts[parts.length - 1]);
        return CountryNormalizer.toIsoCode(last) != null ? last : null;
    }

    /**
     * Fonction tirée du titre de section qui précède un tableau : « Voting Members » donne « Voting member »,
     * « Observers » donne « Observer » ; un titre générique (« Members », « Composition ») ne donne rien.
     */
    public static String roleFromHeading(String heading) {
        if (heading == null) {
            return null;
        }
        String h = Names.clean(heading);
        if (h.isEmpty() || h.matches("(?i)(the )?(members?|composition|members and alternates|members and observers)")) {
            return null;
        }
        return h.replaceAll("(?i)\\bMembers\\b", "member").replaceAll("(?i)\\bObservers\\b", "observer")
                .replaceAll("(?i)\\bAlternates\\b", "alternate");
    }

    /** Titre de section le plus proche avant l'élément ({@code h1} à {@code h6}), ou null. */
    public static String precedingHeading(Element e) {
        Element cur = e;
        while (cur != null) {
            Element prev = cur.previousElementSibling();
            while (prev != null) {
                if (prev.tagName().matches("h[1-6]")) {
                    return text(prev);
                }
                Element inner = prev.select("h1, h2, h3, h4, h5, h6").last();
                if (inner != null) {
                    return text(inner);
                }
                prev = prev.previousElementSibling();
            }
            cur = cur.parent();
        }
        return null;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
