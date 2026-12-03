# fr_pep_cdc – Caisse des Dépôts (France, FR-g)

## Ce que fait ce parser

Il produit les membres des organes de la **Caisse des Dépôts** :
- les **16 membres de la Commission de surveillance**, dont son président ;
- le **directeur général** ;
- la **directrice générale déléguée**.

La Caisse des Dépôts n'a aucun dirigeant inscrit au registre des entreprises (SIREN 180020026). C'est pourquoi `fr_pep_state_enterprises` ne la couvre pas.

Story 20 (dirigeants des entreprises publiques), Classe E, Level 2. Mesure du 03/12/2026 : 18 personnes.

## Sources

| Paramètre | Page officielle | Contenu lu |
|---|---|---|
| `commissionUrl` | `https://www.caissedesdepots.fr/nous-connaitre/notre-fonctionnement/la-commission-de-surveillance` | président et membres : un lien par personne, suivi de sa qualité (« Députée de … », « Représentante du personnel … ») |
| `executiveUrl` | `https://www.caissedesdepots.fr/nous-connaitre/notre-fonctionnement/le-comite-executif` | directeur général et directeurs généraux délégués. Les autres membres du comité exécutif ne sont pas repris : directeurs, directeurs généraux adjoints, dirigeants de filiales. |

Autres paramètres :
- `delayMs` : 2000 ms entre les deux pages ;
- `userAgent` : facultatif.

Le téléchargement est direct, sans aucun contournement d'un contrôle anti-robot.

## Ce qui est produit (FtM)

| Entité | Contenu |
|---|---|
| `Person` | nom, prénom, nom de famille, pays `fr`, fonctions, topic `role.pep`, et des notes (voir ci-dessous) |
| `Company` | Caisse des Dépôts, SIREN, topic `gov.soe` |
| `Position` / `Occupancy` / `Directorship` | une par fonction ; la qualité lue sur la page est reprise dans `Occupancy.description` |

Notes écrites sur chaque personne :

| Note | Valeur |
|---|---|
| `pep_class` | E |
| `pep_level` | 2 |
| `category` | `membre du conseil` ou `dirigeant` |
| `employee_director` | `true` pour les représentants du personnel |
| `state_representative` | `true` pour le représentant du directeur général du Trésor |
| `state_appointed` | présente seulement pour une personnalité qualifiée nommée par l'État |
| `source` | une ligne `source: <url> ; extracted_at: <instant> ; sha256: <empreinte>` |

## Erreurs

- **Une page en erreur ou sans personne lisible** est notée `SOURCE_BROKEN` dans le message, et l'autre page est lue.
- **Aucune personne lue** : l'exécution échoue et la publication précédente est gardée.

## Tests

`FrPepCdcParserTest` s'appuie sur les deux pages officielles archivées le 03/12/2026. Il vérifie :
- les 18 personnes ;
- le président, le directeur général et la directrice générale déléguée ;
- l'exclusion des autres membres du comité exécutif ;
- les indicateurs ;
- la preuve SHA-256 ;
- le cas d'une page en erreur.

Le test réseau se lance avec `-Dlive=true`.
