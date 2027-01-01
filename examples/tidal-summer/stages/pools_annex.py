"""A flooded mezzanine between the last carpeted office and the vaulted baths.

The three unoccupied tubes have their own pumps and run downhill into the
same pool. No camera, actor or ride path is attached to them.
"""

from stages.liminal import (
    CEILING,
    FASCIA,
    FELT,
    HALF,
    PRISM,
    SHELL,
    TILE,
    _fill_light,
    _fixture,
    _paper,
)

LOTUS = "create_waterparked:floating_lotus_lantern[bloom=pinned]"
PILLAR = "quartz_pillar[axis=y]"
STRIPE = "prismarine_bricks"

# From two facing balconies. The lime chute crosses above the rider and
# doubles back towards the carpet while the other two face the entrance.
FLUMES = (
    ("red_concrete", ((89, 17, -24), (98, 14, -21), (101, 11, -12), (100, 9, -4), (93, 7, -3))),
    ("blue_concrete", ((86, 17, 30), (95, 15, 29), (100, 12, 25), (101, 10, 22), (96, 7, 17))),
    (
        "lime_concrete",
        ((79, 16, -26), (78, 15, -16), (83, 14, -8), (89, 13, 0), (89, 12, 12), (82, 9, 16), (76, 6, 14)),
    ),
)


def _well(s, x, z, xx, zz, y, depth):
    """An open light well. Its inner rim stays a very thin line in silhouette."""
    s.box(x - 1, y, z - 1, xx + 1, y + depth, zz + 1, SHELL)
    s.box(x, y, z, xx, y + depth, zz, "air")
    for k in (z - 1, zz + 1):
        s.box(x, y - 1, k, xx, y - 1, k, FASCIA)


def _waterline(s):
    # Keep the last yellow office bay and the abutments of the next hall.
    # Remove the old partitions all the way to the floor, including their
    # submerged plinths. No air block can sit beneath a water source.
    s.box(75, 4, -47, 124, 19, 47, "air")
    s.box(75, 0, -47, 124, 0, 47, TILE)
    s.box(75, 1, -47, 124, 3, 47, "water")
    for z in (-48, 48):
        s.box(75, 4, z, 124, 23, z, TILE)
    for z, end in ((-48, -37), (35, 48)):
        s.box(75, 4, z, 75, 23, end, TILE)
    s.box(75, 19, -37, 75, 23, 35, SHELL)
    for z in (-30, -15, -3, 10, 17, 30):
        s.box(75, 0, z, 124, 0, z, STRIPE)
        for x in range(79, 124, 8):
            s.box(x, 0, z, x + 1, 0, z, PRISM)


def _mezzanine(s):
    # Each successive bay loses another bit of the wallpaper. The yellow
    # ceiling ends on the same vertical as the last standing partition.
    s.box(75, 19, -37, 81, 19, 35, CEILING)
    s.box(81, 18, -35, 81, 18, 34, FASCIA)
    for x, z, end in ((75, -18, -13), (76, 3, 9), (81, -18, -16), (81, 6, 7)):
        xx = x if x == 75 else x + 1
        s.box(x, 1, z, xx, 4, end, TILE)
        _paper(s, x, z, xx, end, 5, 12 if x < 81 else 9)
        s.box(x, 13 if x < 81 else 10, z, xx, 18, end, TILE)
    for z, end in ((-36, -29), (20, 34)):
        s.box(75, 11, z, 79, 11, end, CEILING)
        s.box(75, 12, z, 79, 12, end, FELT)
        for k in range(z, end + 1, 6):
            s.box(76, 1, k, 77, 4, k + 1, TILE)
            _paper(s, 76, k, 77, k + 1, 5, 10)
            _paper(s, 76, k, 77, k + 1, 13, 18)
    for z in (-33, -21, -12, -4, 5, 15, 25, 32):
        for x in (77, 78):
            _fixture(s, x, 19, z)
    # Staggered slabs descend into the pool and stop below the surface.
    for i in range(4):
        s.box(75 + i, 1, 6, 75 + i, 5 - i, 11, TILE)
    for x, y, z in ((76, 8, -10), (79, 9, 1), (82, 11, -14), (75, 8, 16)):
        _fill_light(s, x, y, z, 14)


def _gallery(s):
    # A long white facade, then a second one seen through it; both are
    # open at pool level. The deeper, low halls stay in the shade.
    s.box(75, 23, -48, 104, 23, 48, TILE)
    for side in (-1, 1):
        for z in (35 * side, 42 * side):
            for x in range(76, 105, 6):
                s.box(x, 1, z, x + 1, 22, z + side, TILE)
            for h in (9, 16):
                s.box(75, h, z, 104, h + 1, z + 5 * side, SHELL)
                s.box(75, h - 1, z, 104, h - 1, z, FASCIA)
        for x in (81, 93, 99):
            _well(s, x, 44 * side - 1, x + 2, 44 * side + 1, 23, 2)
        for x in (84, 90, 96, 102):
            _fill_light(s, x, 6, 35 * side, 12)
        for x in (79, 91, 103):
            _fixture(s, x, 9, 38 * side, True)
        # Partially flooded, truncated walkways with a single lit end.
        for x in (78, 90, 102):
            s.box(x, 1, 35 * side, x + 1, 4, 46 * side, TILE)
            s.box(x, 4, 35 * side, x + 1, 4, 35 * side, PRISM)
    # Daylight from slots above the water, with narrow cross beams.
    _well(s, 83, -16, 89, -2, 23, 2)
    _well(s, 86, 5, 100, 21, 23, 3)
    for x in (89, 94, 99):
        s.box(x, 23, 5, x, 23, 21, SHELL)
    for x in (85, 94, 102):
        for z in (-22, 27):
            _fixture(s, x, 23, z, True)
            _fixture(s, x + 1, 23, z, True)

    # Two flights with the same silhouette. One ends under a blank wall.
    for start, side in ((82, 1), (87, -1)):
        for i in range(13):
            z = side * (19 + i)
            s.box(start - 1, 1, z, start + 1, i + 4, z, TILE)
            facing = "south" if side > 0 else "north"
            s.box(start - 1, i + 5, z, start + 1, i + 5, z, f"smooth_quartz_stairs[facing={facing}]")
        s.box(start - 1, 16, 32 * side, start + 1, 17, 35 * side, SHELL)
    for x, y, z, xx, zz in ((76, 15, -34, 85, -29), (84, 16, -29, 86, -21), (80, 16, 28, 83, 34)):
        s.box(x, y - 1, z, xx, y, zz, TILE)
        s.box(x, y, z, xx, y, zz, SHELL)
    for x, z in ((85, -22), (83, -33), (82, 33)):
        s.box(x, 1, z, x, 15, z, PILLAR)


def _tubes(s):
    for color, path in FLUMES:
        s.rail(path, color, closed=True, r=1.35, ride=False, wet=True)
        # Set the three mouths in tall doorways on the upper decks.
        # A low step bridges each landing to its circular entrance.
        x, h, z = path[0]
        dx, dz = (1, 0) if abs(path[1][0] - x) > abs(path[1][2] - z) else (0, 1)
        for v in range(-2, 3):
            u, w = x - 2 * dx + v * dz, z - 2 * dz + v * dx
            if abs(v) == 2:
                s.box(u, h - 2, w, u, h + 3, w, TILE)
            else:
                s.set(u, h + 3, w, SHELL)
                s.set(u, h - 2, w, SHELL)
                s.set(u + dx, h - 2, w + dz, HALF)
        for x, y, z in path:
            s.box(x, 1, z, x, y - 4, z, PILLAR)
            s.set(x, 0, z, PRISM)
    for x, z in ((84, -9), (91, -5), (86, 13), (94, 18), (96, 19)):
        s.set(x, 4, z, LOTUS)


def _passage(s):
    # The far wall is a screen, not a dead end. Repeated vertical cuts
    # expose two side galleries running the full depth of the building.
    s.box(104, 1, -47, 105, 22, 47, TILE)
    for x in (109, 120, 124):
        s.box(x, 1, -47, x, 22, 47, TILE)
    for z in (-40, -34, -28, -22, -16, -10, -4, 2, 18, 24, 30, 36, 42):
        s.box(104, 4, z - 1, 105, 17, z + 1, "air")
        for x in (109, 120):
            s.box(x, 4, z - 1, x, 10, z + 1, "air")
            s.box(x, 15, z - 1, x, 20, z + 1, "air")
        s.box(106, 1, z, 108, 3, z, PRISM)
    s.box(105, 23, -48, 124, 23, 48, TILE)
    for z in (-40, -28, -16, -4, 18, 30, 42):
        _well(s, 106, z - 1, 108, z + 1, 23, 1)
    _well(s, 112, -12, 117, 32, 23, 3)
    # A cross hall with almost identical pools vanishing in either direction.
    for offset in (8, 14, 20, 26, 32):
        for side in (-1, 1):
            z = 10 + side * offset
            for x in (110, 118):
                s.box(x, 1, z, x + 1, 22, z + side, TILE)
            s.box(112, 13, z, 117, 14, z + side, SHELL)
            s.box(112, 23, z, 117, 23, z, SHELL)
            s.box(113, 0, z, 116, 0, z, PRISM)
    for z, back in ((-42, -43), (45, 46)):
        s.box(110, 1, back, 119, 22, back, TILE)
        s.box(114, 4, back, 115, 13, back, PRISM)
        s.box(114, 4, z, 115, 13, z, "white_stained_glass")
    # The axial passage compresses again just before the high vaulted hall.
    s.box(104, 1, 6, 124, 3, 14, "water")
    s.box(104, 4, 6, 124, 12, 14, "air")
    for start, end, h in ((104, 110, 12), (119, 124, 10)):
        s.box(start, h, 5, end, h, 15, TILE)
        for z in (5, 15):
            s.box(start, 1, z, end, h, z, TILE)
            s.box(start + 1, 4, z, end - 1, h - 2, z, "air")
            s.box(start + 1, 4, z, end - 1, 4, z, HALF)
    s.box(119, 11, 6, 124, 12, 14, TILE)
    for x, h in ((104, 11), (108, 11), (120, 9), (123, 9)):
        for z in (6, 14):
            s.box(x, 1, z, x, h, z, SHELL)
            s.set(x, 2, z, PRISM)
        s.box(x, h, 6, x, h, 14, SHELL)
        for z in range(9, 12):
            _fixture(s, x, h, z, True)
    for x, y, z in ((107, 7, 12), (111, 6, 6), (116, 7, 14), (123, 7, 7)):
        _fill_light(s, x, y, z, 13)


def _high_water(s):
    # The rail hides the floor from seated visitors. These pools sit one
    # storey higher, so the horizontal waterline stays visible in the slots.
    for z in (-28, -16, -4, 2, 18, 24, 36):
        s.box(104, 4, z - 2, 109, 4, z + 2, TILE)
        s.box(107, 4, z - 1, 107, 4, z + 1, PRISM)
        for side in (-2, 2):
            s.box(105, 5, z + side, 109, 8, z + side, "light_blue_stained_glass")
        for x in (105, 109):
            s.box(x, 5, z - 1, x, 8, z + 1, "light_blue_stained_glass")
        s.box(106, 5, z - 1, 108, 8, z + 1, "water")
        if z in (2, 18):
            s.set(106, 9, z, LOTUS)
    # A raised water gallery on each side of the final threshold. The
    # dry slots above the glazed fronts look through to the next passage.
    for z in (4, 16):
        side = -1 if z == 4 else 1
        back = z + 4 * side
        s.box(120, 4, z, 123, 4, back, TILE)
        s.box(120, 5, z, 123, 8, back, "light_blue_stained_glass")
        s.box(120, 5, z + side, 123, 8, back - side, "water")
        s.box(119, 5, z, 119, 8, back, "light_blue_stained_glass")
        s.box(124, 5, z, 124, 8, back, TILE)
        s.box(121, 4, back - side, 122, 4, back - side, PRISM)
    for z in (8, 12):
        s.box(104, 14, z, 105, 20, z, "air")
        s.box(120, 14, z, 120, 20, z, "air")
    for x in (106, 121):
        _well(s, x, 7, x + 2, 13, 23, 2)


def build(s):
    _waterline(s)
    _mezzanine(s)
    _gallery(s)
    _tubes(s)
    _passage(s)
    _high_water(s)
    # Restore the piers below the existing ride, flush with each anchor.
    for x, y, z in s.points():
        if 75 <= x <= 124:
            s.box(x, 0, z, x, y - 3, z, PILLAR)
