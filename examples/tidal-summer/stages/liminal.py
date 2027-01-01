"""The shallow end of infinity. All coordinates are local to this scene."""

from math import atan2, cos, floor, hypot, pi, sin, sqrt
from random import Random

L = 304
PAPER = "tidalshow:wallpaper_1"
BASE = "tidalshow:wallpaper_2"
EDGE = "tidalshow:wallpaper_3"
FELT = "tidalshow:yellow_carpet"
CEILING = "tidalshow:yellow_ceiling"
TILE = "tidalshow:white_tile"
SHELL = "smooth_quartz"
TRIM = "quartz_block"
PRISM = "sea_lantern"
AQUA = "cyan_concrete"
ICE = "light_blue_concrete"
GLASS = "light_blue_stained_glass"
HALF = "smooth_quartz_slab[type=bottom]"
FASCIA = "smooth_quartz_slab[type=top]"


def _fixture(s, x, y, z, cool=False):
    """A recessed luminaire. Cover occupies the air block *below* its light."""
    if s.get(x, y - 1, z) != "air":
        return
    cover = "led_cover_2" if cool else "led_cover"
    s.set(x, y, z, PRISM)
    s.set(x, y - 1, z, "tidalshow:" + cover + "[facing=down]")


def _fill_light(s, x, y, z, level):
    if s.get(x, y, z) == "air":
        s.set(x, y, z, "light[level=%d]" % level)


def _paper(s, x, z, X, Z, bottom=6, top=10):
    s.box(x, bottom, z, X, top, Z, PAPER)
    s.box(x, bottom, z, X, bottom, Z, BASE)
    s.box(x, top, z, X, top, Z, EDGE)


def _round(s, x, z, y, Y, outer, inner, block):
    """A solid disc if inner is zero, otherwise a stack of annuli."""
    for v in range(-floor(outer), floor(outer) + 1):
        a = floor(sqrt(outer * outer - v * v))
        if inner and abs(v) <= inner:
            b = floor(sqrt(inner * inner - v * v)) + 1
            if b <= a:
                s.box(x - a, y, z + v, x - b, Y, z + v, block)
                s.box(x + b, y, z + v, x + a, Y, z + v, block)
        else:
            s.box(x - a, y, z + v, x + a, Y, z + v, block)


def _points(x, z, r, n, phase=0):
    for i in range(n):
        a = 2 * pi * (i + phase) / n
        yield x + round(cos(a) * r), z + round(sin(a) * r)


def _section(s, across, x, X, z, bottom, top, block):
    if bottom > top:
        return
    if across:
        s.box(x, bottom, z, X, top, z, block)
    else:
        s.box(z, bottom, x, z, top, X, block)


def _arch(s, x, X, c, radius, spring, height, *, across=True, bottom=4, face=None, frame=SHELL):
    """Punch an arched opening through a transverse or longitudinal wall."""
    for offset in range(-radius - 1, radius + 2):
        h = sqrt(max(0, 1 - (offset / (radius + 0.5)) ** 2))
        edge = spring + round(height * h) if h else bottom - 1
        _section(s, across, x, X, c + offset, bottom, edge, "air")
        if face is not None:
            k = sqrt(max(0, 1 - (offset / (radius + 1.5)) ** 2))
            _section(s, across, face, face, c + offset, edge + 1, spring + round((height + 1) * k), frame)


def _porthole(s, x, X, y, z, r, *, face=None, depth=1, frame=SHELL, across=True):
    """Cut a circular window. Its sill may dip into the common basin."""
    for j in range(-r - depth, r + depth + 1):
        a = floor(sqrt(r * r - j * j)) if abs(j) <= r else -1
        if a >= 0:
            _section(s, across, x, X, z + j, max(4, y - a), y + a, "air")
        if face is not None:
            b = floor(sqrt((r + depth) ** 2 - j * j))
            _section(s, across, face, face, z + j, max(4, y - b), y - max(a + 1, 0), frame)
            _section(s, across, face, face, z + j, max(4, y + max(a + 1, 0)), y + b, frame)


def _skylight(s, x, z, radius, low, high):
    """A real opening, so daylight reaches the pool without shader effects."""
    _round(s, x, z, low, high, radius + 1.3, radius, TILE)
    _round(s, x, z, low - 1, low - 1, radius + 1.8, radius - 0.4, FASCIA)
    _round(s, x, z, low, high + 1, radius, 0, "air")
    for xx, zz in _points(x, z, radius + 0.6, 12):
        _fill_light(s, xx, low - 2, zz, 12)


def _steps(s, x, z, facing, width, count, *, y=4, rim=True):
    """A stone stair with a thin, continuous soffit above the water."""
    dx, dz = {"north": (0, -1), "south": (0, 1), "east": (1, 0), "west": (-1, 0)}[facing]
    sx, sz = dz, dx
    stair = "smooth_quartz_stairs[facing=" + facing + ",half=bottom]"
    for i in range(count):
        x1, z1, y1 = x + i * dx, z + i * dz, y + i
        s.box(x1 - sx * width, y1 - 2, z1 - sz * width, x1 + sx * width, y1 - 1, z1 + sz * width, TILE)
        s.box(x1 - sx * width, y1, z1 - sz * width, x1 + sx * width, y1, z1 + sz * width, stair)
        if rim:
            for d in (-width - 1, width + 1):
                xx, zz = x1 + d * sx, z1 + d * sz
                s.box(xx, y1 - 2, zz, xx, y1, zz, SHELL)
                s.set(xx, y1 + 1, zz, HALF)


def _basin(s):
    # One contiguous, enclosed, still volume. Bridges and piers pass through it.
    s.biome(60, -38, -52, 302, 67, 52, "warm_ocean")
    s.box(64, 0, -48, 288, 0, 48, TILE)
    s.box(65, 1, -47, 287, 3, 47, "water")
    for x in (64, 288):
        s.box(x, 1, -47, x, 3, 47, TILE)
    for z in (-48, 48):
        s.box(64, 1, z, 288, 3, z, TILE)
    # Submerged lanes are visible through the water as it gets shallower.
    for z in (-40, -24, -16, 0, 16, 24, 40):
        s.box(124, 0, z, 188, 0, z, "prismarine_bricks")
        for x in range(127, 189, 8):
            s.box(x, 0, z, x + 1, 0, z, PRISM)
    for x in range(71, 125, 9):
        for z in range(-24, 26, 8):
            s.set(x, 0, z, PRISM)
    for x, z, radii in ((214, -2, (6, 13, 19, 25)), (261, 6, (7, 15, 21))):
        for r in radii:
            _round(s, x, z, 0, 0, r + 0.5, r - 0.5, "prismarine_bricks")
            for xx, zz in _points(x, z, r, 2 * r):
                s.set(xx, 0, zz, PRISM)


def _office(s):
    rng = Random(5031)
    # A low, plain tunnel hides the join. The first opening is almost flush
    # with the ceiling; the hall behind it is much wider than the doorway.
    s.box(-3, 5, -4, 17, 11, 4, "gray_concrete")
    s.box(-2, 6, -3, 17, 10, 3, "air")
    for x in (2, 10, 15):
        for z in (-3, 3):
            s.set(x, 8, z, PRISM)
    s.box(17, 5, -37, 64, 5, 35, FELT)
    s.box(17, 11, -37, 64, 11, 35, CEILING)
    for z in (-37, 35):
        _paper(s, 17, z, 64, z)
    for x in (17, 64):
        _paper(s, x, -37, x, 35)
    s.box(17, 6, -2, 17, 10, 2, "air")
    # Two slightly different scales of partitions. Staggered ends leave
    # long peripheral views into parallel empty halls between the pillars.
    walls = (
        (21, -31, 22, -19),
        (21, -20, 31, -19),
        (20, 8, 28, 9),
        (23, -12, 24, -5),
        (24, -6, 30, -5),
        (22, 16, 23, 29),
        (26, 15, 34, 16),
        (28, -29, 40, -28),
        (29, 4, 30, 9),
        (31, 23, 42, 24),
        (35, -20, 36, -8),
        (33, -9, 38, -8),
        (36, 5, 37, 13),
        (36, 12, 42, 13),
        (36, 29, 37, 35),
        (41, -36, 42, -28),
        (41, -21, 49, -20),
        (43, -12, 44, -8),
        (43, 2, 44, 7),
        (43, 6, 51, 7),
        (45, 17, 46, 28),
        (49, -31, 58, -30),
        (49, -24, 50, -13),
        (50, 14, 54, 15),
        (54, -4, 55, 7),
        (54, 14, 55, 24),
        (54, 28, 61, 29),
        (58, -27, 59, -15),
        (58, -16, 63, -15),
        (60, 6, 61, 18),
    )
    for a, b, c, d in walls:
        _paper(s, a, b, c, d)
    for x, z in (
        (25, 3),
        (30, -14),
        (32, -33),
        (39, -25),
        (40, 18),
        (48, 0),
        (51, 21),
        (53, -17),
        (58, -5),
        (58, 22),
        (61, -24),
    ):
        _paper(s, x, z, x + 1, z + 1)
    for a, b, c, d in ((22, 12, 37, 14), (39, -34, 43, -20), (54, 6, 63, 8)):
        s.box(a, 10, b, c, 10, d, CEILING)
    for x in range(20, 64, 6):
        for z in range(-34, 35, 6):
            if rng.random() < (0.09 if -12 <= z <= 3 else 0.26):
                continue
            y = 10 if s.get(x, 10, z) == CEILING else 11
            for xx in (x, x + 1):
                if s.get(xx, y, z) == CEILING:
                    _fixture(s, xx, y, z)
    # A familiar doorway recedes into a second identical space to the right.
    s.box(64, 6, -13, 64, 10, -5, "air")
    s.box(64, 6, 19, 64, 9, 22, "air")
    for z in (-9, 20):
        for x in (61, 62):
            _fixture(s, x, 11, z)


def _flooded(s):
    # Reuse the wallpaper but turn a complete office floor into a mezzanine.
    s.box(64, 19, -37, 104, 19, 35, CEILING)
    for x in (64, 104):
        _paper(s, x, -37, x, 35, 11, 18)
    s.box(64, 11, -37, 64, 11, 35, CEILING)
    for z in (-37, 35):
        s.box(64, 1, z, 104, 4, z, TILE)
        _paper(s, 65, z, 104, z, 5, 18)
    for z, Z in ((-36, -18), (18, 34)):
        s.box(65, 11, z, 103, 11, Z, CEILING)
        s.box(65, 12, z, 103, 12, Z, FELT)
        for x in (71, 82, 93, 102):
            for k in range(z, Z - 1, 7):
                s.box(x - 1, 1, k, x + 1, 4, k + 1, TILE)
                _paper(s, x - 1, k, x + 1, k + 1, 5, 10)
                _paper(s, x - 1, k, x + 1, k + 1, 13, 18)
        for x in (68, 77, 88, 98):
            for k in range(z + 3, Z, 6):
                for xx in (x, x + 1):
                    _fixture(s, xx, 11, k)
                    _fixture(s, xx, 19, k)
    s.box(65, 1, -36, 65, 4, 34, TILE)
    s.box(65, 5, -36, 65, 5, 34, FELT)
    for z, Z in ((-16, -2), (17, 24)):
        s.box(66, 1, z, 67, 3, Z, TILE)
        s.box(66, 4, z, 66, 4, Z, TILE)
        s.box(66, 5, z, 66, 5, Z, "smooth_sandstone_stairs[facing=west]")
        s.box(67, 4, z, 67, 4, Z, "smooth_sandstone_stairs[facing=west]")
    for x, z in (
        (70, -15),
        (70, -2),
        (70, 10),
        (81, -12),
        (81, 7),
        (81, 15),
        (92, -14),
        (92, -3),
        (92, 13),
        (100, -11),
        (100, 3),
        (100, 16),
    ):
        s.box(x - 1, 0, z - 1, x + 1, 4, z + 1, TILE)
        _paper(s, x - 1, z - 1, x + 1, z + 1, 5, 18)
        for i in (-1, 1):
            s.set(x + i, 2, z, PRISM)
            s.set(x, 2, z + i, PRISM)
    for x in (70, 81, 92, 100):
        s.box(x - 1, 14, -17, x + 1, 15, 17, PAPER)
        s.box(x - 1, 13, -17, x + 1, 13, 17, CEILING)
        for z in range(-16, 18, 6):
            for zz in (z, z + 1):
                if s.get(x, 13, zz) == CEILING:
                    _fixture(s, x, 13, zz, True)
        for z in range(-14, 16, 6):
            for k in (x - 4, x - 3):
                _fixture(s, k, 19, z)
    # Broken, short runs of wall persist in the water, lining up exactly
    # with the partitions visible on the upper level.
    for x, z, Z in ((70, 11, 18), (81, -17, -12), (92, -14, -3), (100, -11, 3)):
        s.box(x, 1, z, x, 4, Z, TILE)
        _paper(s, x, z, x, Z, 5, 12)
    s.box(104, 1, -37, 104, 4, 35, TILE)
    _paper(s, 104, -37, 104, 35, 5, 10)
    s.box(104, 4, 6, 104, 10, 14, "air")
    for z in (6, 14):
        s.box(104, 4, z, 104, 9, z, TILE)
    for x, z in ((68, -12), (76, -1), (86, 3), (97, 8), (103, 10)):
        _fill_light(s, x, 8, z, 12)


def _throat(s):
    # The last corridor retains the old lighting rhythm. Opposed openings
    # half-way down it reveal a much longer perpendicular passage.
    s.box(105, 10, -30, 125, 10, 34, TILE)
    for x in (105, 125):
        s.box(x, 1, -30, x, 9, 34, TILE)
        s.box(x, 4, 6, x, 9, 14, "air")
    for z in (-30, 34):
        s.box(105, 1, z, 125, 9, z, TILE)
    for z in (4, 16):
        s.box(105, 1, z - 1, 125, 9, z + 1, TILE)
        s.box(112, 4, z - 1, 117, 9, z + 1, "air")
    for x in (109, 121):
        for z, Z in ((-29, 3), (17, 33)):
            s.box(x, 1, z, x, 9, Z, TILE)
    for x in (106, 110, 119, 123):
        for z in (6, 14):
            s.box(x, 1, z, x, 9, z, SHELL)
            s.set(x, 2, z, PRISM)
        s.box(x, 9, 6, x, 9, 14, SHELL)
        for z in (9, 10, 11):
            _fixture(s, x, 9, z, True)
    for z in range(-24, 33, 7):
        for x in (114, 115):
            _fixture(s, x, 10, z, True)
            s.set(x, 0, z, PRISM)


def _baths(s):
    # A double arcade down the two sides, with a real sunken pool continuing
    # below and between the arches. Deep outer bays keep their own dark axis.
    for x in (126, 189):
        s.box(x, 1, -48, x, 32, 48, TILE)
    s.box(126, 4, 6, 126, 9, 14, "air")
    for side in (-1, 1):
        s.box(126, 1, 48 * side, 189, 19, 48 * side, TILE)
        s.box(126, 19, 27 * side, 189, 19, 48 * side, TILE)
        s.box(126, 1, 20 * side, 189, 23, 22 * side, TILE)
        s.box(126, 1, 35 * side, 189, 18, 36 * side, TILE)
        for c in (134, 150, 166, 182):
            _arch(s, 20 * side, 22 * side, c, 6, 10, 7, across=False, face=19 * side)
            _arch(s, 35 * side, 36 * side, c, 5, 8, 6, across=False, face=34 * side)
            for x in (c - 3, c + 3):
                for z in (30 * side, 41 * side):
                    _fixture(s, x, 19, z, True)
                    _fixture(s, x + 1, 19, z, True)
            for y, block in ((17, TRIM), (18, SHELL)):
                s.box(c - 5, y, 27 * side, c + 5, y, 27 * side, block)
            for z in (21, 35):
                _fill_light(s, c, 10, z * side, 12)
        for c in (126, 142, 158, 174, 189):
            s.box(c - 1, 0, 19 * side, c + 1, 23, 23 * side, TILE)
            s.box(c - 1, 0, 23 * side, c + 1, 19, 28 * side, TILE)
            s.box(c - 1, 0, 34 * side, c + 1, 19, 37 * side, TILE)
            s.box(c - 1, 0, 18 * side, c + 1, 5, 19 * side, SHELL)
            s.box(c - 1, 1, 18 * side, c + 1, 1, 18 * side, PRISM)
            s.box(c - 1, 6, 18 * side, c + 1, 6, 18 * side, HALF)
        # Narrow sky slots between the two aisles, and a continuous cornice.
        s.box(126, 20, 18 * side, 189, 20, 20 * side, SHELL)
        s.box(126, 19, 18 * side, 189, 19, 18 * side, FASCIA)
        for x in (129, 145, 161, 177):
            s.box(x, 19, 23 * side, x, 19, 27 * side, SHELL)
            s.box(x + 8, 19, 23 * side, x + 8, 19, 27 * side, SHELL)
    # A tiled barrel vault, two differently sized oculi and transverse ribs.
    previous = 32
    for j in range(21):
        h = 22 + round(10 * sqrt(1 - (j / 20) ** 2))
        for k in {-j, j} if j else (0,):
            s.box(126, h, k, 189, previous, k, TILE)
            for x in (127, 163, 187):
                s.box(x, h - 1, k, x + 1, previous - 1, k, SHELL)
        previous = h
    _skylight(s, 146, 0, 12.3, 28, 33)
    _skylight(s, 178, -8, 6.6, 28, 33)
    s.box(161, 26, -15, 162, 34, 15, "air")

    # The crossing is occupied by a single massive footbridge. One stair
    # climbs from water level and a second vanishes into the far aisle.
    s.box(165, 0, -19, 168, 20, 19, TILE)
    for x in (164, 169):
        _arch(s, 165, 168, -6, 10, 8, 10, face=x)
        _arch(s, 165, 168, 13, 5, 9, 5, face=x)
        s.box(x, 19, -19, x, 19, 19, FASCIA)
        s.box(x, 20, -19, x, 20, 19, SHELL)
        s.box(x, 21, -19, x, 21, 19, HALF)
        for z in (-17, 6, 19):
            s.box(x, 0, z - 1, x, 5, z + 1, SHELL)
            s.set(x, 2, z, PRISM)
    _steps(s, 148, 13, "east", 2, 17)
    s.box(164, 21, 11, 164, 21, 15, "air")
    _steps(s, 185, -16, "west", 1, 17)
    s.box(169, 21, -17, 169, 21, -15, "air")
    for x, z in ((140, -14), (155, -13), (169, -4), (180, 8), (183, -13)):
        _fill_light(s, x, 12, z, 13)
    for x in (132, 134, 136):
        s.box(x, 1, -18, x + 1, 4, -8 + (x - 132), TILE)
    # A quiet recess under the tall stair, and the dark, round water gate.
    s.box(188, 4, -18, 188, 19, 18, TILE)
    _porthole(s, 188, 189, 8, -11, 5, face=187, depth=2)
    for z in (2, 14):
        _arch(s, 188, 189, z, 3, 6, 4, face=187)


def _lens(s):
    # Beyond the white room the water moves overhead. The suspended cistern
    # and its four transparent feet are closed volumes of source water.
    for z in (-37, 37):
        s.box(189, 1, z, 237, 28, z, TILE)
    s.box(189, 28, -37, 237, 28, 37, TILE)
    s.box(236, 1, -37, 237, 28, 37, TILE)
    # Stagger the two small secondary doorways so the sightline from the
    # previous hall never depends on a distant rendered chunk.
    s.box(193, 0, -2, 194, 20, 20, TILE)
    _arch(s, 193, 194, 8, 3, 8, 4, face=192)
    for z in (2, 14):
        s.box(193, 5, z - 1, 193, 11, z + 1, SHELL)
        s.box(193, 12, z - 1, 193, 12, z + 1, PRISM)
    for side in (-1, 1):
        s.box(190, 1, 20 * side, 235, 26, 22 * side, TILE)
        s.box(190, 17, 22 * side, 235, 17, 37 * side, TILE)
        s.box(190, 18, 19 * side, 235, 18, 22 * side, SHELL)
        for x in (197, 213, 229):
            _porthole(s, 20 * side, 22 * side, 9, x, 6, across=False, face=19 * side)
            s.box(x - 2, 0, 21 * side, x + 2, 0, 33 * side, PRISM)
            s.box(x - 2, 0, 23 * side, x + 2, 0, 30 * side, TILE)
            for y in (4, 13):
                s.box(x - 2, y, 37 * side, x + 2, y, 37 * side, PRISM)
        for x in range(192, 236, 4):
            s.box(x, 19, 19 * side, x, 27, 22 * side, SHELL)
            s.box(x + 1, 21, 20 * side, x + 3, 26, 22 * side, "air")
            _fill_light(s, x + 2, 23, 23 * side, 13)
    _skylight(s, 214, -2, 12.4, 26, 29)
    # Glazed water columns under the four corners of the retaining ring.
    for x in (208, 220):
        for z in (-14, 10):
            _round(s, x, z, 0, 4, 3.1, 0, TILE)
            _round(s, x, z, 4, 4, 2.3, 0, PRISM)
            _round(s, x, z, 5, 13, 2.6, 0, "light_blue_stained_glass")
            _round(s, x, z, 5, 13, 1.45, 0, "water")
            _round(s, x, z, 14, 15, 3, 0, TILE)
            _round(s, x, z, 14, 14, 1.45, 0, PRISM)
            _round(s, x, z, 5, 5, 2.9, 1.45, SHELL)
            _round(s, x, z, 13, 13, 2.9, 1.45, SHELL)
    _round(s, 214, -2, 14, 23, 13.7, 0, TILE)
    _round(s, 214, -2, 16, 21, 13.7, 0, "light_blue_stained_glass")
    _round(s, 214, -2, 14, 14, 11.8, 0, GLASS)
    _round(s, 214, -2, 15, 22, 11.8, 0, "water")
    _round(s, 214, -2, 23, 23, 11.8, 0, "air")
    _round(s, 214, -2, 13, 13, 14, 11.4, SHELL)
    _round(s, 214, -2, 14, 14, 14.1, 13.5, AQUA)
    _round(s, 214, -2, 23, 23, 14.3, 11.8, SHELL)
    _round(s, 214, -2, 15, 15, 11, 10, PRISM)
    for x, z in _points(214, -2, 12.6, 16):
        s.set(x, 13, z, PRISM)
    for x, z in _points(214, -2, 13.4, 8, 0.32):
        _fill_light(s, x, 10, z, 12)
    # Opposite sides each hold a flight disappearing under the circular mouths.
    _steps(s, 198, 12, "south", 2, 8)
    _steps(s, 229, -12, "north", 2, 8)
    for x, side in ((198, 1), (229, -1)):
        s.box(x - 3, 11, 20 * side, x + 3, 11, 37 * side, TILE)
        for z in (12, 28):
            s.box(x - 2, 0, z * side, x + 2, 1 if z == 12 else 10, z * side, TILE)
        s.box(x - 1, 2, 28 * side, x + 1, 2, 28 * side, PRISM)
    for z in (3, 15):
        _fill_light(s, 229, 9, z, 12)
    _porthole(s, 236, 237, 10, 11, 7, face=235, depth=2)
    for z in (-23, -8, 26):
        _porthole(s, 236, 237, 8, z, 5, face=235)


def _rotunda(s):
    # A final, very bright bath under concentric clerestories. The major and
    # minor colonnades have different rhythms but share the same centre.
    cx, cz = 261, 6
    for x in (237, 286):
        s.box(x, 1, -40, x, 36, -38, TILE)
        s.box(x, 1, 38, x, 36, 43, TILE)
        s.box(x, 29, -37, x, 36, 37, TILE)
    for z in (-40, 43):
        s.box(237, 1, z, 286, 36, z, TILE)
    s.box(286, 1, -40, 286, 36, 43, TILE)
    s.box(237, 36, -40, 286, 36, 43, TILE)
    for x in (244, 273):
        for z in (-23, 26):
            s.box(x, 36, z, x + 5, 36, z + 8, "air")
    for x in range(238, 285):
        for z in range(cz - 23, cz + 24):
            r = hypot(x - cx, z - cz)
            a = atan2(z - cz, x - cx)
            if 19.1 <= r <= 22.6:
                # Measure the span as arc length on each concentric gallery.
                offset = abs((a % (pi / 6)) - pi / 12) * 20.8
                top = 2
                if offset < 4.22:
                    top = 11 + round(5 * sqrt(1 - (offset / 4.22) ** 2))
                s.box(x, top + 1, z, x, 18, z, TILE)
                if offset >= 4.22:
                    s.box(x, 0, z, x, 5, z, SHELL)
                if offset < 4.22 and r < 20.2:
                    s.set(x, top + 1, z, SHELL)
                offset = abs((a % (pi / 12)) - pi / 24) * 20.8
                if offset < 1.85:
                    s.box(x, 26 + round(2 * sqrt(1 - (offset / 1.85) ** 2)), z, x, 30, z, TILE)
                else:
                    s.box(x, 19, z, x, 30, z, TILE)
            # One crescent of grand, partially submerged steps. The other
            # side of the bath is open to a single monumental stair.
            if 11 <= r < 20 and sin(a) > 0.63:
                h = 3 + floor(r - 11)
                s.box(x, 1, z, x, h, z, TILE)
                s.set(x, h, z, SHELL if h % 2 else TILE)
    for rr, yy, block in (
        (22.8, 18, SHELL),
        (23.4, 19, TILE),
        (22.8, 20, HALF),
        (23.2, 29, SHELL),
        (23.1, 30, TILE),
    ):
        _round(s, cx, cz, yy, yy, rr, 18.5, block)
    # Floating ring of light above the upper gallery.
    for x, z in _points(cx, cz, 21, 24, 0.5):
        s.set(x, 19, z, PRISM)
        _fill_light(s, x, 24, z, 14)
    for x, z in _points(cx, cz, 19, 12):
        _round(s, x, z, 0, 5, 1.6, 0, SHELL)
        _round(s, x, z, 2, 2, 1.6, 0, PRISM)
        _round(s, x, z, 6, 6, 1.7, 0, HALF)
        _fill_light(s, x, 14, z, 13)
    # Nested steps in the roof reveal more of the central sky as the camera
    # turns. The oculus also makes a full-height sunlit shaft on the water.
    for i in range(5):
        _round(s, cx, cz, 30 + i, 31 + i, 20.4 - i, 18.8 - i, TILE)
        _round(s, cx, cz, 30 + i, 30 + i, 19.5 - i, 18.6 - i, SHELL)
    _skylight(s, cx, cz, 14.3, 34, 37)
    _steps(s, 261, -3, "north", 3, 17)
    s.box(257, 20, -29, 265, 20, -20, TILE)
    s.box(249, 1, -31, 273, 32, -31, TILE)
    s.box(256, 18, -31, 266, 31, -31, SHELL)
    _arch(s, -31, -31, 261, 3, 25, 4, across=False, bottom=21, face=-30)
    s.box(258, 20, -31, 264, 20, -27, TILE)
    s.box(258, 20, -37, 264, 20, -31, TILE)
    _fill_light(s, 261, 25, -30, 12)
    for z in (30, 36):
        for x in range(242, 284, 7):
            s.box(x, 1, z, x + 1, 4, z, TILE)
            s.box(x, 5, z, x + 1, 31, z, "quartz_pillar[axis=y]")
            _fill_light(s, x, 16, z - 1, 13)
    # A last bullseye in the wall, exactly concentric with the cyan pipe.
    for x, r, block in ((284, 6, TILE), (285, 5, SHELL), (286, 4, ICE), (287, 3, AQUA)):
        s.box(x, 4, -8, x, 16, 8, block)
        _porthole(s, x, x, 8, 0, r)
    for y, z in ((8, -4), (8, 4), (12, 0), (4, 0)):
        s.set(286, y, z, PRISM)


def _ride(s):
    s.rail([(0, 8, 0), (12, 8, 0)], "gray_concrete", closed=True)
    from stages import echo_office
    echo_office.route(s)
    s.rail(
        [
            (56, 8, -9),
            (66, 8, -9),
            (77, 7, -5),
            (89, 6, 4),
            (101, 6, 10),
        ],
        "yellow_concrete",
    )
    s.rail(
        [
            (101, 6, 10),
            (114, 6, 10),
            (126, 6, 10),
            (137, 7, 8),
            (149, 9, 3),
            (161, 10, -4),
            (173, 9, -10),
            (185, 7, -11),
        ],
        "white_concrete",
    )
    s.rail(
        [
            (185, 7, -11),
            (198, 6, -8),
            (209, 7, -3),
            (221, 9, 5),
            (233, 10, 11),
            (245, 9, 12),
            (258, 8, 8),
            (271, 8, 3),
            (283, 8, 0),
        ],
        GLASS,
    )
    s.rail([(283, 8, 0), (292, 8, 0), (304, 8, 0)], AQUA, closed=True)
    for x, y, z in s.points():
        if 66 < x < 288:
            s.box(x, 0, z, x, y - 3, z, "quartz_pillar[axis=y]")
            for ox, oz in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                s.set(x + ox, 0, z + oz, TILE)
    s.look((63, 8, -9), (82, 13, 0), 0.46, 15)
    s.look((131, 6, 9), (157, 23, 1), 0.63, 24)
    s.look((171, 9, -10), (189, 9, -11), 0.36, 15)
    s.look((202, 6, -6), (218, 16, 1), 0.60, 18)
    s.look((240, 10, 12), (264, 28, 6), 0.68, 25)
    s.look((273, 8, 2), (287, 8, 0), 0.48, 13)
    # These cues are deliberately sparse. Nothing moves in the empty office.
    s.cue((70, 8, -8), (77, 4, -10), "foam")
    s.cue((117, 6, 10), (124, 4, 7), "steam")
    s.cue((146, 8, 4), (155, 4, 5), "splash")
    s.cue((199, 6, -8), (207, 2, 1), "bubbles")
    s.cue((231, 10, 10), (239, 4, 7), "foam")
    s.cue((255, 8, 9), (266, 4, 10), "steam")


def _bounce(s):
    # Fill light for the unshaded client. The first room has low-albedo
    # ceiling boards. Keep the outside bays dark but wash the paper beside
    # the rail with a second, reflected pool of light per fluorescent pair.
    pts = s.points()
    route = {}
    for (x, y, z), (u, v, w) in zip(pts, pts[1:]):
        for xx in range(x, u):
            f = (xx - x) / (u - x)
            route[xx] = y + (v - y) * f, z + (w - z) * f

    def wash(x, y, z, b=14):
        h, k = route[x]
        if (h - y) ** 2 + (k - z) ** 2 > 8:
            _fill_light(s, x, y, z, b)

    for x in range(18, 64):
        _, k = route[x]
        for z in range(round(k) - 17, round(k) + 18):
            if s.get(x, 8, z) != "air":
                continue
            close = abs(z - k) < 10
            wall = any(s.get(x + u, 8, z + v) == PAPER for u, v in ((1, 0), (-1, 0), (0, -1), (0, 1)))
            if wall and not (x + z) % 3:
                wash(x, 8, z, 15 if close else 13)
                if close:
                    wash(x, 6, z, 13)
            if x % 3 == 0 and z % 4 == 1 and close:
                wash(x, 10, z, 15)
    for x in range(66, 104, 5):
        for z in range(-16, 18, 5):
            wash(x, 8, z, 14)
            wash(x, 12, z, 13)
            if (x + z) % 2 == 0:
                wash(x, 17, z, 12)
    for x in range(104, 127, 4):
        for z in (7, 13):
            wash(x, 7, z)
    # Bounce from the pool onto the piers, and soft reflection off both
    # faces of the bridge. Keep the high vault less bright than direct sun.
    for sign in (-1, 1):
        for x in range(129, 189, 6):
            for y in (6, 13, 18):
                wash(x, y, 17 * sign, 14)
                wash(x, y, 29 * sign, 12)
            wash(x, 23, 14 * sign, 13)
        for x in (134, 150, 166, 182):
            wash(x, 10, 33 * sign, 13)
    for x in (161, 170, 185, 190):
        for z in range(-16, 18, 5):
            for y in (7, 13, 18):
                wash(x, y, z, 14)
            if x < 189:
                wash(x, 25, z, 13)
    for x in range(193, 236, 6):
        for z in (-17, 17):
            for y in (6, 12, 18):
                wash(x, y, z, 14 if y < 16 else 12)
        for z in (-9, 3, 10):
            if x <= 201 or x >= 225:
                wash(x, 9, z, 14)
                wash(x, 15, z, 14)
    # Each arch reads in front of the one behind it even on low brightness.
    for x in (186, 190, 234, 238):
        y, z, r = (8, -11, 5) if x < 200 else (10, 11, 7)
        for yy, zz in _points(y, z, r, 16):
            if yy >= 4:
                wash(x, yy, zz, 15)
        for yy in range(6, 20, 5):
            for zz in range(-25, 26, 8):
                wash(x, yy, zz, 13)
    for r, n, h, level in (
        (17, 24, 7, 14),
        (18, 24, 14, 14),
        (18, 24, 20, 13),
        (24, 24, 8, 13),
        (25, 24, 14, 12),
        (24, 24, 23, 13),
    ):
        for x, z in _points(261, 6, r, n, 0.25):
            wash(x, h, z, level)


def build(s):
    _basin(s)
    _office(s)
    _flooded(s)
    _throat(s)
    _baths(s)
    _lens(s)
    _rotunda(s)
    s.box(288, 4, -5, 307, 13, 5, AQUA)
    s.box(288, 5, -3, 306, 11, 3, "air")
    for x in (290, 295, 301):
        for z in (-3, 3):
            s.box(x, 7, z, x, 9, z, PRISM)
    _ride(s)
    _bounce(s)
    from stages import echo_office, pools_annex
    echo_office.build(s)
    pools_annex.build(s)
