# Story 20 – Dirigeants des entreprises publiques françaises

État au 03/12/2026. Rien n'est commité.

## Décision : version minimale

La story donne 179 liens pour 48 entreprises. On ne fait pas un parser par entreprise, car le registre couvre déjà l'essentiel. La mesure du 03/12/2026 compare le registre (API Recherche d'entreprises) et les pages gouvernance téléchargées.

**Couverture déjà en place :**

| Entreprises | Source | Couverture |
|---|---|---|
| 43 sur 48, dont les 5 sites protégés (Air France-KLM, Safran, SNCF, Orange, Bpifrance) | registre, via `fr_pep_state_enterprises` | Quand la page liste tout le conseil, elle cite 85 à 100 % des noms du registre : EDF 17/18, Naval Group 17/18, Renault 15/16, LFB 11/11, TechnicAtome 10/10. Les écarts plus grands viennent des pages qui ne nomment que la direction : le registre est alors plus complet. |
| Grands ports maritimes (Marseille, Dunkerque, Martinique), absents du registre | Journal officiel, via `fr_pep_jorf` | nominations du directoire et du conseil de surveillance |

**Trous comblés :**

| Entreprise | Raison | Parser | ChangeSet |
|---|---|---|---|
| Caisse des Dépôts | 0 dirigeant au registre | `fr-pep-cdc` (Commission de surveillance, directeur général, directrice générale déléguée : 18 personnes) | 191 |
| KNDS N.V. | société de droit néerlandais, sans SIREN | `fr-pep-knds` (conseil d'administration : 10 personnes) | 192 |

`fr_pep_state_enterprises` écrit en plus les notes `pep_class: E` et `pep_level: 2` sur chaque dirigeant. Il n'y a pas de changeSet pour cela : c'est un changement de code seulement.

**Choix de l'utilisateur :**
- Airbus SE est écartée : l'État n'en détient qu'environ 11 %.
- CFL est probablement déjà couverte par `lu-pep-state-enterprises`, ce qui reste à vérifier.

## Hors périmètre (story = parsers seulement)

- **Les 41 autres pages gouvernance :** elles n'apportent surtout que des indicateurs (`employee_director`, représentant de l'État) et un délai de mise à jour plus court que le registre. Ce sont des règles de vigilance, qui relèvent du socle.
- **Les sites d'accueil**, classés HORS-PEP.
- **La page de l'APE et le décret 2004-963** : déjà dans `fr_pep_state_enterprises`, et Légifrance est protégé par Cloudflare.
- **Semmaris** : le lien de la story mène à l'annuaire de Rungis, pas à une page gouvernance.
- **Les arrêtés Légifrance de Chantiers de l'Atlantique** : l'entreprise a 10 dirigeants au registre.
- **Les règles du socle :**
  - statuts CONFIRME / REVUE ;
  - écart entre page et registre ;
  - COOLING et PEP_ADDED ;
  - `pep_other_function` entre datasets ;
  - fréquence hebdomadaire autour des assemblées générales.
- **Le « service de recherche autorisé »** pour les sites protégés : c'est un contournement.

## Points ouverts

- Redémarrer le back pour appliquer les changeSets 170 à 192.
- Recharger les plugins `fr-pep-cdc`, `fr-pep-knds` et `fr-pep-state-enterprises`.
