package com.swiftcheck.aml.plugins.intpep.coe;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * Extraction du parser <b>int_pep_coe</b> – Conseil de l'Europe, Tribunal administratif (Story 14, liens 43, 44 et 150 à 156 ;
 * Classe J, Level 2) : Président, Président suppléant, juges et juges suppléants, Greffière et Greffier suppléant en
 * poste ; compositions successives de la Commission de recours (1965) puis du Tribunal administratif (PDF : mandats
 * terminés, avec dates). Les pages « organisations rattachées / coordonnées / ONU / Europe / Asie / Afrique /
 * Amérique » ne nomment personne : hubs (HORS-PEP).
 *
 * <ul>
 *   <li>page des juges : la fonction (« Président : », « Juges: »…) puis « Prénom Nom - Pays » sur les lignes
 *       suivantes ; Greffière et Greffier suppléant : le nom seul ;</li>
 *   <li>PDF : un bloc par composition (« Tribunal administratif du 1er avril 2021-31 mars 2024 », « Commission de
 *       Recours au 25 septembre 1965 ») ; dans « Membres titulaires » / « Membres suppléants », les noms, puis les
 *       fonctions, puis les pays « (Belgique) », dans le même ordre. Un bloc « au [date] » se termine au début de la
 *       composition suivante.</li>
 * </ul>
 */
final class TribunalPages {

    private TribunalPages() {
    }


    private static final Pattern ROLE_HEADER = Pattern.compile(
            "^(Président(?:e)? suppléant(?:e)?|Président(?:e)?|Juges? suppléant(?:e)?s?|Juges?|Greffière suppléante|Greffier suppléant|Greffière|Greffier)\\s*:?$");
    private static final Pattern NAME_COUNTRY = Pattern.compile("^(.+?)\\s+-\\s+([\\p{L} -]+)$");
    private static final Pattern BLOCK = Pattern.compile("^(?:Tribunal [Aa]dministratif|Commission de [Rr]ecours)\\s+(du|au)\\s+(.+?)\\s*$");
    private static final Pattern PDF_ROLE = Pattern.compile("^(Présidente?|Présient|Président(?:e)? suppléant(?:e)?|Présient suppléant|Juge(?: suppléant(?:e)?)?)$");
    private static final Pattern PDF_COUNTRY = Pattern.compile("^\\(([^()]+)\\)$");
    private static final Pattern HEADER_WORDS = Pattern.compile("(?i)\\b(membres|tribunal|commission|compositions|prorogation|administratif|recours|mandat|depuis)\\b");



    static List<Member> extract(Page page) {
        if (page.spec().fetchUrl().contains("rm.coe.int")) {
            return compositions(Text.pdfLines(page.path()));
        }
        return judges(Text.lines(page.doc()));
    }

    /** Juges en poste : fonction, puis « Prénom Nom - Pays » (ou le nom seul pour le Greffe). */
    static List<Member> judges(List<String> lines) {
        List<Member> out = new ArrayList<>();
        String role = null;
        for (String raw : lines) {
            String l = Names.clean(raw.replace("​", ""));
            if (l.isEmpty()) {
                continue;
            }
            Matcher h = ROLE_HEADER.matcher(l);
            if (h.matches()) {
                role = english(h.group(1));
                continue;
            }
            if (role == null) {
                continue;
            }
            Matcher nc = NAME_COUNTRY.matcher(l);
            if (nc.matches() && Names.looksLikePerson(nc.group(1)) && Text.country(nc.group(2)) != null) {
                out.add(new Member(nc.group(1), role, nc.group(2), null, null, null));
            } else if (Names.looksLikePerson(l)) {
                out.add(Member.of(l, role));
            } else if (l.startsWith("Le mandat") || l.startsWith("Anciens membres")) {
                role = null;
            }
        }
        return out;
    }

    private static String english(String fr) {
        String f = fr.toLowerCase(java.util.Locale.ROOT).replace("présient", "président");
        if (f.startsWith("président") && f.contains("suppléant")) {
            return "Deputy President of the Administrative Tribunal";
        }
        if (f.startsWith("président")) {
            return "President of the Administrative Tribunal";
        }
        if (f.startsWith("juge") && f.contains("suppléant")) {
            return "Substitute Judge of the Administrative Tribunal";
        }
        if (f.startsWith("juge")) {
            return "Judge of the Administrative Tribunal";
        }
        if (f.contains("suppléant")) {
            return "Deputy Registrar of the Administrative Tribunal";
        }
        return "Registrar of the Administrative Tribunal";
    }

    /** Compositions successives : un bloc par mandat, noms / fonctions / pays dans le même ordre. */
    static List<Member> compositions(List<String> lines) {
        List<Block> blocks = new ArrayList<>();
        Block current = null;
        for (String raw : lines) {
            String l = Names.clean(raw);
            Matcher b = BLOCK.matcher(l);
            if (b.matches()) {
                current = new Block(b.group(1), b.group(2));
                blocks.add(current);
                continue;
            }
            if (current == null) {
                continue;
            }
            if (l.startsWith("Membres titulaires") || l.startsWith("Membres suppléants")) {
                current.flush();
                continue;
            }
            Matcher r = PDF_ROLE.matcher(l);
            if (r.matches()) {
                current.roles.add(english(r.group(1)));
                continue;
            }
            Matcher c = PDF_COUNTRY.matcher(l);
            if (c.matches() && Text.country(c.group(1)) != null) {
                current.countries.add(c.group(1));
                continue;
            }
            String name = Names.clean(l.replaceAll("\\s*\\(.*$", ""));
            if (isName(name)) {
                current.names.add(name);
            }
        }
        List<Member> out = new ArrayList<>();
        String nextStart = null;
        for (Block block : blocks) {
            block.flush();
            String start = block.start();
            String end = block.end() != null ? block.end() : block.open() ? null : nextStart;
            for (Member m : block.members) {
                out.add(m.withTerm(start, end));
            }
            if (start != null) {
                nextStart = start;
            }
        }
        return out;
    }

    /** Nom d'un membre dans le PDF : au moins un mot en majuscules (« Pieter van DIJK », « H.G. KNITEL »). */
    static boolean isName(String s) {
        if (s.length() < 4 || s.length() > 60 || s.matches(".*\\d.*") || HEADER_WORDS.matcher(s).find()) {
            return false;
        }
        boolean upper = false;
        for (String t : s.split(" ")) {
            String letters = t.replaceAll("[^\\p{L}]", "");
            if (letters.length() >= 2 && letters.equals(letters.toUpperCase(java.util.Locale.ROOT))) {
                upper = true;
            }
        }
        return upper && Character.isUpperCase(s.codePointAt(0));
    }

    /** Une composition du PDF. */
    private static final class Block {
        final String kind;
        final String dates;
        final List<String> names = new ArrayList<>();
        final List<String> roles = new ArrayList<>();
        final List<String> countries = new ArrayList<>();
        final List<Member> members = new ArrayList<>();

        Block(String kind, String dates) {
            this.kind = kind;
            this.dates = dates;
        }

        /** Associe les noms, fonctions et pays d'un groupe (titulaires ou suppléants), dans l'ordre. */
        void flush() {
            for (int i = 0; i < names.size(); i++) {
                String role = i < roles.size() ? roles.get(i) : "Member of the Administrative Tribunal";
                String country = i < countries.size() ? countries.get(i) : null;
                members.add(new Member(names.get(i), role, country, null, null, null));
            }
            names.clear();
            roles.clear();
            countries.clear();
        }

        String start() {
            String first = dates.split("\\s*[-–]\\s*")[0];
            return Text.isoDate(first);
        }

        String end() {
            String[] parts = dates.split("\\s*[-–]\\s*");
            return parts.length > 1 ? Text.isoDate(parts[1]) : null;
        }

        /** « du 1er avril 2024 - » : composition en cours. */
        boolean open() {
            return kind.equals("du") && dates.matches(".*[-–]\\s*$");
        }
    }
}
