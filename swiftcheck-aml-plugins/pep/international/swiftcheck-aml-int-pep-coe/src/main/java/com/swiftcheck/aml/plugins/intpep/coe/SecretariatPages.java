package com.swiftcheck.aml.plugins.intpep.coe;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;



/**
 * Extraction du parser <b>int_pep_coe</b> – Conseil de l'Europe, Secrétariat général (Story 14, liens 1 à 13) : Secrétaire
 * Général et adjointe (Level 1), anciens Secrétaires Généraux 1949-2024 (fonction terminée, avec dates), Cabinet,
 * directeurs généraux et directeurs de l'organigramme, Représentants et Envoyée spéciaux (Level 2), chefs des bureaux
 * extérieurs (Level 3). Site {@code coe.int} et ses PDF {@code rm.coe.int}.
 *
 * <ul>
 *   <li>biographies (SG, SGA, DG I, DG II) : première phrase « X became Secretary General… », « X was elected… as the
 *       Deputy Secretary General… took up her duties on… », « Director General X », « X, Director General of… » ;</li>
 *   <li>anciens SG : trois lignes par personne (nom, pays, « 2019 / 2024 ») ;</li>
 *   <li>Cabinet : « Prénom NOM » puis la fonction (Director, Deputy Director, Adviser) ; les assistants ne sont pas
 *       repris ;</li>
 *   <li>organigramme (PDF) : l'entité sur une ou plusieurs lignes, puis le titulaire « Prénom NOM » ;</li>
 *   <li>Envoyée spéciale : nom puis « Envoyée spéciale… » ; son CV (PDF) : « Ms. Nom » sous « Curriculum Vitae » ;</li>
 *   <li>bureaux extérieurs : nom puis « Head of Office », « Deputy Head of Office », « Head of Operations »… ; le pays
 *       est la dernière ligne d'adresse.</li>
 * </ul>
 * Les pages sans nom (organisation, entités administratives, directions de la DG I) sont des hubs.
 */
final class SecretariatPages {

    private SecretariatPages() {
    }


    private static final String NAME = "(\\p{Lu}[\\p{L}\\p{M}’'.-]*(?:\\s+(?:\\p{Lu}[\\p{L}\\p{M}’'.-]*|van|von|de|der|di|da|du|la|le)){1,5})";

    private static final Pattern SG = Pattern.compile(NAME + " became Secretary General of the Council of Europe on ([^.]+)");
    private static final Pattern DSG = Pattern.compile(NAME + " was elected [^.]*? as the Deputy Secretary General"
            + "(?:[^.]*?took up (?:her|his|their) duties on ([^.]+))?");
    private static final Pattern DG_BEFORE = Pattern.compile("^Director General " + NAME + "$");
    private static final Pattern DG_AFTER = Pattern.compile("^" + NAME + ", (Director General of [^(]+?)(?:\\s*\\([^)]*\\))?$");
    private static final Pattern YEARS = Pattern.compile("^(\\d{4})\\s*/\\s*(\\d{4})$");
    private static final Pattern OFFICE_ROLE = Pattern.compile("^(Director|Deputy Director|Adviser|Special Adviser)$");
    private static final Pattern FIELD_ROLE = Pattern.compile("^((?:Deputy )?Head of (?:Office|Operations|Programme Office)"
            + "(?: ad interim)?|Director|Executive Director)$");
    private static final Pattern FOOTNOTE = Pattern.compile("^\\((\\d)\\)\\s+(.+)$");
    private static final Pattern FOOTNOTE_REF = Pattern.compile("\\s*\\((\\d)\\)$");
    private static final Pattern CV_NAME = Pattern.compile("^(?:Ms\\.?|Mr\\.?|Mrs\\.?|Dr\\.?)\\s+(.+)$");



    static List<Member> extract(Page page) {
        String url = page.spec().fetchUrl();
        if (url.contains("rm.coe.int/organisationchart")) {
            return orgChart(Text.pdfLines(page.path()));
        }
        if (url.contains("rm.coe.int/cv-")) {
            return cv(Text.pdfLines(page.path()));
        }
        List<String> lines = Text.lines(page.doc());
        if (url.endsWith("/former-secretary-general")) {
            return formerSecretariesGeneral(lines);
        }
        if (url.endsWith("/office-of-the-secretary-general")) {
            return office(lines);
        }
        if (url.contains("/special-envoy")) {
            return envoy(lines);
        }
        if (url.endsWith("/external-offices")) {
            return externalOffices(lines);
        }
        return biography(lines);
    }

    /** Biographies : SG, SGA, directeurs généraux (première phrase ou titre de la page). */
    static List<Member> biography(List<String> lines) {
        List<Member> out = new ArrayList<>();
        for (String line : lines) {
            Matcher m = SG.matcher(line);
            if (m.find()) {
                out.add(Member.of(m.group(1), "Secretary General").withLevel(1).withTerm(Text.isoDate(m.group(2)), null));
                return out;
            }
            m = DSG.matcher(line);
            if (m.find()) {
                out.add(Member.of(m.group(1), "Deputy Secretary General").withLevel(1)
                        .withTerm(Text.isoDate(m.group(2)), null));
                return out;
            }
            m = DG_BEFORE.matcher(line);
            if (m.find() && Names.looksLikePerson(m.group(1))) {
                out.add(Member.of(m.group(1), "Director General"));
                return out;
            }
            m = DG_AFTER.matcher(line);
            if (m.find() && Names.looksLikePerson(m.group(1))) {
                out.add(Member.of(m.group(1), m.group(2).trim()));
                return out;
            }
        }
        return out;
    }

    /** Anciens Secrétaires Généraux : nom, pays, « début / fin ». */
    static List<Member> formerSecretariesGeneral(List<String> lines) {
        List<Member> out = new ArrayList<>();
        for (int i = 0; i + 2 < lines.size(); i++) {
            Matcher y = YEARS.matcher(lines.get(i + 2));
            if (y.matches() && Names.looksLikePerson(lines.get(i)) && Text.country(lines.get(i + 1)) != null) {
                out.add(new Member(lines.get(i), "Secretary General", lines.get(i + 1), null, null, 1)
                        .withTerm(y.group(1), y.group(2)));
                i += 2;
            }
        }
        return out;
    }

    /** Cabinet du Secrétaire Général : « Prénom NOM » puis la fonction ; arrêt à la liste des assistants. */
    static List<Member> office(List<String> lines) {
        List<Member> out = new ArrayList<>();
        for (int i = 0; i + 1 < lines.size(); i++) {
            if (lines.get(i).equals("Assistants")) {
                break;
            }
            Matcher r = OFFICE_ROLE.matcher(lines.get(i + 1));
            if (r.matches() && Text.UPPER_NAME.matcher(lines.get(i)).matches()) {
                out.add(Member.of(lines.get(i), r.group(1)));
            }
        }
        return out;
    }

    /**
     * Organigramme : lignes de l'entité, puis le titulaire. La fonction est déduite de l'entité (« Directorate
     * General… » : Director General ; « Directorate of… » : Director ; « Registry… » : Registrar…).
     */
    static List<Member> orgChart(List<String> lines) {
        java.util.Map<String, String> footnotes = new java.util.HashMap<>();
        for (String l : lines) {
            Matcher f = FOOTNOTE.matcher(l);
            if (f.matches()) {
                footnotes.put(f.group(1), f.group(2));
            }
        }
        List<Member> out = new ArrayList<>();
        StringBuilder entity = new StringBuilder();
        for (String l : lines) {
            if (l.startsWith("ORGANISATION CHART") || Text.isoDate(l) != null || l.matches("\\d+")) {
                continue;
            }
            if (FOOTNOTE.matcher(l).matches()) {
                entity.setLength(0);
                continue;
            }
            Matcher n = Text.UPPER_NAME.matcher(l);
            if (n.matches() && entity.length() > 0) {
                String role = role(entity.toString(), footnotes);
                if (n.group(3) != null) {
                    role += " (a.i.)";
                }
                String name = (n.group(1) + " " + n.group(2)).trim();
                Integer level = role.equals("Secretary General") || role.equals("Deputy Secretary General") ? 1 : null;
                out.add(Member.of(name, role).withLevel(level));
                entity.setLength(0);
                continue;
            }
            if (entity.length() > 0) {
                entity.append(' ');
            }
            entity.append(l);
        }
        return out;
    }

    private static String role(String entity, java.util.Map<String, String> footnotes) {
        String e = Names.clean(entity.replaceFirst("^DGI+:\\s*", ""));
        Matcher f = FOOTNOTE_REF.matcher(e);
        if (f.find() && footnotes.containsKey(f.group(1))) {
            return footnotes.get(f.group(1));
        }
        if (e.matches("(?i)(Deputy )?Secretary General( of the .*)?")) {
            return e;
        }
        if (e.startsWith("Directorate General")) {
            return "Director General, " + e;
        }
        if (e.startsWith("Directorate") || e.startsWith("Office of") || e.startsWith("European Directorate")) {
            return "Director, " + e;
        }
        if (e.startsWith("Registry")) {
            return "Registrar, " + e;
        }
        if (e.startsWith("Secretariat")) {
            return "Head of the " + e;
        }
        return "Head, " + e;
    }

    /** Envoyée spéciale : le nom précède le titre de la fonction. */
    static List<Member> envoy(List<String> lines) {
        List<Member> out = new ArrayList<>();
        for (int i = 0; i + 1 < lines.size(); i++) {
            if (lines.get(i + 1).startsWith("Envoyée spéciale sur") || lines.get(i + 1).startsWith("Special Envoy on")) {
                if (Names.looksLikePerson(lines.get(i))) {
                    out.add(Member.of(lines.get(i), "Special Envoy of the Secretary General on the situation of children of Ukraine"));
                }
            }
        }
        return out;
    }

    /** CV (PDF) : « Ms. Nom » sous le titre « Curriculum Vitae ». */
    static List<Member> cv(List<String> lines) {
        for (int i = 0; i < Math.min(lines.size(), 5); i++) {
            Matcher m = CV_NAME.matcher(lines.get(i));
            if (m.matches() && Names.looksLikePerson(m.group(1))) {
                return List.of(Member.of(lines.get(i),
                        "Special Envoy of the Secretary General on the situation of children of Ukraine"));
            }
        }
        return List.of();
    }

    /** Bureaux extérieurs : nom puis fonction ; le pays est la dernière ligne d'adresse lue avant. */
    static List<Member> externalOffices(List<String> lines) {
        List<Member> out = new ArrayList<>();
        String country = null;
        String office = null;
        for (int i = 0; i + 1 < lines.size(); i++) {
            String l = lines.get(i);
            if (l.startsWith("Council of Europe ") && l.length() < 80) {
                office = l;
            }
            if (Text.country(l) != null) {
                country = l;
                continue;
            }
            Matcher r = FIELD_ROLE.matcher(lines.get(i + 1));
            if (r.matches() && Names.looksLikePerson(l)) {
                out.add(new Member(l, r.group(1), country, office, null, null));
            }
        }
        return out;
    }
}
