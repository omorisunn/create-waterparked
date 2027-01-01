"""Store and reapply the verified lighting of an identical generated map.

The cache has one NBT file per chunk. It contains the hashes of the source
and result, skylight, block light and optional height arrays only.
Changes to any block or block entity invalidate the complete cache.
"""

import shutil
from argparse import ArgumentParser
from collections import Counter
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

import nbtlib as n
from bake import (
    FULL,
    LIGHT,
    ONLY,
    Choice,
    compress,
    coords,
    inspect_height,
    require_lit_sections,
    transplant,
    write_region,
)
from chunks import (
    Region,
    check,
    locate,
    pairs,
    parse,
    rawfiles,
    sectionmap,
    serialize,
    sha,
)


def extract(raw, lit, pos):
    """Reconstruct and compare each chunk before accepting it as a source."""
    before = parse(raw)
    after = parse(lit)
    coords(before, pos)
    coords(after, pos)
    info = n.File(
        {
            "raw": n.String(sha(raw)),
            "lit": n.String(sha(lit)),
            # Partial bakes can leave unlit chunks. Keep the staged flag.
            "isLightOn": after.get("isLightOn", n.Byte(0)),
            "sections": n.List[n.Compound]([]),
        }
    )
    if "Heightmaps" in after:
        info["Heightmaps"] = after["Heightmaps"]
    for section in after["sections"]:
        if any(k in section for k in LIGHT):
            info["sections"].append(n.Compound({k: section[k] for k in ("Y", *LIGHT) if k in section}))
    apply_to_chunk(raw, info, pos)
    return info


def apply_to_chunk(raw, info, pos):
    check(sha(raw) == str(info["raw"]), f"World has changed at {pos}. Rebuild the lighting.")
    chunk = parse(raw)
    coords(chunk, pos)
    require_lit_sections(info, pos)
    mode = FULL if "Heightmaps" in info else ONLY
    if mode == FULL:
        inspect_height(info, sectionmap(chunk))
    transplant(chunk, info, mode)
    check(sha(serialize(chunk)) == str(info["lit"]), f"Lit chunk differs at {pos}")
    return chunk, mode


def key(pos):
    return f"lit/{pos[0]}.{pos[1]}.nbt"


def freeze(raw, lit, cache):
    check(not cache.exists(), "Choose a new cache path")
    check(locate(raw).resolve() != locate(lit).resolve(), "Supply two separate worlds")
    check({p.name for p in rawfiles(raw)} == {p.name for p in rawfiles(lit)}, "Region sets differ")
    count = 0
    with TemporaryDirectory(dir=cache.parent) as tmp:
        artifact = Path(tmp) / "lights.zip"
        with ZipFile(artifact, "x") as out:
            for src, staged in pairs(raw, lit):
                check(staged and set(src.entries) == set(staged.entries), "Chunk sets differ")
                for slot in sorted(src.entries):
                    pos = src.pos(slot)
                    data = extract(src.uncompressed(slot), staged.uncompressed(slot), pos)
                    entry = ZipInfo(key(pos), (2026, 1, 1, 0, 0, 0))
                    entry.create_system = 3
                    entry.external_attr = 0o100644 << 16
                    out.writestr(entry, serialize(data), compress_type=ZIP_DEFLATED, compresslevel=6)
                    count += 1
        artifact.rename(cache)
    print(f"Cached lighting for {count} chunks in {cache}")


def restore(raw, cache, world):
    check(not world.exists() and not world.is_symlink(), "Choose a new output folder")
    check(not world.resolve().is_relative_to(raw.resolve()), "Output must be outside the raw world")
    check((raw / "tidal-show.json").is_file(), "Use a pristine allstage.py world")
    totals = Counter()
    world.parent.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=world.parent) as tmp, ZipFile(cache) as lights:
        out = Path(tmp) / "show"
        (out / "region").mkdir(parents=True)
        for path in rawfiles(raw):
            src = Region(path)
            choices = {}
            for slot in sorted(src.entries):
                pos = src.pos(slot)
                member = lights.getinfo(key(pos))
                check(member.file_size < 256 * 1024, "Oversized light record")
                info = parse(lights.read(member))
                chunk, mode = apply_to_chunk(src.uncompressed(slot), info, pos)
                choices[pos] = Choice(src.encoded(slot), compress(chunk), mode)
                totals[mode] += 1
            write_region(src, choices, out / "region")
        check(sum(totals.values()) == len(lights.infolist()), "Cached chunk count differs")
        # The vanilla forced-chunk list is part of the pristine water circuit.
        # Never copy the other saved data that a donor game creates here.
        for name in ("level.dat", "icon.png", "tidal-show.json", "data/chunks.dat",
                     "serverconfig/create_waterparked-server.toml"):
            (out / name).parent.mkdir(exist_ok=True)
            shutil.copyfile(raw / name, out / name)
        out.rename(world)
    print(f"Restored {world} {dict(totals)}")


def main():
    parser = ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="mode", required=True)
    for op, fields in (("freeze", ("raw", "lit", "cache")), ("restore", ("raw", "cache", "world"))):
        command = sub.add_parser(op)
        for field in fields:
            command.add_argument(field, type=Path)
    args = parser.parse_args()
    if args.mode == "freeze":
        freeze(args.raw, args.lit, args.cache)
    else:
        restore(args.raw, args.cache, args.world)


if __name__ == "__main__":
    main()
