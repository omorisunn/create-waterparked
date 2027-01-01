"""Check the source pack's decoration and fixture geometry with Python 3.10+.

Run python assetgen/models/check_decor.py [--create-jar /path/to/create-slim.jar].
Use --assets path/to/assets/create_waterparked to compare another source pack
or to audit processed resources including the generated window blocks and item.
TerraceTest exercises the actual Gradle-generated window faces and neighbor masks.
"""
import argparse
import json
import math
import struct
import zipfile
from collections import Counter, defaultdict
from functools import lru_cache
from itertools import combinations, product
from pathlib import Path

from check_fit import overlaps, planar_intersections
from mesh import ASSET, NS, Mesh, X, Y, Z, cross, dot, rotate, sub, unit


FAMILIES = set("""
    cabana court current directory dock entry furniture gallery garden glasshouse ice
    micro parasol parkwork pool pool_sign queue river slalom springboard station terrace
""".split())
BLOCKS = set("""
    brass_finish_pad brass_finish_pad_active brass_pool_ladder brass_pool_railing_post
    brass_pool_railing_side floating_lane_rope
""".split())
ITEMS = set("""
    beach_net brass_changing_partition brass_directory_board brass_directory_post
    brass_pool_railing brass_pool_window brass_vine_trellis floating_lotus_lantern flume_large
    glazed_pool_planter sun_parasol sun_parasol_open
""".split())
# Only the small inserts are drawn at 32 px/block. Their frames stay at 16.
INSERTS = {
    "directory": {"#symbols"}, "brass_directory_board": {"#symbols"},
    "entry": {"#dial"}, "ice": {"#badge"}, "cabana": {"#eye", "#sign"},
}
# Color and state wrappers supplied by gradle/pool-resources.gradle or block datagen.
WRAPPERS = {
    ("glasshouse", "pane"): "glasshouse/clear",
    ("pool_sign", "front"): "sign/right", ("pool_sign", "reverse"): "sign/left",
    ("gallery", "front"): "gallery/duck_race_0", ("gallery", "contact"): "gallery/contact",
    ("gallery", "count"): "gallery/race_roll_0",
}
# Width, height and normal axes, and which side uses the upper coordinate.
SIDES = {
    "north": (0, 1, 2, 0), "south": (0, 1, 2, 1), "east": (2, 1, 0, 1),
    "west": (2, 1, 0, 0), "up": (0, 2, 1, 1), "down": (0, 2, 1, 0),
}


def geometry(element, direction):
    bounds = element["from"], element["to"]
    u, v, normal, high = SIDES[direction]
    p = bounds[0].copy()
    p[normal] = bounds[high][normal]
    points = []
    for i, j in ((0, 0), (1, 0), (1, 1), (0, 1)):
        p[u], p[v] = bounds[i][u], bounds[j][v]
        points.append(tuple(p))
    if direction in ("east", "up", "north"):
        points.reverse()
    rotation = element.get("rotation")
    if rotation:
        axis = "xyz".index(rotation["axis"])
        origin = rotation["origin"]
        angle = math.radians(rotation["angle"])
        if rotation.get("rescale"):
            # Minecraft rescales only axes perpendicular to the rotation axis.
            scale = 1 / math.cos(angle)
            points = [tuple(o + (n - o) * (1 if i == axis else scale)
                            for i, (o, n) in enumerate(zip(origin, point))) for point in points]
        points = [rotate(point, origin, (X, Y, Z)[axis], angle) for point in points]
    return points


def close_planes(mesh):
    """Flag nonzero separations below 1/16 of a model pixel on JSON overlays.

    This is a clearance warning for small decals, separate from actual coplanarity.
    OBJ parts can have intentionally close parallel surfaces inside the casting.
    """
    sides = defaultdict(list)
    for label, points, _ in mesh.faces:
        normal = unit(cross(sub(points[1], points[0]), sub(points[2], points[0])))
        distance = dot(normal, points[0])
        planes = sides[tuple(round(n, 5) for n in normal)]
        for other, level, polygon in planes:
            if .00001 < abs(distance - level) < 1 / 16 - .00001 and overlaps(points, polygon, normal):
                yield label, other, abs(distance - level)
        planes.append((label, distance, points))


def selected(key):
    kind, family, *_ = key.split("/")
    if kind == "item":
        return family in ITEMS or family.startswith("micro_")
    return kind == "block" and (family in FAMILIES or family in BLOCKS)


def scale_for(key, texture):
    # MicroWaterparkBakedModel places each model in one cell of a 3x3x3 block.
    if key.startswith(("block/micro/", "item/micro_")):
        return 2 / 3
    return 2 if texture in INSERTS.get(key.split("/")[1], ()) else 1


def read(path):
    return json.loads(path.read_text(encoding="utf-8"))


class Audit:
    def __init__(self, assets, create):
        self.assets = assets
        self.create = create
        self.models = {}
        self.aliases = defaultdict(set)
        self.stats = Counter()
        root = assets / "models"
        for path in sorted(root.rglob("*.json")):
            key = path.relative_to(root).with_suffix("").as_posix()
            if not selected(key):
                continue
            model = read(path)
            self.models[key] = model
            parent = model.get("parent", "").removeprefix(NS)
            for name, value in model.get("textures", {}).items():
                self.aliases[parent, name].add(value)

    @lru_cache(None)
    def width(self, texture):
        if texture.startswith(NS):
            path = self.assets / "textures" / (texture.removeprefix(NS) + ".png")
            with path.open("rb") as f:
                header = f.read(24)
        elif texture.startswith("create:") and self.create:
            header = self.create.read("assets/create/textures/" + texture.removeprefix("create:") + ".png")
        elif texture.startswith(("minecraft:", "create:")):
            # Stock assets used here. Pass --create-jar to verify the installed version.
            return 32 if texture in ("create:block/pipes", "create:block/cogwheel") else 16
        else:
            raise ValueError(f"Unresolved texture {texture}")
        return struct.unpack(">I", header[16:20])[0]

    @lru_cache(None)
    def sprite(self, key, texture):
        if not texture.startswith("#"):
            return self.width(texture)
        name = texture[1:]
        value = self.models[key].get("textures", {}).get(name)
        if value:
            return self.sprite(key, value)
        choices = self.aliases[key, name]
        if not choices:
            return self.width(NS + "block/pool/" + WRAPPERS[key.split("/")[1], name])
        sizes = {self.width(t) for t in choices}
        if len(sizes) != 1:
            raise ValueError(f"Inconsistent sprite sizes for {key} {texture}: {sizes}")
        return sizes.pop()

    def model(self, key, model):
        mesh = Mesh()
        for i, element in enumerate(model["elements"]):
            for direction, face in element["faces"].items():
                points = geometry(element, direction)
                lengths = [math.dist(points[i], points[i + 1]) for i in (0, 1)]
                if min(lengths) < 1e-6:
                    continue
                if face.get("rotation", 0) % 180:
                    lengths.reverse()
                texture = face["texture"]
                width = self.sprite(key, texture)
                scale = scale_for(key, texture)
                uv = face.get("uv")
                if uv is None:
                    axes = SIDES[direction][:2]
                    spans = [element["to"][a] - element["from"][a] for a in axes]
                else:
                    spans = [abs(uv[d] - uv[d + 2]) for d in (0, 1)]
                invalid = uv and (min(uv) < -1e-5 or max(uv) > 16.00001)
                if invalid or any(abs(a * width / 16 - b * scale) > .0001 for a, b in zip(spans, lengths)):
                    self.problem("UV", key, f"{i}.{direction} {texture} {uv} at {width}px")
                mesh.faces.append((f"{i}.{direction}", points, None))
        return mesh

    def obj(self, key, model):
        vertices, coords, mesh = [], [], Mesh()
        scale = scale_for(key, "")
        path = self.assets / model["model"].removeprefix(NS)
        for n, line in enumerate(path.read_text().splitlines(), 1):
            parts = line.split()
            if not parts:
                continue
            if parts[0] == "v":
                vertices.append(tuple(16 * float(x) for x in parts[1:4]))
            if parts[0] == "vt":
                coords.append(tuple(float(x) for x in parts[1:3]))
            if parts[0] == "usemtl":
                slot = "panels" if parts[1] == "paint" else parts[1]
                width = self.sprite(key, "#" + slot)
            if parts[0] == "f":
                indices = [p.split("/") for p in parts[1:]]
                points = [vertices[int(p[0]) - 1] for p in indices]
                uv = [coords[int(p[1]) - 1] for p in indices]
                if any(abs(math.dist(points[i], points[j]) * scale - math.dist(uv[i], uv[j]) * width) > .001
                       for i, j in combinations(range(len(points)), 2)):
                    self.problem("UV", key, f"OBJ line {n}")
                mesh.faces.append((str(n), points, uv))
        return mesh

    def problem(self, kind, key, detail):
        self.stats[kind] += 1
        if self.stats[kind] <= 4:
            print(kind, key, detail)

    def run(self):
        meshes = {}
        for key, m in self.models.items():
            if "elements" in m:
                mesh = self.model(key, m)
                self.stats.update(json=1, json_faces=len(mesh.faces))
                for a, b, gap in close_planes(mesh):
                    self.problem("clearance", key, f"{a} / {b} gap={gap:.3f}")
            elif m.get("loader") == "neoforge:obj":
                mesh = self.obj(key, m)
                self.stats.update(obj=1, obj_faces=len(mesh.faces))
            else:
                continue
            meshes[key] = mesh
            for a, b, *_ in planar_intersections(mesh):
                self.problem("overlap", key, f"{a} / {b}")
        for a, b, x, u, y in pairs(self.assets, self.models, meshes):
            self.stats["combinations"] += 1
            combined = Mesh()
            for group, name, pitch, yaw in (("A", a, x, y), ("B", b, u, 0)):
                for label, points, coords in meshes[name].faces:
                    for turn, axis in ((pitch, X), (yaw, Y)):
                        if turn:
                            points = [rotate(p, (8, 8, 8), axis, math.radians(-turn)) for p in points]
                    combined.faces.append((group + label, points, coords))
            if "elements" in self.models[a] and "elements" in self.models[b]:
                for lhs, rhs, gap in close_planes(combined):
                    if lhs[0] != rhs[0]:
                        self.problem("clearance", f"{a} + {b}", f"{lhs} / {rhs} gap={gap:.3f}")
            for lhs, rhs, *_ in planar_intersections(combined):
                if lhs[0] != rhs[0]:
                    self.problem("shared", f"{a} + {b}", f"{lhs} / {rhs}")
        # Generated pane models use a four-by-four mask atlas.
        if self.width(NS + "block/pool/terrace/window") != 4 * 16:
            self.problem("atlas", "terrace/window", "expected 16px cells")
        for name in ("json", "json_faces", "obj", "obj_faces", "combinations", "UV", "overlap", "shared", "clearance", "atlas"):
            print(f"{name}={self.stats[name]}", end=" ")
        print()
        return any(self.stats[k] for k in ("UV", "overlap", "shared", "clearance", "atlas"))


def micro_pairs():
    # MicroPartDef.forEachShell and MicroWaterparkRenderer assemble these at
    # runtime. Only compare layers allowed to share a cell or port.
    def assembly(*slots):
        for left, right in combinations(slots, 2):
            for (a, x, y), (b, u, v) in product(left, right):
                yield ('block/micro/' + a, 'block/micro/' + b, x, u, (y-v)%360)
    for a, b in [('wheel_frame','wheel_rotor'), ('nozzle','nozzle_rim'), ('bucket_frame','bucket_drum'),
                 ('pump_body','pump_rotor'), ('valve_body','valve_handle'), ('creative_pump_body','creative_pump_rotor')]:
        yield 'block/micro/' + a, 'block/micro/' + b, 0, 0, 0
    faces = [(0, turn) for turn in range(0, 360, 90)]
    yield from assembly([('flume_core', 0, 0)], *[[(part, x, y) for part in ('flume_wall', 'flume_arm')] for x, y in faces])
    pipes = faces + [(90,0), (270,0)]
    yield from assembly([('pipe_core', 0, 0)], *[[(part, x, y)] for x, y in pipes for part in ('pipe_arm','pipe_flange')])
    edges = [[('spillway_' + face + '_' + link, 0, 0) for link in ('flume', 'pipe', 'wall', 'join')
              if link != 'join' or face != 'back'] for face in ('left','right','back')]
    yield from assembly([('spillway', 0, 0)], [('spillway_up_pipe', 0, 0)], [('spillway_down_pipe', 0, 0)], *edges)


def pairs(assets, models, meshes):
    """Deduplicate equivalent rotations and skip mutually exclusive multipart layers."""
    def layers(part):
        choices = part["apply"]
        for spec in choices if isinstance(choices, list) else [choices]:
            key = spec["model"].removeprefix(NS)
            while key in models and key not in meshes:
                key = models[key].get("parent", "").removeprefix(NS)
            if key in meshes:
                yield key, spec.get("x", 0), spec.get("y", 0)

    seen = set(micro_pairs())
    for path in sorted((assets / "blockstates").glob("*.json")):
        for a, b in combinations(read(path).get("multipart", ()), 2):
            left, right = a.get("when", {}), b.get("when", {})
            if any(set(str(left[k]).split("|")).isdisjoint(str(right[k]).split("|"))
                   for k in left.keys() & right.keys()):
                continue
            for (p, x, y), (q, u, v) in product(layers(a), layers(b)):
                seen.add((p, q, x, u, (y - v) % 360))
    for key in meshes:
        if key + "_moving" in meshes:
            seen.add((key, key + "_moving", 0, 0, 0))
    return sorted(seen)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--assets", type=Path, default=ASSET)
    parser.add_argument("--create-jar", type=Path)
    args = parser.parse_args()
    create = zipfile.ZipFile(args.create_jar) if args.create_jar else None
    try:
        raise SystemExit(Audit(args.assets, create).run())
    finally:
        if create:
            create.close()
