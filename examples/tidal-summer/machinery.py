"""Server-side block state and BE data for the mechanical scenes."""

import struct
import uuid

from nbtlib import Byte as B
from nbtlib import Compound as C
from nbtlib import Float as F
from nbtlib import Int as I
from nbtlib import IntArray as IA
from nbtlib import List as ListTag
from nbtlib import Long as L
from nbtlib import String as S

from course import pump
from geometry import dirs, rdir, rotvec
from worldbuild import MOD, add, int3, mul, name, packed


def fountain_delay(stage, pos):
    """Pump offsets in four-tick steps, in the scene's unrotated coordinates."""
    x, y, z = pos
    if stage == "resort":
        if x < 60:  # paired entry arches
            return 0 if x < 40 else 24
        if z == -72:  # promenade
            return 8 * round((x - 253) / 15)
        return 0 if z < 0 else 24
    if stage == "coast":  # race lanes
        return 8 * ((x - 155) // 4)
    if stage == "falls":
        if x < 90:  # wharf
            return 12 * round((x - 33) / 15)
        if x < 120:  # banks beside the main fall
            return 0 if z < 0 else 24
        return 8 * sum(x > gap for gap in (174, 182, 189))
    if stage == "returnway":
        if x >= 180:  # paired stairs
            return 12 * ((y - 15) // 5)
        if abs(x - 159) <= 4 and abs(z + 9) <= 4:  # centre, cross, outer corners
            return 3 * (abs(x - 159) + abs(z + 9))
        if y == 15:  # opposing quays
            return 0 if x < 33 or 100 < x < 127 else 24
        if y == 16:  # four corners of the raised pool
            return (16 if x > 118 else 0) + (8 if z > 10 else 0)
        return 12 * round((y - 32) / 4)
    return 0


def fixture_supply(a, pos, kind):
    """Fit the service inside the brass plinth reserved by each scene."""
    s = a.stage
    seat = add(pos, (0, -1, 0))
    block = s.get(*seat)
    assert block in ("create:brass_block", "create:brass_casing"), (s.name, pos, kind, block)
    assert a.at(seat) not in a.tiles, (s.name, pos, kind, seat)
    if kind == "fountain_nozzle":
        # These pulse in banks. A continuously running pump would fill the
        # reservoir during the rests. Leave the control boxes in their seats.
        a.fountain_delays[a.at(pos)] = fountain_delay(s.name, pos)
        if block == "create:brass_block":
            a.put(seat, "create:copper_casing")
        return

    # Every continuous installation in this park accepts water from below.
    # Direct contact keeps each pump and receiver in the same chunk and
    # avoids pressure propagation through neighbouring water circuits.
    pump(a, pos)
    if s.name == "resort" and kind == "bridge_spout" and pos in ((82, 20, -61), (104, 20, -61)):
        # Bridge the one-block diagonal from the high spouts to the gallery.
        arm = add(seat, (0, 0, -1))
        assert s.get(*arm) == "air" and a.at(arm) not in a.tiles
        a.put(arm, "create:brass_casing")


def install(a):
    s = a.stage
    a.fountain_delays = {}
    for pos, block, face in s.fixtures:
        m, k = block.rsplit("_", 1)
        n = {"medium": 1, "large": 2, "jumbo": 3}[k]
        wheel = m == "splash_wheel"
        spill = m == "flume_spillway"
        simple = m in ("fountain_nozzle", "tipping_bucket", "splash_wheel", "showerhead")
        capacity = (
            n
            * n
            * dict(
                tipping_bucket=2000,
                flume_spillway=1500,
                rocking_trough=500,
                diving_platform=500,
                water_cannon=250,
            ).get(m, 1000)
        )
        be = C(
            id=S(MOD + ("parkwork_wheel" if wheel else "parkwork")),
            # Let the pumps charge the reservoirs from empty.
            Parkwork=IA([0, 0, 0, 0, 0]),
            ParkClock=L(1000),
        )
        if wheel:
            be.update(Speed=F(0), NeedsSpeedUpdate=B(1))
        fixture_supply(a, pos, m)
        suffix = ""
        if m == "fountain_nozzle":
            if face == "up" or (s.name == "resort" and n == 3):
                suffix = ",vertical=true"
            else:
                suffix = ",vertical=false"
        if face not in dirs:
            face = "north"
        turn = dirs.index(face)

        def spdata(cell):
            key = IA(
                struct.unpack(">iiii", uuid.uuid5(uuid.NAMESPACE_URL, "tidal:" + str(a.at(pos))).bytes)
            )
            return C(Version=I(1), Id=key, Rev=L(0), Origin=L(packed(a.at(cell))), Copied=B(0))

        if spill:
            be["SpillwayV1"] = spdata(pos)
            be["SpillwayV1"].update(Left=I(0), Right=I(0), Lost=L(0), Migrating=B(0))
        assert a.at(pos) not in a.tiles, (s.name, block, pos)
        a.put(pos, f"{MOD}{block}[facing={face}{suffix}]", be)
        a.machines.append((a.at(pos), block, capacity))
        if n < 2:
            continue
        for dy in range(2 if wheel or m == "tipping_bucket" else 1):
            for dx in range(-1, 2):
                for dz in range(-1, 2):
                    if dx == dy == dz == 0:
                        continue
                    q = add(pos, (dx, dy, dz))
                    assert a.at(q) not in a.tiles, (
                        s.name,
                        "fixture collision",
                        pos,
                        block,
                        q,
                        a.tiles[a.at(q)]["id"],
                    )
                    gx, gy, gz = rotvec((dx, dy, dz), a.r)
                    if spill:
                        i, _, j = rotvec((dx, dy, dz), -turn)

                        def clip(x):
                            return "full" if n == 3 or x == 0 else ("high" if x < 0 else "low")

                        st = f"{MOD}spillway_cell[facing={face},size={n},clip_x={clip(gx)},clip_z={clip(gz)}]"
                        part = spdata(q)
                        part.update(I=I(i), J=I(j))
                        a.put(q, st, C(id=S(MOD + "spillway_cell"), SpillwayV1=part))
                    else:
                        proxy = "parkwork_proxy" if simple else "fixture_frame"
                        a.put(
                            q,
                            f"{MOD}{proxy}[cell={4 + gx + gz * 3 + gy * 9},half_width={str(n == 2).lower()},flume=false]",
                        )


def deploy(a):
    install(a)
    for msg in a.stage.special:
        op, *args = msg
        if op == "parcel":
            continue
        if op == "deck":
            deck(a, *args)
        elif op == "press":
            press(a, *args)
        elif op == "axle":
            axle(a, *args)
        else:
            raise ValueError(op)


def motor(a, pos, face, rpm, count, stress=0):
    src = a.at(pos)
    axis = rdir(face, a.r)
    scrollValue = rpm * (1 if axis in ("east", "south", "up") else -1)
    network = C(
        Id=L(packed(src)), Size=I(count + 1), Capacity=F(16384 * abs(rpm)), Stress=F(abs(rpm) * stress)
    )
    provider = C(network)
    provider["AddedCapacity"] = F(16384)
    a.put(
        pos,
        "create:creative_motor[facing=" + face + "]",
        C(
            id=S("create:motor"),
            Speed=F(rpm),
            HasAttachedComputer=B(0),
            ScrollValue=I(scrollValue),
            Network=provider,
        ),
    )
    return dict(Network=network, Speed=F(rpm), Source=int3(src))


def deck(a, p, length, face, speed, item):
    dx, _, dz = delta = rotvec((0, 0, -1), dirs.index(face))
    direction = rdir(face, a.r)
    rpm = round(speed * (1 if direction in ("south", "west") else -1))
    pos = add(p, (-1, 0, 0) if dz else (0, 0, -1))
    data = motor(a, pos, "east" if dz else "south", rpm, length, length)
    for j in range(length):
        q = add(p, mul(delta, j))
        controller = j == 0
        tag = C(
            **data,
            id=S(MOD + "roller_conveyor"),
            Controller=int3(a.at(p)),
            Length=I(length),
            Index=I(j),
            IsController=B(controller),
        )
        if controller:
            tag.update(
                Hinge=S("none"),
                HingeSub=S(""),
                HingeLocked=B(1),
                HingeOwned=B(0),
                HingeGravity=B(0),
                HingeFallback=B(0),
                HingeAngle=F(0),
                HingePivotIndex=I(0),
                HingeSwing=F(0),
                Inventory=C(
                    Items=ListTag[C]([]), LoadIds=IA([]), SyncTick=L(0), PositiveOrder=B(1), NextLoadId=L(1)
                ),
            )
        assert a.at(q) not in a.tiles, (q, "roller")
        a.put(q, MOD + "roller_conveyor[facing=" + face + ",hinge=none,waterlogged=false]", tag)
        data = dict(data, Source=int3(a.at(q)))

    # The entire production line runs from blocks, even without a director.
    # A timer fires the dropper into the first roller's item handler. A full
    # deck refuses the transfer, so the ingot stays in the dropper.
    def fit(back, height, state, tile=None):
        q = add(add(p, mul(delta, -back)), (0, height, 0))
        assert a.at(q) not in a.tiles, ("press feeder", q)
        a.put(q, state, tile)

    away = rdir(face, 2)
    # The 64 RPM press has a 30-tick stroke. Pace and stagger the feed so
    # blanks travel all the way to the depot without a stationary tailback.
    period = 32 + max(0, round((104 - speed) / 4))
    phase = 2 + (7 * p[0] + 13 * p[2]) % (period - 10)
    fit(
        2,
        0,
        f"create:pulse_timer[facing={away},inverted=false,powered=false,powering=false]",
        C(id=S("create:pulse_timer"), ScrollValue=I(period), State=I(phase)),
    )
    fit(2, 1, "air")
    fit(2, 2, "shroomlight")
    fit(3, -1, "create:brass_casing")
    fit(3, 0, f"lever[face=floor,facing={away},powered=false]")
    fit(1, 0, f"dropper[facing={face},triggered=false]", C(id=S("minecraft:dropper")))
    fit(1, 1, "hopper[enabled=true,facing=down]", C(id=S("minecraft:hopper")))
    # One standard barrel in, one out. Resetting the ride never replenishes
    # this finite stock or touches a player's edits or remaining products.
    stock = ListTag[C]([C(Slot=B(i), id=S(name(item)), count=I(64)) for i in range(27)])
    fit(1, 2, f"barrel[facing={face},open=false]", C(id=S("minecraft:barrel"), Items=stock))

    a.items.append(
        dict(
            kind="deck",
            start=a.at(p),
            end=a.at(add(p, mul(delta, length - 1))),
            item=name(item),
            length=length,
            speed=speed,
        )
    )


def press(a, p, step=1):
    x, y, z = p
    top = (x, y + 2, z)
    sideways = "north" if step == 1 else "south"
    src = (x, y + 2, z + step)
    data = motor(a, src, sideways, 64 * step, 1, 8)
    a.put(
        top, "create:mechanical_press[facing=" + sideways + "]", C(**data, id=S("create:mechanical_press"))
    )
    a.put(p, "create:depot", C(id=S("create:depot")))

    # Select only the product of this line's Create pressing recipe. Pulling
    # with a plain hopper would remove the blank before the ram came down.
    last = a.at((x, y, z + step))
    (blank,) = (r["item"] for r in a.items if r["kind"] == "deck" and r["end"] == last)
    sheet = {
        "minecraft:copper_ingot": "create:copper_sheet",
        "minecraft:iron_ingot": "create:iron_sheet",
        "minecraft:gold_ingot": "create:golden_sheet",
    }[blank]
    for dy in (1, 2):
        for dz in (0, -step):
            assert a.at((x, y - dy, z + dz)) not in a.tiles, ("press outlet", p)
    a.put(
        (x, y - 1, z),
        "create:smart_chute[powered=false]",
        C(id=S("create:smart_chute"), Filter=C(id=S(sheet), count=I(1)), FilterAmount=I(1), UpTo=B(0)),
    )
    a.put((x, y - 2, z), f"barrel[facing={sideways},open=false]", C(id=S("minecraft:barrel")))
    # A recessed, walkable service step exposes the barrel face at floor level.
    a.put((x, y - 1, z - step), "air")
    if y == 2:
        a.put((x, 0, z - step), "waxed_cut_copper_slab[type=bottom,waterlogged=false]")
    a.items.append(dict(kind="press", start=a.at(p), end=a.at(top), item=blank, length=0, speed=64))


def axle(a, p, axis, speed, parts):
    d = {"x": (1, 0, 0), "y": (0, 1, 0), "z": (0, 0, 1)}[axis]
    direction = {"x": "east", "y": "up", "z": "south"}[axis]
    data = motor(a, p, direction, speed, len(parts), 0)
    for i, block in enumerate(parts):
        q = add(p, mul(d, i + 1))
        kind = "flywheel" if block == "flywheel" else "simple_kinetic"
        a.put(q, "create:" + block + "[axis=" + axis + "]", C(**data, id=S("create:" + kind)))
        data = dict(data, Source=int3(a.at(q)))
