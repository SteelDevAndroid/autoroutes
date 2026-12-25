# Intégration continue

Workflow : `.github/workflows/ci.yml`, déclenché à chaque pull request, à chaque poussée sur `main` et à la demande. Une nouvelle poussée sur une branche annule l'exécution précédente.

## Jobs

| Job | Ce qu'il vérifie | Durée indicative |
|---|---|---|
| **Backend** | `mvn verify` sous **Java 25** : tests unitaires (dont la vérification Spring Modulith des frontières entre modules) puis les tests d'intégration avec **Kafka et PostgreSQL réels** (Testcontainers) : déduplication, quarantaine, rejets, SSE avec reprise, historique identique au temps réel, flux O/D filtrés et rapprochés des sorties, charge estimée des tronçons sur un graphe de test, redémarrage sans double comptage | 5 à 8 min |
| **Simulateur** | `mvn verify` : contrat, système ouvert ou fermé, anomalies, modèle gravitaire et résilience Kafka | 2 min |
| **Collecteur de trafic** | `mvn verify` : parseurs DATEX II et normalisation champ par champ sur extraits réels enregistrés, règles des valeurs absentes, rejets en `.dlq`, requêtes conditionnelles bornées en taille, reprise et suspension d'une source en panne, source désactivée sans requête, chaîne jusqu'à Kafka embarqué. Aucun appel aux flux réels : les essais `@Tag("reseau")` sont exclus | 2 min |
| **Serveur MCP des anomalies** | `mvn verify` : tests (client MCP réel contre le serveur avec Kafka embarqué et backend factice : lecture par source, garde de version, relais du jeton, timeout JWK, résilience Kafka, refus sans publication, jeton et rôle exigés en mode sécurisé, catalogue des gares). Voir `docs/mcp-anomalies.md` | 2 min |
| **Frontend** | Typage strict, lint `typescript-eslint` en mode `strictTypeChecked`, tests Vitest (dont validité du style MapLibre, niveaux de zoom, fraîcheur, reprise sans saut et référence de couleur stable), builds de production et de démonstration. **E2E Playwright** démonstration/anomalies/apparence/recherche/trafic (`e2e/traffic.spec.ts` : mesures DIR, événements, écran Sources et couverture) : WebGL, plus de 600 gares, erreurs console, axe-core. Puis `npm run e2e:routes` : frontend de production avec API contrôlée et vrai flux HTTP SSE de test, itinéraires, zoom, péremption et confirmation après reconnexion | 4 à 6 min |
| **Tuiles et graphe routier** (workflow `tuiles.yml`, hors pull request) | Mensuel (le 3) et à la demande : image `cartographie/Dockerfile` construite puis **exécutée** (fond Protomaps `latest`, OSM, tronçons, graphe, polices), `verify_tiles.py` (zooms, taille, graphe, ≥ 90 % des gares rattachées), release `tuiles-AAAAMMJJ` avec `SHA256SUMS`. Installation : `scripts/fetch_tiles.sh` | 1 à 3 h |
| **Publication Docker Hub** | Après « CI réussie », sur `main` et sur les tags `v*` seulement : construit et pousse les 7 images (backend, simulateur, collecteur de trafic, serveur MCP, interface de production et de démonstration, chaîne cartographique) dans `compagnonsdudev/autoroutes`, tags `<image>-edge`, `<image>-sha-…` ou `<image>-1.2.3` / `-1.2` / `-latest`. Secrets `DOCKERHUB_USERNAME` et `DOCKERHUB_TOKEN` ; sans eux, avertissement et rien de publié. Détails : `docs/docker.md` | 10 à 15 min |
| **Régression visuelle** | Captures de l'interface HTML (panneau, légende, puces, tiroir ; jamais la carte) comparées aux références versionnées ; en cas d'écart, artefact `visuel-ecarts` (attendu, obtenu, différence). Exigé par « CI réussie » (premier passage vert sur la CI avec les références produites en local). Lancé à la demande avec `update_snapshots`, il régénère les références | 3 à 5 min |
| **Référentiel et cartographie** | Tests de `prepare_motorways.py`, `verify_tiles.py`, `official_concessions` et `rattacher_stations.py` (graphe synthétique) et tests Python de `scripts/` (artefacts cartographiques et banc SSE) ; **le référentiel versionné est régénéré par les scripts et comparé** (alias, cas à arbitrer et identifiants des gares logiques) : aucune dérive silencieuse | 1 min |
| **Supervision** | `promtool check config` sur la configuration et les 18 règles d'alerte Prometheus, `promtool test rules` sur leurs scénarios, `amtool check-config` sur Alertmanager ; les 2 tableaux de bord Grafana (`supervision` et `collecteur-trafic`) sont **régénérés par leur script puis comparés** aux fichiers versionnés | 1 min |
| **Scripts shell** | `shellcheck` sur `cartographie/build.sh`, `scripts/perf_history.sh` et `scripts/fetch_tiles.sh` | < 1 min |
| **Images Docker** | `docker compose config` pour les profils (`demo`, `infra`, `full`, `monitoring`, `auth`, `tiles`, `traffic`, `mcp`) et les surcharges `compose.hub.yaml` / `compose.kafka-partage.yaml` ; construction complète des images backend, simulateur, collecteur, serveur MCP, frontend (démonstration et production) et chaîne cartographique (cache GitHub Actions) | 5 à 10 min |
| **E2E chaîne complète et supervision** | Profils `full`, `monitoring` et `mcp` démarrés de zéro (simulateur → Kafka → backend → SSE → nginx, plus Prometheus, Grafana et le serveur MCP), puis les scénarios navigateur (dont `/api/v1/traffic/*` et Sources dans `e2e/live.spec.ts`) et le scénario agent (`e2e/agent.spec.ts` : un client MCP déclare une anomalie, la voit dans la fiche avec sa source, puis la lève) : données réelles sans bandeau de simulation, **latence de bout en bout p95 ≤ 3 s**, relecture puis retour au direct, courbe aujourd'hui / J-7, flux O/D (niveau département, seuil, écart de rapprochement ≤ 0,5 %). Ensuite `scripts/verify_observability.py` : cibles Prometheus saines, Alertmanager joint, 18 règles chargées, aucune alerte critique, **chaque panneau Grafana alimenté** | 10 à 15 min |
| **E2E authentification OIDC** | Profils `full`, `auth` et `mcp` sécurisé (Keycloak réel) : API en 401 sans session, connexion par le navigateur, accès aux données, lecteur refusé en administration (403), administrateur refusé sans jeton CSRF puis accepté (202), déconnexion. Puis l'agent : 401 sans jeton, jeton client credentials relayé au backend (chaîne Bearer), anomalie visible dans la fiche du compte `viewer` | 8 à 12 min |
| **CI réussie** | Agrège tous les jobs ci-dessus ; échoue si l'un n'est pas en succès (y compris « skipped ») | quelques secondes |

En cas d'échec, les rapports de tests, les captures et les journaux des services sont déposés en artefacts (7 jours).

## Carte embarquée dans les images Docker

Sur pull request, le job `carte-images` recherche un artefact issu d’une exécution réussie de `main`, âgé de moins de trois jours et dont les entrées cartographiques sont identiques (`scripts/ci_map_artifact.py`). Il le télécharge et le vérifie à nouveau. Si cet artefact manque, est incompatible ou invalide, le job régénère le jeu complet. Les poussées sur `main`, tags et lancements manuels régénèrent les données.

Le jeu comprend le fond France Protomaps z12, les autoroutes OSM, le graphe avec géométrie, les polices et les sprites. La chaîne exécute `cartographie/verify_tiles.py`. Le délai maximal du job est de 300 minutes ; les téléchargements externes et l’espace disque rendent la génération plus coûteuse que les tests unitaires.

L'artefact `carte-images` (3 jours, sans recompression) est transmis au job Docker puis à la publication.
Les cibles Docker `with-map` consomment cet artefact via le contexte BuildKit nommé `cartography`.
Le frontend et le backend publiés partagent ainsi exactement le même jeu de données ; les constructions
locales par défaut conservent leurs images légères et les montages de `compose.yaml`.

`scripts/verify_bundled_map.py` démarre l'image frontend finale sans volume et vérifie les réponses HTTP 206
des deux archives PMTiles, les polices, les sprites et le manifeste. Il compare aussi le graphe et le manifeste
du backend aux sorties générées et contrôle le chemin activé dans l'image. `compose.hub.yaml` doit laisser
ces fichiers visibles. Le point de contrôle `CI réussie` inclut la génération et ces vérifications ; la publication
Docker Hub réutilise l'artefact validé, sans nouvelle génération.

## Reproduire en local

```bash
# Backend (Docker requis pour les tests d'intégration) et simulateur
( cd backend   && mvn -B verify )
( cd simulator && mvn -B verify )
( cd collector && mvn -B verify )   # essai manuel contre les flux réels : mvn test -Dgroups=reseau -DexcludedGroups=
( cd mcp-anomalies && mvn -B verify )

# Frontend
( cd frontend && npm ci && npx tsc -b && npx eslint . && npx vitest run && npx playwright install chromium && npx playwright test e2e/demo.spec.ts e2e/anomalies.spec.ts e2e/appearance.spec.ts e2e/search-popover.spec.ts e2e/contextual-workspace.spec.ts e2e/traffic.spec.ts && npm run e2e:routes )

# Référentiel et cartographie
pip install -r scripts/requirements.txt
( cd cartographie && python -m unittest -v test_prepare_motorways )
python scripts/analyse_referentiel.py && git status --short referentiel   # doit être propre

# Chaîne complète
cp .env.example .env    # mots de passe locaux ; variables VITE_* vides sans tuiles ; COMPOSE_PROFILES=full,monitoring
docker compose up -d --build
E2E_LIVE=1 E2E_BASE_URL=http://localhost:8080 npx playwright test e2e/live.spec.ts   # depuis frontend/
GRAFANA_PASSWORD=changez-moi python3 scripts/verify_observability.py
```

Le [guide de la carte du trafic](animation-trafic.md#vérifier-les-changements) précise les assertions du scénario
itinéraires/zoom/fraîcheur et la différence avec les tests de la chaîne complète. Les tests visuels Docker ciblés sur
les légendes se lancent depuis `frontend` avec `npm run e2e:visual:docker -- --grep légende`.

## Protection de branche recommandée

Dans *Settings → Branches → Branch protection rules* pour `main` :
- exiger une pull request avant fusion ;
- exiger le contrôle d'état **« CI réussie »** (c'est le seul à déclarer : il dépend de tous les autres, une modification de la liste des jobs n'oblige donc pas à reconfigurer la protection) ;
- exiger que la branche soit à jour avant fusion.

## Dépendances

`.github/dependabot.yml` : mises à jour hebdomadaires pour Maven (`backend`, `simulator`, `collector`, `mcp-anomalies`, avec regroupement Spring), npm (`frontend`, outillage de développement regroupé), les Dockerfiles (`frontend`, `backend`, `simulator`, `collector`, `mcp-anomalies`, `cartographie`) et les actions GitHub.

## État de référence et preuves

La [CI de la PR #54](https://github.com/SteelDevAndroid/autoroutes/actions/runs/41988187857), vérifiée le 5 novembre 2026, a validé les nouvelles courbes du bandeau ainsi que tous les contrôles requis. Elle constitue une preuve datée, pas le statut garanti d’une modification ultérieure. Pour une livraison, consulter le contrôle « CI réussie » du commit exact.

Les quantités de tests évoluent : les rapports Maven, Vitest et Playwright de l’exécution concernée font foi. Les tests de routes vérifient aussi la visibilité des courbes et le bandeau sur mobile. Les captures visuelles ciblent l’interface HTML et excluent le rendu variable de la carte WebGL. Un scénario conditionnel marqué ignoré ne constitue pas une preuve de la fonctionnalité correspondante.

Le seuil p95 ≤ 3 s concerne le scénario SSE exécuté dans les conditions du banc ; il ne démontre pas une capacité universelle à 500 clients ni une fréquence d’images garantie. Voir le [protocole de performances](performance.md).

## Présentation Docker Hub

Le workflow `.github/workflows/dockerhub-description.yml` publie `docs/dockerhub.md` lors de sa modification sur `main`, ainsi que lors d’une modification du workflow lui-même. Un lancement manuel est accepté uniquement sur `main`. Il ne s’exécute pas sur pull request et ne publie aucune image.

Il utilise les secrets existants `DOCKERHUB_USERNAME` et `DOCKERHUB_TOKEN`, exige leur présence et met à jour uniquement `compagnonsdudev/autoroutes`. L’action de publication est figée sur un commit. Le texte doit rester sous 25 000 octets et utiliser des liens absolus ; la description courte est limitée à 100 octets. Une lecture publique après publication compare le texte distant au fichier et fait échouer le job si la synchronisation n’est pas effective.

Si Docker Hub refuse la modification avec 401/403, vérifier les droits de modification de la description du dépôt : un jeton capable de pousser une image ne garantit pas cette autorisation. Le workflow ne crée aucun jeton et n’élargit aucun droit automatiquement.
