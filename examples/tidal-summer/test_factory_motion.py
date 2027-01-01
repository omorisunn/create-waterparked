"""Exercise the exported drives and check the whole revolution of each rotor."""

import io
import json
import math
import tempfile
import unittest
from contextlib import redirect_stdout
from itertools import product
from pathlib import Path

import numpy as np

import audit_freight
import audit_press
import cargopilot
import course
import factory_motion
from allstage import layout
from geometry import SetPiece, rdir
from machinery import deploy
from qa_world import FACES, SavedWorld, chunk_at
from score import trace
from stage_api import Stage
from worldbuild import Regions, add, sub


def connected(cells, roots):
    found = set(roots)
    queue = list(found)
    while queue:
        p = queue.pop()
        for face in FACES:
            q = add(p, face)
            if q in cells and q not in found:
                queue.append(q)
                found.add(q)
    return found


def ratio(a, b, delta):
    """Create's shaft and parallel spur gear rules, in factory coordinates."""
    x, y, z = delta
    if abs(x) == 1 and not y and not z:
        front, rear = (a, b) if x > 0 else (b, a)
        if front != "creative_motor" and rear not in ("mechanical_bearing", "encased_fan"):
            return 1
    if not x and a == b == "cogwheel" and abs(y) + abs(z) == 1:
        return -1
    if not x and abs(y) == abs(z) == 1 and {a, b} == {"cogwheel", "large_cogwheel"}:
        return -2 if a == "large_cogwheel" else -0.5
    return 0


class FactoryMotionTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        a = cls.piece = SetPiece(Stage("factory").build(), *layout["factory"]).build_rails()
        deploy(a)
        cargopilot.install(a)
        s = a.stage
        before = s.data.copy()
        factory_motion.install(a)
        delta = np.array(np.nonzero(s.data != before)).T[:, [2, 0, 1]] - [s.ox, s.oy, s.oz]
        cls.added = set(map(tuple, delta.tolist()))
        tmp = tempfile.TemporaryDirectory()
        cls.addClassCleanup(tmp.cleanup)
        path = Path(tmp.name)
        regions = Regions()
        a.export(regions)
        regions.save(path / "region")
        (path / "tidal-show.json").write_text(json.dumps({"stations": a.items}))
        cls.world = SavedWorld(path)
        with redirect_stdout(io.StringIO()):
            cls.world.scan(False)

    def test_saved_production_lines(self):
        with redirect_stdout(io.StringIO()):
            for audit, count in ((audit_press.audit, 42), (audit_freight.audit, 50)):
                result = audit(self.world.folder)
                self.assertEqual(result["errors"], [])
                self.assertEqual(result["lines"], count)

    def test_cold_start_and_transmission(self):
        a = self.piece
        nodes, speeds = {}, {}
        for p in self.added:
            pos = a.at(p)
            if pos not in self.world.tiles:
                continue
            key, state = self.world.at(*pos)
            kind = key.removeprefix("create:")
            if kind == "radial_chassis":
                continue
            entity = {
                "creative_motor": "motor",
                "cogwheel": "simple_kinetic",
                "large_cogwheel": "simple_kinetic",
                "shaft": "simple_kinetic",
            }.get(kind, kind)
            tile = self.world.tile(pos, "create:" + entity, key)
            self.assertFalse(any(k in tile for k in ("Speed", "Network", "Source", "Running")))
            if kind in ("creative_motor", "encased_fan", "mechanical_bearing"):
                self.assertEqual(state["facing"], rdir("west", a.r))
            else:
                self.assertEqual(state["axis"], "z" if a.r % 2 else "x")
            nodes[p] = kind
            if kind == "creative_motor":
                speeds[p] = int(tile["ScrollValue"])
        self.assertEqual(len(speeds), len(factory_motion.WHEELS) + len(factory_motion.BLOWERS))
        pending = list(speeds)
        while pending:
            p = pending.pop()
            for q, kind in nodes.items():
                change = ratio(nodes[p], kind, sub(q, p))
                if not change:
                    continue
                self.assertEqual(chunk_at(a.at(q)), chunk_at(a.at(p)))
                speed = speeds[p] * change
                self.assertTrue(0 < abs(speed) <= 256)
                if q not in speeds:
                    pending.append(q)
                    speeds[q] = speed
                self.assertEqual(speeds[q], speed, ("conflicting gear train", p, q))
        self.assertEqual(nodes.keys(), speeds.keys())
        for wheel in factory_motion.WHEELS:
            p = add(wheel.hub, (1, 0, 0))
            self.assertEqual(nodes[p], "mechanical_bearing")
            self.assertEqual(speeds[p], wheel.rpm)
        for hub, speed in factory_motion.BLOWERS:
            for y, z in product((-2, 2), repeat=2):
                p = add(hub, (2, y, z))
                self.assertEqual(nodes[p], "encased_fan")
                self.assertEqual(speeds[p], -2 * speed)
                for x, block in enumerate(("cyan_stained_glass", "air")):
                    pos = a.at(add(hub, (x, y, z)))
                    self.assertEqual(self.world.at(*pos)[0], "minecraft:" + block)

    def test_assembly_and_full_sweep(self):
        a = self.piece
        fixed, occupied = self.added.copy(), self.added.copy()
        for hub, r, _, _ in factory_motion.WHEELS:
            pos = a.at(hub)
            tag = self.world.tile(pos, "create:chassis", "create:radial_chassis")
            state = self.world.at(*pos)[1]
            self.assertEqual(state["axis"], "z" if a.r % 2 else "x")
            for side in ("north", "south", "east", "west"):
                self.assertEqual(state["sticky_" + side], "true")
            runner = {p for p in self.added if p[0] == hub[0]}
            self.assertTrue(all(math.dist(p, hub) < tag["ScrollValue"] + .5 for p in runner))
            self.assertEqual(connected(runner, {hub}), runner)
            self.assertGreater(max(math.dist(p, hub) for p in runner), r - .5)
            fixed -= runner
            # Furthest corner of any moving cube, for every angle, including
            # the diagonal positions where a square blade extends past r.
            offsets = (sub(p, hub) for p in runner)
            reach = max(math.hypot(abs(y) + .5, abs(z) + .5) for _, y, z in offsets)
            extent = math.ceil(reach)
            for y, z in product(range(-extent, extent + 1), repeat=2):
                if math.hypot(max(abs(y) - .5, 0), max(abs(z) - .5, 0)) > reach:
                    continue
                p = add(hub, (0, y, z))
                self.assertEqual(chunk_at(a.at(p)), chunk_at(pos))
                if p not in runner:
                    self.assertEqual(a.stage.get(*p), "air")
                occupied.add(p)
        self.assertEqual(connected(fixed, {p for p in fixed if p[1] == 1}), fixed)

        # Conservative outer radius including square block corners and a
        # sample margin. Check the glass freight lines as well as the ride.
        cells = np.array(list(occupied))
        for lane in a.ways:
            for edge in lane:
                if edge["meta"]["kind"] != "rail":
                    continue
                _, line, _ = trace([edge], "parcel", .1)
                radius = max(course.radius(a.stage, edge[k], edge["meta"]) for k in ("p", "q"))
                margin = radius + .4 + math.sqrt(3) / 2 + .1
                lo, hi = line.min(0) - margin, line.max(0) + margin
                nearby = cells[np.all((cells >= lo) & (cells <= hi), axis=1)]
                if len(nearby):
                    distances = np.linalg.norm(nearby[:, None] - line, axis=2)
                    self.assertGreater(distances.min(), margin, (edge["p"], edge["q"]))


if __name__ == "__main__":
    unittest.main()
