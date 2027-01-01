"""Real map Beziers and native cells. These tests need neither a save nor a client."""

import unittest

from geometry import SetPiece
from ghost_walls import CAP, plan
from stage_api import Stage
from worldbuild import packed


def corridor(*, closed=True, side=False):
    s = Stage("test", 32)
    if side:
        s.rail([(0, 10, 20), (16, 10, 20)], closed=True, wet=False)
    s.rail([(0, 0, 0), (16, 0, 0)], closed=closed, wet=False, ride=not side)
    return s


def aperture(s, material="stone"):
    s.box(8, -6, -6, 8, 6, 6, material)
    s.box(8, -2, -2, 8, 2, 2, "air")


class GhostWallsTest(unittest.TestCase):
    def test_original_stone_survives_excavation_without_collision_blocks(self):
        s = corridor()
        s.box(8, -6, -6, 8, 6, 6, "deepslate")
        s.set(8, 1, -1, "dripstone_block")
        piece = SetPiece(s).build_rails()
        before = s.data.copy()
        parts = plan(piece)
        expected = {(8, y, z) for y in range(-2, 3) for z in range(-2, 3) if 1 < y*y + z*z <= 5}
        self.assertEqual({p.cell for p in parts}, expected)
        self.assertEqual(len(parts), len(expected))
        for part in parts:
            self.assertEqual(part.source, "cut")
            self.assertEqual(part.block, piece.carved_states[part.cell])
            self.assertEqual(s.get(*part.cell), "air")
            self.assertAlmostEqual(part.t, .5)
        self.assertEqual(next(p.angle for p in parts if p.cell == (8, 2, 0)), 90.)
        self.assertEqual(next(p.angle for p in parts if p.cell == (8, 0, -2)), 0.)
        self.assertTrue((s.data == before).all())

    def test_square_aperture_reaches_corners_and_keeps_skirting_on_side_line(self):
        s = corridor(side=True)
        aperture(s, "tidalshow:wallpaper_1")
        for a, b in ((-6, -3), (3, 6)):
            s.box(8, -2, a, 8, -2, b, "tidalshow:wallpaper_2")
        piece = SetPiece(s, (-96, 48, 64), 3).build_rails()
        parts = plan(piece)
        self.assertEqual(len(parts), 20)
        for part in parts:
            self.assertEqual((part.way, part.source), (1, "wall"))
            self.assertEqual(part.block, "tidalshow:wallpaper_2" if part.cell[1] == -2 else "tidalshow:wallpaper_1")
        self.assertEqual(piece.seal_walls(), 20)
        cells = {packed(piece.at(p.cell)) for p in parts}
        for endpoint in (parts[0].p, parts[0].q):
            entries = piece.tiles[piece.anchors[endpoint]]["GhostBlocks"]
            self.assertEqual({int(e["Cell"]) for e in entries}, cells)
            self.assertTrue(all(e["FixedCell"] for e in entries))

    def test_no_patches_above_an_open_half_or_through_other_tubes(self):
        s = corridor(closed=False)
        s.box(8, -6, -6, 8, 6, 6, "stone")
        lower = plan(SetPiece(s).build_rails())
        self.assertTrue(lower)
        self.assertTrue(all(p.cell[1] < 0 and 180 < p.angle < 360 for p in lower))

        s = corridor()
        aperture(s)
        s.rail([(0, 0, 4), (16, 0, 4)], closed=True, wet=False, ride=False)
        s.box(8, -2, 2, 8, 2, 6, "air")
        parts = plan(SetPiece(s).build_rails())
        self.assertTrue(parts)
        for part in parts:
            _, y, z = part.cell
            other = 0 if part.way else 4
            self.assertGreater(y*y + (z-other)**2, 2.79**2)

    def test_rejects_a_floor_remote_plates_and_non_wall_materials(self):
        s = corridor()
        s.box(0, -3, -10, 16, -3, 10, "tidalshow:yellow_carpet")
        s.box(0, 3, -10, 16, 3, 10, "tidalshow:yellow_ceiling")
        for z in (-6, 6):
            s.box(8, -2, z-2, 8, 2, z+2, "black_concrete")
        self.assertEqual(plan(SetPiece(s).build_rails()), [])
        for block in ("water", "glass", "oak_slab", "iron_bars", "sea_lantern", "create:mechanical_bearing"):
            with self.subTest(block=block):
                s = corridor()
                aperture(s, block)
                self.assertEqual(plan(SetPiece(s).build_rails()), [])

    def test_gate_swept_volume_stays_clear(self):
        s = corridor()
        aperture(s)
        s.gate((9, -3, -3), (9, 3, 3), "waxed_cut_copper")
        self.assertEqual(plan(SetPiece(s).build_rails()), [])

    def test_multiple_walls_respect_curve_budget_and_repeatability(self):
        s = corridor()
        for x in range(1, 16, 2):
            s.box(x, -6, -6, x, 6, 6, "stone")
        piece = SetPiece(s).build_rails()
        parts = plan(piece)
        self.assertEqual(parts, plan(piece))
        self.assertEqual(len({p.cell for p in parts}), CAP)
        self.assertEqual(len(parts), CAP)

    def test_exact_joint_can_share_budget_without_filling_an_open_top(self):
        s = Stage("test", 32)
        s.rail([(0, 0, 0), (12, 0, 0)], closed=True, wet=False)
        s.rail([(12, 0, 0), (24, 0, 0)], wet=False)
        for x in (2, 4, 6, 8, 12):
            s.box(x, -6, -6, x, 6, 6, "stone")
        parts = plan(SetPiece(s).build_rails())
        self.assertEqual(sum(p.p[0] == 0 for p in parts), CAP)
        shared = [p for p in parts if p.p[0] == 12]
        self.assertEqual(len(shared), 9)
        self.assertTrue(all(p.t == 0 and p.cell[0] == 12 and p.cell[1] <= 0 for p in shared))
        self.assertEqual(len({p.cell for p in parts}), len(parts))


if __name__ == "__main__":
    unittest.main()
