# Story 14 – Spécification des parsers ADB et FMI

Date : 03/12/2026. Destinataire : le développeur qui réalise les deux parsers.

Ce document décrit **deux parsers indépendants** :

- `int-pep-adb` : Banque asiatique de développement (domaine `adb.org`) ;
- `int-pep-imf` : Fonds monétaire international (domaine `imf.org`).

Ils suivent exactement le modèle des 23 parsers d'organisations internationales déjà livrés (par exemple
`int-pep-otif`, `int-pep-bis`, `int-pep-ccnr`). Il n'y a pas de nouveau composant à inventer : copier, configurer,
écrire des règles, tester.

---

## 1. À lire avant de commencer : l'accès aux sites

### 1.1 Constat au 03/12/2026

| Site | Protection | Réponse à un client HTTP (curl, Java) |
|---|---|---|
| adb.org | Cloudflare | `403`, en-tête `Cf-Mitigated: challenge`, page « Just a moment… » |
| imf.org | Akamai Bot Manager | `403`, `Server: AkamaiGHost`, page « Access Denied » |

Le blocage touche **toutes** les pages, même `robots.txt`. Il a été constaté depuis le poste de développement.
Depuis le VPS (centre de données OVH), il est probablement au moins aussi strict.

### 1.2 Règle absolue

**Ne jamais contourner une protection anti-robot.** Concrètement :

- pas de service navigateur (`crawler-stealth`, `StealthBrowserFetcher`), pas de navigateur sans tête ;
- pas de faux en-têtes ni d'imitation d'empreinte de navigateur, pas de rotation d'adresses IP ou de proxys ;
- pas de résolution de défi ni de captcha.

Une page protégée est notée `SOURCE_BROKEN` et c'est tout.

### 1.3 Étape 0 : test d'accès (go / no-go)

Avant d'écrire le code, tester depuis le **VPS**, avec un client HTTP simple :

```bash
curl -s -o /dev/null -w "%{http_code}\n" -A "Mozilla/5.0" https://www.adb.org/who-we-are/organization
curl -s -o /dev/null -w "%{http_code}\n" -A "Mozilla/5.0" https://www.imf.org/en/about/senior-officials
```

| Résultat | Décision |
|---|---|
| `200` avec du vrai contenu (des noms visibles dans le HTML) | **Mode A** : lecture en ligne (section 2.4) |
| `403`, défi ou « Access Denied » | **Mode B** : lecture de pages enregistrées par un opérateur (section 2.4) |

Le code est le même dans les deux modes. Seule la configuration change.

---

## 2. Partie commune aux deux parsers

### 2.1 Création du plugin

1. Copier le dossier `swiftcheck-aml-plugins/pep/international/swiftcheck-aml-int-pep-otif` vers
   `swiftcheck-aml-int-pep-adb` (puis vers `swiftcheck-aml-int-pep-imf`).
2. Renommer le paquet Java `...intpep.otif` en `...intpep.adb` (puis `...intpep.imf`) dans **tous** les fichiers
   (main et test).
3. Dans le `pom.xml` du plugin : remplacer `int-pep-otif` par `int-pep-adb` (ou `int-pep-imf`), artifactId compris.
4. Déclarer le module dans le `pom.xml` racine, à la suite des autres `int-pep-*`.
5. Renommer la classe du parser :

| Plugin | Classe | `idPrefix()` | `organization()` |
|---|---|---|---|
| ADB | `IntPepAdbParser` | `int-pep-adb` | `Asian Development Bank (ADB)` |
| FMI | `IntPepImfParser` | `int-pep-imf` | `International Monetary Fund (IMF)` |

La méthode `extract(Page page)` reste `return Rules.apply(page);`. Toute l'extraction est décrite dans le
paramètre `pages`.

**Interdit** : créer un module commun ou faire dépendre un plugin d'un autre. Chaque plugin a sa propre copie de la
base (`IntlPepParser`, `Member`, `Names`, `Page`, `PageSpec`, `Rules`, `Text`).

### 2.2 Modification obligatoire de la base copiée : retirer le repli « navigateur »

Dans la copie locale de `IntlPepParser.java`, la méthode `http(...)` appelle `StealthBrowserFetcher.downloadBytes`
quand le site répond par un défi ou une erreur. **Supprimer ce repli** dans les deux plugins :

- si la réponse est `200` et n'est pas un défi (`StealthBrowserFetcher.isChallenge(resp)` est faux) : renvoyer le
  contenu ;
- si c'est un défi : lever `IOException("protection anti-robot (" + serveur + ") : page non lue")` ;
- sinon : lever `IOException("HTTP " + code)`.

L'appel à `isChallenge` reste permis : il sert à **détecter** le défi, pas à le passer. La méthode `render(...)`
(service navigateur) ne doit pas être utilisée : aucune page n'a `render: true`.

Test attendu : une page dont la réponse simulée est un défi Cloudflare donne
`SOURCE_BROKEN <url> : protection anti-robot (cloudflare) : page non lue`.

### 2.3 Paramètre `pages`

Tableau JSON, une entrée par page. Champs utilisés :

| Champ | Rôle |
|---|---|
| `url` | adresse exacte de la page |
| `organ` | organe, en anglais (ajouté au libellé de la fonction : « Judge – Administrative Tribunal ») |
| `class` | Classe PEP de la spec (`D` pour les institutions financières, `J` pour les juges) |
| `level` | Level 1 à 4 de la page (une règle peut le changer pour certaines personnes) |
| `hub` | `true` pour une page suivie sans extraction |
| `rules` | expressions qui lisent les personnes (voir la javadoc de `Rules.java`) |

Rappel des règles : le texte de la page est découpé en lignes (un paragraphe, une cellule ou un titre par ligne).
Dans un motif, `{NAME}` est un nom de personne, `{ROLE}` une fonction, `{COUNTRY}` un pays, `{START}` / `{END}` des
dates. Options : `role` (fonction fixe), `level`, `from` / `until` (ne lire qu'une partie de la page), `ended: true`
(anciens titulaires), `lastFirst` (nom écrit « NOM Prénom »).

**Méthode conseillée** pour écrire les règles :
1. enregistrer la page réelle dans `src/test/resources/pages/page-NN.html` ;
2. afficher ses lignes avec `Text.lines(doc)` dans un test temporaire ;
3. écrire une règle par forme de bloc (par exemple « nom sur une ligne, fonction sur la suivante ») ;
4. lancer le test avec `-Dprint=true` et comparer avec la page.

### 2.4 Les deux modes d'accès

**Mode A, en ligne** (si l'étape 0 donne `200`) : rien de particulier. Le parser télécharge les pages avec 2 secondes
entre deux requêtes (`delayMs: "2000"`).

**Mode B, pages enregistrées** (si l'étape 0 donne `403`). La base sait déjà lire un dossier au lieu du réseau :

- un opérateur ouvre chaque page dans **son navigateur**, comme un lecteur ordinaire, et l'enregistre (« Enregistrer
  sous… », HTML) ;
- les fichiers sont nommés `page-01.html`, `page-02.html`… **dans l'ordre des adresses** du paramètre `pages` ;
- ils sont déposés dans le dossier donné au parser par le paramètre de contexte `inputFile` ;
- fréquence conseillée : mensuelle, et dès qu'un changement de dirigeant est annoncé.

Avant de choisir le mode B, faire valider par le métier que la réutilisation du contenu est permise par les
conditions d'utilisation des deux sites.

### 2.5 Format de sortie (yente, FollowTheMoney)

Produit par la base, sans code à écrire. Pour mémoire :

- **Person** : `name` (sans titre), `title` (Mr., Dr.…), `firstName`, `lastName`, `country` (ISO-2), `position`
  (une par fonction), `sourceUrl`, `topics = role.pep`, et les notes `pep_class: D`, `pep_level: 1`,
  `source: <url> ; extracted_at: <instant UTC> ; sha256: <empreinte>` ;
- **Position** : `name` (fonction – organe), `organization`, `topics = gov.igo` ;
- **Occupancy** : `holder`, `post`, `status` (`current`, ou `ended` pour un ancien titulaire), `startDate`,
  `endDate`, `description` (pays ou circonscription).

Une personne présente sur plusieurs pages donne **une seule fiche**, avec une fonction par page.

### 2.6 Erreurs

- Une page en erreur (403, 404, 500, défi, page vide, aucune personne lue) donne
  `SOURCE_BROKEN <url> : <raison>` dans le message d'exécution. **Les autres pages sont quand même lues.**
- Si aucune personne n'est lue sur l'ensemble des pages, l'exécution échoue et la publication précédente est gardée.
  C'est le comportement normal de la base.

### 2.7 Tests (pour chaque plugin)

Les pages réelles sont archivées dans `src/test/resources/pages`, sans scripts ni styles, avec `pages.json`
(identique au paramètre `pages`). Tests à écrire, sur le modèle de `IntPepCcnrParserTest` :

1. chaque personne a `pep_class`, `pep_level`, une note `source:` complète, au moins une `position`, et aucun titre
   dans le nom ;
2. le nombre de personnes attendu ;
3. les personnes clés avec leur fonction et leur Level (voir les tableaux des sections 3 et 4) ;
4. les anciens titulaires ont `status = ended` et leurs dates ;
5. une page en erreur (`HTTP 503`) est signalée et les autres sont lues ;
6. une page « défi anti-robot » est signalée `SOURCE_BROKEN … protection anti-robot` (section 2.2) ;
7. un test en ligne désactivé par défaut (`-Dlive=true`).

### 2.8 Enregistrement (Liquibase)

- Un **nouveau** fichier par plugin, avec le **prochain numéro libre** au moment du développement (vérifier le
  dossier `db/changelog/changes`. Au 03/12/2026, 173 est le dernier). Ne jamais modifier un changeSet déjà appliqué.
- L'inclure à la fin de `db.changelog-master.xml`.
- Modèle : `173-register-int-pep-ccnr.xml`. Valeurs :

| Colonne | ADB | FMI |
|---|---|---|
| `name` | `PEP organisations internationales - Banque asiatique de developpement (ADB)` | `PEP organisations internationales - Fonds monetaire international (FMI)` |
| `dataset_name` | `int_pep_adb` | `int_pep_imf` |
| `plugin_id` | `int-pep-adb` | `int-pep-imf` |
| `website_url` | `https://www.adb.org/who-we-are/organization` | `https://www.imf.org/en/about/senior-officials` |
| `data_source_type` / `parser_kind` | `PLUGIN_MANAGED` / `WEB_PAGE` | idem |
| `refresh_hours` / `retention_months` | `168` / `12` | idem |
| `enabled` | **`false`** tant que l'étape 0 n'a pas été validée en mode A, ou que le mode B n'est pas organisé | idem |

- `parameters` : `{"delayMs":"2000","pages":"<le contenu de pages.json, sous forme de texte JSON>"}`.
- Précondition : `SELECT COUNT(*) FROM parser WHERE dataset_name = 'int_pep_adb'` (ou `int_pep_imf`) égal à 0.

### 2.9 Déploiement

```bash
mvn -pl swiftcheck-aml-plugins/pep/international/swiftcheck-aml-int-pep-adb -am package
```

Copier `target/swiftcheck-aml-int-pep-adb-0.0.1-SNAPSHOT.jar` dans **les deux** dossiers :
`D:/test parser 2/plugins` et `D:/test-parser/jar parser plugins`. Faire de même pour le FMI, puis redémarrer le back.

---

## 3. Parser `int-pep-adb` : Banque asiatique de développement

### 3.1 Pages (liens 65 à 68 de la story)

| # | `url` | `organ` | `class` | `level` | Contenu attendu |
|---|---|---|---|---|---|
| 65 | `https://www.adb.org/who-we-are/management/masato-kanda` | `` | D | 1 | Profil du Président |
| 66 | `https://www.adb.org/who-we-are/organization` | `Management` | D | 2 | Président, vice-présidents, direction |
| 67 | `https://www.adb.org/who-we-are/organization/board-directors` | `Board of Directors` | D | 2 | Administrateurs (Directors) et suppléants (Alternate Directors), avec leur circonscription |
| 68 | `https://www.adb.org/who-we-are/organization/administrative-tribunal` | `Administrative Tribunal` | J | 2 | 5 juges, dont le Président du Tribunal |

### 3.2 Personnes et fonctions à produire

| Qui | Fonction (`role`) | Level | Remarque |
|---|---|---|---|
| Président de l'ADB (Masato Kanda à la date de la story) | `President` | 1 | Lu sur les pages 65 et 66 : une seule fiche |
| Chaque vice-président | `Vice-President` + domaine s'il est écrit (ex. « Vice-President (Operations 1) ») | 2 | Page 66 |
| Autres membres de la direction (Managing Director General, Secretary, General Counsel…) | libellé tel qu'affiché, en anglais | 2 | Page 66 ; ne pas lire les chefs de département ni les directeurs de bureau pays |
| Chaque administrateur | `Director` | 2 | Page 67 ; la circonscription (liste de pays) va dans `description` |
| Chaque suppléant | `Alternate Director` | 2 | Page 67 ; même circonscription que son administrateur |
| Président du Tribunal (Raul Pangalangan à la date de la story) | `President` (organe « Administrative Tribunal ») | 2 | Classe J |
| Autres juges du Tribunal | `Member` (organe « Administrative Tribunal ») | 2 | Classe J |

Le Président de la Banque doit sortir avec la Classe D et le Level 1. Le Président du Tribunal reste en Level 2.

### 3.3 Points d'attention

- **Pays** : pour un administrateur, la circonscription regroupe plusieurs pays. Ne pas remplir `country` avec toute
  la liste : mettre seulement le pays de nationalité s'il est écrit à part, et la circonscription complète dans
  `description`. Si la nationalité n'est pas écrite, laisser `country` vide.
- **Doublons** : le Président apparaît sur les pages 65 et 66. La base fusionne par nom : vérifier que le nom est
  écrit pareil (titres retirés) sur les deux pages.
- **Sièges vacants** : une ligne « Vacant » ou « To be appointed » ne doit pas créer de personne. `Names` les filtre
  déjà ; le vérifier dans un test.

### 3.4 Critères d'acceptation

- [ ] Le Président, en Classe D et Level 1.
- [ ] Tous les vice-présidents, en Level 2.
- [ ] Tous les administrateurs et suppléants, avec leur circonscription dans `description`.
- [ ] Les 5 juges du Tribunal en Classe J, dont le Président du Tribunal.
- [ ] Une page bloquée donne `SOURCE_BROKEN`, sans arrêter les autres.

---

## 4. Parser `int-pep-imf` : Fonds monétaire international

### 4.1 Pages (liens 121 à 124 de la story)

| # | `url` | `organ` | `class` | `level` | Contenu attendu |
|---|---|---|---|---|---|
| 121 | `https://www.imf.org/en/about/senior-officials` | `Management` | D | 2 | Directeur(rice) général(e), premier(ère) directeur(rice) général(e) adjoint(e), directeurs généraux adjoints, chefs de département |
| 122 | `https://www.imf.org/en/about/executive-board/eds-voting-power` | `Executive Board` | D | 2 | Tableau des administrateurs : Executive Director, Alternate, pays représentés, voix |
| 123 | `https://www.imf.org/en/about/imfat-index/imfat-members` | `Administrative Tribunal` | J | 2 | Président et juges du Tribunal administratif |
| 124 | `https://www.imf.org/en/about/senior-officials/managing-directors` | `` | D | 1 | Anciens directeurs généraux, avec leurs dates de mandat |

### 4.2 Personnes et fonctions à produire

| Qui | Fonction (`role`) | Level | Remarque |
|---|---|---|---|
| Directeur(rice) général(e) en poste | `Managing Director` | **1** | Page 121. Règle avec `"level": 1` |
| Premier(ère) directeur(rice) général(e) adjoint(e) | `First Deputy Managing Director` | 2 | Page 121 |
| Directeurs généraux adjoints | `Deputy Managing Director` | 2 | Page 121 |
| Chefs de département et de bureau (Directors) | libellé tel qu'affiché | 2 | Page 121, s'ils y sont nommés |
| Administrateurs | `Executive Director` | 2 | Page 122 ; les pays représentés vont dans `description` |
| Suppléants | `Alternate Executive Director` | 2 | Page 122 ; même circonscription |
| Président du Tribunal | `President` (organe « Administrative Tribunal ») | 2 | Classe J |
| Juges du Tribunal | `Associate Member` ou `Member`, selon le libellé de la page | 2 | Classe J |
| Anciens directeurs généraux | `Managing Director` | 1 | Page 124, `"ended": true` avec `{START}` et `{END}` |

### 4.3 Points d'attention

- **Tableau des administrateurs (page 122)** : une ligne par circonscription, avec l'administrateur, le suppléant et
  la liste des pays (« Casting votes of »). Il faut une personne par nom. Si l'administrateur et le suppléant sont
  dans la même cellule, écrire deux règles (`from` / `until` ou deux motifs). Les chiffres (voix, pourcentages)
  ne sont pas lus.
- **Anciens directeurs généraux (page 124)** : chaque mandat doit sortir avec `status = ended`, `startDate` et
  `endDate`. Le core en déduit COOLING (fin depuis moins de 12 mois) ou ancien PEP. La directrice ou le directeur
  général en poste, s'il est aussi cité sur cette page, ne doit pas sortir comme terminé : exclure la ligne sans date
  de fin.
- **Recouvrement avec un parser existant** : le parser FR « organisations internationales » lit déjà sur la page 121
  le directeur des bureaux européens du FMI. Ce n'est pas un problème : chaque parser a son jeu de données. Ne pas
  modifier le parser FR.
- **Libellés** : garder les libellés anglais du FMI, sans les traduire.

### 4.4 Critères d'acceptation

- [ ] La directrice ou le directeur général en poste, en Classe D et Level 1.
- [ ] Le premier adjoint et les adjoints, en Level 2.
- [ ] Les 25 administrateurs et leurs suppléants, avec leur circonscription dans `description`.
- [ ] Les juges du Tribunal administratif, en Classe J.
- [ ] Les anciens directeurs généraux, avec `status = ended` et leurs dates.
- [ ] Une page bloquée donne `SOURCE_BROKEN`, sans arrêter les autres.

---

## 5. Livrables (checklist)

Pour chaque plugin :

- [ ] Plugin créé par copie de `int-pep-otif`, déclaré dans le `pom.xml` racine.
- [ ] Repli « service navigateur » retiré de la copie d'`IntlPepParser` (section 2.2), avec son test.
- [ ] `pages.json` et pages réelles archivées dans `src/test/resources/pages`.
- [ ] Tests de la section 2.7 au vert (`mvn test`).
- [ ] ChangeSet d'enregistrement (prochain numéro libre), inclus dans le changelog maître, `enabled = false` tant que
      l'accès n'est pas validé.
- [ ] Jar copié dans les deux dossiers de plugins.
- [ ] Mise à jour de `documentation/story14-parsers-restants.md` (stories 14.B et 14.G) : mode retenu (A ou B),
      nombre de personnes, limites constatées.
