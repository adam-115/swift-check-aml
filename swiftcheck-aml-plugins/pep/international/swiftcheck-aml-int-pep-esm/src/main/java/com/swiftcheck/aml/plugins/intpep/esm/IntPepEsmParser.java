package com.swiftcheck.aml.plugins.intpep.esm;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.pf4j.Extension;


/**
 * <b>int_pep_esm</b> – Mécanisme européen de stabilité (référentiel 11 entités, Story 9) : conseil des gouverneurs
 * (ministres des Finances de la zone euro, Classe H / D, Level 1), conseil d'administration et collège des
 * commissaires aux comptes (Level 2). Site {@code esm.europa.eu}.
 *
 * <p>Une seule page {@code /about-us/governance} ; chaque ancre du référentiel ({@code #boardofgovernors},
 * {@code #boardofdirectors}, {@code #boardofauditors}) désigne le tableau Nom | Pays | Fonction qui suit le titre de
 * l'organe. La page sans ancre est une page hub (pas d'extraction, pour ne pas compter deux fois les mêmes
 * personnes). Une ancre renommée ou un titre absent donne SOURCE_BROKEN pour cet organe seulement.
 */
@Extension
public class IntPepEsmParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-esm";

    /** Ancre du référentiel -> titre de l'organe sur la page. */
    static final Map<String, String> SECTIONS = Map.of(
            "boardofgovernors", "Board of Governors",
            "boardofdirectors", "Board of Directors",
            "boardofauditors", "Board of Auditors");

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "European Stability Mechanism (ESM)";
    }

    @Override
    protected List<Member> extract(Page page) {
        String url = page.spec().fetchUrl();
        if (url.contains("/profile/")) {
            return profile(lines(page));
        }
        if (url.endsWith("/about-us")) {
            return organisationChart(lines(page));
        }
        String heading = SECTIONS.get(page.spec().fragment().toLowerCase(Locale.ROOT));
        if (heading == null) {
            return List.of();
        }
        Element table = tableAfter(page, heading);
        return table == null ? List.of() : members(table);
    }

    /** Lignes non vides du contenu de la page (un saut par paragraphe, titre ou cellule). */
    static List<String> lines(Page page) {
        Element body = page.doc().body().clone();
        body.select("script, style, noscript, header, footer, nav").remove();
        body.select("br").after("\n");
        body.select("p, div, li, h1, h2, h3, h4, h5, h6, tr, td, th, span").after("\n");
        List<String> out = new ArrayList<>();
        for (String l : body.wholeText().split("\\R")) {
            String t = Names.clean(l);
            if (!t.isEmpty()) {
                out.add(t);
            }
        }
        return out;
    }

    /**
     * Page de profil (Story 14, liens 91 et 93) : le nom, puis la fonction (« Managing Director », ou « Managing
     * Director (2012 - 2022) » pour un ancien titulaire, écrit « Former Managing Director (2012 - 2022) »).
     */
    static List<Member> profile(List<String> lines) {
        for (int i = 0; i + 1 < lines.size(); i++) {
            String role = lines.get(i + 1);
            if (Names.looksLikePerson(lines.get(i)) && role.startsWith("Managing Director")) {
                String r = role.matches("Managing Director \\(\\d{4}\\s*-\\s*\\d{4}\\)") ? "Former " + role : "Managing Director";
                return List.of(new Member(lines.get(i), r, null, null, null, 1));
            }
        }
        return List.of();
    }

    /**
     * Organigramme de la page « About us » (Story 14, lien 92) : après « ESM organisation chart », la fonction puis le
     * titulaire, ligne après ligne (direction : Level 2).
     */
    static List<Member> organisationChart(List<String> lines) {
        List<Member> out = new ArrayList<>();
        int start = lines.indexOf("ESM organisation chart");
        if (start < 0) {
            return out;
        }
        for (int i = start + 1; i + 1 < lines.size(); i++) {
            String role = lines.get(i);
            String name = lines.get(i + 1);
            if (!Names.looksLikePerson(role) && Names.looksLikePerson(name) && role.length() < 80) {
                Integer level = role.equals("Managing Director") ? 1 : 2;
                out.add(new Member(name, role, null, null, null, level));
                i++;
            }
        }
        return out;
    }

    /**
     * Premier tableau qui suit, dans l'ordre du document, un titre {@code h2} de l'organe sans autre titre entre les
     * deux (le même titre peut apparaître plus haut, dans le texte de présentation, sans tableau).
     */
    static Element tableAfter(Page page, String heading) {
        Elements ordered = page.doc().select("h2, table");
        boolean found = false;
        for (Element e : ordered) {
            if (e.tagName().equals("h2")) {
                found = Names.clean(e.text()).equalsIgnoreCase(heading);
            } else if (found) {
                return e;
            }
        }
        return null;
    }

    /**
     * Lignes Nom | Pays | Fonction (ou Nom | Fonction pour les commissaires). La fonction lue est le poste national
     * (« Minister of Finance ») ou la fonction dans l'organe (« Managing Director », « Chairperson of the Board of
     * Auditors ») ; la mention « Chairperson » de la colonne pays désigne le président du conseil.
     */
    static List<Member> members(Element table) {
        List<Member> out = new ArrayList<>();
        int nameCol = -1;
        int countryCol = -1;
        int positionCol = -1;
        for (List<Element> row : Extractors.grid(table)) {
            if (!row.isEmpty() && row.get(0).tagName().equals("th")) {
                for (int i = 0; i < row.size(); i++) {
                    String h = Extractors.text(row.get(i));
                    if (h.equalsIgnoreCase("Name")) {
                        nameCol = i;
                    } else if (h.equalsIgnoreCase("Country")) {
                        countryCol = i;
                    } else if (h.equalsIgnoreCase("Position")) {
                        positionCol = i;
                    }
                }
                continue;
            }
            if (nameCol < 0 || nameCol >= row.size()) {
                continue;
            }
            // Le nom est le lien vers le profil ; la mention « Chairperson » peut suivre dans la même cellule.
            Element a = row.get(nameCol).selectFirst("a[href]");
            String name = a != null ? Names.clean(a.text()) : Extractors.text(row.get(nameCol));
            if (!Names.looksLikePerson(name)) {
                continue;
            }
            String profile = a == null ? null : a.absUrl("href");
            String country = null;
            boolean chair = !row.get(nameCol).select(".is-chairman").isEmpty();
            String position = positionCol >= 0 && positionCol < row.size() ? Extractors.text(row.get(positionCol)) : "";
            if (countryCol >= 0 && countryCol < row.size()) {
                Element countryCell = row.get(countryCol);
                Element iso = countryCell.selectFirst(".flag-iso");
                country = iso != null ? Names.clean(iso.text()) : null;
                chair = chair || !countryCell.select(".is-chairman").isEmpty()
                        || Extractors.text(countryCell).contains("Chairperson");
            }
            String role;
            String institution = position.isEmpty() ? null : position;
            String p = position.toLowerCase(Locale.ROOT);
            if (chair) {
                role = "Chairperson";
            } else if (p.startsWith("managing director")) {
                role = "Managing Director";
                institution = null;
            } else if (p.startsWith("vice-chairperson")) {
                role = "Vice-Chairperson";
            } else if (p.startsWith("chairperson")) {
                role = "Chairperson";
            } else {
                role = "Member";
            }
            out.add(new Member(name, role, country, institution, profile, null));
        }
        return out;
    }
}
