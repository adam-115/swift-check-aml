package com.swiftcheck.aml.plugins.intpep.rentenbank;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;

/**
 * Personnes des pages d'organes des banques (Vorstand, Aufsichtsrat, Verwaltungsrat…) quand elles ne sont pas en
 * tableau : un nom mis en avant ({@code strong}, {@code b}, titre, titre de carte) suivi de sa fonction, sous un titre
 * de section qui peut donner la fonction (« Chair: », « Vorsitzender », « Stellvertretende Vorsitzende »).
 *
 * <pre>&lt;h4&gt;Deputy Chair:&lt;/h4&gt;&lt;p&gt;&lt;strong&gt;Lars Klingbeil&lt;/strong&gt;&lt;br&gt;Federal Minister of Finance&lt;/p&gt;</pre>
 * donne « Lars Klingbeil », fonction « Deputy Chair », institution « Federal Minister of Finance ».
 */
public final class PersonBlocks {

    /** Éléments qui peuvent porter un nom mis en avant. */
    private static final String NAME_TAGS = "strong, b, h2, h3, h4, h5, [class*=hl-], [class*=title], [class*=name], "
            + "p:not(:has(*)), span:not(:has(*))";

    /** Titre de section qui est une fonction dans l'organe. */
    private static final Pattern ROLE_HEADING = Pattern.compile(
            "(?i)^(chair(man|woman|person)?|deputy chair(man|woman|person)?|vice[- ]chair(man|woman|person)?|"
                    + "vorsitzende[rn]?( des [\\p{L} ]+)?|stellvertretende[rn]? vorsitzende[rn]?( des [\\p{L} ]+)?|"
                    + "sprecher(in)?( des [\\p{L} ]+)?|members?|mitglieder|weitere mitglieder|further members( are)?|"
                    + "president|präsident(in)?|vorstand|geschäftsführung|chief executive officer)\\s*:?$");

    /** Mots de fonction (allemand, anglais, français) : un nom lu dans du texte libre doit en avoir un autour de lui. */
    static final Pattern ROLE_WORDS = Pattern.compile("(?i)(vorsitz|vorstand|vorständin|mitglied|aufsicht|verwaltungsrat|"
            + "kuratorium|beirat|geschäftsführ|geschäftsleit|generalbevollm|prokur|direktor|präsident|minister|"
            + "staatssekretär|bürgermeister|landrat|landrätin|abgeordnet|\\bmdl\\b|\\bmdb\\b|sprecher|leiter|leitung|"
            + "\\bhead\\b|chair|member|\\bboard\\b|director|officer|\\bceo\\b|\\bcfo\\b|\\bcoo\\b|\\bcro\\b|\\bcio\\b|\\bcco\\b|"
            + "chief|president|secretary|managing|executive|représentant|directeur|directrice|responsable|\\bchef\\b|"
            + "gouverneur|bankangestellt|personalrat|gewerkschaft|arbeitnehm|employee|vertreter|representative|"
            + "bevollmächt|syndik|justiziar|beauftragt|stellv|meeting|versammlung|assembly|gesellschafter|owner|"
            + "eigentümer|träger|governor|aufsichtsrat|organe|gremien|bodies|appointed|entsandt|bestellt|ernannt)");

    /**
     * Personne lue dans du texte libre crédible : un titre (Dr., Prof.) ou un mot de fonction dans sa fonction, son
     * organisme ou le titre de section. Écarte les noms communs allemands en majuscule (« Standort Holzhofstraße »).
     */
    static boolean credible(String name, String role, String institution, String heading) {
        if (Names.title(name) != null) {
            return true;
        }
        String around = String.join(" ", role == null ? "" : role, institution == null ? "" : institution,
                heading == null ? "" : heading);
        return ROLE_WORDS.matcher(around).find();
    }

    private PersonBlocks() {
    }

    /**
     * Personnes de la page, une fois chacune (la première fonction lue est gardée).
     *
     * @param organ organe de la page dans la configuration (« Supervisory Board ») : contexte de fonction de la page
     */
    public static List<Member> extract(Element root, String organ) {
        Element body = root.clone();
        body.select("header, nav, footer, aside, script, style, noscript, [aria-hidden=true], .cookie, [class*=cookie], "
                + "[id*=cookie], [class*=breadcrumb], [class*=navigation], [class*=menu]").remove();
        Map<String, Member> byName = new LinkedHashMap<>();
        for (Element e : body.select(NAME_TAGS)) {
            String name = Names.clean(e.text());
            if (!Names.looksLikePerson(name) || e.parents().stream().anyMatch(p -> p.tagName().equals("a") && p != e)) {
                continue;
            }
            String key = Names.key(name);
            if (byName.containsKey(key)) {
                continue;
            }
            String rawFollowing = followingText(e);
            String following = fromBiography(name, rawFollowing);
            String heading = Extractors.precedingHeading(e);
            String headingRole = headingRole(heading);
            String role;
            String institution = null;
            if (headingRole != null) {
                role = headingRole;
                institution = following;
            } else {
                role = following;
            }
            if (role != null && (Names.looksLikePerson(role) || role.length() < 4 || role.matches("\\p{Lu}[\\p{L}]+-\\p{L}.*-\\p{L}.*"))) {
                role = null; // le texte suivant est un autre nom, ou un reste sans sens
            }
            if (rawFollowing != null && rawFollowing.matches("(?i)^(assistenz|assistant|sekretariat|secretariat|referent|"
                    + "büro|office of)\\b.*")) {
                continue; // collaborateur d'un dirigeant (« Assistenz Dr. Katrin Leonhardt »), pas un membre de l'organe
            }
            if (!credible(name, role, institution, heading + " " + (rawFollowing == null ? "" : rawFollowing) + " "
                    + (organ == null ? "" : organ))) {
                continue;
            }
            byName.put(key, new Member(name, role, null, institution, null, null));
        }
        return new ArrayList<>(byName.values());
    }

    /**
     * Fonction donnée par un titre de section : « Chair of the Board…: » donne Chair, « Deputy Chair: » ou
     * « Stellvertretende Vorsitzende » donne Deputy Chair, « Further members are: », « Mitglieder » donne Member ;
     * un autre titre ne donne pas de fonction (null).
     */
    static String headingRole(String heading) {
        if (heading == null) {
            return null;
        }
        String h = Names.clean(heading).toLowerCase(Locale.ROOT);
        if (h.length() > 90) {
            return null;
        }
        if (h.matches(".*\\b(deputy|vice|stellv\\.?|stellvertretende[rn]?)\\b.*") && h.matches(".*(chair|vorsitz|president|präsident|sprecher).*")) {
            return "Deputy Chair";
        }
        if (h.matches("^(the )?(chair|vorsitz|president|präsident|sprecher).*")) {
            return h.startsWith("sprecher") ? "Spokesperson" : "Chair";
        }
        if (h.matches(".*\\b(members?|mitglied(er)?)\\b.*")) {
            return "Member";
        }
        return null;
    }

    /**
     * Texte de biographie qui commence par le nom (« Melanie Kehr is the KfW Executive Board member responsible
     * for… ») : la fonction est ce qui suit « is (the) » jusqu'à « responsible », « in charge » ou la première
     * virgule. Lien « Read more » ou « Mehr erfahren » : pas de fonction.
     */
    static String fromBiography(String name, String text) {
        if (text == null) {
            return null;
        }
        if (text.matches("(?i)^(read more|mehr( erfahren)?|weiterlesen|zum profil|more|details).*")) {
            return null;
        }
        String[] fl = Names.firstLast(name);
        String bare = Names.withoutTitle(name);
        String t = text;
        if (t.startsWith(bare) || t.startsWith(name) || (fl[1] != null && t.startsWith(fl[1]))) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                    "\\b(?:is|ist|has been|serves as)\\s+(?:the\\s+|die\\s+|der\\s+)?(.+?)(?:\\s+(?:responsible|in charge|"
                            + "zuständig|verantwortlich|and in charge|since|seit)\\b|,|\\.|$)").matcher(t);
            return m.find() ? Names.clean(m.group(1)) : null;
        }
        return text;
    }

    /**
     * Première ligne de texte qui suit l'élément du nom dans son bloc (après un {@code br}), sinon le texte du
     * paragraphe suivant ; null si rien de court (moins de 160 caractères).
     */
    static String followingText(Element e) {
        StringBuilder sb = new StringBuilder();
        Node n = e.nextSibling();
        while (n != null) {
            if (n instanceof TextNode t) {
                sb.append(t.getWholeText());
            } else if (n instanceof Element x) {
                if (x.tagName().equals("br")) {
                    if (!Names.clean(sb.toString()).isEmpty()) {
                        break;
                    }
                } else if (x.tagName().matches("h[1-6]|strong|b") && Names.looksLikePerson(x.text())) {
                    break;
                } else {
                    sb.append(' ').append(x.text());
                    if (x.tagName().matches("p|div|li")) {
                        break;
                    }
                }
            }
            n = n.nextSibling();
        }
        String s = Names.clean(sb.toString()).replaceAll("^[,;:–-]\\s*", "");
        if (s.matches("^[\"“„«‚'].*")) {
            s = ""; // citation de la personne, pas sa fonction
        }
        if (s.isEmpty()) {
            // Nom seul dans son élément (<p><strong>Nom</strong></p><p>Fonction</p>) : élément suivant du parent.
            Element block = e;
            while (block.parent() != null && Names.clean(block.parent().text()).equals(Names.clean(e.text()))) {
                block = block.parent();
            }
            // Éléments suivants (trois au plus) : le premier texte qui n'est ni un titre ni une citation.
            Element next = block.nextElementSibling();
            for (int i = 0; i < 3 && next != null && s.isEmpty(); i++, next = next.nextElementSibling()) {
                String t = Names.clean(next.text());
                if (next.tagName().matches("h[1-6]") && Names.looksLikePerson(t)) {
                    break; // la personne suivante
                }
                if (!t.isEmpty() && !t.matches("^[\"“„«‚'].*")) {
                    s = t;
                }
            }
        }
        // Texte qui commence par le nom d'une autre personne (« Bernd Brummermann Vorsitzender … ») : sa fonction à
        // elle, pas celle du nom lu. Pas de fonction plutôt qu'une fonction fausse.
        String[] words = s.split(" ");
        for (int k = 2; k <= Math.min(4, words.length - 1); k++) {
            String prefix = String.join(" ", java.util.Arrays.copyOfRange(words, 0, k));
            if (Names.looksLikePerson(prefix) && !Names.key(prefix).equals(Names.key(e.text()))) {
                return null;
            }
        }
        if (s.length() > 160) {
            int cut = s.indexOf(". ");
            s = cut > 0 && cut < 160 ? s.substring(0, cut) : s.substring(0, 160);
        }
        return s.isEmpty() || s.toLowerCase(Locale.ROOT).startsWith("download") ? null : s;
    }
}
