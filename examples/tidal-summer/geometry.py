"""Build genuine Waterparked anchor, shell, water, attachment and scene data."""

import math
from collections import defaultdict
from functools import lru_cache

import numpy as np
from nbtlib import Byte as B
from nbtlib import Compound as C
from nbtlib import Double as D
from nbtlib import Float as F
from nbtlib import Int as I
from nbtlib import List as ListTag
from nbtlib import Long as L
from nbtlib import String as S

import course
from stage_api import Stage, root
from worldbuild import (
    MOD,
    Regions,
    add,
    cbezier,
    center,
    int3,
    makepath,
    mul,
    name,
    output_world,
    packed,
    section_blocks,
    sub,
    tag,
    vec,
)

dirs = ["north", "east", "south", "west"]


def slide_shell(stage, start, rail):
    """Keep the bed continuous. The two flanks use ordinary,
    editable sectors, so glass has exactly the same lip and contact profile."""
    lining = course.PORT_LINING.get((stage, rail.get("portal")))
    bed = name(lining or rail["color"])
    sectors = ListTag[C]()

    def add_sector(block, width=None):
        sector = C(Id=I(len(sectors) + 1), Type=S("AUTO" if width is None else "FIXED"),
                   Material=S("BLOCK" if block else "OPEN"))
        if block:
            sector["Block"] = S(block)
        if width is not None:
            sector["Width"] = F(width)
        sectors.append(sector)

    # The rail axis is 270 degrees down. Keep the 90-degree keel centred
    # on it and replace a single default octagon face on each side.
    glazed = rail["ride"] and start[0] in course.GLAZED.get(stage, ())
    # The flying flume passes above its own lower turn. Preserve the coloured
    # keel and let the rider see through both shoulders and the upper canopy.
    aerial = stage == "skyport"
    windows = rail["ride"] and not rail["closed"] and (bed == "minecraft:white_concrete" or aerial)
    if windows:
        add_sector("tidalshow:observation_glass", 45)
        add_sector(bed, 90)
        add_sector("tidalshow:observation_glass", 45)
    else:
        add_sector(bed)
    if not rail["closed"]:
        canopy = "tidalshow:observation_glass" if aerial else "minecraft:light_blue_stained_glass"
        add_sector(canopy if glazed else None)
    return C(Start=F(180), Sectors=sectors, NextId=I(len(sectors) + 1))


def localrot(p, r):
    x, y, z = p
    return [(x, y, z), (-z - 1, y, x), (-x - 1, y, -z - 1), (z, y, -x - 1)][r % 4]


def rotvec(p, r):
    x, y, z = p
    return [(x, y, z), (-z, y, x), (-x, y, -z), (z, y, -x)][r % 4]


def rdir(d, r):
    return dirs[(dirs.index(d) + r) % 4] if d in dirs else d


@lru_cache(None)
def state_rot(b, r):
    if not r or "[" not in b:
        return b
    id, dev = b.split("[", 1)
    kv = []
    for prop in dev[:-1].split(","):
        k, v = prop.split("=")
        k = rdir(k, r)
        v = rdir(v, r)
        if k in ("axis", "horizontal_axis") and v in "xz" and r % 2:
            v = "z" if v == "x" else "x"
        if k == "rotation":
            v = str((int(v) + 4 * r) % 16)
        if k == "orientation":
            v = "_".join(rdir(i, r) for i in v.split("_"))
        kv.append(k + "=" + v)
    return id + "[" + ",".join(kv) + "]"


def split_portals(s):
    sections = []
    for a in s.path:
        if a["kind"] != "rail":
            sections.append(a)
            continue
        pts = a["points"]
        for p, q in zip(pts, pts[1:]):
            m = dict(a, points=[p, q])
            if s.name == "home":
                if p[0] == 4:
                    m["portal"] = "out"
                if p[0] == 10:
                    m["portal"] = "in"
            elif s.name in ("coastline", "skyport"):
                if p == s.path[0]["points"][0]:
                    m["portal"] = "in"
                if q == s.path[-1]["points"][-1]:
                    m["portal"] = "out"
            else:
                if p[0] == 0:
                    m["portal"] = "in"
                if q[0] == s.length:
                    m["portal"] = "out"
            lips = course.LIPS.get(s.name, {})
            if lip := lips.get(p, lips.get(p[0])):
                m["lip"] = lip
            sections.append(m)
    number = 0
    for i, edge in enumerate(sections):
        if edge["kind"] != "transfer":
            continue
        if not 0 < i < len(sections)-1:
            raise ValueError("Need a curve on each side of a portal")
        number += 1
        for adjacent, side in ((sections[i-1], "out"), (sections[i+1], "in")):
            if not adjacent.get("closed") or "portal" in adjacent:
                raise ValueError(("Not a free, enclosed transfer", s.name, number, side))
            adjacent["portal"] = f"room{number}:{side}"
    return sections


class SetPiece:
    def __init__(self, s, offset=(0, 80, 0), r=0):
        self.stage = s
        self.offset = offset
        self.r = r % 4
        self.tiles = {}
        self.anchors = {}
        self.ports = {}
        self.pairs = []
        self.hero = makepath(split_portals(s))
        self.ways = [self.hero] + [makepath([m]) for m in s.rails if not m.get("ride")]
        self.machines = []
        self.items = []
        self.carved = 0
        self.carved_states = {}
        assert self.offset[0] % 16 == self.offset[1] % 16 == self.offset[2] % 16 == 0

    def at(self, p):
        return add(localrot(p, self.r), self.offset)

    def pt(self, p):
        return add(rotvec(p, self.r), self.offset)

    def put(self, p, state, be=None):
        self.stage.set(*p, state)
        g = self.at(p)
        if be is not None:
            be.update(x=I(g[0]), y=I(g[1]), z=I(g[2]), keepPacked=B(0))
            self.tiles[g] = be
        elif g in self.tiles:
            del self.tiles[g]

    def carve(self, edge):
        s = self.stage
        m = edge["meta"]
        p, q = edge["p"], edge["q"]
        d = math.dist(p, q)
        if m["kind"] != "rail" or not m.get("ride", True):
            return
        r0, r1 = (course.radius(s, end, m) for end in (p, q))
        for j in range(math.ceil(d * 3) + 1):
            t = j / math.ceil(d * 3)
            x, y, z = cbezier(p, q, edge["u"], edge["v"], edge["h1"], edge["h2"], t)
            if s.name == "home" and x < 1.75:
                continue
            # Sweep the shell (0.4 outside the bore) past the corners of solid
            # blocks, including the incline of a plug behind an aperture.
            width = r0 + (r1 - r0) * t + 1.28
            for iy in range(math.ceil(y - width), math.floor(y + width) + 1):
                for iz in range(math.ceil(z - width), math.floor(z + width) + 1):
                    d2 = width * width - (y - iy) ** 2 - (z - iz) ** 2
                    if d2 < 0:
                        continue
                    k = math.sqrt(d2)
                    for ix in range(math.ceil(x - k), math.floor(x + k) + 1):
                        old = s.get(ix, iy, iz)
                        if old in (
                            "air",
                            "minecraft:air",
                            "cave_air",
                            "water",
                            "minecraft:water",
                        ) or old.startswith("water["):
                            continue
                        if any(
                            min(a[0], b[0]) <= ix <= max(a[0], b[0])
                            and min(a[1], b[1]) <= iy <= max(a[1], b[1])
                            and min(a[2], b[2]) <= iz <= max(a[2], b[2])
                            for a, b, _ in s.gates
                        ):
                            continue
                        self.carved_states[ix, iy, iz] = old
                        s.set(ix, iy, iz, "air")
                        self.carved += 1

    def build_rails(self):
        course.submerged_frames(self.stage, self.hero)
        # The two harbour sets are built around their rails. A spherical
        # excavation here would cut the departure planks and track sleepers.
        if self.stage.name not in ("skyport", "coastline"):
            for edge in self.hero:
                self.carve(edge)
        for way in self.ways:
            for edge in way:
                m = edge["meta"]
                if m["kind"] != "rail":
                    continue
                p, q = edge["p"], edge["q"]
                ap, aq = [self.anchor(a, m) for a in (p, q)]
                if "portal" in m:
                    self.ports[m["portal"]] = (ap, aq, edge)
                    if (self.stage.name, m["portal"]) in course.PORT_LINING:
                        for base in (ap, aq):
                            self.tiles[base]["SupportBracketVisible"] = B(0)
                u, v = [rotvec(x, self.r) for x in (edge["u"], edge["v"])]
                starts = [center(self.at(a)) for a in (p, q)]
                poses = [ap, aq]
                axes = [u, mul(v, -1)]
                h = edge["h1"]
                k = edge["h2"]
                for i in (0, 1):
                    pos = poses[i]
                    peer = poses[1 - i]
                    rel = (i, 1 - i)
                    host = self.tiles[pos]

                    def local(v):
                        return sub(v, pos)

                    data = C(
                        Starts=ListTag[C]([vec(local(starts[j])) for j in rel]),
                        Positions=ListTag[C]([C(Pos=int3(local(poses[j]))) for j in rel]),
                        Axes=ListTag[C]([vec(axes[j]) for j in rel]),
                        Normals=ListTag[C]([vec((0.0, 1.0, 0.0)), vec((0.0, 1.0, 0.0))]),
                        Material=S(MOD + "waterslide_track"),
                        Girder=B(0),
                        Primary=B(1 - i),
                    )
                    host["AnchorPeerCurves"].append(
                        C(Bezier=data, Peer=L(packed(peer)), HLo=D(h), HHi=D(k))
                    )
                    host["SectorConfigs"].append(C(
                        Config=slide_shell(self.stage.name, p, m), Peer=L(packed(peer))
                    ))
        for p in self.anchors.values():
            assert 1 <= len(self.tiles[p]["AnchorPeerCurves"]) <= 2, (self.stage.name, p)
        course.install(self)
        local = [k[:-4] for k in self.ports if k.endswith(":out")]
        for key in local:
            src, dst = key + ":out", key + ":in"
            p = self.ports[src][2]["p"]
            pair(self, self, add(p, (0, -8, 0)), src, dst)
        return self

    def seal_walls(self):
        """Store both native anchor records, with identical primary t and angle."""
        from ghost_walls import CAP, plan

        counts = defaultdict(int)
        filled = set()
        for part in plan(self):
            pos = self.at(part.cell)
            a, b = self.anchors[part.p], self.anchors[part.q]
            counts[a, b] += 1
            index = counts[a, b]
            if pos in filled or pos in self.tiles or index > CAP:
                raise ValueError(("Invalid wall infill", self.stage.name, part.cell, index))
            filled.add(pos)
            state = tag(state_rot(part.block, self.r))
            for host, peer in ((a, b), (b, a)):
                entries = self.tiles[host].setdefault("GhostBlocks", ListTag[C]([]))
                entries.append(C(Peer=L(packed(peer)), Id=I(index), Cell=L(packed(pos)),
                                 State=state, Item=C(id=state["Name"], count=I(1)), FixedCell=B(1),
                                 T=F(part.t), Angle=F(part.angle)))
        return len(filled)

    def anchor(self, p, m):
        if p in self.anchors:
            return self.anchors[p]
        radius = course.radius(self.stage, p, m)
        inlet = course.is_inlet(self.stage, p, m)
        a = course.local_base(self.stage, p, m)
        g = self.at(a)
        assert g not in self.tiles, (a, p, g)
        host = C(
            id=S(MOD + "waterslide_anchor"),
            Speed=F(0),
            NeedsSpeedUpdate=B(1),
            Radius=F(radius),
            JointBank=F(0),
            SlideGeometryVersion=I(2),
            SlideFluidVersion=I(1),
            SlideTankVersion=I(1),
            WaterActive=B(bool(inlet)),
            WaterTank=C(Fluid=C(amount=I(1000), id=S("minecraft:water"))) if inlet else C(),
            SupportRevision=L(1),
            SupportBeamVisible=B(1),
            SupportBracketVisible=B(1),
            SupportReceipt=C(),
            SupportBeamMaterial=tag("create:brass_block"),
            SupportBracketMaterial=tag("create:brass_block"),
            AnchorPeerCurves=ListTag[C]([]),
            CurveProfiles=ListTag[C]([]),
            SectorConfigs=ListTag[C]([]),
            WateredCurves=ListTag[C]([]),
        )
        # build_rails verifies that every anchor has at least one peer. Match
        # CoasterAnchorpointBlockEntity's connected state on disk so loading
        # the course doesn't trigger hundreds of Sable block updates.
        self.put(a, MOD + "waterslide_anchor[chain_lift_shaft=false,facing=up,track_connected=true]", host)
        self.anchors[p] = g
        return g

    def export(self, regions):
        s = self.stage
        tiles = defaultdict(list)
        for (x, y, z), be in self.tiles.items():
            tiles[(x >> 4, z >> 4)].append(be)
        corners = [self.at((x, 0, z)) for x in (s.x0, s.x1) for z in (s.z0, s.z1)]
        x0 = min(x[0] for x in corners)
        z0 = min(x[2] for x in corners)
        assert x0 % 16 == 0 and z0 % 16 == 0
        y0 = self.offset[1] + s.y0
        arr = np.rot90(s.data, -self.r, axes=(1, 2))
        names = [state_rot(b, self.r) for b in s.names]
        default = C(palette=ListTag[S]([S("minecraft:plains")]))
        stone = C(palette=ListTag[C]([tag("stone")]))
        bios = defaultdict(list)
        for a, b, biome in s.biomes:
            a = self.at(a)
            b = self.at(b)
            for cz in range(min(a[2], b[2]) >> 4, (max(a[2], b[2]) >> 4) + 1):
                for cx in range(min(a[0], b[0]) >> 4, (max(a[0], b[0]) >> 4) + 1):
                    bios[cx, cz].append(
                        (
                            min(a[1], b[1]) >> 4,
                            max(a[1], b[1]) >> 4,
                            C(palette=ListTag[S]([S(name(biome))])),
                        )
                    )
        for z in range(0, arr.shape[1], 16):
            for x in range(0, arr.shape[2], 16):
                column = arr[:, z : z + 16, x : x + 16]
                if not np.any(column):
                    continue
                cx = (x + x0) >> 4
                cz = (z + z0) >> 4
                sections = ListTag[C]([])
                for y in range(-64, y0, 16):
                    sections.append(C(Y=B(y >> 4), block_states=stone, biomes=default))
                for y in range(0, arr.shape[0], 16):
                    dy = (y + y0) >> 4
                    assert -4 <= dy < 20
                    blocks = section_blocks(column[y : y + 16], names)
                    if not blocks:
                        continue
                    bio = next((c for low, high, c in bios[cx, cz] if low <= dy <= high), default)
                    sections.append(C(Y=B(dy), block_states=blocks, biomes=bio))
                chunk = C(
                    xPos=I(cx),
                    yPos=I(-4),
                    zPos=I(cz),
                    DataVersion=I(3955),
                    Status=S("minecraft:full"),
                    structures=C(starts=C(), References=C()),
                    LastUpdate=L(1000),
                    InhabitedTime=L(0),
                    isLightOn=B(0),
                    sections=sections,
                    block_entities=ListTag[C](tiles.pop((cx, cz), [])),
                    fluid_ticks=ListTag[C]([]),
                    block_ticks=ListTag[C]([]),
                )
                regions.add(cx, cz, chunk)
        assert not tiles, tiles.keys()


def pair(a, b, host=(6, 0, 0), source="out", target="in"):
    src, dst = a.ports[source], b.ports[target]
    if any(a.at(add(host, (j, 0, 0))) in a.tiles for j in range(2)):
        raise ValueError(("Occupied portal bracket", host))
    a.pairs.append((host, source, b, target))
    for i, key in enumerate((src, dst)):
        p = add(host, (i, 0, 0))
        face = 6 if a.r == 0 else {1: 4, 2: 5, 3: 3}[a.r]
        if i:
            face = {6: 5, 5: 6, 3: 4, 4: 3}[face]
        data = C(PortalFace=I(face))
        if not i and "home" in (a.stage.name, b.stage.name):
            # CurveA → CurveB is the riding order on both garden links.
            # Only this source owns the direction, including on the return.
            data["PortalOneWay"] = B(1)
        be = C(
            id=S(MOD + "portal_attachment"),
            Site=S("INTERIOR"),
            Speed=F(0),
            BindingRev=L(packed(a.at(p)) or 1),
            CurveA=L(packed(key[0])),
            CurveB=L(packed(key[1])),
            CurveT=F(0.5),
            WallAngle=F(270),
            Type=S(MOD + "portal"),
            Data=data,
        )
        a.put(p, MOD + "portal_attachment[axis=x,connection=forward]", be)


if __name__ == "__main__":
    from stages.home import SPAWN

    home = SetPiece(Stage("home").build()).build_rails()
    pair(home, home, (6, 0, 0))
    reg = Regions()
    home.export(reg)
    output_world(root / "work/House", reg, home.pt(SPAWN))
    print(home.stage.report(), home.carved)
