"""Read Java 1.21.1 overworld region entries without loading or modifying worlds."""

import hashlib
import io
import math
import re
import zlib
from functools import lru_cache
from pathlib import Path

import nbtlib as n
import numpy as np

LOW = -4
HIGH = 19
MC_VERSION = 3955
SKY = "SkyLight"
BLOCK = "BlockLight"
AIR = ("minecraft:air", "minecraft:cave_air", "minecraft:void_air")
HALF_LIGHT = ("Y", SKY, BLOCK)


def check(condition, message):
    if not condition:
        raise ValueError(message)


def serialize(c):
    b = io.BytesIO()
    c.write(b)
    return b.getvalue()


def parse(data):
    b = io.BytesIO(data)
    c = n.File.parse(b)
    check(b.tell() == len(data), "trailing NBT")
    return c


def sha(data):
    return hashlib.sha256(data).hexdigest()


def locate(root):
    root = Path(root)
    return root / "region" if (root / "region").is_dir() else root


class Region:
    def __init__(self, path, only=None):
        self.path = Path(path)
        rx, rz = map(int, re.fullmatch(r"r\.(-?\d+)\.(-?\d+)\.mca", self.path.name).groups())
        self.base = (rx * 32, rz * 32)
        self.data = self.path.read_bytes()
        length = len(self.data)
        check(length >= 8192 and length % 4096 == 0, "invalid MCA length")
        self.entries = {}
        used = bytearray(length // 4096)
        for i in range(1024):
            p = i * 4
            sector = int.from_bytes(self.data[p : p + 3], "big")
            count = self.data[p + 3]
            if sector == count == 0 or only is not None and i not in only:
                continue
            check(sector >= 2 and count > 0 and (sector + count) * 4096 <= length, "invalid MCA sector")
            check(not any(used[sector : sector + count]), "overlapping sectors")
            used[sector : sector + count] = bytes([1]) * count
            start = sector * 4096
            size = int.from_bytes(self.data[start : start + 4], "big")
            check(1 < size <= count * 4096 - 4, "invalid MCA payload size")
            self.entries[i] = (start, size + 4)

    def pos(self, i):
        return self.base[0] + i % 32, self.base[1] + i // 32

    def encoded(self, i):
        start, len_ = self.entries[i]
        return self.data[start : start + len_]

    def uncompressed(self, i):
        record = self.encoded(i)
        kind = record[4]
        if kind == 3:
            return record[5:]
        check(kind in (1, 2), "unsupported MCA compression or external chunk")
        decoder = zlib.decompressobj(31 if kind == 1 else 15)
        decoded = decoder.decompress(record[5:], 16 * 1024 * 1024)
        check(decoder.eof and not decoder.unused_data, "bad compressed chunk")
        return decoded

    def chunk(self, i):
        return parse(self.uncompressed(i))


def rawfiles(root):
    paths = sorted(locate(root).glob("r.*.*.mca"))
    check(paths, "missing source region files")
    return paths


def pairs(raw, warm):
    for path in rawfiles(raw):
        a = Region(path)
        dest = locate(warm) / path.name
        b = Region(dest, a.entries) if dest.exists() else None
        yield a, b


def sectionmap(c):
    out = {}
    for sec in c["sections"]:
        y = int(sec["Y"])
        check(y not in out and LOW - 1 <= y <= HIGH + 1, "bad section Y")
        out[y] = sec
    return out


@lru_cache(None)
def shifts(bits):
    return np.arange(64 // bits, dtype=np.uint64) * bits


def unpack(data, count, bits):
    check(
        isinstance(data, n.LongArray) and len(data) == math.ceil(count / (64 // bits)),
        "bad number of packed longs",
    )
    vals = np.asarray(data, dtype=np.uint64).reshape(-1, 1)
    return ((vals >> shifts(bits)) & ((1 << bits) - 1)).reshape(-1)[:count].astype(np.int32)


def pal(block_state):
    return str(block_state["Name"]), tuple(
        sorted((str(k), str(v)) for k, v in block_state.get("Properties", {}).items())
    )


def states(s):
    if not s or "block_states" not in s:
        return [(AIR[0], ())], None
    container = s["block_states"]
    p = list(map(pal, container["palette"]))
    check(1 <= len(p) <= 4096, "invalid palette length")
    if len(p) == 1:
        return p, None
    data = unpack(container["data"], 4096, max(4, (len(p) - 1).bit_length()))
    check(data.max() < len(p), "invalid palette index")
    return p, data


def changes(a, b):
    ap, ai = states(a)
    bp, bi = states(b)
    if ai is None and bi is None:
        yield ap[0], bp[0], 4096
    elif bi is None:
        for j, x in enumerate(np.bincount(ai)):
            if x:
                yield ap[j], bp[0], int(x)
    elif ai is None:
        for j, x in enumerate(np.bincount(bi)):
            if x:
                yield ap[0], bp[j], int(x)
    else:
        pairs = np.bincount(ai * len(bp) + bi)
        for i in np.flatnonzero(pairs):
            yield ap[i // len(bp)], bp[i % len(bp)], int(pairs[i])
