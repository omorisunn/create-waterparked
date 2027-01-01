"""Geometry and measured handoff tests. No game, client capture or saved map required."""

import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import numpy as np

import qa_paths as qa
from geometry import SetPiece
from harbour import pistes
from sky_course import KEEL, TRAVEL
from stage_api import Stage
from test_paths import recording


def poses(cls, times, pivot, yaw, delta=0, offset=(0, 0, 0)):
    """The 22-column sidecar registers a known point, which need not be the axis."""
    data = np.zeros((len(times), 22))
    data[:, 0], data[:, 1] = times, 17 + cls.part
    data[:, 3:6] = cls.anchor + offset
    a = np.deg2rad(yaw)
    data[:, 9], data[:, 11] = np.cos(a), np.sin(a)
    data[:, 13] = 1
    data[:, 15], data[:, 17] = -np.sin(a), np.cos(a)
    data[:, 6:9] = ((cls.anchor - pivot) @ data[:, 9:18].reshape(-1, 3, 3)
                    + pivot + np.asarray(offset) + .5 + delta)
    return data


class HarbourSidecarTest(unittest.TestCase):
    def test_captured_layout_and_missing_pose(self):
        placement = {"home": ((0, 0, 0), 0), "skyport": ((1456, 96, 432), 0)}
        offset = placement["skyport"][0]
        rows = recording([(i, 0, 0) for i in range(10)], in_tube=True)
        rows[[2, 4, 8], 10] = 1  # entrance, internal reef crossing, return home
        with tempfile.TemporaryDirectory() as work, patch.object(qa, "layout", placement):
            target = Path(work) / "p.npz"
            np.savez(target, run=rows)
            for cls in qa.HARBOUR:
                a = poses(cls, rows[:, 0], cls.anchor, 0, offset=offset)
                np.savez(target.with_suffix(f".{cls.name}.npz"), run=a)
            _, _, ride, frames = qa.load_probes(target)["skyport"][0]
            self.assertEqual(len(ride), 6)
            self.assertEqual([f.name for f in frames], ["turn", "lift", "vessel"])
            for f in frames:
                np.testing.assert_allclose(f.origin[0], f.anchor)
            file = target.with_suffix(".vessel.npz")
            np.savez(file, wrong=a)
            with self.assertRaisesRegex(ValueError, "trial names"):
                qa.load_probes(target)
            np.savez(file, run=np.delete(a, 5, axis=0))
            with self.assertRaisesRegex(ValueError, "Missing vessel pose"):
                qa.load_probes(target)
            a[4, 11] = .1
            np.savez(file, run=a)
            with self.assertRaisesRegex(ValueError, "rigid rotation"):
                qa.load_probes(target)

    def test_earlier_independent_berth_measurement(self):
        # Arrival at the far dock in the independent sky18 capture. This
        # format records only the pivot and a heading, with no free-flight lip.
        old = np.array([[2177, 1, 1672.4978, 89.5, 500.4999, 0, 0, 1],
                        [2178, 0, 1672.4978, 89.5, 500.4999, 0, 0, 1]])
        frame = qa.VesselMotion(old, old[:, 0]/20, (1456, 96, 432), 0)
        self.assertTrue(frame.legacy)
        self.assertEqual(list(frame.has_lip), [False, False])
        np.testing.assert_allclose(frame.placed([198.5, 1, 0])[1], [229.9978, 1, 98.4999])
        np.testing.assert_allclose(frame.local(frame.placed([198.5, 1, 0]))[1], [198.5, 1, 0])

    def test_truncated_harbour_is_diagnostic_only(self):
        layout = {"home": ((0, 0, 0), 0), "skyport": ((0, 0, 0), 0)}
        for portals in ([2], [2, 5]):
            with tempfile.TemporaryDirectory() as work, patch.object(qa, "layout", layout):
                path = Path(work) / "cut.npz"
                rows = recording([(i, 0, 0) for i in range(8)], in_tube=True)
                rows[portals, 10] = 1
                np.savez(path, run=rows)
                np.savez(path.with_suffix(".vessel.npz"), run=poses(qa.VesselMotion, rows[:, 0], KEEL, 0))
                with self.assertRaisesRegex(ValueError, "expected a complete ride"):
                    qa.load_probes(path)
                errors = {}
                _, _, partial, frames = qa.load_probes(path, errors=errors)["skyport"][0]
                self.assertIn("truncated skyport recording", errors["probe/run"])
                self.assertEqual(len(partial), 6)
                self.assertEqual(len(frames[0].origin), len(partial))

    def test_moving_hull_is_not_a_fixed_obstacle(self):
        s = Stage("skyport")
        s.set(*KEEL, "stone")
        blocks = qa.Blocks(s)
        for target, expected in ((KEEL, False), (np.add(KEEL, TRAVEL), True)):
            rows = recording([target, target])
            t = rows[:, 0]
            vessel = qa.VesselMotion(poses(qa.VesselMotion, t, KEEL, 90, TRAVEL), t, (0, 0, 0), 0)
            fixed, _ = qa.rider_clearance(rows, blocks, [], motion=(vessel,))
            hull, _ = qa.rider_clearance(rows, blocks, [], motion=vessel, carriage=True)
            self.assertFalse(fixed)
            self.assertEqual(bool(hull), expected)
            if hull:
                self.assertEqual(hull[0]["frame"], "vessel")


class HarbourHandoffTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        stage = Stage("skyport")
        pistes(stage)
        scene = SetPiece(stage).build_rails()
        cls.pieces, cls.gaps, _ = qa.build_pieces(scene, 4)
        cls.blocks = qa.Blocks(stage)
        # An artificial unit fixture built directly from the rideable pieces.
        # Test exact mouth points without fitting transforms to player motion.
        parts = []
        for k in range(6):
            points = []
            for p in cls.pieces:
                if p.part != k:
                    continue
                a = p.portal_index if p.portal and p.portal.endswith("in") else 0
                b = p.portal_index if p.portal and p.portal.endswith("out") else len(p.pos) - 1
                ids = np.r_[np.arange(a, b, 4), b]
                points.extend(p.pos[ids[int(bool(points)):]])
            parts.append(np.array(points))
        cls.parts = parts

    def setUp(self):
        parts = self.parts
        arrival = np.cumsum([0] + [len(a)+2 for a in parts[:4]] + [len(parts[4])])
        departure = arrival + [len(a) for a in parts]
        times = np.arange(departure[-1])/20
        ticks = np.arange(len(times))
        turn = np.interp(ticks, [0, arrival[1], departure[1]-1], [102, 1, 0])
        step = np.interp(ticks, [0, arrival[2], departure[2]-1], [11, .25, 0])
        phase = np.interp(ticks, [arrival[3], departure[3]-1], [0, 1])
        self.data = [
            poses(qa.TurnMotion, times, (63, 33, 0), turn),
            poses(qa.LiftMotion, times, qa.LiftMotion.anchor, 0, step[:, None] * qa.XYZ[1]),
            poses(qa.VesselMotion, times, KEEL, 90 * phase, phase[:, None] * TRAVEL),
        ]
        self.rows = recording(np.zeros((len(times), 3)), in_tube=True)
        self.rows[arrival[-1], 10] = 1
        self.rows[:, 4] = 22
        for start, stop, points in zip(arrival, departure, parts):
            self.rows[start:stop, 1:4] = points
        for k, (launch, receiver) in enumerate(self.gaps):
            self.rows[departure[k]:arrival[k+1], 8] = 0
            self.rows[departure[k], 1:4] = launch.pos[-1] + launch.tan[-1] * .25
            self.rows[arrival[k+1]-1, 1:4] = receiver.pos[0] - receiver.tan[0] * .25
        self.rows[:, 11:14] = self.rows[:, 1:4]
        self.rows[departure[0], 11:14] = self.gaps[0][0].pos[-1]
        for cls, data in zip(qa.HARBOUR, self.data):
            i = cls.part
            start, stop = arrival[i], departure[i]
            data[start:stop, 2] = 1
            target = slice(start-1, stop+1)
            axes = data[target, 9:18].reshape(-1, 3, 3)
            xyz = self.rows[target, 1:4] - cls.anchor
            self.rows[target, 1:4] = data[target, 6:9] - .5 + np.einsum("ni,nij->nj", xyz, axes)
            self.rows[target, 11:14] = self.rows[target, 1:4]
            data[start:stop+1, 18] = 1
            lip = self.gaps[i][0].pos[-1] - cls.anchor
            data[target, 19:22] = data[target, 6:9] + lip @ axes

    def inspect(self, count=3):
        frames = tuple(cls(data, self.rows[:, 0], (0, 0, 0), 0)
                       for cls, data in zip(qa.HARBOUR, self.data[:count]))
        return qa.inspect_probe("harbour", False, self.rows, self.blocks, self.pieces, self.gaps, frames)

    def test_all_four_mouths_and_three_measured_launch_planes(self):
        report = self.inspect()
        json.dumps(report, allow_nan=False)
        self.assertEqual(report["issues"], [])
        self.assertEqual(report["hits"], [])
        self.assertEqual(len(report["flights"]), 4)
        for i, frame in enumerate(qa.HARBOUR):
            self.assertIn(frame.name + "_xyz", report["flights"][i]["landing"])
            self.assertEqual(report["harbour"][frame.name]["launch"]["error"], 0)
        self.assertAlmostEqual(report["harbour"]["vessel"]["helix_turns"], 2, places=3)
        self.assertEqual(report["harbour"]["vessel"]["displacement"], list(TRAVEL))

    def test_measured_lift_mouth_while_lowering(self):
        # Consecutive ticks at the second landing from the walk-in deck.
        # In the parked geometry these two centres never reach the mouth.
        rows = recording([(91.889925, 35.187466, -.024874), (93.521521, 34.551953, -.011209)])
        lip = self.gaps[1][1]
        self.assertIsNone(qa.landing(rows, lip))
        dy = np.array([.4375, .40625])[:, None] * qa.XYZ[1]
        data = poses(qa.LiftMotion, rows[:, 0], qa.LiftMotion.anchor, 0, dy)
        frame = qa.LiftMotion(data, rows[:, 0], (0, 0, 0), 0)
        local = rows.copy()
        local[:, 1:4] = frame.local(rows[:, 1:4])
        hit = qa.landing(local, lip, world_rows=rows, frame="lift")
        self.assertAlmostEqual(hit["mouth_clearance"], 4.1781, places=3)
        self.assertAlmostEqual(hit["lift_xyz"][1], 34.1457, places=3)

    def test_seated_feet_at_both_reef_portals(self):
        # The bore cleared the old lamp. Only the portal's deeper seated
        # footprint reached it, stopping the path before passage was logged.
        from stages.skyport import _reef_gallery

        stage = Stage("skyport")
        _reef_gallery(stage)
        self.assertEqual(qa.Blocks(stage).portal_feet(self.pieces), [])
        from sky_course import gallery_door
        for end in (False, True):
            x, y, z = gallery_door(end)
            stage.set(x, y-2, z, "sea_lantern")
        hits = qa.Blocks(stage).portal_feet(self.pieces)
        self.assertEqual({h["portal"] for h in hits}, {"room1:in", "out"})
        self.assertTrue(all(h["block"] == "sea_lantern" for h in hits))

    def test_in_tube_tick_can_already_cross_the_lift_plane(self):
        last = np.flatnonzero(self.data[1][:, 2])[-1]
        # The measured centre of the last curved sample projected just past
        # the terminal plane before ownership changed on the following tick.
        self.rows[last, 1:4] = (120.408794, 26.793254, -.000678)
        self.rows[last, 11:14] = self.gaps[2][0].pos[-1]
        result = self.inspect()
        self.assertNotIn("gap 3: rider did not cross the moving exit", result["issues"])
        self.assertLess(result["harbour"]["lift"]["release"]["t"], self.rows[last, 0])

    def test_missed_handoff_and_stale_launch(self):
        self.assertIn("missing vessel pose log", self.inspect(2)["issues"])
        for i, cls in enumerate(qa.HARBOUR):
            deck = self.data[i]
            first, last = np.flatnonzero(deck[:, 2])[[0, -1]]
            deck[first+1, 2] = 0
            self.assertIn(f"unexpected {cls.label} handoff", self.inspect()["issues"])
            deck[first+1, 2] = 1
            deck[last+1, 19] += .51
            self.assertIn(f"gap {i+2}: unexpected launch", self.inspect()["issues"])
            deck[last+1, 19] -= .51
            deck[last+1, 18] = 0
            result = self.inspect()
            self.assertIn(f"gap {i+2}: missing {cls.label} launch centre", result["issues"])
            self.assertIsNone(result["harbour"][cls.name]["launch"])
            deck[last+1, 18] = 1

    def test_off_axis_bearing_and_bad_piston_stroke(self):
        # Corrupt a pose before boarding. A roof-only comparison cannot see it.
        self.data[0][5, 8] += .15
        self.data[1][6, 7] -= 1
        issues = self.inspect()["issues"]
        self.assertIn("bearing missed its axis or docking angle", issues)
        self.assertIn("lift missed its stroke or docking height", issues)

    def test_discontinuity_and_wrong_receiving_bell(self):
        deck = self.data[-1]
        start = np.flatnonzero(deck[:, 2])[0]
        deck[start+30, 6] += 2
        self.rows[start, 1] -= 1
        result = self.inspect()
        self.assertIn("vessel missed its moorings or moved discontinuously", result["issues"])
        self.assertIn("off main spine or stale proof", result["issues"])
        self.assertIn("gap 3: inspect receiving lip", result["issues"])


if __name__ == "__main__":
    unittest.main()
