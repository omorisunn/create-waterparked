"""The return jump's tandem heat uses real launch lanes and timed crossings."""

import unittest
from math import floor

import numpy as np

from geometry import SetPiece
from machinery import deploy
from stage_api import Stage
from stages import flying_pairs, returnway
from worldbuild import MOD, add


class FlyingPairsTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.stage = Stage("returnway").build()
        cls.scene = SetPiece(cls.stage, (-32, 64, 336), 3).build_rails()
        deploy(cls.scene)

    def test_each_launch_is_a_separate_pumped_open_flume(self):
        lanes = {tuple(r["points"]): r for r in self.stage.rails if not r["ride"]}
        self.assertEqual(len(returnway.BOATS), 8)
        self.assertEqual(sum(lane.side == 1 for lane in flying_pairs.HEAT), 4)
        self.assertGreaterEqual(min(np.diff(sorted(lane.x for lane in flying_pairs.HEAT))), 4)
        for launch in flying_pairs.HEAT:
            with self.subTest(x=launch.x):
                path = launch.lane()
                spec = lanes[tuple(path)]
                self.assertTrue(spec["wet"])
                self.assertFalse(spec["closed"])
                for point in path:
                    anchor = self.scene.anchors[point]
                    host = self.scene.tiles[anchor]
                    self.assertEqual(bool(host["WaterActive"]), point == path[0])
                    if point == path[0]:
                        pump = self.scene.tiles[add(anchor, (0, -1, 0))]
                        self.assertEqual(pump["id"], MOD + "creative_pump")
                        self.assertEqual(pump["Selected"]["id"], "minecraft:water")

    def test_flight_samples_hit_the_water_before_the_wake(self):
        for launch, boat in zip(flying_pairs.HEAT, returnway.BOATS, strict=True):
            with self.subTest(x=launch.x):
                points = np.array(boat["points"])
                start = boat["crest"] - 0.5 * boat["duration"]
                self.assertGreater(start, 0)
                dt = boat["duration"] / (len(points) - 1)
                x, y, z = points.T
                np.testing.assert_allclose(x, launch.x + 0.5)
                self.assertTrue(np.all(np.diff(z) * launch.side <= 0))
                rel = (z - 0.5) * launch.side
                self.assertAlmostEqual(
                    np.interp(launch.cross - start, np.arange(len(z)) * dt, rel), 0, places=3
                )
                landing = round(boat["impact"] / dt)
                self.assertAlmostEqual(landing * dt, boat["impact"], places=4)
                self.assertAlmostEqual(rel[landing], -launch.goal, places=4)
                self.assertEqual(y[landing], flying_pairs.SURFACE)
                airborne = points[:landing][rel[:landing] < launch.lip - 2]
                self.assertGreater(len(airborne), 25)
                np.testing.assert_allclose(np.diff(airborne[:, 1], n=2) / dt**2, -32, atol=0.06)
                np.testing.assert_allclose(np.diff(airborne[:, 2], n=2), 0, atol=0.00003)
                self.assertLess(abs(z[-1] - z[-2]) / dt, 0.1)
                for k in set(map(floor, z[landing:])):
                    for n in range(10, 17):
                        self.assertEqual(self.stage.get(launch.x, n, k), "water" if n <= returnway.W else "air")


if __name__ == "__main__":
    unittest.main()
