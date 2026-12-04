"""Rattache les stations de comptage QTV-DIR aux arêtes du graphe routier (phase 4, étape 4).

Le rattachement se fait une fois, hors ligne : la collecte n'a pas à refaire de géométrie à chaque mesure.

Entrées :
  - graph.json : graphe orienté produit par prepare_motorways.py (release tuiles-AAAAMMJJ, fichier graph-AAAAMMJJ.json) ;
  - refDir.csv : référentiel des stations publié avec qtvDir.xml (Bison Futé, Licence Ouverte 2.0).
Sorties, dans le dossier de sortie :
  - rattachements-dir.csv : une ligne par station, rattachée ou non, avec méthode, confiance et motif ;
  - couverture-dir.json : taux par méthode, par DIR et par catégorie de route ;
  - echantillon-dir.md : échantillon tiré au hasard (graine fixe) des stations rattachées, à contrôler à la main.

Méthode, dans l'ordre de préférence du prompt (identifiant de route, puis géométrie avec le sens, jamais le texte seul) :
  1. le point de début de section (x_deb, y_deb, Lambert-93) cherche les arêtes à moins de --rayon mètres ;
  2. le sens de circulation vient du vecteur début → fin de section, inversé pour un PR côté G (les PR croissent du
     début vers la fin ; un côté G circule vers les PR décroissants), ou à défaut du sens cardinal seul ;
  3. une arête de sens contraire est écartée ; une arête portant un autre numéro d'autoroute aussi ;
  4. la confiance combine l'accord du numéro de route, la qualité du sens et la distance.
Le seuil d'affichage ne s'applique pas ici : chaque ligne garde sa confiance, et le consommateur décide.

Usage : python3 rattacher_stations.py graph-20261103.json refDir.csv out/ [--rayon 60] [--echantillon 30] [--graine 4]
"""
import argparse
import csv
import json
import math
import random
import re
import sys
from collections import Counter, defaultdict
from pathlib import Path

# 19 champs par ligne pour un en-tête de 20 colonnes : correspondance par position établie à l'inventaire
# (docs/sources-trafic.md) et que le contrôle de cohérence du sens ci-dessous vérifie sur le fichier réel.
FIELDS = 19
CELL_M = 250
# Sens cardinal du référentiel : direction de circulation, en Lambert-93 (x vers l'est, y vers le nord).
CARDINAL = {"NORD_SUD": (0.0, -1.0), "SUD_NORD": (0.0, 1.0), "OUEST_EST": (1.0, 0.0), "EST_OUEST": (-1.0, 0.0)}
# Une section mesurée suit la chaussée : au-delà de 60° d'écart avec l'arête, ce n'est pas la même circulation.
MIN_COS_SECTION = 0.5
# Le sens cardinal est celui de toute la route, pas de la section : il n'écarte que le sens franchement contraire.
MIN_COS_CARDINAL = 0.0
# Méthodes de rattachement, de la plus sûre à la moins sûre.
AXE_SENS = "AXE_GEOMETRIE_SENS"
GEO_SENS = "GEOMETRIE_SENS"
AXE_CARDINAL = "AXE_GEOMETRIE_CARDINAL"
GEO_CARDINAL = "GEOMETRIE_CARDINAL"
# Raisons de non-rattachement.
NON_GEOLOCALISEE = "NON_GEOLOCALISEE"
HORS_GRAPHE = "HORS_GRAPHE"
AXE_DIFFERENT = "AXE_DIFFERENT"
SENS_CONTRAIRE = "SENS_CONTRAIRE"
SANS_SENS = "SANS_SENS"
LIGNE_INVALIDE = "LIGNE_INVALIDE"


def normalize_axis(axis):
    """« A0007 », « A 7 » → « A7 » ; « N0088 » → « N88 ». None si l'axe n'est pas une route numérotée A ou N."""
    match = re.match(r"^\s*([AN])\s*0*(\d+)\s*([A-Z]?)\s*$", axis or "", re.IGNORECASE)
    return f"{match.group(1).upper()}{int(match.group(2))}{match.group(3).upper()}" if match else None


def read_stations(path):
    """Lit refDir.csv par position. Une ligne d'un autre nombre de champs est gardée, marquée invalide."""
    stations = []
    with open(path, encoding="utf-8") as stream:
        for line in stream:
            line = line.rstrip("\r\n")
            if not line or line.startswith("code_pme;"):
                continue
            f = line.split(";")
            if len(f) != FIELDS:
                stations.append({"siteId": f[0], "invalid": f"{len(f)} champs"})
                continue
            stations.append({
                "siteId": f[0], "operator": f[1], "axis": f[3], "prStart": f[4], "prEnd": f[6],
                "cardinal": f[9], "start": point(f[14], f[15]), "end": point(f[16], f[17]),
            })
    return stations


def point(x, y):
    return (float(x), float(y)) if x.strip() and y.strip() else None


def pr_side(pr):
    """« 31PR1G » → « G ». None si le PR ne porte pas de côté.

    Le suffixe C (« 31PR226GC », DIRSO) n'est pas documenté : la lettre de côté qui le précède garde son sens, car sur
    31 de ces stations à section, 30 ont leur chaussée la plus proche dans le sens ainsi déduit (relevé du 4 déc. 2026).
    """
    match = re.search(r"PR\d+([DG])C?$", pr or "")
    return match.group(1) if match else None


def travel_vector(station):
    """Sens de circulation de la station et sa qualité : « section » (vecteur début → fin), « cardinal », ou None."""
    start, end, side = station["start"], station["end"], pr_side(station["prStart"])
    if start and end and start != end and side:
        dx, dy = end[0] - start[0], end[1] - start[1]
        norm = math.hypot(dx, dy)
        sign = -1.0 if side == "G" else 1.0
        return (sign * dx / norm, sign * dy / norm), "section"
    if station["cardinal"] in CARDINAL:
        return CARDINAL[station["cardinal"]], "cardinal"
    return None, None


def cardinal_agrees(station):
    """Cohérence du sens déduit de la section avec le sens cardinal : None si l'un des deux manque."""
    vector, quality = travel_vector(station)
    if quality != "section" or station["cardinal"] not in CARDINAL:
        return None
    cx, cy = CARDINAL[station["cardinal"]]
    return vector[0] * cx + vector[1] * cy > 0


class EdgeIndex:
    """Arêtes du graphe en Lambert-93, indexées par grille pour la recherche de proximité."""

    def __init__(self, graph, to_lambert):
        self.edges = []
        self.grid = defaultdict(set)
        for edge in graph["edges"]:
            lons = [c[0] for c in edge["coordinates"]]
            lats = [c[1] for c in edge["coordinates"]]
            xs, ys = to_lambert(lons, lats)
            coords = list(zip(xs, ys))
            index = len(self.edges)
            self.edges.append({"id": edge["id"], "refs": set(edge.get("refs", [])), "link": edge.get("link", False),
                               "coords": coords})
            for (x1, y1), (x2, y2) in zip(coords, coords[1:]):
                for cx in range(int(min(x1, x2) // CELL_M), int(max(x1, x2) // CELL_M) + 1):
                    for cy in range(int(min(y1, y2) // CELL_M), int(max(y1, y2) // CELL_M) + 1):
                        self.grid[(cx, cy)].add(index)

    def near(self, p, radius):
        """Pour chaque arête à moins de radius mètres : (arête, distance, direction unitaire au point projeté, abscisse)."""
        reach = int(math.ceil(radius / CELL_M))
        cx, cy = int(p[0] // CELL_M), int(p[1] // CELL_M)
        candidates = set()
        for dx in range(-reach, reach + 1):
            for dy in range(-reach, reach + 1):
                candidates |= self.grid.get((cx + dx, cy + dy), set())
        found = []
        for index in candidates:
            edge = self.edges[index]
            best = None
            along = 0.0
            for a, b in zip(edge["coords"], edge["coords"][1:]):
                distance, t, direction, length = project(p, a, b)
                if direction is not None and (best is None or distance < best[0]):
                    best = (distance, direction, along + t * length)
                along += length
            if best is not None and best[0] <= radius:
                found.append((edge, best[0], best[1], best[2]))
        return found


def project(p, a, b):
    """Distance de p au segment [a, b], paramètre du projeté, direction unitaire et longueur du segment."""
    dx, dy = b[0] - a[0], b[1] - a[1]
    length = math.hypot(dx, dy)
    if length == 0:
        return math.hypot(p[0] - a[0], p[1] - a[1]), 0.0, None, 0.0
    t = max(0.0, min(1.0, ((p[0] - a[0]) * dx + (p[1] - a[1]) * dy) / (length * length)))
    qx, qy = a[0] + t * dx, a[1] + t * dy
    return math.hypot(p[0] - qx, p[1] - qy), t, (dx / length, dy / length), length


def attach(station, index, radius):
    """Rattachement d'une station : dict avec edgeId (ou None), méthode ou motif, confiance, distance."""
    base = {"siteId": station["siteId"], "operator": station.get("operator", ""), "axis": station.get("axis", ""),
            "edgeId": None, "method": None, "reason": None, "confidence": None, "distanceM": None, "offsetM": None}
    if "invalid" in station:
        return {**base, "reason": LIGNE_INVALIDE}
    if station["start"] is None:
        return {**base, "reason": NON_GEOLOCALISEE}
    vector, quality = travel_vector(station)
    if vector is None:
        return {**base, "reason": SANS_SENS}
    axis = normalize_axis(station["axis"])
    min_cos = MIN_COS_SECTION if quality == "section" else MIN_COS_CARDINAL
    near = index.near(station["start"], radius)
    if not near:
        return {**base, "reason": HORS_GRAPHE}
    rejected = Counter()
    scored = []
    for edge, distance, direction, offset in near:
        cos = vector[0] * direction[0] + vector[1] * direction[1]
        if cos < min_cos:
            rejected[SENS_CONTRAIRE] += 1
            continue
        # Le graphe ne porte que des numéros A : une arête sans numéro (voie express classée autoroute) n'infirme rien.
        if edge["refs"]:
            if axis not in edge["refs"]:
                rejected[AXE_DIFFERENT] += 1
                continue
            axis_score = 1.0
        else:
            axis_score = 0.5
        direction_score = cos if quality == "section" else 0.6 * max(cos, 0.0)
        distance_score = 1.0 - distance / radius
        # Une section DIR mesure une chaussée principale : une bretelle n'est retenue qu'à défaut.
        link_factor = 0.7 if edge["link"] else 1.0
        confidence = (0.4 * axis_score + 0.35 * direction_score + 0.25 * distance_score) * link_factor
        scored.append((confidence, distance, edge, offset, axis_score))
    if not scored:
        return {**base, "reason": rejected.most_common(1)[0][0]}
    scored.sort(key=lambda s: (-s[0], s[1], s[2]["id"]))
    confidence, distance, edge, offset, axis_score = scored[0]
    if axis_score == 1.0:
        method = AXE_SENS if quality == "section" else AXE_CARDINAL
    else:
        method = GEO_SENS if quality == "section" else GEO_CARDINAL
    return {**base, "edgeId": edge["id"], "method": method, "confidence": round(confidence, 3),
            "distanceM": round(distance, 1), "offsetM": round(offset, 1), "link": edge["link"],
            "edgeRefs": sorted(edge["refs"])}


def road_class(axis):
    normalized = normalize_axis(axis) or ""
    return {"A": "autoroute", "N": "nationale"}.get(normalized[:1], "autre")


def coverage(results, stations):
    total = len(results)
    attached = [r for r in results if r["edgeId"]]
    by_operator = defaultdict(Counter)
    by_class = defaultdict(Counter)
    for r in results:
        state = "rattachee" if r["edgeId"] else "non_rattachee"
        by_operator[r["operator"] or "?"][state] += 1
        by_class[road_class(r["axis"])][state] += 1
    agreement = Counter(cardinal_agrees(s) for s in stations if "invalid" not in s)
    return {
        "stations": total,
        "rattachees": len(attached),
        "tauxRattachement": round(len(attached) / total, 4) if total else None,
        "parMethode": dict(Counter(r["method"] for r in attached).most_common()),
        "nonRattacheesParMotif": dict(Counter(r["reason"] for r in results if not r["edgeId"]).most_common()),
        "parDir": {k: dict(v) for k, v in sorted(by_operator.items())},
        "parCategorieDeRoute": {k: dict(v) for k, v in sorted(by_class.items())},
        "confiance": quantiles([r["confidence"] for r in attached]),
        "distanceM": quantiles([r["distanceM"] for r in attached]),
        "bretelles": sum(1 for r in attached if r.get("link")),
        # Contrôle de la lecture par position : le sens tiré des coordonnées et du côté du PR doit égaler le sens cardinal.
        "sensSectionContreCardinal": {"accord": agreement[True], "desaccord": agreement[False],
                                      "nonComparable": agreement[None]},
    }


def quantiles(values):
    if not values:
        return None
    values = sorted(values)
    pick = lambda q: values[min(len(values) - 1, int(q * len(values)))]
    return {"min": values[0], "p10": pick(0.1), "p50": pick(0.5), "p90": pick(0.9), "max": values[-1]}


def sample(results, size, seed):
    """Échantillon stratifié par méthode, proportionnel, au moins une station par méthode présente."""
    rng = random.Random(seed)
    attached = sorted((r for r in results if r["edgeId"]), key=lambda r: r["siteId"])
    by_method = defaultdict(list)
    for r in attached:
        by_method[r["method"]].append(r)
    picked = []
    for method, rows in sorted(by_method.items()):
        quota = max(1, round(size * len(rows) / len(attached)))
        picked += rng.sample(rows, min(quota, len(rows)))
    rng.shuffle(picked)
    return sorted(picked[:size], key=lambda r: (r["method"], r["siteId"]))


def write_outputs(out, results, stations, report, picked, to_wgs84, header):
    out.mkdir(parents=True, exist_ok=True)
    by_id = {s["siteId"]: s for s in stations}
    columns = ["siteId", "operator", "axis", "edgeId", "method", "reason", "confidence", "distanceM", "offsetM"]
    with open(out / "rattachements-dir.csv", "w", encoding="utf-8", newline="") as stream:
        stream.write(f"# {header}\n")
        writer = csv.DictWriter(stream, columns, delimiter=";", extrasaction="ignore", lineterminator="\n")
        writer.writeheader()
        for r in sorted(results, key=lambda r: r["siteId"]):
            writer.writerow({k: ("" if r[k] is None else r[k]) for k in columns})
    (out / "couverture-dir.json").write_text(json.dumps({"source": header, **report}, ensure_ascii=False, indent=2)
                                              + "\n", encoding="utf-8")
    lines = [f"# Échantillon de {len(picked)} rattachements à contrôler", "", f"Source : {header}.", "",
             "Pour chaque ligne : ouvrir le lien, vérifier que le point est sur la chaussée de la route annoncée, "
             "dans le sens annoncé, puis noter OK ou KO.", "",
             "| Station | DIR | Route | PR | Sens | Arête | Réf. arête | Méthode | Confiance | Distance (m) | Carte | OK/KO |",
             "|---|---|---|---|---|---|---|---|---|---|---|---|"]
    for r in picked:
        s = by_id[r["siteId"]]
        lon, lat = to_wgs84(*s["start"])
        link = f"[OSM](https://www.openstreetmap.org/?mlat={lat:.6f}&mlon={lon:.6f}#map=18/{lat:.6f}/{lon:.6f})"
        way = r["edgeId"].split("-")[0][1:]
        edge = f"[{r['edgeId']}](https://www.openstreetmap.org/way/{way})"
        lines.append(f"| {r['siteId']} | {r['operator']} | {r['axis']} | {s['prStart']} | {s['cardinal']} | {edge} | "
                     f"{','.join(r['edgeRefs']) or '—'} | {r['method']} | {r['confidence']:.2f} | {r['distanceM']} | "
                     f"{link} |  |")
    (out / "echantillon-dir.md").write_text("\n".join(lines) + "\n", encoding="utf-8")


def main(argv):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("graph")
    parser.add_argument("refdir")
    parser.add_argument("out")
    parser.add_argument("--rayon", type=float, default=60.0, help="distance maximale station–arête, en mètres")
    parser.add_argument("--echantillon", type=int, default=30)
    parser.add_argument("--graine", type=int, default=4)
    parser.add_argument("--version-refdir", default="", help="Last-Modified du refDir.csv utilisé, pour la traçabilité")
    args = parser.parse_args(argv[1:])

    from pyproj import Transformer
    to_lambert = Transformer.from_crs(4326, 2154, always_xy=True).transform
    to_wgs84 = Transformer.from_crs(2154, 4326, always_xy=True).transform

    graph = json.loads(Path(args.graph).read_text(encoding="utf-8"))
    index = EdgeIndex(graph, to_lambert)
    stations = read_stations(args.refdir)
    results = [attach(s, index, args.rayon) for s in stations]
    report = coverage(results, stations)
    header = (f"graphe={Path(args.graph).name} refDir={args.version_refdir or Path(args.refdir).name} "
              f"rayon={args.rayon:g}m graine={args.graine}")
    write_outputs(Path(args.out), results, stations, report, sample(results, args.echantillon, args.graine),
                  to_wgs84, header)
    print(f"stations={report['stations']} rattachees={report['rattachees']} methodes={report['parMethode']} "
          f"non_rattachees={report['nonRattacheesParMotif']}")


if __name__ == "__main__":
    main(sys.argv)
