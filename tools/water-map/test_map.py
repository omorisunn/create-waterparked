#!/usr/bin/env python3
"""Offline audit of map coordinates, links, quantities and generated output."""

from collections import Counter
import gzip
import json
import re
import unittest

from generate import ROOT, GUIDE, OUTPUT, build, collect, guide, nbt
from materials import cost


class WaterMapTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.data = collect()
        cls.plans = {p["id"]: p for p in cls.data["plans"]}

    def test_artifacts_are_current_and_offline(self):
        html = OUTPUT.read_text(encoding="utf-8")
        self.assertEqual(build(self.data), html)
        self.assertEqual(guide(self.data), GUIDE.read_text(encoding="utf-8"))
        self.assertNotRegex(html, r'\b(?:src|href|action)\s*=\s*["\'](?:https?:)?//')
        raw = re.search(r'<script id="data" type="application/json">(.*?)</script>', html)[1]
        self.assertEqual(len(json.loads(raw)["plans"]), len(self.plans))
        for link in re.findall(r'\]\(([^)]+)\)', GUIDE.read_text(encoding="utf-8")):
            path, _, anchor = link.partition("#")
            self.assertTrue((GUIDE.parent / path).is_file(), link)
            if path.endswith("water-map.html") and anchor:
                self.assertIn(anchor, self.plans)

    def test_every_cell(self):
        paths = sorted((ROOT / "examples").glob("*/*.nbt"))
        self.assertEqual(len(paths), len(self.plans))
        for path in paths:
            p = self.plans[path.stem]
            self.assertEqual(path.parent.name, p["site"])
            with gzip.open(path, "rb") as stream:
                root = nbt(stream.read())
            self.assertEqual(p["size"], root["size"])
            width, height, depth = p["size"]
            self.assertEqual(len(p["layers"]), height)
            saved = {tuple(block["pos"]): root["palette"][block["state"]] for block in root["blocks"]}
            for y, runs in enumerate(p["layers"]):
                # Decode in an independent pass, checking air and dry blocks too.
                indices = [index for n, index in zip(runs[::2], runs[1::2]) for _ in range(n)]
                self.assertEqual(len(indices), width * depth, path)
                for i, index in enumerate(indices):
                    pos = (i % width, y, i // width)
                    cell = self.data["cells"][index]
                    state = saved.get(pos, {})
                    if cell["id"] == "create_waterparked:fixture_frame":
                        self.assertFalse(state)
                        self.assertEqual(path.stem, "whirlpool_cove")
                        self.assertTrue(y == 6 and abs(pos[0]-9) <= 1 and abs(pos[2]-12) <= 1)
                        continue
                    self.assertEqual(cell["id"], state.get("Name", "minecraft:air"), (path, pos))
                    self.assertEqual(cell["kind"] == "source", state.get("Name") == "minecraft:water")
                    logged = state.get("Properties", {}).get("waterlogged") == "true"
                    self.assertEqual(cell["kind"] == "logged", logged, (path, pos))

    def test_cannon_samples(self):
        # Surveyed against the 6.0.10 Schematicannon with no creative supplies.
        for ident, items, shots in [
            ("divers_ascent", 396, 388), ("river_landing", 735, 735),
            ("water_polo", 513, 513), ("sweeper_pool", 354, 333), ("cannon_pool", 396, 396),
            ("dive_loop", 125, 119), ("slide_return", 231, 196), ("splashgate", 603, 597),
            ("float_crossing", 351, 336), ("twin_dive", 524, 512), ("ball_serve", 495, 483),
            ("skipjack", 236, 236), ("pavilion", 351, 351), ("reef_run", 636, 636),
            ("oxbow", 1581, 1581), ("strand", 4757, 4757), ("whirlpool_cove", 947, 947),
        ]:
            p = self.plans[ident]
            self.assertEqual((sum(p["stock"].values()), p["shots"]), (items, shots), ident)
        self.assertEqual(self.plans["oxbow"]["stock"]["create:shaft"], 45)
        self.assertEqual(self.plans["reef_run"]["stock"]["create_waterparked:brass_swim_hoop"], 3)
        self.assertEqual(self.plans["dive_loop"]["stock"]["create_waterparked:micro_diving_platform"], 1)
        self.assertEqual(self.plans["cannon_pool"]["stock"]["create:mechanical_pump"], 2)
        landing = self.plans["river_landing"]["stock"]
        self.assertEqual(landing["create:shaft"], 28)
        self.assertEqual(landing["create_waterparked:brass_current_jet"], 4)
        self.assertEqual(landing["create_waterparked:mooring_jet_medium"], 1)
        self.assertEqual(landing["create_waterparked:brass_raft_dock"], 1)
        ascent = self.plans["divers_ascent"]["stock"]
        self.assertEqual(ascent["create_waterparked:brass_swim_hoop"], 1)
        self.assertEqual(ascent["create_waterparked:micro_copper_pipe"], 8)
        self.assertEqual(ascent["create:pulse_extender"], 1)
        self.assertEqual(self.plans["sweeper_pool"]["stock"]["create_waterparked:micro_copper_pipe"], 23)
        self.assertNotIn("create_waterparked:fixture_frame", self.data["items"])

    def test_micro_cost_ignores_rotation_but_preserves_part_identity(self):
        state = {"Name": "create_waterparked:micro_waterpark"}
        def grid(words):
            return {"nbt": dict(Occupied=7, Parts=words, Water=[0, 0, 0])}
        self.assertEqual(Counter(cost(state, grid([513, 257, 515]))), {
            "create_waterparked:micro_copper_pipe": 2, "create_waterparked:micro_brass_pump": 1})
        with self.assertRaises(ValueError):
            cost(state, grid([513, 257, 13]))  # creative pump
        with self.assertRaises(ValueError):
            cost(state, grid([513, 257]))


if __name__ == "__main__":
    unittest.main()
