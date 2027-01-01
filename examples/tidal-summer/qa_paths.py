"""Inspect the built Tidal Summer flumes, optionally against a server probe .npz.

    python -B qa_paths.py [resort ...] [--dense] [--proof path.npz] [--strict]

All xyz values are Stage block coordinates unless labelled world. The checker
only builds in memory. Server recordings are diagnostic input, never game data.

An optional NAME.train.npz beside NAME.npz contains a matrix for each trial.
Each row records one server tick in the same time base as the player trace.
Columns are seconds, carriage entity ID, rider on this carriage, assembly anchor
block xyz, current world centre of the anchor xyz, the transformed X, Y and Z
unit vectors (three xyz triples), launch lip known, world lip centre xyz.
The last point comes from the original roof trajectory's first free sample.
Retain that point for the first tick after the rider changes to world space.

For the harbour, save turnLog.csv, liftLog.csv and vesselLog.csv as
NAME.turn.npz, NAME.lift.npz and NAME.vessel.npz using the same 22 columns
and trial keys. Register each bridge at its leftmost waterslide anchor and the
ship at the centre of its keel pivot. Capture every tick from the entrance
through the reef gallery, including the first tick after each handoff.
The early eight-column shipLog.csv (tick, aboard, pivot xyz, heading xyz)
is accepted for diagnostic use only. It lacks the independent exit lip.
"""

from __future__ import annotations

import argparse
import json
import math
import time
import tomllib
import traceback
from collections import defaultdict
from itertools import combinations
from pathlib import Path

import numpy as np
from scipy.spatial import cKDTree

import course
from allstage import create, layout, portal_host
from harbour import piers
from sky_course import KEEL, TRAVEL, spiral
from stages.echo_office import HALLS
from stages.skyship import BOX as SHIP_BOX
from geometry import pair
from machinery import deploy

ROOT = Path(__file__).resolve().parent
OUTPUT = ROOT / "work/path_report.json"
CONFIG = tomllib.loads((ROOT / "scene-server.toml").read_text(encoding="utf-8"))
BASE = 0.1  # SlideAnchorLiftContract.WALL_INSET
WALL = CONFIG["water"]["wallThickness"]
HOST_REACH = CONFIG["slide"]["maxSlideAttachmentDistance"] or 16  # SlideAttachmentSpec
EPS = 1e-6  # a shared face does not count as a penetration
# Cube topology. The two end faces of a tube wedge have this same winding.
EDGES = np.array([(i, i // 4 * 4 + (i + 1) % 4) for i in range(8)] + [(i, i + 4) for i in range(4)])
FACES = np.array([(0, 1, 2, 3), (4, 5, 6, 7)] + [(i, j, j + 4, i + 4) for i, j in EDGES[:4]])
XYZ = np.eye(3)
# SkyTrain.assemble uses the leading bogey and four overlapping glue regions.
TRAIN_ANCHOR = np.array([96, 21, 0])
TRAIN_MIN = np.array([45, 21, -2])
TRAIN_MAX = np.array([100, 34, 2])


def vec(p):
    return np.asarray(p, float).round(4).tolist()


def turn(p, r):
    """Rotate vectors about world Y, around a grid corner, like geometry.rotvec."""
    x, y, z = np.moveaxis(p, -1, 0)
    return np.stack(((x, y, z), (-z, y, x), (-x, y, -z), (z, y, -x))[r % 4], axis=-1)


def world(scene, p):
    return turn(p + 0.5, scene.r) + scene.offset


def length(v):
    return np.linalg.norm(v, axis=-1)


def unit(v):
    return v / np.maximum(length(v), 1e-12)[..., None]


def dot(a, b):
    return np.einsum("...i,...i->...", a, b)


def angle(a, b):
    return round(float(np.degrees(np.arccos(np.clip(dot(a, b), -1, 1)))), 3)


class Piece:
    """One manufactured curve. Air gaps have neither a profile nor a spline."""

    def __init__(self, stage, edge, way, index, part, density, extensions=(0, 0)):
        self.way, self.index, self.part = way, index, part
        self.name = "main" if not way else f"side{way}"
        self.ref = f"{self.name}/{index}"
        spec = edge["meta"]
        self.portal = spec.get("portal")
        self.color = spec["color"]
        self.glazed = bool(
            not spec["closed"] and spec["ride"] and edge["p"][0] in course.GLAZED.get(stage.name, ())
        )
        self.full = spec["closed"] or self.glazed
        self.top = "glass" if self.glazed else "solid" if self.full else "open"
        p, q = [np.asarray(edge[k], float) for k in ("p", "q")]
        a = p + np.asarray(edge["u"]) * edge["h1"]
        b = q - np.asarray(edge["v"]) * edge["h2"]
        # |B'| is bounded by 3 times the longest control leg. Include t=.5
        # explicitly: this is where the portal attachments are mounted.
        steps = 2 * max(2, math.ceil(1.5 * density * max(length(a - p), length(b - a), length(q - b))))
        t = np.linspace(0, 1, steps + 1)[:, None]
        v = 1 - t
        self.pos = v**3 * p + 3 * v * v * t * a + 3 * v * t * t * b + t**3 * q
        speed = 3 * (v * v * (a - p) + 2 * t * v * (b - a) + t * t * (q - b))
        if np.any(length(speed) < EPS):
            raise ValueError(f"{self.ref}: degenerate tangent")
        self.tan = unit(speed)
        ref = np.where(abs(self.tan[:, 1:2]) > 0.999, XYZ[0], XYZ[1])
        lateral = unit(np.cross(ref, self.tan))
        up = np.cross(self.tan, lateral)
        r0, r1 = [course.radius(stage, edge[k], spec) for k in ("p", "q")]
        self.inner = r0 + (r1 - r0) * t[:, 0] - BASE
        if self.inner.min() <= 0:
            raise ValueError(f"{self.ref}: invalid radius")
        # TubePolygon.DEFAULT_SIDES; an open half covers exactly [180, 360].
        theta = np.arange(0 if self.full else 4, 9) * (np.pi / 4)
        self.dirs = np.cos(theta)[:, None] * lateral[:, None] + np.sin(theta)[:, None] * up[:, None]
        acceleration = 6 * (v * (b - 2 * a + p) + t * (q - 2 * b + a))
        # When curvature * projected radius reaches 1, the inner bend folds back.
        self.fold = dot(self.dirs, acceleration[:, None]).max(axis=1) * (self.inner + WALL) / dot(speed, speed)
        self.portal_index = steps // 2
        # Single-leg anchors have a straight lip beyond the Bezier endpoint.
        # Use the same extension for both shell tests and the entry plane.
        left, right = extensions
        n, m = math.ceil(left * density), math.ceil(right * density)
        if n or m:
            ix = np.pad(np.arange(steps + 1), (n, m), mode="edge")
            self.portal_index += n
            self.pos = self.pos[ix]
            self.tan = self.tan[ix]
            self.inner = self.inner[ix]
            self.dirs = self.dirs[ix]
            self.fold = np.pad(self.fold, (n, m))
            self.pos[:n] -= np.linspace(left, 0, n, endpoint=False)[:, None] * self.tan[0]
            self.pos[len(ix) - m:] += np.linspace(0, right, m + 1)[1:, None] * self.tan[-1]
        self.arc = np.r_[0, np.cumsum(length(np.diff(self.pos, axis=0)))]
        self.wall = self.wedges(False)
        self.lo, self.hi = bounds(self.wall)
        self.low, self.high = self.lo.min(0), self.hi.max(0)

    def wedges(self, bore):
        radius = self.inner[:, None, None] * self.dirs
        inside = np.broadcast_to(self.pos[:, None], radius.shape)
        if bore:
            outside = inside + radius
        else:
            inside = inside + radius
            outside = inside + WALL * self.dirs
        ring = np.stack((inside[:, :-1], inside[:, 1:], outside[:, 1:], outside[:, :-1]), axis=2)
        return np.concatenate((ring[:-1], ring[1:]), axis=2).reshape(-1, 8, 3)

    def describe(self):
        i = self.fold.argmax()
        return dict(
            id=self.ref, start=vec(self.pos[0]), end=vec(self.pos[-1]), length=round(float(self.arc[-1]), 3),
            radius=vec(self.inner[[0, -1]] + BASE), top=self.top,
            fold=round(float(self.fold[i]), 4), tightest=vec(self.pos[i]),
        )


def build_pieces(scene, density):
    def extension(point, spec):
        host = scene.tiles[scene.anchors[point]]
        if abs(float(host["Radius"]) - course.radius(scene.stage, point, spec)) > EPS:
            raise ValueError(f"{point}: anchor radius and course disagree")
        if len(host["AnchorPeerCurves"]) != 1:
            return 0.
        # Simulated Coasters 0.1.5 CoasterAnchorpointBlockEntity default
        return float(host.get("OpenEndExtension", .5))

    pieces, gaps, joints = [], [], []
    for w, way in enumerate(scene.ways):
        prev = None
        part = 0
        for i, edge in enumerate(way):
            if edge["meta"]["kind"] in ("flight", "transfer"):
                if i == 0 or i == len(way) - 1:
                    raise ValueError(f"Lane {w} has a flight without both physical lips")
                continue  # designer's intermediate points describe no physical object
            ext = [extension(edge[k], edge["meta"]) for k in ("p", "q")]
            new_part = prev is not None and i != prev.index + 1
            if new_part:
                part += 1
            cur = Piece(scene.stage, edge, w, i, part, density, ext)
            if new_part:
                if not w and way[i - 1]["meta"]["kind"] == "flight":
                    gaps.append((prev, cur))
            elif prev is not None:
                step = float(length(prev.pos[-1] - cur.pos[0]))
                kink = angle(prev.tan[-1], cur.tan[0])
                change = float(cur.inner[0] - prev.inner[-1])
                if step > EPS or kink > .01 or abs(change) > EPS:
                    joints.append(dict(
                        a=prev.ref, b=cur.ref, xyz=vec(cur.pos[0]),
                        angle=kink, step=round(step, 5), radius_step=round(change, 5),
                    ))
            pieces.append(cur)
            prev = cur
    return pieces, gaps, joints


def bounds(cells):
    return cells.min(axis=1), cells.max(axis=1)


def overlap(lo, hi, a, b):
    return np.all((hi - a > EPS) & (b - lo > EPS), axis=-1)


def normals(cells):
    a, b, c, d = (cells[:, j] for j in FACES.T)
    return np.concatenate((np.cross(b - a, c - a), np.cross(c - a, d - a)), axis=1)


def edges(cells):
    return cells[:, EDGES[:, 1]] - cells[:, EDGES[:, 0]]


def crosses(a, b):
    return np.cross(a[:, :, None], b[:, None]).reshape(len(a), -1, 3)


def sat(a, b):
    """Separating axes on lofted wedges. Non-planar faces use both triangles."""
    ids = np.arange(len(a))
    for step in range(3):
        if not len(ids):
            break
        x, y = a[ids], b[ids]
        axes = normals(x) if step == 0 else normals(y) if step == 1 else crosses(edges(x), edges(y))
        pa = np.einsum("nvi,nki->nkv", x, axes)
        pb = np.einsum("nvi,nki->nkv", y, axes)
        margin = np.minimum(pa.max(2) - pb.min(2), pb.max(2) - pa.min(2))
        scale = length(axes)
        ids = ids[np.all((scale < 1e-10) | (margin > EPS * scale), axis=1)]
    return ids


def candidates(lo, hi, a, b):
    """Broad phase only. Return overlapping AABBs, including large flared mouths."""
    mid = (a + b) / 2
    radius = length(b - a).max() / 2
    near = cKDTree(mid).query_ball_point((lo + hi) / 2, length(hi - lo) / 2 + radius)
    count = np.fromiter(map(len, near), int)
    x = np.repeat(np.arange(len(near)), count)
    y = np.fromiter((i for row in near for i in row), int, count=len(x))
    mask = overlap(lo[x], hi[x], a[y], b[y])
    return x[mask], y[mask]


def intersection(a, b):
    left, lo, hi = a
    right, lower, upper = b
    x, y = candidates(lo, hi, lower, upper)
    for i in range(0, len(x), 512):
        k = sat(left[x[i:i + 512]], right[y[i:i + 512]])
        if len(k):
            u, v = x[i + k[0]], y[i + k[0]]
            return (np.maximum(lo[u], lower[v]) + np.minimum(hi[u], upper[v])) / 2
    return None


def crossings(pieces):
    found = []
    for a, b in combinations(pieces, 2):
        if not overlap(a.low, a.high, b.low, b.high):
            continue
        # Adjacent rings touch at a face. SAT rejects this without discarding
        # other intersections between the same curves, including U-turns.
        left, right = (a.wall, a.lo, a.hi), (b.wall, b.lo, b.hi)
        kind, pos = "wall", intersection(left, right)
        # At a flared mouth a whole secondary lane can enter the bore without
        # the two walls intersecting. Check both bores for disjoint pieces.
        if pos is None and (a.way != b.way or a.part != b.part or b.index != a.index + 1):
            inner = a.wedges(True)
            kind, pos = "a_bore", intersection((inner, *bounds(inner)), right)
            if pos is None:
                inner = b.wedges(True)
                kind, pos = "b_bore", intersection(left, (inner, *bounds(inner)))
        if pos is not None:
            found.append(dict(a=a.ref, b=b.ref, xyz=vec(pos), kind=kind,
                              main=not a.way, same_way=a.way == b.way))
    return found


def interval(start, delta, lo, hi):
    """Intersect motion along each separating axis with its open overlap interval."""
    moving = abs(delta) > 1e-12
    safe = np.where(moving, delta, 1.0)
    a, b = (lo - start) / safe, (hi - start) / safe
    enter = np.maximum(0, np.where(moving, np.minimum(a, b), -np.inf).max(axis=1))
    leave = np.minimum(1, np.where(moving, np.maximum(a, b), np.inf).min(axis=1))
    valid = np.all(moving | ((start > lo) & (start < hi)), axis=1)
    return enter, np.where(valid, leave, -1)


def sweep_wall(start, end, half, cells):
    """Sweep an axis-aligned rider box against stationary polygonal wall cells.

    For each axis, dilate the cell by the rider's support, then intersect
    the time intervals. All projections must overlap at the SAME time.
    Use equal start/end for a stationary block. Returns NaN for a miss.
    """
    basis = np.broadcast_to(XYZ, (len(cells), 3, 3))
    axes = np.concatenate((basis, normals(cells), crosses(edges(cells), basis)), axis=1)
    axes = np.where((length(axes) < 1e-10)[..., None], XYZ[0], unit(axes))
    p = np.einsum("nvi,nki->nkv", cells, axes)
    width = dot(abs(axes), half[:, None]) - EPS
    t0, t1 = interval(dot(axes, start[:, None]), dot(axes, (end - start)[:, None]),
                      p.min(axis=2) - width, p.max(axis=2) + width)
    return np.where(t0 < t1, t0, np.nan)


def _box(b):
    """Block shape bounds. Unmodelled multipart shapes use a conservative cube."""
    lo = [-0.5] * 3
    hi = [0.5] * 3
    key = b.split("[", 1)[0].removeprefix("minecraft:")
    if key in (
        "air", "cave_air", "void_air", "light", "water", "bubble_column", "lava", "structure_void",
        "tall_grass", "short_grass", "cave_vines", "cave_vines_plant", "spore_blossom", "fern",
        "hanging_roots", "seagrass", "tall_seagrass", "kelp", "kelp_plant", "vine", "glow_lichen",
    ) or key.endswith(("_coral_fan", "_coral_wall_fan")):
        return None
    if key == "create_waterparked:waterslide_anchor" and "facing=up" in b:
        # Simulated Coasters 0.1.5 CoasterAnchorpointBlock.SHAPE_UP
        hi[1] = 0.0
    elif key.endswith("_slab"):
        if "type=top" in b:
            lo[1] = 0.0
        elif "type=double" not in b:
            hi[1] = 0.0
    elif key == "chain":
        axis = 0 if "axis=x" in b else 2 if "axis=z" in b else 1
        for i in range(3):
            if i != axis:
                lo[i], hi[i] = -3 / 32, 3 / 32
    elif key == "lily_pad":
        hi[1] = -0.40625
    elif key.endswith("_carpet"):
        hi[1] = -0.4375
    elif key.endswith(("_pane", "_fence")) or key == "iron_bars":
        fence = key.endswith("_fence")
        width = .125 if fence else .0625
        if fence:
            hi[1] = 1.  # collision continues half a block above the model
        if "east=true" not in b:
            hi[0] = width
        if "west=true" not in b:
            lo[0] = -width
        if "south=true" not in b:
            hi[2] = width
        if "north=true" not in b:
            lo[2] = -width
    return lo, hi


def _boxes(state):
    """Split a stair into a slab and the occupied half or quarter steps."""
    key, _, props = state.partition("[")
    if not key.endswith("_stairs"):
        box = _box(state)
        return () if box is None else (box,)

    props = dict(item.split("=", 1) for item in props.rstrip("]").split(",") if "=" in item)
    directions = ("north", "east", "south", "west")
    front = directions.index(props.get("facing", "north"))
    shape = props.get("shape", "straight")
    top = props.get("half", "bottom") == "top"

    def step(upper, *sides):
        lo, hi = [-.5] * 3, [.5] * 3
        (lo if upper else hi)[1] = 0.
        for side in sides:
            direction = directions[side % 4]
            axis = 0 if direction in ("east", "west") else 2
            (lo if direction in ("east", "south") else hi)[axis] = 0.
        return lo, hi

    slab = step(top)
    side = front + (1 if shape.endswith("_right") else -1)
    if shape.startswith("outer_"):
        return slab, step(not top, front, side)
    if shape.startswith("inner_"):
        return slab, step(not top, front), step(not top, front + 2, side)
    return slab, step(not top, front)


class Blocks:
    def __init__(self, stage):
        self.stage = stage
        self.offset = np.array([stage.ox, stage.oy, stage.oz])
        self.size = np.array(stage.data.shape)[[2, 0, 1]]
        shapes = [_boxes(s) for s in stage.names]
        self.solid = np.zeros((len(shapes), max(1, max(map(len, shapes)))), dtype=bool)
        self.box = np.zeros((*self.solid.shape, 2, 3))
        for i, parts in enumerate(shapes):
            if parts:
                self.solid[i, :len(parts)] = True
                self.box[i, :len(parts)] = parts
        self.overhang = np.maximum(0, self.box[:, :, 1].max((0, 1)) - .5)
        self.gates = set()

    def candidates(self, lo, hi):
        """Enumerate all potentially touched blocks, not only K nearest centres."""
        for first in range(0, len(lo), 1024):
            a, b = lo[first:first + 1024], hi[first:first + 1024]
            # Reject stale transforms before sizing an offset grid for a sweep.
            if np.any(a + self.offset < -.5) or np.any(b + self.offset >= self.size - .5):
                raise ValueError(f"Geometry outside {self.stage.name} block volume")
            base = np.maximum(-self.offset, np.floor(a + .5 - self.overhang).astype(int))
            span = np.floor(b + .5).astype(int) - base + 1
            offsets = np.indices(span.max(0)).reshape(3, -1).T
            i, j = np.nonzero(np.all(offsets < span[:, None], axis=2))
            u = base[i] + offsets[j]
            v = u + self.offset
            tag = self.stage.data[v[:, 1], v[:, 2], v[:, 0]]
            active, part = np.nonzero(self.solid[tag])
            if not len(active):
                continue
            i, u, tag = i[active], u[active], tag[active]
            lower, upper = u + self.box[tag, part, 0], u + self.box[tag, part, 1]
            valid = overlap(a[i], b[i], lower, upper)
            for start, end, _ in self.stage.gates:
                gate = np.all((u >= np.minimum(start, end)) & (u <= np.maximum(start, end)), axis=1)
                # The entire decorated gate is retracted, including its inlays.
                self.gates.update(map(tuple, u[gate & valid].tolist()))
                valid &= ~gate
            if valid.any():
                yield first + i[valid], u[valid], lower[valid], upper[valid]

    def contacts(self, pieces):
        hits = []
        for p in pieces:
            for kind, cells in (("wall", p.wall), ("bore", p.wedges(True))):
                touched = set()
                for ids, xyz, lo, hi in self.candidates(*bounds(cells)):
                    mid = (lo + hi) / 2
                    when = sweep_wall(mid, mid, (hi - lo) / 2, cells[ids])
                    touched.update(map(tuple, xyz[np.isfinite(when)].tolist()))
                for xyz in sorted(touched):
                    hits.append(dict(piece=p.ref, area=kind, xyz=xyz, block=self.stage.get(*xyz)))
        return hits

    def portal_feet(self, pieces):
        """The seat drops farther at the instant of a transfer than in the bore.

        A blocked exit stops the prediction before a passage can be logged.
        Exercise the grounded contact at every aperture, including later
        ones, even without a complete run. All park flumes are circular.
        """
        hits = []
        for piece in pieces:
            if not piece.portal:
                continue
            i = piece.portal_index
            # PhysicsSlideTrajectory.portalObstructed checks a 0.6 x 0.52
            # seated rider with feetDrop=0.52 and 0.05 padding on all sides.
            down = piece.dirs[i, -3]
            seat = piece.pos[i] + down * (piece.inner[i] - .3)
            lo, hi = seat - [.35, .57, .35], seat + [.35, .31, .35]
            for _, xyz, _, _ in self.candidates(lo[None], hi[None]):
                for point in np.unique(xyz, axis=0).tolist():
                    hits.append(dict(portal=piece.portal, piece=piece.ref, xyz=point,
                                     block=self.stage.get(*point), seat=vec(seat)))
        return hits


class CarrierMotion:
    """One measured rigid body, registered against its assembled blocks."""

    # Upper bound on the horizontal arm between the observation point
    # and the origin used by the engine to interpolate rotation.
    lever = 0.

    def __init__(self, samples, times, offset, r):
        data = np.asarray(samples, float)
        if data.ndim != 2 or data.shape[1] != 22 or not np.isfinite(data).all():
            raise ValueError(f"{self.label} probe needs 22 finite columns including the measured launch lip")
        ticks = np.rint(data[:, 0] * 20)
        required = np.rint(times * 20)
        if (np.any(abs(data[:, 0] * 20 - ticks) > EPS) or np.any(np.diff(ticks) <= 0) or
                np.any(abs(times * 20 - required) > EPS) or np.any(np.diff(required) != 1)):
            raise ValueError(f"Invalid {self.label} or rider tick sequence")
        indices = np.searchsorted(ticks, required)
        if np.any(indices >= len(data)) or not np.array_equal(ticks[indices], required):
            raise ValueError(f"Missing {self.label} pose during ride")
        pose = data[indices]
        self.entity = int(pose[0, 1])
        if (np.any(pose[:, 1] != self.entity) or self.entity <= 0 or
                not np.isin(pose[:, [2, 18]], (0, 1)).all()):
            raise ValueError(f"Expected a single {self.label} and valid attachment and lip flags")
        assembly = turn(pose[:, 3:6] + .5 - offset, -r) - .5
        if np.any(assembly != self.anchor):
            raise ValueError(f"Unexpected {self.label} assembly anchor")
        self.aboard = pose[:, 2].astype(bool)
        self.has_lip = pose[:, 18].astype(bool)
        self.origin = turn(pose[:, 6:9] - offset, -r) - .5
        self.lip = turn(pose[:, 19:22] - offset, -r) - .5
        # The three rows are the images of assembly-local unit vectors.
        # Account for the capture's room rotation on both sides of the map.
        basis = pose[:, 9:18].reshape(-1, 3, 3)
        self.axes = turn(turn(XYZ, r) @ basis, -r)
        if (not np.allclose(self.axes @ self.axes.transpose(0, 2, 1), XYZ, rtol=0, atol=1e-5) or
                np.any(np.linalg.det(self.axes) <= 0) or
                not np.allclose(self.axes[:, 1], XYZ[1], rtol=0, atol=1e-5)):
            raise ValueError(f"{self.label} pose is not a level, rigid rotation")

    def local(self, xyz):
        return np.einsum("nij,nj->ni", self.axes, xyz - self.origin) + self.anchor

    def placed(self, point):
        return self.origin + (np.asarray(point) - self.anchor) @ self.axes

    def rider_sweep(self, a, b, half):
        """Enclose a world AABB swept against a moving assembly, including during yaw.

        Between ticks the rider and the pivot move along their chords.
        For each box corner with relative coordinate d and turn angle theta,
        the second derivative has norm at most theta² |d| + 2 theta |d'|.
        One eighth of this bound encloses the deviation from its local chord.
        """
        x, y = a - self.origin[:-1], b - self.origin[1:]
        first, last = self.axes[:-1], self.axes[1:]
        start = np.einsum("nij,nj->ni", first, x) + self.anchor
        end = np.einsum("nij,nj->ni", last, y) + self.anchor
        extent = np.maximum(np.einsum("nij,nj->ni", abs(first), half),
                            np.einsum("nij,nj->ni", abs(last), half))
        theta = np.arctan2(length(np.cross(first[:, 0], last[:, 0])), dot(first[:, 0], last[:, 0]))
        # Bridges are measured at the inlet, not at the bearing. The extra
        # arm bounds the sagitta of that point's own arc about the pivot.
        radius = np.maximum(length(x), length(y)) + length(half) + self.lever
        error = (theta**2 * radius + 2 * theta * length(y - x)) / 8
        return start, end, extent + error[:, None]


class TrainMotion(CarrierMotion):
    name, label, part = "train", "carriage", 1
    anchor, bounds = TRAIN_ANCHOR, (TRAIN_MIN, TRAIN_MAX)


# SkyCreate.Bridge.prepare glues two overlapping half-spans. Keep the
# bearing and the piston head in the fixed scene, outside those selections.
class TurnMotion(CarrierMotion):
    name = label = "turn"
    part = 1
    anchor = np.array([48, 37, 0])
    bounds = np.array([[48, 33, -5], [78, 46, 5]])
    axis = np.array([63, 33, 0])
    lever = abs(axis[0] - anchor[0])


class LiftMotion(CarrierMotion):
    name = label = "lift"
    part = 2
    anchor = np.array([94, 28, 0])
    bounds = np.array([[94, 23, -5], [120, 36, 5]])


class VesselMotion(CarrierMotion):
    name = label = "vessel"
    part = 3
    anchor, bounds = np.array(KEEL), np.array(SHIP_BOX)
    lever = length(np.max(abs(bounds - anchor), axis=0)[[0, 2]])

    def __init__(self, samples, times, offset, r):
        data = np.asarray(samples, float)
        self.legacy = data.ndim == 2 and data.shape[1] == 8
        if self.legacy:
            # The old logger reported only a level forward axis. Do not
            # fabricate a launch lip or claim a complete proof from it.
            old, data = data, np.zeros((len(data), 22))
            data[:, 0], data[:, 1], data[:, 2] = old[:, 0] / 20, 1, old[:, 1]
            data[:, 3:6] = turn(self.anchor + .5, r) + offset - .5
            data[:, 6:12] = old[:, 2:8]
            data[:, 12:15] = XYZ[1]
            data[:, 15:18] = np.cross(old[:, 5:8], XYZ[1])
        super().__init__(data, times, offset, r)
        if self.legacy:
            self.entity = None


HARBOUR = (TurnMotion, LiftMotion, VesselMotion)


def load_probes(path, *, errors=None):
    """The first sample after a teleport belongs to the destination only.

    Each array is one full run: seconds, player xyz, speed, tangent xyz,
    in tube, wet, passage, tube xyz. Both centres are in world space.
    Preserve the capture's transforms if a stage has since been relocated.
    Convert both recorded centres to the integer-centred coordinates used by Stage.
    When the report collects errors, a ride cut short at a moving transfer
    can still be diagnosed. It remains a hard failure even without --strict.
    """
    path = Path(path)
    sibling = path.with_suffix(".layout.json")
    placement = json.loads(sibling.read_text(encoding="utf8")) if sibling.exists() else layout
    order = [*layout, "home"]
    # The four office thresholds rotate between decks of the same room.
    # Keep their samples together in that frame, including the passage bits.
    internal = {"liminal": len(HALLS), "skyport": 1}
    counts = [1 + internal.get(key, 0) for key in order]
    groups = defaultdict(list)
    captures = {}
    for cls in (TrainMotion, *HARBOUR):
        source = path.with_suffix(f".{cls.name}.npz")
        if source.exists():
            with np.load(source, allow_pickle=False) as sidecar:
                captures[cls] = {trial: sidecar[trial] for trial in sidecar.files}
    with np.load(path, allow_pickle=False) as recordings:
        if not recordings.files:
            raise ValueError("Empty probe file")
        for cls, entries in captures.items():
            room = "coastline" if cls is TrainMotion else "skyport"
            if room not in order or set(entries) != set(recordings.files):
                raise ValueError(f"{cls.name} sidecar and {room} trial names must match the recording")
        for trial in recordings.files:
            v = np.asarray(recordings[trial], float)
            if v.ndim != 2 or v.shape[1] != 14 or not np.isfinite(v).all():
                raise ValueError(f"{trial}: expected 14 finite columns")
            if np.any(np.diff(v[:, 0]) < 0) or not np.isin(v[:, 8:11], (0, 1)).all():
                raise ValueError(f"{trial}: invalid timestamps or passage flags")
            passages = np.flatnonzero(v[:, 10])
            ends = np.cumsum(counts[:-1], dtype=int)
            too_short = np.any(np.diff(np.r_[0, passages, len(v)]) < 2)
            if len(passages) != sum(counts) - 1 or too_short:
                message = f"{trial}: expected a complete ride through {sum(counts)-1} portals, got {len(passages)}"
                stop = int(np.searchsorted(ends, len(passages), side="right"))
                room = order[stop]
                partial = ((room == "coastline" and TrainMotion in captures) or
                           (room == "skyport" and any(cls in captures for cls in HARBOUR)))
                if too_short or errors is None or not partial:
                    raise ValueError(message)
                errors[f"probe/{trial}"] = message + f" (truncated {room} recording)"
                ends = ends[:stop]
            runs = np.split(v, passages[ends - 1])
            for visit, (key, rows) in enumerate(zip(order, runs)):
                offset, r = placement[key]
                for xyz in (slice(1, 4), slice(11, 14)):
                    rows[:, xyz] = turn(rows[:, xyz] - offset, -r) - 0.5
                rows[:, 5:8] = turn(rows[:, 5:8], -r)
                record = (trial, visit == len(order) - 1, rows)
                if key == "coastline" and TrainMotion in captures:
                    record += (TrainMotion(captures[TrainMotion][trial], rows[:, 0], offset, r),)
                if key == "skyport":
                    record += (tuple(cls(captures[cls][trial], rows[:, 0], offset, r)
                                     for cls in HARBOUR if cls in captures),)
                groups[key].append(record)
    return groups


def alignment(centres, main):
    """Distance to the actual spine segments. No chord connects across a gap."""
    if not len(centres):
        return None
    a = np.vstack([p.pos[:-1] for p in main])
    b = np.vstack([p.pos[1:] for p in main])
    tree = cKDTree((a + b) / 2)
    _, j = tree.query(centres, k=min(4, len(a)))
    x, d = a[j], b[j] - a[j]
    offset = centres[:, None] - x
    t = np.clip(dot(offset, d) / dot(d, d), 0, 1)
    distance = length(offset - d * t[..., None]).min(axis=1)
    return round(float(distance.max()), 4)


def landing(rows, receiver, *, world_rows=None, frame="train"):
    """Estimate PlayerSlideController.mouthEntry at the measured plane crossing.

    The server uses a circular bore with 24 points on each seated capsule cap.
    Separately report clearance to the visible octagon for comparison.
    """
    axis = receiver.tan[0]
    dist = (rows[:, 1:4] - receiver.pos[0]) @ axis
    matches = np.flatnonzero((dist[:-1] <= EPS) & (dist[1:] >= -EPS) & (np.diff(dist) > EPS))
    if not len(matches):
        return None
    i = matches[-1]
    t = np.clip(-dist[i] / (dist[i + 1] - dist[i]), 0, 1)
    step = rows[i + 1] - rows[i]
    p = rows[i] + t * step
    radial = p[1:4] - receiver.pos[0] + np.array([-.22, .22])[:, None] * XYZ[1]
    lateral, up = receiver.dirs[0, -1], -receiver.dirs[0, -3]
    theta = np.arange(24) * (np.pi / 12)
    x = (radial @ lateral)[:, None] + .3 * np.cos(theta)
    y = (radial @ up)[:, None] + .3 * np.sin(theta)
    margin = receiver.inner[0] - np.hypot(x, y).max()
    normals = unit(receiver.dirs[0, 1:] + receiver.dirs[0, :-1])
    polygon = receiver.inner[0] * math.cos(math.pi / 8) - (radial @ normals.T).max() - .3
    result = dict(xyz=vec(p[1:4]), t=round(float(p[0]), 4), approach_degrees=angle(unit(step[1:4]), axis),
                  mouth_clearance=round(float(margin), 4), visible_clearance=round(float(polygon), 4))
    if world_rows is not None:
        result[f"{frame}_xyz"] = result["xyz"]
        result["xyz"] = vec((1 - t) * world_rows[i, 1:4] + t * world_rows[i + 1, 1:4])
    return result


def rider_boxes(rows):
    # PhysicsSlideTrajectory.worldBlocksCollide inflates a 0.6 x 0.52 box
    # by .05. In flight feetDrop=.52 extends the lower face a further .26.
    air = (rows[1:, 8] == 0) | (rows[:-1, 8] == 0)
    shift = .13 * air[:, None] * XYZ[1]
    # No physical chord spans two portals. Both endpoints are still tested
    # by their adjacent segments (at least two samples per visit).
    end = np.where(rows[1:, 10:11] == 1, rows[:-1, 1:4], rows[1:, 1:4])
    return rows[:-1, 1:4] - shift, end - shift, np.array([.35, .31, .35]) + shift


def swept_blocks(blocks, lo, hi, frames, active):
    """Partition the existing scene once per frame of reference, retaining every block."""
    if not frames:
        yield from blocks.candidates(lo, hi)
        return
    selected = np.arange(len(lo))
    if active is not None:
        # During approach and egress the assembly-local eye can lie outside the map.
        # Clip the broad phase to the assembly's actual volume, including fences.
        low, high = active.bounds
        low, high = low - .5, high + .5 + blocks.overhang
        selected = np.flatnonzero(overlap(lo, hi, low, high))
        lo = np.maximum(lo[selected], low)
        hi = np.minimum(hi[selected], high)
    for idx, coords, lower, upper in blocks.candidates(lo, hi):
        keep = np.ones(len(coords), bool)
        for carrier in frames:
            low, high = carrier.bounds
            moving = np.all((coords >= low) & (coords <= high), axis=1)
            keep &= moving if carrier is active else ~moving
        if keep.any():
            yield selected[idx[keep]], coords[keep], lower[keep], upper[keep]


def rider_clearance(rows, blocks, pieces, gaps=(), *, motion=None, carriage=False):
    """Test all swept segments, including the first and last of every jump."""
    a, b, half = rider_boxes(rows)
    frames = motion if isinstance(motion, tuple) else (() if motion is None else (motion,))
    active = motion if carriage else None
    if active is not None:
        a, b, half = active.rider_sweep(a, b, half)
    lo, hi = np.minimum(a, b) - half, np.maximum(a, b) + half
    airborne = (rows[1:, 8] == 0) | (rows[:-1, 8] == 0)
    collisions, nearest = {}, {}
    pad = .5  # report close calls up to this amount of additional box padding

    def record(i, t, **info):
        # Match rider_boxes: there is no chord between a portal's two rooms.
        q = rows[i] if rows[i+1, 10] else rows[i] + (rows[i+1] - rows[i]) * t
        if active is not None:
            info["frame"] = active.name
        return dict(t=round(float(q[0]), 4), xyz=vec(q[1:4]), airborne=bool(airborne[i]), **info)

    for idx, coords, lower, upper in swept_blocks(blocks, lo - pad, hi + pad, frames, active):
        start, delta = a[idx], b[idx] - a[idx]
        left, right = lower - half[idx] + EPS, upper + half[idx] - EPS
        enter, leave = interval(start, delta, left, right)
        # Multiple parts of one stair may be hit within a single sweep.
        touched = np.flatnonzero(enter < leave)
        for j in touched[np.argsort(idx[touched] + enter[touched])]:
            xyz = tuple(coords[j].tolist())
            collisions.setdefault(xyz, record(idx[j], enter[j], block=blocks.stage.get(*xyz), block_xyz=xyz))
        # Minimum additional uniform padding that would touch a block (L-infinity).
        # Includes gaps between recorded samples, not just per-tick distances.
        low, high = np.zeros((len(idx), 1)), np.full((len(idx), 1), pad)
        for _ in range(11):
            mid = (high + low) / 2
            enter, leave = interval(start, delta, left - mid, right + mid)
            touch = (enter < leave)[:, None]
            high, low = np.where(touch, mid, high), np.where(touch, low, mid)
        enter, _ = interval(start, delta, left - high, right + high)
        for is_air, key in ((False, "tube"), (True, "flight")):
            valid = (airborne[idx] == is_air) & (high[:, 0] < pad)
            if not valid.any():
                continue
            j = np.argmin(np.where(valid, high[:, 0], np.inf))
            gap = round(float(low[j, 0]), 4)
            if gap < nearest.get(key, {}).get("gap", pad):
                xyz = tuple(coords[j].tolist())
                nearest[key] = record(idx[j], enter[j], gap=gap, block_xyz=xyz, block=blocks.stage.get(*xyz))
    # A jump can hit a different part of the main line, too. Exempt only
    # the two expected lips of the current flight and the final pool exit.
    departure = (rows[:-1, 8] == 1) & (rows[1:, 8] == 0)
    jump = np.cumsum(departure) - 1
    last = next((p for p in reversed(pieces) if not p.way), None)
    foreign = False
    if active is not None:
        foreign = ~active.aboard[:-1]
    elif frames:
        foreign = np.any([f.aboard[:-1] for f in frames], axis=0)
    for p in pieces:
        nearby = overlap(lo, hi, p.low, p.high)
        if not p.way:
            # An assembly may sweep across a rider on another assembly or a fixed tube.
            nearby &= airborne | foreign
            for number, ends in enumerate(gaps):
                if p in ends:
                    nearby &= jump != number
            if p is last:
                nearby &= jump != len(gaps)
        nearby = np.flatnonzero(nearby)
        if not len(nearby):
            continue
        i, j = candidates(lo[nearby], hi[nearby], p.lo, p.hi)
        if not len(i):
            continue
        i = nearby[i]
        t = sweep_wall(a[i], b[i], half[i], p.wall[j])
        if np.isfinite(t).any():
            k = np.nanargmin(i + t)
            key = "side" if p.way else "main"
            collisions[p.ref] = record(i[k], t[k], **{key: p.ref})
    return list(collisions.values()), nearest


def wet_rises(rows):
    """Mark sustained climbs in water for review. The probe does not encode flow direction."""
    wet = (rows[:, 8] == 1) & (rows[:, 9] == 1)
    delta = np.diff(rows[:, 11:14], axis=0)
    uphill = wet[:-1] & wet[1:] & (rows[1:, 10] == 0) & (delta[:, 1] > .03 * length(delta))
    changes = np.flatnonzero(np.diff(np.r_[False, uphill, False]))
    return [
        dict(t=vec(rows[[a, b], 0]), start=vec(rows[a, 11:14]), end=vec(rows[b, 11:14]))
        for a, b in changes.reshape(-1, 2) if rows[b, 12] - rows[a, 12] >= .25
    ]


def inspect_harbour_motion(carrier, onboard, local, report, issues):
    """Measure the actual stroke and yaw, independent of trigger time or motor RPM."""
    yaw = np.degrees(np.unwrap(np.arctan2(carrier.axes[:, 0, 2], carrier.axes[:, 0, 0])))
    origin = carrier.origin
    active = np.flatnonzero(onboard)
    if len(active) < 2:
        return
    first, last = active[[0, -1]]
    total = yaw[last] - yaw[first]
    report.update(
        displacement=vec(origin[last] - origin[first]), turn_degrees=round(float(total), 4),
        entry_time=round(float(local[first, 0]), 4), exit_time=round(float(local[last, 0]), 4),
        max_step=round(float(length(np.diff(origin, axis=0)).max()), 4),
        max_turn=round(float(np.max(abs(np.diff(yaw)))), 4),
    )
    if isinstance(carrier, TurnMotion):
        drift = float(length(carrier.placed(carrier.axis) - carrier.axis).max())
        report.update(bearing_error=round(drift, 4), sweep=round(float(np.ptp(yaw)), 4))
        # The top gear is 18 RPM = 5.4 degrees/tick. Allow a half degree
        # for Create rounding a stopped bearing to the nearest whole angle.
        if (drift > .02 or abs(yaw[last]) > .5 or np.ptp(yaw[:last+1]) < 90 or
                abs(yaw).max() > 103 or report["max_turn"] > 6):
            issues.append("bearing missed its axis or docking angle")
    elif isinstance(carrier, LiftMotion):
        move = origin - carrier.anchor
        stroke = float(np.ptp(move[:last+1, 1]))
        report["stroke"] = round(stroke, 4)
        if (abs(move[:, [0, 2]]).max() > .02 or abs(yaw).max() > .1 or
                stroke < 10 or abs(move[last, 1]) > .05 or move[:, 1].min() < -.05 or
                move[:, 1].max() > 11.05 or report["max_step"] > .51):
            issues.append("lift missed its stroke or docking height")
    elif isinstance(carrier, VesselMotion):
        run = origin[onboard] - carrier.anchor
        # The two moorings and the line between them come from sky_course.
        # The ship can return after the player has cleared the receiving bell.
        travel = np.array(TRAVEL)
        phase = (run @ travel) / dot(travel, travel)
        drift = float(length(run - phase[:, None] * travel).max())
        report["cross_track"] = round(drift, 4)
        if (length(run[0]) > .1 or length(run[-1] - travel) > .1 or
                abs(yaw[first]) > .2 or abs(total - 90) > .2 or drift > .1 or
                np.min(np.diff(phase)) < -.001 or np.min(np.diff(yaw[onboard])) < -.1 or
                report["max_step"] > 1 or report["max_turn"] > 2):
            issues.append("vessel missed its moorings or moved discontinuously")
        # Restrict winding to the actual helical run. Counting the entry and
        # departure straights would add most of a third half-turn.
        trace = local[onboard, 11:14] - carrier.anchor
        helix = np.array(spiral()) - carrier.anchor
        radial = trace[:, [0, 2]]
        start, end = (np.argmin(length(trace - station)) for station in (helix[0], helix[-1]))
        if start >= end:
            issues.append("vessel spiral missing or reversed")
            return
        angle = np.unwrap(np.arctan2(radial[start:end+1, 1], radial[start:end+1, 0]))
        turns = (angle[-1] - angle[0]) / (2 * np.pi)
        report.update(helix_turns=round(float(turns), 4), helix_seconds=round(float(end - start) / 20, 3))
        if abs(turns - 2) > .05 or np.min(np.diff(angle)) < -.01:
            issues.append("vessel spiral did not complete two forward turns")


def inspect_carriers(rows, motion, pieces, gaps, issues):
    """Partition the ride at measured handoffs, independently checking each moving frame."""
    harbour = isinstance(motion, tuple)
    frames = motion if harbour else (motion,)
    if harbour:
        for cls in HARBOUR:
            if not any(isinstance(frame, cls) for frame in frames):
                issues.append(f"missing {cls.name} pose log")
    count = 4 if harbour else 2
    if len(gaps) != count or any(a.part != i or b.part != i+1 for i, (a, b) in enumerate(gaps)):
        raise ValueError(f"Expected {count} jumps separated by continuous decks")
    inside = rows[:, 8] == 1
    visit = np.r_[0, np.cumsum(~inside[:-1] & inside[1:])]
    fixed = [p for p in pieces if p.way or not any(p.part == f.part for f in frames)]
    grounded = inside & ~np.isin(visit, [f.part for f in frames])
    stationary = alignment(rows[grounded, 11:14], [p for p in fixed if not p.way])
    errors = [stationary]
    decks = {}
    for carrier in frames:
        part = carrier.part
        onboard = inside & carrier.aboard
        if (np.any(carrier.aboard & (visit != part)) or np.any(inside & (visit == part) & ~carrier.aboard) or
                np.count_nonzero(np.diff(np.r_[False, carrier.aboard, False])) != 2):
            issues.append(f"unexpected {carrier.label} handoff")
        local = rows.copy()
        local[:, 1:4] = carrier.local(rows[:, 1:4])
        local[:, 11:14] = carrier.local(rows[:, 11:14])
        roof = [p for p in pieces if not p.way and p.part == part]
        error = alignment(local[onboard, 11:14], roof)
        errors.append(error)
        travel = length(np.diff(carrier.origin[onboard], axis=0)).sum()
        report = dict(entity=carrier.entity, ticks=len(rows), roof_ticks=int(onboard.sum()),
                      travel=round(float(travel), 4), fixed_error=stationary, roof_error=error)
        if harbour:
            inspect_harbour_motion(carrier, onboard, local, report, issues)
        elif travel <= EPS:
            issues.append("no measured carriage movement during roof ride")
        decks[part] = carrier, local, roof, report
    return fixed, decks, None if None in errors else max(errors)


def inspect_probe(trial, final, rows, blocks, pieces, gaps, motion=None):
    issues, flights = [], []
    splash = None
    if final:
        # A physics-only test world has no pool floor/water. Stop at measured
        # water entry in the built garden; never count its subsequent free fall.
        for i in np.flatnonzero(rows[:, 8] == 0):
            xyz = np.floor(rows[i, 1:4] + .5).astype(int)
            state = blocks.stage.get(*xyz).split("[", 1)[0].removeprefix("minecraft:")
            if state == "water":
                splash = dict(xyz=vec(rows[i, 1:4]), t=round(float(rows[i, 0]), 4), ignored=int(len(rows) - i - 1))
                rows = rows[:i + 1]
                break
        if not splash:
            issues.append("missed landing pool")
            # Still inspect the samples above the floor of the builder volume.
            below = np.flatnonzero(rows[:, 2] < blocks.stage.y0 + 1)
            if len(below):
                rows = rows[:max(1, below[0])]
    in_tube = rows[:, 8] == 1
    fixed, decks = pieces, {}
    if motion is None and blocks.stage.name == "skyport":
        motion = ()
    if motion is None:
        spine_error = alignment(rows[in_tube, 11:14], [p for p in pieces if not p.way])
    else:
        fixed, decks, spine_error = inspect_carriers(rows, motion, pieces, gaps, issues)
    if spine_error is None or spine_error > .08:
        issues.append("off main spine or stale proof")
    if not in_tube[0] or (not final and not in_tube[-1]):
        issues.append("portal not in tube")
    local = {p.portal: p.pos[p.portal_index] for p in pieces if p.portal and p.portal.startswith("room")}
    breaks = np.flatnonzero(rows[1:, 10]) + 1
    if len(breaks) * 2 != len(local):
        issues.append("unexpected room passages")
    else:
        for number, i in enumerate(breaks, 1):
            # The pilot records the tube centre at 20 Hz. A single tick of
            # motion either side of the plane is the maximum possible error.
            for j, side in ((i - 1, "out"), (i, "in")):
                target = local[f"room{number}:{side}"]
                if not in_tube[j] or length(rows[j, 11:14] - target) > .1 + rows[j, 4] * .05:
                    issues.append(f"wrong passage at room {number} {side}")
    departures = np.flatnonzero(in_tube[:-1] & ~in_tube[1:]) + 1
    arrivals = np.flatnonzero(~in_tube[:-1] & in_tube[1:]) + 1
    if len(arrivals) != len(gaps) or len(departures) != len(gaps) + int(final):
        times = vec(rows[departures, 0])
        issues.append(f"{len(departures)} departures, {len(arrivals)} arrivals for {len(gaps)} gaps at {times} s")
    for i, (start, stop, (launch, receiver)) in enumerate(zip(departures, arrivals, gaps)):
        air = rows[start:stop + 1]
        if len(air) < 2:
            issues.append(f"gap {i+1}: no flight samples")
            continue
        if receiver.part in decks:
            # PlayerSlideController sweeps the two endpoints with the old and
            # new receiver poses. Both observations must bracket the moving lip.
            carrier, local_rows, _, _ = decks[receiver.part]
            hit = landing(local_rows[stop-1:stop+1], receiver, world_rows=air[-2:], frame=carrier.name)
        else:
            hit = landing(air, receiver)
        if hit is None or hit["mouth_clearance"] < -.012:
            issues.append(f"gap {i+1}: inspect receiving lip")
        if launch.part in decks:
            # CarrierFlight stores the rider as the free trajectory centre.
            # Use the independent server lip sample, never the free player's position.
            carrier, local_rows, _, report = decks[launch.part]
            offset = None
            if carrier.has_lip[start]:
                lip = carrier.local(carrier.lip)[start]
                offset = length(lip - launch.pos[-1])
                report["launch"] = dict(xyz=vec(carrier.lip[start]), error=round(float(offset), 4),
                                        **{f"{carrier.name}_xyz": vec(lip)})
            else:
                issues.append(f"gap {i+1}: missing {carrier.label} launch centre")
                report["launch"] = None
            # On a curved descent the final in-tube sample can already
            # straddle the plane. The server changes ownership only after
            # its nearest segment reaches the physical lip. In that case
            # retain the preceding sample, still requiring a real crossing.
            first = start - 1
            if (first > 0 and carrier.aboard[first-1] and
                    dot(local_rows[first, 1:4] - launch.pos[-1], launch.tan[-1]) > EPS and
                    length(local_rows[first, 11:14] - launch.pos[-1]) < .08):
                first -= 1
            plane = (local_rows[first:first+2, 1:4] - launch.pos[-1]) @ launch.tan[-1]
            free = dot(local_rows[start, 1:4] - launch.pos[-1], launch.tan[-1])
            if not (plane[0] <= EPS and plane[1] >= -EPS and plane[1] - plane[0] > EPS and free >= -EPS):
                issues.append(f"gap {i+1}: rider did not cross the moving exit")
            else:
                fraction = -plane[0] / (plane[1] - plane[0])
                crossed = rows[first] + fraction * (rows[first+1] - rows[first])
                report["release"] = dict(xyz=vec(crossed[1:4]), t=round(float(crossed[0]), 4))
        else:
            offset = length(air[0, 11:14] - launch.pos[-1])
        if offset is not None and offset > .5:
            issues.append(f"gap {i+1}: unexpected launch")
        flights.append(dict(
            gap=i + 1, from_piece=launch.ref, to_piece=receiver.ref,
            takeoff=vec(air[0, 1:4]), landing=hit, duration=round(float(air[-1, 0] - air[0, 0]), 4),
            max_speed=round(float(air[:, 4].max()), 3), apex=vec(air[air[:, 2].argmax(), 1:4]),
        ))
    hits, near = rider_clearance(rows, blocks, fixed, gaps, motion=motion)
    reports = {}
    for carrier, _, roof, report in decks.values():
        reports[carrier.name] = report
        moving_hits, moving_near = rider_clearance(rows, blocks, roof, gaps, motion=carrier, carriage=True)
        hits.extend(moving_hits)
        near.update({f"{carrier.name}_{key}": value for key, value in moving_near.items()})
    return dict(trial=trial, samples=len(rows), spine_error=spine_error, flights=flights, splash=splash,
                hits=hits, near_blocks=near, wet_rises=wet_rises(rows), issues=issues,
                train=reports.pop("train", None), harbour=reports or None)


def portals(scene, pieces):
    result = {}
    for p in pieces:
        if p.portal:
            i = p.portal_index
            result[p.portal] = dict(
                piece=p.ref, xyz=vec(p.pos[i]), world=vec(world(scene, p.pos[i])),
                radius=round(float(p.inner[i] + BASE), 4),
                top=p.top, material=p.color,
                slope=round(float(np.degrees(np.arcsin(p.tan[i, 1]))), 3),
            )
    if not {"in", "out"}.issubset(result) or set(scene.ports) != set(result):
        raise ValueError("Missing portal")
    for _, src, dst, target in scene.pairs:
        if dst is not scene:
            continue
        a, b = result[src], result[target]
        if abs(a["radius"] - b["radius"]) > EPS or a["top"] != b["top"]:
            raise ValueError(("Mismatched portal in room", src, target))
    return result


def seam_checks(stages):
    order = list(layout)
    seams = []
    for k, other in zip(order, order[1:] + order[:1]):
        if k not in stages or other not in stages:
            continue
        a, b = stages[k]["portal"]["out"], stages[other]["portal"]["in"]
        changes = [name for name in ("radius", "top", "slope", "material") if a[name] != b[name]]
        # The block pair is mounted under the outgoing portal. Verify the remote
        # mount's reach separately from the visual match of its two faces.
        local_distance = math.dist(stages[k]["host"], a["world"])
        remote_distance = math.dist(stages[k]["remote_host"], b["world"])
        seams.append(dict(source=k, target=other, changes=changes,
                          local_distance=round(local_distance, 3), remote_distance=round(remote_distance, 3),
                          out_of_range=max(local_distance, remote_distance) > HOST_REACH))
    return seams


def interstage(stages):
    """Conservative lower bounds between world-space boxes of actual curves."""
    rows = []
    for (k, a), (other, b) in combinations(stages.items(), 2):
        al, ah = np.asarray(a["world_bounds"]).transpose(1, 0, 2)
        bl, bh = np.asarray(b["world_bounds"]).transpose(1, 0, 2)
        separation = np.maximum(al[:, None] - bh, bl - ah[:, None])
        gap = length(np.maximum(0, separation))
        i, j = np.unravel_index(gap.argmin(), gap.shape)
        rows.append(dict(a=k, b=other, a_piece=a["rails"][i]["id"], b_piece=b["rails"][j]["id"],
                         min_box_gap=round(float(gap[i, j]), 3)))
    return sorted(rows, key=lambda q: q["min_box_gap"])


def inspect_scene(key, density, probes):
    scene = create(key)
    host = portal_host(scene)
    # Only the two local mounting blocks affect clearance. The remote frame
    # comes from its own scene in seam_checks; no scene or link is exported.
    if key in layout:
        pair(scene, scene, host)
    deploy(scene)
    if key == "factory":
        from cargopilot import install as fit_freight
        from factory_motion import install as fit_rotors
        fit_freight(scene)
        fit_rotors(scene)
    pieces, gaps, joints = build_pieces(scene, density)
    pairs = crossings(pieces)
    blocks = Blocks(scene.stage)
    contacts = blocks.contacts(pieces)
    feet = blocks.portal_feet(pieces)
    checks = [inspect_probe(trial, final, rows, blocks, pieces, gaps, *motion)
              for trial, final, rows, *motion in probes]
    folds = [p.ref for p in pieces if p.fold.max() >= 1]
    summary = dict(
        rails=len(pieces), main_length=round(sum(float(p.arc[-1]) for p in pieces if not p.way), 2),
        side_lanes=len(scene.ways) - 1, glass_caps=sum(p.glazed for p in pieces),
        gaps=len(gaps), jumps_tested=sum(len(c["flights"]) for c in checks),
        crossings=len(pairs), folds=len(folds), joints=len(joints),
        main_bore=sum(h["area"] == "bore" and h["piece"].startswith("main") for h in contacts),
        side_bore=sum(h["area"] == "bore" and h["piece"].startswith("side") for h in contacts),
        wall_contacts=sum(h["area"] == "wall" for h in contacts),
        blocked_portals=len(feet),
        bad_probes=sum(bool(c["hits"] or c["issues"]) for c in checks),
    )
    w = np.array([world(scene, np.stack((p.low, p.high))) for p in pieces])
    return dict(
        summary=summary, rails=[p.describe() for p in pieces], joints=joints, folds=folds, crossings=pairs,
        block_contacts=contacts, portal_foot_contacts=feet, excluded_gate_cells=len(blocks.gates),
        gaps=[dict(launch=vec(a.pos[-1]), mouth=vec(b.pos[0])) for a, b in gaps],
        proof=checks or None, portal=portals(scene, pieces) if key in layout else {},
        host=vec(world(scene, np.asarray(host))),
        remote_host=vec(world(scene, np.asarray(host) + XYZ[0])),
        world_bounds=np.sort(w, axis=1).tolist(),
    )


def run(keys, out, *, dense=False, proof=None, strict=False):
    start = time.monotonic()
    density = 10 if dense else 4
    stages, errors = {}, {}
    groups = load_probes(proof, errors=errors) if proof else {}
    for key in keys:
        try:
            scene = inspect_scene(key, density, groups.get(key, ()))
            stages[key] = scene
            print(key, scene["summary"], flush=True)
        except Exception:
            errors[key] = traceback.format_exc()
            print(key, errors[key], flush=True)
    seams = seam_checks(stages)
    distances = interstage(stages)
    for scene in stages.values():
        del scene["world_bounds"]
    failures = {k: [name for name in ("crossings", "folds", "joints", "main_bore", "side_bore", "blocked_portals", "bad_probes")
                    if s["summary"][name]] for k, s in stages.items()}
    failed = {k: items for k, items in failures.items() if items}
    for seam in seams:
        if seam["out_of_range"] or "radius" in seam["changes"]:
            failed.setdefault(seam["source"], []).append("portal")
    report = dict(
        method=dict(
            block_coordinates="Stage local xyz centres. Add 0.5 before applying the world rotation and offset.",
            base=BASE, wall=WALL, polygon_sides=8, max_axis_step=1 / density,
            flights="continuous sweep between recorded ticks" if proof else "unmeasured; no synthetic geometry",
            notes=[
                "Main and side walls use lofted wedges. Kinks, folds and radius jumps are tested between real pieces.",
                "Decorated gate volumes are open. Unmodelled block shapes use conservative full cubes.",
                "Train sidecars use measured poses. Player sweeps test fixed scenery in stage space and the glued carriage in its assembly frame.",
                "Harbour sweeps use three independent recorded frames. Missing bridge, vessel or exit-lip captures cannot prove a complete ride.",
                "Both sides of every portal get a separate seated foot-box test, even when a blocked passage truncated the trace.",
                "Only block and flume geometry is tested. Moving actors and decorative bracket meshes are excluded.",
                "Wall contacts can be intentional, especially at platforms and supports. Inspect separately from bore intrusions.",
                "World box gaps are lower bounds. A zero warrants inspection, not proof of a collision.",
                "Near-block distances are extra uniform box padding (L-infinity), searched up to 0.5 blocks.",
                "Wet rises are climbs over 3% with at least 0.25 blocks gained. Flow direction requires a live check.",
                "The garden visit ends at the first measured release into pool water. Passage jumps are never swept.",
            ],
        ),
        stages=stages, seams=seams, interstage=distances, errors=errors, failed=failed,
        elapsed=round(time.monotonic() - start, 2),
    )
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(report, indent=1, ensure_ascii=False, allow_nan=False) + "\n", encoding="utf-8")
    print("Wrote", out, "in", report["elapsed"], "seconds. Errors:", list(errors), "Findings:", failed)
    return int(bool(errors or (strict and failed)))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("stages", nargs="*", help="Default is the complete ordered route")
    parser.add_argument("--out", type=Path, default=OUTPUT)
    parser.add_argument("--dense", action="store_true", help="Sample at most 0.1 blocks apart instead of 0.25")
    parser.add_argument("--proof", type=Path, help="Server probe .npz and optional layout, train, turn, lift and vessel sidecars")
    parser.add_argument("--strict", action="store_true", help="Return nonzero for geometry or probe failures")
    args = parser.parse_args()
    try:
        status = run(args.stages or list(layout | piers), args.out, dense=args.dense, proof=args.proof, strict=args.strict)
    except (OSError, ValueError, KeyError) as exc:
        parser.error(str(exc))
    raise SystemExit(status)
