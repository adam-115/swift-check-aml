package com.swiftcheck.aml.plugins.intpep.nato;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jsoup.nodes.Element;
import org.pf4j.Extension;

/**
 * <b>int_pep_nato</b> – Organisation du Traité de l'Atlantique Nord (référentiel 11 entités, Story 1) : secrétaire
 * général, comité militaire, SACEUR, SACT (Level 1) ; secrétaires généraux adjoints, chef de cabinet, représentants
 * spéciaux, DSACEUR, Command Groups (Level 2) ; représentants permanents et militaires des pays membres, directeurs de
 * l'état-major militaire international, commandants (Level 3). Classes H, H / F, H / E de la spec.
 *
 * <p>Un seul parser pour {@code nato.int} et ses sous-domaines (shape, act, jsec, jfcbs, jfcnaples, jfcnorfolk, ac,
 * mc, lc, ncisg, sto). Les 11 pages des sites nationaux des délégations ne sont pas lues : chaque représentant
 * permanent est déjà sur sa fiche {@code nato.int}. Les sous-domaines protégés par un défi anti-robot passent par le
 * service navigateur ; une URL de la spec en HTTP est essayée en HTTPS si HTTP échoue.
 *
 * <ul>
 *   <li>fiches {@code nato.int} ({@code .office-holder}) : nom, fonction, pays, période ; une fiche dont la période
 *       est terminée (sans « Present ») n'est pas reprise ;</li>
 *   <li>fiches ACT ({@code .left-header}) : nom et fonction ;</li>
 *   <li>pages SHAPE et Command Groups : titre de fonction suivi du nom (grade compris) ; le Command Senior Enlisted
 *       Leader (sous-officier) n'est pas repris ;</li>
 *   <li>pages d'accueil des commandements : titre « Commander… » et phrase « Grade Prénom Nom … » qui suit.</li>
 * </ul>
 * Le grade (General, Vice Admiral, Air Chief Marshal…) va dans {@code title}, jamais dans le prénom ou le nom.
 */
@Extension
public class IntPepNatoParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-nato";

    /** Grade suivi d'un nom, dans une phrase (« Lieutenant General Jason T. Hinds is Commander… »). */
    private static final Pattern RANK_NAME = Pattern.compile(
            "\\b((?:Air Chief Marshal|Air Marshal|Air Vice[- ]Marshal|Vice Admiral|Rear Admiral|Admiral|Lieutenant General|"
                    + "Major General|Brigadier General|General)(?:\\s+Sir)?\\s+"
                    + "(?:\\p{Lu}[\\p{L}’'.-]*\\s+){0,3}\\p{Lu}[\\p{L}’'-]+)");

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "North Atlantic Treaty Organization (NATO)";
    }

    @Override
    protected List<Member> extract(Page page) {
        List<Member> out = new ArrayList<>(officeHolder(page));
        if (!out.isEmpty()) {
            return out;
        }
        out.addAll(act(page));
        if (!out.isEmpty()) {
            return out;
        }
        out.addAll(roleThenName(page));
        if (!out.isEmpty()) {
            return out;
        }
        return commanderHome(page);
    }

    /** Fiche {@code nato.int} : nom en {@code h1}, fonction, pays, période « Mar 2026 - Present ». */
    static List<Member> officeHolder(Page page) {
        Element info = page.doc().selectFirst(".office-holder__info");
        if (info == null) {
            return List.of();
        }
        Element h1 = info.selectFirst("h1");
        // « Remus - Hadrian Bondor » : prénom composé écrit avec un tiret entouré d'espaces.
        String name = h1 == null ? "" : Names.clean(h1.text()).replaceAll("(\\p{L})\\s+-\\s+(\\p{L})", "$1-$2");
        if (!Names.looksLikePerson(name)) {
            return List.of();
        }
        Element date = info.selectFirst(".office-holder__details__date-mobile, [class*=date]");
        if (date != null && date.text().contains(" - ") && !date.text().toLowerCase(Locale.ROOT).contains("present")
                && !date.text().toLowerCase(Locale.ROOT).contains("présent")) {
            return List.of(); // fonction terminée : la page décrit un ancien titulaire
        }
        Element roleEl = info.selectFirst("p.h3-style, p");
        Element countryEl = info.selectFirst("[class*=country-desktop-name], [class*=country-mobile-name]");
        String role = roleEl == null ? null : Names.clean(roleEl.text());
        String country = countryEl == null ? null : Names.clean(countryEl.text());
        // Représentants d'un pays (permanent, militaire, chargé d'affaires) : la fonction porte le pays.
        if (role != null && country != null) {
            role = role + " (" + country + ")";
        }
        return List.of(new Member(name, role, country, null, page.spec().url(), null));
    }

    /** Fiche ACT : nom et fonction dans l'en-tête de gauche. */
    static List<Member> act(Page page) {
        // Le menu du site peut contenir d'autres blocs « left-header » : prendre celui qui porte un nom.
        for (Element header : page.doc().select(".left-header")) {
            Element name = header.selectFirst("h2");
            Element role = header.selectFirst("strong");
            if (name != null && Names.looksLikePerson(name.text())) {
                return List.of(new Member(Names.clean(name.text()), role == null ? null : Names.clean(role.text()), null,
                        null, page.spec().url(), null));
            }
        }
        return List.of();
    }

    /** SHAPE, JSEC : titre de fonction ({@code h2} ou {@code h3}) suivi d'un paragraphe « Grade Nom ». */
    static List<Member> roleThenName(Page page) {
        List<Member> out = new ArrayList<>();
        for (Element heading : page.doc().select(".mdl-cell h2, .mdl-cell h3")) {
            Element p = heading.nextElementSibling();
            if (p == null || !p.tagName().equals("p")) {
                continue;
            }
            String role = Names.clean(heading.text());
            String name = Names.clean(p.text());
            if (role.toLowerCase(Locale.ROOT).contains("enlisted") || !Names.looksLikePerson(name)
                    || Names.title(name) == null) {
                continue; // sous-officier, ou paragraphe qui n'est pas « grade + nom »
            }
            out.add(new Member(name, role, null, null, page.spec().url(), null));
        }
        return out;
    }

    /** Accueil d'un commandement : titre « Commander… », puis la première mention « Grade Prénom Nom ». */
    static List<Member> commanderHome(Page page) {
        for (Element h1 : page.doc().select("h1")) {
            String title = Names.clean(h1.text()).replaceAll("[,\\s]+$", "").replaceFirst("^The\\s+", "");
            if (!title.toLowerCase(Locale.ROOT).contains("commander")) {
                continue;
            }
            if (title.matches("(?i).*\\bof the$")) {
                title = "Commander"; // titre coupé sur deux lignes (« Commander of The » / « allied Joint … »)
            }
            Element block = h1.parent();
            for (int up = 0; up < 3 && block != null; up++, block = block.parent()) {
                String text = Names.clean(block.text().substring(Math.min(block.text().length(),
                        Math.max(0, block.text().indexOf(h1.text())))));
                Matcher m = RANK_NAME.matcher(text);
                while (m.find()) {
                    // « General Alexus G. Grynkewich. SACEUR is… » : la phrase suivante n'est pas dans le nom
                    // (un point après une initiale seule, « G. », est gardé).
                    String name = Names.clean(m.group(1)).replaceAll("(\\p{L}{2,})\\.\\s.*$", "$1")
                            .replaceAll("\\.$", "");
                    if (Names.looksLikePerson(name)) {
                        String role = title.equalsIgnoreCase("Commander") || title.length() < 14
                                ? "Commander" : title;
                        return List.of(new Member(name, role, null, null, page.spec().url(), null));
                    }
                }
            }
        }
        return List.of();
    }
}
