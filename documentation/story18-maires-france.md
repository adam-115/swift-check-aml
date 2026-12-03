# Story 18 – Maires des communes françaises de 50 000 habitants ou plus

État au 03/12/2026. Rien n'est commité.

## Choix

Pas de nouveau parser. Le parser existant `fr-pep-local-executives` (dataset `fr_pep_local_executives`) produit déjà les maires des communes de 50 000 habitants ou plus. Ses sources sont officielles : le Répertoire national des élus (RNE) et les populations municipales Insee. La story y ajoute trois éléments, pour les maires seulement :

| Ajout | Détail |
|---|---|
| Libellé | « Maire de Lyon (Rhône) », « Maire d'Annecy (Haute-Savoie) », « Maire du Havre (Seine-Maritime) ». Les noms du RNE sont remis à la française : « Bouches-Du-Rhône » → « Bouches-du-Rhône », « Aix-En-Provence » → « Aix-en-Provence ». |
| Classe / Level | notes `pep_class: B` et `pep_level: 2` (100 000 habitants ou plus) ou `pep_level: 3` (50 000 à 100 000). |
| Nuance | note `nuance: LDVG (Liste divers gauche) – municipales 2026, nuance de la liste`. Elle vient des fichiers « candidats élus » T1 et T2 du ministère de l'Intérieur (data.gouv.fr) et utilise la grille officielle des 25 nuances. Le rapprochement avec le RNE se fait sur le nom, le prénom, la date de naissance et le code commune. |

Le même plugin produit aussi `fr_pep_local_executives_all`, sans seuil de population. Les deux paramètres de nuance n'y sont pas ajoutés, et les petites communes n'ont ni Classe ni Level.

## Configuration

ChangeSet `190-fr-pep-local-executives-nuance.xml` : ajoute `nuanceRound1Url` et `nuanceRound2Url` (adresses stables data.gouv.fr) aux paramètres de `fr_pep_local_executives`. Les fichiers sont téléchargés par le cron, comme les six autres. Sans ces paramètres, aucune nuance n'est écrite.

## Mesure sur les données réelles (03/12/2026)

- **Maires :** 134 :
  - 42 de Level 2 ;
  - 92 de Level 3.
- **Nuance trouvée :** 133 maires :
  - LDVD 38, LUG 31, LDVG 16, LDVC 13 ;
  - LLR 8, LUD 8 ;
  - LFI 4, LUC 4, LUXD 4 ;
  - LDIV 2, LRN 2, LSOC 2 ;
  - LUDI 1.
- **Sans nuance :** Annecy (Antoine Armand). Les deux fichiers officiels ne donnent pas la même date de naissance : 10/09/1991 dans le RNE, 19/09/1991 chez les candidats élus. Le rapprochement reste strict.

## Hors périmètre (story = parsers seulement)

- **Pages des partis :** génériques ou fausses.
- **« Listes » des préfectures :** ce sont des communiqués.
- **service-public.fr :** chargé en JavaScript.
- **Sites marqués HORS-PEP :** 399.
- **Pages des mairies :** confirmation seulement.
- **Règles du socle :**
  - validation par deux sources ;
  - revue manuelle ;
  - COOLING / PEP_ADDED ;
  - appartenance à un parti.
- **Les Abymes :** pas de maire dans le RNE.

## Tests

`FrPepLocalExecutivesParserTest` (7 tests) s'appuie sur des extraits réels du RNE et des candidats élus. Les maires utilisés sont ceux de Lyon, Le Havre, Annecy, Cholet et L'Abergement-Clémenciat. Les tests couvrent :
- le libellé et le Level ;
- la nuance, et son absence pour Annecy ;
- l'absence de nuance sans paramètre ;
- les noms de lieux.

## Points ouverts

- Redémarrer le back pour appliquer les changeSets 170 à 190.
