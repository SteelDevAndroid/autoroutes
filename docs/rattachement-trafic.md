# Rattachement des stations de trafic au graphe routier (phase 4, étape 4)

Ce document décrit comment chaque station de comptage QTV-DIR est rattachée à une arête du graphe routier, et ce que
ce rattachement couvre. Statuts : **F** fait vérifié, **H** hypothèse, **D** décision.

## Données d'entrée

| Entrée | Version utilisée | Statut |
|---|---|---|
| Graphe | `graph-20261103.json` de la release `tuiles-20261103` (empreinte vérifiée par `SHA256SUMS`) : 58 001 nœuds, 61 153 arêtes, `motorway` et `motorway_link` seulement | F |
| Référentiel | `refDir.csv` de QTV-DIR, `Last-Modified: Fri, 04 Dec 2026 13:47:37 GMT`, 1 367 stations | F |
| Réseau | **D** (Francois, 4 déc. 2026) : on garde le graphe actuel. Une station sur une route nationale absente du graphe reste non rattachée, motif `HORS_GRAPHE` | D |

## Méthode

Script : [`cartographie/rattacher_stations.py`](../cartographie/rattacher_stations.py), hors ligne, en quelques
secondes. Il ne calcule rien pendant la collecte.

1. Le point de début de section (`x_deb`, `y_deb`, Lambert-93) cherche les arêtes à moins de 60 m (`--rayon`).
2. Le **sens de circulation** vient du vecteur début → fin de section. Il est inversé quand le PR est côté `G`.
   À défaut de section (début = fin), le sens cardinal de la route sert seul.
3. Une arête de sens contraire est écartée (plus de 60° d'écart pour une section ; sens franchement opposé pour le
   cardinal). Une arête qui porte un autre numéro d'autoroute est écartée aussi. Le texte n'est jamais utilisé.
4. La confiance (0 à 1) combine l'accord du numéro de route (40 %), la qualité du sens (35 %) et la distance (25 %).
   Elle est multipliée par 0,7 sur une bretelle, car une section DIR mesure une chaussée principale.

| Méthode | Signification |
|---|---|
| `AXE_GEOMETRIE_SENS` | Même numéro d'autoroute, sens tiré de la section |
| `AXE_GEOMETRIE_CARDINAL` | Même numéro, sens cardinal seul |
| `GEOMETRIE_SENS` / `GEOMETRIE_CARDINAL` | Arête sans numéro dans le graphe (voie express classée autoroute dans OSM, bretelle) |

Motifs de non-rattachement : `NON_GEOLOCALISEE`, `HORS_GRAPHE`, `SENS_CONTRAIRE`, `AXE_DIFFERENT`, `SANS_SENS`,
`LIGNE_INVALIDE`.

### Contrôles de la lecture de `refDir.csv`

- **F** La lecture par position (19 champs pour un en-tête de 20) est cohérente : sur les sections dont la chaussée
  dans chaque sens est présente à moins de 60 m, la chaussée **la plus proche** du point va dans le sens déduit du
  côté du PR pour 351 stations sur 367 (96 %). C'est un contrôle indépendant : la distance n'utilise pas le sens.
- **F** Le sens déduit de la section égale le sens cardinal pour 475 stations et le contredit pour 31, surtout sur les
  rocades (A630, A620) et l'A7 à Marseille, où le sens cardinal est celui de la route entière.
- **H** Le suffixe `C` des PR de la DIR Sud-Ouest (`31PR226GC`) n'est pas documenté. La lettre qui le précède est lue
  comme le côté : 30 de ces 31 stations à section ont leur chaussée la plus proche dans ce sens.
  *Impact si faux* : une trentaine de stations toulousaines sur la mauvaise chaussée.

## Résultats (relevé du 4 décembre 2026)

| | Stations | Statut |
|---|---|---|
| Référentiel | 1 367 | F |
| Géolocalisées | 741 (54 %) | F |
| Rattachées | **588** (43 % du total, **79 % des géolocalisées**) | F |
| Sur autoroute (A) géolocalisées | 587, dont **578 rattachées (98 %)** | F |
| Sur route nationale (N) | 342 : 200 sans coordonnées, 130 hors graphe, 10 rattachées (voies express classées autoroute) | F |
| Sans numéro de route | 388, dont 376 sans coordonnées | F |

Par méthode : `AXE_GEOMETRIE_SENS` 382, `AXE_GEOMETRIE_CARDINAL` 182, `GEOMETRIE_SENS` 14, `GEOMETRIE_CARDINAL` 10.
Distance station–arête : médiane 4,6 m, 90 % sous 10 m. Détail par DIR dans
[`referentiel/trafic/couverture-dir.json`](../referentiel/trafic/couverture-dir.json).

**F** Quatre DIR n'ont aucune station rattachée : DIRE, DIRN, DIRNO et DIRO. Leurs stations n'ont pas de
coordonnées dans `refDir.csv`. Les rattacher demanderait un référentiel des PR, que ce dépôt n'a pas (**H** : un tel
jeu existe sur data.gouv.fr ; à vérifier avant toute étape qui en dépendrait).

## Seuil de confiance

**D** proposée, à valider au point d'arrêt 3 : **0,7**. En dessous, la mesure est gardée et listée, mais elle n'est
pas affichée sur un tronçon.

| Seuil | Stations affichables |
|---|---|
| 0,6 | 554 |
| **0,7** | **526** (375 section, 147 cardinal, 4 sans numéro) |
| 0,8 | 476 |

**F** Sous 0,7 restent 62 stations rattachées : 35 sur une bretelle, 30 au PR 0 (nœud d'échangeur, où deux
autoroutes se croisent ; les deux groupes se recoupent) et 21 sur une chaussée principale avec le seul sens cardinal,
mal orienté par rapport à l'arête.

## Sorties

| Fichier | Contenu |
|---|---|
| [`referentiel/trafic/rattachements-dir.csv`](../referentiel/trafic/rattachements-dir.csv) | Une ligne par station : `siteId`, `operator`, `axis`, `edgeId`, `method`, `reason`, `confidence`, `distanceM`, `offsetM` (abscisse sur l'arête). La première ligne, en commentaire, nomme le graphe et la version du référentiel |
| [`referentiel/trafic/couverture-dir.json`](../referentiel/trafic/couverture-dir.json) | Taux par méthode, motif, DIR et catégorie de route ; quantiles de confiance et de distance |
| [`referentiel/trafic/echantillon-dir.md`](../referentiel/trafic/echantillon-dir.md) | 30 rattachements tirés au hasard (graine 4), stratifiés par méthode, avec liens OpenStreetMap, à contrôler à la main |

**D** Le fichier ne porte pas `concessionId`, prévu par l'ADR pour `SiteMatch` : `graph.json` ne contient pas la
concession, et une station DIR est sur le réseau non concédé par définition. Le backend la déduira à l'étape 5.

## Régénérer

Le rattachement dépend des identifiants d'arêtes (`w<way>-<partie>`), qui changent avec chaque nouveau graphe. Il
faut donc le recalculer à chaque release `tuiles-*`, ou quand `refDir.csv` ajoute des stations.

```bash
# graphe : asset graph-AAAAMMJJ.json de la release tuiles-AAAAMMJJ ; référentiel : refDir.csv de QTV-DIR
python3 cartographie/rattacher_stations.py graph-20261103.json refDir.csv referentiel/trafic \
  --version-refdir "Fri, 04 Dec 2026 13:47:37 GMT"
```

Dépendance : `pyproj` (déjà dans `scripts/requirements.txt` et l'image `cartographie`). La CI exécute les tests du
script sur un petit graphe synthétique, sans réseau.
