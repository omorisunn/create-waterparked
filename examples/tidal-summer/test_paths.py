"""Regression tests for geometry, flight evidence and the collision audit."""

import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import numpy as np

import course
import qa_paths as qa
from geometry import SetPiece
from stage_api import Stage
from worldbuild import makepath


def straight(start, end, *, way=0, closed=False, r=1.1):
    spec = dict(kind="rail", points=[start, end], ride=way == 0, color="red_concrete", r=r, closed=closed)
    return qa.Piece(Stage("test", 32), makepath([spec])[0], way, 0, 0, 4)


def recording(points, *, in_tube=False):
    rows = np.zeros((len(points), 14))
    rows[:, 0] = np.arange(len(points)) * .05
    rows[:, 1:4] = points
    rows[:, 8] = int(in_tube)
    rows[:, 11:14] = points
    return rows


class GeometryTest(unittest.TestCase):
    def test_real_anchor_radius_and_glass_apply_only_to_rider_lane(self):
        with patch.dict(course.GLAZED, {"test": {0}}), patch.dict(course.RADII, {"test": {0: 3, 10: 2}}):
            s = Stage("test", 32)
            s.rail([(0, 0, 0), (10, 0, 0)], r=1.1)
            s.rail([(0, 0, 8), (10, 0, 8)], r=1.1, ride=False, wet=False)
            scene = SetPiece(s).build_rails()
            (main, side), _, _ = qa.build_pieces(scene, 4)
            host = scene.tiles[scene.anchors[(0, 0, 0)]]
            top = host["SectorConfigs"][0]["Config"]["Sectors"][1]
            self.assertEqual(str(top["Block"]), "minecraft:light_blue_stained_glass")
            self.assertEqual(main.describe()["top"], "glass")
            self.assertEqual(side.describe()["top"], "open")
            self.assertEqual(main.dirs.shape[1], 9)
            self.assertEqual(side.dirs.shape[1], 5)
            np.testing.assert_allclose(main.inner[[0, main.portal_index, -1]], [2.9, 2.4, 1.9])
            np.testing.assert_allclose(side.inner, 1.)
            self.assertAlmostEqual(main.high[1], 3.4)
            host["Radius"] = 2.5
            with self.assertRaisesRegex(ValueError, "radius and course disagree"):
                qa.build_pieces(scene, 4)

    def test_flight_has_independent_lips_and_no_fake_rail(self):
        s = Stage("test", 32)
        s.rail([(0, 5, 0), (5, 5, 0)])
        s.flight([(5, 5, 0), (10, 90, 0), (15, 5, 0)])
        s.rail([(15, 5, 0), (20, 5, 0)])
        s.rail([(10, 5, -5), (10, 5, 5)], ride=False, wet=False)
        scene = SetPiece(s).build_rails()
        scene.tiles[scene.anchors[(15, 5, 0)]]["OpenEndExtension"] = 1.25
        pieces, gaps, joints = qa.build_pieces(scene, 4)
        self.assertEqual((len(pieces), len(gaps), joints), (3, 1, []))
        left, right = gaps[0]
        np.testing.assert_allclose(left.pos[-1], [5.5, 5, 0])
        np.testing.assert_allclose(right.pos[0], [13.75, 5, 0])
        self.assertEqual(qa.crossings(pieces), [])
        self.assertGreater(qa.alignment(np.array([[10., 5., 0.]]), [left, right]), 3)

    def test_unpaired_flight_is_not_silently_dropped(self):
        s = Stage("test", 32)
        s.rail([(0, 5, 0), (4, 5, 0)])
        s.flight([(4, 5, 0), (8, 5, 0)])
        with self.assertRaisesRegex(ValueError, "without both physical lips"):
            qa.build_pieces(SetPiece(s).build_rails(), 4)

    def test_open_top_passes_while_glass_cap_hits(self):
        lower = straight((-4, 0, 0), (4, 0, 0))
        upper = straight((0, 2.3, -4), (0, 2.3, 4), way=1)
        self.assertEqual(qa.crossings([lower, upper]), [])
        with patch.dict(course.GLAZED, {"test": {-4}}):
            glazed = straight((-4, 0, 0), (4, 0, 0))
            self.assertEqual(len(qa.crossings([glazed, upper])), 1)

    def test_adjacent_faces_are_not_penetrations(self):
        a = straight((0, 0, 0), (4, 0, 0))
        b = straight((4, 0, 0), (8, 0, 0))
        self.assertEqual(qa.crossings([a, b]), [])
        intersecting = straight((2, 0, -4), (2, 0, 4), way=1)
        self.assertEqual(len(qa.crossings([a, intersecting])), 1)

    def test_foreign_tube_entirely_inside_large_bore(self):
        outer = straight((0, 0, 0), (10, 0, 0), closed=True, r=4.95)
        small = straight((2, 0, 0), (8, 0, 0), way=1)
        self.assertEqual(qa.crossings([outer, small])[0]["kind"], "a_bore")

    def test_steep_bend_folds_but_straight_taper_does_not(self):
        with patch.dict(course.RADII, {"test": {0: 4, 4: 2}}):
            curve = straight((0, 0, 0), (4, 0, 0))
        self.assertLess(curve.fold.max(), 1)
        s = Stage("test", 32)
        s.rail([(0, 5, 0), (2, 5, 0), (2, 5, 2)], r=4)
        edge = makepath(s.path)[0]
        self.assertGreater(qa.Piece(s, edge, 0, 0, 0, 4).fold.max(), 1)


class ClearanceTest(unittest.TestCase):
    def test_fast_flight_sweeps_between_samples(self):
        s = Stage("test", 32)
        s.set(0, 0, 0, "glass_pane")
        rows = recording([(-3, 0, 0), (3, 0, 0)])
        hits, near = qa.rider_clearance(rows, qa.Blocks(s), [])
        self.assertEqual(len(hits), 1)
        self.assertTrue(hits[0]["airborne"])
        self.assertAlmostEqual(hits[0]["xyz"][0], -.4125, places=4)
        self.assertEqual(near["flight"]["gap"], 0.)

    def test_motion_needs_simultaneous_axis_overlap(self):
        s = Stage("test", 32)
        s.set(0, 0, 0, "barrier")
        rows = recording([(-2, 0, 0), (0, 0, 2)])
        hits, near = qa.rider_clearance(rows, qa.Blocks(s), [])
        self.assertEqual(hits, [])
        self.assertAlmostEqual(near["flight"]["gap"], .15, places=3)

    def test_seated_body_flight_feet_and_open_decorated_gate(self):
        s = Stage("test", 32)
        s.gate((-1, 0, 0), (-1, 2, 0), "iron_block")
        s.set(-1, 0, 0, "gold_block")
        s.set(1, 0, 0, "create_waterparked:waterslide_anchor[facing=up]")
        for in_tube in (True, False):
            rows = recording([(-3, .45, 0), (3, .45, 0)], in_tube=in_tube)
            hits, _ = qa.rider_clearance(rows, qa.Blocks(s), [])
            self.assertEqual([h["block_xyz"] for h in hits], [] if in_tube else [(1, 0, 0)])

    def test_fence_collision_extends_into_clear_voxel_above(self):
        s = Stage("test", 32)
        s.set(0, 0, 0, "oak_fence[east=true,west=true]")
        rows = recording([(-2, 1.4, 0), (2, 1.4, 0)])
        hits, _ = qa.rider_clearance(rows, qa.Blocks(s), [])
        self.assertEqual([h["block_xyz"] for h in hits], [(0, 0, 0)])

    def test_stair_exit_clears_heels_but_keeps_both_treads_solid(self):
        s = Stage("test", 32)
        for facing, dx, dz in (("west", -1, 0), ("east", 1, 0), ("north", 0, -1), ("south", 0, 1)):
            for half, sign in (("bottom", 1), ("top", -1)):
                s.set(0, 0, 0, f"minecraft:oak_stairs[facing={facing},half={half}]")
                blocks = qa.Blocks(s)
                for offset, y, hit in ((-.5, .43, False), (.5, .43, True), (-.5, .2, True)):
                    with self.subTest(facing=facing, half=half, offset=offset, y=y):
                        p = (dx * offset, sign * y, dz * offset)
                        hits, _ = qa.rider_clearance(recording([p, p], in_tube=True), blocks, [])
                        self.assertEqual(bool(hits), hit)

    def test_stair_corners_and_first_contact(self):
        s = Stage("test", 32)
        for shape, occupied in (("outer_left", {(-1, 1)}), ("inner_right", {(-1, 1), (-1, -1), (1, -1)})):
            s.set(0, 0, 0, f"oak_stairs[facing=west,shape={shape}]")
            blocks = qa.Blocks(s)
            for x in (-1, 1):
                for z in (-1, 1):
                    p = (x * .5, .43, z * .5)
                    hits, _ = qa.rider_clearance(recording([p, p], in_tube=True), blocks, [])
                    self.assertEqual(bool(hits), (x, z) in occupied)
        s.set(0, 0, 0, "oak_stairs[facing=west]")
        rows = recording([(-1, .5, 0), (1, -.5, 0)], in_tube=True)
        hits, _ = qa.rider_clearance(rows, qa.Blocks(s), [])
        self.assertEqual(len(hits), 1)
        self.assertAlmostEqual(hits[0]["xyz"][0], -.85, places=4)

    def test_wall_and_bore_are_separate(self):
        s = Stage("test", 32)
        s.set(0, -1, 0, "stone")
        s.set(1, 0, 0, "water")
        s.set(2, 0, 0, "glass")
        tube = straight((-4, 0, 0), (4, 0, 0), closed=True, r=1.1)
        contacts = qa.Blocks(s).contacts([tube])
        self.assertEqual({(h["block"], h["area"]) for h in contacts},
                         {("stone", "wall"), ("stone", "bore"), ("glass", "bore")})

    def test_measured_jump_through_gap_can_hit_a_side_wall(self):
        side = straight((0, 0, -3), (0, 0, 3), way=1)
        blocks = qa.Blocks(Stage("test", 32))
        for y in (1., -.5):
            rows = recording([(-4, y, 0), (4, y, 0)])
            hits, _ = qa.rider_clearance(rows, blocks, [side])
            self.assertEqual([h["side"] for h in hits], [] if y > 0 else ["side1/0"])

    def test_flight_can_clip_another_section_of_the_main_line(self):
        before = straight((-10, 0, 0), (-4, 0, 0))
        after = straight((4, 0, 0), (10, 0, 0))
        other = straight((0, 0, -4), (0, 0, 4))
        rows = recording([(-4, -.5, 0), (-3, -.5, 0), (3, -.5, 0), (4, -.5, 0)])
        rows[[0, 3], 8] = 1
        blocks = qa.Blocks(Stage("test", 32))
        hits, _ = qa.rider_clearance(rows, blocks, [before, after, other], [(before, after)])
        self.assertEqual([h["main"] for h in hits], [other.ref])

    def test_stale_probe_transform_is_rejected_before_grid_allocation(self):
        rows = recording([(0, 0, 0), (3000000, 0, -9000000)])
        blocks = qa.Blocks(Stage("test", 32))
        with self.assertRaisesRegex(ValueError, "outside"):
            qa.rider_clearance(rows, blocks, [])

    def test_mouth_crossing_direction_and_seated_capsule(self):
        receiver = straight((0, 0, 0), (8, 0, 0))
        rows = recording([(-1, 0, 0), (1, 0, 0)])
        hit = qa.landing(rows, receiver)
        self.assertEqual(hit["mouth_clearance"], .48)
        self.assertEqual(hit["t"], .025)
        self.assertIsNone(qa.landing(rows[::-1], receiver))
        rows[:, 3] = 1.2
        self.assertLess(qa.landing(rows, receiver)["mouth_clearance"], -.012)


class RecordingTest(unittest.TestCase):
    def test_portal_breaks_and_capture_time_rotation(self):
        moved = {"home": ((0, 0, 0), 0), "next": ((0, 0, 0), 2)}
        with tempfile.TemporaryDirectory() as folder, patch.object(qa, "layout", moved):
            path = Path(folder) / "trial.npz"
            positions = [[.5, 2.5, .5], [1.5, 2.5, .5], [95.5, 82.5, 11.5],
                         [95.5, 82.5, 12.5], [5.5, 2.5, .5], [6.5, 2.5, .5]]
            rows = recording(positions, in_tube=True)
            rows[[2, 4], 10] = 1
            np.savez(path, trial=rows)
            capture = {"home": [[0, 0, 0], 0], "next": [[100, 80, 10], 1]}
            path.with_suffix(".layout.json").write_text(json.dumps(capture))
            data = qa.load_probes(path)
            self.assertEqual([final for _, final, _ in data["home"]], [False, True])
            sample = data["next"][0][2]
            np.testing.assert_allclose(sample[:, 1:4], [[1, 2, 4], [2, 2, 4]])
            np.testing.assert_allclose(sample[:, 11:14], sample[:, 1:4])
            np.savez(path, trial=rows[:4])
            with self.assertRaisesRegex(ValueError, "complete ride"):
                qa.load_probes(path)

    def test_room_passages_use_one_frame_without_interpolating_through_walls(self):
        layout = {"home": ((0, 0, 0), 0), "liminal": ((0, 0, 0), 0)}
        points = [(2 * i, 0, 0) for i in range(2 * (3 + len(qa.HALLS)))]
        rows = recording(points, in_tube=True)
        rows[2::2, 10] = 1
        with tempfile.TemporaryDirectory() as folder, patch.object(qa, "layout", layout):
            path = Path(folder) / "through.npz"
            np.savez(path, trial=rows)
            visits = qa.load_probes(path)
        self.assertEqual(len(visits["liminal"]), 1)
        self.assertEqual(len(visits["liminal"][0][2]), 2 * (1 + len(qa.HALLS)))
        scene = Stage("test", 32)
        scene.set(3, 0, 0, "stone")
        sample = rows[:4].copy()
        sample[2:, 2] = sample[2:, 12] = 1
        sample[:, 9] = 1
        self.assertFalse(qa.wet_rises(sample))
        self.assertFalse(qa.rider_clearance(sample, qa.Blocks(scene), [])[0])
        sample[2, 10] = 0
        self.assertTrue(qa.wet_rises(sample))
        self.assertTrue(qa.rider_clearance(sample, qa.Blocks(scene), [])[0])

    def test_wet_rise_reporting_ignores_airborne_and_dry_samples(self):
        rows = recording([(i, i, 0) for i in range(7)], in_tube=True)
        rows[:6, 9] = 1
        rows[2, 8] = 0
        self.assertEqual([r["t"] for r in qa.wet_rises(rows)], [[0., .05], [.15, .25]])

    def test_stop_at_real_pool_after_release(self):
        s = Stage("test", 32)
        s.set(4, 0, 0, "water")
        s.set(4, -2, 0, "stone")
        tube = straight((0, 0, 0), (3, 0, 0))
        rows = recording([(1, 0, 0), (3, 0, 0), (4, .25, 0), (4, -2, 0)])
        rows[:2, 8] = 1
        result = qa.inspect_probe("garden", True, rows, qa.Blocks(s), [tube], [])
        self.assertEqual(result["splash"]["ignored"], 1)
        self.assertEqual(result["hits"], [])
        self.assertEqual(result["issues"], [])
        s.set(4, 0, 0, "air")
        miss = qa.inspect_probe("garden", True, rows, qa.Blocks(s), [tube], [])
        self.assertIn("missed landing pool", miss["issues"])
        self.assertTrue(miss["hits"])


if __name__ == "__main__":
    unittest.main()
