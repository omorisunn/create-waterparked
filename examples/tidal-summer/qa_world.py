"""Audit a pristine Tidal Summer export, reading actual region and ticket data.

Checks both halves of every curve, the physical portal links, independent
water and drive circuits, and the spatial scenery guide. Use qa_paths.py with
server probes to verify continuous flight between deliberately separate rails.
"""

import json
import math
import tomllib
from argparse import ArgumentParser
from collections import Counter, defaultdict
from dataclasses import dataclass
from functools import lru_cache
from pathlib import Path

import nbtlib
import numpy as np

from audit_press import inspect_lines, positions
from handbook import DEPENDENCIES, PARK_VERSION, TITLE
from lighting.chunks import AIR, MC_VERSION, Region, check, rawfiles, sectionmap, states
from worldbuild import MOD, add, center, packed, sub
from harbour import piers

ORDER = "home grotto liminal resort factory coastline coast reef falls ocean skyport returnway".split()
PUBLIC_BLOCKS = {"minecraft", "create", "create_waterparked", "tidalshow", "aeronautics", "simulated", "createdeco"}
ANCHOR = MOD + "waterslide_anchor"
PUMP = MOD + "creative_pump"
PORTAL = MOD + "portal_attachment"
DOOR = MOD + "mechanical_door_attachment"
BOOST = MOD + "accelerator_attachment"
DETECTOR = MOD + "detector_attachment"
CELL = MOD + "spillway_cell"
# SlidePortal stores Direction.ordinal + 1. The attachment blocks, not the
# JSON annotation, select their peers by these reciprocal adjacent faces.
FACES = ((0, -1, 0), (0, 1, 0), (0, 0, -1), (0, 0, 1), (-1, 0, 0), (1, 0, 0))
DIRECTIONS = dict(zip(("down", "up", "north", "south", "west", "east"), FACES))
# SlideHandleDistance stores the limits and the NBT parameter as JVM floats.
MIN_T, MAX_T = map(float, np.array([.02, .98], dtype=np.float32))


def finite(value):
    return type(value) in (int, float) and math.isfinite(value)


def point(value, block=False):
    check(isinstance(value, list) and len(value) == 3 and all(map(finite, value))
          and math.hypot(*value) < 30000, f"Invalid position {value}")
    if block:
        check(all(type(v) is int for v in value), f"Not a block position {value}")
    return tuple(value)


def fields(obj, required, optional=""):
    need = set(required.split())
    check(isinstance(obj, dict) and need <= obj.keys() <= need | set(optional.split()),
          f"Expected {required}, got {list(obj) if isinstance(obj, dict) else type(obj)}")


def inside(room, p):
    return all(lo <= v < hi for lo, v, hi in zip(room["lo"], p, room["hi"]))


def public(name):
    check(name not in ("minecraft:glass", "minecraft:glass_pane"),
          f"Untinted glazing in the public map: {name}")
    check(name.partition(":")[0] in PUBLIC_BLOCKS and "command_block" not in name,
          f"Unexpected dependency or command block {name}")


def unique_object(pairs):
    obj = dict(pairs)
    check(len(obj) == len(pairs), "Duplicate scenery field")
    return obj


def check_score(data):
    # NPCs, boats and dolphins have local animation clocks. Only spatial
    # subjects and proximity triggers may guide the rider. Reject stale pose
    # tables even if an old export has been relabelled as format 3.
    collections = "rooms actors rides pods triggers looks gates machines stations links"
    fields(data, "format edition " + collections)
    check(data["format"] == 3 and data["edition"] == "public", "Expected public scenery format 3")
    for key in collections.split():
        check(isinstance(data[key], list) and data[key], f"Missing {key}")
    rooms = {}
    for r in data["rooms"]:
        fields(r, "name lo hi")
        name = r["name"]
        lo, hi = point(r["lo"]), point(r["hi"])
        check(name not in rooms and all(a < b for a, b in zip(lo, hi)), f"Invalid room {name}")
        for k, other in rooms.items():
            check(any(a >= d or c >= b for a, b, c, d in zip(lo, hi, other["lo"], other["hi"])),
                  f"Overlapping rooms {name} and {k}")
        rooms[name] = r
    check(set(rooms) == set(ORDER) | set(piers), "Missing or unexpected rooms")
    pairs = list(zip(ORDER, ORDER[1:] + ORDER[:1])) + [("liminal", "liminal")] * 4 + [("skyport", "skyport")]
    check(len(data["links"]) == len(pairs), "Missing portal connection")
    for link, (a, b) in zip(data["links"], pairs):
        fields(link, "fromStage toStage ends")
        check((link["fromStage"], link["toStage"]) == (a, b) and len(link["ends"]) == 2,
              f"Expected portal from {a} to {b}")
        for end, name in zip(link["ends"], (a, b)):
            fields(end, "host p")
            point(end["host"], True)
            check(inside(rooms[name], point(end["p"])), f"Portal outside {name}")
    for cue in data["triggers"]:
        fields(cue, "near p kind")
        near = point(cue["near"])
        check(any(inside(r, near) for r in rooms.values()) and math.dist(near, point(cue["p"])) < 75,
              f"Unreachable effect at {near}")
    for mark in data["looks"]:
        fields(mark, "near target weight reach")
        near = point(mark["near"])
        check(any(inside(r, near) for r in rooms.values()) and math.dist(near, point(mark["target"])) >= 1,
              f"Unreachable focus subject at {near}")
        check(finite(mark["weight"]) and 0 <= mark["weight"] <= 1 and
              finite(mark["reach"]) and 0 < mark["reach"] < 128, f"Invalid focus weight or reach at {near}")
    for actor in data["actors"]:
        fields(actor, "p yaw style seed period time", "end")
        point(actor["p"])
        if "end" in actor:
            point(actor["end"])
        check(all(finite(actor[k]) for k in ("yaw", "period", "time")) and actor["period"] > 0,
              f"Invalid guest animation at {actor['p']}")
    for kind, schema, time, scale in (("rides", "points time duration seed", "time", "duration"),
                                      ("pods", "points begin hz", "begin", "hz")):
        for motion in data[kind]:
            fields(motion, schema, "impact" if kind == "rides" else "")
            if "impact" in motion:
                check(finite(motion["impact"]) and 0 < motion["impact"] < motion["duration"],
                      "Invalid raft water impact")
            check(len(motion["points"]) > 1 and finite(motion[time]) and finite(motion[scale])
                  and motion[scale] > 0, f"Invalid animation in {kind}")
            for p in motion["points"]:
                point(p)
    for row in data["stations"]:
        fields(row, "kind start end item length speed")
        point(row["start"], True)
        point(row["end"], True)
        check(row["kind"] in ("deck", "press", "freight") and type(row["length"]) is int
              and type(row["speed"]) is int and row["speed"] > 0, f"Invalid station {row}")
        public(row["item"])
    for machine in data["machines"]:
        fields(machine, "p name capacity", "delay")
        point(machine["p"], True)
        check(type(machine["capacity"]) is int and machine["capacity"] > 0, f"Invalid fixture {machine}")
    for gate in data["gates"]:
        fields(gate, "p drive blocks")
        check(inside(rooms["resort"], point(gate["p"])), "Reveal gate outside resort")
        point(gate["drive"], True)
        for part in gate["blocks"]:
            fields(part, "p block sign")
            point(part["p"], True)
            public(part["block"])
    return rooms


class SavedWorld:
    def __init__(self, folder):
        self.folder = Path(folder)
        self.tiles = {}
        self.by_type = defaultdict(set)

    @lru_cache(maxsize=8)
    def region(self, x, z):
        return Region(self.folder / "region" / f"r.{x}.{z}.mca")

    @lru_cache(maxsize=64)
    def column(self, x, z):
        region = self.region(x >> 5, z >> 5)
        i = (z & 31) * 32 + (x & 31)
        check(i in region.entries, f"Missing chunk {x, z}")
        return sectionmap(region.chunk(i))

    @lru_cache(maxsize=256)
    def section(self, x, y, z):
        return states(self.column(x, z).get(y))

    def at(self, x, y, z):
        palette, ids = self.section(x >> 4, y >> 4, z >> 4)
        i = (y & 15) * 256 + (z & 15) * 16 + (x & 15)
        block, props = palette[0 if ids is None else ids[i]]
        return block, dict(props)

    def tile(self, p, key, block=None):
        tile = self.tiles.get(p)
        check(tile is not None and tile["id"] == key, f"Missing {key} tile at {p}")
        check(self.at(*p)[0] == (block or key), f"Missing {block or key} block at {p}")
        return tile

    def check_door_and_deck(self):
        level = nbtlib.load(self.folder / "level.dat")
        versions = {str(row["ModId"]): str(row["ModVersion"]) for row in level["fml"]["LoadingModList"]}
        check(versions.get("create_waterparked") == PARK_VERSION, "Map requires a different Waterparked build")
        check(versions.get("tidalshow") == DEPENDENCIES["versionId"], "Map requires a different Tidal Show build")
        data = level["Data"]
        check(str(data["LevelName"]) == TITLE, "World title must match the launcher")
        p = data["Player"]
        check(int(data["GameType"]) == int(p["playerGameType"]) == 2, "Opening requires adventure mode")
        check(tuple(p["Pos"]) == (-29.5, 81.0, -7.5), "Spawn should be in the living room")
        check(not p["Inventory"] and not p["EnderItems"] and "UUID" not in p, "Player data leaked")
        check(
            data["allowCommands"] and data["GameRules"]["sendCommandFeedback"] == "false",
            "Reset command must be enabled and quiet",
        )
        for z, hinge in ((-4, "left"), (-3, "right")):
            for dy, half in enumerate(("lower", "upper")):
                block, props = self.at(-18, 81 + dy, z)
                check(
                    block == "minecraft:oak_door"
                    and props["hinge"] == hinge
                    and props["half"] == half
                    and props["open"] == "false",
                    "Invalid manual door",
                )
        for x in range(-7, 0):
            y = min(84, 88 + x)
            for z in (-1, 0, 1):
                block, props = self.at(x, y, z)
                stair = x < -3 or x == -1
                check(
                    block == ("minecraft:oak_stairs" if stair else "minecraft:oak_planks"),
                    f"Missing tread at {x, y, z}",
                )
                if stair:
                    check(
                        props.get("facing") == ("west" if x == -1 else "east")
                        and props.get("half", "bottom") == "bottom"
                        and props.get("shape", "straight") == "straight",
                        f"Invalid tread at {x, y, z}",
                    )
                for dy in (1, 2):
                    check(self.at(x, y + dy, z)[0] == "minecraft:air", f"Obstructed deck at {x, y + dy, z}")

    def scan(self, require_light):
        chunks = lit = 0
        for path in rawfiles(self.folder):
            region = Region(path)
            for slot in region.entries:
                chunk = region.chunk(slot)
                pos = region.pos(slot)
                check(pos == (chunk["xPos"], chunk["zPos"]), f"Chunk in wrong location {pos}")
                check(chunk["DataVersion"] == MC_VERSION and chunk["Status"] == "minecraft:full",
                      f"Incomplete or incompatible chunk {pos}")
                chunks += 1
                lit += int(chunk.get("isLightOn", 0) == 1)
                for section in sectionmap(chunk).values():
                    for entry in section.get("block_states", {}).get("palette", []):
                        public(str(entry["Name"]))
                for tile in chunk["block_entities"]:
                    key = str(tile["id"])
                    public(key)
                    p = tuple(int(tile[axis]) for axis in "xyz")
                    check(chunk_at(p) == pos and p not in self.tiles, f"Misplaced or duplicate tile {p}")
                    self.tiles[p] = tile
                    self.by_type[key].add(p)
                    if key in ("minecraft:sign", "minecraft:hanging_sign"):
                        for side in ("front_text", "back_text"):
                            check(all(m in ('""', '{"text":""}') for m in tile[side]["messages"]),
                                  f"Unexpected in-world text at {p}")
        check(chunks and (not require_light or chunks == lit), f"Unlit regions: {lit}/{chunks}")
        print(f"{lit}/{chunks} lit, {len(self.tiles)} block entities")


def chunk_at(p):
    return p[0] >> 4, p[2] >> 4


def signed32(word):
    word &= 0xffffffff
    return word - (1 << 32) if word >= (1 << 31) else word


def check_tickets(world):
    data = nbtlib.load(world.folder / "data/chunks.dat")["data"]["Forced"]
    check(isinstance(data, nbtlib.LongArray) and len(data), "Missing vanilla forced chunk tickets")
    tickets = {(signed32(int(x)), signed32(int(x) >> 32)) for x in data}
    check(len(tickets) == len(data), "Duplicate chunk tickets")
    ticking = {(x + i, z + j) for x, z in tickets for i in (-1, 0, 1) for j in (-1, 0, 1)}
    for p, t in world.tiles.items():
        key = str(t["id"])
        if key == ANCHOR or key.endswith("_attachment"):
            check(chunk_at(p) in ticking, f"Slide circuit outside ticking chunks at {p}")
        if key in (PORTAL, BOOST, DOOR):
            check(chunk_at(p) in tickets, f"Missing direct {key} ticket at {p}")
    print(f"{len(tickets)} forced chunks cover the slide circuit")


def sector_layout(config):
    """Resolve automatic widths from the same remainder as WaterslideSectorLayout."""
    sectors = config["Sectors"]
    check(sectors and math.isfinite(float(config["Start"])), "Missing or invalid sector layout")
    widths = []
    for s in sectors:
        check(s["Type"] in ("AUTO", "FIXED") and s["Material"] in ("BLOCK", "OPEN"), "Invalid sector")
        if s["Material"] == "BLOCK":
            public(str(s["Block"]))
        if s["Type"] == "FIXED":
            width = float(s.get("Width", 0))
            check(.5 < width <= 360, "Invalid fixed sector angle")
            widths.append(width)
        else:
            widths.append(0.)
    count = widths.count(0.)
    remaining = 360 - sum(widths)
    check(remaining > .5 if count else abs(remaining) < 1e-4, "Invalid sector coverage")
    auto = remaining / count if count else 0.
    return tuple((str(s["Material"]), str(s.get("Block", "")), width or auto)
                 for s, width in zip(sectors, widths))


@dataclass
class Curve:
    start: np.ndarray
    end: np.ndarray
    first: np.ndarray
    last: np.ndarray
    radius: tuple
    seam: float
    sectors: tuple

    def section(self, t, angle, thickness):
        """World centre, radius and actual outer-wall mount of a circular flume."""
        u = 1 - t
        a, b, c, d = self.start, self.first, self.last, self.end
        axis = u**2 * (b-a) + 2*t*u * (c-b) + t**2 * (d-c)
        check(np.linalg.norm(axis) > 1e-8, f"Degenerate tangent at {a}")
        axis /= np.linalg.norm(axis)
        side = np.cross((1, 0, 0) if abs(axis[1]) > .999 else (0, 1, 0), axis)
        side /= np.linalg.norm(side)
        up = np.cross(axis, side)
        origin = u**3*a + 3*t*u**2*b + 3*t**2*u*c + t**3*d
        radius = u * self.radius[0] + t * self.radius[1]
        at = (angle - self.seam) % 360
        for material, _, width in self.sectors:
            if at < width:
                break
            at -= width
        check(material == "BLOCK", f"Attachment in an open sector near {origin}")
        rad = math.radians(angle)
        offset = (math.cos(rad)*side + math.sin(rad)*up) * (radius + thickness - .1)
        return origin, radius, origin + offset


def anchor_curves(world):
    anchors = {packed(p): p for p in world.by_type[ANCHOR]}
    halves = {}
    for p in anchors.values():
        host = world.tile(p, ANCHOR)
        radius = float(host["Radius"])
        check(math.isfinite(radius) and radius > .1 and host["SlideGeometryVersion"] == 2,
              f"Invalid slide geometry at {p}")
        configs = {int(t["Peer"]): t["Config"] for t in host["SectorConfigs"]}
        legs = host["AnchorPeerCurves"]
        check(1 <= len(legs) <= 2 and len(legs) == len(configs) == len(host["SectorConfigs"]),
              f"Invalid curve or sector count at {p}")
        for leg in legs:
            peer = int(leg["Peer"])
            q = anchors.get(peer)
            check(q is not None and q != p and (p, q) not in halves and peer in configs,
                  f"Unknown or duplicate peer {peer} at {p}")
            curve = leg["Bezier"]
            check(curve["Material"] == MOD + "waterslide_track", f"Wrong rail material at {p}")
            check([tuple(x["Pos"]) for x in curve["Positions"]] == [(0, 0, 0), sub(q, p)],
                  f"Stored curve endpoints disagree with anchors {p}, {q}")
            starts = np.array([x["V"] for x in curve["Starts"]], float) + p
            axes = np.array([x["V"] for x in curve["Axes"]], float)
            check(starts.shape == axes.shape == (2, 3) and np.isfinite(starts).all()
                  and np.allclose(np.linalg.norm(axes, axis=1), 1) and math.dist(*starts) > .01,
                  f"Invalid curve controls at {p}, {q}")
            handles = np.array([leg["HLo"], leg["HHi"]], float)
            check(np.isfinite(handles).all() and (handles > 0).all(), f"Bad handles at {p}, {q}")
            config = configs[peer]
            sector_layout(config)
            halves[p, q] = (bool(curve["Primary"]), starts, axes, handles, config)

    edges = {}
    for (p, q), (primary, starts, axes, handles, cfg) in halves.items():
        other = halves.get((q, p))
        check(other and other[0] != primary, f"Lost inverse curve {p}, {q}")
        if not primary:
            continue
        check(np.allclose(starts, other[1][::-1], rtol=0, atol=1e-5)
              and np.allclose(axes, other[2][::-1]) and np.allclose(handles, other[3]) and other[4] == cfg,
              f"Different geometry on opposite sides of curve {p}, {q}")
        radii = tuple(float(world.tiles[k]["Radius"]) for k in (p, q))
        # HLo and HHi are ordered by signed packed BlockPos, even in the
        # inverse record. Convert them to the primary curve's direction.
        if packed(p) > packed(q):
            handles = handles[::-1]
        controls = starts + axes * handles[:, None]
        sectors = sector_layout(cfg)
        edges[p, q] = Curve(*starts, *controls, radii, float(cfg["Start"]), sectors)
    return anchors, edges


def check_infill(course):
    """Read back the actual records. Both ends own the same clipped voxel."""
    from ghost_walls import CAP

    def signed(v, bits):
        return (v & ((1 << bits) - 1)) - ((v >> (bits - 1)) & 1) * (1 << bits)

    cells = set()
    records = {}
    for p in course.anchors.values():
        for part in course.world.tiles[p].get("GhostBlocks", ()):
            q = course.anchors.get(int(part["Peer"]))
            i = int(part["Id"])
            check(1 <= i <= CAP and (p, q, i) not in records and
                  ((p, q) in course.edges or (q, p) in course.edges), f"Invalid ghost owner {p} -> {q}")
            records[p, q, i] = {k: v for k, v in part.items() if k != "Peer"}
    for (p, q, i), part in records.items():
        check(records.get((q, p, i)) == part, f"Lost ghost mirror {p} -> {q} #{i}")
        if (p, q) not in course.edges:
            continue
        w = int(part["Cell"])
        cell = signed(w >> 38, 26), signed(w, 12), signed(w >> 12, 26)
        check(cell not in cells and course.world.at(*cell)[0] in ("minecraft:air", "minecraft:cave_air"),
              f"Filled or repeated ghost cell {cell}")
        cells.add(cell)
        material = str(part["State"]["Name"])
        public(material)
        check(part["FixedCell"] == 1 and part["Item"] == {"id": material, "count": 1}
              and 0 <= part["T"] <= 1 and 0 <= part["Angle"] <= 360, f"Broken ghost block at {cell}")
        edge, t = course.edges[p, q], float(part["T"])
        u = 1 - t
        point = u**3*edge.start + 3*t*u**2*edge.first + 3*t*t*u*edge.last + t**3*edge.end
        r = edge.radius[0]*u + edge.radius[1]*t
        check(abs(math.dist(center(cell), point)-r) <= 2., f"Ghost far from curved surface at {cell}")
    check(cells, "Missing wall infills")
    print(len(cells), "paired native ghost blocks")


def check_pair(world, a, b):
    """SlidePortal.peer requires both faces. Adjacency alone is insufficient."""
    flip = []
    for p, q in ((a, b), (b, a)):
        tile = world.tile(p, PORTAL)
        face = int(tile["Data"].get("PortalFace", 0))
        check(1 <= face <= len(FACES) and add(p, FACES[face - 1]) == q,
              f"Portal at {p} does not face its declared neighbour {q}")
        flip.append(bool(tile["Data"].get("PortalFlip", 0)))
        check(world.at(*p)[1].get("connection") == "forward", f"Incorrect portal housing at {p}")
    check(flip[0] == flip[1], f"Portal {a} reverses the ride")


class Course:
    def __init__(self, world, config):
        self.world = world
        self.anchors, self.edges = anchor_curves(world)
        self.forward = {p: q for p, q in self.edges}
        self.back = {q: p for p, q in self.edges}
        check(len(self.forward) == len(self.back) == len(self.edges), "Branch or reversed primary curve")
        for p in self.forward.keys() & self.back.keys():
            left, right = self.edges[self.back[p], p], self.edges[p, self.forward[p]]
            a, b = left.end - left.last, right.first - right.start
            check(math.dist(left.end, right.start) < 1e-5
                  and np.dot(a, b) > .99999 * np.linalg.norm(a) * np.linalg.norm(b), f"Kink at {p}")
        self.mounts = {}
        self.limit = config["slide"]["slideMaxTrajectoryBlocks"]
        reach = config["slide"]["maxSlideAttachmentDistance"] or 16
        for p, tile in world.tiles.items():
            key = str(tile["id"])
            if not key.endswith("_attachment"):
                continue
            world.tile(p, key)
            edge = tuple(self.anchors.get(int(tile[k])) for k in ("CurveA", "CurveB"))
            check(edge in self.edges, f"Attachment at {p} does not reference a primary curve")
            check(tile["Type"] == key.removesuffix("_attachment") and tile["Site"] == "INTERIOR"
                  and int(tile["BindingRev"]) != 0, f"Invalid binding at {p}")
            t, angle = float(tile["CurveT"]), float(tile["WallAngle"])
            check(MIN_T <= t <= MAX_T and math.isfinite(angle), f"Invalid attachment position at {p}")
            origin, radius, mount = self.edges[edge].section(t, angle, config["water"]["wallThickness"])
            check(math.dist(center(p), mount) <= reach, f"Attachment {p} exceeds host reach {reach}")
            self.mounts[p] = (edge, origin, radius)

    def chain(self, edge, reverse=False):
        """Walk only physical curves. An open end is never bridged with guessed track."""
        a, b = edge
        p = a if reverse else b
        links = self.back if reverse else self.forward
        points = [b if reverse else a, p]
        while p in links:
            p = links[p]
            check(p not in points, f"Unexpected loop at {p}")
            points.append(p)
        return points

    def check_transfer_shell(self, link):
        """Inspect the exported sight line, independent of the builder's palette."""
        pair = (link["fromStage"], link["toStage"])
        wet = pair[0] in ("coast", "reef", "falls", "ocean")
        if not wet and pair not in (("skyport", "skyport"), ("skyport", "returnway")):
            return
        edges = [self.mounts[tuple(end["host"])][0] for end in link["ends"]]
        a, b = (self.edges[edge] for edge in edges)
        check(a.sectors == b.sectors and len(a.sectors) == 1 and a.sectors[0][2] == 360
              and a.sectors[0][1] in ("minecraft:light_blue_concrete", "minecraft:cyan_concrete",
                                       "minecraft:dark_prismarine"),
              f"Exposed or mismatched portal lining between {edges}")
        check(all(self.world.tiles[p].get("SupportBracketVisible") == 0 for edge in edges for p in edge),
              f"Exposed portal bracket at {edges}")
        if wet:
            # The four underwater mouths face east. Each octagonal face has
            # a lamp off either corner. Keep the clear bore and its eight lights.
            x, y, z = map(math.floor, a.start)
            for dy, dz in ((1, 3), (3, 1)):
                for r in (-dy, dy):
                    for c in (-dz, dz):
                        check(self.world.at(x, y+r, z+c)[0] == "minecraft:sea_lantern",
                              f"Missing light in underwater portal collar at {edges[0]}")
            for depth in range(4):
                check(self.world.at(x+depth, y, z)[0] in (*AIR, "minecraft:water"),
                      f"Blocked underwater portal collar at {edges[0]}")

    def check_links(self, links):
        used, incoming, outgoing = set(), {}, {}
        office, gallery = [], []
        for link in links:
            a, b = [tuple(end["host"]) for end in link["ends"]]
            check(a not in used and b not in used, f"Reused portal host at {a}, {b}")
            check_pair(self.world, a, b)
            garden = "home" in (link["fromStage"], link["toStage"])
            flags = [self.world.tile(p, PORTAL)["Data"].get("PortalOneWay") for p in (a, b)]
            check(flags == ([1, None] if garden else [None, None]), f"Incorrect portal direction at {a}")
            used.update((a, b))
            for end in link["ends"]:
                p = tuple(end["host"])
                edge, origin, _ = self.mounts[p]
                check(math.dist(origin, end["p"]) < 1e-4, f"Portal decoration off the actual curve at {p}")
                check(all(mode == "BLOCK" for mode, _, _ in self.edges[edge].sectors), f"Open portal tube at {p}")
                check(self.world.at(*map(math.floor, origin))[0] in (*AIR, "minecraft:water"),
                      f"Blocked portal at {p}")
            self.check_transfer_shell(link)
            x, y = self.mounts[a], self.mounts[b]
            check(math.dist(x[1], y[1]) >= .25 and math.isclose(x[2], y[2], abs_tol=1e-4),
                  f"Collapsed or mismatched apertures at {a}, {b}")
            if link["fromStage"] == link["toStage"]:
                check(link["fromStage"] in ("liminal", "skyport"), "Unexpected internal portal")
                (office if link["fromStage"] == "liminal" else gallery).append((x, y))
            else:
                outgoing[link["fromStage"]], incoming[link["toStage"]] = x, y
        check(used == self.world.by_type[PORTAL], "Unpaired portal hosts")

        check(len(gallery) == 1, "Missing harbour gallery")
        lip, tank = gallery[0]
        check(lip[0][1] not in self.forward and tank[0][0] not in self.back,
              "Reversed harbour gallery")
        check(tuple(self.chain(tank[0])[-2:]) == outgoing["skyport"][0],
              "Disconnected from the home stretch")
        check(len(office) == 4, "Missing office transfers")
        route = incoming["liminal"][0]
        for source, target in office:
            chain = self.chain(route)
            check(tuple(chain[-2:]) == source[0], "Office relay does not feed the next entrance")
            check(target[0][0] not in self.back, "Portal opens in the middle of another rail")
            route = target[0]
        check(tuple(self.chain(route)[-2:]) == outgoing["liminal"][0], "No ride from the office to the baths")

        # Check the player's first and last branches, plus a conservative
        # lower bound on the trajectory budget, without prescribing motion.
        head = self.chain(outgoing["home"][0], reverse=True)
        tail = self.chain(incoming["home"][0])
        start = self.edges[head[-1], head[-2]].start
        end = self.edges[tail[-2], tail[-1]].end
        check(math.dist(start, (.5, 85.5, .5)) < 1 and self.world.tiles[head[-1]]["WaterActive"],
              "The garden deck does not feed the first portal")
        x, y, z = map(math.floor, end)
        check(any(self.world.at(x, y - d, z)[0] == "minecraft:water" for d in range(3)),
              "Final slide does not end over the pool")
        lower = math.dist(start, outgoing["home"][1]) + math.dist(incoming["home"][1], end)
        for name in ORDER[1:]:
            entry, exit = incoming[name], outgoing[name]
            check(entry[0][0] not in self.back and exit[0][1] not in self.forward,
                  f"Portal faces away from the course in {name}")
            lower += math.dist(entry[1], exit[1])
        check(lower <= self.limit, f"Slide trajectory budget {self.limit} below minimum {lower:.1f}")
        print(f"{len(self.anchors)} anchors, {len(self.edges)} curves, {len(links)} reciprocal portal pairs")


def motor(world, host):
    tile = world.tiles[host]
    source = tuple(map(int, tile["Source"]))
    drive = world.tile(source, "create:motor", "create:creative_motor")
    face = world.at(*source)[1]["facing"]
    delta = DIRECTIONS[face]
    axis = "xyz"[next(i for i, v in enumerate(delta) if v)]
    check(add(source, delta) == host and world.at(*host)[1].get("axis") == axis,
          f"Motor is not facing its shaft at {source}")
    rpm = float(drive["Speed"])
    check(math.isfinite(rpm) and rpm != 0 and tile["Speed"] == rpm and drive["ScrollValue"] == rpm * sum(delta)
          and drive["Network"]["Id"] == tile["Network"]["Id"] == packed(source), f"Lost power at {host}")


def check_gate_approach(curve, door, sensor, pos):
    # Detector handles measure arc length, not Bezier parameter or X.
    def length(t):
        v = np.linspace(0., float(t), 65)[:, None]
        u = 1 - v
        points = (u**3 * curve.start + 3*u*u*v * curve.first
                  + 3*u*v*v * curve.last + v**3 * curve.end)
        return np.linalg.norm(np.diff(points, axis=0), axis=1).sum()

    gate = length(door["CurveT"])
    at = length(sensor["CurveT"])
    left = float(sensor["Data"].get("DetectorDistL", 0))
    right = float(sensor["Data"].get("DetectorDistR", 0))
    stop = float(door["Data"].get("DoorStopL", 0))
    check(at <= left <= 5 and gate + .5 <= at + right and right <= 5,
          f"Short gate detector window at {pos}")
    # At 20 RPM the wings clear the eye before its local forecast can
    # reach the stop while the opening packet is in transit.
    # Allow for a full tick of travel on entering the detector's curve.
    check(1 <= stop <= 5 and gate - stop >= 4 and door["Speed"] <= -20,
          f"Insufficient gate run-in at {pos}")


def check_drives(course, gates):
    world = course.world
    boosts = world.by_type[BOOST]
    check(any(world.tiles[p]["Speed"] > 0 for p in boosts) and any(world.tiles[p]["Speed"] < 0 for p in boosts),
          "Missing accelerators or brakes")
    for p in boosts:
        motor(world, p)
        tile = world.tiles[p]
        finish = str(tile["AttachmentMaterial"]["Name"])
        public(finish)
        check("glass" not in finish and finish != "create:copycat_base" and
              tile["AttachmentMaterialItem"] == {"id": finish, "count": 1}, f"Missing belt skin at {p}")
        check(bool(tile["Data"].get("AccelBrake", 0)) == (tile["Speed"] < 0),
              f"Wrong acceleration or braking marking at {p}")
    used = set()
    for gate in gates:
        p = tuple(gate["drive"])
        door = world.tile(p, DOOR)
        check(p not in used and door["Data"]["DoorOpenF"] == 0 and door["Speed"] < 0,
              f"Missing initial gate stop at {p}")
        used.add(p)
        shift = tuple(map(int, door["Source"]))
        gear = world.tile(shift, "create:gearshift")
        axis = world.at(*p)[1]["axis"]
        delta = sub(p, shift)
        check(math.dist(p, shift) == 1 and delta["xyz".index(axis)] and world.at(*shift)[1]["axis"] == axis
              and gear["Speed"] == door["Speed"], f"Broken gate shaft at {p}")
        motor(world, shift)
        sensors = [world.tiles[q] for q in world.by_type[DETECTOR] if math.dist(q, shift) == 1]
        sensor = next((s for s in sensors if s["CurveA"] == door["CurveA"] and s["CurveB"] == door["CurveB"]
                       and s["CurveT"] < door["CurveT"]), None)
        check(sensor is not None, f"No upstream gate sensor at {shift}")
        check_gate_approach(course.edges[course.mounts[p][0]], door, sensor, p)
        cells = set()
        for leaf in gate["blocks"]:
            q = tuple(leaf["p"])
            check(q not in cells and world.at(*q)[0] in AIR, f"Blocked or duplicate gate leaf at {q}")
            cells.add(q)
        check({leaf["sign"] for leaf in gate["blocks"]} == {-1, 1}, f"Missing half of gate at {p}")
    check(used == world.by_type[DOOR], "Unregistered mechanical door")
    print(f"Motorized slide drives: {len(boosts)}, sensor-controlled gates: {len(used)}")


def check_pump(world, receiver):
    p = add(receiver, (0, -1, 0))
    pump = world.tile(p, PUMP)
    check(world.at(*p)[1].get("facing") == "up" and pump["PumpVersion"] == 1 and pump["Revision"] > 0
          and pump["Selected"]["id"] == "minecraft:water" and pump["Selected"]["amount"] > 0,
          f"Bad pump or fluid under {receiver}")
    return p


def check_frame(world, p, kind, span, cells, ids):
    """Verify the real multipart footprint, including rotated spillway identities."""
    if kind == "flume_spillway":
        face = world.at(*p)[1]["facing"]
        fx, _, fz = DIRECTIONS[face]
        info = world.tiles[p]["SpillwayV1"]
        check(info["Version"] == 1 and info["Origin"] == packed(p) and not info["Copied"]
              and not info["Migrating"], f"Unstable spillway controller at {p}")
        identity = tuple(info["Id"])
        check(len(identity) == 4 and identity not in ids, f"Reused spillway identity at {p}")
        ids.add(identity)
    if span == 1:
        return
    tall = kind in ("tipping_bucket", "splash_wheel")
    proxy = "parkwork_proxy" if tall or kind in ("fountain_nozzle", "showerhead") else "fixture_frame"
    for y in range(2 if tall else 1):
        for x in (-1, 0, 1):
            for z in (-1, 0, 1):
                q = add(p, (x, y, z))
                if q == p:
                    continue
                block, state = world.at(*q)
                if kind == "flume_spillway":
                    part = world.tile(q, CELL)["SpillwayV1"]
                    check(q not in cells and state["facing"] == face and int(state["size"]) == span
                          and part["Version"] == 1 and not part["Copied"]
                          and tuple(part["Id"]) == identity and int(part["Origin"]) == packed(q)
                          and (part["I"], part["J"]) == (-fz*x + fx*z, -fx*x - fz*z),
                          f"Detached or rotated spillway cell at {q}")
                    cells.add(q)
                else:
                    check(block == MOD + proxy and int(state["cell"]) == 4 + x + 3*z + 9*y
                          and state["half_width"] == str(span == 2).lower(), f"Missing fixture frame at {q}")


def check_water(world, machines, config):
    capacity = config["water"]["anchorFluidCapacity"]
    pumps = set()
    for p in world.by_type[ANCHOR]:
        host = world.tiles[p]
        fluid = host["WaterTank"].get("Fluid")
        if host["WaterActive"]:
            check(fluid and fluid["id"] == "minecraft:water" and 0 < fluid["amount"] <= capacity,
                  f"Unprimed anchor at {p}")
            pumps.add(check_pump(world, p))
        else:
            check(not fluid, f"Unintended downstream water source at {p}")
    sources = len(pumps)
    fixtures, cells, ids, timed = set(), set(), set(), set()
    base = dict(tipping_bucket=2000, flume_spillway=1500, rocking_trough=500, diving_platform=500,
                water_cannon=250, surf_pad=500, ball_spout=500, lift_platform=500, polo_goal=250, mooring_jet=250)
    for m in machines:
        p, name = tuple(m["p"]), m["name"]
        kind, size = name.rsplit("_", 1)
        span = {"medium": 1, "large": 2, "jumbo": 3}[size]
        check(p not in fixtures and m["capacity"] == base.get(kind, 1000) * span**2, f"Bad fixture at {p}")
        fixtures.add(p)
        tile = world.tile(p, MOD + ("parkwork_wheel" if kind == "splash_wheel" else "parkwork"), MOD + name)
        check(tile["Parkwork"][0] == 0, f"Fixture at {p} should charge from empty")
        if kind == "fountain_nozzle":
            delay = m.get("delay")
            check(type(delay) is int and delay >= 0 and delay % 4 == 0, f"Invalid fountain delay at {p}")
            seat = add(p, (0, -1, 0))
            check(world.at(*seat)[0] in {"create:copper_casing", "create:brass_casing"},
                  f"Clocked fountain at {p} has no control casing")
            timed.add(p)
        else:
            check("delay" not in m, f"Unexpected clock on continuous pump at {p}")
            pumps.add(check_pump(world, p))
        check_frame(world, p, kind, span, cells, ids)
    check(fixtures == world.by_type[MOD + "parkwork"] | world.by_type[MOD + "parkwork_wheel"],
          "Score and physical fixtures differ")
    check(pumps == world.by_type[PUMP], "Orphaned or duplicate pump")
    check(ids and cells == world.by_type[CELL], "Missing waterfall or unowned spillway cells")
    check(timed and len(timed) < len(fixtures), "No timed or continuous installations")
    print(f"{len(pumps)} pumps ({sources} slide inlets), {len(timed)} pulsed fountains, "
          f"{len(ids)} spillways with {len(cells)} cells")


def check_stations(course, stations):
    world = course.world
    decks = [r for r in stations if r["kind"] == "deck"]
    presses = [r for r in stations if r["kind"] == "press"]
    freight = [r for r in stations if r["kind"] == "freight"]
    check(decks and freight and len(presses) == len(decks), "Missing workshop stations")
    expected, used = set(), set()
    for row in decks:
        check(row["length"] > 1, "Invalid roller length")
        line = positions(row)
        expected.add((line["depot"], line["press"], row["item"]))
        face = world.at(*line["roller"])[1]["facing"]
        rpm = row["speed"] * (1 if face in ("west", "south") else -1)
        pos, previous = line["roller"], None
        for i in range(row["length"]):
            roller = world.tile(pos, MOD + "roller_conveyor")
            check(pos not in used and world.at(*pos)[1]["facing"] == face and roller["Speed"] == rpm
                  and tuple(roller["Controller"]) == line["roller"] and roller["Index"] == i
                  and roller["Length"] == row["length"] and bool(roller["IsController"]) == (i == 0)
                  and (previous is None or tuple(roller["Source"]) == previous),
                  f"Unlinked roller at {pos}")
            used.add(pos)
            previous, pos = pos, add(pos, DIRECTIONS[face])
        check(pos == line["depot"], f"Rollers do not feed depot at {pos}")
    check(used == world.by_type[MOD + "roller_conveyor"], "Unregistered roller")
    check({(tuple(row["start"]), tuple(row["end"]), row["item"]) for row in presses} == expected,
          "Press lines are not paired with the roller outputs")
    result = inspect_lines(decks, world.tiles)
    check(not result["errors"], f"Broken press inventory: {result['errors'][:3]}")
    ports = set()
    for row in freight:
        start, end = tuple(row["start"]), tuple(row["end"])
        supply = world.tile(start, MOD + "slide_injector_attachment")
        output = world.tile(end, MOD + "slide_extractor_attachment")
        check(start not in ports and end not in ports and row["length"], f"Reused freight port at {start}")
        ports.update((start, end))
        reverse = row["length"] < 0
        chain = course.chain(course.mounts[start][0], reverse)
        last = tuple(reversed(chain[-2:])) if reverse else tuple(chain[-2:])
        check(last == course.mounts[end][0], f"Freight branch from {start} cannot reach {end}")
        check(world.tiles[chain[0]]["WaterActive"] and not any(world.tiles[p]["WaterActive"] for p in chain[1:]),
              f"Freight branch at {start} must have one source at the crown")
        reserve = output["PortBuffer"]["Items"]
        # Freight.step polls passive slot zero and requires the binding
        # revision to match the actual host, even if the Bezier is correct.
        check(supply["BindingRev"] == packed(start) and output["BindingRev"] == packed(end)
              and not supply["PortFault"] and not output["PortFault"] and output["PortOutput"] == len(FACES),
              f"Inactive freight port between {start} and {end}")
        check(not supply["PortBuffer"]["Items"] and len(reserve) == 1 and reserve[0]["Slot"] == 0
              and reserve[0]["id"] == row["item"] and reserve[0]["count"] == abs(row["length"]),
              f"Freight stock error at {end}")
    check(ports == world.by_type[MOD + "slide_injector_attachment"] | world.by_type[MOD + "slide_extractor_attachment"],
          "Unregistered freight ports")
    print(f"{len(freight)} water-fed freight branches, {len(decks)} roller and press lines")


def audit(folder, lit):
    world = SavedWorld(folder)
    score = world.folder / "tidal-show.json"
    check(score.is_file() and not score.is_symlink() and score.stat().st_size <= 4 * 1024 * 1024,
          "Missing, symlinked or oversized scenery guide")
    data = json.loads(score.read_text(encoding="utf-8"), object_pairs_hook=unique_object)
    check_score(data)
    config = tomllib.loads((world.folder / "serverconfig/create_waterparked-server.toml").read_text(encoding="utf8"))
    world.check_door_and_deck()
    world.scan(lit)
    check_tickets(world)
    course = Course(world, config)
    course.check_links(data["links"])
    check_infill(course)
    check_drives(course, data["gates"])
    check_water(world, data["machines"], config)
    check_stations(course, data["stations"])
    print("Guests", dict(Counter(actor["style"] for actor in data["actors"])))


if __name__ == "__main__":
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("world", type=Path)
    parser.add_argument("--lit", action="store_true", help="Require precomputed lighting everywhere")
    args = parser.parse_args()
    try:
        audit(args.world, args.lit)
    except (KeyError, IndexError, TypeError, OSError, ValueError) as exc:
        parser.error(f"{args.world}: {exc}")
