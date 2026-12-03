package com.swiftcheck.aml.plugins.intpep.mercosur;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lecture des résolutions du Groupe du marché commun (GMC) qui désignent les membres du Tribunal
 * administratif-laboral du Mercosur (TAL).
 *
 * <p>La page du TAL ne cite aucun nom : chaque État partie propose un membre titulaire et un suppléant, désignés par
 * une résolution GMC pour deux ans, renouvelables tacitement (Rés. GMC 32/15). Une résolution ne désigne souvent que
 * les membres de quelques États ; la composition se reconstitue en empilant les résolutions, la plus récente pour un
 * État et une qualité remplaçant les précédentes ({@link #stack}).
 *
 * <p>Deux formes d'articles sont lues :
 * <ul>
 *   <li>liste (2010, 2015) : « Art. 1 – Designar, a partir del 01/VI/2010, … como miembros titulares …, a los
 *       siguientes juristas: María Cristina Boldorini (Argentina) Antonio Paulo … (Brasil) … » ;</li>
 *   <li>phrase (2016 et après) : « Art. 1 - Designar … al señor Flavio Chomnalez (Argentina) como miembro titular
 *       del … (TAL) ».</li>
 * </ul>
 * Un article qui parle de suppléant (« suplente ») désigne des suppléants, sinon des titulaires.
 *
 * <p>Les résolutions récentes ne sont publiées qu'en scan (image sans couche texte) : elles ne sont pas lues (pas
 * d'OCR) et sont signalées {@code SOURCE_BROKEN}.
 */
final class Resolutions {

    static final String MEMBER = "Member of the Administrative Labour Tribunal";
    static final String ALTERNATE = "Alternate member of the Administrative Labour Tribunal";

    /** En dessous de ce nombre de lettres, le PDF n'a pas de couche texte exploitable (document scanné). */
    static final int MIN_LETTERS = 200;

    /** États parties et associés cités dans les résolutions, avec leur nom anglais (lu par le normaliseur de pays). */
    private static final Map<String, String> STATES = Map.of(
            "Argentina", "Argentina", "Brasil", "Brazil", "Paraguay", "Paraguay", "Uruguay", "Uruguay",
            "Venezuela", "Venezuela", "Bolivia", "Bolivia");

    private static final Pattern NUMBER = Pattern.compile("RES\\.?\\s*N\\S{0,2}\\s*(\\d{1,3}/\\d{2})");
    private static final Pattern ARTICLE = Pattern.compile("Art\\.\\s*(\\d+)\\s*[-–—]\\s*");
    private static final String ROMAN_DATE = "(\\d{1,2})/([IVX]{1,4})/(\\d{4}|\\d{2})(?!\\d)";
    /** « a partir del 01/VI/2010 » : date d'effet écrite dans l'article. */
    private static final Pattern FROM = Pattern.compile("a partir del\\s+" + ROMAN_DATE);
    /** « LXXXII GMC - Brasilia, 02/XII/10. » : lieu et date de la réunion qui a approuvé la résolution. */
    private static final Pattern APPROVED = Pattern.compile("GMC[^,\\n]{0,60},\\s*" + ROMAN_DATE);
    /**
     * Nom suivi de l'État entre parenthèses, après « señor(a) », « juristas: » ou la parenthèse qui ferme l'État de la
     * personne précédente (regard en arrière : cette parenthèse appartient déjà à la correspondance précédente).
     */
    private static final Pattern PERSON = Pattern.compile(
            "(?<=señor|señora|:|\\))\\s+(?<name>[^():;,]+?)\\s*\\((?<state>" + String.join("|", STATES.keySet()) + ")\\)");

    private Resolutions() {
    }

    /** Membres désignés par une résolution, d'après le texte de son PDF (lignes). */
    static List<Member> read(List<String> lines) {
        String text = String.join(" ", lines);
        long letters = text.chars().filter(Character::isLetter).count();
        if (letters < MIN_LETTERS) {
            throw new IllegalStateException("PDF sans couche texte (document scanné) : OCR requis");
        }
        Matcher n = NUMBER.matcher(text);
        String number = n.find() ? "GMC/RES Nº " + n.group(1) : "GMC/RES";
        String approved = lastDate(APPROVED, text);

        List<Member> out = new ArrayList<>();
        List<int[]> articles = new ArrayList<>();
        Matcher a = ARTICLE.matcher(text);
        while (a.find()) {
            articles.add(new int[] {a.start(), a.end()});
        }
        for (int i = 0; i < articles.size(); i++) {
            String body = text.substring(articles.get(i)[1],
                    i + 1 < articles.size() ? articles.get(i + 1)[0] : text.length());
            if (!body.startsWith("Designar")) {
                continue;
            }
            String role = body.contains("suplente") ? ALTERNATE : MEMBER;
            String from = firstDate(FROM, body);
            String start = from != null ? from : approved;
            Matcher p = PERSON.matcher(body);
            while (p.find()) {
                String name = Names.clean(p.group("name"));
                if (!Names.looksLikePerson(name)) {
                    continue;
                }
                out.add(new Member(name, role, STATES.get(p.group("state")), number, null, null, start, null));
            }
        }
        return out;
    }

    /**
     * Empile les désignations : pour un même État et une même qualité, la désignation la plus récente est en cours et
     * termine la précédente à sa date. Une personne désignée de nouveau garde un seul mandat, depuis sa première
     * désignation.
     */
    static List<IntlPepParser.Found> stack(List<IntlPepParser.Found> found) {
        Map<String, List<IntlPepParser.Found>> seats = new LinkedHashMap<>();
        for (IntlPepParser.Found f : found) {
            seats.computeIfAbsent(f.member().country() + "|" + f.member().role(), k -> new ArrayList<>()).add(f);
        }
        List<IntlPepParser.Found> out = new ArrayList<>();
        for (List<IntlPepParser.Found> seat : seats.values()) {
            seat.sort(Comparator.comparing(f -> f.member().startDate() == null ? "" : f.member().startDate()));
            for (int i = 0; i < seat.size(); i++) {
                IntlPepParser.Found f = seat.get(i);
                // même personne désignée de nouveau : le mandat continue (la désignation suivante le porte)
                if (i + 1 < seat.size() && Names.key(seat.get(i + 1).member().name()).equals(Names.key(f.member().name()))) {
                    IntlPepParser.Found next = seat.get(i + 1);
                    seat.set(i + 1, new IntlPepParser.Found(next.member().withTerm(f.member().startDate(), null), next.page()));
                    continue;
                }
                String end = i + 1 < seat.size() ? seat.get(i + 1).member().startDate() : null;
                out.add(new IntlPepParser.Found(f.member().withTerm(f.member().startDate(), end), f.page()));
            }
        }
        return out;
    }

    private static String firstDate(Pattern p, String text) {
        Matcher m = p.matcher(text);
        return m.find() ? isoDate(m) : null;
    }

    private static String lastDate(Pattern p, String text) {
        Matcher m = p.matcher(text);
        String last = null;
        while (m.find()) {
            String d = isoDate(m);
            if (d != null) {
                last = d;
            }
        }
        return last;
    }

    /** « 01/VI/2010 », « 15/VII/15 » (mois en chiffres romains) au format ISO, ou null. */
    private static String isoDate(Matcher m) {
        int month = roman(m.group(2));
        int year = Integer.parseInt(m.group(3));
        if (year < 100) {
            year += 2000;
        }
        try {
            return LocalDate.of(year, month, Integer.parseInt(m.group(1))).toString();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static int roman(String r) {
        return switch (r) {
            case "I" -> 1;
            case "II" -> 2;
            case "III" -> 3;
            case "IV" -> 4;
            case "V" -> 5;
            case "VI" -> 6;
            case "VII" -> 7;
            case "VIII" -> 8;
            case "IX" -> 9;
            case "X" -> 10;
            case "XI" -> 11;
            case "XII" -> 12;
            default -> 0;
        };
    }
}
