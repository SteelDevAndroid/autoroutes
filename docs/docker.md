# Docker Compose

`compose.yaml` décrit toute la pile et permet de construire les sources. `compose.hub.yaml` reprend ces
définitions pour lancer directement les images publiées, sans compilation locale. Les profils choisissent
ce qui démarre. Conserver les deux fichiers et les configurations du dépôt.

## Démarrage rapide avec Docker Hub

Avec Docker Compose ≥ 2.24.4, depuis la racine du dépôt, sous PowerShell :

```powershell
Copy-Item .env.example .env             # première installation seulement ; conserver ensuite .env
# Adapter les mots de passe dans .env.
docker compose -f compose.hub.yaml --profile full --profile monitoring pull
docker compose -f compose.hub.yaml --profile full --profile monitoring up -d --wait
```

Sous Linux/macOS : `cp .env.example .env` pour l’initialisation. Le profil `full` inclut Kafka,
l’initialisation des topics, PostgreSQL, le simulateur, le backend et le frontend. `monitoring` ajoute
Prometheus, Alertmanager et Grafana. Ajouter `--profile mcp` pour le serveur MCP.
L’application est accessible sur http://localhost:8080 et Grafana sur http://localhost:3000.

Le parcours simulateur → Kafka → backend → navigateur est contrôlé par les tests de chaîne complète : voir les [vérifications CI](ci.md) et le [protocole de mesure des performances](performance.md).

`latest` suit les versions stables ; `edge` suit les publications de `main` après CI. Définir
`AUTOROUTES_TAG=0.3.0` dans `.env` pour figer une version publiée, ou `AUTOROUTES_TAG=edge` pour suivre main.
Les tuiles et le graphe s’installent séparément (voir la section cartographie).

Le lanceur Windows `start.ps1` utilise actuellement `compose.yaml` et les images locales ; pour Docker Hub,
utiliser les commandes ci-dessus. La [présentation Docker Hub](dockerhub.md) fournit le guide synthétique.

## Démarrage avec construction locale

Sous Windows, depuis PowerShell (Docker Desktop démarré) :

```powershell
.\start.ps1 -Monitoring -Build             # première construction ou code modifié
.\start.ps1 -Traffic -Monitoring -Build    # pile complète + collecteur de trafic réel Bison Futé – DIR + supervision
.\start.ps1 -Monitoring                    # lancement courant, sans reconstruction forcée
.\start.ps1 -Monitoring -CheckOnly         # diagnostic seul, sans changement
.\start.ps1 -Traffic -Mcp -CheckOnly       # diagnostic avec profils traffic et mcp
.\start.ps1 -Mode demo -Build              # interface et simulation dans le navigateur
.\start.ps1 -Auth -Monitoring -Build       # pile complète + connexion Keycloak
```

Le lanceur crée `.env` uniquement s'il est absent, vérifie le moteur Docker, la configuration et les ports,
attend les sondes avec `up -d --wait`, puis affiche les URL selon les ports configurés. Il choisit explicitement
les profils de cette invocation (les options de `.env` ne s'y ajoutent pas) et refuse un conflit avec un autre
service, y compris un frontend `demo` déjà actif sur le port du mode `full`. Arrêter ce frontend avant de changer
de mode. `-Auth` active à la fois le profil Compose et le profil Spring, sans modifier `.env`.

Si Compose échoue, le lanceur contrôle aussi les services qui viennent de démarrer : un ancien mot de passe
persisté est ainsi signalé avec sa procédure de récupération avant le résumé de l'échec Compose.

`-CheckOnly` n'initialise aucun volume, ne crée pas `.env` et ne modifie aucun service ou secret. Il vérifie les
identifiants PostgreSQL/Grafana si ces services tournent déjà ; sur une pile arrêtée, ces secrets ne peuvent pas
être vérifiés avant son démarrage. `-WaitTimeout 360` ajuste l'attente (240 secondes par défaut).

Sans fond de carte, utiliser `-WithoutBasemap -Build` (mode `full`) : les gares restent visibles sur un fond neutre.
Pour activer les tronçons estimés avec un graphe existant, ajouter par exemple
`-GraphFile cartographie/out/graph/graph-20261024.json`. Le lanceur valide le chemin et ne sélectionne jamais
silencieusement un graphe. Ces options s'appliquent à l'invocation, sans réécrire `.env` ; les répéter au lancement
suivant ou enregistrer les réglages correspondants dans `.env`.

Le lancement direct par Compose reste disponible :

```bash
cp .env.example .env                    # secrets locaux ; COMPOSE_PROFILES=full,traffic par défaut
docker compose up -d --build            # simulateur → Kafka → backend → SSE → frontend
# → http://localhost:8080
```

Avec la supervision (Prometheus, Alertmanager et Grafana) : mettre `COMPOSE_PROFILES=full,monitoring` dans `.env`, ou passer
`--profile full --profile monitoring`. Grafana : http://localhost:3000 (utilisateur `admin`, mot de passe `GRAFANA_PASSWORD`) ; Alertmanager : http://localhost:9093.

![Tableau de bord Grafana](img/grafana.png)

*Tableau de bord provisionné, sur la pile en fonctionnement avec le simulateur (80 événements par seconde).*

## Profils

| Profil | Services | Usage |
|---|---|---|
| `full` | `simulator`, `kafka`, `kafka-init`, `postgres`, `backend`, `frontend-live` | Pile applicative complète. Les événements sont **simulés** (marqués `simulated: true`) |
| `monitoring` | `prometheus`, `alertmanager`, `grafana` | Métriques, 18 alertes acheminées, tableaux de bord (`supervision-gares` et `collecteur-trafic` ; découverte DNS automatique de `collector:8082` quand le profil `traffic` est actif). À combiner avec `full` |
| `auth` | `keycloak` | Keycloak (OIDC) de développement, royaume `supervision` importé. Avec `SUPERVISION_PROFILE=auth`, la connexion devient obligatoire pour le backend. À combiner avec `full` |
| `traffic` | `collector` | Trafic routier **réel** : flux ouverts Bison Futé – DIR (réseau non concédé) vers Kafka, topics préfixés `tra.` ([sources](sources-trafic.md), [ADR](adr/0001-trafic-multi-sources.md)). Demande un accès à Internet ; à combiner avec `full`. Activé par `.env.example` |
| `mcp` | `mcp-anomalies` | Serveur MCP : un agent déclare les anomalies des gares (`docs/mcp-anomalies.md`). À combiner avec `full` (Kafka), et avec `auth` + `MCP_SECURITY_ENABLED=true` pour exiger un jeton |
| `demo` | `frontend` | Interface seule, flux simulé dans le navigateur, sans backend (bandeau « données simulées »). Exclusif avec `full` : même port |
| `infra` | `kafka`, `kafka-init`, `postgres` | Développer le backend ou le simulateur hors conteneur (`localhost:29092`, `localhost:5432`) |
| `tiles` | `tiles` (tâche ponctuelle) | Produire le fond de carte et le graphe routier |

`--profile` sur la ligne de commande **remplace** `COMPOSE_PROFILES` : `docker compose --profile demo up -d` ne démarre que la démonstration.

## Ports

| Port | Service | Exposition |
|---|---|---|
| 8080 | Frontend (nginx : application, tuiles, relais de l'API et du SSE) | `127.0.0.1` |
| 8180 | Keycloak (profil `auth`) | `127.0.0.1` |
| 8090 | Serveur MCP des anomalies (profil `mcp`) | `127.0.0.1` |
| 3000 | Grafana | `127.0.0.1` (`GRAFANA_BIND=0.0.0.0` pour l'ouvrir) |
| 8081 | API du backend, Actuator (`/actuator/health`, `/actuator/prometheus`) | `127.0.0.1` |
| 9090 | Prometheus | `127.0.0.1` |
| 9093 | Alertmanager (profil `monitoring`) | `127.0.0.1` |
| 29092 | Kafka, listener externe | `127.0.0.1` |
| 5432 | PostgreSQL | `127.0.0.1` |

Les ports se changent dans `.env` (`FRONTEND_PORT`, `BACKEND_PORT`, `KAFKA_EXTERNAL_PORT`, `POSTGRES_PORT`, `PROMETHEUS_PORT`, `ALERTMANAGER_PORT`, `GRAFANA_PORT`).
Entre conteneurs, les services se joignent par leur nom (`kafka:9092`, `postgres:5432`, `backend:8080`) ; `KAFKA_SHARED_BOOTSTRAP_SERVERS` remplace `kafka:9092` (voir [Kafka partagé](#kafka-partagé-kafka-sql-explorer)).

Pour partager explicitement le frontend sur le réseau, définir `FRONTEND_BIND=0.0.0.0`, activer l'authentification
et configurer les URL publiques pour l'adresse réellement utilisée. Le défaut local s'applique aux deux modes
`full` et `demo`. Un ancien conteneur publié sur toutes les interfaces est recréé avec cette liaison au prochain `up`.

## Kafka partagé (Kafka SQL Explorer)

`compose.kafka-partage.yaml` branche la pile sur le Kafka d'une autre pile Docker Compose au lieu de démarrer le sien
([ADR 0001](adr/0001-trafic-multi-sources.md), D4) : `kafka` n'est pas démarré, `kafka-init` crée `toll-events` et les
topics `tra.*` sur le broker partagé, et le backend, le simulateur, le collecteur et le serveur MCP le rejoignent sur son
réseau. Deux variables, sans défaut : `KAFKA_SHARED_NETWORK` (le réseau Docker du broker, qui doit déjà exister) et
`KAFKA_SHARED_BOOTSTRAP_SERVERS` (son adresse sur ce réseau, celle qu'il annonce aux conteneurs). Hors de cet overlay,
`KAFKA_SHARED_BOOTSTRAP_SERVERS` remplace aussi `kafka:9092` dans `compose.yaml`.

```bash
# Kafka de la démo de Kafka SQL Explorer (./demo.sh) : réseau <projet>_default, listener interne kafka:29092.
KAFKA_SHARED_NETWORK=kafka-explorer-demo_default KAFKA_SHARED_BOOTSTRAP_SERVERS=kafka:29092 \
FRONTEND_PORT=8070 BACKEND_PORT=8071 \
  docker compose -p autoroutes-partage -f compose.yaml -f compose.kafka-partage.yaml --profile full --profile traffic up -d --build
```

Le lanceur de démonstration de Kafka SQL Explorer le fait seul (`./demo-menu.sh`, ou `./demo.sh --autoroutes`). Avec
`compose.yaml` ou `compose.hub.yaml` (image `collector` publiée sur Docker Hub). Arrêter cette pile avant celle qui
porte le réseau, sinon Docker refuse de le supprimer.

## Configuration (`.env`)

| Variable | Rôle | Défaut |
|---|---|---|
| `COMPOSE_PROFILES` | Profils démarrés par `docker compose up` | `full,traffic` |
| `POSTGRES_PASSWORD` | Mot de passe PostgreSQL | `changez-moi` |
| `GRAFANA_PASSWORD` | Mot de passe de `admin` dans Grafana | `changez-moi` |
| `FRONTEND_BIND` | Adresse d'écoute du frontend ; `0.0.0.0` pour un partage réseau explicite | `127.0.0.1` |
| `SIMULATOR_RATE` | Événements simulés par seconde | `80` |
| `TRAFFIC_TOPIC_PREFIX` | Préfixe des topics de trafic, sur le Kafka partagé avec Kafka SQL Explorer ; `kafka-init` crée les topics avec ce préfixe | `tra.` |
| `TRAFFIC_DIR_QTV_ENABLED`, `TRAFFIC_DIR_EVENTS_ENABLED` | Sources de trafic QTV-DIR (vitesses, débits) et Événementiel DIR. `false` : aucune requête vers la source, annoncée `DISABLED` | `true` |
| `TRAFFIC_DIR_EVENTS_DIRIF_ENABLED`, `TRAFFIC_DIR_TRAFICOLOR_ENABLED` | Sources DIR optionnelles (Événementiel DIR Île-de-France et Traficolor DIR). `false` : aucune requête vers la source, annoncée `DISABLED` | `false` |
| `TRAFFIC_DIR_EVENTS_DIRIF_URL` | URL du répertoire Événementiel DIR Île-de-France lorsque `TRAFFIC_DIR_EVENTS_DIRIF_ENABLED=true` | `…/Evenementiel-DIR/grt/DIRIF/` |
| `TRAFFIC_DIR_TRAFICOLOR_URL` | URL de l'agglomération Traficolor DIR lorsque `TRAFFIC_DIR_TRAFICOLOR_ENABLED=true` (ex. `…/TRAFICOLOR-DIR/TraficLyon/`) | `…/TraficLyon/` |
| `TRAFFIC_MIN_CONFIDENCE` | Seuil minimal de confiance du rattachement station → tronçon dans le backend | `0.7` |
| `DB_POOL_SIZE` | Taille maximale du pool HikariCP du backend | `20` |
| `SIMULATOR_SILENT_STATIONS`, `SIMULATOR_SILENT_AFTER` | Scénario de panne : gares logiques (`GL-…`, séparées par des virgules) qui cessent d'émettre après le délai donné (`90s`), y compris comme entrée d'un trajet. Elles passent ensuite `STALE` dans `etat_gare`. Une gare inconnue du référentiel fait refuser le démarrage | vide, `0s` |
| `VITE_BASEMAP_URL`, `VITE_MOTORWAYS_URL`, `VITE_GLYPHS_URL`, `VITE_SPRITE_URL` | Ressources cartographiques, **intégrées au frontend à la construction**. Vides = fond neutre sans libellés | tuiles locales (`/tiles/…`) |
| `SUPERVISION_PROFILE` | `auth` : connexion OIDC obligatoire (profil Spring `auth`). Vide : sans authentification | vide |
| `KEYCLOAK_ADMIN_PASSWORD`, `SUPERVISION_CLIENT_SECRET`, `KEYCLOAK_VIEWER_PASSWORD`, `KEYCLOAK_ADMIN_USER_PASSWORD` | Secrets de Keycloak et des utilisateurs de développement `viewer` et `admin` | `changez-moi` |
| `ASSIGNMENT_GRAPH_FILE` | Graphe routier (chemin dans le conteneur, ex. `/app/graph/graph-AAAAMMJJ.json`) : active la charge estimée des tronçons. Vide = inactive | vide |
| `PROTOMAPS_BUILD` (défaut `latest` : le build le plus récent ; ou une date AAAAMMJJ), `TILES_BBOX`, `TILES_MAXZOOM`, `OSM_MODE`, `REGION_JOBS` | Profil `tiles`. `TILES_MAXZOOM` : 12 par défaut (**retenu**, 1,2 Go) ; 14 donne environ 4,9 Go. `OSM_MODE` : `single` (Geofabrik) ou `regions` (22 extraits d'OpenStreetMap France, `REGION_JOBS` téléchargements en parallèle) | voir ci-dessous |
| `ALERTMANAGER_PORT` | Port publié d'Alertmanager (profil `monitoring`) | `9093` |

**Tous les mots de passe ont une valeur de développement par défaut (`changez-moi`)** : un ancien `.env` auquel manque une variable ne bloque plus le démarrage. Conséquence : un secret oublié reste silencieusement `changez-moi`. Hors poste de développement, définir explicitement `POSTGRES_PASSWORD`, `GRAFANA_PASSWORD`, `KEYCLOAK_ADMIN_PASSWORD`, `SUPERVISION_CLIENT_SECRET`, `KEYCLOAK_VIEWER_PASSWORD` et `KEYCLOAK_ADMIN_USER_PASSWORD` (voir `.env.example`), et ne jamais exposer Grafana, Keycloak ou le frontend à un réseau non fiable avec les valeurs par défaut.

## Fond de carte

Sans tuiles, définir les quatre variables `VITE_*` vides dans `.env` (fond neutre). Pour produire le fond (accès Internet requis) :

```bash
# Par défaut, le build Protomaps le plus récent publié ; pour en figer un : echo "PROTOMAPS_BUILD=20261021" >> .env
docker compose --profile tiles build tiles
docker compose --profile tiles run --rm tiles          # écrit cartographie/out/tiles et cartographie/out/basemaps-assets
# retirer les VITE_* vides de .env, puis reconstruire le frontend :
docker compose up -d --build frontend-live
```

`tiles` est une tâche ponctuelle : `up -d --build` la lance en arrière-plan sans attendre la fin
de la génération. Utiliser `run --rm tiles` pour voir sa progression et son éventuel échec.
Pour diagnostiquer un lancement détaché : `docker compose --profile tiles ps -a` puis
`docker compose --profile tiles logs --tail=100 tiles`. Une sortie 0 indique une fin normale ;
le frontend attend les fichiers PMTiles, les polices et les sprites produits, pas un serveur `tiles` permanent.

Sous Windows, créer les dossiers de sortie depuis PowerShell avant le premier lancement, notamment
si Docker signale `mkdir ... File exists` alors que le dossier est absent dans l’Explorateur :

```powershell
New-Item -ItemType Directory -Force -Path cartographie/out/tiles,cartographie/out/basemaps-assets,cartographie/out/graph,cartographie/work
```

**Sans produire soi-même : tuiles générées par la CI.** Le workflow « Tuiles et graphe routier » (`.github/workflows/tuiles.yml`) produit chaque mois (le 3, et à la demande) le fond avec le **dernier build Protomaps disponible**, les tronçons, le graphe et les polices, exécute la chaîne dans l'image `cartographie/Dockerfile` puis `cartographie/verify_tiles.py` (en-têtes PMTiles, zoom, taille, graphe, **au moins 90 % des gares rattachées à moins de 500 m d'un nœud**, polices et sprites complets), et publie une release `tuiles-AAAAMMJJ` (fichiers, `manifest.json` de traçabilité, `SHA256SUMS`). Pour les installer :

```bash
scripts/fetch_tiles.sh                  # la plus récente, dans cartographie/out ; ou : scripts/fetch_tiles.sh tuiles-20261023
```

Sous PowerShell sans Bash, le [guide Docker Hub](dockerhub.md#installer-les-données-publiées-sans-les-régénérer)
fournit les commandes `gh release download`, la vérification SHA-256 et l’installation des fichiers.
Le fond publié du 23 octobre 2026 a été contrôlé le 29 octobre : archives et graphe valides,
99,4 % des gares rattachées au graphe, tuiles servies en HTTP 206 et rendu confirmé dans le navigateur.

Lancement à la demande (onglet Actions → « Tuiles et graphe routier » → Run workflow) : `build` (`latest` ou une date), `osm_mode` (`single` ou `regions`), `maxzoom` (12 par défaut : au-delà d'environ 1,9 Go le fichier ne tient plus dans une release, le contrôle le signale), `publish`. Les données dérivées d'OpenStreetMap restent sous ODbL (voir [architecture et données](architecture.md#observations-et-estimations)).

Le dossier `cartographie/out/` est monté en lecture seule dans nginx : les tuiles sont servies par requêtes HTTP Range, sans serveur de tuiles.

La même tâche produit le **graphe routier** (`cartographie/out/graph/graph-AAAAMMJJ.json`). Pour activer la charge estimée des tronçons, indiquer son chemin dans le conteneur du backend, qui monte `cartographie/out/graph` en lecture seule sur `/app/graph` :

```bash
echo "ASSIGNMENT_GRAPH_FILE=/app/graph/graph-20261022.json" >> .env   # nom du fichier produit
docker compose up -d backend
```

**Réseau d'entreprise qui intercepte le TLS** : la construction de l'image échoue avec `tls: failed to verify certificate: x509: certificate signed by unknown authority` (modules Go de `pmtiles`). Déposer le certificat racine du proxy, en PEM avec l'extension `.crt`, dans `cartographie/ca/` (jamais versionné, voir son `README.md`) puis `docker compose --profile tiles build tiles` : il est installé dans les deux étapes de l'image avant tout téléchargement. Si le proxy est aussi obligatoire pour sortir (pas d'accès direct), passer ses adresses en `--build-arg HTTPS_PROXY=… --build-arg HTTP_PROXY=…` à la construction.

Si Geofabrik n'est pas joignable, `OSM_MODE=regions` télécharge les 22 extraits régionaux d'OpenStreetMap France (`REGION_JOBS` en parallèle), les filtre aux autoroutes puis les supprime. Les polices et sprites viennent de GitHub Pages (`ASSETS_BASE_URL`). Le fond est produit jusqu'à **z12** (1,2 Go), niveau retenu ; `TILES_MAXZOOM=14` donne environ 4,9 Go. Ces tailles décrivent un jeu cartographique ; les mesures de performances suivent le [protocole dédié](performance.md).

## Images publiées (Docker Hub)

La CI génère désormais la carte complète avec `cartographie/build.sh` (dernier Protomaps,
fond France z12 et autoroutes OSM), puis la vérifie avec `verify_tiles.py`. Le job `carte-images`
transmet un artefact unique aux constructions et à la publication de cette même exécution.
L'image frontend de production embarque les PMTiles, les polices, les sprites
et le manifeste `/cartography-manifest.json`. Le backend embarque le graphe correspondant, activé sur
`/app/bundled-graph/graph.json`. Les contrôles de publication exigent une carte valide : aucun fond vide
n'est substitué si la génération échoue. La génération complète allonge donc la CI et dépend des sources externes.

`compose.hub.yaml` retire les montages cartographiques locaux pour rendre visibles ces fichiers.
`compose.yaml` conserve son fonctionnement local avec données montées. Pour désactiver le graphe
embarqué, définir explicitement `ASSIGNMENT_GRAPH_FILE=` ; une variable absente utilise le graphe embarqué.
Les tags déjà publiés avant ce changement ne contiennent pas la carte : utiliser un nouveau tag.

Les images sont publiées par la CI dans **un seul dépôt**, `compagnonsdudev/autoroutes`, une famille de tags par image :

| Image | Tags | Plateformes |
|---|---|---|
| Backend | `backend-<version>` | amd64, arm64 |
| Simulateur | `simulator-<version>` | amd64, arm64 |
| Collecteur de trafic | `collector-<version>` | amd64, arm64 |
| Serveur MCP des anomalies | `mcp-anomalies-<version>` | amd64, arm64 |
| Interface de production (nginx, tuiles par défaut `/tiles/…`) | `frontend-<version>` | amd64, arm64 |
| Interface de démonstration (flux simulé, sans backend) | `frontend-demo-<version>` | amd64, arm64 |
| Chaîne cartographique (tuiles et graphe) | `cartographie-<version>` | amd64 |

`<version>` : `edge` pour les publications de `main` ; `1.2.3`, `1.2` et `latest` pour une version stable.
Pour figer toute la pile applicative, utiliser une version publiée avec `AUTOROUTES_TAG`, plutôt que le tag SHA partagé.
Exemple : `docker pull compagnonsdudev/autoroutes:backend-latest`.

**Publier une version** : `git tag v1.2.3 && git push origin v1.2.3`. La CI complète s'exécute, puis, seulement si « CI réussie » est verte, le job « Publication Docker Hub » construit et pousse les sept images. Jamais sur une pull request ni sur une autre branche que `main`.

**Mise en place (une fois)** : créer un jeton d'accès Docker Hub avec écriture sur `compagnonsdudev/autoroutes` (Docker Hub → Account settings → Personal access tokens), puis, dans GitHub → Settings → Secrets and variables → Actions, les secrets `DOCKERHUB_USERNAME` (le compte propriétaire du jeton) et `DOCKERHUB_TOKEN`. Sans eux, le job le signale par un avertissement et ne publie rien (la CI reste verte).

**Utiliser les images publiées** plutôt que les construire (Docker Compose ≥ 2.24.4) :

```bash
docker compose -f compose.hub.yaml --profile full --profile monitoring pull
docker compose -f compose.hub.yaml --profile full --profile monitoring up -d --wait     # AUTOROUTES_TAG=1.2.3 pour figer une version (défaut : latest)
```

`compose.hub.yaml` est une pile complète : frontend, backend, simulateur, Kafka,
initialisation des topics et PostgreSQL avec le profil `full`. Le profil `traffic`
ajoute le collecteur de trafic, `monitoring` ajoute Prometheus, Alertmanager et Grafana ;
`auth` ajoute Keycloak et `mcp` le serveur MCP (à combiner avec `full`). Les données
restent dans les volumes nommés. Les dépendances attendent les sondes de santé et
l’initialisation des topics.

Le fichier reprend les définitions de `compose.yaml` via `extends` : conserver le dépôt
et ses configurations locales. Il peut aussi rester utilisé avec l’ancienne commande
`-f compose.yaml -f compose.hub.yaml`. Il supprime les constructions locales.
L’image cartographique embarque ses scripts et
référentiels ; seuls `cartographie/out` et `cartographie/work` sont montés pour la tâche `tiles`.
Pour produire les tuiles avec la version sélectionnée (la version stable 0.3.0 inclut les scripts embarqués) :

```bash
docker compose -f compose.hub.yaml --profile tiles run --rm tiles
```

Limite : l'interface publiée embarque les adresses de tuiles par défaut ; pour d'autres adresses `VITE_*`, construire avec `compose.yaml` seul. Les images arm64 sont construites sans émulation pour la partie compilation (jar et fichiers statiques indépendants de l'architecture) ; l'image cartographique reste amd64.

Pour mettre à jour les images et diagnostiquer le lancement :

```bash
docker compose -f compose.hub.yaml --profile full --profile monitoring pull
docker compose -f compose.hub.yaml --profile full --profile monitoring up -d --wait
docker compose -f compose.hub.yaml --profile full --profile monitoring ps -a
docker compose -f compose.hub.yaml --profile full --profile monitoring logs --tail=100 backend kafka postgres
```

Répéter les profils facultatifs activés, notamment `mcp` et `auth`. Les volumes de données sont conservés
avec `down` ; **`down -v` supprime leurs données**. Une modification des mots de passe dans `.env`
ne met pas à jour les identifiants déjà persistés dans PostgreSQL ou Grafana.

## Durcissement et ressources

- Conteneurs applicatifs (`backend`, `simulator`, `collector`, `mcp-anomalies`, `frontend-live`, `frontend`) : système de fichiers racine en **lecture seule** (écritures dans `/tmp`), `no-new-privileges`, utilisateur non root pour le backend, le simulateur, le collecteur et le serveur MCP.
- Limites de mémoire : backend 1 Go (JVM à 75 %), simulateur 384 Mo, collecteur 512 Mo, serveur MCP 384 Mo, frontend 128 Mo, Kafka 1,5 Go (tas JVM `-Xms512m -Xmx768m`, sonde de santé bornée à `-Xms32m -Xmx64m`), PostgreSQL 1 Go (`/dev/shm` à 256 Mo), Prometheus et Grafana 512 Mo, Alertmanager 128 Mo. Utilisation mesurée avec 80 événements par seconde : backend ≈ 260 Mo, Kafka ≈ 500 Mo, simulateur ≈ 140 Mo, frontend ≈ 8 Mo.
- Journaux `json-file` en rotation (3 fichiers de 10 Mo).
- Ordre de démarrage garanti par `depends_on` + health checks (Kafka, PostgreSQL, backend, Prometheus, Alertmanager, Grafana, frontend) ; topics compactés `tra.*` réglés avec `segment.ms=3600000` et `min.cleanable.dirty.ratio=0.1`.
- Arrêt propre (`stop_grace_period`) : backend 45 s (fermeture des flux SSE puis écriture du point de reprise final), collecteur 40 s, Kafka et PostgreSQL 30 s, simulateur et serveur MCP 20 s.

## Provenance et disponibilité dans l'interface

Le bandeau distingue données simulées, observées, mixtes et provenance non vérifiée. « Temps réel » indique
la fraîcheur du transport, pas l'origine des événements. Les compteurs de provenance sont enregistrés avec
l'historique et le point de reprise ; la migration conserve les anciens chiffres sans leur attribuer une
origine inventée. Une période contenant des données antérieures à cette migration peut donc rester
« source non vérifiée ». Aucun historique existant n'est supprimé ou reclassé.

`GET /api/v1/capabilities` annonce la provenance de la fenêtre courante et l'état des tronçons
(`DISABLED`, `STARTING`, `READY`). L'interface actualise cette information automatiquement. Les séries par gare
ajoutent `nature` et `coverage.status` : `AVAILABLE` signifie que des points existent, sans garantir une période
complète ; `UNAVAILABLE` distingue l'absence de série d'une mesure à zéro. La relecture consulte séparément
`GET /api/v1/history/provenance?from=…&to=…` pour sa période et ses compteurs de début de journée.
La provenance des agrégats O/D SSE reste `UNKNOWN` ; elle n'est plus déclarée systématiquement `OBSERVED`.

## Supervision

- **Prometheus** collecte `backend:8080/actuator/prometheus` toutes les 15 s (et découvre `collector:8082` par DNS lorsque le profil `traffic` est actif, conservation 15 jours) et évalue les 17 règles d’alerte de `observability/prometheus/alerts.yml` : backend injoignable, données périmées, retard du watermark, rattrapage Kafka persistant, file de l'écrivain saturée, quarantaine > 1 %, entrée inconnue > 2 % des sorties, origine connue < 90 % ou écart de rapprochement O/D > 0,5 %, messages rejetés, point de reprise en échec ou ancien, tas JVM, clients SSE, santé des sources du collecteur.
- **Alertmanager** reçoit les alertes de Prometheus (`alerting` dans `prometheus.yml`) : regroupement par alerte, répétition toutes les 4 h (1 h pour `critical`), et `BackendDown` inhibe les autres alertes. **Aucun récepteur externe n'est configuré** : renseigner e-mail, webhook ou chat dans `observability/alertmanager/alertmanager.yml` (récepteur `equipe`), les secrets par `url_file` / `password_file` ; `docker compose restart alertmanager`.
- **Grafana** charge sa source de données et ses deux tableaux de bord provisionnés (`observability/grafana/dashboards/supervision.json` et `collecteur-trafic.json`, non modifiables depuis l'interface). Ces fichiers sont **générés** : modifier `observability/grafana/build_dashboard.py` puis `python3 observability/grafana/build_dashboard.py`.
- Métriques ajoutées pour l'exploitation : `toll_watermark_lag_seconds`, `toll_consumer_lag`, `toll_freshness_status` (0 LIVE, 1 RATTRAPAGE, 2 PÉRIMÉ), `toll_stations_stale`, `toll_checkpoint_age_seconds`, `toll_checkpoint_bytes`, `toll_events_rejected_total{reason}`, en plus de `toll_events_total{result}`, `toll_od_total{status}`, `toll_od_origin_known_ratio`, `toll_od_reconciliation_gap_ratio`, `toll_writer_queue`, `toll_dedup_entries`, `sse_clients`.
- Vérification automatique : `scripts/verify_observability.py` contrôle les cibles, qu'Alertmanager est joint par Prometheus, les 17 règles et que chaque panneau reçoit des données (exécuté par la CI).

## Données et maintenance

### Secrets déjà persistés

Modifier `.env` ne change pas automatiquement le mot de passe d'une base PostgreSQL déjà initialisée ni celui
de l'administrateur stocké dans Grafana. Les sondes `pg_isready` et `/api/health` peuvent rester vertes alors
que les identifiants applicatifs sont refusés. Le lanceur teste donc une vraie connexion PostgreSQL par TCP
et l'accès authentifié à `/api/user` de Grafana, sans afficher les secrets.

En cas d'échec, retrouver le secret existant et le reporter dans `.env`, puis relancer le lanceur. Si le secret
est perdu, effectuer une récupération administrateur contrôlée après sauvegarde : connexion locale à PostgreSQL
avec `docker compose exec postgres psql -U supervision -d supervision`, puis commande interactive
`\password supervision` ; pour Grafana, utiliser sa procédure de réinitialisation administrateur avec
`docker compose exec grafana grafana cli admin reset-admin-password --help` pour connaître les options de la
version installée. Saisir un nouveau secret uniquement dans une session administrateur maîtrisée, puis l'aligner
dans `.env`. **Le lanceur ne réinitialise aucun mot de passe et ne supprime aucun volume.** Ne pas utiliser
`docker compose down -v` pour résoudre un problème d'identifiants : cette commande supprime les données.

```bash
docker compose ps                                   # état et santé
docker compose logs -f backend                      # journaux
docker compose restart backend                      # redémarrage : reprise depuis le point de reprise, sans double comptage
docker compose down                                 # arrêt, données conservées (volumes kafka-data, postgres-data, …)
docker compose down -v                              # arrêt ET suppression des données
docker compose exec -T postgres pg_dump -U supervision supervision > sauvegarde.sql      # sauvegarde de la base
curl -s localhost:8081/api/v1/diagnostic | python3 -m json.tool                          # retard, quarantaine, rejets
```

Après `down -v`, le backend repart sans point de reprise : il relit Kafka depuis minuit (heure de Paris).

## Flux suivant les routes

Le [guide de la carte du trafic](animation-trafic.md) rassemble la lecture des itinéraires, les niveaux de zoom,
la suspension sur données périmées, l'échelle de couleur stable et les scénarios de vérification.

Le frontend demande `GET /api/v1/od?includeRoutes=true` au niveau **Gares**. Si le graphe contient la géométrie complète,
les flux et leurs tirets suivent l'itinéraire estimé le plus rapide. Le volume garde sa provenance ; le champ facultatif
`flows[].route` porte séparément `nature: ESTIMATED`, `graphVersion`, `algorithm` et `coordinates` (positions WGS84
dans l'ordre origine → destination). Seuls les flux déjà filtrés et diffusables sont enrichis ; la lecture enrichie est
limitée à 500 flux et conserve l'indicateur `truncated`. Sans ce paramètre, le contrat JSON précédent est conservé.

La chaîne `cartographie/prepare_motorways.py` ajoute désormais `coordinates` à chaque arête, y compris les courbes
intermédiaires, dans son sens de circulation. Pour activer le rendu sur une installation existante :

1. Régénérer le graphe avec la chaîne cartographique décrite plus haut. Les graphes anciens restent compatibles pour
   les charges, mais leurs seules extrémités ne suffisent pas à dessiner les routes.
2. Renseigner `ASSIGNMENT_GRAPH_FILE=/app/graph/graph-AAAAMMJJ.json` avec le nouveau fichier, puis reconstruire et
   redémarrer le backend et le frontend depuis les sources modifiées.
3. Afficher les flux et sélectionner une autoroute. La liste distingue **Itinéraire estimé** et **Liaison schématique**.

Le détail s'adapte au zoom : avant le niveau 6, les flux sont statiques, plus fins et plus discrets ; de 6 à 8,
seuls les flux moyens et forts de l'axe choisi sont animés ; à partir de 8, les petits flux le sont aussi.
Les tracés et les volumes restent disponibles à tous les niveaux.

En direct, les tirets se figent pendant une coupure, un rattrapage, une péremption signalée par le serveur ou une erreur
de lecture O/D. Les dernières valeurs, les géométries et l'heure des données sont conservées. Après reconnexion,
une nouvelle confirmation de fraîcheur est nécessaire ; la reprise conserve la phase des tirets. Le délai de détection
d'un flux SSE silencieux reste celui du client existant (45 secondes sans message). Le mouvement réduit et la qualité
adaptative continuent de s'appliquer.

Sans géométrie complète, sans chemin ou sans rattachement au graphe, le flux conserve un arc schématique : aucun
raccord routier n'est inventé. Les vues par département, la démonstration sans backend et la relecture historique
conservent leurs arcs ; un graphe actuel ne prétend pas décrire le réseau à une date passée.

Vérification navigateur isolée : `cd frontend` puis `npm run e2e:routes` (Chromium Playwright installé).
Elle construit le frontend de production, fournit une API et un flux SSE de test et vérifie le tracé routier, les niveaux
de zoom, le gel pendant les interruptions, la confirmation après reconnexion et le repli schématique.

## Limites connues

- Kafka est un nœud unique (KRaft, facteur de réplication 1) et les liaisons sont en clair : adapté au développement et à la démonstration, pas à la production telle quelle.
- **Authentification** : sans `SUPERVISION_PROFILE=auth`, le frontend et l'API sont ouverts à qui joint le port 8080 (démonstration, développement). Avec le profil, la connexion OIDC est obligatoire (voir [exploitation et limites](architecture.md#exploitation-et-limites)). Grafana n'est joignable que depuis la machine par défaut.
- Alertmanager (port 9093, `ALERTMANAGER_PORT`) regroupe les alertes (4 h de répétition, 1 h pour `critical`) et inhibe les autres alertes quand `BackendDown` est actif ; **aucun récepteur externe n'est configuré** : renseigner e-mail, webhook ou chat dans `observability/alertmanager/alertmanager.yml` (récepteur `equipe`, secrets via `url_file`/`password_file`).
- Les sauvegardes de volumes et la rotation des secrets ne sont pas automatisées.
- **Grafana est sous licence AGPL-3.0** (Prometheus : Apache-2.0). L'usage interne sans modification n'impose rien de particulier ; distribuer une version modifiée ou l'offrir en service à des tiers déclenche des obligations : à valider avec le service juridique avant tout autre usage. Le profil `monitoring` est optionnel.
- La CI génère la carte complète pour les images ; le workflow de tuiles reste disponible pour les releases de données mensuelles ou manuelles. Derrière un proxy TLS d’entreprise, installer le certificat dans `cartographie/ca/` avant une construction locale ; `OSM_MODE=regions` permet d’utiliser les extraits OpenStreetMap France si Geofabrik est inaccessible.
- Les images Docker Hub sont préconstruites ; les réglages frontend `VITE_*` nécessitent une construction locale avec `compose.yaml` pour être modifiés.

## Lire les nouvelles courbes et choisir une version

Le [guide utilisateur](guide-utilisateur.md) décrit les compteurs du bandeau : débit par minute pour les entrées, sorties et passages, suivi local explicitement partiel pour les anomalies et les gares actives. L’historique de trafic est lu une fois par minute et suspendu quand l’onglet est masqué. Les protections de persistance, de concurrence et de fermeture SSE sont décrites dans [Performances](performance.md).

Les fonctionnalités présentes sur `main` arrivent dans les tags `*-edge` après publication CI. Pour les essayer avec les images Hub, définir `AUTOROUTES_TAG=edge` dans `.env`, puis relancer `pull` et `up -d --wait` avec les profils déjà utilisés. `latest` correspond au canal stable et ne garantit pas la présence d’une modification venant d’être fusionnée. Une construction locale depuis les sources utilise `compose.yaml`.

Le contenu de la page Docker Hub est versionné dans [sa présentation](dockerhub.md) et publié séparément des images. Son workflow de synchronisation et ses conditions d’accès sont documentés dans [CI](ci.md#présentation-docker-hub).
