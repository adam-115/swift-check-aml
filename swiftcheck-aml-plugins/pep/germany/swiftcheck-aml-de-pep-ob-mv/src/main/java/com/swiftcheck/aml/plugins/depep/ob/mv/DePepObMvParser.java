package com.swiftcheck.aml.plugins.depep.ob.mv;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import org.pf4j.Extension;

/**
 * <b>de_pep_ob_mv</b> – Oberbürgermeister(innen) des villes du Land Mecklenburg-Vorpommern (Story 17, un parser par Land).
 * <p>
 * Une page par ville dans le paramètre {@code pages} : la page officielle du maire sur le site de la ville
 * ({@code organ} = « ville (Land) », {@code class} B, {@code level} 2 pour une ville-arrondissement, 3 sinon). Les
 * règles communes du paramètre {@code rules} (voir {@link Rules}) lisent le nom à côté de « Oberbürgermeister(in) » ;
 * une page peut avoir ses propres {@code rules}. Une seule personne est gardée par page (voir {@link Mayors#best}) :
 * hors anciens maires, celle dont le nom revient le plus souvent. Sources officielles uniquement, téléchargement direct
 * sans contournement : un site qui refuse l'accès est noté SOURCE_BROKEN.
 */
@Extension
public class DePepObMvParser extends MayorPepParser {

    static final String ID_PREFIX = "de-pep-ob-mv";

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "Kommunen Mecklenburg-Vorpommern";
    }

    @Override
    protected List<Member> extract(Page page) {
        List<Member> found = Rules.apply(page);
        if (found.isEmpty()) {
            return found;
        }
        List<String> lines = page.doc().childNodeSize() == 0 && page.path() != null ? Text.pdfLines(page.path())
                : Text.lines(page.doc());
        return Mayors.best(found, String.join("\n", lines));
    }

    /** Choix du maire parmi les noms lus sur sa page. */
    static final class Mayors {

        /** Mots du vocabulaire administratif ou de la page, jamais dans un nom de personne. */
        private static final Pattern NOT_A_NAME = Pattern.compile("(?iu)\\b(?:stadt|städte|gemeinde|rathaus|bürger\\p{L}*|"
                + "grußwort|grusswort|sprechstunde|termin\\p{L}*|kontakt|impressum|dezernat|referat|verwaltung|"
                + "oberbürgermeister\\p{L}*|bürgermeister\\p{L}*|ob|herzlich\\p{L}*|willkommen|liebe|sehr|geehrte\\p{L}*|"
                + "mitbürger\\p{L}*|startseite|aktuelles|presse\\p{L}*|politik|leben|wirtschaft|kultur|service|"
                + "über|uns|und|der|die|das|des|den|dem|ihr\\p{L}*|unser\\p{L}*|lebenslauf|vita|zur|zum|person|"
                + "landkreis|kreis|region|universität\\p{L}*|hansestadt|kreisstadt|neue|neuer|neues|"
                + "frau|herr|herrn|in|im|am|an|auf|mit|für|zu|seit|als|bei|nach|aus|ist|wird|wurde|"
                + "fachbereich\\p{L}*|zentrale|dienste|technische\\p{L}*|beigeordnete\\p{L}*|aktuell\\p{L}*|öffentliche\\p{L}*|"
                + "bekanntmachung\\p{L}*|porträt|show|larger|version|team|leitung|mitarbeiter\\p{L}*|sekretariat|"
                + "stellvertret\\p{L}*|erster|erste|ehrenamtliche\\p{L}*|amtszeit|amtskette|wahlen|gemeinderat|"
                + "weitere\\p{L}*|bild|bilder|foto\\p{L}*|galerie|video\\p{L}*|anzeigen|download\\p{L}*|leichte|sprache|"
                + "position|funktion|zur|zurück|mehr|lesen|hier|alle|neu|news|meldung\\p{L}*|nachricht\\p{L}*|"
                + "jahr|jahre|jahren|monat\\p{L}*|woche\\p{L}*|zwei|drei|vier|fünf|sechs|sieben|acht|neun|zehn|"
                + "januar|februar|märz|april|mai|juni|juli|august|september|oktober|november|dezember)\\b");

        /** Terminaisons de noms communs allemands (Verwaltung, Bürgeramt, Bürgerbüro, Gemeinderat…). */
        private static final Pattern NOUN_ENDING = Pattern.compile("(?iu)\\p{L}{4,}(?:ung|heit|keit|schaft|amt|büro|rat|"
                + "tag|haus|wahl|ordnung|plan|recht|stelle|zentrum|portal|seite|leitung)$");

        private Mayors() {
        }

        /**
         * Le maire : parmi les noms valides lus par les règles, celui qui revient le plus souvent dans la page (le nom du
         * maire est répété dans le titre, le texte et la signature ; une ligne parasite n'apparaît qu'une fois) ; à
         * égalité, le premier dans l'ordre des règles.
         */
        static List<Member> best(List<Member> found, String pageText) {
            String text = fold(pageText);
            String[] lines = text.split("\n");
            List<Member> valid = found.stream().filter(m -> isName(m.name())).toList();
            // les anciens maires (liste « 2020 - 2025 / Dr. Christian Scharpf, Oberbürgermeister ») sont écartés, sauf
            // s'il n'y a qu'eux
            List<Member> current = valid.stream().filter(m -> !former(lines, fold(Names.withoutTitle(m.name())))).toList();
            // « Oberbürgermeister der Stadt Ingolstadt seit 1. März 2025 » sous le nom : le maire en poste d'abord
            List<Member> since = current.stream().filter(m -> since(lines, fold(Names.withoutTitle(m.name())))).toList();
            Member best = null;
            int bestCount = 0;
            for (Member m : !since.isEmpty() ? since : current.isEmpty() ? valid : current) {
                int count = occurrences(text, fold(Names.withoutTitle(m.name())));
                if (best == null || count > bestCount) {
                    best = m;
                    bestCount = count;
                }
            }
            return best == null ? List.of() : List.of(best);
        }

        /** Période close (« 2014 - 2020 ») : mandat terminé. */
        private static final Pattern CLOSED_TERM = Pattern.compile("\\b(?:19|20)\\d{2} ?[-–] ?(?:19|20)\\d{2}\\b");

        /** « seit 1. März 2025 », « seit 2019 » : début d'un mandat en cours. */
        private static final Pattern SINCE = Pattern.compile("\\bseit (?:dem )?(?:\\d{1,2}\\. ?)?(?:\\p{L}+ )?(?:19|20)\\d{2}\\b");

        /** Une mention du nom porte, sur sa ligne ou la suivante, le début d'un mandat en cours. */
        static boolean since(String[] lines, String name) {
            for (int i = 0; i < lines.length; i++) {
                if (lines[i].contains(name) && (SINCE.matcher(lines[i]).find()
                        || i + 1 < lines.length && SINCE.matcher(lines[i + 1]).find() && !CLOSED_TERM.matcher(lines[i + 1]).find())) {
                    return true;
                }
            }
            return false;
        }

        /** Toutes les mentions du nom suivent (même ligne ou ligne précédente) une période close. */
        static boolean former(String[] lines, String name) {
            int seen = 0;
            for (int i = 0; i < lines.length; i++) {
                if (!lines[i].contains(name)) {
                    continue;
                }
                seen++;
                if (!CLOSED_TERM.matcher(lines[i]).find() && (i == 0 || !CLOSED_TERM.matcher(lines[i - 1]).find())) {
                    return false;
                }
            }
            return seen > 0;
        }

        private static int occurrences(String text, String needle) {
            if (needle.isEmpty()) {
                return 0;
            }
            int n = 0;
            for (int i = text.indexOf(needle); i >= 0; i = text.indexOf(needle, i + needle.length())) {
                n++;
            }
            return n;
        }

        static String fold(String s) {
            return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                    .replace("ß", "ss").toLowerCase(Locale.ROOT);
        }

        static boolean isName(String raw) {
            String s = Names.withoutTitle(raw);
            if (!Names.looksLikePerson(s) || NOT_A_NAME.matcher(s).find()) {
                return false;
            }
            String[] tokens = s.split(" ");
            if (tokens.length > 4) {
                return false;
            }
            for (String t : tokens) {
                if (NOUN_ENDING.matcher(t).matches() && !t.equals(t.toUpperCase(Locale.ROOT))) {
                    return false;
                }
            }
            return true;
        }
    }
}
