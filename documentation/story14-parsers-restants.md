# Story 14 – Parsers restants à implémenter

Date : 02/12/2026. Ce document décrit, une story par parser, ce qui reste de la Story 14 (Conseil de l'Europe et
organisations internationales). Il sert à l'implémentation manuelle ou par un autre outil.

Déjà livré (changeSet `169-register-int-pep-story14.xml`) : `int-pep-coe`, `int-pep-ceb`, 23 parsers d'organisations
internationales (`int-pep-aiib` … `int-pep-otif`) et l'extension de `int-pep-esm`. L'OTAN est couverte par `int-pep-nato`.

---

## 0. Conventions communes (à respecter pour chaque story)

### 0.1 Plugin

- Un plugin PF4J **autonome** par organisation (domaine et sous-domaines) :
  `swiftcheck-aml-plugins/pep/international/swiftcheck-aml-int-pep-<id>`, module déclaré dans le `pom.xml` racine.
- Aucun module commun : copier la base depuis `swiftcheck-aml-int-pep-coe/src/main/java/.../intpep/coe/`
  (`IntlPepParser`, `Member`, `Names`, `Page`, `PageSpec`, `Text`, `Rules`) en changeant le paquet.
- jsoup et PDFBox sont embarqués par `maven-shade-plugin` (copier le `pom.xml` d'un plugin existant, par exemple
  `swiftcheck-aml-int-pep-otif/pom.xml`).
- Classe du parser : `IntPep<Id>Parser extends IntlPepParser`, annotée `@Extension`. Elle définit `idPrefix()`
  (`int-pep-<id>`), `organization()` (nom officiel en anglais) et `extract(Page)`. Le plus simple est
  `return Rules.apply(page);`, avec les règles décrites dans le paramètre `pages`.

### 0.2 Paramètre `pages` (configuration en base)

Tableau JSON, une entrée par lien de la spec :

```json
{"url": "https://…", "organ": "Board of Directors", "class": "D", "level": 2, "hub": false,
 "rules": [{"pattern": "^{NAME}\\n(?<role>President)$", "level": 1}]}
```

- `class` : lettre de la Classe PEP de la spec (H, D, E, J, B, G, HORS-PEP).
- `level` : Level 1 à 4 de la spec, pour toute la page (une règle peut le remplacer).
- `hub: true` : page suivie, sans extraction (présentation, liste d'États).
- `render: true` : page écrite par JavaScript, lue par le service navigateur.
- `rules` : expressions appliquées au texte de la page, une ligne par paragraphe ou par cellule. Les marqueurs
  disponibles sont `{NAME}`, `{ROLE}`, `{COUNTRY}`, `{START}`, `{END}` et `{DATE}`, et les options `from`, `until`,
  `ended` et `lastFirst` (voir la javadoc de `Rules.java`).
- `delayMs` : 2000 (2 secondes entre deux requêtes).

### 0.3 Sortie au format yente (FollowTheMoney, NDJSON)

Pour chaque personne :

- **`Person`** : `name` (sans titre), `title` (Dr., Prof., Ambassador, Judge…), `firstName`, `lastName` (le nom en
  majuscules est gardé comme nom de famille), `country` (ISO-2), `position` (libellé de chaque fonction),
  `sourceUrl`, `topics = role.pep`, et les notes :
  - `pep_class: <lettre>`
  - `pep_level: <1-4>` (le plus élevé de ses fonctions)
  - `source: <url> ; extracted_at: <instant UTC> ; sha256: <empreinte du contenu brut>` (une par page)
- **`Position`** : `name` (fonction – organe), `organization`, `topics = gov.igo`.
- **`Occupancy`** : `holder`, `post`, `status` (`current`, ou `ended` pour un ancien titulaire), `startDate`,
  `endDate`, `description` (institution, pays).

Une personne lue sur plusieurs pages donne une seule fiche, avec une fonction par organe.

### 0.4 Erreurs

- Une page en erreur 4xx/5xx, illisible ou sans personne est notée `SOURCE_BROKEN <url> : <raison>` dans le message
  d'exécution, **sans arrêter les autres pages**.
- Si aucune personne n'est lue sur l'ensemble des pages, l'exécution échoue et la publication précédente est gardée.
- **Ne jamais contourner une protection anti-robot** (Cloudflare, défi JavaScript, captcha) : la page reste en
  SOURCE_BROKEN.

### 0.5 Tests et enregistrement

- Archiver les pages réelles dans `src/test/resources/pages` (`page-01.html`, … dans l'ordre des adresses de
  `pages.json`), sans scripts ni styles.
- Tests : chaque personne a sa classe, son level et sa preuve de source, sans titre dans le nom ; une page en erreur
  n'arrête pas les autres ; un test en ligne (`-Dlive=true`) ; et quelques personnes attendues avec leur fonction.
- Enregistrement dans un **nouveau** changeSet Liquibase (170 et suivants), jamais en modifiant le 169 une fois
  appliqué : une insertion dans `parser` (`dataset_name = int_pep_<id>`, `plugin_id = int-pep-<id>`,
  `data_source_type = PLUGIN_MANAGED`, `parser_kind = WEB_PAGE`, `refresh_hours = 168`,
  `retention_months = 12`).
- Déploiement : copier le jar dans `D:/test parser 2/plugins` **et** dans `D:/test-parser/jar parser plugins`, puis
  redémarrer le back.

---

## Story 14.A – APCE, Assemblée parlementaire du Conseil de l'Europe

| | |
|---|---|
| Plugin | à ajouter à `int-pep-coe` (même domaine `coe.int`), par une nouvelle classe `PacePages` et de nouvelles pages dans `pages` |
| Liens | 20 `https://pace.coe.int/fr/pages/president` (Présidente, Classe B, Level 1) ; 21 `https://pace.coe.int/fr/pages/vice-presidents` (19 vice-présidents, B, 2) ; 22 `https://pace.coe.int/en/pages/secretariat` (Secrétaire Générale, H, 1) |
| Personnes attendues | Présidente Petra Bayr (Autriche) ; 19 vice-présidents (nom, pays, groupe politique) ; Secrétaire Générale de l'Assemblée (Despina Chatzivassiliou, déjà lue dans l'organigramme par `int-pep-coe`) |
| Accès constaté | HTTP 403 avec défi Cloudflare (« Just a moment… »), y compris dans un navigateur |

**À faire :**
1. Trouver une source lisible sans contournement : un export ouvert de l'APCE, un fichier fourni par le métier (le
   « CSV du Bureau, Story 12 » cité par la spec n'existe pas dans le dépôt), ou un accès autorisé.
2. Si la source est un fichier (CSV), le lire depuis le dossier brut du parser (`inputFile`) : une ligne par membre
   du Bureau, avec nom, prénom, fonction, pays et groupe politique.
3. Fonctions : `President of the Parliamentary Assembly` (Level 1), `Vice-President of the Parliamentary Assembly`
   (Level 2), `Secretary General of the Parliamentary Assembly` (Level 1). Pays au format ISO-2.

**Critères d'acceptation :** la Présidente et les 19 vice-présidents sont publiés avec leur pays. Sans source, les 3
liens restent en SOURCE_BROKEN sans faire échouer `int-pep-coe`.

**Recherche du 03/12/2026 :** source officielle trouvée, l'« Assembly List / Annuaire de l'Assemblée » (PDF, adresse
stable `https://rm.coe.int/assembly-list-2023-first-part-session-annuaire-de-l-assemblee-2023-pre/1680aa17e6`, édition
« 2026 – Fourth part-session » : Présidente, vice-présidents avec pays et groupe). Accès direct refusé (403, même
filtre que pace.coe.int). Les pages de www.coe.int ne citent que la Présidente, dans des actualités.

**Clôturée le 03/12/2026 « hors périmètre (source protégée) ».** Les parsers tournent seuls par le cron de minuit :
aucun fichier n'est téléchargé ni déposé à la main. À rouvrir si une source officielle devient lisible en accès direct.

---

## Story 14.B – ADB, Banque asiatique de développement

| | |
|---|---|
| Plugin | `int-pep-adb` (`adb.org`) |
| Organisation | `Asian Development Bank (ADB)` |
| Liens | 65 `https://www.adb.org/who-we-are/management/masato-kanda` (Président, D, 1) ; 66 `https://www.adb.org/who-we-are/organization` (vice-présidents et direction, D, 2) ; 67 `https://www.adb.org/who-we-are/organization/board-directors` (Conseil d'administration, D, 2) ; 68 `https://www.adb.org/who-we-are/organization/administrative-tribunal` (Tribunal administratif, 5 juges, J, 2) |
| Personnes attendues | Président Masato Kanda ; vice-présidents ; administrateurs (Directors) et suppléants (Alternate Directors) avec leur circonscription ; 5 juges du Tribunal (Président Raul Pangalangan) |
| Accès constaté | HTTP 403 sur les 4 pages depuis le poste de développement (protection du site) |

**À faire :**
1. Tester l'accès depuis le serveur (VPS) avec le client HTTP du parser. Si le site répond, archiver les 4 pages
   et écrire les règles.
2. Si le site refuse aussi le serveur : chercher une publication ouverte de l'ADB (rapport annuel, liste des
   administrateurs en PDF). Sinon, laisser les liens en SOURCE_BROKEN.
3. Le Président a le Level 1 ; tout le reste a le Level 2. Les juges du Tribunal sont en Classe J.

**Critères d'acceptation :** au moins le Président, les vice-présidents, les administrateurs et les 5 juges, avec
leur fonction et leur pays quand il est publié.

**Mise à jour du 03/12/2026 :** adb.org est derrière un défi Cloudflare sur toutes les pages, `robots.txt` compris.
Spécification détaillée pour le développeur, avec le test d'accès préalable et le mode « pages enregistrées » :
[story14-spec-adb-fmi.md](story14-spec-adb-fmi.md).

---

## Story 14.C – OEA, Organisation des États américains

| | |
|---|---|
| Plugin | `int-pep-oas` (`oas.org`) |
| Organisation | `Organization of American States (OAS)` |
| Liens | 81 `https://www.oas.org/en/about/secretary_general.asp` (Secrétaire général, H, 1) ; 82 `https://www.oas.org/en/about/auth_officials.asp` (SG et SG adjointe, H, 2) ; 83 `https://www.oas.org/ext/en/main/oas/our-structure/agencies-and-entities/tribad/` (Tribunal administratif TRIBAD, J, 2) |
| Personnes attendues | Secrétaire général Albert Ramdin ; Secrétaire générale adjointe ; juges du TRIBAD |
| Accès constaté | HTTP 403, défi Cloudflare (marqué « BLOQUE » dans la spec) |

**À faire :**
1. Ne pas contourner Cloudflare. Chercher une source ouverte : communiqués officiels, page de l'OEA sur un autre
   domaine non protégé, ou rapport annuel en PDF.
2. Si aucune source n'est lisible, ne pas créer le plugin : il échouerait à chaque exécution.

**Critères d'acceptation :** le SG, la SG adjointe et les juges du TRIBAD publiés à partir d'une source lisible.
Sinon, la story est clôturée « hors périmètre (source protégée) ».

**Recherche du 03/12/2026 :** le rapport annuel de l'OEA (`http://scm.oas.org/pdfs/2026/CP-doc6216EV2.pdf`) décrit le
TRIBAD, mais scm.oas.org est derrière le même filtre (redirection vers `wearesorry.htm`). Les communiqués sont sur
oas.org. Aucune source officielle lisible en accès direct.

**Clôturée le 03/12/2026 « hors périmètre (source protégée) ».** Les parsers tournent seuls par le cron de minuit :
aucun fichier n'est téléchargé ni déposé à la main. À rouvrir si une source officielle devient lisible en accès direct.

---

## Story 14.D – Mercosur, Tribunal administratif-laboral (TAL)

| | |
|---|---|
| Plugin | `int-pep-mercosur` (`tprmercosur.org`) |
| Organisation | `Mercosur – Administrative Labour Tribunal (TAL)` |
| Lien | 86 `https://www.tprmercosur.org/es/tal.htm` (J, 2) |
| Personnes attendues | Un membre titulaire et un suppléant par État partie (Argentine, Brésil, Paraguay, Uruguay, Bolivie), désignés pour 2 ans |
| Constat | La page est lisible, mais elle ne cite aucun nom. Les membres sont désignés par des résolutions du Groupe du marché commun liées depuis la page : GMC/RES N°51/10, 31/15, 32/15, 31/16, 58/18, 27/21, 01/26, 37/26 |

**À faire :**
1. Garder la page 86 comme hub.
2. Ajouter comme pages les résolutions de désignation les plus récentes, en PDF ou HTML, au moins GMC/RES 01/26
   (Brésil et Paraguay), 37/26 (Argentine) et la dernière pour l'Uruguay. Les adresses sont les liens de la page.
3. Lire dans chaque résolution le nom, la qualité (titulaire ou suppléant) et l'État. La résolution la plus récente
   pour un État remplace les précédentes ; les membres remplacés peuvent être écrits comme fonctions terminées, à
   la date de la nouvelle résolution.
4. Fonctions : `Member of the Administrative Labour Tribunal` / `Alternate member of the Administrative Labour
   Tribunal`.

**Critères d'acceptation :** un titulaire et un suppléant par État, avec la résolution source dans la note `source:`.

**Réalisé le 03/12/2026 (lecture des PDF texte seulement, décision du 03/12) :** plugin `int-pep-mercosur`, changeSet
`170-register-int-pep-mercosur.xml`. Les résolutions 51/10 et 31/15 (couche texte) donnent 14 personnes, empilées
(4 mandats terminés au 15/07/2015). Les résolutions 31/16, 58/18, 27/21, 01/26 et 37/26 sont des **scans sans couche
texte** : elles sont signalées `SOURCE_BROKEN … OCR requis` à chaque exécution. La composition publiée est donc celle de
2015 : par exemple, le titulaire argentin publié est Leopoldo Sahores, alors que la Rés. 37/26 (scan) l'a remplacé par
Flavio Chomnalez. normas.mercosur.int est derrière Cloudflare (403). Pour une composition à jour, il faudrait un OCR
(Tesseract) ; le lecteur gère déjà la forme « al señor X (País) como miembro titular » des résolutions récentes.

---

## Story 14.E – CARICOM, Tribunal administratif (CCAT)

| | |
|---|---|
| Plugin | `int-pep-caricom` (`caricom.org`) |
| Organisation | `CARICOM Administrative Tribunal (CCAT)` |
| Lien | 87 `https://ccat.caricom.org/` (J, 2) |
| Personnes attendues | Président et juges du CCAT, greffier |
| Constat | La page d'accueil est lisible (9 lignes de texte) mais ne cite aucun nom |

**À faire :**
1. Garder l'accueil comme hub et parcourir le site `ccat.caricom.org` pour trouver une page « Judges » /
   « Composition » ou un communiqué de nomination.
2. Écrire les règles sur cette page. Exemple de forme à confirmer : `^{NAME}\n(?<role>President|Judge)$`.
3. À défaut, chercher les nominations publiées sur `caricom.org` (communiqués du Secrétariat).

**Critères d'acceptation :** le Président et les juges du CCAT publiés. Sinon, la story est clôturée « aucune source
nominative publique ».

**Réalisé le 03/12/2026 :** plugin `int-pep-caricom`, changeSet `172-register-int-pep-caricom.xml` (le numéro 171 est
pris par `171-de-landtage-api-endpoint.xml`). Le site (WordPress) n'a pas de page de composition : l'accueil et
« About us » sont des hubs, et 6 personnes sont lues par règles dans trois communiqués :
- lancement de février 2020 : les cinq premiers juges (Cheltenham, Shoman, James, Penn, Ferdinand), mandat de quatre
  ans (2020-02-17 – 2024-02-17, terminé) ;
- présidence : Patterson Cheltenham (2020-04-20 – 2022-04-20) et Lisa M. Shoman (2022-04-20 – 2024-04-20) ;
- webinaire d'avril 2026 : juges en fonction Westmin James et Dancia Penn, greffier Noel Inniss.

Les durées écrites en toutes lettres (« four-year term », « for two years ») sont portées par des dates fixes de règle
(`start` / `end`, ajoutées à la copie locale de `Rules`). Limites : seuls 2 des 5 juges actuels sont connus, le
président en exercice depuis 2024 n'est pas publié, et les pays ne sont donnés que pour Shoman (Belize) et Cheltenham
(Barbade).

---

## Story 14.F – SatCen, Centre satellitaire de l'Union européenne

| | |
|---|---|
| Plugin | `int-pep-satcen` (`satcen.europa.eu`) |
| Organisation | `European Union Satellite Centre (SatCen)` |
| Lien | 90 `https://www.satcen.europa.eu/` (Directeur, H, 2 ; marqué « A VERIFIER ») |
| Personnes attendues | Directeur du Centre (et, si publiés, directeur adjoint et président du Conseil d'administration) |
| Constat | La page renvoie 1,8 Ko de HTML : le contenu est écrit par JavaScript |

**À faire :**
1. Déclarer la page avec `render: true`, pour qu'elle soit lue par le service navigateur (rendu JavaScript, ce n'est
   pas un contournement).
2. Repérer dans le rendu la rubrique « About us / Director » ou la page dédiée, et l'ajouter au paramètre `pages`.
3. Règle de forme à confirmer : `^{NAME}\n(?<role>Director)$`.

**Critères d'acceptation :** le Directeur est publié avec sa date de prise de fonction quand elle est indiquée.

**Réalisée le 03/12/2026** : plugin `int-pep-satcen`, changeSet `174-register-int-pep-satcen.xml`. Le rendu
navigateur n'a pas été nécessaire : le site lit ses articles sur sa propre API JSON publique
(`/api/ArticlePerma/director` et `/api/ArticlePerma/deputy_director`), dont le champ `text` contient le HTML.
Résultat : Louis Tillier, Directeur (H, Level 2, depuis le 2024-06-01) ; Jorge Farré Basurte, Directeur adjoint
(H, Level 3, depuis le 2024-10-01). Les pages des divisions ne nomment personne ; le Conseil d'administration est
présidé par le Haut représentant de l'UE, hors SatCen.

---

## Story 14.G – FMI, Fonds monétaire international

| | |
|---|---|
| Plugin | `int-pep-imf` (`imf.org`) |
| Organisation | `International Monetary Fund (IMF)` |
| Liens | 121 `https://www.imf.org/en/about/senior-officials` (Directrice générale et hauts responsables, D, 1) ; 122 `https://www.imf.org/en/about/executive-board/eds-voting-power` (administrateurs, D, 2) ; 123 `https://www.imf.org/en/about/imfat-index/imfat-members` (Tribunal administratif, J, 2) ; 124 `https://www.imf.org/en/about/senior-officials/managing-directors` (anciens directeurs généraux, D, 1, fonctions terminées) |
| Personnes attendues | Directrice générale, première directrice générale adjointe, directeurs généraux adjoints ; 25 administrateurs et leurs suppléants avec la circonscription ; juges du Tribunal ; anciens directeurs généraux avec leurs dates |
| Accès constaté | HTTP 403 (réponse de 400 octets) sur les 4 pages depuis le poste de développement |
| Existant | Le parser FR « organisations internationales » lit sur la page 121 le seul directeur des bureaux européens |

**À faire :**
1. Tester l'accès depuis le serveur. Si le site répond, archiver les 4 pages et écrire les règles.
2. Anciens directeurs généraux (124) : règle `ended: true` avec `{START}` et `{END}`.
3. Administrateurs (122) : tableau « Executive Director / Alternate / Casting votes of » : une personne par nom,
   avec la circonscription en description.
4. Si le site reste fermé : utiliser les publications ouvertes du FMI (liste des administrateurs en PDF, rapport
   annuel).

**Critères d'acceptation :** la Directrice générale (Level 1), ses adjoints, les administrateurs, les juges et les
anciens directeurs généraux avec leurs dates.

**Mise à jour du 03/12/2026 :** imf.org est derrière Akamai Bot Manager (« Access Denied ») sur toutes les pages,
`robots.txt` compris. Spécification détaillée pour le développeur : [story14-spec-adb-fmi.md](story14-spec-adb-fmi.md).

---

## Story 14.H – CCNR, Commission centrale pour la navigation du Rhin

| | |
|---|---|
| Plugin | `int-pep-ccnr` (`ccr-zkr.org`) |
| Organisation | `Central Commission for the Navigation of the Rhine (CCNR)` |
| Lien | 147 `https://www.ccr-zkr.org/` (H, 4) |
| Personnes attendues | Secrétaire général, secrétaire générale adjointe, ingénieur en chef ; président de la Commission (présidence tournante entre États membres) |
| Constat | L'accueil est lisible mais ne nomme personne. Le parser FR « organisations internationales » fait le même constat (« le secrétariat n'est pas nommé dans les pages lues ») |

**À faire :**
1. Garder l'accueil comme hub. Chercher les pages « Organisation / Secrétariat » et « Présidence » du site, en
   français ou en allemand.
2. Écrire les règles sur ces pages. Le Level est 4 dans la spec (organisation rattachée au Tribunal du CoE).

**Critères d'acceptation :** le Secrétaire général et le président de la Commission publiés. Sinon, la story est
clôturée « aucune source nominative ».

**Réalisé le 03/12/2026 :** plugin `int-pep-ccnr`, changeSet `173-register-int-pep-ccnr.xml`. 14 personnes lues par
règles :
- page `/chambre-des-appels` : président Wolfgang Ball, vice-président Jean-Marie Woehrling, 3 juges, 5 juges
  suppléants et la greffière Bente Braat (Classe J, Level 2) ;
- PDF « Composition du Secrétariat » (21/05/2026, lié depuis `/secretariat`) : Secrétaire générale Hester Duursema
  (Level 1), Secrétaire général adjoint Jörg Rusche et Ingénieur en chef Raphaël Wisselmann (Level 2). Les
  administrateurs et chargés de mission ne sont pas lus.

Limites : le président de la réunion plénière (présidence tournante, actuellement suisse) n'est nommé sur aucune page ;
l'adresse du PDF contient son mois de publication (`2026-05`) : une nouvelle version donnera SOURCE_BROKEN jusqu'à la
mise à jour du paramètre `pages`.

---

## Compléments sur des parsers déjà livrés

### 14.I – ESA, Directeur général (`int-pep-esa`)

- Lien 137 `https://www.esa.int/about-us/who-we-are/leadership-and-people/esa-leadership` : **HTTP 404**, l'adresse
  de la spec est périmée.
- À faire : trouver la nouvelle page de la direction de l'ESA (Directeur général et directeurs), remplacer l'adresse
  dans le paramètre `pages` par un nouveau changeSet, et ajouter la règle
  `^{NAME}\n(?<role>Director General|ESA Director General)$` (Level 1), plus une règle pour les directeurs (Level 2).
- Critère : le Directeur général est publié et le lien n'est plus en SOURCE_BROKEN.
- **Réalisée le 03/12/2026** : la liste « ESA leadership » est sur la page parente
  `https://www.esa.int/about-us/who-we-are/leadership-and-people`. Règles : Directeur général (Level 1) et
  `Director of …` (Level 2). ChangeSet `175-int-pep-esa-leadership-page.xml` (mise à jour ; le 169 est inchangé).
  Résultat : Josef Aschbacher et 10 directeurs, plus les 8 personnes du Tribunal, soit 19 personnes.

### 14.J – OCDE, page du Secrétaire général (`int-pep-oecd`)

- Lien 131 : 403 en accès direct depuis le poste. La page est actuellement suivie comme hub. Mathias Cormann est lu
  sur la liste des secrétaires généraux (lien 132).
- À faire (facultatif) : si le serveur lit la page, remplacer `hub: true` par une règle sur le nom et la fonction.

### 14.K – Pages suivies sans noms dans les parsers livrés

Pages à recontrôler si leur contenu change. Si une page se met à nommer des personnes, il suffit d'y ajouter une
règle :

- Union africaine : `au.int/en/commission` (les commissaires sont sur des sous-pages par portefeuille) et
  `au.int/en/tribunal`.
- SADC : `sadc.int/directorates-and-units`.
- BERD : page du Tribunal administratif (contenu écrit par JavaScript : essayer `render: true`).
- EUMETSAT : page de la direction (organigramme en image).
- Conseil de l'Europe : directions de la DG I, présidence monténégrine.
