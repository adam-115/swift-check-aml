package com.swiftcheck.aml.plugins.intpep.eib;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.jsoup.nodes.Element;
import org.pf4j.Extension;

/**
 * <b>int_pep_eib</b> – Banque européenne d'investissement (référentiel 11 entités, Story 6) : conseil des gouverneurs
 * (ministres des Finances des 27, Classe H / D, Level 1), comité de direction et comité de vérification (Level 2),
 * directions générales, médiateur et fonctions de contrôle (Level 3). Site {@code eib.org}.
 *
 * <ul>
 *   <li>conseil des gouverneurs : cartes {@code a.eib-card-title__link} (prénom, NOM) avec le pays en dessous ; la
 *       carte sous le titre « Présidence » est le président du conseil. Les 27 cartes sont sur la page d'origine ; les
 *       paramètres de pagination de l'URL sont gardés tels quels ;</li>
 *   <li>comité de direction : titres {@code h4} (nom) suivis de la fonction ;</li>
 *   <li>comité de vérification : cartes nom + fonction (« Présidente », « Membre ») ;</li>
 *   <li>organigrammes des directions : {@code .card-body} (nom, fonction) sous le titre du service.</li>
 * </ul>
 * Les 3 URL du référentiel à double domaine ({@code control-evaluation/www.eib.org/…}) sont gardées telles quelles :
 * elles répondent 404 et sont notées SOURCE_BROKEN sans bloquer les autres.
 */
@Extension
public class IntPepEibParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-eib";

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "European Investment Bank (EIB)";
    }

    @Override
    protected List<Member> extract(Page page) {
        String url = page.spec().fetchUrl();
        if (url.contains("/organisation/")) {
            return organisation(page);
        }
        if (url.contains("/management-committee/")) {
            return managementCommittee(page);
        }
        return cards(page, url.contains("/board-governors/"));
    }

    /**
     * Cartes « nom + texte » : au conseil des gouverneurs, le texte est le pays ; ailleurs (comité de vérification),
     * c'est la fonction.
     */
    static List<Member> cards(Page page, boolean governors) {
        Map<String, Member> byName = new LinkedHashMap<>();
        for (Element link : page.doc().select("a.eib-card-title__link")) {
            String name = Names.clean(link.text());
            if (!Names.looksLikePerson(name)) {
                continue;
            }
            Element card = link;
            while (card != null && card.selectFirst(".eib-card-text") == null) {
                card = card.parent();
            }
            String text = card == null ? null : Names.clean(card.selectFirst(".eib-card-text").text());
            String heading = Extractors.precedingHeading(link);
            boolean chair = heading != null && heading.toLowerCase(Locale.ROOT).startsWith("présidence");
            Member m;
            if (governors) {
                m = new Member(name, chair ? "Président du Conseil des gouverneurs" : "Gouverneur", text, null,
                        link.absUrl("href"), null);
            } else {
                m = new Member(name, text == null || text.isEmpty() ? "Membre" : text, null, null, link.absUrl("href"), null);
            }
            Member previous = byName.get(Names.key(name));
            if (previous == null || chair) {
                byName.put(Names.key(name), m);
            }
        }
        return new ArrayList<>(byName.values());
    }

    /** Comité de direction : nom en {@code h4}, fonction dans le paragraphe qui suit (« Présidente », « Vice-président »). */
    static List<Member> managementCommittee(Page page) {
        List<Member> out = new ArrayList<>();
        for (Element h4 : page.doc().select("h4")) {
            Element a = h4.selectFirst("a[href]");
            String name = Names.clean(h4.text());
            if (!Names.looksLikePerson(name)) {
                continue;
            }
            String role = null;
            Element p = h4.nextElementSibling();
            if (p == null || !p.tagName().equals("p")) {
                Element parent = h4.parent();
                p = parent == null ? null : parent.selectFirst("p");
            }
            if (p != null) {
                role = Names.clean(p.text());
            }
            out.add(new Member(name, role == null || role.isEmpty() ? "Membre" : role, null, null,
                    a == null ? null : a.absUrl("href"), null));
        }
        return out;
    }

    /** Organigramme d'une direction : chaque carte donne le nom et la fonction, sous le titre du service. */
    static List<Member> organisation(Page page) {
        List<Member> out = new ArrayList<>();
        for (Element body : page.doc().select(".card-body")) {
            Element title = body.selectFirst("a.card-title, .card-title");
            Element role = body.selectFirst("p.card-text");
            if (title == null || !Names.looksLikePerson(title.text())) {
                continue;
            }
            Element wrapper = body.closest(".card-wrapper");
            Element unit = wrapper == null ? null : wrapper.selectFirst("h2");
            String r = role == null ? "Staff" : Names.clean(role.text());
            if (unit != null && !Names.clean(unit.text()).isEmpty()) {
                r = r + ", " + Names.clean(unit.text());
            }
            out.add(new Member(Names.clean(title.text()), r, null, null, title.absUrl("href"), null));
        }
        return out;
    }
}
