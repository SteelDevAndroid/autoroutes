# Phase 4 — Trafic routier multi-sources dans Autoroutes

> Prompt destiné à un agent de code travaillant sur `SteelDevAndroid/autoroutes`.
> À ranger dans `prompts/phase-4-trafic-multi-sources.md`, à la suite des phases 1 à 3.
> Il se déroule en **étapes avec points d'arrêt**. L'agent ne passe jamais une étape sans validation explicite de l'utilisateur.

## 1. Contexte : ce qui existe déjà (Faits vérifiés dans le dépôt)

Autoroutes supervise les **transactions des gares de péage** du réseau concédé. Ces données ne sont pas des mesures de trafic routier (règle 4 de la phase 1).

| Domaine | Existant à réutiliser, pas à recréer |
|---|---|
| Backend | Java 25 (compatible 21), Spring Boot 4.1, monolithe modulaire **Spring Modulith** (`ModularityTest`). Paquets : `referentiel`, `ingestion`, `aggregation`, `history`, `assignment`, `diffusion`, `api`, `security`. Écrivain unique pour l'agrégation. |
| Kafka | Kafka 4.4 en KRaft. Topics `toll-events` (6 partitions) et `toll-events.rejected`, créés par `kafka-init` dans `compose.yaml`. Le rejet ne contient jamais le message brut. Pour le diagnostic DLQ de Kafka SQL Explorer, le suffixe attendu est `.dlq`. |
| Messages | JSON de péage, contrat provisoire 0.1 (`TollEventParser`) : `eventId`, `stationName`, `type`, `eventTime`, `entryStationName`, `vehicleCount`, `vehicleClass`, `simulated`, `anomalies`, `source`. Provenance par l'en-tête `x-provenance` (`simulated`). Déduplication et quarantaine existent. |
| Fraîcheur | `FreshnessPolicy` : `LIVE` / `CATCHING_UP` / `STALE`, `staleAfter` 60 s, gares périmées par rapport au watermark. |
| Historique | PostgreSQL 17 + Flyway, tables partitionnées par période (`station_minute`, `station_quarter`, `station_hour`, `od_hour`, `od_day`). **Pas de PostGIS ni de TimescaleDB.** |
| Géographie | Référentiel des gares en Lambert-93 (EPSG:2154), alias de noms. Graphe routier dérivé d'OSM (ODbL) produit par `cartographie/`. Concessions issues du jeu officiel « Gestionnaires du RRN », rapprochées géométriquement à 100 m, jamais sur le seul numéro d'autoroute (`docs/concessions.md`). |
| Tronçons | Les « segments » actuels sont des arêtes du graphe OSM portant une **charge estimée** (`assignment`, `GET /api/v1/segments/load`). Ils ne portent aucune vitesse mesurée. |
| API | Préfixe `/api/v1`. SSE `GET /api/v1/stream` avec époque, séquence, deltas et tampon de reprise. |
| Frontend | React 19, TypeScript strict, Vite, MapLibre GL 6, zustand. Modes `live` et `demo`. Bannière de provenance, nature des données (observé / estimé / simulé), relecture. |
| Exploitation | Profils Compose `full`, `infra`, `demo`, `monitoring`, `auth`, `mcp`, `tiles`. Prometheus (alertes), Grafana, Keycloak optionnel. CI : `mvn verify` par module, `tsc`, ESLint, Vitest, Playwright, régression visuelle. |

Lis `docs/architecture.md`, `docs/concessions.md`, `docs/animation-trafic.md` et les prompts `prompts/phase-*.md` avant toute proposition.

## 2. Objectif

Ajouter des **mesures et événements de trafic réels** issus de sources externes, à côté des données de péage, sans les confondre avec elles.

Exigences :
- Un nouveau fournisseur s'ajoute par un adaptateur, sans modifier le cœur métier.
- Aucune source payante ou soumise à accord n'est nécessaire au fonctionnement nominal.
- Le flux de péage existant, ses topics, son contrat et ses tests restent inchangés.

### Fait structurant à intégrer dès le départ

Les flux ouverts vérifiés couvrent le **réseau national non concédé** (DIR). Le trafic des autoroutes concédées (flux « QTV-SCA ») est en **accès restreint**. Sans identifiants, la carte n'aura donc **pas de vitesse mesurée sur la plupart des autoroutes concédées**, cœur de l'application. L'interface doit le montrer comme une absence de couverture, jamais le combler.

## 3. Règles transverses (reprises des phases 1 à 3)

1. Classer chaque affirmation en **Fait** (vérifié, avec la source), **Hypothèse** (avec son impact si elle est fausse) ou **Décision** (prise par qui).
2. Ne jamais inventer d'URL, de flux, de schéma ou de volumétrie. Une source non testée reste « non vérifiée ».
3. Une mesure absente reste `null`, jamais zéro. Une donnée simulée, estimée ou périmée n'est jamais présentée comme observée ou temps réel.
4. Une transaction de péage n'est pas une mesure de trafic. Une vitesse DIR ne s'extrapole pas au réseau concédé.
5. Aucun rapprochement géographique sur le seul nom ou numéro de route.
6. Aucune clé API ou identifiant dans le dépôt, le frontend, les logs ou les messages Kafka.
7. Préférer la solution la plus simple qui satisfait une exigence mesurable. Toute nouvelle dépendance (PostGIS, TimescaleDB, bibliothèque XML, résilience) est justifiée dans un ADR.
8. Les tests de CI n'appellent jamais un flux externe : ils utilisent des **extraits réels enregistrés** (fixtures), dans les limites de leur licence.

## 4. Sources

### 4.1 État vérifié (décembre 2026, à revérifier à l'étape 1)

| Source | Accès | Contenu | Format, fréquence | Réseau | Licence |
|---|---|---|---|---|---|
| Bison Futé `tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/QTV-DIR/` | Libre | Vitesses moyennes, débits, taux d'occupation | DATEX II (schéma 2.2.2), toutes les 6 min | Non concédé | Licence Ouverte 2.0 |
| Bison Futé `.../TRAFICOLOR-DIR/` | Libre | État du trafic (fluide, dense, congestionné, impossible, inconnu) autour de 21 agglomérations | DATEX II, 1 à 6 min | Non concédé | Licence Ouverte 2.0 |
| Bison Futé `.../Evenementiel-DIR/grt/RRN/` | Libre | Chantiers, bouchons, déviations, événements dangereux | DATEX II, temps réel ; agrégat horaire | Non concédé | Licence Ouverte 2.0 |
| data.gouv / transport.data.gouv « État de circulation en temps réel… non concédé » | Libre | Mêmes vitesses/débits que QTV-DIR, plus le **référentiel CSV des stations de comptage** | XML DATEX II, 6 min | Non concédé | Licence Ouverte 2.0 |
| data.gouv « Événements routiers… non concédé » | Libre | Événements DIR | XML DATEX II | Non concédé | Licence Ouverte 2.0 |
| Bison Futé `bison-fute-restreint/.../QTV-SCA/`, `ACTION-B/`, `ACTION-C/` | **Identifiants requis** | Trafic des sociétés concessionnaires, événements « action B/C » (règlement délégué UE 2015/962) | DATEX II | **Concédé** | À établir |
| Waze for Cities | **Candidature** réservée à une agence publique ou un opérateur routier privé | Non documenté sur les pages lues | Non documenté | — | Conditions à lire |
| TomTom, HERE | Clé payante | — | — | — | Commerciale |
| Concessionnaires (VINCI, APRR, AREA, SANEF, SAPN, ASF, ATLANDES) | **Non vérifié** | — | — | Concédé | — |

Remarques :
- Bison Futé et transport.data.gouv publient **les mêmes données DIR** sous deux points d'accès. Ce sont deux URL d'une source, pas deux sources indépendantes. Ne pas les fusionner comme si elles se confirmaient.
- DATEX II n'est pas une source : c'est le format de ces flux. Le parseur DATEX II est un composant partagé par les adaptateurs.
- Les données concessionnaires passent probablement par l'accès restreint « action B » plutôt que par des portails propres. À confirmer, sans inventer d'URL.

### 4.2 Ordre d'intégration

1. QTV-DIR (vitesses, débits) et son référentiel de stations de comptage.
2. Événementiel DIR.
3. Traficolor DIR.
4. Flux restreints SCA / action B, **seulement si l'utilisateur fournit des identifiants**.
5. Waze, TomTom, HERE, concessionnaires : **hors périmètre** de cette phase, sauf décision contraire de l'utilisateur au point d'arrêt 1. Seul un inventaire documentaire est attendu.

## 5. Architecture cible (à confirmer par ADR à l'étape 2)

Option recommandée, à valider :
- Un nouveau service **`collector`** (module Maven, image Docker, profil Compose), sur le modèle de `simulator`. Il héberge les adaptateurs, le parseur DATEX II et la normalisation, et publie dans Kafka. Cette séparation garde le backend en écrivain unique, isole les pannes réseau des fournisseurs et sépare les dépendances XML.
- Dans le backend, un **nouveau module Modulith** (`traffic`) consomme les topics normalisés, rattache au référentiel, calcule la fraîcheur, persiste et diffuse. Les modules existants ne dépendent pas de lui, sauf par leurs ports publics.

Séparation stricte : acquisition (HTTP, fichiers) → parsing (DATEX II vers objets du format) → normalisation (vers le modèle canonique) → rattachement géographique → consolidation. Aucune règle métier dans les parseurs.

Contrat de connecteur, adapté au polling HTTP qui est le seul mode vérifié :

```java
public interface TrafficSourceConnector {
    SourceDescriptor descriptor();          // id, fournisseur, licence, réseau couvert, période de publication
    FetchResult fetch(FetchContext ctx);    // ctx porte le dernier ETag / Last-Modified ; renvoie brut + normalisé + erreurs
}
```

Santé (dernière collecte réussie, dernière erreur, nombre d'enregistrements, latence) : calculée par le cadre de collecte, pas par chaque connecteur. Ne pas prévoir webhook ni flux continu tant qu'aucune source retenue ne l'exige.

## 6. Modèle canonique (version de schéma `1`)

`TrafficMeasurement` : `id` (déterministe : source + enregistrement + heure de mesure), `sourceId`, `sourceRecordId`, `measurementSiteId`, `observedAt` (fin de période), `periodSeconds`, `publishedAt`, `collectedAt`, `speedKmh`, `flowVehPerHour`, `occupancyPct`, `trafficStatus`, `lanes` ou `direction` si fournis, `position` (WGS84), `rawRef` (topic, partition, offset du brut).
- Unités fixées par le nom du champ : pas de champ `unit` générique.
- Pas de champ `freshness` stocké : la fraîcheur se calcule à la lecture à partir de `observedAt`.
- Le rattachement au réseau (`roadRef`, `segmentId`, `concessionId`, `matchMethod`, `matchConfidence`) est une **entité séparée**, recalculable quand le référentiel change.

`TrafficEvent` : `id`, `sourceId`, `externalId`, `version`, `type` (liste fermée issue des classes DATEX II rencontrées), `severity`, `status`, `startedAt`, `expectedEndAt`, `updatedAt`, `geometry` ou `from`/`to`, `direction`, `description`, `rawRef`.

`SourceDescriptor` : nom, fournisseur, URL, licence, attribution exigée, version du format, réseau couvert, période de publication, durée de rétention autorisée.

Un champ est ajouté seulement si une source retenue le fournit. Les champs que demandait la v1 du prompt, sans source pour les fournir (`vehicleType`, `travelTime`, `quality` en plus de `confidence`), sont écartés.

## 7. Kafka

Suivre la convention existante (`toll-events`, suffixe `.dlq`). Topics proposés, à valider au point d'arrêt 2 :

| Topic | Clé | Contenu |
|---|---|---|
| `traffic-raw` | `sourceId` | Document brut compressé ou référence. Rétention bornée par la licence. |
| `traffic-measurements` | `measurementSiteId` | Mesures normalisées |
| `traffic-events` | `sourceId:externalId` | Événements normalisés, dernière version |
| `traffic-source-health` | `sourceId` | Santé des connecteurs, topic compacté |
| `traffic-measurements.dlq` | — | Rejets avec motif, sans le brut, comme `toll-events.rejected` |

- **Toutes les sources passent d'abord par Kafka.** Le `collector` ne parle qu'à Kafka. Le backend ne lit jamais un fournisseur directement.
- **Cluster partagé avec Kafka SQL Explorer** : le cluster est externe et configurable (`KAFKA_BOOTSTRAP_SERVERS`, sécurité SASL/TLS en option). Le Kafka du profil `infra`/`full` reste réservé au poste de développement. Les valeurs des topics normalisés sont en **JSON** avec un champ `schemaVersion`, pour qu'Explorer les interroge en SQL sans registre de schémas. Les en-têtes `x-provenance` et `x-source` sont posés sur chaque message. Les topics de rejet se terminent par `.dlq`, pour `kex_dlq_diagnosis`. Préfixe de topic configurable, au cas où le cluster soit partagé avec d'autres applications.
- **Taille des messages** : un document QTV-DIR pèse environ 1,4 Mo, au-delà de la limite Kafka par défaut (1 Mo). `traffic-raw` porte un enregistrement DATEX II par message (une station, un événement), pas le document entier. Sinon, le document est compressé avec une taille maximale explicite, décidée dans l'ADR.
- Pas de topics séparés vitesse / débit / congestion : ce sont des champs d'une même mesure.
- Pas de topic par fournisseur.
- Création dans `kafka-init`. Idempotence par `id` déterministe. Rejeu depuis `traffic-raw`.

## 8. Rattachement géographique (étape la plus risquée)

- Les stations de comptage DIR ont un référentiel CSV : rattacher **station → arête du graphe OSM** une fois, hors ligne, dans la chaîne `cartographie/` ou par un script reproductible. Ne pas le faire à chaque mesure.
- Ordre de préférence : identifiant de réseau et PR, puis projection géométrique avec le sens, puis le texte en dernier recours (jamais seul).
- Chaque rattachement a une méthode et une confiance. Sous un seuil configurable, la mesure est conservée et listée dans un rapport, mais n'est **pas affichée** sur un tronçon.
- Livrable mesurable : le taux de stations rattachées par méthode, et un échantillon de 30 rattachements contrôlés à la main, présenté à l'utilisateur.

## 9. Consolidation multi-sources

Avec les seules sources ouvertes, il n'y a **qu'un producteur de mesures (DIR)**. Aucun moteur de fusion n'est donc à construire dans cette phase. À la place :
- dédupliquer les deux points d'accès d'une même donnée ;
- conserver les mesures d'origine ;
- définir, dans un ADR, la règle de consolidation à appliquer quand une seconde source **indépendante** sera disponible : priorité configurable par type de mesure, fraîcheur et confiance de rattachement, et conflit exposé quand l'écart dépasse un seuil.

## 10. Fraîcheur

- Statut calculé par mesure, avec des seuils **par source** rapportés à sa période de publication. Valeurs de départ pour une période de 6 min : temps réel ≤ 1 période + 2 min, récent ≤ 2 périodes, dégradé ≤ 5 périodes, périmé au-delà.
- Distinguer `observedAt`, `publishedAt`, `collectedAt` et l'heure de traitement.
- Ne pas remplacer `FreshnessPolicy` des péages : la compléter et partager le vocabulaire visuel de l'interface.

## 11. Historique

Réutiliser PostgreSQL et le schéma partitionné existant (`PartitionManager`, rétention). Ajouter des tables `traffic_measurement_*` par résolution. PostGIS et TimescaleDB ne sont introduits que si un besoin mesuré l'exige, avec un ADR. Le rejeu complet passe par `traffic-raw`, dans la limite de la rétention autorisée.

## 12. API et diffusion

- Préfixe `/api/v1/traffic/...` : `measurements` (filtres zone, route, concession, sens), `segments/{id}`, `events`, `sources` (avec santé), `coverage`, `history`.
- Diffusion : réutiliser le canal SSE existant (`/api/v1/stream`) par un nouveau type de message, ou justifier un second flux. Envoyer des deltas, jamais la carte entière.
- La couverture est calculée : tronçons avec une mesure récente sur le total des tronçons, **séparément** pour le réseau concédé et le non concédé.

## 13. Interface

Faire évoluer l'existant sans casser les tests E2E et visuels.
- Une couche « trafic mesuré » activable, distincte des flux de péage estimés. Couleur par vitesse, marque de fraîcheur, sens si connu.
- Une couche « événements » : chantiers, bouchons, fermetures, avec des pictogrammes distincts.
- Les tronçons sans mesure restent neutres, avec la mention « non couvert ». La bannière de provenance indique la source et sa licence (attribution Licence Ouverte).
- Fiche de tronçon : source, heure de mesure, fraîcheur, méthode et confiance du rattachement, historique.
- Écran « Sources » : configurée, active, en erreur, non accessible (identifiants absents), avec dernière collecte, prochaine collecte et nombre d'enregistrements.
- Le mode `demo` doit continuer de fonctionner. Toute donnée de trafic générée y est étiquetée simulée.

## 14. Configuration et exploitation

```yaml
traffic:
  sources:
    dir-qtv:        { enabled: true,  url: ..., polling-interval: 360s }
    dir-events:     { enabled: true,  url: ..., polling-interval: 120s }
    dir-traficolor: { enabled: false, url: ..., polling-interval: 360s }
    sca-qtv:        { enabled: false, url: ..., username: ${BISON_FUTE_USER:}, password: ${BISON_FUTE_PASSWORD:} }
  match:
    min-confidence: 0.7
```

- Intervalle jamais inférieur à la période de publication. Requêtes conditionnelles (ETag / Last-Modified) si le serveur les prend en charge.
- Timeout, nouvelle tentative avec backoff, et suspension après N échecs. Une bibliothèque de résilience est à justifier ; sinon, le code reste simple.
- Activer ou désactiver une source à chaud : par le point d'administration existant (`AdminController`, rôle ADMIN). Sinon, un redémarrage du seul `collector` est acceptable, à décider à l'étape 2.
- Métriques Prometheus et alertes ajoutées aux fichiers existants de `observability/`. Variables documentées dans `.env.example` et `docs/docker.md`.

## 15. Étapes et points d'arrêt

Chaque étape aboutit à **une PR**. Après chaque point d'arrêt (🛑), l'agent s'arrête et attend une réponse explicite.

**Étape 1 — Inventaire (lecture seule, aucun code de production)**
- Télécharger un échantillon de chaque flux libre. Noter la taille, la version DATEX II réelle, les classes présentes, la fréquence observée (au moins 3 relevés), les en-têtes HTTP de cache et la couverture (nombre de stations, routes).
- Vérifier les conditions de Waze for Cities, des flux restreints et des concessionnaires, sans s'inscrire nulle part.
- Livrer `docs/sources-trafic.md` (tableau Fait/Hypothèse) et les extraits de fixtures sous `collector/src/test/resources/`.
- 🛑 **Point d'arrêt 1.** Questions à poser : fournir des identifiants Bison Futé restreints ? éligible à Waze ? clés commerciales autorisées, sachant que la phase 1 les exclut ? taille acceptable des fixtures ?

**Étape 2 — Conception**
- ADR : service `collector` ou module interne, topics, modèle canonique, persistance, diffusion, résilience.
- 🛑 **Point d'arrêt 2.** Validation de l'ADR avant tout code. Questions : adresse et sécurité du cluster Kafka partagé avec Kafka SQL Explorer, droit de créer des topics, préfixe et rétention.

**Étape 3 — Collecte DIR jusqu'à Kafka**
- Service `collector`, parseur DATEX II de la version rencontrée, adaptateurs QTV-DIR et Événementiel-DIR, topics, DLQ, santé, profil Compose.
- Tests sur fixtures. Un essai manuel contre le flux réel, avec son journal joint à la PR.

**Étape 4 — Rattachement**
- Script de rattachement station → tronçon, rapport de couverture et échantillon contrôlé.
- 🛑 **Point d'arrêt 3.** L'utilisateur valide l'échantillon et le seuil de confiance.

**Étape 5 — Backend : consommation, fraîcheur, historique, API, SSE.**

**Étape 6 — Interface : couches, fiche, écran Sources, couverture.**
- 🛑 **Point d'arrêt 4.** Captures et démonstration avant de fusionner.

**Étape 7 (optionnelle) — Sources restreintes ou partenaires**, selon les réponses au point d'arrêt 1.

## 16. Critères d'acceptation (vérifiables)

1. `mvn verify` (tous modules), `tsc -b`, `eslint`, `vitest` et les suites Playwright existantes passent en CI, sans accès réseau externe.
2. `ModularityTest` passe. Le module `traffic` n'est pas une dépendance des modules de péage.
3. Les tests existants de `ingestion`, `aggregation` et `history` passent sans modification.
4. Un test injecte un document DATEX II enregistré et vérifie la mesure normalisée, champ par champ. Une valeur absente donne `null`.
5. Rejouer deux fois le même document ne crée aucun doublon, ni dans Kafka (ids) ni dans PostgreSQL.
6. Un document malformé finit dans `traffic-measurements.dlq` avec un motif, sans bloquer la collecte.
7. Une source dont l'URL renvoie 500 ou ne répond plus passe en erreur dans `/api/v1/traffic/sources`. Les autres sources et le flux de péage continuent (test d'intégration).
8. Une mesure dont `observedAt` dépasse le seuil « périmé » n'est jamais rendue comme temps réel (test unitaire et test E2E).
9. `/api/v1/traffic/coverage` renvoie des taux séparés concédé / non concédé, recalculés à partir des données (test sur jeu connu).
10. Avec `enabled: false`, aucune requête n'est émise vers la source (test).
11. `docker compose --profile full up -d --wait` démarre avec `.env.example` copié, sans autre étape. La source DIR apparaît « active » dans l'écran Sources lorsque l'hôte a accès à Internet.
12. Aucun secret dans le dépôt. Les identifiants n'apparaissent ni dans les logs ni dans `/actuator`.
13. Le mode `demo` et la régression visuelle restent verts, ou les nouvelles références sont validées au point d'arrêt 4.

## 17. Mode opératoire

1. Explorer le dépôt et les prompts des phases 1 à 3 avant toute proposition.
2. Une branche et une PR par étape, en suivant le modèle de PR du dépôt. Suivre la CI jusqu'au vert. Ne **jamais** fusionner soi-même.
3. S'arrêter à chaque 🛑, avec un résumé court : fait, reste à faire, questions.
4. Une source inaccessible est documentée, reste désactivée, et le travail continue avec les autres. Elle n'est jamais simulée pour paraître opérationnelle.
5. Mettre à jour `docs/` (architecture, docker, guide utilisateur) dans la PR qui change le comportement.
