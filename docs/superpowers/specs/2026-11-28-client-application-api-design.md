# API des applications clientes (avo-maitrise et autres) — conception

## Intention

Des applications externes (les instances d'avo-maitrise d'abord, puis toute application cliente) doivent vérifier
des personnes et des sociétés (sanctions, PEP) dans les données de swift-check-aml. Yente reste un service interne,
jamais exposé : les applications passent par une API REST de swift-check-aml protégée par Keycloak, qui contrôle
l'application, ses droits sur les datasets, transmet la requête à Yente et garde la trace de chaque appel.

## Objectifs

- Authentifier chaque application par Keycloak (jeton `client_credentials`), indépendamment des utilisateurs.
- Activer ou désactiver une application sans toucher aux autres.
- Limiter chaque application aux datasets qui lui sont accordés.
- Conserver chaque appel et sa réponse (preuve LCB-FT), puis anonymiser après une durée configurable (RGPD).
- Ne jamais présenter une panne de Yente comme « aucun résultat ».

## Non-objectifs (ce lot)

- Pas de quota par application (à ajouter si un client sature Yente).
- Pas de réponse « métier » simplifiée (statut global, GAFI, PEP) : la réponse de Yente est renvoyée telle quelle.
  Une API métier pourra s'ajouter à côté plus tard, dans le même package, sans casser ce contrat.
- Pas d'écran Angular : l'administration passe par des appels REST réservés à l'administrateur.
- Pas d'appel par lot.

## Approches envisagées

- **A. Proxy transparent avec garde-fous** (retenue, avec une entrée propre) : une seule route de vérification,
  le corps au format FtM déjà utilisé par `AmlVerificationRequestDTO`, la réponse Yente renvoyée avec un identifiant
  d'appel. Rapide, fidèle, clients liés au format de Yente 5.5.0.
- B. API métier propre (statut `MATCH` / `A_REVOIR` / `AUCUN`) : contrat stable mais plus long ; reportée.
- C. A puis B sur le même socle : c'est la trajectoire visée.

Écartée : exposer Yente directement (pas d'authentification, pas de trace, `/updatez` et Elasticsearch à protéger).

## Modèle (décidé avec l'utilisateur)

- `client_application` : `id`, `keycloak_client_id` (unique, = claim `azp` du jeton), `name`, `status`
  (`ACTIVE` / `INACTIVE`), `created_at`, `updated_at`.
- `client_data_right` : `id`, `client_application_id`, `dataset`, `created_at` ; unique (application, dataset).
- `client_history` : une table pour toutes les applications : `request_id` (UUID renvoyé au client), `called_at`,
  `dataset`, `schema_name`, `external_reference` (référence du dossier côté client), `request_json`, `response_json`,
  `http_status`, `outcome`, `result_count`, `top_score`, `duration_ms`, `error_message`, `anonymized_at`.

Vocabulaire : l'**application** appelle l'API ; le **sujet** est la personne ou la société vérifiée.

## Keycloak

Mode simplifié (décidé le 28/11, par défaut) : un seul client confidentiel par application, avec compte de service,
dans le realm de swift-check-aml (même `issuer-uri`). Keycloak prouve l'identité (`azp`) ; les droits sont décidés par
SwiftCheck (application enregistrée et active, datasets accordés). `client.api.forbidden-client-ids`
(`swiftcheck-frontend` par défaut) ne peut jamais être une application cliente, à l'enregistrement comme à l'appel.

Double sécurité facultative : `client.api.audience` (client « ressource » `swiftcheck-client-api` exigé dans `aud`) et
`client.api.role` (rôle `aml-client` exigé sur ce client) ; vides par défaut.

## Contrat

`POST /api/client/v1/verification` — `Authorization: Bearer <jeton>`

```json
{ "dataset": "default", "schema": "Person",
  "properties": { "name": ["Jean Dupont"], "birthDate": ["1970-01-01"] },
  "externalReference": "DOSSIER-2026-001", "limit": 10 }
```

Réponse 200 (en-tête `X-Request-Id` identique) :

```json
{ "requestId": "…uuid…", "calledAt": "2026-11-28T10:15:00", "dataset": "default",
  "yente": { "status": 200, "results": [ … ], "total": { … }, "query": { … } } }
```

`yente` est la réponse de Yente pour la requête, sans transformation. Seuil et `cutoff` : champ `threshold` de la
requête s'il est donné (de `client.api.min-threshold`, 0,5, à 1), sinon `client.api.match-threshold` (par défaut
`SCREENING_MIN_SCORE`, 0,7) ; `limit` de 1 à 50, 10 par défaut. Ajouté le 28/11 pour avo-maitrise, dont les seuils
« suspect » et « bloqué » sont 0,50 et 0,60.

Ajoutés le 28/11 pour avo-maitrise :
- `GET /api/client/v1/entities/{id}` : la fiche Yente (`{requestId, calledAt, entity}`), seulement si l'un de ses
  datasets est accordé (ou `default`) ; sinon 404 `ENTITY_NOT_FOUND`, comme une fiche inexistante. Historisé
  (`schema_name` = `entity`).
- `GET /api/client/v1/health` : 200 `{"status":"UP"}` ou 503 `{"status":"DOWN"}` selon `/readyz` de Yente ; non historisé.

Erreurs (corps `{ requestId, error, message }`) :

| Cas | Statut |
|---|---|
| jeton absent, invalide, mauvaise audience | 401 |
| rôle `aml-client` absent | 403 |
| application inconnue ou `INACTIVE` | 403 |
| dataset non accordé | 403 |
| requête invalide (dataset, schema, properties manquants ; limit hors bornes) | 400 |
| Yente refuse la requête (4xx) | même statut |
| Yente en erreur (5xx) | 502 |
| Yente injoignable | 503 |
| Yente trop lent (`client.api.yente-timeout-ms`) | 504 |

Chaque appel d'une application connue est écrit dans `client_history`, refus compris.

## Sécurité Spring

- Chaîne dédiée, `@Order(1)`, `securityMatcher("/api/client/**")`, sans CORS ni session.
- Décodeur JWT propre à cette chaîne : émetteur + **audience** `client.api.audience`.
- Rôles lus **uniquement** dans `resource_access[<audience>].roles` (le convertisseur général aplatit les rôles
  de tous les clients ; il n'est pas utilisé ici).
- La chaîne existante est inchangée.

## Purge RGPD

Tâche planifiée (`client.api.history.purge-cron`, chaque nuit) : les lignes plus anciennes que
`client.api.history.retention-days` (1825 jours par défaut, à valider avec le DPO) sont **anonymisées** :
`request_json`, `response_json` et `external_reference` sont vidés, `anonymized_at` est renseigné ; la date,
l'application, le dataset, le statut et les scores restent.

## Administration (appels REST, rôle ADMIN, sous `/api/config/client-applications`)

Lister, créer, changer le statut, accorder ou retirer un dataset, consulter l'historique d'une application.

## Laissé au constructeur

Noms de classes, découpage interne, messages d'erreur.
