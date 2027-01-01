"""One-take map compiler for Minecraft Java 1.21.1. No world editors required."""

import gzip
import io
import math
import zlib
from collections import defaultdict
from functools import lru_cache
from pathlib import Path

import nbtlib as n
import numpy as np
from nbtlib import Byte as B
from nbtlib import Compound as C
from nbtlib import Double as D
from nbtlib import Float as F
from nbtlib import Int as I
from nbtlib import IntArray as IA
from nbtlib import List as ListTag
from nbtlib import Long as L
from nbtlib import LongArray as LA
from nbtlib import String as S

from handbook import DEPENDENCIES, PARK_VERSION, TITLE
from stage_api import root

MOD = "create_waterparked:"


def packed(p):
    x, y, z = map(int, p)
    q = (x & 0x3FFFFFF) << 38 | (z & 0x3FFFFFF) << 12 | (y & 4095)
    return q if q < 1 << 63 else q - (1 << 64)


def name(b):
    return b if ":" in b else "minecraft:" + b


@lru_cache(None)
def tag(b):
    if "[" in b:
        key, v = b.split("[", 1)
        assert v.endswith("]"), b
        data = dict(k.split("=", 1) for k in v[:-1].split(","))
        return C(Name=S(name(key)), Properties=C({k: S(a) for k, a in data.items()}))
    return C(Name=S(name(b)))


def label(c):
    return str(c["Name"]) + (
        "[" + ",".join(f"{k}={v}" for k, v in c["Properties"].items()) + "]" if "Properties" in c else ""
    )


def int3(p):
    return IA([int(x) for x in p])


def vec(p):
    return C(V=ListTag[D](list(map(float, p))))


def add(a, b):
    return tuple(x + y for x, y in zip(a, b))


def sub(a, b):
    return tuple(x - y for x, y in zip(a, b))


def mul(p, k):
    return tuple(x * k for x in p)


def norm(p):
    return math.sqrt(sum(q * q for q in p))


def unit(p):
    return mul(p, 1.0 / max(1e-10, norm(p)))


def cross(a, b):
    return np.cross(a, b).tolist()


def center(p):
    return add(p, (0.5, 0.5, 0.5))


def cbezier(p, q, u, v, h1, h2, t):
    a, b = add(p, mul(u, h1)), sub(q, mul(v, h2))
    z = 1 - t
    return tuple(
        x * z**3 + 3 * a1 * z * z * t + 3 * b1 * z * t * t + y * t**3 for x, y, a1, b1 in zip(p, q, a, b)
    )


def straight(p, q):
    return unit(sub(q, p))


def makepath(raw):
    if not raw:
        return []
    points = raw[0]["points"][:1]
    meta = []
    for seg in raw:
        assert points[-1] == seg["points"][0], (points[-1], seg["points"][0])
        points.extend(seg["points"][1:])
        meta.extend([seg] * (len(seg["points"]) - 1))
    tangents = []
    for i, p in enumerate(points):
        a = straight(points[i - 1], p) if i else None
        b = straight(p, points[i + 1]) if i + 1 < len(points) else None
        # A gap has no rail. The two physical lips are independent, even
        # when the display artwork spans the whole canyon.
        if i and meta[i-1]["kind"] in ("flight", "transfer") and b:
            a = None
        if i < len(meta) and meta[i]["kind"] in ("flight", "transfer") and a:
            b = None
        if not a or not b:
            tangents.append(a or b)
        else:
            tangents.append(unit(add(a, b)))
    for i, m in enumerate(meta):
        if "lip" in m:
            tangents[i] = unit(m["lip"])
        if m.get("portal"):
            tangents[i] = tangents[i + 1] = straight(points[i], points[i + 1])
    result = []
    for i, m in enumerate(meta):
        p, q = points[i : i + 2]
        u, v = tangents[i : i + 2]
        dist = math.dist(p, q)
        if norm(u) < 0.3 or norm(v) < 0.3 or dist < 0.05:
            raise ValueError(("bad edge", m, p, q))
        h1 = h2 = dist / 3.0
        result.append(dict(p=p, q=q, u=u, v=v, h1=h1, h2=h2, meta=m))
    return result


def section_blocks(table, names):
    flat = table.reshape(-1)
    assert flat.size == 4096
    if flat.max() == 0:
        return None
    if flat.max() == flat.min():
        codes = [int(flat[0])]
        reverse = None
    else:
        codes, reverse = np.unique(flat, return_inverse=True)
    out = C(palette=ListTag[C]([tag(names[int(v)]) for v in codes]))
    if reverse is not None:
        bits = max(4, (len(codes) - 1).bit_length())
        out["data"] = palette_longs(reverse, bits)
    return out


@lru_cache(None)
def shifts(bits):
    return np.arange(64 // bits, dtype=np.uint64) * bits


def palette_longs(data, bits):
    nper = 64 // bits
    vals = np.zeros((len(data) + nper - 1) // nper * nper, dtype=np.uint64)
    vals[: len(data)] = data
    longs = np.bitwise_or.reduce(vals.reshape((-1, nper)) << shifts(bits), axis=1)
    return LA(longs.view("int64"))


class Regions:
    def __init__(self):
        self.chunks = defaultdict(dict)

    def add(self, x, z, data):
        reg = self.chunks[x >> 5, z >> 5]
        idx = (x % 32) + 32 * (z % 32)
        if idx in reg:
            raise ValueError(("colliding chunks", x, z))
        stream = io.BytesIO()
        n.File(data).write(stream)
        payload = zlib.compress(stream.getvalue(), 5)
        reg[idx] = payload

    def save(self, folder):
        folder.mkdir(parents=True, exist_ok=True)
        for (rx, rz), items in self.chunks.items():
            target = folder / f"r.{rx}.{rz}.mca"
            with target.open("wb") as f:
                offsets = bytearray(8192)
                f.write(offsets)
                for i, payload in sorted(items.items()):
                    offset = f.tell() // 4096
                    sectors = (len(payload) + 5 + 4095) // 4096
                    assert 1 <= sectors <= 255
                    offsets[i * 4 : i * 4 + 4] = offset.to_bytes(3, "big") + bytes([sectors])
                    f.write(
                        (len(payload) + 1).to_bytes(4, "big")
                        + bytes([2])
                        + payload
                        + bytes(4096 * sectors - len(payload) - 5)
                    )
                f.seek(0)
                f.write(offsets)


def level_info(title, start, yaw, pitch):
    # Clean 1.21.1 baseline created by the map lab, inventory and pose specified explicitly.
    world = n.load(root / "seed/level.dat")
    for entry in world["fml"]["LoadingModList"]:
        if str(entry["ModId"]) == "create_waterparked":
            entry["ModVersion"] = S(PARK_VERSION)
    world["fml"]["LoadingModList"].append(C(ModId=S("tidalshow"), ModVersion=S(DEPENDENCIES["versionId"])))
    dat = world["Data"]
    dat["WorldGenSettings"]["dimensions"]["minecraft:overworld"]["generator"]["settings"][
        "structure_overrides"
    ] = ListTag[S]([])

    for key in ("WanderingTraderId", "CustomBossEvents", "ScheduledEvents"):
        dat.pop(key, None)
    dat.update(
        LevelName=S(title),
        GameType=I(2),
        allowCommands=B(1),
        SpawnX=I(math.floor(start[0])),
        SpawnY=I(round(start[1])),
        SpawnZ=I(math.floor(start[2])),
        SpawnAngle=F(yaw),
        DayTime=L(4400),
        Time=L(1000),
        LastPlayed=L(0),
        raining=B(0),
        thundering=B(0),
        clearWeatherTime=I(200000000),
        Difficulty=B(0),
    )
    dat["GameRules"].update(
        {
            k: S("false")
            for k in (
                "doDaylightCycle",
                "doWeatherCycle",
                "doFireTick",
                "doMobSpawning",
                "doTraderSpawning",
                "doPatrolSpawning",
                "drowningDamage",
                "fallDamage",
                "mobGriefing",
                "showDeathMessages",
                "sendCommandFeedback",
                "commandBlockOutput",
                "logAdminCommands",
                "announceAdvancements",
                "doMobLoot",
                "doInsomnia",
                "doWardenSpawning",
                "spectatorsGenerateChunks",
            )
        }
    )
    dat["GameRules"].update(
        randomTickSpeed=S("0"),
        spawnRadius=S("0"),
        doImmediateRespawn=S("true"),
        keepInventory=S("true"),
        spectatorsGenerateChunks=S("true"),
    )
    p = dat["Player"]
    for k in (
        "UUID",
        "Dimension",
        "LastDeathLocation",
        "Tags",
        "RootVehicle",
        "ShoulderEntityLeft",
        "ShoulderEntityRight",
        "Motion",
        "active_effects",
        "Attributes",
        "attributes",
        "EnderItems",
        "SpawnX",
        "SpawnZ",
        "SpawnY",
        "PortalCooldown",
        "NeoForgeData",
        "SelectedItem",
    ):
        p.pop(k, None)
    p.pop("recipeBook", None)
    p.update(
        playerGameType=I(2),
        previousPlayerGameType=I(2),
        Dimension=S("minecraft:overworld"),
        Pos=ListTag[D](start),
        Motion=ListTag[D]([0.0, 0.0, 0.0]),
        Rotation=ListTag[F]([yaw, pitch]),
        OnGround=B(1),
        XpP=F(0),
        XpLevel=I(0),
        XpTotal=I(0),
        FallDistance=F(0),
        Air=n.Short(300),
        Health=F(20),
        Inventory=ListTag[C]([]),
        EnderItems=ListTag[C]([]),
        SelectedItemSlot=I(0),
        abilities=C(
            invulnerable=B(0),
            flying=B(0),
            mayfly=B(0),
            instabuild=B(0),
            mayBuild=B(0),
            walkSpeed=F(0.1),
            flySpeed=F(0.05),
        ),
    )
    return world


def output_world(folder, regions, start, yaw=-71, pitch=5, title=TITLE):
    folder = Path(folder)
    folder.mkdir(exist_ok=True, parents=True)
    regions.save(folder / "region")
    level = level_info(title, start, yaw, pitch)
    out = io.BytesIO()
    level.write(out)
    (folder / "icon.png").write_bytes((root / "seed/icon.png").read_bytes())
    (folder / "level.dat").write_bytes(gzip.compress(out.getvalue(), mtime=0))
    print(
        "Exported",
        folder.name,
        "regions",
        len(regions.chunks),
        "chunks",
        sum(map(len, regions.chunks.values())),
        flush=True,
    )
