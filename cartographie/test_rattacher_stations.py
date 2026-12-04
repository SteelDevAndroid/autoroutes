import json
import tempfile
import unittest
from pathlib import Path

from pyproj import Transformer

import rattacher_stations as r

TO_WGS84 = Transformer.from_crs(2154, 4326, always_xy=True).transform
TO_LAMBERT = Transformer.from_crs(4326, 2154, always_xy=True).transform


def wgs84(*points):
    return [list(TO_WGS84(x, y)) for x, y in points]


# Une autoroute A7 nord-sud à deux chaussées (circulation à droite : la chaussée vers le nord est à l'est),
# et une bretelle sans numéro qui part vers l'est.
GRAPH = {"nodes": [], "edges": [
    {"id": "w1-0", "from": 0, "to": 1, "refs": ["A7"], "link": False,
     "coordinates": wgs84((700010, 6599000), (700010, 6601000))},
    {"id": "w2-0", "from": 2, "to": 3, "refs": ["A7"], "link": False,
     "coordinates": wgs84((699990, 6601000), (699990, 6599000))},
    {"id": "w3-0", "from": 4, "to": 5, "refs": [], "link": True,
     "coordinates": wgs84((700300, 6600500), (701300, 6600500))},
]}


def row(site, axis, pr_start, cardinal, start=None, end=None, pr_end="", operator="DIRX"):
    xs = [f"{v}" for v in (start or ("", ""))] + [f"{v}" for v in (end or ("", ""))]
    return ";".join([site, operator, "", axis, pr_start, "", pr_end, "", "1", cardinal, "", "", "0", "0", *xs, ""])


REFDIR = "\n".join([
    "code_pme;source;source_2;code_insee_commune;axe;pr_debut;abscisse_debut;pr_fin;abscisse_fin;sens_gestionnaire;"
    "sens_cardinal;sens_migratoire;sens_giratoire;longueur;nb_voies;x_deb;y_deb;x_fin;y_fin;code_traficolor",
    row("D", "A7", "26PR10D", "SUD_NORD", (700008, 6600000), (700008, 6600800), "26PR11D"),
    row("G", "A7", "26PR10G", "NORD_SUD", (699992, 6600000), (699992, 6600800), "26PR11G"),
    row("CARD", "A0007", "26PR10G", "NORD_SUD", (699995, 6600100), (699995, 6600100)),
    row("AUTRE", "N7", "26PR3D", "SUD_NORD", (700008, 6600000), (700008, 6600800), "26PR4D"),
    row("LOIN", "A7", "26PR10D", "SUD_NORD", (650000, 6600000), (650000, 6600800), "26PR11D"),
    row("NOGEO", "N88", "26PR1D", "OUEST_EST"),
    row("SANSSENS", "", "", "", (700008, 6600000), (700008, 6600000)),
    row("BRETELLE", "N88", "26PR1D", "OUEST_EST", (700500, 6600505), (701000, 6600505), "26PR2D"),
    "INVALIDE;DIRX;un;champ;de;trop;;;;;;;;;;;;;;",
]) + "\n"


class Fixture(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.dir = tempfile.TemporaryDirectory()
        cls.refdir = Path(cls.dir.name) / "refDir.csv"
        cls.refdir.write_text(REFDIR, encoding="utf-8")
        cls.stations = {s["siteId"]: s for s in r.read_stations(cls.refdir)}
        cls.index = r.EdgeIndex(GRAPH, TO_LAMBERT)

    @classmethod
    def tearDownClass(cls):
        cls.dir.cleanup()

    def attach(self, site):
        return r.attach(self.stations[site], self.index, 60)


class LectureTest(Fixture):
    def test_lit_par_position_et_marque_les_lignes_invalides(self):
        d = self.stations["D"]
        self.assertEqual(("A7", "26PR10D", "SUD_NORD"), (d["axis"], d["prStart"], d["cardinal"]))
        self.assertEqual((700008.0, 6600000.0), d["start"])
        self.assertIsNone(self.stations["NOGEO"]["start"])
        self.assertEqual("20 champs", self.stations["INVALIDE"]["invalid"])

    def test_normalise_les_numeros_de_route(self):
        self.assertEqual("A7", r.normalize_axis("A0007"))
        self.assertEqual("N88", r.normalize_axis(" n 88 "))
        self.assertIsNone(r.normalize_axis("RD1"))
        self.assertIsNone(r.normalize_axis(""))

    def test_un_pr_cote_g_circule_vers_les_pr_decroissants(self):
        (_, dy_d), quality = r.travel_vector(self.stations["D"])
        (_, dy_g), _ = r.travel_vector(self.stations["G"])
        self.assertEqual("section", quality)
        self.assertGreater(dy_d, 0)
        self.assertLess(dy_g, 0)

    def test_cote_du_pr_avec_suffixe_c(self):
        self.assertEqual("G", r.pr_side("31PR226GC"))
        self.assertEqual("D", r.pr_side("31PR2DC"))
        self.assertIsNone(r.pr_side("86PR50U"))
        self.assertIsNone(r.pr_side(""))

    def test_sans_section_le_sens_cardinal_sert_seul(self):
        self.assertEqual(((0.0, -1.0), "cardinal"), r.travel_vector(self.stations["CARD"]))
        self.assertEqual((None, None), r.travel_vector(self.stations["SANSSENS"]))

    def test_controle_du_sens_section_contre_cardinal(self):
        self.assertTrue(r.cardinal_agrees(self.stations["D"]))
        self.assertTrue(r.cardinal_agrees(self.stations["G"]))
        self.assertIsNone(r.cardinal_agrees(self.stations["CARD"]))


class RattachementTest(Fixture):
    def test_chaque_sens_va_sur_sa_chaussee(self):
        d, g = self.attach("D"), self.attach("G")
        self.assertEqual(("w1-0", r.AXE_SENS), (d["edgeId"], d["method"]))
        self.assertEqual(("w2-0", r.AXE_SENS), (g["edgeId"], g["method"]))
        self.assertAlmostEqual(2.0, d["distanceM"], delta=0.5)
        self.assertAlmostEqual(1000.0, d["offsetM"], delta=1.0)
        self.assertGreater(d["confidence"], 0.95)

    def test_sens_cardinal_seul_donne_une_confiance_moindre(self):
        card = self.attach("CARD")
        self.assertEqual(("w2-0", r.AXE_CARDINAL), (card["edgeId"], card["method"]))
        self.assertLess(card["confidence"], self.attach("G")["confidence"])

    def test_une_arete_d_un_autre_numero_n_est_jamais_retenue(self):
        self.assertEqual((None, r.AXE_DIFFERENT), (self.attach("AUTRE")["edgeId"], self.attach("AUTRE")["reason"]))

    def test_une_bretelle_sans_numero_reste_possible_mais_penalisee(self):
        link = self.attach("BRETELLE")
        self.assertEqual(("w3-0", r.GEO_SENS), (link["edgeId"], link["method"]))
        self.assertLess(link["confidence"], 0.7 * 1.0 + 1e-9)

    def test_motifs_de_non_rattachement(self):
        self.assertEqual(r.HORS_GRAPHE, self.attach("LOIN")["reason"])
        self.assertEqual(r.NON_GEOLOCALISEE, self.attach("NOGEO")["reason"])
        self.assertEqual(r.SANS_SENS, self.attach("SANSSENS")["reason"])
        self.assertEqual(r.LIGNE_INVALIDE, self.attach("INVALIDE")["reason"])

    def test_sens_contraire_ecarte(self):
        station = dict(self.stations["D"], start=(699990, 6600000), end=(699990, 6600800))
        index = r.EdgeIndex({"nodes": [], "edges": [GRAPH["edges"][1]]}, TO_LAMBERT)
        self.assertEqual(r.SENS_CONTRAIRE, r.attach(station, index, 60)["reason"])


class SortiesTest(Fixture):
    def test_couverture_et_echantillon(self):
        results = [self.attach(s) for s in self.stations]
        report = r.coverage(results, list(self.stations.values()))
        self.assertEqual(9, report["stations"])
        self.assertEqual(4, report["rattachees"])
        self.assertEqual({r.AXE_SENS: 2, r.AXE_CARDINAL: 1, r.GEO_SENS: 1}, report["parMethode"])
        self.assertEqual({"rattachee": 3, "non_rattachee": 1}, report["parCategorieDeRoute"]["autoroute"])
        self.assertEqual(1, report["bretelles"])
        self.assertEqual(5, report["sensSectionContreCardinal"]["accord"])
        picked = r.sample(results, 3, 4)
        self.assertEqual(3, len(picked))
        self.assertEqual(picked, r.sample(results, 3, 4))
        self.assertTrue(all(p["edgeId"] for p in picked))

    def test_chaine_complete(self):
        graph = Path(self.dir.name) / "graph-test.json"
        graph.write_text(json.dumps(GRAPH), encoding="utf-8")
        out = Path(self.dir.name) / "out"
        r.main(["rattacher_stations.py", str(graph), str(self.refdir), str(out), "--echantillon", "2",
                "--version-refdir", "essai"])
        lines = (out / "rattachements-dir.csv").read_text(encoding="utf-8").splitlines()
        self.assertTrue(lines[0].startswith("# graphe=graph-test.json refDir=essai"))
        self.assertEqual("siteId;operator;axis;edgeId;method;reason;confidence;distanceM;offsetM", lines[1])
        self.assertEqual(11, len(lines))
        self.assertIn("NOGEO;DIRX;N88;;;NON_GEOLOCALISEE;;;", lines)
        self.assertEqual(4, json.loads((out / "couverture-dir.json").read_text(encoding="utf-8"))["rattachees"])
        sample = (out / "echantillon-dir.md").read_text(encoding="utf-8")
        self.assertIn("openstreetmap.org/way/", sample)
        self.assertEqual(2, sum(1 for line in sample.splitlines() if line.startswith("| ") and "OSM" in line))


if __name__ == "__main__":
    unittest.main()
