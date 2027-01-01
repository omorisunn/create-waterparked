"""Geometry contracts for the Coralie, before any rail or Sable plot exists."""

import math
import unittest

import numpy as np
from scipy import ndimage

import sky_rigging
from geometry import SetPiece
from stage_api import Stage
from stages import skyship
from worldbuild import add


class SkyshipTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.ship = skyship.flagship()
        sky_rigging.fit(cls.ship)
        cls.points = np.asarray(list(cls.ship)) + skyship.PIVOT

    def test_connected_shell_and_keel(self):
        lo, hi = np.asarray(skyship.BOX)
        self.assertTrue(np.all((self.points >= lo) & (self.points <= hi)))
        self.assertIn((0, 0, 0), self.ship)
        self.assertLessEqual(len(self.ship), 9800)  # reserve 700 blocks for track and pylons
        voxels = np.zeros(hi - lo + 3, bool)
        voxels[tuple((self.points - lo + 1).T)] = True
        self.assertEqual(ndimage.label(voxels)[1], 1)  # faces only, like the assembly search

        # Fins, bands and saddles must never puncture the fabric.
        fabric = np.asarray([b == skyship.CANVAS for b in self.ship.values()])
        voxels.fill(False)
        voxels[tuple((self.points[fabric] - lo + 1).T)] = True
        self.assertEqual(ndimage.label(voxels)[1], 1)
        gas = ndimage.binary_fill_holes(voxels) & ~voxels
        self.assertEqual(ndimage.label(gas)[1], 1)
        self.assertGreater(gas.sum(), 25000)
        self.assertFalse(gas[tuple((self.points[~fabric] - lo + 1).T)].any())

    def test_lift_cell_faces_broadside_and_balconies_carry_both_lips(self):
        from sky_course import DECK

        fabric = self.points[[b == skyship.CANVAS for b in self.ship.values()]]
        # The rider flies in along X. Show the long side before boarding.
        self.assertEqual(tuple(np.ptp(fabric, axis=0) + 1), (31, 31, 69))
        for x, y, z in (DECK[0], DECK[-1]):
            u, _, w = np.subtract((x, y, z), skyship.PIVOT)
            self.assertEqual(self.ship[u, 0, w], skyship.SEAM)
            self.assertEqual(self.ship[u, -1, w], skyship.SEAM)
            self.assertTrue(all((u, 0, w + i) in self.ship for i in range(-2, 3)))

    def test_mouth_and_spiral_clearance(self):
        x, y, z = self.points.T
        mouths = (abs(z) <= 5) & (((y >= 14) & (y <= 26)) | ((y >= -2) & (y <= 5)))
        self.assertFalse(mouths.any())
        r = np.hypot(x-168, z-14)
        self.assertFalse(((abs(r-14) <= 3.5) & (y >= -1) & (y <= 21)).any())

        # Leave a direct, unobstructed footing for both turns. The straight
        # stringer also accepts a change of anchor spacing at either mouth.
        feet = {(u, -14) for u in range(-30, 31)}
        for i in range(16):
            angle = i * math.pi / 8
            feet.add((round(14 * math.sin(angle)), round(-14 * math.cos(angle))))
        for u, w in ((4, 6), (4, 10), (6, 6), (8, 5), (5, 8), (9, 0), (0, 9)):
            for i in (-1, 1):
                for j in (-1, 1):
                    feet.add((i*u, j*w))
        for u, w in feet:
            self.assertIn((u, 0, w), self.ship)
            self.assertTrue(all((u, v, w) not in self.ship for v in range(1, 34)))

    def test_stays_match_rows_and_leave_free_spans(self):
        stays = list(sky_rigging.stays())
        self.assertEqual(len(stays), 16)
        for side in (-1, 1):
            # Simulated pairs these rows in increasing plot Z order.
            for end, h, w in ((0, 4, 22), (1, 34, 21)):
                row = [pair[end] for pair in stays if side * pair[end][0] > 0]
                self.assertEqual(len(set(row)), 8)
                self.assertEqual(row, sorted(row))
                self.assertTrue(all((y, x) == (h, w*side) and abs(z) <= 25 for x, y, z in row))
        for deck, beam in stays:
            self.assertEqual(self.ship[deck], sky_rigging.DECK)
            self.assertEqual(self.ship[beam], sky_rigging.BEAM)
            self.assertIn(add(deck, (0, -1, 0)), self.ship)
            self.assertIn(add(beam, (0, 1, 0)), self.ship)
            self.assertLess(math.dist(deck, beam), 40)  # default max_rope_range
            ray = np.linspace(add(deck, (0, 1, 0)), add(beam, (0, -1, 0)), 129)
            # Loading and departure cross both rows of lines. Keep a gap
            # for either lip, allowing for rope deflection off the chord.
            self.assertGreaterEqual(np.min(np.abs(ray[:, 2] + 14)), 4)
            for point in np.rint(ray).astype(int):
                self.assertNotIn(tuple(point), self.ship)

    def test_connectors_are_empty_until_real_assembly(self):
        stage = Stage("skyport", 224)
        self.assertEqual(len(skyship.build(stage)), len(self.ship))
        piece = SetPiece(stage)
        sky_rigging.tiles(piece)
        expected = {piece.at(add(skyship.PIVOT, end)) for pair in sky_rigging.stays() for end in pair}
        self.assertEqual(set(piece.tiles), expected)
        for tile in piece.tiles.values():
            self.assertEqual(tile["id"], sky_rigging.CONNECTOR)
            self.assertEqual(set(tile), {"x", "y", "z", "id", "keepPacked"})
        with self.assertRaisesRegex(ValueError, "occupied"):
            sky_rigging.tiles(piece)

    def test_docked_ferries_keep_small_plans_without_hooks(self):
        ship = skyship.plans("blue_wool", "yellow_wool")
        self.assertIn("blue_wool", ship.values())
        self.assertIn("yellow_wool", ship.values())
        self.assertFalse(any(b.startswith(sky_rigging.CONNECTOR) for b in ship.values()))
        self.assertTrue(all(abs(x) <= 22 and -1 <= y <= 31 and abs(z) <= 12 for x, y, z in ship))


if __name__ == "__main__":
    unittest.main()
