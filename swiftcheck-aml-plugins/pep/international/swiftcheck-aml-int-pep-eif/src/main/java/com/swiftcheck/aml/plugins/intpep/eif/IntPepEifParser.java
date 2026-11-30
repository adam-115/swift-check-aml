package com.swiftcheck.aml.plugins.intpep.eif;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jsoup.nodes.Element;
import org.pf4j.Extension;


/**
 * <b>int_pep_eif</b> – Fonds européen d'investissement (référentiel 11 entités, Story 8) : conseil d'administration
 * (titulaires et suppléants, présidente), direction (Chief Executive, adjoint, comité de direction), collège des
 * commissaires aux comptes, comité d'éthique et de conformité. Classe H / D, Level 2. Site {@code eif.org}.
 *
 * <ul>
 *   <li>cartes {@code p.eif-card-title} « Nom – fonction ou poste national, institution, pays », rangées sous un
 *       titre de section (« Members of the Board », « Alternate Members », « Members of the Audit Board »…) ;</li>
 *   <li>titres « EIF Chief Executive - Nom » ;</li>
 *   <li>présidence du conseil : phrase « … appointed &lt;Nom&gt; as the Chair of the EIF Board ».</li>
 * </ul>
 */
@Extension
public class IntPepEifParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-eif";

    private static final Pattern CHAIR = Pattern.compile(
            "appointed ((?:\\p{Lu}[\\p{L}’'-]+ ){1,3}\\p{Lu}[\\p{L}’'-]+) as (?:the )?Chair");
    private static final Pattern LEADING_ROLE = Pattern.compile(
            "^(Chair|Chairperson|Vice-Chair|Member|Alternate)\\b\\s*[,–—-]?\\s*(.*)$");

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "European Investment Fund (EIF)";
    }

    @Override
    protected List<Member> extract(Page page) {
        List<Member> out = new ArrayList<>();
        for (Element card : page.doc().select("p.eif-card-title, .eif-card-title")) {
            if (!card.tagName().equals("p")) {
                continue; // titres de cartes d'événements (h3) : réunions, pas des personnes
            }
            Member m = card(Names.clean(card.text()), Extractors.precedingHeading(card));
            if (m != null) {
                out.add(m);
            }
        }
        for (Member m : Extractors.dashHeadings(page.doc().body())) {
            out.add(new Member(m.name(), m.role().replaceFirst("^EIF\\s+", ""), null, null, null, null));
        }
        Matcher chair = CHAIR.matcher(Names.clean(page.doc().body().text()));
        if (chair.find() && Names.looksLikePerson(chair.group(1))) {
            out.add(Member.of(chair.group(1), "Chair of the Board of Directors"));
        }
        return out;
    }

    /**
     * Une carte « Nom – reste ». Si le reste commence par une fonction (Chair, Member…), c'est la fonction ; au
     * conseil d'administration, le reste est le poste national et la fonction vient du titre de section.
     */
    static Member card(String text, String heading) {
        Member dashed = Extractors.dashed(text);
        if (dashed == null) {
            return null;
        }
        String rest = dashed.role();
        String section = heading == null ? "" : heading.toLowerCase(Locale.ROOT);
        Matcher lead = LEADING_ROLE.matcher(rest);
        if (lead.matches()) {
            String detail = Names.clean(lead.group(2));
            return new Member(dashed.name(), lead.group(1), Extractors.trailingCountry(detail),
                    detail.isEmpty() ? null : detail, null, null);
        }
        if (section.contains("alternate")) {
            return new Member(dashed.name(), "Alternate Member of the Board of Directors",
                    Extractors.trailingCountry(rest), rest, null, null);
        }
        if (section.contains("members of the board")) {
            return new Member(dashed.name(), "Member of the Board of Directors", Extractors.trailingCountry(rest), rest,
                    null, null);
        }
        return Member.of(dashed.name(), rest);
    }
}
