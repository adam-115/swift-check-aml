package com.swiftcheck.aml.plugins.intpep.ebrd;

import java.util.ArrayList;
import java.util.List;

import org.pf4j.Extension;

/**
 * <b>int_pep_ebrd</b> – Banque européenne pour la reconstruction et le développement (Story 14, liens 94 à 100 ;
 * Classe D) : Présidente (Level 1), Comité exécutif et Senior Leadership Group, administrateurs et suppléants du
 * Conseil d'administration (Level 2), ancien Président.
 *
 * <p>Les pages de la direction sont lues par les règles du paramètre {@code pages} (voir {@link Rules}). Le Conseil
 * d'administration est un tableau sans balisage exploitable : pour chaque circonscription, l'administrateur, son
 * suppléant (ou « Vacant »), puis les pays représentés ; il est lu ici (règle {@code "board": true} de la page).
 */
@Extension
public class IntPepEbrdParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-ebrd";

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "European Bank for Reconstruction and Development (EBRD)";
    }

    @Override
    protected List<Member> extract(Page page) {
        if (page.spec().fetchUrl().endsWith("/ebrd-board-of-directors.html")) {
            return board(Text.lines(page.doc()));
        }
        return Rules.apply(page);
    }

    /**
     * Conseil d'administration, après l'en-tête « Director / Alternate / Contact » : les noms (lignes qui ne sont pas
     * des pays) puis les pays de la circonscription ; le premier nom est l'administrateur, le second le suppléant.
     */
    static List<Member> board(List<String> lines) {
        List<Member> out = new ArrayList<>();
        int start = lines.indexOf("Contact");
        if (start < 0) {
            return out;
        }
        List<String> names = new ArrayList<>();
        boolean inCountries = false;
        for (int i = start + 1; i < lines.size(); i++) {
            String l = lines.get(i);
            if (l.equals("Cookie consent")) {
                break;
            }
            boolean country = Text.country(l) != null || l.equals("European Union") || l.equals("European Investment Bank");
            if (!country) {
                if (inCountries) {
                    names.clear();
                    inCountries = false;
                }
                names.add(l);
                continue;
            }
            if (!inCountries && !names.isEmpty()) {
                String director = names.get(0);
                if (Names.looksLikePerson(director)) {
                    out.add(new Member(director, "Director, Board of Directors", l, null, null, null));
                }
                if (names.size() > 1 && Names.looksLikePerson(names.get(1))) {
                    out.add(new Member(names.get(1), "Alternate Director, Board of Directors", l, null, null, null));
                }
            }
            inCountries = true;
        }
        return out;
    }
}
