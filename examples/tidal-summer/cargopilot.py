"""Optional Copper Tideworks conversion, applied AFTER machinery.deploy(a).

The single reservoir at the crown of each glass line feeds both slopes.
One closed inventory loop per slope. No precomputed parcel IDs or water fields.
"""

import math

import numpy as np
from nbtlib import Byte as B
from nbtlib import Compound as C
from nbtlib import Float as F
from nbtlib import Int as I
from nbtlib import List as ListTag
from nbtlib import Long as L
from nbtlib import String as S

from course import local_base, pump
from score import trace
from worldbuild import MOD, cbezier, makepath, name, packed

STOCK = 8
_TRIM = {
    "air",
    "light[level=14]",
    "create:brass_casing",
    "create:andesite_casing",
    "create:brass_block",
    "dark_prismarine",
    "waxed_cut_copper",
    "polished_deepslate",
}


def _chunk(pos):
    return pos[0] >> 4, pos[2] >> 4


def _tube_samples(a):
    rows = []
    for lane in a.ways:
        _, points, _ = trace(lane, "parcel", 0.15)
        rows.append(np.column_stack((points, np.full(len(points), lane[0]["meta"]["r"] + 0.4))))
    return np.vstack(rows)


def _host(a, p, edge, t, samples):
    """Mount next to a load-bearing anchor, in its own chunk.

    This also keeps the extractor and the last anchor co-resident when a
    chunk unloads. An orphaned output clamped to a nearby chunk could eject
    the parcel on a free lip before its receiver registered again.
    """
    anchor = a.anchors[p]
    x, y, z = local_base(a.stage, p, edge["meta"])
    at = cbezier(*(edge[k] for k in ("p", "q", "u", "v", "h1", "h2")), t)
    target = np.array(at) - [0.0, 2.8, 0.0]
    near = samples[np.all(np.abs(samples[:, :3] - (x, y, z)) < 6, axis=1)]
    candidates = []
    for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
        q = (x + dx, y, z + dz)
        world = a.at(q)
        if world in a.tiles or _chunk(world) != _chunk(anchor):
            continue
        state = a.stage.get(*q)
        if state not in _TRIM:
            continue
        delta = np.maximum(0.0, np.abs(near[:, :3] - q) - 0.5)
        if np.any((delta * delta).sum(axis=1) < (near[:, 3] + 0.08) ** 2):
            continue
        rank = math.dist(target, q) + (0.0 if state == "air" else 0.5)
        candidates.append((rank, q))
    if not candidates:
        raise ValueError(("no fitting beside anchor", p, at))
    _, q = min(candidates)
    assert math.dist(q, at) < 6
    return q


def _port(a, samples, p, edge, input_side, item):
    source = a.anchors[edge["p"]]
    target = a.anchors[edge["q"]]
    # Keep each nozzle on the first or last straight portion, inset ~1.5 m.
    # CurveT and CurveA/B always follow the PRIMARY Bezier, even on the
    # negative-flow branch.
    inset = min(0.22, 1.55 / math.dist(edge["p"], edge["q"]))
    t = inset if p == edge["p"] else 1 - inset
    q = _host(a, p, edge, t, samples)
    world = a.at(q)
    kind = MOD + ("slide_injector" if input_side else "slide_extractor")
    block = kind + "_attachment"
    items = [] if input_side else [C(Slot=I(0), id=S(name(item)), count=I(STOCK))]
    tile = C(
        id=S(block),
        Type=S(kind),
        Site=S("INTERIOR"),
        BindingRev=L(packed(world)),
        CurveA=L(packed(source)),
        CurveB=L(packed(target)),
        CurveT=F(t),
        WallAngle=F(270.0),
        Data=C(),
        Speed=F(0),
        NeedsSpeedUpdate=B(1),
        PortOutput=I(6),
        PortBuffer=C(Size=I(4), Items=ListTag[C](items)),
        PortFault=B(0),
    )
    a.put(q, block + "[axis=y,powered=false]", tile)
    return world


def install(a):
    """Use before score.compile_score. No effect outside factory or on repetition."""
    s = a.stage
    if s.name != "factory":
        return []
    specs = [row for row in s.special if row[0] == "parcel"]
    if not specs:
        return []
    samples = _tube_samples(a)
    entries = []
    for _, idx, item, nominal in specs:
        rail = s.rails[idx]
        pts = rail["points"]
        edges = makepath([rail])
        assert not rail["ride"] and rail["closed"]
        assert len(pts) in (6, 7) and max(range(len(pts)), key=lambda i: pts[i][1]) == 2
        # Tanks drain while the workshop chunks are loaded, even before the
        # rider arrives. Keep one upward-facing pump directly under each crown.
        head = local_base(s, pts[2], rail)
        assert a.at(head) == a.anchors[pts[2]]
        assert s.get(head[0], head[1] - 1, head[2]) in _TRIM
        pump(a, head)
        # Stored water in a downstream anchor is an unwanted opposing source.
        for i, p in enumerate(pts):
            be = a.tiles[a.anchors[p]]
            be["WaterActive"] = B(i == 2)
            be["WaterTank"] = C(Fluid=C(amount=I(1000), id=S("minecraft:water"))) if i == 2 else C()
            be["WateredCurves"] = ListTag[C](
                [
                    C(Peer=L(packed(a.anchors[pts[k]])), Watered=B(1))
                    for k in (i - 1, i + 1)
                    if 0 <= k < len(pts)
                ]
            )
        for direction in (-1, 1):
            out = 0 if direction < 0 else -1
            feed = _port(a, samples, pts[2], edges[1 if direction < 0 else 2], True, item)
            catch = _port(a, samples, pts[out], edges[out], False, item)
            # Length conveys branch direction and the finite stock ceiling.
            # Speed is the feed interval (ticks), independent of the water speed.
            entries.append(
                dict(
                    kind="freight",
                    start=feed,
                    end=catch,
                    item=name(item),
                    length=direction * STOCK,
                    speed=16 if nominal < 10 else 12,
                )
            )
    s.special[:] = [row for row in s.special if row[0] != "parcel"]
    a.items.extend(entries)
    return entries


if __name__ == "__main__":
    from allstage import create
    from machinery import deploy

    a = create("factory")
    deploy(a)
    pairs = install(a)
    assert len(pairs) == 50 and not install(a)
    assert len({p[k] for p in pairs for k in ("start", "end")}) == 2 * len(pairs)
    assert all(a.tiles[p["end"]]["PortBuffer"]["Items"][0]["count"] == STOCK for p in pairs)
    print("Circuits", len(pairs), "ports", 2 * len(pairs), "finite stock", len(pairs) * STOCK)
