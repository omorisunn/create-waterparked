#!/usr/bin/env python3
"""Reopen staged region bytes, prove only validated light and height tags changed."""

import argparse
import hashlib
import json
import zlib
from collections import Counter
from pathlib import Path

from bake import FULL, KEEP, LIGHT, ONLY, compare, coords, inspect_height, inspect_light
from chunks import (
    HALF_LIGHT,
    SKY,
    Region,
    check,
    locate,
    pairs,
    rawfiles,
    sectionmap,
    serialize,
)


def normalized(c, original_y, mode):
    c.pop("isLightOn", None)
    if mode == FULL:
        c.pop("Heightmaps", None)
    for i in range(len(c["sections"]) - 1, -1, -1):
        s = c["sections"][i]
        if int(s["Y"]) not in original_y:
            check(set(s).issubset(HALF_LIGHT) and len(s) > 1, "Unexpected non-light section")
            del c["sections"][i]
        else:
            for k in LIGHT:
                s.pop(k, None)
    return serialize(c)


def verify(raw, warm, new, tracks=False):
    check(
        {p.name for p in rawfiles(raw)} == {p.name for p in locate(new).iterdir()},
        "extra or missing output regions",
    )
    totals = Counter()
    modes = Counter()
    size = 0
    rawsize = 0
    digest = hashlib.sha256()
    regions = 0
    affected = set()
    conflicts = set()
    for a, b in pairs(raw, warm):
        out = Region(locate(new) / a.path.name)
        regions += 1
        check(out.entries.keys() == a.entries.keys(), "output slots differ")
        check(out.data[4096:8192] == a.data[4096:8192], "timestamp mutations")
        size += len(out.data)
        rawsize += len(a.data)
        digest.update(out.path.name.encode() + b"\0")
        digest.update(out.data)
        for i in a.entries:
            pos = a.pos(i)
            if out.encoded(i) == a.encoded(i):
                modes[KEEP] += 1
                if b and i in b.entries:
                    try:
                        op = b.chunk(i)
                        coords(op, pos)
                        if compare(sectionmap(a.chunk(i)), sectionmap(op))[1] is not None:
                            conflicts.add(pos)
                    except (
                        ValueError,
                        KeyError,
                        TypeError,
                        IndexError,
                        EOFError,
                        zlib.error,
                        OverflowError,
                    ):
                        pass
                continue
            c = a.chunk(i)
            donor = b.chunk(i)
            actual = out.chunk(i)
            for t in (c, donor, actual):
                coords(t, pos)
            source = sectionmap(c)
            dark = sectionmap(donor)
            lit = sectionmap(actual)
            mode, diff, _ = compare(source, dark)
            check(
                not diff and (mode == FULL or tracks and mode == ONLY),
                "mismatched warm state at " + str(pos),
            )
            source_y = set(source)
            extra = set(lit) - source_y
            check(source_y <= set(lit), "lost raw sections at " + str(pos))
            lights = inspect_light(donor, dark)
            check(inspect_light(actual, lit) == lights, "light bytes differ at " + str(pos))
            check(
                extra == {y for y, k in lights} - source_y,
                "incorrect light-only section list at " + str(pos),
            )
            count = sum(k == SKY for y, k in lights)
            totals.update(added_sections=len(extra), sky=count, block=len(lights) - count)
            if mode == FULL:
                check(
                    inspect_height(actual, source) == inspect_height(donor, source),
                    "height bytes differ at " + str(pos),
                )
            # A serialized equality test preserves tag ordering and numeric widths in
            # raw entities, every block palette, every state index, biomes and ticks.
            check(
                normalized(c, source_y, mode) == normalized(actual, source_y, mode),
                "raw content changed at " + str(pos),
            )
            modes[mode] += 1
            affected.add(pos)
    for x, z in conflicts:
        for dx in (-1, 0, 1):
            for dz in (-1, 0, 1):
                check((x + dx, z + dz) not in affected, "transplanted lighting touches a changed neighbor")
    return dict(
        regions=regions,
        chunks=sum(modes.values()),
        modes=dict(modes),
        lights=dict(totals),
        bytes=size,
        raw_bytes=rawsize,
        sha256=digest.hexdigest(),
        extra_chunks=0,
        unauthorized_nbt_changes=0,
        light_mismatches=0,
        height_mismatches=0,
    )


if __name__ == "__main__":
    arg = argparse.ArgumentParser(description=__doc__)
    for name in ("raw", "warm", "staged"):
        arg.add_argument(name, type=Path)
    arg.add_argument("--transparent-tracks", action="store_true")
    args = arg.parse_args()
    print(json.dumps(verify(args.raw, args.warm, args.staged, args.transparent_tracks), indent=2))
