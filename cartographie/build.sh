#!/usr/bin/env bash
# Chaîne cartographique reproductible : fond PMTiles, polices et sprites, couche autoroutes et graphe routier.
# Usage (depuis la racine du dépôt) :
#   docker build -f cartographie/Dockerfile -t autoroutes-cartographie .
#   docker run --rm -v "$PWD:/repo" autoroutes-cartographie                              # dernier build Protomaps disponible
#   docker run --rm -v "$PWD:/repo" -e PROTOMAPS_BUILD=AAAAMMJJ autoroutes-cartographie  # build précis
set -euo pipefail

REPO=${REPO:-/repo}
OUT=${OUT:-$REPO/cartographie/out}
WORK=${WORK:-$REPO/cartographie/work}
BBOX=${BBOX:--5.5,41.2,10.0,51.3}
BASEMAP_MAXZOOM=${BASEMAP_MAXZOOM:-14}
# Fond de carte : « latest » (défaut) = le build Protomaps le plus récent publié ; sinon une date AAAAMMJJ listée sur https://maps.protomaps.com/builds.
PROTOMAPS_BUILD=${PROTOMAPS_BUILD:-latest}
PROTOMAPS_BUILDS_URL=${PROTOMAPS_BUILDS_URL:-https://build-metadata.protomaps.dev/builds.json}
# Source OSM : « single » = un extrait de la France (Geofabrik) ; « regions » = les 22 extraits régionaux d'OpenStreetMap France,
# téléchargés en parallèle, filtrés aux autoroutes puis supprimés (utile quand Geofabrik n'est pas joignable, et peu gourmand en disque).
OSM_MODE=${OSM_MODE:-single}
GEOFABRIK_URL=${GEOFABRIK_URL:-https://download.geofabrik.de/europe/france-latest.osm.pbf}
OSM_REGIONS_URL=${OSM_REGIONS_URL:-https://download.openstreetmap.fr/extracts/europe/france}
OSM_REGIONS=${OSM_REGIONS:-alsace aquitaine auvergne basse_normandie bourgogne bretagne centre champagne_ardenne corse franche_comte haute_normandie ile_de_france languedoc_roussillon limousin lorraine midi_pyrenees nord_pas_de_calais pays_de_la_loire picardie poitou_charentes provence_alpes_cote_d_azur rhone_alpes}
REGION_JOBS=${REGION_JOBS:-8}
# Polices et sprites : GitHub Pages du dépôt protomaps/basemaps-assets (aucun accès à l'API GitHub requis).
ASSETS_BASE_URL=${ASSETS_BASE_URL:-https://protomaps.github.io/basemaps-assets}
# Options curl partagées : --retry-all-errors couvre notamment les erreurs de connexion transitoires (exit 7).
CURL_RETRY=(--retry 5 --retry-all-errors --retry-delay 3 --connect-timeout 15)

if [ "$PROTOMAPS_BUILD" = "latest" ] || [ -z "$PROTOMAPS_BUILD" ]; then
  PROTOMAPS_BUILD=$(curl -fsS "${CURL_RETRY[@]}" "$PROTOMAPS_BUILDS_URL" \
    | python3 -c 'import json, sys; print(max(b["key"] for b in json.load(sys.stdin) if b["key"].endswith(".pmtiles"))[:-len(".pmtiles")])')
fi
case "$PROTOMAPS_BUILD" in
  [0-9][0-9][0-9][0-9][0-9][0-9][0-9][0-9]) ;;
  *) echo "PROTOMAPS_BUILD invalide : « $PROTOMAPS_BUILD » (attendu : latest ou AAAAMMJJ)" >&2; exit 1 ;;
esac

mkdir -p "$OUT/tiles" "$OUT/basemaps-assets" "$OUT/graph" "$WORK"

echo "== 1/4 Fond de carte : extrait France du build Protomaps $PROTOMAPS_BUILD (z0–$BASEMAP_MAXZOOM)"
for attempt in 1 2 3; do
  if pmtiles extract "https://build.protomaps.com/$PROTOMAPS_BUILD.pmtiles" "$OUT/tiles/france.pmtiles" \
    --bbox="$BBOX" --maxzoom="$BASEMAP_MAXZOOM"; then
    break
  fi
  if [ "$attempt" -eq 3 ]; then
    echo "Échec de pmtiles extract après 3 tentatives" >&2
    exit 1
  fi
  rm -f "$OUT/tiles/france.pmtiles"
  echo "Nouvelle tentative pmtiles extract ($attempt/3) dans 5 s..." >&2
  sleep 5
done

echo "== 2/4 Polices et sprites auto-hébergés"
rm -rf "$OUT/basemaps-assets/fonts" "$OUT/basemaps-assets/sprites"
mkdir -p "$OUT/basemaps-assets/sprites/v4"
# Italic : demandée par le style Protomaps (étiquettes d'eau, notamment) ; sans elle, chaque page génère un 404.
for font in "Noto Sans Regular" "Noto Sans Medium" "Noto Sans Italic"; do
  mkdir -p "$OUT/basemaps-assets/fonts/$font"
  encoded=${font// /%20}
  # 256 plages de 256 glyphes (0-255 … 65280-65535), téléchargées en parallèle (l'expansion se fait dans le sous-shell de xargs).
  # shellcheck disable=SC2016
  seq 0 256 65280 | xargs -P 8 -I{} sh -c \
    'curl -fsS --retry 5 --retry-all-errors --retry-delay 2 --connect-timeout 15 -o "$1/fonts/$2/$3-$(($3 + 255)).pbf" "$4/fonts/$5/$3-$(($3 + 255)).pbf"' _ "$OUT/basemaps-assets" "$font" {} "$ASSETS_BASE_URL" "$encoded"
done
for sprite in dark dark@2x light light@2x; do
  for ext in json png; do
    curl -fsS "${CURL_RETRY[@]}" -o "$OUT/basemaps-assets/sprites/v4/$sprite.$ext" "$ASSETS_BASE_URL/sprites/v4/$sprite.$ext"
  done
done

echo "== 3/4 Autoroutes OSM (motorway + motorway_link), mode $OSM_MODE"
if [ "$OSM_MODE" = "regions" ]; then
  mkdir -p "$WORK/regions"
  fetch_region() {
    region=$1
    [ -s "$WORK/regions/$region.motorways.osm.pbf" ] && return 0
    curl -fsSL --retry 5 --retry-all-errors --retry-delay 3 --connect-timeout 20 -C - -o "$WORK/regions/$region.osm.pbf" "$OSM_REGIONS_URL/$region.osm.pbf"
    osmium tags-filter "$WORK/regions/$region.osm.pbf" w/highway=motorway,motorway_link -o "$WORK/regions/$region.motorways.osm.pbf" --overwrite
    rm -f "$WORK/regions/$region.osm.pbf"
    echo "  $region : ok"
  }
  export -f fetch_region
  export WORK OSM_REGIONS_URL
  # shellcheck disable=SC2086
  printf '%s\n' $OSM_REGIONS | xargs -P "$REGION_JOBS" -I{} bash -c 'fetch_region {}'
  # Chaque région est exportée séparément ; prepare_motorways.py lit le dossier et dédoublonne les voies à cheval sur deux régions
  # (« osmium merge » échoue sur ces objets en double).
  rm -rf "$WORK/export" && mkdir -p "$WORK/export"
  for file in "$WORK"/regions/*.motorways.osm.pbf; do
    osmium export "$file" -f geojsonseq -a type,id --geometry-types=linestring -o "$WORK/export/$(basename "$file" .motorways.osm.pbf).geojsonseq" --overwrite
  done
  MOTORWAYS_INPUT="$WORK/export"
else
  curl -fsSL --retry 5 --retry-all-errors --retry-delay 5 --connect-timeout 20 -z "$WORK/france.osm.pbf" -o "$WORK/france.osm.pbf" "$GEOFABRIK_URL"
  osmium tags-filter "$WORK/france.osm.pbf" w/highway=motorway,motorway_link -o "$WORK/motorways.osm.pbf" --overwrite
  osmium export "$WORK/motorways.osm.pbf" -f geojsonseq -a type,id --geometry-types=linestring \
    -o "$WORK/motorways.geojsonseq" --overwrite
  MOTORWAYS_INPUT="$WORK/motorways.geojsonseq"
fi
# Référentiel des gestionnaires par SECTION (plus précis que l'opérateur d'une gare).
# L'URL est configurable pour un téléchargement reproductible et une mise à jour annuelle.
# L'absence de source officielle ne doit jamais bloquer la génération de carte.
OFFICIAL_GEOJSON=""
RRN_SOURCE=""
if [ "${RRN_MANAGERS:-auto}" != "none" ]; then
  RRN_ZIP="$WORK/rrn-managers.zip"
  RRN_URL="${RRN_MANAGERS_URL:-}"
  if [ -z "$RRN_URL" ]; then
    RRN_URL=$(curl -fsSL --retry 3 --retry-all-errors --retry-delay 2 --connect-timeout 15 --max-time 60 "https://www.data.gouv.fr/api/1/datasets/gestionnaires-du-reseau-routier-national/" \
      | python3 -c 'import json,sys; r=json.load(sys.stdin)["resources"]; eligible=[x for x in r if x.get("format","").lower()=="zip" and "gestionnaires" in x.get("title","").lower() and ("metropole" in x.get("title","").lower() or "2025_shp" in x.get("title","").lower())]; eligible.sort(key=lambda x: ("metropole" in x.get("title","").lower(), x.get("title","")),reverse=True); print(eligible[0].get("url","") if eligible else "")' ) || true
  fi
  if [ -n "$RRN_URL" ] && curl -fsSL --retry 3 --retry-all-errors --retry-delay 2 --connect-timeout 15 --max-time 60 "$RRN_URL" -o "$RRN_ZIP"; then
    if ogr2ogr -overwrite -f GeoJSON -t_srs EPSG:4326 "$WORK/rrn-managers.geojson" "/vsizip/$RRN_ZIP"; then
      OFFICIAL_GEOJSON="$WORK/rrn-managers.geojson"
      RRN_SOURCE="$RRN_URL"
      echo "Sections officielles RRN integrees : $RRN_URL"
    else
      echo "AVERTISSEMENT : SHP officiel illisible ; fallback OSM" >&2
    fi
  else
    echo "AVERTISSEMENT : gestionnaires RRN indisponibles ; fallback OSM" >&2
  fi
fi
python3 "$REPO/cartographie/prepare_motorways.py" "$MOTORWAYS_INPUT" \
  "$REPO/referentiel/gares-logiques-proposition.csv" "$REPO/echangeurs-rrnc-2025.csv" "$WORK" "$OFFICIAL_GEOJSON"
cp "$WORK/graph.json" "$OUT/graph/graph-$(date +%Y%m%d).json"

echo "== 4/4 Tuiles vectorielles des tronçons"
tippecanoe -o "$OUT/tiles/motorways.pmtiles" -l motorways --force \
  --minimum-zoom=4 --maximum-zoom=14 --simplification=4 \
  --no-feature-limit --no-tile-size-limit --attribution="© OpenStreetMap contributors (ODbL)" \
  "$WORK/segments.geojsonseq"

# Traçabilité : ce qui a produit ces fichiers (jointe aux releases de tuiles).
GRAPH_FILE=$(basename "$(find "$OUT/graph" -name 'graph-*.json' | sort | tail -1)")
MANIFEST_BUILD=$PROTOMAPS_BUILD MANIFEST_MODE=$OSM_MODE MANIFEST_MAXZOOM=$BASEMAP_MAXZOOM MANIFEST_BBOX=$BBOX MANIFEST_GRAPH=$GRAPH_FILE \
MANIFEST_RRN_SOURCE="$RRN_SOURCE" MANIFEST_SEGMENTS="$WORK/segments.geojsonseq" MANIFEST_COMMIT=${GITHUB_SHA:-} python3 -c '
import collections, datetime, json, os
e = os.environ
counts = collections.Counter()
with open(e["MANIFEST_SEGMENTS"], encoding="utf-8") as rows:
    for line in rows:
        code = json.loads(line)["properties"].get("concession", "")
        if code: counts[code] += 1
print(json.dumps({
    "genereLe": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
    "protomapsBuild": e["MANIFEST_BUILD"], "zoomMax": int(e["MANIFEST_MAXZOOM"]), "bbox": e["MANIFEST_BBOX"],
    "sourceOsm": e["MANIFEST_MODE"], "graphe": e["MANIFEST_GRAPH"], "commit": e["MANIFEST_COMMIT"],
    "licences": "© OpenStreetMap contributors (ODbL) ; fond Protomaps ; gestionnaires RRN : Licence Ouverte",
    "gestionnairesRRN": e["MANIFEST_RRN_SOURCE"] or None,
    "tronconsParConcession": dict(sorted(counts.items())),
}, ensure_ascii=False, indent=2))' > "$OUT/manifest.json"

ls -lh "$OUT/tiles" "$OUT/graph"
