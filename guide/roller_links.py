#!/usr/bin/env python3
"""Read the saved loading dependencies of an existing Waterparked world shaft.

Use a closed copy of one dimension. Tested with Minecraft 1.21.1 and Sable 2.0.3.
Only named region and Sable files are read. No files are written or changed.
"""

import argparse
from io import BytesIO
from math import isfinite
from pathlib import Path
import re
import struct
import sys
from uuid import UUID
import zlib

LIMIT = 32 * 1024 * 1024
SHAFT = "create_waterparked:roller_hinge_shaft"
REGION = re.compile(r"r\.(-?\d+)\.(-?\d+)\.slvlr")
NUMBERS = {1: "b", 2: "h", 3: "i", 4: "q", 5: "f", 6: "d"}


def nbt(raw):
    """Decode a named NBT compound. All field names and IDs examined are ASCII."""
    stream = BytesIO(raw)
    budget = 500_000

    def read(size):
        if not 0 <= size <= len(raw) - stream.tell():
            raise ValueError("Invalid field length")
        return stream.read(size)

    def number(fmt):
        return struct.unpack(">" + fmt, read(struct.calcsize(">" + fmt)))[0]

    def string():
        return read(number("H")).decode("utf-8", "replace")

    def items():
        count = number("i")
        if not 0 <= count <= min(budget, len(raw) - stream.tell()):
            raise ValueError("Invalid or excessive item count")
        return range(count)

    def decode(tag, depth):
        nonlocal budget
        budget -= 1
        if depth > 96 or budget < 0:
            raise ValueError("NBT size or depth limit reached")
        if tag in NUMBERS:
            return number(NUMBERS[tag])
        if tag == 7:
            return read(number("i"))
        if tag == 8:
            return string()
        if tag == 9:
            kind = number("b")
            return [decode(kind, depth + 1) for _ in items()]
        if tag == 10:
            result = {}
            while kind := number("b"):
                name = string()
                if name in result:
                    raise ValueError("Repeated NBT key")
                result[name] = decode(kind, depth + 1)
            return result
        if tag in (11, 12):
            kind = 3 if tag == 11 else 4
            return [decode(kind, depth + 1) for _ in items()]
        raise ValueError("Unsupported NBT tag")

    if number("b") != 10:
        raise ValueError("No NBT root compound")
    string()
    return decode(10, 0)


def open_file(path):
    if path.is_symlink() or not path.is_file():
        raise ValueError("Missing or unrecognized file " + path.name)
    return path.open("rb")


def record(file, slot, stride=4096):
    if not 0 <= slot < 1024:
        raise ValueError("Unsupported slot index")
    file.seek(slot * 4)
    ref = file.read(4)
    if len(ref) != 4:
        raise ValueError("Incomplete index")
    offset = int.from_bytes(ref[:3], "big") * stride
    if not offset:
        return None
    file.seek(offset)
    size, kind = struct.unpack(">IB", file.read(5))
    if not 1 < size <= LIMIT:
        raise ValueError("Unsupported record length")
    data = file.read(size - 1)
    if len(data) != size - 1:
        raise ValueError("Incomplete record")
    if kind in (0, 1, 2):
        decoder = zlib.decompressobj(31 if kind in (0, 1) else 15)
        data = decoder.decompress(data, LIMIT + 1)
        if not decoder.eof or len(data) > LIMIT:
            raise ValueError("Incomplete or oversized record")
    elif kind != 3:
        raise ValueError("Unsupported compression or external storage")
    return nbt(data)


def identifier(words):
    if not isinstance(words, list) or len(words) != 4 or any(type(k) is not int for k in words):
        raise ValueError("Malformed UUID")
    return UUID(bytes=struct.pack(">4i", *words))


def shaft_at(root, pos):
    x, _, z = pos
    path = root / "region" / f"r.{x // 512}.{z // 512}.mca"
    with open_file(path) as regions:
        chunk = record(regions, x // 16 % 32 + 32 * (z // 16 % 32))
    if not chunk or (chunk.get("xPos"), chunk.get("zPos")) != (x // 16, z // 16):
        raise ValueError("Shaft chunk unavailable")
    found = [be for be in chunk.get("block_entities", [])
             if tuple(be.get(k) for k in "xyz") == pos and be.get("id") == SHAFT]
    if len(found) != 1 or not found[0].get("RunId"):
        raise ValueError("No linked shaft at the specified block")
    return UUID(found[0]["RunId"])


def saved_rows(root):
    """Follow active pointers, ignoring free slots left by old saves."""
    rows = {}
    folder = root / "sublevels"
    for path in sorted(folder.glob("r.*.slvlr")):
        match = REGION.fullmatch(path.name)
        if not match:
            continue
        rx, rz = map(int, match.groups())
        with open_file(path) as index:
            for slot in range(1024):
                page = record(index, slot, 128)
                if not page:
                    continue
                for ref in page.get("pointers", []):
                    body_path = folder / f"{path.stem}.{(ref >> 16) & 65535}.slvls"
                    with open_file(body_path) as f:
                        body = record(f, ref & 65535)
                    if not body:
                        raise ValueError("Missing sublevel record")
                    hinge = body.get("user_data", {}).get("waterparked_hinge")
                    if not hinge or not hinge.get("WorldShaftInstalled"):
                        continue
                    run = identifier(body["uuid"])
                    if run in rows or str(run) != hinge.get("UUID"):
                        raise ValueError("Duplicate or inconsistent run identifier")
                    pivot = tuple(hinge["WorldPivot"])
                    if len(pivot) != 3 or any(type(k) is not int for k in pivot):
                        raise ValueError("Invalid shaft coordinates")
                    saved = body.get("loading_dependencies", [])
                    links = {identifier(other) for other in saved}
                    if not isinstance(saved, list) or len(links) != len(saved) or run in links:
                        raise ValueError("Invalid dependency list")
                    bounds = body["world_bounds"]
                    limits = [(bounds["min" + axis], bounds["max" + axis]) for axis in "XYZ"]
                    if not all(isfinite(a) and isfinite(b) and a <= b for a, b in limits):
                        raise ValueError("Invalid saved bounds")
                    zero = all(a == b == 0 for a, b in limits)
                    rows[run] = (pivot, links, zero, bool(hinge.get("ReturnPending")),
                                 (rx * 32 + slot % 32, rz * 32 + slot // 32))
    return rows


def diagnose(root, pos):
    if any((root / d).is_symlink() or not (root / d).is_dir() for d in ("region", "sublevels")):
        raise ValueError("Choose a dimension copy containing region and sublevels")
    source = shaft_at(root, pos)
    rows = saved_rows(root)
    if source not in rows or rows[source][0] != pos or rows[source][3]:
        raise ValueError("Shaft and its saved controller disagree")
    peers = rows[source][1]
    group = peers | {source}
    answers = []
    for key in [source, *sorted(peers)]:
        if key not in rows:
            raise ValueError("A dependency is missing or belongs to another device")
        pivot, links, zero, pending, page = rows[key]
        if links != group - {key} or page != rows[source][4]:
            raise ValueError("Links or index pages are inconsistent")
        if not pending and shaft_at(root, pivot) != key:
            raise ValueError("A linked shaft has changed")
        answers.append((pivot, key, zero, pending))
    return answers


def main():
    parser = argparse.ArgumentParser(description="在已关闭的存档副本中检查滚道连接。Inspect roller links in a closed dimension copy.")
    parser.add_argument("copy", type=Path, help="含 region 和 sublevels 的目录。Folder with region and sublevels")
    parser.add_argument("block", metavar="N", type=int, nargs=3, help="原传动杆的方块坐标。Existing world shaft X Y Z")
    parser.add_argument("--en", action="store_true", help="English output")
    args = parser.parse_args()
    def local(zh, en):
        return en if args.en else zh
    try:
        answers = diagnose(args.copy, tuple(args.block))
    except (OSError, KeyError, TypeError, ValueError, AttributeError, OverflowError, struct.error, zlib.error) as exc:
        print(local("无法确认滚道连接。请保留存档与日志。", "Inconclusive. Preserve the save and logs."), exc, file=sys.stderr)
        return 2
    if len(answers) == 1:
        print(local("这条滚道没有保存的加载依赖。", "No saved loading dependencies for this shaft."))
    else:
        print(local("发现互相关联的滚道记录。", "Found mutually linked roller records."))
    for pivot, key, zero, pending in answers:
        kind = local("等待复位的原位置", "Pending return at former site") if pending else local("传动杆", "Shaft")
        label = local("范围全零", "all-zero bounds") if zero else local("范围非全零", "nonzero bounds")
        print(kind, *pivot, label, key)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
