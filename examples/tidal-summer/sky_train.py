"""Harbour shuttle. The unassembled double-ended coach lives in the world save."""

import struct
import uuid
from collections import defaultdict
from math import hypot, sqrt

from nbtlib import Byte as B
from nbtlib import Compound as C
from nbtlib import IntArray as IA
from nbtlib import List as ListTag
from nbtlib import String as S

from stages import coastline
from worldbuild import MOD, int3, vec

RED = "red_concrete"
WHITE = "smooth_quartz"
TEAL = "waxed_oxidized_cut_copper"
TINT = "light_blue_stained_glass"
WOOD = "stripped_dark_oak_wood"
GLASS = "blue_stained_glass"
LAMP = "ochre_froglight"
DARK = "dark_prismarine"
IRON = "create:industrial_iron_block"
BRASS = "create:brass_block"
SEAM = "create:brass_casing"
DOORS = (53, 68, 83, 92)

# The two ordinary parallel-axis S bends are each short enough to lay with
# Create's track item. The station at x97 still assembles on straight track.
BENDS = (((4, -18), (23, -9)), ((24, -9), (43, 0)))


def _bend(a, start, end):
    """Both ends own a relative BezierConnection. Only the primary draws it."""
    for first, second, direction in ((start, end, 1), (end, start, -1)):
        x, z = first
        dx, dz = second[0] - x, second[1] - z
        # TrackBlock.getCurveStart places handles on the bottom edge facing
        # the other rail, half a block out from the centre of each sleeper.
        connection = C(
            Primary=B(direction == 1), Girder=B(0), Material=S("create:andesite"),
            Positions=ListTag[C]([C(Pos=int3((0, 0, 0))), C(Pos=int3((dx, 0, dz)))]),
            Starts=ListTag[C]([vec((.5 + .5 * direction, 0, .5)), vec((dx + .5 - .5 * direction, 0, dz + .5))]),
            Axes=ListTag[C]([vec((direction, 0, 0)), vec((-direction, 0, 0))]),
            Normals=ListTag[C]([vec((0, 1, 0)), vec((0, 1, 0))]),
        )
        a.put((x, 20, z), "create:track[shape=xo,turn=true,waterlogged=false]",
              C(id=S("create:track"), Connections=ListTag[C]([connection])))


def _bridge(s):
    """Carry the curved rail bed on arches matching the coastal viaduct."""
    centres = dict.fromkeys(range(-9, 5), -18)
    edges = defaultdict(list)
    for (x, z), (u, v) in BENDS:
        # BezierConnection.determineHandles gives 9-block handles for an
        # 18-by-9 offset. Sample in the block-centred coordinates of the bed.
        assert (u-x, v-z) == (19, 9)
        centres[x], centres[u] = z, v
        for i in range(201):
            t = i / 200
            side = 9 * t*t * (3 - 2*t)
            px, pz = x + .5 + 27*t - side, z + side
            dz = 54*t*(1-t)
            dx = 27-dz
            # Follow both outside edges. Three blocks in Z alone leave the
            # sleepers hanging over air where the track crosses diagonally.
            for distance in (-1, 1):
                d = distance / hypot(dx, dz)
                edges[round(px+d*dz)].append(round(pz-d*dx))
    for x, zs in edges.items():
        centres[x] = round((min(zs) + max(zs)) / 2)
    posts = (-7, 6, 24, 43)
    for x in posts[:-1]:
        z = centres[x]
        s.box(x-2, coastline.W-18, z-3, x+2, coastline.W+2, z+3, "stone_bricks")
        s.box(x-2, coastline.W+3, z-3, x+2, coastline.W+4, z+3, DARK)
        s.box(x-1, coastline.W+5, z-2, x+1, 17, z+2, coastline.LINEN)
        for side in (-2, 2):
            coastline._post(s, x, z+side, coastline.W+4, 16, coastline.QUARTZ)
        s.box(x-2, 4, z-3, x+2, 5, z+3, coastline.COPPER)
    for start, end in zip(posts, posts[1:]):
        for x in range(start+1, end):
            z = centres[x]
            h = 4 + round(11 * sqrt(1 - (2 * (x-start) / (end-start) - 1) ** 2))
            s.box(x, h, z-1, x, 17, z+1, WHITE)
            for side in (-2, 2):
                s.box(x, h-1, z+side, x, h+1, z+side, TEAL)
                s.set(x, h, z+side, LAMP if (x-start) % 6 == 3 else BRASS)
    for x, z in centres.items():
        low, high = min((z-1, *edges[x])), max((z+1, *edges[x]))
        s.box(x, 17, low-1, x, 17, high+1, coastline.COPPER)
        s.box(x, 18, low, x, 18, high, IRON)
        s.box(x, 19, low, x, 19, high, DARK)
    return centres


def _sidings(s):
    # Set the short platform back from the overhang of the angled rear cab.
    for x in (-3, 5):
        coastline._post(s, x, -26, coastline.W-18, 20, IRON, 1)
        s.box(x-1, 19, -28, x+1, 20, -21, TEAL)
        s.box(x, 23, -27, x, 27, -27, coastline.QUARTZ)
        s.set(x, 27, -26, LAMP)
    s.box(-4, 21, -28, 6, 21, -24, SEAM)
    s.box(-4, 22, -28, 6, 22, -24, coastline.TILE)
    s.box(-4, 22, -24, 6, 22, -24, coastline.GOLD)
    s.box(-4, 23, -28, 6, 23, -28, coastline.RX)
    for x in range(-4, 7):
        s.box(x, 28, -28, x, 28, -25, "red_wool" if x % 4 < 2 else "white_wool")


def _railway(a):
    s = a.stage
    centres = _bridge(s)
    _sidings(s)
    # The outbound train nose stops at x=132. Leave three blocks before
    # the buffer, then keep the descending flight clear of track hardware.
    for x in range(-9, 137):
        end = x in (-9, 136)
        z = centres.get(x, 0)
        for dz in range(-1, 2):
            block = IRON if not dz else SEAM if x % 8 == 0 else DARK
            s.set(x, 19, z+dz, block)
            if end:
                s.set(x, 20, z+dz, IRON)
                s.set(x, 21, z+dz, RED if dz else WHITE)
        if not end and (x < 4 or x > 43):
            s.set(x, 20, z, "create:track[shape=xo,turn=false,waterlogged=false]")
        if x in (-8, 135):
            for side in (-1, 1):
                s.set(x, 20, z+side, SEAM)
                s.set(x, 21, z+side, "waxed_copper_bulb[lit=true,powered=false]")
    for start, end in BENDS:
        _bend(a, start, end)

    # The flag's target is relative to the station, one track block beyond
    # the first bogey. The westbound return uses the *rear* pair of wheels.
    for x, z in ((0, -24), (97, 4), (129, 4)):
        pos = (x, 23, z)
        uid = uuid.uuid5(uuid.NAMESPACE_URL, f"tidal-summer:station:{a.at(pos)}")
        a.put(pos, "create:track_station[assembling=false]", C(
            id=S("create:track_station"), Id=IA(struct.unpack(">iiii", uid.bytes)),
            TargetTrack=int3((0, -3, centres.get(x, 0) - z)), TargetDirection=B(x == 0), Ortho=B(1),
            DoorControl=S("ALL"),
        ))


def _door(a, x, side, first):
    facing = "north" if side < 0 else "south"
    hinge = "left" if first == (side > 0) else "right"
    for y, half in ((23, "lower"), (24, "upper")):
        block = f"create:train_door[facing={facing},half={half},hinge={hinge},visible=true,open=false,powered=false]"
        tile = C(id=S("create:sliding_door")) if y == 23 else None
        a.put((x, y, 2 * side), block, tile)


def _coach(a):
    s = a.stage
    # One rigid double-ended carriage; both bogeys are part of the glued
    # structure. Keep the passenger aisle and both control stands usable.
    for x in (49, 96):
        a.put((x, 21, 0), "create:small_bogey[axis=x]", C(id=S("create:bogey")))
    for x in range(45, 101):
        tip = min(x - 45, 100 - x)
        cab = tip <= 5
        stop = next((p for p in DOORS if x in (p, p + 1)), None)
        for z in range(-2, 3):
            d = abs(z)
            if not tip and d == 2:
                continue
            if d < 2 and 8 <= tip <= 26:
                s.set(x, 21, z, SEAM if tip in (8, 17, 26) else IRON)
            s.set(x, 22, z, WOOD if d < 2 and tip else SEAM if cab or stop else RED)
            s.set(x, 26, z, IRON if d == 0 else TEAL if d == 1 else WHITE)
            if d == 1 and tip in (3, 8, 15, 22, 26):
                s.set(x, 26, z, LAMP)
            if not tip:
                s.set(x, 23, z, "sea_lantern" if d else BRASS)
                s.set(x, 24, z, TINT)
                s.set(x, 25, z, WHITE if d else RED)
        if not tip:
            continue
        for side in (-1, 1):
            z = 2 * side
            if stop is not None:
                _door(a, x, side, x == stop)
                s.set(x, 25, z, LAMP)
                continue
            pillar = tip in (1, 5, 7, 10, 16, 22, 25)
            s.set(x, 23, z, RED if cab or tip % 10 > 1 else BRASS)
            s.set(x, 24, z, SEAM if pillar else TINT if cab else GLASS)
            s.set(x, 25, z, WHITE if pillar else TINT)
            if tip in (11, 13, 15, 17, 19, 21, 24, 26):
                s.set(x, 23, side, "create:red_seat" if x % 2 else "create:cyan_seat")
            if tip == 6:
                s.set(x, 23, side, WOOD)
                s.set(x, 24, side, GLASS)

    for x, facing, driver in ((47, "east", 48), (98, "west", 97)):
        s.set(x, 23, 0, f"create:controls[facing={facing},virtual=false,open=false]")
        s.set(driver, 23, 0, "create:brown_seat")


def install(a, anchors):
    """anchors maps stage-local curve centres to stage-local anchor blocks."""
    assert not a.r, "The shuttle operates along the world X axis"
    _railway(a)
    _coach(a)
    hosts = {base for point, base in anchors.items() if 45 <= point[0] <= 100 and point[2] == 0}
    assert {45, 100} <= {p[0] for p in hosts}, hosts
    for x, y, z in hosts:
        assert z == 0 and 27 <= y <= 34, (x, y, z)
        assert a.stage.get(x, y, z).startswith(MOD + "waterslide_anchor")
        for row in range(27, y):
            if a.stage.get(x, row, z) == "air":
                a.stage.set(x, row, z, SEAM if row == y - 1 else IRON)
