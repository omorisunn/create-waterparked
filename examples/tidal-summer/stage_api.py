"""Shared block placement and cue list for the one-take ride."""

from __future__ import annotations

import importlib
import math
import sys
from pathlib import Path

import numpy as np

root = Path(__file__).resolve().parent
lengths = {
    "home": 60,
    "grotto": 252,
    "liminal": 304,
    "resort": 332,
    "factory": 384,
    "coast": 266,
    "reef": 268,
    "falls": 230,
    "ocean": 236,
    "returnway": 228,
    "skyport": 224,
    "coastline": 224,
}


def xyz(p):
    if len(p) != 3:
        raise ValueError(p)
    return tuple(round(v) for v in p)


class Stage:
    def __init__(self, name="test", length=None):
        self.name = name
        self.length = length = length if length is not None else lengths.get(name, 356)
        self.x0 = -112 if name == "home" else -32
        self.x1 = ((max(length + (56 if name == "home" else 24), 112) + 15) // 16) * 16 - 1
        self.z0, self.z1 = -112, 111
        if name == "coastline":
            # Use the available columns up to the neighbouring factory and
            # pool terraces for a continuous headland beyond the viaduct.
            self.x0, self.x1, self.z0, self.z1 = -64, 271, -176, 127
        if name == "skyport":
            # Arrival arcade across the strait, beyond the turning basin.
            self.x1, self.z1 = 303, 207
        self.y0, self.y1 = -64, 111
        self.ox, self.oy, self.oz = -self.x0, -self.y0, -self.z0
        self.data = np.zeros(
            (self.y1 - self.y0 + 1, self.z1 - self.z0 + 1, self.x1 - self.x0 + 1), dtype="uint16"
        )
        self.names = ["air"]
        self.palette = {"air": 0, "minecraft:air": 0}
        self.rails = []
        self.path = []
        self.actors = []
        self.looks = []
        self.cues = []
        self.fixtures = []
        self.gates = []
        self.biomes = []
        self.special = []

    def id(self, b):
        if not isinstance(b, str):
            raise ValueError(b)
        try:
            return self.palette[b]
        except KeyError:
            i = len(self.names)
            self.names.append(b)
            self.palette[b] = i
            return i

    def bounds(self, x, y, z):
        if x < self.x0 or x > self.x1 or y < self.y0 or y > self.y1 or z < self.z0 or z > self.z1:
            raise ValueError(f"{self.name} out of bounds: {x} {y} {z}")

    def set(self, x, y, z, block):
        x, y, z = round(x), round(y), round(z)
        self.bounds(x, y, z)
        self.data[y + self.oy, z + self.oz, x + self.ox] = self.id(block)

    def get(self, x, y, z):
        x, y, z = round(x), round(y), round(z)
        if x < self.x0 or x > self.x1 or z < self.z0 or z > self.z1 or y > self.y1:
            return "air"
        if y < self.y0:
            return "stone"
        return self.names[self.data[y + self.oy, z + self.oz, x + self.ox]]

    def box(self, x1, y1, z1, x2, y2, z2, block):
        x1, x2 = sorted((round(x1), round(x2)))
        y1, y2 = sorted((round(y1), round(y2)))
        z1, z2 = sorted((round(z1), round(z2)))
        self.bounds(x1, y1, z1)
        self.bounds(x2, y2, z2)
        self.data[
            y1 + self.oy : y2 + self.oy + 1,
            z1 + self.oz : z2 + self.oz + 1,
            x1 + self.ox : x2 + self.ox + 1,
        ] = self.id(block)

    def line(self, a, b, block, radius=0):
        n = max(1, math.ceil(math.dist(a, b) * 1.8))
        prev = None
        for i in range(n + 1):
            p = tuple(round(u + (v - u) * i / n) for u, v in zip(a, b))
            if p != prev:
                if radius > 0:
                    self.ellipsoid(p, (radius, radius, radius), block)
                else:
                    self.set(*p, block)
            prev = p

    def ellipsoid(self, center, radii, block):
        x, y, z = center
        rx, ry, rz = radii
        for cy in range(math.ceil(y - ry), math.floor(y + ry) + 1):
            a = 1 - ((cy - y) / max(0.0001, ry)) ** 2
            if a < -1e-7:
                continue
            dy = math.sqrt(max(0, a)) * rz
            for cz in range(math.ceil(z - dy), math.floor(z + dy) + 1):
                d = math.sqrt(max(0, a - ((cz - z) / max(0.0001, rz)) ** 2)) * rx
                x1, x2 = math.ceil(x - d), math.floor(x + d)
                if x1 <= x2:
                    self.box(x1, cy, cz, x2, cy, cz, block)

    def disc(self, x, y, z, r, block):
        self.ellipsoid((x, y, z), (r, 0, r), block)

    def biome(self, x1, y1, z1, x2, y2, z2, biome):
        self.biomes.append([xyz((x1, y1, z1)), xyz((x2, y2, z2)), biome])

    def rail(self, points, color="cyan_concrete", closed=False, r=1.45, ride=True, wet=True):
        pts = list(map(xyz, points))
        assert len(pts) > 1 and all(a != b for a, b in zip(pts, pts[1:])), pts
        for a in pts:
            self.bounds(*a)
        item = dict(
            kind="rail", points=pts, color=color, closed=bool(closed), r=r, ride=bool(ride), wet=bool(wet)
        )
        self.rails.append(item)
        if ride:
            self._join(item)

    def _join(self, item):
        if self.path:
            if item["points"][0] != self.path[-1]["points"][-1]:
                raise ValueError((self.name, "ride gap", self.path[-1]["points"][-1], item["points"][0]))
        self.path.append(item)

    def flight(self, points):
        self._join(dict(kind="flight", points=list(map(xyz, points))))

    def transfer(self, entry):
        """Record the gap between two real Portal Attachment curves."""
        exit = self.path[-1]
        if exit["kind"] != "rail" or not exit["closed"]:
            raise ValueError("Portal entrance needs a closed flume")
        self._join(dict(kind="transfer", points=[exit["points"][-1], xyz(entry)]))

    def look(self, p, target, weight=0.5, span=12):
        self.looks.append([tuple(p), tuple(target), float(weight), float(span)])

    def cue(self, p, target, effect):
        self.cues.append([tuple(p), tuple(target), effect])

    def gate(self, a, b, block):
        self.box(*a, *b, block)
        self.gates.append([xyz(a), xyz(b), block])

    def fixture(self, x, y, z, id, facing="south"):
        self.fixtures.append([xyz((x, y, z)), id.removeprefix("create_waterparked:"), facing])

    def npc(self, p, yaw, style="guest", end=None, period=5.0):
        self.actors.append(
            [tuple(p), float(yaw), style, tuple(end) if end is not None else None, float(period)]
        )

    def points(self):
        return [q for i, item in enumerate(self.path) for q in item["points"][int(i != 0) :]]

    def report(self):
        p = self.points()
        return dict(
            stage=self.name,
            blocks=int(np.count_nonzero(self.data)),
            palette=len(self.names),
            ridepts=len(p),
            rails=len(self.rails),
            length=round(sum(math.dist(a, b) for m in self.path if m["kind"] != "transfer"
                             for a, b in zip(m["points"], m["points"][1:])), 2),
            machines=len(self.fixtures),
            guests=len(self.actors),
            cues=len(self.cues),
            gates=len(self.gates),
        )

    def build(self):
        mod = importlib.import_module("stages." + self.name)
        mod.build(self)
        return self


if __name__ == "__main__":
    import time

    for name in sys.argv[1:]:
        start = time.monotonic()
        s = Stage(name).build()
        print(s.report(), round(time.monotonic() - start, 2))
