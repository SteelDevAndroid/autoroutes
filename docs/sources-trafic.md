# Sources de trafic routier : inventaire (phase 4, étape 1)

Inventaire en lecture seule des flux candidats à la [phase 4](../prompts/phase-4-trafic-multi-sources.md). Aucun code de
production n'est ajouté à cette étape. Relevés faits le **4 décembre 2026, de 12 h 09 à 12 h 27 UTC**, depuis
un poste sans identifiants.

Convention : **F** = fait vérifié (avec sa source), **H** = hypothèse (avec son impact si elle est fausse),
**D** = décision (à prendre par qui). Les heures des fichiers publiés sont en heure de Paris (UTC+1), celles des
en-têtes HTTP en UTC.

## Synthèse

1. **F** Les trois flux libres DIR (QTV, Traficolor, Événementiel) répondent sans identifiant, en DATEX II 2.x, et
   transport.data.gouv.fr ne fait que **pointer vers les mêmes URL** `tipi.bison-fute.gouv.fr` : une source, pas deux.
2. **F** QTV-DIR publie **1 361 à 1 371 stations** selon le relevé, débit et vitesse uniquement : **aucun taux d'occupation** dans le document,
   contrairement à ce qu'annonce la page Bison Futé.
3. **F** Chaque relevé contient entre 90 et 134 vitesses et entre 84 et 88 débits avec `numberOfInputValuesUsed="0"`,
   presque toujours valant `0`. **H** Ce sont des absences de mesure, que le parseur devra rendre `null` (règle 3).
4. **F** Seules **739 stations sur 1 364** ont des coordonnées dans le référentiel `refDir.csv`, dont l'en-tête annonce
   20 colonnes pour 19 champs par ligne.
5. **F** Le trafic des sociétés concessionnaires (SCA) est en **accès restreint** : seul le « volume de trafic » y est
   annoncé, sur demande par courriel ; vitesses et temps de parcours SCA « ultérieurement ». Sans identifiants, aucune
   vitesse mesurée sur le réseau concédé.
6. **F** Waze for Cities est réservé aux agences publiques et aux exploitants routiers privés.

## 1. Flux libres DIR

### 1.1 QTV-DIR (vitesses et débits) — priorité 1

| | Constat | Statut |
|---|---|---|
| Point d'accès | `https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/QTV-DIR/` : `qtvDir.xml`, `refDir.csv`, `date.txt` | F (index Apache lu) |
| Taille | 1 417 703 et 1 424 020 octets ; **≈ 32 Ko** une fois compressé (`Content-Encoding: gzip` sur demande) | F (2 téléchargements) |
| Format | `d2LogicalModel modelBaseVersion="2"`, espace de noms `http://datex2.eu/schema/2/2_0`, `MeasuredDataPublication`, `updateMethod` = `snapshot`. Aucun `schemaLocation` : la version mineure (2.2.x) n'est pas déclarée | F |
| Contenu | 1 361 à 1 371 `siteMeasurements` selon le relevé (1 364 dans le premier), chacun avec un `TrafficFlow` (`vehicleFlowRate`, véh/h) et un `TrafficSpeed` (`speed`, km/h). Aucun `occupancy`, voie, sens ni classe de véhicule | F |
| Période | `subscriptionStartTime` 13:00, `subscriptionStopTime` et `measurementTimeDefault` 13:06 : période de 6 min, horodatée **en fin de période** ; un seul horodatage pour tout le document | F (2 relevés) |
| `publicationTime` | Égal au **début** de période (13:00), donc antérieur à la mesure : inutilisable comme heure de publication | F |
| Délai de publication | Fichier écrit à 13:05:36 pour la période close à 13:00, puis 13:11:46 pour 13:06 : ≈ 5 min 40 s après la fin de période | F |
| Fréquence observée | 4 publications : fichiers écrits à 13:05:36, 13:11:46, 13:17:32 et 13:23:35 (écarts 6 min 10 s, 5 min 46 s, 6 min 03 s), pour des périodes closes à 13:00, 13:06, 13:12 et 13:18 | F |
| Cache HTTP | `Last-Modified` et `ETag` présents ; `If-Modified-Since` et `If-None-Match` renvoient **304**. Ni `Cache-Control` ni `Expires` | F |
| Valeurs absentes | `numberOfInputValuesUsed="0"` accompagne presque toujours une valeur `0` (133 vitesses, 83 débits) ; 1 cas avec valeur non nulle pour chacun ; 15 vitesses et 6 débits à `0` avec des entrées non nulles | F (relevé 13:00) |
| Couverture | 10 DIR (DIRCE 298, DIRMED 192, DIRA 181, DIRN 161, DIRSO 128, DIRO 128, DIRNO 108, DIRCO 80, DIRE 72, DIRMC 16). **Aucune station DIR Île-de-France** | F (`refDir.csv`) |
| Licence | Licence Ouverte 2.0 (`lov2` sur transport.data.gouv.fr) ; la page Bison Futé parle de « licence opendata.fr » | F |

**H** Une valeur `0` avec `numberOfInputValuesUsed="0"` signifie « pas de mesure », pas une route vide.
*Impact si faux* : quelques vraies absences de trafic nocturne seraient affichées « non mesurées ». Règle proposée :
`numberOfInputValuesUsed="0"` ⇒ `null`, quelle que soit la valeur ; une vitesse à `0` avec un débit non nul ⇒ `null`
et motif dans le rapport. À valider au point d'arrêt 1.

**H** Les 15 vitesses à `0` avec des entrées non nulles sont des arrêts réels ou des capteurs défaillants : la source
ne permet pas de trancher. *Impact* : un faux « bouchon » affiché.

#### Référentiel `refDir.csv`

| | Constat | Statut |
|---|---|---|
| Forme | 111 Ko, ASCII, séparateur `;`, 1 364 lignes, `code_pme` unique ; même `Last-Modified` que `qtvDir.xml` (12:05:38 UTC). Il couvre exactement les stations du relevé contemporain, mais 6, 7 puis 1 stations des relevés suivants n'y figurent pas | F |
| Mise à jour | **H** Le référentiel est régénéré à chaque publication. *Impact si faux* : rattachement figé alors que des stations apparaissent ; il faudra le relire à chaque collecte et signaler les stations inconnues | H |
| En-tête | 20 noms (`code_pme;source;source_2;code_insee_commune;axe;…;code_traficolor`) pour **19 champs par ligne** | F |
| Alignement | Lu en retirant un nom de l'en-tête, les colonnes se lisent : axe (`A620`), PR et abscisse de début et de fin (`31PR1G;751`), sens (`SUD_NORD`, `W`/`Y`, `INTERIEUR`), longueur, voies, `x/y` de début et de fin, code Traficolor (`TO31`) | H — *impact si faux* : mauvais sens ou mauvais PR, donc mauvais rattachement. À confirmer auprès de l'éditeur ou par contrôle cartographique |
| Coordonnées | 739 stations avec `x/y` (DIRCE 206, DIRMED 192, DIRA 148, DIRSO 124, DIRCO 55, DIRMC 14). Plages x 403 174–918 171, y 6 245 771–6 636 990 : cohérent avec Lambert-93 (EPSG:2154), sud et centre de la France | F (valeurs) / H (système non déclaré) |
| Axes | 984 lignes avec un axe, 70 axes distincts, formats mêlés (`A0043` et `A43`). 39 autoroutes « A », dont `A7`, `A61`, `A62`, `A63`, `A64` | F |
| Sans position | 372 stations sans axe ni coordonnées ; 253 avec un axe mais sans coordonnées | F |

**F** Des stations DIR portent des numéros d'autoroutes en grande partie concédées (`A7`, `A61`…). **H** Elles sont
sur des sections non concédées (traversées d'agglomération). Conformément aux règles 4 et 5, le numéro seul ne
décidera jamais du réseau : le rattachement géométrique de l'étape 4 le fera.

### 1.2 Événementiel DIR — priorité 2

| | Constat | Statut |
|---|---|---|
| Point d'accès | `…/Evenementiel-DIR/grt/RRN/` : un fichier par mise à jour (`3714680.xml`, 4–20 Ko), `index.txt` (dernier numéro) et l'agrégat `content.xml` | F |
| Autres dossiers | `grt/DIRIF/`, `grt/CD22/` (non profilés) ; `cnir/` : récapitulatifs **HTML** (bouchons, chantiers, coupures), non retenus | F |
| Format | Enveloppe SOAP 1.2 autour de `d2LogicalModel modelBaseVersion="2"`, `SituationPublication`. Fichiers unitaires : `updateMethod` = `allElementUpdate` ; agrégat : `snapshot` | F |
| Agrégat | `content.xml` 2 547 242 octets, `Last-Modified` 11:24:33 UTC, 271 situations, 461 enregistrements | F |
| Fréquence | Unitaires : ≈ 1 par minute (`index.txt` passe de 3714682 à 3714706 en 16 min, soit 24 fichiers) ; agrégat : horaire (`Last-Modified` 11:24:33 puis 12:24:34 UTC) | F |
| Rétention en ligne | Unitaires listés depuis la veille 13:05 (≈ 24 h) | F |
| Types rencontrés | `MaintenanceWorks` 154, `RoadOrCarriagewayOrLaneManagement` 92, `ReroutingManagement` 52, `VehicleObstruction` 33, `GeneralNetworkManagement` 27, `SpeedManagement` 22, `ConstructionWorks` 22, `GeneralObstruction` 15, `GeneralInstructionOrMessageToRoadUsers` 11, `Accident` 10, `WeatherRelatedRoadConditions` 7, `AbnormalTraffic` 5, `EnvironmentalObstruction` 4, `InfrastructureDamageObstruction` 3, `AnimalPresenceObstruction` 2, `RoadsideServiceDisruption` 1, `NonWeatherRelatedRoadConditions` 1 | F |
| Gravité | `overallSeverity` : medium 232, high 23, low 16 | F |
| Localisation | `Linear` 298, `Point` 163 ; chaque enregistrement porte une localisation TPEG avec **coordonnées WGS84** (`pointCoordinates`), le plus souvent Alert-C (table 32) et un PR (`referentIdentifier` = `14PR120G`) avec `roadNumber` (`N0013`) | F |
| Versions | `situation` et `situationRecord` portent `id` et `version` : idempotence possible sur `(id, version)` | F |
| Couverture | Toutes les DIR, **dont DIR Île-de-France** (19 enregistrements) | F |

### 1.3 Traficolor DIR — priorité 3

| | Constat | Statut |
|---|---|---|
| Point d'accès | `…/TRAFICOLOR-DIR/<agglomération>/<agglomération>_DataTRT_AAAAMMJJ_hhmmss.xml` : un fichier par publication, **pas de nom stable** à interroger | F |
| Dossiers | 17 dossiers, **15 actifs** ; `TraficCaen` et `TraficRouen` vides (dossiers datés du 2 et du 30 novembre) | F |
| Fréquence (fichiers sur ≈ 4 h) | ≈ 1 min : ALIENOR, Erato, Limoges, Lyon ; ≈ 2 min : DIRNO ; ≈ 3 min : StBrieuc, Triskell56, BreizhNantes, BreizhRennes, Gentiane, Lille, Myrabel ; ≈ 6 min : Dirmc, Hyrondelle, Marius | F (comptage des index) |
| Rétention en ligne | ≈ 4 h | F |
| Format | `MeasuredDataPublication`, `TrafficStatus` ; Lyon déclare `DATEXIISchema_2_2_3.xsd`, Lille ne déclare rien | F |
| Statuts | Lyon : freeFlow 218, unknown 129, heavy 5, congested 2 ; Lille : freeFlow 341, heavy 13, impossible 2, unknown 1 | F |
| Horodatage | Lyon : 31 sites horodatés **`1970-01-01T01:00:00+01:00`** (valeur sentinelle) ; Lille : heure de publication pour tous les sites | F |
| Référentiel | Aucune table de sites dans ces dossiers. Lyon : 174 sites sur 354 présents dans `refDir.csv` (106 avec `x/y`) ; Lille : 0 | F |

**H** Sans table de sites publiée, Traficolor n'est pas géolocalisable hors des sites communs à `refDir.csv`. *Impact* :
la priorité 3 se limiterait à Lyon (et peut-être Marseille, Bordeaux, Toulouse, Saint-Étienne via `code_traficolor`),
à vérifier dossier par dossier avant l'étape 3.

### 1.4 Hors périmètre annoncé : TP-DIR

**F** `…/publicationsDIR/TP-DIR/TraficLille_DataTRP.xml` (8,9 Ko) publie 20 **temps de parcours** (`TravelTimeData`,
`travelTimeType` = `estimated`) pour Lille. Non listé par la phase 4 ; signalé pour décision, pas retenu.

### 1.5 transport.data.gouv.fr et data.gouv.fr

**F** Les jeux « Circulation en temps réel – Réseau routier non concédé » (`626113a9e7a3010e25422e7f`) et
« Évènements routiers – Réseau routier non concédé » (`62558686864eeafd3af07eac`) du point d'accès national renvoient
leurs ressources vers les mêmes URL `http://tipi.bison-fute.gouv.fr/…` (QTV, refDir, Traficolor, Événementiel,
récapitulatifs HTML), plus des notices PDF du Cerema. Licence `lov2`. Aucun autre jeu `road-data` du point d'accès
ne publie de trafic temps réel. **D (proposée)** : une seule source `dir-*` par flux, l'URL `https` de tipi en
configuration, sans connecteur transport.data.gouv distinct.

**Non vérifié** : l'API `www.data.gouv.fr` a coupé la connexion depuis le poste de relevé ; l'inventaire s'appuie donc sur
l'API de transport.data.gouv.fr.

### 1.6 Google Maps via Vela

Signalée par Francois au point d'arrêt 2.

| | Constat | Statut |
|---|---|---|
| Application | Vela, client Android de cartographie et de navigation, GPL-3.0 | F ([dépôt](https://github.com/PimpinPumpkin/Vela)) |
| Méthode | « the device itself scrapes Google's public web endpoints (per-user, no backend) » ; trafic et ETA par `GET /maps/preview/directions?pb=…`, sans clé, avec des cookies de consentement amorcés par utilisateur | F (README et `SPEC.md` de Vela) |
| Donnée obtenue | Durée d'un itinéraire avec trafic, niveau de trafic global et congestion par segment **de cet itinéraire**, lus par position dans des tableaux non documentés | F (`SPEC.md` §3.4) |
| Stabilité | « Scraped endpoints drift by design of the other side » ; un changement de réponse lève une erreur de recalibrage, « the expected periodic failure mode » | F (`SPEC.md`) |
| Licence des données | Aucune licence de réutilisation. Vela fonde sa position sur l'absence de backend (« Sessions bootstrap per user… This is the legal footing ») | F |
| Conditions de Google | Page des conditions additionnelles de Google Maps non lue (refus de la page au moment du relevé) | **non vérifié** |

**D (proposée, à valider par Francois)** : source **écartée**. Elle contredit la phase 1 (aucun service
cartographique propriétaire), la règle 2 (point d'accès non documenté, schéma positionnel) et l'architecture : Vela
interroge Google depuis le téléphone de chaque utilisateur, alors qu'Autoroutes collecterait depuis un serveur, en
continu, pour redistribuer la donnée via Kafka et l'interface. Elle ne donne d'ailleurs pas de vitesse par tronçon,
seulement l'état d'itinéraires demandés un par un.

## 2. Flux restreints et partenaires

| Source | Constat | Statut |
|---|---|---|
| Bison Futé `bison-fute-restreint/` | Toute URL renvoie **401** `WWW-Authenticate: Basic realm="LOGIN"`, y compris la racine : l'arborescence (`QTV-SCA`, `ACTION-B`, `ACTION-C`) n'est pas observable sans identifiants | F (requête) / **non vérifié** (noms de dossiers) |
| Trafic SCA | Page « Action b » : pour les SCA, « seules les données "Volume de trafic" seront accessibles sur le point d'accès national, après avoir adressé un courriel » à `diffusion-numerique[at]info-routiere.gouv.fr` ; « les données Vitesse et Temps de parcours des SCA seront accessibles ultérieurement sur un point d'accès propre aux SCA » | F ([bison-fute.gouv.fr/action-b.html](https://www.bison-fute.gouv.fr/action-b.html)) |
| Licence action B | « Licence_reutilisation_donnees_action_b – v9 » (PDF du 08/04/2026) à accepter ; non lue | F (existence) / non vérifié (clauses) |
| Action C | Événements liés à la sécurité routière (règlement UE 886/2013), accès par identifiants | F (page action c) |
| DIR Île-de-France | « les données de circulation de la DIR Ile-de-France seront accessibles ultérieurement » | F (page action b) |
| Waze for Cities | « You can apply for Waze for Cities if you represent a government agency or a private road operator. » Candidature examinée, conditions à accepter, format et coût non indiqués sur les pages lues | F ([support.google.com/waze/partners/answer/10453062](https://support.google.com/waze/partners/answer/10453062)) |
| TomTom, HERE | Offres commerciales à clé ; exclues par la phase 1 (aucune clé payante) | D (phase 1) |
| Concessionnaires | Aucun jeu de trafic temps réel trouvé sous leur nom sur transport.data.gouv.fr (seul jeu trouvé : « Lieux de covoiturage – Vinci Autoroutes », statique) | F (recherche) / non vérifié (portails propres) |

**H** Les données des concessionnaires passent par l'accès restreint « action b » de Bison Futé. *Impact si faux* : une
démarche par concessionnaire, sept contrats au lieu d'un.

**Conséquence (F)** : sans identifiants, le réseau concédé n'aura **aucune vitesse mesurée** ; et même avec les
identifiants actuels, seul le « volume de trafic » SCA est annoncé. L'interface devra afficher « non couvert ».

## 3. Conséquences pour l'étape 2 (à valider dans l'ADR)

- **Kafka** : un enregistrement `siteMeasurements` fait ≈ 1 Ko en XML ; le document entier ≈ 32 Ko compressé. Un
  message par station dans `traffic-raw` tient largement sous 1 Mo ; le document compressé aussi.
- **Collecte** : requêtes conditionnelles prises en charge (304) ; interroger `date.txt` (24 octets) puis `qtvDir.xml`
  est une autre voie. Intervalle ≥ 6 min pour QTV.
- **Événements** : rejeu possible depuis `content.xml` (instantané) puis unitaires par numéro croissant
  (`index.txt`) ; idempotence sur `(situation id, version)`.
- **Horodatages** : `observedAt` = `measurementTimeDefault` ; `publishedAt` = `Last-Modified` HTTP (le
  `publicationTime` du document n'est pas fiable) ; tout horodatage antérieur à 2000 est rejeté (sentinelle 1970).
- **Modèle canonique** : `occupancyPct` n'a pas de source dans les flux ouverts ; d'après la règle « un champ seulement
  si une source le fournit », il est à retirer de la v1 du modèle.

## Fixtures

Les extraits sont sous [`collector/src/test/resources/datex2/`](../collector/src/test/resources/datex2/README.md)
(≈ 145 Ko au total, dont 118 Ko pour l'extrait d'événements). Ils sont produits par
`scripts/trafic/extraire_fixtures.py`, qui recopie les éléments retenus sans les modifier ;
`scripts/trafic/profiler_datex2.py` donne les comptages de ce document à partir d'un téléchargement.

## Questions pour le point d'arrêt 1

1. Avez-vous, ou voulez-vous demander, des **identifiants Bison Futé restreints** (action b / volume SCA) ? Sans eux,
   l'étape 7 est sans objet.
2. Êtes-vous **éligible à Waze for Cities** (agence publique ou exploitant routier) ?
3. Des **clés commerciales** (TomTom, HERE) sont-elles autorisées, alors que la phase 1 les exclut ?
4. La **taille des fixtures** (≈ 145 Ko) convient-elle, ou faut-il réduire l'extrait d'événements ?
5. Valider la règle **`numberOfInputValuesUsed="0"` ⇒ `null`** et le retrait d'`occupancyPct`.
6. Retenir **TP-DIR** (temps de parcours estimés, Lille) ou le laisser hors périmètre ?
