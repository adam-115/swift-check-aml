package com.swiftcheck.aml.plugins.intpep.coe;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Extraction du parser <b>int_pep_coe</b> – Conseil de l'Europe, Congrès des pouvoirs locaux et régionaux (Story 14, liens 23 à
 * 30) : présidence (Level 1), Bureau (Level 2), les 612 sièges de membres titulaires et suppléants (Level 3, élus
 * locaux et régionaux, Classe B), membres honoraires (anciens membres), Secrétaire Général (Level 2) et Groupe
 * d'experts indépendants (Level 4).
 *
 * <p>Les listes du site (membres, Bureau, chambre, membres honoraires, GIE) sont écrites par JavaScript à partir de
 * l'API publique {@code congress-connect-public-api.coe.int} que les pages appellent elles-mêmes : le paramètre
 * {@code pages} donne la page du site (suivie comme hub) puis l'adresse de l'API qu'elle lit.
 * <ul>
 *   <li>{@code /api/members} : un siège par membre ({@code identifiant} = {@code member?id=N} du site, adresse de la
 *       fiche), avec chambre, statut (Représentant / Suppléant) et pays ;</li>
 *   <li>{@code /api/office/} : Président du Congrès, président sortant, présidents des chambres, vice-présidents,
 *       présidents des groupes politiques et des commissions ;</li>
 *   <li>{@code /api/chambers/N} : membres d'une chambre (« NOM Prénom ») ;</li>
 *   <li>{@code /api/honorary-members} : membres honoraires par pays, avec la date d'honorariat (fin de mandat) ;</li>
 *   <li>{@code /api/gie} : président, membres titulaires et suppléants du GIE, par pays.</li>
 * </ul>
 * Pages HTML : présidence (« Nom, Présidente du Congrès ») et Secrétaire Général (« X (France) was elected as
 * Secretary General… »). Les noms de l'API (NOM en majuscules, prénom à part) sont écrits « Prénom NOM ».
 */
final class CongressPages {

    private CongressPages() {
    }

    static final String PROFILE = "https://www.coe.int/web/congress/member?id=";

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String NAME = "(\\p{Lu}[\\p{L}\\p{M}’'.-]*(?:\\s+(?:\\p{Lu}[\\p{L}\\p{M}’'.-]*|van|von|de|der|di|da|du|la|le)){1,5})";
    private static final Pattern PRESIDENCY = Pattern.compile("^" + NAME + ", (Président(?:e)? (?:du Congrès|de la Chambre des [\\p{L} ]+))$");
    private static final Pattern SECRETARY_GENERAL = Pattern.compile(NAME + " \\(([^)]+)\\) was elected as Secretary General of the Congress");



    static List<Member> extract(Page page) {
        String url = page.spec().fetchUrl();
        if (url.contains("congress-connect-public-api.coe.int")) {
            JsonNode json;
            try {
                json = JSON.readTree(Files.readString(page.path(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new IllegalStateException("JSON illisible : " + e.getMessage(), e);
            }
            if (url.contains("/api/members")) {
                return members(json);
            }
            if (url.contains("/api/office")) {
                return office(json);
            }
            if (url.contains("/api/chambers/")) {
                return chamber(json);
            }
            if (url.contains("/api/honorary-members")) {
                return honorary(json);
            }
            if (url.contains("/api/gie")) {
                return gie(json);
            }
            throw new IllegalStateException("adresse d'API inconnue : " + url);
        }
        List<String> lines = Text.lines(page.doc());
        if (url.endsWith("/secretary-general")) {
            return secretaryGeneral(lines);
        }
        return presidency(lines);
    }

    /** « Prénom NOM » à partir des champs de l'API. */
    static String name(JsonNode n) {
        String first = Names.clean(n.path("prenom").asText(""));
        String last = Names.clean(n.path("nom").asText(""));
        return (first + " " + last).trim();
    }

    /** « NOM COMPOSÉ Prénom » (champ nomComplet) : « Prénom NOM COMPOSÉ ». */
    static String upperFirst(String full) {
        String[] t = Names.clean(full).split(" ");
        int i = 0;
        while (i < t.length - 1 && t[i].replaceAll("[^\\p{L}]", "").length() > 0
                && t[i].equals(t[i].toUpperCase(java.util.Locale.ROOT))) {
            i++;
        }
        if (i == 0) {
            return Names.clean(full);
        }
        return String.join(" ", java.util.Arrays.copyOfRange(t, i, t.length)) + " "
                + String.join(" ", java.util.Arrays.copyOfRange(t, 0, i));
    }

    private static String profile(JsonNode n, String field) {
        return n.hasNonNull(field) ? PROFILE + n.path(field).asText() : null;
    }

    /** Sièges : « Representative / Substitute – Chamber of … ». */
    static List<Member> members(JsonNode json) {
        List<Member> out = new ArrayList<>();
        for (JsonNode m : json.path("members")) {
            String status = m.path("statut").asText("").startsWith("Suppl") ? "Substitute member" : "Representative member";
            String chamber = m.path("chambre").asInt(-1) == 1 ? "Chamber of Regions" : "Chamber of Local Authorities";
            out.add(new Member(name(m), status + ", " + chamber, m.path("pays").asText(null), null,
                    profile(m, "identifiant"), null));
        }
        return out;
    }

    /** Bureau : Président (Level 1), puis chaque fonction du Bureau (Level 2). */
    static List<Member> office(JsonNode json) {
        List<Member> out = new ArrayList<>();
        JsonNode president = json.path("presidentCongres");
        if (president.isObject()) {
            out.add(officer(president, "President of the Congress", 1));
        }
        JsonNode vp = json.path("vicePresidents");
        Map<String, String> single = Map.of("presidentSortant", "Outgoing President of the Congress",
                "presidentChambreRegionale", "President of the Chamber of Regions",
                "presidentChambreLocale", "President of the Chamber of Local Authorities");
        single.forEach((field, role) -> {
            if (vp.path(field).isObject()) {
                out.add(officer(vp.path(field), role, 2));
            }
        });
        Map<String, String> lists = Map.of("vicePresidentsChambres", "Vice-President of the Congress",
                "presidentsGroupesPolitiques", "President of a political group of the Congress",
                "presidentsCommission", "Chair of a committee of the Congress");
        lists.forEach((field, role) -> {
            for (JsonNode n : vp.path(field)) {
                out.add(officer(n, role, 2));
            }
        });
        return out;
    }

    private static Member officer(JsonNode n, String role, int level) {
        String detail = n.path("groupePolitiqueLibelle").asText("");
        return new Member(name(n), role, n.path("libellePays").asText(null), detail.isBlank() ? null : detail,
                profile(n, "idContact"), level);
    }

    /** Membres d'une chambre. */
    static List<Member> chamber(JsonNode json) {
        List<Member> out = new ArrayList<>();
        String chamber = json.path("typeChambre").asInt(0) == 1 ? "Chamber of Regions" : "Chamber of Local Authorities";
        for (JsonNode m : json.path("membres")) {
            out.add(new Member(upperFirst(m.path("nomComplet").asText("")), "Member of the " + chamber,
                    m.path("delegation").asText(null), null, profile(m, "identifiantContact"), null));
        }
        return out;
    }

    /** Membres honoraires : anciens membres, fonction terminée à la date d'honorariat. */
    static List<Member> honorary(JsonNode json) {
        List<Member> out = new ArrayList<>();
        json.path("membresHonorairesDelegation").fields().forEachRemaining(e -> {
            for (JsonNode m : e.getValue()) {
                String since = m.path("dateDebutMandat").asText("");
                String end = since.length() >= 10 ? since.substring(0, 10) : null;
                Member member = new Member(name(m), "Former member of the Congress, honorary member",
                        e.getKey(), null, profile(m, "idContact"), null);
                out.add(end == null ? member : member.withTerm(null, end));
            }
        });
        return out;
    }

    /** GIE : président, membres titulaires et suppléants par pays. */
    static List<Member> gie(JsonNode json) {
        List<Member> out = new ArrayList<>();
        JsonNode president = json.path("president");
        if (president.isObject()) {
            out.add(new Member(name(president), "Head of the Group of Independent Experts", null, null, null, null));
        }
        for (JsonNode country : json.path("paysContacts")) {
            String c = country.path("libellePays").asText(null);
            for (JsonNode m : country.path("titulaires")) {
                out.add(new Member(name(m), "Full member of the Group of Independent Experts", c, null, null, null));
            }
            for (JsonNode m : country.path("suppleants")) {
                out.add(new Member(name(m), "Alternate member of the Group of Independent Experts", c, null, null, null));
            }
        }
        return out;
    }

    /** Présidence : « Nom, Présidente du Congrès », « Nom, Président de la Chambre des… ». */
    static List<Member> presidency(List<String> lines) {
        List<Member> out = new ArrayList<>();
        for (String l : lines) {
            Matcher m = PRESIDENCY.matcher(l);
            if (m.matches() && Names.looksLikePerson(m.group(1))) {
                boolean congress = m.group(2).endsWith("du Congrès");
                out.add(Member.of(m.group(1), congress ? "President of the Congress"
                        : m.group(2).replaceFirst("^Président(e)? de la Chambre des pouvoirs locaux$", "President of the Chamber of Local Authorities")
                                .replaceFirst("^Président(e)? de la Chambre des régions$", "President of the Chamber of Regions"))
                        .withLevel(congress ? 1 : 2));
            }
        }
        return out;
    }

    /** Secrétaire Général : « Mathieu Mori (France) was elected as Secretary General of the Congress… ». */
    static List<Member> secretaryGeneral(List<String> lines) {
        for (String l : lines) {
            Matcher m = SECRETARY_GENERAL.matcher(l);
            if (m.find()) {
                return List.of(new Member(m.group(1), "Secretary General of the Congress", m.group(2), null, null, null));
            }
        }
        return List.of();
    }
}
