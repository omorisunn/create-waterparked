"""Conservation check on real saved transport data, never mutates the inspected save."""

import argparse
import io
import json
import zlib
from collections import Counter
from functools import lru_cache
from pathlib import Path

import nbtlib as n


def packed(t):
    x, y, z = t
    val = ((x & 0x3FFFFFF) << 38) | ((z & 0x3FFFFFF) << 12) | (y & 4095)
    return val if val < 1 << 63 else val - (1 << 64)


@lru_cache(maxsize=4)
def region(file):
    return file.read_bytes() if file.exists() else b""


def chunk(directory, x, z):
    raw = region(directory / f"r.{x >> 5}.{z >> 5}.mca")
    i = 4 * ((x & 31) + 32 * (z & 31))
    offset = int.from_bytes(raw[i : i + 3], "big") * 4096
    if not offset:
        return {}
    count = int.from_bytes(raw[offset : offset + 4], "big")
    assert raw[offset + 4] == 2, "not zlib"
    return n.File.parse(io.BytesIO(zlib.decompress(raw[offset + 5 : offset + 4 + count])))


def audit(world, require_output=False):
    region.cache_clear()  # The same path can be saved again between inspections.
    score = json.loads((world / "tidal-show.json").read_bytes())
    lines = [m for m in score["stations"] if m["kind"] == "freight"]
    reg = world / "region"
    wanted = set(tuple(line[k]) for line in lines for k in ["start", "end"])
    chunks = {(x >> 4, z >> 4) for x, y, z in wanted}
    bes, wet, pumps = {}, set(), set()
    for x, z in chunks:
        for be in chunk(reg, x, z).get("block_entities", ()):
            p = tuple(int(be[k]) for k in "xyz")
            if p in wanted:
                bes[p] = be
            if be["id"] == "create_waterparked:waterslide_anchor":
                fluid = be.get("WaterTank", {}).get("Fluid", {})
                if fluid.get("id") == "minecraft:water" and int(fluid.get("amount", 0)) > 0:
                    wet.add(packed(p))
            if be["id"] == "create_waterparked:creative_pump":
                if be.get("Selected", {}).get("id") == "minecraft:water":
                    pumps.add(packed((p[0], p[1] + 1, p[2])))
    cargo = world / "data/create_waterparked_slide_cargo.dat"
    ledger = n.load(cargo)["data"] if cargo.exists() else {}
    transit = Counter()
    stack = Counter()
    live = Counter()
    bad = []
    if not lines or len(wanted) != 2 * len(lines):
        bad.append(("station count", len(lines), len(wanted)))
    branches = set()
    by_host = {packed(line["start"]): line["item"] for line in lines}
    for row in ledger.get("Parcels", ()):
        h = int(row["Host"])
        if int(row.get("Orphan", 0)):
            live["orphan"] += 1
        if int(row.get("Isolated", 0)):
            live["isolated"] += 1
        if abs(float(row.get("V", 0.0))) > 0.0001:
            live["moving"] += 1
        if by_host.get(h) != row["Stack"]["id"]:
            bad.append(("unknown", h))
        transit[h] += int(row["Stack"]["count"])
    for i, line in enumerate(lines):
        h = packed(line["start"])
        for k in ["start", "end"]:
            p = tuple(line[k])
            if p not in bes:
                bad.append(("missing", i, k))
                continue
            t = bes[p]
            if int(t.get("BindingRev", 0)) != packed(p) or t.get("Site") != "INTERIOR":
                bad.append(("binding", i, k))
            if k == "start":
                # The two slopes of a pipe run in opposite primary directions.
                side = "CurveA" if line["length"] > 0 else "CurveB"
                branches.add((int(t.get(side, 0)), side))
            elif int(t.get("PortOutput", -1)) != 6:
                bad.append(("non-passive", i))
            if int(t.get("PortFault", 0)):
                bad.append(("fault", i, k))
            for item in t.get("PortBuffer", {}).get("Items", ()):
                if item["id"] != line["item"]:
                    bad.append(("foreign", i, item["id"]))
                stack[h] += int(item["count"])
        if stack[h] + transit[h] != abs(line["length"]):
            bad.append(("reserve", i, stack[h], transit[h]))
    crowns = {anchor for anchor, _ in branches}
    missing = len(crowns - pumps)
    dry = len(crowns - wet)
    if len(branches) != len(lines) or len(crowns) * 2 != len(lines):
        bad.append(("unpaired supply", len(crowns)))
    if missing or dry:
        bad.append(("missing pumps", missing, "dry crowns", dry))
    if live["orphan"] or live["isolated"]:
        bad.append(("stranded", live["orphan"], live["isolated"]))
    drops = Counter()
    if (world / "entities").exists():
        for x in range(75, 83):
            for z in range(1, 25):
                for ent in chunk(world / "entities", x, z).get("Entities", ()):
                    if ent["id"] == "minecraft:item":
                        drops[str(ent["Item"]["id"])] += int(ent["Item"]["count"])
    dispatched = int(ledger.get("NextId", 1)) - 1
    # Each delivery in this isolated workshop debits one real item. A removed
    # parcel only counts as returned when every route still balances.
    returns = dispatched - len(ledger.get("Parcels", ())) if not bad and not drops else None
    if require_output and not (returns and returns > 0):
        bad.append(("no verified returns",))
    summary = dict(
        world=world.name,
        ports=len(bes),
        lines=len(lines),
        supply_pumps=len(crowns) - missing,
        wet_crowns=len(crowns) - dry,
        active_lines=len(transit),
        total_dispatched=dispatched,
        inferred_returns=returns,
        reserves=sum(stack.values()),
        in_transit=sum(transit.values()),
        counts=live,
        drops=drops,
        errors=bad,
        total=sum(stack.values()) + sum(transit.values()),
    )
    print(json.dumps(summary, indent=2))
    return summary


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("world", type=Path)
    parser.add_argument("--require-output", action="store_true", help="Require a completed trip after play")
    args = parser.parse_args()
    result = audit(args.world, args.require_output)
    raise SystemExit(1 if result["errors"] or result["drops"] else 0)
