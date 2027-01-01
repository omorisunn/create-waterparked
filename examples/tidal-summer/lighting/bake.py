#!/usr/bin/env python3
"""Copy native MC 1.21.1 lighting into a fresh region-only staging directory.
Source and donor worlds remain read-only. No world metadata or actors are copied.
"""

import argparse
import json
import time
import zlib
from collections import Counter
from dataclasses import dataclass
from functools import lru_cache
from pathlib import Path

import nbtlib as n
import numpy as np
from chunks import (
    AIR,
    BLOCK,
    HIGH,
    LOW,
    MC_VERSION,
    SKY,
    Region,
    changes,
    check,
    locate,
    pairs,
    parse,
    rawfiles,
    sectionmap,
    serialize,
    states,
    unpack,
)

BASE = Path(__file__).resolve().parent
DEFAULTS = json.loads((BASE / "implicit-defaults.json").read_bytes())
HEIGHT = ("WORLD_SURFACE", "OCEAN_FLOOR", "MOTION_BLOCKING", "MOTION_BLOCKING_NO_LEAVES")
ANCHOR = "create_waterparked:waterslide_anchor"
MARKER = "create:fake_track"
LIGHT = (SKY, BLOCK)
FULL = "full"
ONLY = "light_only"
KEEP = "unchanged"


def coords(c, pos):
    check((int(c["xPos"]), int(c["zPos"])) == pos, "coordinate_mismatch")
    check(int(c["yPos"]) == LOW and int(c["DataVersion"]) == MC_VERSION, "wrong_dimension_or_version")
    check(c["Status"] == "minecraft:full", "not_full")
    check(isinstance(c["sections"], n.List), "bad_sections")


def inspect_light(c, sec):
    check(isinstance(c.get("isLightOn"), n.Byte) and int(c["isLightOn"]) == 1, "not_lit")
    result = {}
    has_sky = False
    for y, s in sec.items():
        check(isinstance(s["Y"], n.Byte), "bad_section_y")
        for k in LIGHT:
            if k not in s:
                continue
            value = s[k]
            check(isinstance(value, n.ByteArray) and len(value) == 2048, "invalid_light_array")
            result[y, k] = value.tobytes()
            if k == SKY and not has_sky:
                has_sky = bool(np.any(np.asarray(value)))
    # These structures are outdoors and above a stone foundation. Darkness in a
    # single section and omitted zero BlockLight are valid, never invent arrays.
    check(has_sky, "missing_sky")
    return result


def require_lit_sections(chunk, pos):
    """A partial bake is useful for diagnosis but cannot be shipped or cached."""
    try:
        sections = sectionmap(chunk)
        inspect_light(chunk, sections)
    except ValueError as exc:
        raise ValueError(
            f"Invalid lighting in chunk {pos} ({exc}). Check unchanged chunks in bake-report.json."
        ) from exc
    return sections


def surface(sect):
    out = np.zeros(256, dtype=np.int32)
    for y in sorted(sect, reverse=True):
        if y < LOW or y > HIGH:
            continue
        pal, ids = states(sect[y])
        nonair = np.array([state[0] not in AIR for state in pal], dtype=bool)
        if not nonair.any():
            continue
        top = (y - LOW + 1) * 16
        if nonair.all():
            out[out == 0] = top
            break
        filled = nonair[ids].reshape(16, 256)
        cols = (out == 0) & filled.any(axis=0)
        out[cols] = top - filled[::-1].argmax(axis=0)[cols]
        if out.all():
            break
    return out


def inspect_height(c, sec):
    h = c.get("Heightmaps")
    check(isinstance(h, n.Compound) and set(h) == set(HEIGHT), "incomplete_heightmaps")
    v = {}
    for k in HEIGHT:
        check(isinstance(h[k], n.LongArray) and len(h[k]) == 37, "bad_height_array")
        v[k] = unpack(h[k], 256, 9)
        check(v[k].max() <= 384, "invalid_height")
    check(np.array_equal(v["WORLD_SURFACE"], surface(sec)), "world_surface_mismatch")
    check(all(np.all(v[k] <= v["WORLD_SURFACE"]) for k in HEIGHT[1:]), "inconsistent_heightmaps")
    return {k: h[k].tobytes() for k in HEIGHT}


@lru_cache(maxsize=32768)
def equivalent(p, w):
    if p == w:
        return "same"
    name, props = p
    new, nprops = w
    if name != new:
        # FakeTrackBlock is non-occluding, non-emissive, empty geometry. Only
        # replacing air or a still water source by the same fluid is accepted.
        if new == MARKER:
            if p == ("minecraft:air", ()) and nprops == (("waterlogged", "false"),):
                return "dry_marker"
            if (
                name == "minecraft:water"
                and props in ((), (("level", "0"),))
                and nprops == (("waterlogged", "true"),)
            ):
                return "wet_marker"
        return "block_changed"
    # NBT authored by the map compiler omits default properties. The allowlist
    # is pinned by block ID and property, never inferred from this donor.
    a = dict(props)
    b = dict(nprops)
    if any(k not in b for k in a):
        return "explicit_property_missing"
    anchor = False
    for k, v in b.items():
        if a.get(k, DEFAULTS.get(name, {}).get(k)) == v:
            continue
        if name == ANCHOR and k == "track_connected" and k not in a and v == "true":
            anchor = True
            continue
        return "state_changed"
    return "anchor_connected" if anchor else "same"


def compare(src, warm):
    variants = Counter()
    for y in set(src) | set(warm):
        for p, w, ncells in changes(src.get(y), warm.get(y)):
            mode = equivalent(p, w)
            if mode == "same":
                continue
            if mode not in ("dry_marker", "wet_marker", "anchor_connected"):
                return mode, (p, w), variants
            variants[mode] += ncells
    return (ONLY if variants else FULL), None, variants


def transplant(c, source, mode):
    check(mode in (FULL, ONLY), "unexpected bake mode")
    raw = sectionmap(c)
    warm = sectionmap(source)
    # Import no donor tag other than the four explicitly allowed fields.
    if mode == FULL:
        c["Heightmaps"] = n.Compound({k: source["Heightmaps"][k] for k in HEIGHT})
    c["isLightOn"] = n.Byte(1)
    for s in raw.values():
        for k in LIGHT:
            s.pop(k, None)
    added = 0
    for y in sorted(warm):
        s = warm[y]
        if not any(k in s for k in LIGHT):
            continue
        if y not in raw:
            dest = n.Compound(Y=n.Byte(y))
            # ChunkSerializer accepts a section containing only Y and light. Never
            # import the warm section's block_states, palette or biome container.
            where = next(
                (i for i, entry in enumerate(c["sections"]) if int(entry["Y"]) > y), len(c["sections"])
            )
            c["sections"].insert(where, dest)
            raw[y] = dest
            added += 1
        for k in LIGHT:
            if k in s:
                raw[y][k] = s[k]
    return added


def compress(c):
    body = zlib.compress(serialize(c), 5)
    check(len(body) + 5 <= 255 * 4096, "chunk_too_big")
    return (len(body) + 1).to_bytes(4, "big") + b"\x02" + body


@dataclass
class Choice:
    raw: bytes
    output: bytes = None
    mode: str = KEEP
    why: str = ""
    added: int = 0
    sky: int = 0
    block: int = 0


def plan(raw, warm, markers):
    choices = {}
    conflicts = {}
    changes_seen = Counter()
    chunktypes = Counter()
    for a, b in pairs(raw, warm):
        for i in a.entries:
            pos = a.pos(i)
            choice = Choice(a.encoded(i))
            choices[pos] = choice
            # Fail closed on a malformed source. Never rewrite undecodable raw NBT.
            raw_nbt = a.uncompressed(i)
            c = parse(raw_nbt)
            coords(c, pos)
            src = sectionmap(c)
            check(serialize(c) == raw_nbt, "source_not_lossless " + str(pos))
            if b is None or i not in b.entries:
                choice.why = "missing_donor"
                continue
            try:
                donor = b.chunk(i)
                coords(donor, pos)
                sec = sectionmap(donor)
                mode, diff, variants = compare(src, sec)
                if diff is not None:
                    conflicts[pos] = diff
                    choice.why = mode
                    continue
                changes_seen.update(variants)
                for k in variants:
                    chunktypes[k] += 1
                if mode == ONLY and not markers:
                    choice.why = "transient_track"
                    continue
                arrays = inspect_light(donor, sec)
                if mode == FULL:
                    inspect_height(donor, src)
                choice.added = transplant(c, donor, mode)
                choice.output = compress(c)
                choice.mode = mode
                choice.sky = sum(k == SKY for y, k in arrays)
                choice.block = len(arrays) - choice.sky
            except (ValueError, KeyError, TypeError, IndexError, EOFError, zlib.error, OverflowError) as e:
                choice.why = str(e)[:72] or type(e).__name__
    # Real geometric changes can affect horizontal skylight and blocklight up
    # to 15 blocks away, including through a corner. Drop the neighboring ring.
    for x, z in conflicts:
        for dx in (-1, 0, 1):
            for dz in (-1, 0, 1):
                neighbor = choices.get((x + dx, z + dz))
                if neighbor and neighbor.mode != KEEP:
                    neighbor.why = "changed_neighbor"
                    neighbor.mode = KEEP
                    neighbor.output = None
    return choices, conflicts, changes_seen, chunktypes


def write_region(region, choices, target):
    # Rebuild exactly the occupied original slots. The timestamp table also
    # comes verbatim from the raw map. No donor chunks outside the source.
    with (target / region.path.name).open("xb") as f:
        header = bytearray(region.data[:8192])
        f.write(header)
        for i in region.entries:
            choice = choices[region.pos(i)]
            record = choice.output if choice.mode != KEEP else choice.raw
            check(choice.raw == region.encoded(i), "Source region changed during bake")
            start = f.tell() // 4096
            nsectors = (len(record) + 4095) // 4096
            check(1 <= nsectors <= 255, "unsupported external MCA entry")
            header[i * 4 : i * 4 + 4] = start.to_bytes(3, "big") + bytes([nsectors])
            f.write(record)
            f.write(bytes(4096 * nsectors - len(record)))
        f.seek(0)
        f.write(header)


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("raw", type=Path)
    p.add_argument("warm", type=Path)
    p.add_argument("new", type=Path)
    p.add_argument(
        "--transparent-tracks",
        action="store_true",
        help="Equivalent transient markers and connection flags get light only, never heightmaps.",
    )
    args = p.parse_args()
    start = time.monotonic()
    raw, warm, new = (v.resolve() for v in (args.raw, args.warm, args.new))
    check(new.is_relative_to(BASE) and new != BASE, "Create NEW inside " + str(BASE))
    check(not new.exists() and not args.new.is_symlink(), "NEW must not already exist")
    check(locate(raw).resolve() != locate(warm).resolve(), "source and donor must differ")
    check(not new.is_relative_to(raw) and not new.is_relative_to(warm), "NEW must be outside input folders")
    check(locate(warm).is_dir(), "missing donor region folder")
    choices, conflicts, variants, types = plan(raw, warm, args.transparent_tracks)
    modes = Counter(q.mode for q in choices.values())
    reasons = Counter(q.why for q in choices.values() if q.mode == KEEP)
    counts = Counter()
    for item in choices.values():
        if item.mode == KEEP:
            continue
        counts.update(sky=item.sky, block=item.block, added_sections=item.added)
    print("Planned", len(choices), dict(modes), dict(reasons), dict(counts), flush=True)
    check(modes[FULL] + modes[ONLY] > 0, "No matching lit chunks; refusing to emit an unbaked stage")
    target = new / "region"
    new.mkdir(exist_ok=False)
    target.mkdir()
    marker = new / ".incomplete"
    marker.touch(exist_ok=False)
    for f in rawfiles(raw):
        write_region(Region(f), choices, target)
    from verify_bake import verify

    verified = verify(raw, warm, new, args.transparent_tracks)
    check(verified["modes"] == dict(modes), "verification mode counts disagree")
    check(verified["lights"] == dict(counts), "verification light counts disagree")
    problems = [[x, z, q.why] for (x, z), q in sorted(choices.items()) if q.mode == KEEP]
    report = dict(
        input=raw.name,
        donor=warm.name,
        transparent_tracks=args.transparent_tracks,
        counts=dict(modes),
        unchanged_reasons=dict(reasons),
        transient_blocks=dict(variants),
        transient_chunks=dict(types),
        lights=dict(counts),
        verified=verified,
        conflict_examples=[[x, z, diff] for (x, z), diff in sorted(conflicts.items())][:32],
        unchanged=problems,
        elapsed_seconds=round(time.monotonic() - start, 2),
    )
    with (new / "bake-report.json").open("x", encoding="utf-8") as f:
        json.dump(report, f, indent=1, ensure_ascii=False)
        f.write("\n")
    marker.unlink()
    print(
        "Verified",
        verified["chunks"],
        "chunks,",
        verified["bytes"],
        "bytes in",
        report["elapsed_seconds"],
        "s",
        flush=True,
    )
    print(target, flush=True)


if __name__ == "__main__":
    main()
