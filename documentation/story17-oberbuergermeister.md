# Story 17 – Oberbürgermeister(innen) des villes allemandes

État au 03/12/2026. Rien n'est commité.

## Découpage

Un parser autonome par Land (14 plugins). Chaque plugin a sa propre copie des classes : il n'y a ni code commun ni module partagé. Seule une ligne `<module>` par plugin est ajoutée dans l'agrégateur existant `pep/germany`.

| Land | Plugin / dataset | ChangeSet | Villes |
|---|---|---|---|
| Baden-Württemberg | de-pep-ob-bw / de_pep_ob_bw | 176 | 103 |
| Bayern | de-pep-ob-by | 177 | 54 |
| Brandenburg | de-pep-ob-bb | 178 | 4 |
| Bremen (Bremerhaven) | de-pep-ob-hb | 179 | 1 |
| Hessen | de-pep-ob-he | 180 | 12 |
| Mecklenburg-Vorpommern | de-pep-ob-mv | 181 | 4 |
| Niedersachsen | de-pep-ob-ni | 182 | 17 |
| Nordrhein-Westfalen | de-pep-ob-nw | 183 | 23 |
| Rheinland-Pfalz | de-pep-ob-rp | 184 | 20 |
| Saarland | de-pep-ob-sl | 185 | 6 |
| Sachsen | de-pep-ob-sn | 186 | 53 |
| Sachsen-Anhalt | de-pep-ob-st | 187 | 17 |
| Schleswig-Holstein | de-pep-ob-sh | 188 | 5 |
| Thüringen | de-pep-ob-th | 189 | 11 |

Total : 330 villes. Werdau (Sachsen) n'a pas de page officielle dans la story et n'est pas incluse.

## Fonctionnement

- **Paramètre `pages`** : une page par ville, la page officielle du maire sur le site de la ville.
  - `organ` : « Ville (Land) ». L'orthographe est rétablie d'après la page, car le tableau de la story est sans diacritiques.
  - `class` : B.
  - `level` : 2 pour une ville-arrondissement, 3 sinon.
- **Paramètre `rules`** : les 18 règles communes de lecture du nom autour de « Oberbürgermeister(in) ».
  - Formes reconnues : titre puis nom, nom puis titre, « Nom, Prénom », « Herr … », prose (« ist … Oberbürgermeister »), « OB/OBM … ».
  - 10 pages ont leurs propres règles : Bretten, Donauwörth, Braunschweig, Cuxhaven, Bad Kreuznach, Norderstedt, Altenburg, Brand-Erbisdorf, Klingenthal, Staßfurt.
- **Un seul maire par page** :
  - les anciens maires sont écartés (nom précédé d'une période close « 2014 - 2020 ») ;
  - le maire « seit <date> » passe en premier ;
  - sinon, c'est le nom le plus répété dans la page.
- **Fiches FtM** :
  - Person : pays « de », titres académiques en `title`.
  - Position : « Oberbürgermeister(in) von Ville (Land) », topic gov.muni.
  - Occupancy.
- **Rafraîchissement** : mensuel (720 h). Téléchargement direct, sans contournement : une page en erreur ou protégée est notée SOURCE_BROKEN et les autres sont lues.

## Couverture mesurée (pages téléchargées le 03/12/2026)

| | Nombre |
|---|---|
| Maire lu et conforme | 275 |
| Maire différent du tableau | 1 (Ingelheim : la page officielle donne Eveline Breyer, le tableau de la story est daté) |
| Page lue sans maire lisible | 20 |
| Page inaccessible depuis le poste | 34 |

**Pages sans maire lisible :**
- **Nom absent du HTML** (chargé en JavaScript, ou page qui n'est pas celle du maire) : Friedrichshafen, Leinfelden-Echterdingen, Neckarsulm, Öhringen, Sindelfingen, Fürstenfeldbruck, Solingen, Idar-Oberstein, Aue-Bad Schlema, Naumburg, Nordhausen (la story donne la page d'accueil).
- **Nom de famille seul** : Bingen, Niesky, Torgau.
- **Page générale** (Stadtvorstand, élection, Ansprechpartner) : Mainz, Speyer, Homburg, Reichenbach im Vogtland.
- **Site partisan, non officiel** : Greifswald (la story donne le site des Verts).
- **Faux positif sur le prénom** : Wangen im Allgäu (« Lang » dans « Langlaufloipen »).

**Pages inaccessibles :**
- surtout des délais de connexion depuis le poste (à revoir depuis le serveur) ;
- des 403 : Bietigheim-Bissingen, Schwäbisch Gmünd, Ulm, Fürth, Frankfurt, Wuppertal ;
- des 404, l'adresse de la story étant périmée : Germering, Schwerin ;
- quelques 5xx.

## Tests

Chaque plugin a son propre test, `DePepOb<Land>ParserTest`. Il lit 1 à 4 pages officielles archivées (`src/test/resources/pages`, avec `rules.json` = paramètre `rules`) et vérifie :
- le maire, la position, la classe, le level et le pays ;
- la preuve (source et sha256) ;
- une page cassée notée SOURCE_BROKEN ;
- le choix du maire (anciens maires, mots non-noms, « Nom Prénom »).

Le test réseau se lance avec `-Dlive=true`.

Le banc `RulesCoverageCheck` (plugin bw uniquement, hors build normal, `-Dcoverage=<dossier>`) mesure les règles sur un jeu de pages téléchargées.

## Points ouverts

- Redémarrer le back pour appliquer les changeSets 170 à 189.
- L'ancien parser `de-pep-local-executives` utilise un repli Wikidata, interdit par la story : à désactiver ou à garder à part.
- Pages 404 et pages sans maire : trouver la bonne page officielle de la ville, puis corriger par un nouveau changeSet. Ne jamais modifier les changeSets 176 à 189 une fois appliqués.
