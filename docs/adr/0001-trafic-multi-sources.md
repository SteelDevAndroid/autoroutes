# ADR 0001 — Trafic routier multi-sources : collecte, Kafka, modèle, persistance, diffusion

- **Statut** : accepté par Francois le 4 décembre 2026 (point d'arrêt 2), sauf les rétentions, restées sans réponse.
- **Contexte** : [prompt de la phase 4](../../prompts/phase-4-trafic-multi-sources.md), [inventaire des sources](../sources-trafic.md).
- **Réponses au point d'arrêt 1**, supposées puis confirmées par Francois : pas d'identifiants Bison Futé restreints, pas d'éligibilité Waze, pas de clé commerciale, fixtures de
  145 Ko acceptées, TP-DIR hors périmètre. Conséquence : seules les sources DIR ouvertes sont conçues ici.

Convention : **F** fait (renvoi à l'inventaire), **H** hypothèse, **D** décision proposée, à valider par l'utilisateur.

## 1. Décisions en bref

| # | Sujet | Décision proposée |
|---|---|---|
| D1 | Découpage | Nouveau service **`collector`** (module Maven autonome, image, profil Compose) sur le modèle de `simulator` ; nouveau module Modulith **`traffic`** dans le backend |
| D2 | Parsing XML | **StAX du JDK** (`javax.xml.stream`), sans bibliothèque ni classes générées |
| D3 | HTTP et résilience | `java.net.http.HttpClient`, requêtes conditionnelles, backoff simple ; **pas de bibliothèque de résilience** |
| D4 | Kafka | 7 topics préfixables (dont `traffic-sites`, ajouté au prompt), valeurs JSON avec `schemaVersion`, un enregistrement DATEX II par message brut |
| D5 | Modèle | `TrafficMeasurement` v1 **sans** `occupancyPct`, `lanes`, `direction` ; site de mesure et rattachement en entités séparées |
| D6 | Persistance | PostgreSQL existant, tables partitionnées via `PartitionManager` ; **ni PostGIS ni TimescaleDB** |
| D7 | Diffusion | Canal SSE existant, nouveaux types de messages ; pas de second flux |
| D8 | Activation des sources | Configuration du `collector` et redémarrage de ce seul service ; pas d'activation à chaud dans cette phase |
| D9 | Traficolor | Étendu ensuite via les sources optionnelles désactivées par défaut (`dir-traficolor`, Lyon avec réutilisation des sites/rattachements `dir-qtv`, et `dir-events-dirif` pour l'Île-de-France) |

## 2. Service `collector` (D1)

**Pourquoi un service.** Le backend reste l'écrivain unique de l'agrégation ; une panne réseau d'un fournisseur ne
touche pas l'ingestion des péages ; le code XML et HTTP n'entre pas dans le backend. Le `simulator` montre déjà le
modèle : module Maven indépendant, job CI `mvn verify` dédié, image `hardened` dans `compose.yaml`.

**Alternative écartée** : un module Modulith `collector` dans le backend. Plus simple à déployer, mais il mêle les
dépendances, fait du backend un client HTTP externe et viole la règle « le backend ne lit jamais un fournisseur ».

Découpage interne, sans règle métier dans les parseurs :

```
acquisition (HTTP, ETag/Last-Modified)
  → parsing  (DATEX II 2.x → objets du format : SiteMeasurements, Situation)
  → normalisation (→ TrafficMeasurement, TrafficEvent ; null pour les absences)
  → publication Kafka (brut, normalisé, rejets, santé)
```

Contrat de connecteur, celui du prompt :

```java
public interface TrafficSourceConnector {
    SourceDescriptor descriptor();
    FetchResult fetch(FetchContext ctx);   // ctx : dernier ETag / Last-Modified, horloge
}
```

Le cadre de collecte (pas le connecteur) planifie, mesure la latence, compte les enregistrements et publie la santé.
Le `collector` tourne en **une seule instance** (**H** : suffisant pour 2 sources à 6 min et ≈ 1 fichier/min ; *impact si
faux* : verrou à ajouter avant de passer à plusieurs instances).

Connecteurs de l'étape 3 :

| Source | Acquisition | Période | Note |
|---|---|---|---|
| `dir-qtv` | `qtvDir.xml` + `refDir.csv`, conditionnels | 6 min (F) ; interrogation toutes les 60 s de `date.txt` (24 octets), téléchargement si changé | Intervalle de téléchargement jamais < 6 min |
| `dir-events` | `content.xml` au démarrage et toutes les heures (F : agrégat horaire), puis unitaires `N.xml` de `dernier+1` à `index.txt` | ≈ 1 à 2 fichiers/min (F) | Si l'écart dépasse la rétention (≈ 24 h, F), reprise depuis `content.xml` |

## 3. Parsing DATEX II (D2)

**F** Les documents n'ont pas de `schemaLocation` (QTV, événements), ou une version mineure qui varie (Lyon 2.2.3) ;
l'événementiel est dans une enveloppe SOAP 1.2, QTV non. **D** Un lecteur StAX tolérant à l'enveloppe et aux préfixes,
qui ne lit que les éléments retenus et ignore le reste. Pas de JAXB généré depuis un XSD non déclaré : une validation
stricte rejetterait des documents valides pour l'usage.

Règles de normalisation, testées champ par champ sur les fixtures :

- `numberOfInputValuesUsed="0"` ⇒ valeur `null`, quelle que soit la valeur publiée (H de l'inventaire, à valider).
- Une vitesse moyenne `0` ⇒ `null` : sans véhicule elle est indéfinie, et avec des véhicules comptés elle est
  impossible sur 6 minutes. Un débit `0` avec des données élémentaires est conservé (route vide). *(Révisé à l'étape 3 :
  la première version ne visait que la vitesse nulle avec un débit non nul.)*
- Horodatage antérieur au 1ᵉʳ janvier 2000 (sentinelle `1970-01-01`, F) ⇒ mesure rejetée vers la DLQ.
- `observedAt` = `measurementTimeDefault` (fin de période, F) ; `publishedAt` = `Last-Modified` HTTP, car le
  `publicationTime` du document vaut le début de période (F) ; `collectedAt` = horloge du collecteur. Tout en UTC.
- `refDir.csv` : lu par position (19 champs) avec la correspondance de l'inventaire, signalée comme hypothèse dans le
  code ; une ligne de nombre de champs différent est rejetée et comptée.

## 4. HTTP et résilience (D3)

Timeout de connexion 10 s, de lecture 60 s ; `Accept-Encoding: gzip` (1,4 Mo → 32 Ko, F) ; `If-None-Match` et
`If-Modified-Since` (304 constaté, F). Échec : nouvelle tentative à 30 s, 60 s, 120 s… plafonnée à la période ; après
**5 échecs** consécutifs, source `SUSPENDED` pendant 15 min, puis nouvel essai. Ces valeurs sont des propriétés.

Pas de Resilience4j : un compteur et un `Duration` suffisent pour deux sources ; la bibliothèque ne se justifierait
qu'avec des coupe-circuits partagés ou un débit d'appels à borner. Avec `enabled: false`, le connecteur n'est pas
instancié (critère 10).

## 5. Kafka (D4)

Un seul cluster par environnement : le Kafka local des profils `infra`/`full` sur le poste de développement, le cluster
partagé avec Kafka SQL Explorer ailleurs. **F (Francois)** Le Kafka partagé tourne dans un `docker compose`, et
l'application a le droit d'y créer ses topics. **D (Francois)** Préfixe `tra.` (`TRAFFIC_TOPIC_PREFIX`), par exemple
`tra.traffic-measurements` et `tra.traffic-measurements.dlq` : le suffixe `.dlq` reste en fin de nom.

| Topic | Clé | Partitions | Nettoyage | Valeur |
|---|---|---|---|---|
| `traffic-raw` | `sourceId` | 3 | `delete`, 7 j | JSON : `schemaVersion`, `sourceId`, `documentRef` (URL, `Last-Modified`, `ETag`), `recordId`, `xml` (un `siteMeasurements` ou une `situation`, ≈ 1 à 20 Ko) |
| `traffic-measurements` | `measurementSiteId` | 3 | `delete`, 7 j | `TrafficMeasurement` v1 |
| `traffic-events` | `sourceId:externalId` | 3 | `compact` | `TrafficEvent` v1, dernière version ; tombstone quand la situation disparaît de l'agrégat |
| `traffic-sites` | `sourceId:siteId` | 1 | `compact` | `MeasurementSite` v1 (section 6) |
| `traffic-source-health` | `sourceId` | 1 | `compact` | État du connecteur |
| `traffic-measurements.dlq` | — | 1 | `delete`, 7 j | Motif, champ, `sourceId`, `recordId`, référence du brut ; **jamais le brut** |
| `traffic-events.dlq` | — | 1 | `delete`, 7 j | Idem pour les événements |

- **Volume (F)** : ≈ 1 370 mesures toutes les 6 min, soit ≈ 4 messages/s en moyenne, publiées en une rafale par document ; 3 partitions
  suffisent largement (**H**, à mesurer à l'étape 3).
- **Taille** : un message brut par enregistrement, ≈ 1 Ko pour une station (F : 1,42 Mo / 1 370) ; le document entier
  n'est jamais un message. Limite par défaut de 1 Mo conservée.
- **En-têtes** : `x-provenance` (`observed` pour les flux réels, `simulated` en démo), `x-source` (`dir-qtv`…).
- **Idempotence** : `id` déterministe `sourceId:siteId:observedAt` pour les mesures, `(externalId, version)` pour les
  événements ; producteur idempotent. Le backend fait un `insert … on conflict do nothing`.
- **Rejeu** : relecture de `traffic-raw` dans la limite de sa rétention.
- **Rétention de 7 j** : **D** à valider. La Licence Ouverte 2.0 ne borne pas la durée de conservation ; la borne
  vient de la place disque sur un cluster partagé.
- **Sécurité** : `KAFKA_BOOTSTRAP_SERVERS`, `KAFKA_SECURITY_PROTOCOL`, `KAFKA_SASL_MECHANISM`,
  `KAFKA_SASL_JAAS_CONFIG` (secret, jamais journalisé), magasin de confiance TLS monté en volume.
- **Création** : par `kafka-init`, avec le préfixe, sur le Kafka du `docker compose` partagé (droit confirmé).
  **H** Ce Kafka est en `PLAINTEXT` sur le réseau Docker, comme celui du dépôt. *Impact si faux* : renseigner les
  variables SASL/TLS ci-dessus, déjà prévues.

## 6. Modèle canonique, `schemaVersion` = 1 (D5)

`TrafficMeasurement` : `schemaVersion`, `id`, `sourceId`, `sourceRecordId`, `measurementSiteId`, `observedAt`,
`periodSeconds` (360), `publishedAt`, `collectedAt`, `speedKmh` (nullable), `flowVehPerHour` (nullable),
`trafficStatus` (nullable, réservé à Traficolor), `rawRecordId`. *(Révisé à l'étape 3 : l'identifiant de
l'enregistrement brut, `siteId@finDePériode`, remplace la position topic/partition/offset, inconnue avant l'accusé de
Kafka ; le rejeu retrouve le brut par cet identifiant dans `traffic-raw`.)*

- **Retirés** faute de source (F de l'inventaire) : `occupancyPct`, `lanes`, `direction`. Le sens est un attribut du
  **site** (`refDir.csv`), pas de la mesure.
- `position` n'est pas dans la mesure : elle appartient au site.

`MeasurementSite` : `sourceId`, `siteId`, `dirCode`, `roadRef`, `prStart`, `prEnd`, `direction`, `position`
(WGS84, depuis Lambert-93 si présent, sinon `null`), `referenceVersion` (`Last-Modified` de `refDir.csv`). **D** Le
collecteur publie les sites sur le topic compacté `traffic-sites` quand `refDir.csv` change ; le backend en tire sa
table de sites.

`SiteMatch` (étape 4, recalculable) : `siteId`, `segmentId`, `concessionId`, `matchMethod`, `matchConfidence`,
`graphVersion`. Produit hors ligne dans `referentiel/trafic/rattachements-dir.csv` (sans `concessionId`, déduit par
le backend) : voir [rattachement-trafic.md](../rattachement-trafic.md).

`TrafficEvent` : `schemaVersion`, `id` (`sourceId:externalId`), `sourceId`, `externalId` (id de situation),
`version`, `records[]` (`type` parmi les 17 classes rencontrées, F ; autre ⇒ `OTHER` + DLQ informative), `severity`,
`status` (`validityStatus`), `startedAt`, `expectedEndAt`, `updatedAt`, `geometry` (points WGS84 TPEG, F),
`roadRef` + PR (informatifs, jamais seuls pour le rattachement), `description` (commentaires `fr`), `rawRecordId`.

`SourceDescriptor` : `id`, `provider` (« Bison Futé – DIR »), `url`, `licence` (« Licence Ouverte 2.0 »),
`attribution`, `formatVersion` (« DATEX II 2.x »), `network` (`NON_CONCEDED`), `publicationPeriod`,
`retentionAllowed` (non bornée par la licence).

## 7. Backend : module `traffic`, persistance et API (D6, D7)

- Module Modulith `traffic` : consommateurs Kafka, sites, fraîcheur, historique, API, diffusion. Il dépend des ports
  publics de `history` (partitions) et `diffusion` (envoi SSE) ; **aucun module de péage ne dépend de lui** (test
  `ModularityTest`).
- Tables (migration `V6__traffic.sql`) : `traffic_site`, `traffic_site_match`, `traffic_measurement_6min`
  (partition par jour, rétention 30 j), `traffic_measurement_hour` (moyennes, partition par an, rétention 2 ans),
  `traffic_event` (non partitionnée, une ligne par `id`, dernière version). Les nouvelles `Spec` s'ajoutent à
  `PartitionManager`. Rétentions : **D** à valider.
- Pas de PostGIS : le rattachement station → tronçon est calculé hors ligne (étape 4) et chargé comme table ; les
  requêtes par zone filtrent sur une emprise en latitude/longitude, suffisante pour ≈ 1 400 sites (**H**).
- Fraîcheur calculée à la lecture, seuils par source rapportés à la période : temps réel ≤ 2 périodes + 2 min,
  récent ≤ 3 périodes + 2 min, dégradé ≤ 5 périodes, périmé au-delà. Vocabulaire partagé avec `FreshnessPolicy`, qui n'est pas
  modifiée. **F** Le délai de publication est déjà ≈ 5 min 40 s : une mesure QTV approche 13 min avant que la
  suivante soit collectée. *(Révisé après l'audit du 25 décembre 2026 : avec les premiers seuils, période + 2 min et
  2 périodes, elle passait « dégradée » en fin de cycle et la couverture tombait à 0 % sur une source saine.)*
- API `/api/v1/traffic/` : `measurements`, `segments/{id}`, `events`, `sources`, `coverage`, `history`, comme le prompt.
- SSE : nouveaux `type` dans `StreamMessage` (`traffic-delta`, `traffic-event`, `traffic-source`), même époque et
  même séquence que les deltas de péage, pour garder une seule détection de trou côté client. Deltas seulement.

## 8. Ce qui reste inchangé

Topics `toll-events*`, contrat 0.1, `FreshnessPolicy`, tests d'`ingestion`, `aggregation`, `history`. Le mode `demo`
reçoit des données de trafic générées étiquetées `simulated` (étape 6).

## 9. Risques

| Risque | Effet | Parade |
|---|---|---|
| Correspondance des colonnes de `refDir.csv` fausse (H) | Mauvais sens ou PR | Contrôle géométrique de l'étape 4, échantillon de 30 |
| Interprétation des `0` fausse (H) | Absences de trafic nocturne masquées | Compteur exposé dans `/sources`, revue au point d'arrêt 3 |
| Bison Futé change d'URL ou de structure | Source en erreur | Santé `ERROR`, alerte Prometheus, autres sources intactes |
| Cluster partagé sans droit de création | Démarrage bloqué | Topics créés par l'exploitant ; le collecteur vérifie leur présence et signale l'absence |

## 10. Réponses du point d'arrêt 2 (Francois, 4 décembre 2026)

1. Le Kafka partagé avec Kafka SQL Explorer tourne dans un `docker compose`.
2. L'application peut créer ses topics.
3. Préfixe `tra.`. Les rétentions proposées (7 j Kafka, 30 j et 2 ans PostgreSQL) n'ont pas reçu de réponse : elles
   restent des valeurs par défaut, modifiables par propriété.
4. Service `collector` séparé, sans bibliothèque de résilience, et topic `traffic-sites` : retenus.
5. Réponses du point d'arrêt 1 confirmées. Francois signale aussi l'application Vela, qui tire le trafic de Google
   Maps : voir l'[inventaire](../sources-trafic.md#16-google-maps-via-vela).
