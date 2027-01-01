"""Check stage machinery in memory, including rotated multiblocks and drop clearance."""

import unittest
from math import floor

from allstage import layout
from geometry import SetPiece, rdir, state_rot
from machinery import deploy
from stage_api import Stage
from worldbuild import MOD, add, packed


# Scene-local mouths and intended receiving water levels.
CURTAINS = {
    "falls": [
        ([(100, 41, z) for z in range(-4, 9, 3)], "west", 13),
        ([(205, 31, z) for z in range(-6, 4, 3)], "west", 13),
    ],
    "resort": [([(107, 15, 14)], "north", -12)],
    "returnway": [([(146, 39, z) for z in range(12, 25, 3)], "west", 28)],
    "coast": [],
}


class WaterworksTest(unittest.TestCase):
    def check_drop(self, piece, pos, face, pool):
        s = piece.stage
        x, y, z = pos
        host = piece.tiles[piece.at(pos)]
        for dx in (-1, 0, 1):
            for dz in (-1, 0, 1):
                p = x + dx, y, z + dz
                q = piece.at(p)
                state = state_rot(s.get(*p), piece.r)
                self.assertIn(f"facing={rdir(face, piece.r)}", state)
                info = piece.tiles[q]["SpillwayV1"]
                self.assertEqual(info["Origin"], packed(q))
                self.assertEqual(list(info["Id"]), list(host["SpillwayV1"]["Id"]))
        # Trace the six half-block strips of a jumbo outlet, using the
        # SpillwayLayout launch height and horizontal speed in model pixels.
        for i in range(-5, 6, 2):
            for step in range(1, 32 * 32):
                t = step / 32
                height = floor(y + (9.04 - t * t) / 16)
                lip = -1 - 1.25 * t / 16
                side = 0.5 + i / 4
                u, v = (lip, side) if face == "west" else (side, lip)
                block = s.get(floor(x + u), height, floor(z + v))
                if block != "air" or height <= pool:
                    self.assertEqual((height, block), (pool, "water"), (s.name, pos, i))
                    break

    def check_supply(self, piece, pos, kind):
        base = piece.at(pos)
        seat = add(pos, (0, -1, 0))
        cell = piece.at(seat)
        host = piece.tiles[base]
        self.assertEqual(host["Parkwork"][0], 0)
        state = state_rot(piece.stage.get(*seat), piece.r)
        if kind.startswith("fountain_nozzle"):
            self.assertIn(state, ("create:brass_casing", "create:copper_casing"))
            self.assertNotIn(cell, piece.tiles)
            return
        self.assertEqual(cell, add(base, (0, -1, 0)))
        self.assertEqual(state, MOD + "creative_pump[facing=up]")
        pump = piece.tiles[cell]
        self.assertEqual(tuple(pump[k] for k in "xyz"), cell)
        self.assertEqual(pump["id"], MOD + "creative_pump")
        self.assertEqual(pump["PumpVersion"], 1)
        self.assertGreater(pump["Revision"], 0)
        self.assertEqual(pump["Selected"]["id"], "minecraft:water")
        self.assertEqual(pump["Selected"]["amount"], 1)
        # An exposed arm must still touch a deck, column or wall.
        support = ((1, 0, 0), (-1, 0, 0), (0, 0, 1), (0, 0, -1), (0, -1, 0))
        self.assertTrue(any(piece.stage.get(*add(seat, d)) not in ("air", "water") for d in support))
        if kind.startswith("splash_wheel"):
            self.assertEqual(host["id"], MOD + "parkwork_wheel")
            self.assertEqual(host["Speed"], 0)
            self.assertTrue(host["NeedsSpeedUpdate"])

    def test_park_waterworks(self):
        for scene, rows in CURTAINS.items():
            s = Stage(scene).build()
            piece = SetPiece(s, *layout[scene]).build_rails()
            deploy(piece)
            stations = {pos: (kind, cap) for pos, kind, cap in piece.machines}
            for pos, kind, _ in s.fixtures:
                with self.subTest(scene=scene, kind=kind, p=pos):
                    self.check_supply(piece, pos, kind)
            for row, face, pool in rows:
                for p in row:
                    with self.subTest(scene=scene, p=p):
                        self.assertEqual(stations[piece.at(p)], ("flume_spillway_jumbo", 13500))
                        self.check_drop(piece, p, face, pool)
            fountains = {p for p, (key, _) in stations.items() if key.startswith("fountain_nozzle")}
            self.assertEqual(fountains, set(piece.fountain_delays))
            self.assertGreater(len(set(piece.fountain_delays.values())), 1)
            for delay in piece.fountain_delays.values():
                self.assertIn(delay, range(0, 25, 4))
