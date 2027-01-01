"""Deterministic unit fixtures for the measured carriage audit, independent of any playthrough."""

import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import numpy as np

import qa_paths as qa
from geometry import SetPiece
from harbour import piers, pistes
from stage_api import Stage
from test_paths import recording, straight
from worldbuild import packed


def poses(times, x=0., yaw=0., offset=(0, 0, 0)):
    data = np.zeros((len(times), 22))
    data[:, 0] = times
    data[:, 1] = 17
    data[:, 3:6] = qa.TRAIN_ANCHOR + offset
    data[:, 6:9] = data[:, 3:6] + .5
    data[:, 6] += x
    theta = np.radians(yaw)
    data[:, 9], data[:, 11] = np.cos(theta), np.sin(theta)
    data[:, 13] = 1
    data[:, 15], data[:, 17] = -np.sin(theta), np.cos(theta)
    return data


class TrainLogTest(unittest.TestCase):
    def test_pairs_by_server_tick_and_saved_layout(self):
        layout = {"home": ((0, 0, 0), 0), "coastline": ((-512, 0, 16), 0)}
        offset = (512, 64, -256)
        rows = recording([(i, 0, 0) for i in range(8)], in_tube=True)
        rows[[2, 6], 10] = 1
        data = poses(rows[:, 0], x=np.arange(len(rows)) * .25, yaw=90, offset=offset)
        with tempfile.TemporaryDirectory() as folder, patch.object(qa, "layout", layout):
            path = Path(folder) / "ride.npz"
            sidecar = path.with_suffix(".train.npz")
            np.savez(path, ride=rows)
            path.with_suffix(".layout.json").write_text(json.dumps(dict(layout, coastline=[offset, 0])))
            self.assertEqual(len(qa.load_probes(path)["coastline"][0]), 3)
            np.savez(sidecar, ride=data)
            motion = qa.load_probes(path)["coastline"][0][3]
            np.testing.assert_allclose(motion.origin[:, 0], 96 + np.arange(2, 6) * .25)
            expected = np.tile(qa.TRAIN_ANCHOR + [0, 1, 3], (4, 1))
            np.testing.assert_allclose(motion.local(motion.origin + [-3, 1, 0]), expected)
            np.savez(sidecar, elsewhere=data)
            with self.assertRaisesRegex(ValueError, "trial names"):
                qa.load_probes(path)
            np.savez(sidecar, ride=np.delete(data, 4, axis=0))
            with self.assertRaisesRegex(ValueError, "Missing carriage pose"):
                qa.load_probes(path)

    def test_rejects_stale_ambiguous_and_nonrigid_measurements(self):
        t = np.arange(5) * .05
        for column, value in [(0, .05), (1, 18), (2, 2), (3, 97), (6, np.nan), (9, -1), (9, 1.2),
                              (13, .98), (18, -1), (20, np.inf)]:
            data = poses(t)
            data[2, column] = value
            with self.subTest(column=column), self.assertRaises(ValueError):
                qa.TrainMotion(data, t, (0, 0, 0), 0)
        with self.assertRaisesRegex(ValueError, "22 finite columns"):
            qa.TrainMotion(poses(t)[:, :18], t, (0, 0, 0), 0)
        with self.assertRaisesRegex(ValueError, "tick sequence"):
            qa.TrainMotion(poses(t), t[[0, 1, 3, 4]], (0, 0, 0), 0)


class MovingRouteTest(unittest.TestCase):
    def setUp(self):
        self.blocks = qa.Blocks(Stage("test", 112))
        self.pieces = [straight((a, 37, 0), (b, 37, 0)) for a, b in [(34, 40), (45, 51), (64, 71)]]
        for number, p in enumerate(self.pieces):
            p.part = number
            p.ref = f"main/{number}"
        xs = (38, 39.8, 40.3, 42.5, 44.8, 46, 47.5, 49.25, 51, 52.75, 54.45, 55.25, 57.3,
              59.6, 61.8, 63.8, 64, 66)
        self.rows = recording([(x, 37, 0) for x in xs], in_tube=True)
        self.rows[2:6, 8] = self.rows[11:16, 8] = 0
        self.rows[2:6, 11] = 40
        # CarrierFlight's initial free sample stores the rider centre and
        # no longer knows where the original platform released the rider.
        self.rows[11, 2] = self.rows[11, 12] = 36.2
        travel = 1 + .25 * np.arange(len(xs))
        self.data = poses(self.rows[:, 0], travel)
        self.data[6:11, 2] = 1
        self.data[6:12, 18] = 1
        self.data[6:12, 19] = 51.5 + travel[6:12]
        self.data[6:12, 20:22] = [37.5, .5]

    def inspect(self, *, moving=True):
        motion = qa.TrainMotion(self.data, self.rows[:, 0], (0, 0, 0), 0) if moving else None
        return qa.inspect_probe("unit", False, self.rows, self.blocks, self.pieces,
                                list(zip(self.pieces, self.pieces[1:])), motion)

    def test_measured_lips_and_spines_in_both_frames(self):
        self.assertIn("gap 2: unexpected launch", self.inspect(moving=False)["issues"])
        result = self.inspect()
        self.assertEqual(result["issues"], [])
        self.assertEqual(result["hits"], [])
        self.assertEqual(result["spine_error"], 0.)
        self.assertEqual(result["train"]["roof_ticks"], 5)
        self.assertEqual(result["train"]["launch"]["train_xyz"], [51, 37, 0])
        self.assertEqual(result["flights"][0]["landing"]["xyz"], [47.5, 37, 0])
        self.assertEqual(result["flights"][0]["landing"]["train_xyz"], [45, 37, 0])
        self.assertEqual(result["flights"][1]["landing"]["xyz"], [64, 37, 0])

    def test_recorded_ownership_and_exact_lip_are_required(self):
        self.data[8, 2] = 0
        self.assertIn("unexpected carriage handoff", self.inspect()["issues"])
        self.data[8, 2] = 1
        self.data[11, 19] += .501
        self.assertIn("gap 2: unexpected launch", self.inspect()["issues"])
        self.data[11, 18] = 0
        self.assertIn("gap 2: missing carriage launch centre", self.inspect()["issues"])

    def test_bad_spine_or_wrong_crossing_is_not_hidden_by_the_carriage(self):
        for i in (0, 8, 17):
            self.rows[i, 13] += .081
            self.assertIn("off main spine or stale proof", self.inspect()["issues"])
            self.rows[i, 13] -= .081
        self.rows[6, 1] -= .25
        self.assertIn("gap 1: inspect receiving lip", self.inspect()["issues"])
        self.rows[11, 1] -= 1.
        self.assertIn("gap 2: rider did not cross the moving exit", self.inspect()["issues"])

    def test_log_cut_short_after_the_second_landing_never_passes(self):
        self.rows[-1, 8] = 0
        rows = np.vstack((self.rows[:2], self.rows))
        rows[:, 0] = np.arange(len(rows)) * .05
        rows[:, 1:4] += .5
        rows[:, 11:14] += .5
        rows[2, 10] = 1
        self.data[:, 0] = rows[2:, 0]
        layout = {"home": ((0, 0, 0), 0), "coastline": ((0, 0, 0), 0)}
        with tempfile.TemporaryDirectory() as folder, patch.object(qa, "layout", layout):
            path = Path(folder) / "cut.npz"
            np.savez(path, trip=rows)
            np.savez(path.with_suffix(".train.npz"), trip=self.data)
            with self.assertRaisesRegex(ValueError, "expected a complete ride"):
                qa.load_probes(path)
            errors = {}
            trial, final, observed, motion = qa.load_probes(path, errors=errors)["coastline"][0]
            self.assertIn("probe/trip", errors)
            self.assertEqual(len(observed), len(self.rows))
            result = qa.inspect_probe(trial, final, observed, self.blocks, self.pieces,
                                      list(zip(self.pieces, self.pieces[1:])), motion)
            self.assertEqual(result["train"]["launch"]["error"], 0.)
            self.assertTrue(any("3 departures, 2 arrivals" in issue for issue in result["issues"]))
            with patch("builtins.print"):
                self.assertNotEqual(qa.run([], path.with_suffix(".json"), proof=path, strict=False), 0)


class RecordedExitTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        stage = Stage("coastline")
        pistes(stage)
        cls.scene = SetPiece(stage, *piers["coastline"]).build_rails()
        cls.pieces, cls.gaps, _ = qa.build_pieces(cls.scene, 10)

    def test_measured_moving_mouth_is_not_the_assembly_mouth(self):
        # Actual adjacent rec13 measurements in stage coordinates, 103.50 and 103.55 s.
        rows = recording([(50.037437, 34.201069, -.517582), (50.920453, 33.541789, -.539559)])
        first = self.gaps[0][1]
        self.assertIsNone(qa.landing(rows, first))
        data = poses(rows[:, 0], x=[6.60315013, 6.95315003])
        data[-1, 2] = 1
        motion = qa.TrainMotion(data, rows[:, 0], (0, 0, 0), 0)
        local = rows.copy()
        local[:, 1:4] = motion.local(rows[:, 1:4])
        hit = qa.landing(local, first, world_rows=rows)
        self.assertIsNotNone(hit)
        self.assertGreater(hit["mouth_clearance"], 2.5)
        self.assertAlmostEqual(hit["xyz"][0] - hit["train_xyz"][0], 6.95315, places=3)

    def test_last_turn_has_no_gap_in_the_upper_wall(self):
        # At 109.10–109.15 s rec13 left the last open sector on the -Z side.
        rows = recording([(202.834361, 9.033721, -1.136927), (203.951378, 8.943042, -1.251282)])
        rows[0, 8] = 1
        hits, _ = qa.rider_clearance(rows, qa.Blocks(self.scene.stage), self.pieces, self.gaps)
        edge = next(p for p in self.pieces if np.array_equal(p.pos[0], [202, 9, 0])
                    and np.array_equal(p.pos[-1], [209, 9, 0]))
        self.assertTrue(any(hit.get("main") == edge.ref for hit in hits))
        self.assertTrue(edge.full)
        # Check both serialized directions, not just the QA geometry's interpretation.
        a, b = [self.scene.anchors[p] for p in ((202, 9, 0), (209, 9, 0))]
        for start, end in ((a, b), (b, a)):
            config = next(q["Config"] for q in self.scene.tiles[start]["SectorConfigs"] if q["Peer"] == packed(end))
            self.assertTrue(all(sector["Material"] == "BLOCK" for sector in config["Sectors"]))


class RelativeSweepTest(unittest.TestCase):
    def hits(self, points, **kwargs):
        stage = Stage("test", 112)
        stage.set(45, 30, 0, "copper_block")
        stage.set(43, 30, 0, "stone")
        rows = recording(points)
        motion = qa.TrainMotion(poses(rows[:, 0], **kwargs), rows[:, 0], (0, 0, 0), 0)
        blocks = qa.Blocks(stage)
        return [qa.rider_clearance(rows, blocks, [], motion=motion, carriage=k)[0] for k in (False, True)]

    def test_assembly_blocks_move_scenery_does_not(self):
        fixed, coach = self.hits([(42, 30, 0), (46, 30, 0)], x=3.)
        self.assertEqual([v["block"] for v in fixed], ["stone"])
        self.assertEqual(coach, [])
        fixed, coach = self.hits([(46, 30, 0), (50, 30, 0)], x=[3., 3.5])
        self.assertEqual(fixed, [])
        self.assertEqual([v["block"] for v in coach], ["copper_block"])
        self.assertGreater(coach[0]["xyz"][0], 47)
        self.assertEqual(coach[0]["frame"], "train")

    def test_turning_carriage_can_hit_between_ticks(self):
        # The rest-frame chord would miss by over one block. The yaw sweep
        # carries the coach corner through the rider between the two samples.
        fixed, coach = self.hits([(45, 30, 0)] * 2, yaw=[-12, 12])
        self.assertEqual(fixed, [])
        self.assertEqual([v["block"] for v in coach], ["copper_block"])


if __name__ == "__main__":
    unittest.main()
