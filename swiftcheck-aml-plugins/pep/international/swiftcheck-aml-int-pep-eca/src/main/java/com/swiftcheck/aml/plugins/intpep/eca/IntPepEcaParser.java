package com.swiftcheck.aml.plugins.intpep.eca;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.jsoup.nodes.Element;
import org.pf4j.Extension;

import com.swiftcheck.aml.sdk.CountryNormalizer;

/**
 * <b>int_pep_eca</b> – Cour des comptes européenne (référentiel 11 entités, Story 7) : président, 27 membres de la Cour
 * (Classe C / H, Level 2), doyens et membres des chambres I à V, présidents de comité, secrétaire général (Level 3).
 * Site {@code eca.europa.eu}.
 *
 * <ul>
 *   <li>liste des membres ({@code /en/organisation-members}) : page écrite par JavaScript (SharePoint), lue par le
 *       service navigateur (option {@code render}) ; chaque carte {@code .card-profile} donne le nom, la fonction
 *       (Member, President, Dean…), la chambre, le pays et le CV ;</li>
 *   <li>{@code COMPOSITION_EN.pdf} : page 1, chaque membre (Prénom NOM) suivi de son pays ; page 2, les fonctions
 *       écrites sous le nom (President, Dean Chamber I, Chair d'un comité, Secretary-General…) ;</li>
 *   <li>page organisation et ses ancres (présidence, chambres, comités, secrétariat) : tuiles de navigation sans nom,
 *       suivies comme pages hub (leur contenu est celui du PDF).</li>
 * </ul>
 */
@Extension
public class IntPepEcaParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-eca";

    /** « Prénom(s) NOM(S) » : prénoms en minuscules accentuées, nom en majuscules. */
    private static final Pattern PDF_NAME = Pattern.compile(
            "^((?:\\p{Lu}[\\p{Ll}\\p{M}’'-]+\\s+){1,3})(\\p{Lu}[\\p{Lu}\\p{M}’'-]+(?:\\s+\\p{Lu}[\\p{Lu}\\p{M}’'-]+){0,2})$");
    private static final Pattern ROLE_LINE = Pattern.compile(
            "^(President|Dean(?: Chamber [IV]+)?|Chair|Secretary-General|Member for [\\p{L} ]+)$");
    private static final Pattern COMMITTEE = Pattern.compile("^([\\p{L} ]+Committee)$");

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "European Court of Auditors (ECA)";
    }

    @Override
    protected List<Member> extract(Page page) {
        if (page.spec().fetchUrl().toLowerCase().endsWith(".pdf")) {
            try (PDDocument pdf = PDDocument.load(page.path().toFile())) {
                return composition(new PDFTextStripper().getText(pdf));
            } catch (IOException e) {
                throw new IllegalStateException("PDF illisible : " + e.getMessage(), e);
            }
        }
        return members(page);
    }

    /** Cartes de la liste des membres : fonction de la Cour, et fonction dans la chambre (Level 3). */
    static List<Member> members(Page page) {
        List<Member> out = new ArrayList<>();
        for (Element card : page.doc().select(".card-profile")) {
            Element title = card.selectFirst("h3.card-title");
            if (title == null || !Names.looksLikePerson(title.text())) {
                continue;
            }
            String name = Names.clean(title.text());
            Element badge = card.selectFirst(".badge");
            String role = badge == null ? "Member" : Names.clean(badge.text());
            Element flag = card.selectFirst(".list-infos__item:has(.icon-flag)");
            String country = flag == null ? null : Names.clean(flag.text());
            Element cv = card.selectFirst("a[href*=CV_]");
            String profile = cv == null ? null : cv.absUrl("href");
            out.add(new Member(name, role.equalsIgnoreCase("Member") ? "Member of the Court" : role, country, null,
                    profile, null));
            for (Element chamber : card.select("button.btn-outline-primary")) {
                String c = Names.clean(chamber.text());
                if (c.matches("(?i)chamber [ivx]+")) {
                    String inChamber = role.startsWith("Dean") ? "Dean of " + c : "Member of " + c;
                    out.add(new Member(name, inChamber, country, null, profile, 3));
                }
            }
        }
        return out;
    }

    /**
     * Texte du PDF de composition. Page 1 : un membre par ligne, son pays sur la ligne suivante. Page 2 : une
     * fonction écrite sous le nom (« President », « Dean Chamber III », « Chair » sous le titre d'un comité,
     * « Secretary-General »). Les lignes qui portent plusieurs noms (colonnes des chambres) sont ignorées.
     */
    static List<Member> composition(String text) {
        List<Member> out = new ArrayList<>();
        String[] lines = text.split("\\R");
        String committee = null;
        for (int i = 0; i < lines.length; i++) {
            String line = Names.clean(lines[i]);
            Matcher c = COMMITTEE.matcher(line);
            if (c.matches()) {
                committee = c.group(1);
                continue;
            }
            Matcher n = PDF_NAME.matcher(line);
            if (!n.matches() || i + 1 >= lines.length) {
                continue;
            }
            String name = Names.clean(line);
            String next = Names.clean(lines[i + 1]);
            if (CountryNormalizer.toIsoCode(next) != null) {
                out.add(new Member(name, "Member of the Court", next, null, null, null));
                continue;
            }
            Matcher r = ROLE_LINE.matcher(next);
            if (!r.matches()) {
                continue;
            }
            String role = r.group(1);
            if (role.equals("Dean")) {
                continue; // « Dean » seul : colonne de chambre sans numéro sur la même ligne, repris par « Dean Chamber … »
            }
            if (role.startsWith("Dean Chamber")) {
                out.add(new Member(name, "Dean of " + role.substring(5), null, null, null, 3));
            } else if (role.equals("Chair") && committee != null) {
                out.add(new Member(name, "Chair of the " + committee, null, null, null, 3));
            } else if (role.equals("Secretary-General")) {
                out.add(new Member(name, "Secretary-General", null, null, null, 3));
            } else if (role.equals("President")) {
                out.add(new Member(name, "President of the Court", null, null, null, null));
            } else {
                out.add(new Member(name, role, null, null, null, 3));
            }
        }
        return out;
    }
}
