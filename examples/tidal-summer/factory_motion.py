"""Working machinery beside the Copper Tideworks ride, installed after freight."""

from itertools import product
from math import hypot
from typing import NamedTuple

from nbtlib import Compound as C
from nbtlib import Int as I
from nbtlib import String as S

from stages.factory import BAND, BOX, BRASS, COPPER, FIRE, GLOW, LINE, MINT, RIB, TURQ, WHITE
from worldbuild import add


class Wheel(NamedTuple):
    hub: tuple[int, int, int]
    radius: int
    rpm: int
    scoops: bool


# Each drive, including the swept disk, fits in one chunk. Looking along
# the flume (+X), the wheels face the rider and the drive train is behind.
WHEELS = (
    Wheel((50, 10, -6), 4, 13, True),
    Wheel((105, 12, 7), 5, -9, False),
    Wheel((225, 19, 6), 5, -11, True),
    Wheel((370, 12, -10), 4, 16, False),
)
BLOWERS = (((135, 8, -23), 32), ((289, 8, -6), -48))


def _mount(piece, hub, half):
    """Reserve the entire working volume and build a bolted, floor-mounted pier."""
    stage = piece.stage
    x, y, z = hub
    span = range(-half, half + 1)
    for offset in product(range(5), span, span):
        p = add(hub, offset)
        if stage.get(*p) != "air" or piece.at(p) in piece.tiles:
            raise ValueError(("machinery clearance", hub, p))

    def put(dx, dy, dz, block, kind=None, **settings):
        p = (x + dx, y + dy, z + dz)
        if stage.get(*p) != "air" or piece.at(p) in piece.tiles:
            raise ValueError(("occupied machine seat", hub, p))
        tag = C(id=S("create:" + kind), **settings) if kind else None
        piece.put(p, block, tag)

    for dx, dz in product(range(1, 4), range(-2, 3)):
        if stage.get(x + dx, 0, z + dz) in ("air", "water"):
            raise ValueError(("unsupported footing", hub))
        put(dx, 1 - y, dz, BRASS if dx != 2 and abs(dz) == 2 else RIB)
    for h in range(2, y - half - 1):
        put(2, h - y, 0, FIRE if h % 5 == 0 else BAND)
        for side in (-1, 1):
            put(2, h - y, side, BRASS if h % 5 == 0 else TURQ)
    for dz in range(-2, 3):
        put(2, -half - 1, dz, BOX if abs(dz) == 2 else BRASS)
    return put


def _motor(put, dy, dz, rpm):
    # Persist only the dial. A cold motor builds a real network on its first
    # tick. The change from rest triggers MechanicalBearingBlockEntity.assemble
    # and lets Create own the contraption and its save/reload cycle thereafter.
    put(4, dy, dz, "create:creative_motor[facing=west]", "motor", ScrollValue=I(rpm))


def _shaft(put, x, y, z, block="shaft"):
    kind = "flywheel" if block == "flywheel" else "simple_kinetic"
    put(x, y, z, f"create:{block}[axis=x]", kind)


def _runner(put, wheel):
    r = wheel.radius
    put(
        0, 0, 0,
        "create:radial_chassis[axis=x,sticky_north=true,sticky_east=true,sticky_south=true,sticky_west=true]",
        "chassis", ScrollValue=I(r),
    )
    if wheel.scoops:
        # Four swept copper vanes. The index stripe and the pale leading
        # edges make the direction legible even on the short flyover.
        vane = {(1, 0): BRASS, (2, 0): BAND}
        for h in range(2, r):
            vane[h, 1] = MINT
            vane[h, 2] = COPPER
        vane[r, 1] = BRASS
        vane[r, 2] = WHITE
        vane[r - 1, 3] = BRASS
        for i in range(4):
            for (dy, dz), block in vane.items():
                put(0, dy, dz, WHITE if i == 0 and dz == 2 else block)
            vane = {(-dz, dy): block for (dy, dz), block in vane.items()}
    else:
        # A closed brass-tyred flywheel with a single copper counterweight.
        for dy, dz in product(range(-r, r + 1), repeat=2):
            distance = hypot(dy, dz)
            if r - 0.82 <= distance < r + 0.5:
                block = COPPER if dy == r and abs(dz) <= 1 else BRASS
            elif 0 < distance < r and not dy * dz:
                block = BOX if distance == 1 else TURQ
            else:
                continue
            put(0, dy, dz, block)


def _wheel(piece, wheel):
    r = wheel.radius
    put = _mount(piece, wheel.hub, r + 1)
    _runner(put, wheel)
    # The pinion meshes diagonally with the large gear. Its -1/2 ratio
    # sets the requested bearing speed. The far pinion drives a flywheel.
    put(1, 0, 0, "create:mechanical_bearing[facing=west]", "mechanical_bearing")
    _shaft(put, 2, 0, 0, "large_cogwheel")
    for side in (-1, 1):
        _shaft(put, 2, side, -side, "cogwheel")
        _shaft(put, 3, side, -side)
    _motor(put, -1, 1, -2 * wheel.rpm)
    _shaft(put, 4, 1, -1, "flywheel")

    # Fixed lamps illuminate the blades through the annular housing.
    for dy, dz in product(range(-r - 1, r + 2), repeat=2):
        if r - 0.2 <= hypot(dy, dz) < r + 1.5:
            if dy == 0 or dz == 0:
                block = GLOW if max(abs(dy), abs(dz)) == r else BRASS
            else:
                block = COPPER if abs(dy) == abs(dz) else BAND
            put(2, dy, dz, block)
    for dz in range(-r, r + 1):
        put(3, 0, dz, BOX if abs(dz) == r else LINE)
    for h in range(1, r + 1):
        put(3, -h, 0, RIB)
    put(3, -2, 1, BRASS)
    put(4, -2, 1, BOX)


def _blowers(piece, hub, rpm):
    put = _mount(piece, hub, 3)
    # Four independent branches off one main shaft, each stepping up 2:1.
    # Leave one air block between each fan and the glass guard so the
    # current never reaches a passenger or an exposed parcel.
    _motor(put, 0, 0, rpm)
    _shaft(put, 3, 0, 0, "large_cogwheel")
    _shaft(put, 2, 0, 0)
    _shaft(put, 1, 0, 0, "flywheel")
    for u, v in product((-1, 1), repeat=2):
        for dy, dz in ((u, v), (2 * u, v), (2 * u, 2 * v)):
            _shaft(put, 3, dy, dz, "cogwheel")
        put(2, 2 * u, 2 * v, "create:encased_fan[facing=west]", "encased_fan")
        for dx in (1, 2):
            put(dx, 3 * u, 3 * v, TURQ)
    for dy, dz in product(range(-3, 4), repeat=2):
        if max(abs(dy), abs(dz)) == 3:
            put(0, dy, dz, BRASS if abs(dy) == abs(dz) else BAND)
            put(3, dy, dz, COPPER)
        else:
            put(0, dy, dz, "cyan_stained_glass")
    for dz in range(-2, 3):
        put(2, -3, dz, BRASS if not dz else LINE)
    for dy, dz in product((-2, -1, 1, 2), range(-3, 4)):
        put(4, dy, dz, GLOW if abs(dy) == 1 and abs(dz) == 2 else BOX)


def install(piece):
    if piece.stage.name != "factory":
        raise ValueError("Copper Tideworks machinery belongs in the factory")
    for wheel in WHEELS:
        _wheel(piece, wheel)
    for hub, rpm in BLOWERS:
        _blowers(piece, hub, rpm)
