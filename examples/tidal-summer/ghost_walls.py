"""Find thin, non-colliding wall infills for the native slide GhostBlocks.

All coordinates here are Stage-local block centres. Work one Bezier at a time
and sample the finished scene, after fitting moving equipment and anchors.
Nothing in this pass writes into the world or changes the track.
"""

from dataclasses import dataclass
from math import ceil, pi
from typing import NamedTuple

import numpy as np
from scipy.spatial import cKDTree

import course

CAP = 64  # ModConfig.maxGhostBlocksPerCurve, default
OUTER = .5 - .1  # wallThickness minus the radius inset
AIR = {"air", "minecraft:air", "cave_air", "minecraft:cave_air"}
# Only materials with an ordinary full-cube model and a matching BlockItem.
# In particular do not infer from lamps, panes, vines, covers or supports.
SOLID = frozenset("""
stone granite diorite andesite polished_andesite polished_diorite calcite
moss_block tuff mud_bricks bricks cobblestone stone_bricks mossy_stone_bricks
deepslate cobbled_deepslate polished_deepslate deepslate_bricks deepslate_tiles
dripstone_block prismarine prismarine_bricks dark_prismarine smooth_stone
smooth_sandstone sandstone cut_sandstone quartz_block smooth_quartz quartz_bricks
iron_block waxed_copper_block waxed_cut_copper waxed_exposed_cut_copper
waxed_weathered_cut_copper waxed_oxidized_cut_copper terracotta
create:industrial_iron_block create:brass_block create:brass_casing create:copper_casing
create_waterparked:white_pool_tiles create_waterparked:wave_border_tiles
tidalshow:wallpaper_1 tidalshow:wallpaper_2 tidalshow:wallpaper_3
tidalshow:yellow_ceiling tidalshow:white_tile
""".split())


class Ghost(NamedTuple):
    p: tuple
    q: tuple
    cell: tuple
    block: str
    t: float
    angle: float
    way: int
    source: str


def _material(block):
    key = block.removeprefix("minecraft:")
    return key in SOLID or (":" not in key and key.endswith(("_concrete", "_terracotta", "_planks")))


def _dot(a, b):
    return np.einsum("...j,...j->...", a, b)


@dataclass
class _Rail:
    way: int
    index: int
    edge: dict
    full: bool
    start: float
    end: float

    def __post_init__(self):
        self.p = tuple(self.edge["p"])
        self.q = tuple(self.edge["q"])
        self.a = self.p + np.asarray(self.edge["u"]) * self.edge["h1"]
        self.b = self.q - np.asarray(self.edge["v"]) * self.edge["h2"]
        # Maximum axis step 0.2 blocks, including on long handles.
        speed = max(np.linalg.norm(v) for v in (self.a-self.p, self.b-self.a, self.q-self.b)) * 3
        self.times = np.linspace(0., 1., max(4, ceil(speed*5)) + 1)
        self.xyz, self.velocity = self.evaluate(self.times)

    def evaluate(self, t):
        t = t[:, None]
        u = 1 - t
        pos = u**3*self.p + 3*u*u*t*self.a + 3*u*t*t*self.b + t**3*self.q
        vel = 3 * (u*u*(self.a-self.p) + 2*u*t*(self.b-self.a) + t*t*(self.q-self.b))
        return pos, vel

    def radius(self, t):
        return self.start + (self.end - self.start) * t + OUTER

    def shell(self, stage):
        """Intersect empty cell boxes with the octagonal outer surface."""
        margin = ceil(max(self.start, self.end) + OUTER + 1)
        lo = np.floor(self.xyz.min(0)).astype(int) - margin
        hi = np.ceil(self.xyz.max(0)).astype(int) + margin
        lo = np.maximum(lo, (stage.x0, stage.y0, stage.z0))
        hi = np.minimum(hi, (stage.x1, stage.y1, stage.z1))
        cells = np.indices(hi-lo+1).reshape(3, -1).T + lo
        air = np.array([b in AIR for b in stage.names])
        x, y, z = cells.T
        cells = cells[air[stage.data[y+stage.oy, z+stage.oz, x+stage.ox]]]
        dist, j = cKDTree(self.xyz).query(cells)
        close = abs(dist-self.radius(self.times[j])) <= 1.4
        cells, j = cells[close], j[close]
        vel = self.velocity[j]
        dt = _dot(cells-self.xyz[j], vel) / _dot(vel, vel)
        t = self.times[j] + dt
        pos, velocity = self.evaluate(t.clip(0, 1))
        tan = velocity / np.linalg.norm(velocity, axis=1, keepdims=True)
        # The pier walls are vertical. A horizontal plane under a steep
        # descent is usually a deck or pool floor, not a missing wall.
        axis = np.where(abs(tan[:, 0]) >= abs(tan[:, 2]), 0, 2)
        valid = (t >= -1e-6) & (t <= 1+1e-6) & (abs(tan[:, 1]) < .8)
        t = t.clip(0, 1)
        lat = np.cross([0., 1., 0.], tan)
        lat /= np.maximum(1e-9, np.linalg.norm(lat, axis=1, keepdims=True))
        up = np.cross(tan, lat)
        side = _dot(cells-pos, lat)
        height = _dot(cells-pos, up)
        angle = np.arctan2(height, side)
        face = (np.floor(angle / (pi/4)) + .5) * (pi/4)
        normal = np.cos(face)[:, None] * lat + np.sin(face)[:, None] * up
        d = _dot(cells-pos, normal) - self.radius(t) * np.cos(pi/8)
        half = abs(normal).sum(1) / 2
        # A corner of a 5x5 aperture can be a third of a block outside
        # the prism. Include it only when a real wall frames the opening.
        valid &= (d+half > .06) & (d-half < .45)
        if not self.full:
            valid &= height + abs(up).sum(1)/2 <= .02
        return (cells[valid], t[valid], np.degrees(angle[valid]) % 360, pos[valid],
                tan[valid], axis[valid], d[valid], (d-half)[valid])


def _rails(piece):
    for way, edges in enumerate(piece.ways):
        for i, edge in enumerate(edges):
            spec = edge["meta"]
            if spec["kind"] != "rail":
                continue
            full = spec["closed"] or (spec["ride"] and edge["p"][0] in course.GLAZED.get(piece.stage.name, ()))
            radii = (course.radius(piece.stage, edge[k], spec) for k in ("p", "q"))
            yield _Rail(way, i, edge, full, *radii)


def _keepouts(stage):
    # Moving rail systems never receive static-world cells. Leave the
    # retractable gate, train and the complete swept rotor volumes clear.
    for a, b, _ in stage.gates:
        yield np.minimum(a, b)-1, np.maximum(a, b)+1
    if stage.name == "coastline":
        yield (32, 17, -8), (143, 42, 8)
    if stage.name == "factory":
        from factory_motion import WHEELS, BLOWERS
        for hub, radius in [(w.hub, w.radius+2) for w in WHEELS] + [(p, 3) for p, _ in BLOWERS]:
            yield np.asarray(hub) - (1, radius, radius), np.asarray(hub) + (5, radius, radius)


def _blocks(stage, points, table):
    x, y, z = np.moveaxis(points, -1, 0)
    valid = ((x >= stage.x0) & (x <= stage.x1) & (y >= stage.y0) & (y <= stage.y1)
             & (z >= stage.z0) & (z <= stage.z1))
    if valid.all():
        return table[stage.data[y+stage.oy, z+stage.oz, x+stage.ox]]
    result = np.zeros_like(valid)
    result[valid] = table[stage.data[y[valid]+stage.oy, z[valid]+stage.oz, x[valid]+stage.ox]]
    return result


# Prefer the same course of masonry, preserving horizontal stripes and
# wallpaper skirting even where the ceiling is one block closer.
_PATCH = np.array(sorted(((x, y) for x in range(-3, 4) for y in range(-2, 3)
                          if (x or y) and (abs(x) <= 2 or abs(y) <= 1)),
                         key=lambda p: (p[1] != 0, p[0]**2 + p[1]**2)))
_ADJACENT = (abs(_PATCH).sum(axis=1) == 1)
_THETA = np.arange(8) * (pi / 4)


def _wall(piece, rail, keepouts, solid, clear, backing):
    stage = piece.stage
    cells, t, angle, pos, tan, axis, d, gap = rail.shell(stage)
    keep = np.ones(len(cells), bool)
    for lo, hi in keepouts:
        keep &= ~np.all((cells >= lo) & (cells <= hi), axis=1)
    cuts = getattr(piece, "carved_states", {})
    for ax in (0, 2):
        ids = np.flatnonzero((axis == ax) & keep)
        if not len(ids):
            continue
        normal = np.eye(3, dtype=int)[ax]
        plane = np.eye(3, dtype=int)[[2-ax, 1]]
        patch = cells[ids, None] + (_PATCH @ plane)
        wall = _blocks(stage, patch, solid)
        # A narrow band at an exposed face is enough. Never fill the
        # length of a buried tunnel or infer walls from a corridor floor.
        exposed = wall & (_blocks(stage, patch+normal, clear) | _blocks(stage, patch-normal, clear))
        near = (wall.sum(1) >= 3) & exposed.any(1)
        chosen = ids[near]
        if not len(chosen):
            continue
        patch, wall = patch[near], wall[near]
        # On an oblique pass a circular tube cuts an ellipse in the wall.
        # Sample the rim in that plane, correcting the radius for the angle.
        tangent = tan[chosen]
        intercept = (cells[chosen, ax]-pos[chosen, ax]) / tangent[:, ax]
        centre = pos[chosen] + intercept[:, None]*tangent
        rays = np.stack((np.cos(_THETA), np.sin(_THETA)), axis=1) @ plane
        stretch = np.sqrt(1-(tangent @ rays.T)**2)
        outer = rail.radius(t[chosen])
        distance = (outer[:, None, None] + np.array([.5, 1.2, 1.9])) / stretch[:, :, None]
        points = np.rint(centre[:, None, None] + distance[..., None]*rays[:, None]).astype(int)
        support = _blocks(stage, points, backing)
        rim = support.any(2)
        near_rim = support[:, :, :2].any(2).sum(1)
        for k, i in enumerate(chosen):
            cell = tuple(cells[i].tolist())
            saved = cuts.get(cell)
            coverage = int(rim[k].sum())
            if gap[i] > .1 and coverage < 6:
                continue
            if saved is not None:
                if coverage < 3 or not _material(saved):
                    continue
                block, source = saved, "cut"
            else:
                # A pre-cut mouth must be framed from several sides.
                # Avoid projecting a single corner, pillar or curb into air.
                if coverage < 6 or near_rim[k] < 3:
                    continue
                if gap[i] > .1 and not wall[k, _ADJACENT].any():
                    continue
                nearest = int(wall[k].argmax())
                block = stage.get(*patch[k, nearest])
                source = "wall"
            ghost = Ghost(rail.p, rail.q, cell, block, float(t[i]), float(angle[i]), rail.way, source)
            # Prefer actual excavations. Keep complete rows together if an
            # exceptionally busy curve cannot carry every candidate.
            priority = (source == "wall", -coverage, cell[ax], abs(float(d[i])), cell)
            yield priority, ghost


def _shared_end(rails, i, part):
    """At an exact joint both adjacent curves clip the same fixed cell."""
    if part.t < 1-1e-6 or i+1 == len(rails):
        return False
    rail, other = rails[i], rails[i+1]
    if rail.way != other.way or rail.index + 1 != other.index or rail.q != other.p:
        return False
    # An open trough can only accept the lower half, including its rim.
    return other.full or part.angle >= 180-1e-5 or part.angle <= 1e-5


def _attached(stage, parts):
    """Truncation or an adjacent slide must not leave a floating sliver."""
    pending = {part.cell for part in parts}
    unsupported = set()
    while pending:
        group = [pending.pop()]
        touches_wall = False
        for x, y, z in group:
            for p in ((x-1, y, z), (x+1, y, z), (x, y-1, z), (x, y+1, z), (x, y, z-1), (x, y, z+1)):
                if p in pending:
                    pending.remove(p)
                    group.append(p)
                elif not touches_wall and _material(stage.get(*p)):
                    touches_wall = True
        if not touches_wall:
            unsupported.update(group)
    return [p for p in parts if p.cell not in unsupported]


def plan(piece):
    """Return unique, primary-direction GhostBlock infills, without editing the set."""
    stage = piece.stage
    if stage.name == "skyport":
        return []  # the airborne exhibits and their frames move on three axes
    rails = list(_rails(piece))
    if not rails:
        return []
    keepouts = list(_keepouts(stage))
    solid = np.array([_material(b) for b in stage.names])
    # The custom office carpet is a full cube. It supports a jamb but
    # should never supply the actual wall texture.
    backing = solid | np.array([b == "tidalshow:yellow_carpet" for b in stage.names])
    clear = np.array([b in AIR or b in ("water", "minecraft:water") for b in stage.names])
    # A ghost can be clipped to its own curve and either connected neighbour,
    # never to an independent slide. Also keep open sectors of nearby lines clear.
    spine = np.concatenate([rail.xyz for rail in rails])
    owners = np.repeat(np.arange(len(rails)), [len(rail.xyz) for rail in rails])
    reach = np.concatenate([rail.radius(rail.times) for rail in rails]) + .95
    tree = cKDTree(spine)
    maximum = float(reach.max())
    taken, result = set(), []
    count = [0] * len(rails)
    for index, rail in enumerate(rails):
        candidates = _wall(piece, rail, keepouts, solid, clear, backing)
        ordered = sorted((_shared_end(rails, index, g), priority, g) for priority, g in candidates)
        for shared, _, ghost in ordered:
            cell = ghost.cell
            if cell in taken:
                continue
            near = np.asarray(tree.query_ball_point(cell, maximum), int)
            overlap = near[np.linalg.norm(spine[near]-cell, axis=1) < reach[near]]
            if any(j != index and not (rails[j].way == rail.way and abs(rails[j].index-rail.index) == 1)
                   for j in np.unique(owners[overlap])):
                continue
            owner = index
            if count[owner] == CAP:
                if not shared or count[owner+1] == CAP:
                    continue
                owner += 1
                ghost = ghost._replace(p=rails[owner].p, q=rails[owner].q, t=0.)
            taken.add(cell)
            result.append(ghost)
            count[owner] += 1
    return _attached(stage, result)
