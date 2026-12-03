# fr_pep_knds – KNDS N.V. (France, FR-g)

## Ce que fait ce parser

Il produit les **membres du conseil d'administration** (Board of Directors) de **KNDS N.V.**, dont :
- le président (Chairman) ;
- le directeur général (CEO).

KNDS N.V. est une société de droit néerlandais, détenue à 50 % par l'État français et inscrite au portefeuille de l'APE. Elle n'a pas de SIREN : c'est pourquoi `fr_pep_state_enterprises` ne la couvre pas.

Story 20 (dirigeants des entreprises publiques), Classe E, Level 2. Mesure du 03/12/2026 : 10 personnes.

## Source

| Paramètre | Page officielle | Contenu lu |
|---|---|---|
| `boardUrl` | `https://knds.com/en/about-us/governance/structure` | section `sections.board-of-directors` : une carte par membre, avec le nom en titre et la fonction s'il y en a une |

Le comité exécutif de la même page n'est pas repris, car ce n'est pas un organe d'administration ou de direction. Le directeur général, seul membre commun aux deux organes, est repris au titre du conseil.

Le téléchargement est direct, sans aucun contournement d'un contrôle anti-robot.

## Ce qui est produit (FtM)

| Entité | Contenu |
|---|---|
| `Person` | nom, titre (« Dr. ») séparé du nom, prénom, nom de famille, fonctions, topic `role.pep`, et des notes (voir ci-dessous) |
| `Company` | KNDS N.V., juridiction `nl`, topic `gov.soe` |
| `Position` / `Occupancy` / `Directorship` | une par fonction : « Président du conseil d'administration », « Membre du conseil d'administration », « Directeur général (CEO) » |

Notes écrites sur chaque personne :

| Note | Valeur |
|---|---|
| `pep_class` | E |
| `pep_level` | 2 |
| `category` | `membre du conseil`, plus `dirigeant` pour le directeur général |
| `source` | une ligne `source: <url> ; extracted_at: <instant> ; sha256: <empreinte>` |

La page ne dit ni qui représente l'État ni qui représente les salariés. Les notes `state_representative` et `employee_director` ne sont donc pas écrites.

## Erreurs

Une page en erreur, ou une page sans section du conseil lisible, fait échouer l'exécution. La publication précédente est alors gardée.

## Tests

`FrPepKndsParserTest` s'appuie sur la page officielle archivée le 03/12/2026. Il vérifie :
- les 10 membres ;
- le président et le directeur général ;
- l'exclusion du comité exécutif ;
- le titre séparé du nom ;
- la preuve SHA-256 ;
- les cas d'erreur.

Le test réseau se lance avec `-Dlive=true`.
