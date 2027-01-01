"""The coastal wave lanes must catch riders coming from the moving train."""

import unittest

import numpy as np

import qa_paths as qa
from geometry import SetPiece
from stage_api import Stage
from worldbuild import MOD


# Consecutive 20 Hz capsule centres in the coast stage's block-centred frame.
# Three recorded approaches and the low arc from a train-exit velocity sweep.
APPROACHES = {
    "high": ((96.70161, 26.85018, -17.49048), (98.04967, 26.37614, -17.45558)),
    "straight": ((95.79312, 24.51387, -18.32094), (97.07204, 23.91177, -18.32155)),
    "lateral": ((95.64063, 23.42398, -16.49134), (97.18826, 22.87944, -16.31500)),
    "low": ((94.85030, 22.34801, -16.67075), (95.99200, 21.50713, -16.58080)),
}


class CoastJumpTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.scene = SetPiece(Stage("coast").build(), (0, 0, 0)).build_rails()
        cls.pieces, gaps, _ = qa.build_pieces(cls.scene, 10)
        ((cls.launch, cls.receiver),) = gaps

    def test_capsule_clears_the_opening_and_visible_rim(self):
        self.assertGreater(self.receiver.pos[0, 0] - self.launch.pos[-1, 0], 20)
        for name, pair in APPROACHES.items():
            with self.subTest(approach=name):
                rows = np.zeros((2, 14))
                rows[1, 0] = .05
                rows[:, 1:4] = pair
                hit = qa.landing(rows, self.receiver)
                self.assertIsNotNone(hit)
                self.assertGreater(hit["mouth_clearance"], 1.0)
                self.assertGreater(hit["visible_clearance"], 1.0)

    def test_water_feed_and_glass_follow_the_receiving_anchor(self):
        edge = self.scene.hero[self.receiver.index]
        x, y, z = host = self.scene.anchors[edge["p"]]
        tag = self.scene.tiles[host]
        self.assertTrue(tag["WaterActive"])
        self.assertEqual(self.scene.tiles[x, y - 1, z]["id"], MOD + "creative_pump")
        self.assertTrue(all(self.scene.stage.get(x, j, z) != "air" for j in range(y - 1)))
        sectors = tag["SectorConfigs"][0]["Config"]["Sectors"]
        self.assertEqual(sectors[-1]["Block"], "minecraft:light_blue_stained_glass")

    def test_taper_clears_the_parallel_racing_lanes(self):
        taper = [p for p in self.pieces if not p.way and self.receiver.index <= p.index <= self.receiver.index + 1]
        neighbours = [p for p in self.pieces if p.way and any(
            qa.overlap(p.low, p.high, q.low, q.high) for q in taper
        )]
        self.assertEqual(qa.crossings(taper + neighbours), [])
        self.assertEqual(qa.Blocks(self.scene.stage).contacts(taper), [])


if __name__ == "__main__":
    unittest.main()
