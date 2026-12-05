# Corrections de l'audit de performances

## Persistance et contre-pression

Les gares inconnues sont écrites par lots idempotents d'au plus 256 événements, au remplissage du lot ou au prochain tic (1 s par défaut). Le même worker traite les lots et les checkpoints dans l'ordre FIFO. Sa file est limitée à 16 tâches, plus la tâche active ; la file d'ingestion reste limitée à 50 000 événements par défaut.

Lorsque la persistance est saturée, l'écrivain attend une place : aucune politique de rejet silencieux ni exécution concurrente sur le thread appelant. Un lot SQL en échec est réessayé après une seconde, en conservant le lot et en empêchant les checkpoints suivants de le dépasser. L'upsert `ON CONFLICT DO NOTHING` permet de reprendre un lot partiellement écrit. Une base durablement indisponible freine donc volontairement l'ingestion ; le redémarrage repart du dernier checkpoint durable.

Métriques ajoutées : `toll.persistence.queue` (tâches en attente) et `toll.quarantine.write.failed` (tentatives de lot échouées). L'occupation de la file d'ingestion et la fraîcheur restent visibles via les métriques existantes. Si l'écrivain ne s'arrête pas dans les 30 secondes, l'arrêt ne capture pas d'état concurrent.

## SSE et itinéraires

La fermeture, le timeout ou l'erreur d'un canal SSE interrompt son worker, y compris lorsqu'il attend une file vide. Le retrait du client est idempotent ; une fermeture avant démarrage ne lance aucun thread.

L'affectation des tronçons et les lectures REST ne verrouillent plus l'ensemble du service. Le LRU garde un verrou court sur ses accès ; Dijkstra et l'assemblage des géométries restent hors verrou. Les recherches simultanées d'un même couple partagent leur résultat en cours, puis l'entrée temporaire est retirée. La capacité du cache existante reste appliquée.

## Lectures invisibles

Les courbes du classement ne sont chargées et rafraîchies que si la section Activité est ouverte, le document visible et le mode direct actif. La fermeture ou le masquage annule la requête en cours et son intervalle. La réouverture relance immédiatement la lecture. Les réponses tardives annulées ne remplacent pas les valeurs courantes. L'état des sections reste conservé.

## Base de données, indexation et partitionnement

- **Index complémentaires (`V7__perf_indexes.sql`).** Sept index ciblent les lectures et suppressions sur tables partitionnées et quarantaine : `station_quarter(bucket)`, `station_hour(bucket)`, `od_hour(bucket)`, `od_hour(destination_id, bucket)`, `traffic_measurement_6min(measurement_site_id, observed_at desc)`, `traffic_measurement_hour(measurement_site_id, bucket)` et `quarantined_event(station_name) where status = 'PENDING'`.
- **Pool Hikari et délais SQL.** Le pool backend est borné (`DB_POOL_SIZE`, `20` par défaut), avec `connection-timeout: 5000`, `SET statement_timeout = '15s'`, `socketTimeout: 20` et `reWriteBatchedInserts: true`.
- **Historique trafic borné (`TrafficController`).** `GET /api/v1/traffic/history` limite la plage demandée à 31 jours pour le pas `PT6M` et 731 jours pour le pas `PT1H`.
- **`TrafficRepository`.** L'upsert dans `traffic_measurement_latest` n'est exécuté que si l'insertion dans `traffic_measurement_6min` a effectivement inséré une ligne (`inserted > 0`) et si la nouvelle mesure est strictement plus récente (`>`).
- **Partitionnement et écriture (`PartitionManager`, `AggregationWriter`).** Les créations/suppressions de partitions sont sérialisées par un verrou `ddlLock`, `dropExpired()` filtre par schéma et préfixe et isole chaque partition dans un bloc `try/catch`. Dans `AggregationWriter`, le lot est vidé dans `finally` via `safeHandle`, la boucle de réessai en quarantaine s'interrompt dès que le service s'arrête ou que le thread est interrompu, et `stop()` interrompt un thread écrivain bloqué et ferme le worker de persistance dans `finally`.

## Diffusion SSE, regroupement et arrêt propre

- **Regroupement des deltas trafic (`TrafficSseBatcher`).** Les deltas `MeasurementDelta` sont fusionnés par `sourceId:siteId` puis diffusés toutes les 500 ms par paquets d'au plus 200 mesures (`traffic-delta` au format `{"items": [...]}`).
- **`StreamBroadcaster` et `ClientChannel`.** La trame initiale (`snapshotFrame`) est pré-sérialisée hors verrou. À la reconnexion avec `Last-Event-ID`, la reprise incrémentale bascule vers une resynchronisation complète dès que `missed.size() + auxCount > clientQueueCapacity`. Les clients saturés sont retirés immédiatement avec fermeture garantie (`close()` en `finally` et `emitter.complete()`).
- **Arrêt gracieux (`SmartLifecycle`).** `StreamBroadcaster` implémente `SmartLifecycle` avec la phase `Integer.MAX_VALUE` afin de fermer les flux SSE ouverts avant l'arrêt gracieux de Tomcat.

## Kafka, collecteur, MCP et simulateur

- **Consommation trafic backend (`TrafficKafkaConfig`, `TrafficKafkaListener`).** Chaque flux `tra.*` utilise un groupe consommateur distinct ; les erreurs passent par un `DefaultErrorHandler` (`ExponentialBackOff`, sans réessai sur `DataIntegrityViolationException` et `IllegalArgumentException`) ; les champs requis (`sourceRecordId`, `collectedAt`, `provider`) et les bornes de rétention sur `observedAt` sont vérifiés.
- **Délais producteurs Kafka bornés.**
  - Backend et simulateur : `max.block.ms=2000`, `request.timeout.ms=5000`, `delivery.timeout.ms=10000` (`KafkaException` interceptée côté simulateur).
  - Serveur MCP (`mcp-anomalies`) : `max.block.ms=5000`, `request.timeout.ms=5000`, `delivery.timeout.ms=8000`, `linger.ms=0`, `server.shutdown: graceful` ; le décodeur JWT (`NimbusJwtDecoder`) applique les délais `backendTimeout` en connexion et lecture via `SimpleClientHttpRequestFactory`.
  - Collecteur (`collector`) : `max.block.ms=10000`, `request.timeout.ms=15000`, `delivery.timeout.ms=45000`.
- **Collecteur (`ConditionalFetcher`, `SourceRunner`, `TrafficPublisher`, `InitialKnownEventsLoader`, `CollectionScheduler`, `DirEventsConnector`).** `ConditionalFetcher` borne le corps HTTP via un `BodySubscriber` dédié (`boundedSubscriber`) pour interrompre immédiatement un dépassement de taille et soumettre tout le transfert au timeout de lecture. `SourceRunner.health()` lit un `snapshot` `volatile` sans verrou. `TrafficPublisher` publie par paquets de 250, oriente vers la `.dlq` tout `RawRecord` dépassant 900 Ko (`900_000` octets) et borne `publishHealth()` à 5 s. `InitialKnownEventsLoader` tolère `updatedAt == null`, borne la lecture initiale à 30 s (`POLL_LIMIT`) et signale une lecture partielle. `CollectionScheduler` interrompt les threads virtuels actifs après `STOP_TIMEOUT` (30 s). `DirEventsConnector` valide les bornes d'index et route un unitaire invalide vers la `.dlq` sans interrompre la passe.

## Frontend

- **Flux SSE et mises à jour par lots (`protocol.ts`, `runtime.ts`, `trafficStore.ts`).** Le client accepte les payloads `traffic-delta` unitaires ou groupés (`{ items }`) et regroupe les deltas reçus sur une fenêtre de 100 ms (`TRAFFIC_BATCH_MS`) avant une mise à jour unique du store (`O(N+K)` avec conservation d'identité).
- **Appels REST bornés et reprise (`fetchTimeout.ts`, `OdPoller`, `ReplaySession`, `StreamClient`, `App.tsx`).** `fetchWithTimeout` applique un délai maximal de 10 s aux appels REST (`trafficApi`, `odApi`, `historyApi`, `session`). `OdPoller` enchaîne les cycles par `setTimeout` avec backoff en cas d'erreur ; `ReplaySession` annule les requêtes O/D lors d'un changement d'état ; `App.tsx` suspend les sondages lorsque l'onglet est masqué (`document.hidden`). `StreamClient` ajoute un chien de garde de connexion, une garde `onopen` et un backoff progressif lors de `resync` consécutifs.
- **Carte (`MapController`, `StationLayerRenderer`).** Les données trafic sont mises en cache et filtrées selon la visibilité des couches ; le diff des tronçons passe par une `Map<string, string>` ; `destroy()` nettoie les étiquettes d'axes et les gestionnaires de survol ; `setStale` s'exécute en `O(N)`.

## Banc SSE

Exécuter contre une instance de test alimentée en continu, avec des horloges synchronisées :

```sh
python3 scripts/bench_sse.py --url http://localhost:8080 --clients 400 --duration 60 --min-deltas 30 --max-p95-seconds 3
```

Chaque client mesure la durée complète après réception des en-têtes, avec une horloge monotone. La connexion et les en-têtes ont un timeout séparé (`--connect-timeout`, 10 s par défaut). Le banc exige pour chaque client assez de deltas valides et un p95 sous le seuil ; une coupure prématurée, un refus, un message `resync`, un watermark invalide ou l'absence de données produit un code retour non nul. Les champs SSE multiligne sont assemblés avant décodage JSON.

Le banc utilise HTTP et ne gère pas de session OIDC : employer une instance de test dont l'accès est déjà autorisé. Il ne modifie pas la sécurité du serveur. Une mesure fiable doit préciser machine, nombre de gares, débit Kafka, graphe et état du cache. Ce correctif n'établit pas à lui seul la capacité à 500 clients ni les FPS WebGL.

## Vérifications

- Frontend : `npm test` (`vitest run`), `npx tsc -b`, `npx eslint .`, `npm run build`, `npm run build:demo`.
- Backend : `mvn verify` (JDK 25 en CI ; JDK 21 supporté avec `-Djava.version=21`, Docker nécessaire aux tests d'intégration).
- Collecteur de trafic : `cd collector && mvn verify` (fixtures DATEX II + Kafka embarqué, sans appel réseau).
- Serveur MCP et simulateur : `cd mcp-anomalies && mvn verify`, `cd simulator && mvn verify`.
- Banc et scripts : `python3 -m unittest discover -s scripts -p 'test_*.py' -v`.
- Régressions ciblées : fermeture SSE en attente et arrêt gracieux (`SmartLifecycle`), regroupement SSE `traffic-delta`, reprise `Last-Event-ID` bornée, saturation FIFO et ordre des tâches, appels concurrents d'affectation et de lecture, lots SQL avec champs optionnels/doublons, lecture bornée du corps HTTP dans `ConditionalFetcher`, DLQ pour enregistrements surdimensionnés, annulation et reprise des courbes, timeouts `fetchWithTimeout`, flux SSE muets/coupés/invalides/lents.
