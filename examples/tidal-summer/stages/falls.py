"""Breakwater Run. Two timber races share a jungle gorge with the glass flume.

The upper log chute is behind the split waterfall. Its boat crests the
opening a little in front of the camera, so the airborne bow stays in frame.
All BOATS coordinates are local continuous positions at the base of the hull.
"""

from math import atan2, ceil, cos, floor, hypot, pi, sin, tau
from random import Random

L = 230
W = 13
P = [
    (0, 11, 0),
    (12, 7, 0),
    (21, 10, -2),
    (30, 16, -6),
    (39, 20, -11),
    (51, 22, -12),
    (62, 20, -7),
    (74, 17, -4),
    (85, 16, -2),
    (96, 19, -2),
    (106, 18, 0),
    (115, 19, 0),
    (123, 17, 3),
    (130, 23, 16),
    (137, 30, 22),
    (145, 36, 24),
    (155, 38, 23),
    (164, 34, 18),
    (171, 25, 10),
    (178, 18, 1),
    (187, 17, -4),
    (197, 18, -5),
    (206, 14, -2),
    (212, 9, 0),
    (218, 8, 0),
    (230, 8, 0),
]
BOATS = [
    dict(
        crest=4.64,  # Arrive above the receiving lip after the rider leaves the curtain.
        duration=3.8,
        points=[
            (148.5, 35.0, -6.5),
            (142.5, 29.5, -5.5),
            (136.5, 24.2, -4.5),
            (130.5, 21.7, -3.6),
            (123.5, 22.2, -2.05),
            (115.5, 24.5, -0.65),
            (108.5, 25.1, 0.50),
            (101.5, 24.15, 1.65),
            (94.5, 21.65, 2.80),
            (87.5, 17.95, 3.95),
            (81.5, 13.93, 5.1),
        ],
    ),
    dict(
        crest=8.08,
        duration=3.25,
        points=[
            (150.5, 38.35, 35.5),
            (157.5, 37.35, 35.5),
            (164.5, 33.0, 32.5),
            (170.5, 26.55, 27.5),
            (175.5, 20.6, 21.5),
            (181.5, 15.15, 14.5),
            (187.5, 13.93, 9.5),
            (194.5, 13.93, 8.5),
            (198.5, 13.93, 8.5),
        ],
    ),
]

AW = "create_waterparked:"
LAMP = AW + "brass_pool_lamp"
GLOW = "ochre_froglight"
SEA = "sea_lantern"
TILE = AW + "wave_border_tiles"
RAILX = AW + "brass_pool_railing[east=true,west=true]"
RAILZ = AW + "brass_pool_railing[north=true,south=true]"
PENNANTS = AW + "pool_pennants"
POST = AW + "brass_awning_post"
LOG = "stripped_spruce_log"
BARK = "dark_oak_wood"
TIMBER = "stripped_dark_oak_wood"
BOARD = "spruce_planks"
TEAK = "stripped_jungle_wood"
DECK = "jungle_planks"
OAK = "stripped_oak_wood"
OCHRE = "yellow_terracotta"
IRON = "create:industrial_iron_block"
BRASS = "create:brass_block"
GEAR = "create:brass_casing"
COPPER = "waxed_cut_copper"
OXIDE = "waxed_oxidized_cut_copper"
TIN = "waxed_weathered_cut_copper"
MACHINE = "create:copper_casing"
GLASS = "cyan_stained_glass"
MIST = "light_blue_stained_glass"
IVORY = "smooth_sandstone"
STONE = "tuff"
STONE2 = "andesite"
ROCK = "stone"
MOSS = "moss_block"
FERN = "azalea_leaves[persistent=true]"
JUNGLE = "jungle_leaves[persistent=true]"
FIR = "spruce_leaves[persistent=true]"
FLOWER = "flowering_azalea_leaves[persistent=true]"
AMBER = "orange_concrete"
CRIMSON = "red_concrete"
WHITE = "white_concrete"
BLUE = "cyan_concrete"
WAVE = "light_blue_concrete"
WET = "warped_planks"
DARK = "dark_prismarine"
NORTH = "north"
SOUTH = "south"
EAST = "east"
WEST = "west"


def _route(s):
    s.rail(P[:4], GLASS, closed=True)
    s.rail(P[3:10], BLUE)
    # The plane of the wide spillway crosses the gap while the raft is overhead.
    s.flight([P[9], P[11]])
    s.rail(P[11:17], AMBER)
    s.rail(P[16:22], MIST)
    s.rail(P[21:], GLASS, closed=True)


def build(s):
    _Run(s).build()


class _Run:
    def __init__(self, s):
        self.s = s
        self.rng = Random(73811)
        self.ground = {}
        self.fixtures = []
        self.visitors = []

    def build(self):
        self.bank()
        self.route()
        self.submerged()
        self.wharf()
        self.trestle()
        self.thunderhead()
        self.mill()
        self.double_drop()
        self.landing()
        self.sinkhole()
        self.supports()
        self.populate()
        self.sequence()

    def route(self):
        _route(self.s)

    def fixture(self, x, y, z, id, face="west", size="jumbo"):
        self.fixtures.append((x, y, z, id + "_" + size, face))

    def actor(self, x, y, z, yaw=-90, kind="guest", end=None, period=6):
        self.visitors.append(((x, y, z), yaw, kind, end, period))

    def boat(self, x, z, xx, zz, period=8, y=W + 1):
        self.actor(x, y, z, round(-atan2(xx - x, zz - z) * 180 / pi), "boat", (xx, y, zz), period)

    def post(self, x, z, y, h, body=LOG, band=GEAR, r=0):
        s = self.s
        if y > h:
            return
        s.box(x - r, y, z - r, x + r, h, z + r, body)
        for k in (y, h):
            s.box(x - r, k, z - r, x + r, k, z + r, band)
        if h - y >= 6:
            for k in (y + 2, h - 2):
                s.box(x - r, k, z - r, x + r, k, z + r, IRON)

    def crossbeam(self, a, b, c=TIMBER):
        if c == LOG:
            c = LOG + "[axis=" + ("z" if a[0] == b[0] else "x") + "]"
        self.s.box(*a, *b, c)

    def flag(self, x, y, z, c, dx=1):
        s = self.s
        s.box(x, y, z, x, y + 6, z, POST + "[axis=y]")
        s.set(x, y + 7, z, LAMP)
        for j in range(1, 7):
            h = round(0.7 * sin(j * 0.9))
            s.box(x + j * dx, y + 3 + h, z, x + j * dx, y + 5 + h, z, c)
            s.set(x + j * dx, y + 4 + h, z, "white_wool" if j in (2, 3) else c)

    def tree(self, x, y, z, h, r=3, kind=0):
        s = self.s
        if kind == 0:
            a = x + self.rng.randint(-2, 2)
            b = z + self.rng.randint(-2, 2)
            s.line((x, y, z), (a, y + h, b), "jungle_wood", radius=1 if h > 13 else 0)
            for i in range(5):
                u = a + round(r * cos(i * tau / 5))
                v = b + round(r * sin(i * tau / 5))
                k = y + h - 2 + i % 3
                s.line((a, y + h - 4, b), (u, k, v), "jungle_wood")
                s.ellipsoid((u, k, v), (r, 2, r), JUNGLE if i % 3 else FERN)
                if i % 2 == 1:
                    s.box(u, k - 2, v, u, k - self.rng.randint(3, 7), v, JUNGLE)
            s.ellipsoid((a, y + h + 1, b), (r + 1, 2, r + 1), FERN if h % 3 else JUNGLE)
        elif kind == 1:
            s.box(x, y, z, x, y + h, z, "spruce_log")
            for d in range(h // 3, h + 1, 2):
                width = max(1, ceil(r * (h - d) / h))
                s.ellipsoid((x, y + d, z), (width, 1.85, width), FIR)
            s.set(x, y + h + 1, z, FIR)
        else:
            s.box(x, y, z, x, y + h, z, "jungle_log")
            for j in range(9):
                a = j * tau / 9
                for t in range(1, 7):
                    u, v = x + round(t * cos(a)), z + round(t * sin(a))
                    k = y + h + round(2.6 * sin(pi * t / 6) - t * 0.3)
                    s.box(u, k - 1, v, u, k, v, JUNGLE if j % 3 else FERN)
            s.ellipsoid((x, y + h, z), (1.8, 2, 1.8), FERN)

    def bush(self, x, y, z, r=2):
        s = self.s
        s.ellipsoid((x, y, z), (r + 1, 1.7, r), FERN)
        s.ellipsoid((x + 1, y + 1, z), (r, 1.4, r), FLOWER)
        s.set(x, y + 1, z + 1, "red_wool")

    def bank(self):
        s = self.s
        s.biome(-12, -60, -100, L + 12, 94, 100, "jungle")
        # The bottom deepens towards both ends. Every water column is closed
        # below and on all four sides, including the return passage.
        s.box(-12, -2, -100, L + 12, 2, 100, STONE)
        s.box(-12, 3, -100, L + 12, W, 100, "water")
        rng = self.rng
        for x in range(-12, L + 13):
            for z in range(-100, 101):
                centre = -3 * cos(x * 0.057) + 7 * sin((x - 70) * 0.042)
                radius = 38 + 7 * sin(x * 0.078) + 5 * cos(z * 0.088 + x * 0.106)
                if 130 < x < 179 and z > 0:
                    radius += 8
                bank = abs(z - centre) - radius
                ends = max(-3 - x, x - 218) * 2.4
                rock = max(bank, ends)
                folds = (
                    sin(x * 0.29 + z * 0.16)
                    + 0.7 * cos(z * 0.28 - x * 0.31)
                    + 0.38 * sin(z * 0.69 + x * 0.41)
                )
                dry = rock + folds * 2.8
                if dry < 0:
                    shelf = 5 + 1.8 * cos(z * 0.25 + x * 0.12) + 0.65 * folds + max(0, 6 + rock * 0.33)
                    y = max(3, min(W - 1, round(shelf)))
                else:
                    # Eroded limestone with darker manganese seams at the lip.
                    rise = max(0, min(49, 1.38 * dry))
                    terrace = round(0.85 * rise + 0.15 * round(rise / 5) * 5)
                    y = round(W + 1 + terrace + max(0, sin(x * 0.11 + z * 0.091)) * min(18, rise * 0.47))
                    y = min(73, y)
                if z in (-100, 100) or x in (-12, L + 12):
                    y = max(y, W + 3)
                self.ground[x, z] = y
                if y < W:
                    c = "prismarine" if folds > 0.15 else "prismarine_bricks"
                    if y == W - 1:
                        c = STONE
                    s.box(x, 3, z, x, y, z, c)
                    if (x * 13 + z * 7) % 113 == 0:
                        s.set(x, y, z, SEA)
                    continue
                rockbase = STONE if cos(x * 0.14 + z * 0.19) < 0.5 else "cobblestone"
                s.box(x, 3, z, x, y, z, rockbase)
                band = round(18 + 1.6 * cos(x * 0.079) + 1.8 * sin(z * 0.2))
                s.box(x, 12, z, x, min(y, band), z, "mossy_cobblestone" if folds < 0 else STONE2)
                if y > band + 3:
                    end = round(26 + 2 * cos(z * 0.24 + x * 0.108))
                    s.box(x, band + 2, z, x, min(y, end), z, ROCK if folds > -0.4 else STONE2)
                if y > 34:
                    s.box(x, 32, z, x, min(y, 35), z, "granite")
                if y > 46:
                    s.box(x, 44, z, x, min(y, 47), z, STONE2)
                s.set(x, y, z, MOSS if folds > -0.4 else "grass_block")
                if y > 17 and (x * 17 + z * 7) % 78 == 0:
                    if -10 < x < 240 and abs(z) < 98:
                        s.ellipsoid((x, y, z), (1.5, 1, 1.5), FERN)
        # Large canopy masses give way to individual palms near the water.
        for i in range(380):
            x, z = rng.randint(2, 231), rng.choice((-1, 1)) * rng.randint(32, 91)
            y = self.ground[x, z]
            if y <= W or y >= 77:
                continue
            if y > 45 and i % 3 == 0:
                self.tree(x, y + 1, z, rng.randint(8, 15), 4, 1)
            elif y > 21:
                self.tree(x, y + 1, z, rng.randint(7, 13), rng.choice((2, 3)), 0)
            else:
                self.tree(x, y + 1, z, rng.randint(7, 10), 2, 2)
        for x in range(4, 231, 8):
            for d in (-1, 1):
                for z in range(28, 70):
                    h = self.ground[x, d * z]
                    if h < W + 1:
                        continue
                    if h < W + 10:
                        self.bush(x, h, d * z)
                        self.s.ellipsoid((x + 2, W, d * (z - 1)), (3, 2.4, 3), STONE2)
                    break

    def submerged(self):
        s = self.s
        s.box(-6, 4, -6, 17, W, 6, "water")
        s.box(207, 4, -6, 237, W, 6, "water")
        # Submerged forest of reefs visible through the entrance tube.
        rng = self.rng
        for x in list(range(-6, 33)) + list(range(206, 236)):
            for d in (-1, 1):
                for i in range(2):
                    z = d * rng.randint(5, 18) + (-round(max(0, x - 14) * 0.34) if x < 33 else 0)
                    y = self.ground[x, z] + 1
                    if -6 <= x <= 17 and abs(z) <= 6:
                        y = 4
                    if y >= 12:
                        continue
                    h = rng.randint(2, max(3, 12 - y))
                    if i == 1 and x % 2:
                        s.box(x, y, z, x, min(12, y + h), z, "mangrove_roots[waterlogged=true]")
                        s.set(x, y, z, SEA)
                    else:
                        c = rng.choice(
                            (
                                "fire_coral_block",
                                "brain_coral_block",
                                "horn_coral_block",
                                "bubble_coral_block",
                            )
                        )
                        s.box(x, y, z, x, min(12, y + h - 1), z, c)
                        if y + h < 13:
                            s.set(x + 1, y + h - 1, z, c)
        for x, y, z in ((14, 9, 0), (22, 12, -2)):
            self.hoop(x, y, z, 5, OXIDE, False)

    def hoop(self, x, y, z, r, b, top=True):
        s = self.s
        for j in range(96):
            u = round(r * cos(tau * j / 96))
            v = round(r * sin(tau * j / 96))
            if not top and y + u > W:
                continue
            s.set(x, y + u, z + v, b)
        for a in range(8):
            u = round(r * cos(a * tau / 8))
            v = round(r * sin(a * tau / 8))
            if top or y + u <= W:
                s.set(x, y + u, z + v, SEA)

    def pier(self, x, z, xx, zz, y):
        s = self.s
        # Uprights pass all the way down to the bed; no logs float in midair.
        for u in set(range(x, xx + 1, 6)) | {xx}:
            for v in (z, zz):
                self.post(u, v, 3, y, LOG, GEAR)
                for a in (-1, 1):
                    if x <= u + 2 * a <= xx:
                        s.line((u, y - 3, v), (u + 2 * a, y - 1, v), TIMBER)
            s.box(u, y - 1, z, u, y - 1, zz, LOG + "[axis=z]")
        s.box(x, y, z, xx, y, zz, DECK)
        for v in (z, zz):
            s.box(x, y, v, xx, y, v, LOG + "[axis=x]")
        for u in range(x + 1, xx, 8):
            s.box(u, y, z + 1, u, y, zz - 1, BOARD)

    def pavilion(self, x, y, z, w, d, c, front=1):
        s = self.s
        for a in (-w, 0, w):
            for b in (-d, d):
                self.post(x + a, z + b, y, y + 6, BARK, GEAR)
                for step in (-1, 1):
                    if -w <= a + step * 2 <= w:
                        s.line((x + a, y + 4, z + b), (x + a + step * 2, y + 6, z + b), OAK)
        for b in range(-d - 1, d + 2):
            k = y + 6 + d + 1 - abs(b)
            s.box(x - w - 1, k, z + b, x + w + 1, k, z + b, c)
            s.box(x - w - 1, k - 1, z + b, x + w + 1, k - 1, z + b, TIMBER)
            for u in range(x - w, x + w + 1, 4):
                s.set(u, k, z + b, COPPER)
        s.box(x - w - 2, y + 8 + d, z, x + w + 2, y + 8 + d, z, TIN)
        s.box(x - w + 1, y + 1, z - front * d, x + w - 1, y + 5, z - front * d, BOARD)
        for u in range(x - w + 2, x + w - 1, 3):
            s.box(u, y + 2, z - front * d, u + 1, y + 4, z - front * d, "orange_stained_glass")
            s.box(u, y + 2, z - front * (d + 1), u + 1, y + 4, z - front * (d + 1), GLOW)
        s.box(x - w, y + 6, z + d * front, x + w, y + 6, z + d * front, LOG + "[axis=x]")
        s.box(x - w + 1, y + 5, z + d * front, x + w - 1, y + 5, z + d * front, PENNANTS + "[axis=x]")
        for u in (x - w + 1, x + w - 1):
            s.set(u, y + 4, z, GLOW)
            s.box(u, y + 5, z, u, y + 6 + d, z, "chain[axis=y]")
        s.box(x - w + 1, y, z, x + w - 1, y, z, TEAK)
        s.box(
            x - w + 1,
            y + 1,
            z,
            x + w - 1,
            y + 1,
            z,
            AW + "slatted_pool_bench[facing=" + ("south" if front > 0 else "north") + "]",
        )

    def dockside(self, x, z, h, flag):
        s = self.s
        for a in (-2, 2):
            for b in (-2, 2):
                self.post(x + a, z + b, 6, h + 4, LOG, GEAR)
        s.box(x - 3, h, z - 3, x + 3, h, z + 3, BOARD)
        for t in range(4):
            r = 4 - t
            s.box(x - r, h + 5 + t, z - r, x + r, h + 5 + t, z + r, flag if t % 2 == 0 else COPPER)
        s.box(x - 3, h + 1, z - 3, x + 3, h + 1, z - 3, RAILX)
        s.box(x - 3, h + 1, z + 3, x + 3, h + 1, z + 3, RAILX)
        s.set(x, h + 1, z, AW + "brass_lifeguard_chair[facing=south]")
        s.set(x, h + 4, z, LAMP)
        self.flag(x, h + 9, z, "red_wool")

    def wharf(self):
        s = self.s
        s.box(29, 11, -33, 67, W, -17, "water")
        s.box(29, W + 1, -33, 67, 43, -17, "air")
        self.pier(30, -33, 67, -21, 14)
        self.pier(35, -20, 39, -16, 14)
        self.pier(53, -20, 57, -16, 14)
        self.pavilion(43, 14, -27, 8, 4, CRIMSON)
        self.pavilion(60, 14, -28, 5, 3, OXIDE)
        self.dockside(31, -26, 19, CRIMSON)
        for u in (31, 36, 41, 46, 51, 56, 61, 66):
            s.set(u, 15, -21, GEAR)
            s.set(u, 16, -21, LAMP)
        for u in (37, 55):
            for d in (-2, 2):
                s.box(u + d, 15, -19, u + d, 15, -17, RAILZ)
                s.set(u + d, 15, -16, BRASS)
            for v in (-19, -17):
                s.set(u, 14, v, TILE)
        for u in (39, 46, 51, 57, 63):
            s.set(u, 15, -26, AW + "brass_cafe_table[axis=x]")
        for u in (33, 44, 62):
            self.fixture(u, 14, -19, "fountain_nozzle", "south", "large")
        self.actor(38, 15, -25, -90, "guest", (50, 15, -25), 7)
        self.actor(48, 15, -22, 90, "guest", (42, 15, -22), 5)
        self.actor(57, 15, -24, 0, "guest", (63, 15, -24), 4.5)
        self.actor(37, 15, -17, 0, "lifeguard")
        self.actor(55, 15, -17, 0)
        self.actor(52, 15, -23, -80)
        self.actor(39, 15, -22, 60)
        self.actor(32, 20, -25, 0, "lifeguard")
        self.boat(34, -13, 46, -15, 8)
        self.boat(52, -14, 65, -15, 9)
        # A pontoon on the opposite bank gives the launch boats a return route.
        self.pier(33, 12, 46, 18, 14)
        self.pavilion(39, 14, 15, 5, 2, AMBER, -1)
        self.actor(35, 15, 12, -90, "guest", (42, 15, 12), 5)
        self.boat(44, 9, 34, 7, 7)
        self.boat(65, 10, 57, 5, 6)
        # Stacks of barked timber identify the raw-log chute depot.
        for k in range(3):
            for v in range(4 - k):
                s.box(52, 15 + k, -32 + v, 59, 15 + k, -32 + v, "spruce_log[axis=x]")

    def trestle(self):
        s = self.s
        # A high perpendicular log race over the entrance lake. The water
        # is a real, level channel with an open top and sealed log sides.
        x = 74
        for z in (-36, -24, -13, 10, 23, 36):
            for dx in (-3, 3):
                self.post(x + dx, z, 5, 30, BARK, GEAR)
                for d in (-1, 1):
                    s.line((x + dx, 24, z), (x + dx, 30, z + 6 * d), TEAK)
                s.line((x + dx, 17, z), (x - dx, 22, z), LOG)
            s.box(x - 4, 30, z, x + 4, 30, z, LOG + "[axis=x]")
            s.box(x - 3, 24, z, x + 3, 24, z, GEAR)
            s.set(x - 4, 30, z, LAMP)
        for side in (-1, 1):
            u = x + side * 3
            s.box(u, 31, -41, u, 34, 41, LOG + "[axis=z]")
            s.box(u, 35, -41, u, 35, 41, GEAR)
            for z in range(-40, 41, 7):
                s.box(u, 31, z, u, 35, z, IRON)
                s.set(u, 36, z, LAMP)
            s.box(u, 29, -13, u, 29, 10, LOG + "[axis=z]")
        s.box(x - 2, 31, -41, x + 2, 32, 41, BOARD)
        s.box(x - 2, 33, -41, x + 2, 34, 41, "water")
        for z in (-41, 41):
            s.box(x - 2, 33, z, x + 2, 34, z, GEAR)
        self.boat(x, -26, x, 18, 12.6, 35)
        for z in (-11, 9):
            self.fixture(69, 30, z, "flume_spillway", "west")
            s.box(68, 29, z - 1, 71, 29, z + 1, COPPER)
            self.fixture(69, 14, z, "splash_wheel", "west")
        # A rope catwalk returns staff from the headgate. The load-bearing
        # cables have a sag, with paired short suspenders under each lamp.
        for sign in (-1, 1):
            p = None
            for z in range(-37, 37):
                u = 90 + sign * 2
                h = 35 + round(10 * (z / 37) ** 2)
                if p:
                    s.line(p, (u, h, z), TIMBER)
                p = (u, h, z)
                if z % 6 == 0:
                    s.box(u, 33, z, u, h, z, "chain[axis=y]")
                    s.set(u, 33, z, LAMP)
                s.set(u, 32, z, RAILZ)
        s.box(88, 31, -37, 92, 31, 36, BOARD)
        for z in (-36, 35):
            for u in (88, 92):
                self.post(u, z, 5, 45, LOG, BRASS)
            self.flag(90, 44, z, "orange_wool")
            s.box(88, 43, z, 92, 44, z, LOG + "[axis=x]")
        self.actor(90, 32, -20, 0, "guest", (90, 32, 10), 16)
        self.actor(91, 32, 18, 180, "lifeguard", (91, 32, -1), 10)

    def sheet(self, x, z, lo, hi, w, face="west"):
        s = self.s
        dx, dz = {"west": (-1, 0), "east": (1, 0), "south": (0, 1), "north": (0, -1)}[face]

        def at(a, t):
            return x + dx * a + dz * t, z + dz * a + dx * t

        for v in range(-w - 1, w + 2):
            ax, az = at(0, v)
            if abs(v) > w:
                s.box(ax, lo - 1, az, ax, hi + 1, az, "mossy_cobblestone")
                continue
            bx, bz = at(-1, v)
            fx, fz = at(1, v)
            s.box(bx, lo - 1, bz, bx, hi, bz, "blue_ice" if v % 3 else "packed_ice")
            for y in range(lo + 2 + (v % 3), hi, 8):
                if v % 2:
                    s.set(bx, y, bz, SEA)
            s.set(ax, lo - 1, az, STONE)
            s.box(ax, lo, az, ax, hi, az, "water")
            s.box(fx, lo, fz, fx, hi, fz, MIST if (v * 7) % 5 else GLASS)
            s.set(ax, hi + 1, az, FERN)
            for y in range(lo, lo + 2 + ((v * 7 + 1) % 3)):
                s.set(fx, y, fz, "white_stained_glass" if y == lo else MIST)
        for v in (-w - 1, w + 1):
            ax, az = at(1, v)
            self.bush(ax, hi, az)
            for k in range(1 + (hi - lo) // 6):
                s.ellipsoid((ax, lo + 6 * k, az), (2, 2.6, 2), STONE2 if k % 2 else "mossy_cobblestone")

    def thunderhead(self):
        s = self.s
        # Water divides at the rock saddle. A joined spillway spans the
        # opening above the airborne boat and the rider's flume.
        for side in (-1, 1):
            lo, hi = (-45, -10) if side < 0 else (14, 45)
            for z in range(lo, hi + 1):
                height = 41 + round(4 * sin(z * 0.28) + 3 * cos(z * 0.46))
                d = round(2 * cos(z * 0.37))
                s.box(114 + d, 9, z, 123 + d, height, z, STONE)
                s.box(114 + d, 17, z, 123 + d, 20, z, "mossy_cobblestone")
                s.box(114 + d, 29, z, 123 + d, 32, z, STONE2)
                s.box(113 + d, height, z, 124 + d, height + 1, z, MOSS)
            for z in (17 * side, 26 * side, 35 * side):
                y = 42 + round(4 * sin(z * 0.28) + 3 * cos(z * 0.46))
                self.tree(118, y, z, 12, 3)
                self.bush(115, y, z)
            for x, y, z, r in ((114, 15, 26, 4), (112, 24, 29, 4), (113, 32, 24, 3), (114, 20, 33, 5)):
                s.ellipsoid((x, y, z * side), (r, r * 1.45, r + 1), STONE2)
                self.bush(x - 2, y + r, z * side)
            self.sheet(112, side * 21, W + 1, 37, 5)
            self.sheet(114, side * 36, W + 1, 32, 3)
            for z in (18 * side, 23 * side):
                self.fixture(109, 37, z, "flume_spillway", "west")
                s.box(108, 36, z - 1, 112, 36, z + 1, COPPER)
                self.fixture(109, 14, z, "pulse_geyser", "west", "large")
        s.box(113, 31, -13, 123, 41, 16, STONE)
        s.box(113, 41, -14, 123, 42, 17, MOSS)
        self.aqueduct()
        s.box(113, 43, -14, 121, 43, 16, DECK)
        self.pavilion(117, 43, 2, 3, 5, CRIMSON)
        self.flag(115, 55, 1, "yellow_wool")
        for z in (-9, 11):
            self.tree(117, 43, z, 11, 3)
        for z in (-9, 11):
            self.fixture(108, 14, z, "fountain_nozzle", "west", "medium")
        self.boat(94, -12, 104, -13, 7)
        self.boat(101, 17, 89, 15, 6.8)
        self.actor(103, 14, -6, 110, "swimmer", (91, 14, -5), 8)
        self.actor(102, 14, 10, -30, "swimmer", (106, 14, 15), 5.5)

    def aqueduct(self):
        """An open timber span gives both the raft and the rider room to fly."""
        s = self.s
        # Warm soffit, steel ribs and paired pipe runs above the water.
        s.box(99, 38, -6, 114, 40, 10, BOARD)
        s.box(99, 40, -6, 114, 40, 10, TIN)
        for z in (-6, 10):
            s.box(99, 41, z, 113, 42, z, COPPER)
            s.box(99, 43, z, 113, 43, z, RAILX)
            s.box(99, 31, z, 113, 32, z, LOG + "[axis=x]")
            s.box(99, 33, z, 113, 33, z, TIN)
            for x in (99, 106):
                s.line((x, 32, z), (x + 7, 39, z), TIMBER)
                s.line((x, 39, z), (x + 7, 32, z), TIMBER)
                s.set(x + 3, 36, z, BRASS)
        for x in (99, 106, 113, 119):
            for z in (-6, 10):
                s.box(x, 31, z, x, 41, z, LOG)
                for h in (31, 35, 39, 41):
                    s.set(x, h, z, GEAR)
                    s.set(x - 1, h, z, LAMP)
            s.box(x, 30, -9, x, 31, 13, LOG + "[axis=z]")
            s.box(x, 31, -9, x, 31, 13, TIN)
            for z in range(-8, 13, 4):
                s.set(x, 30, z, LAMP)
            for side in (-1, 1):
                z = 2 + 10 * side
                if x != 106:
                    self.post(x, z, 7, 31, BARK, GEAR, 1)
                    for h in (17, 24):
                        s.set(x - 2, h, z, LAMP)
                        s.set(x - 2, h + 1, z, BRASS)
                    s.line((x, 25, z), (x, 30, z - 5 * side), LOG)
                s.line((x, 31, z), (x, 39, z - 2 * side), COPPER)
        # These five adjacent spillways cover the *start* of the gap.
        # Their outer strips must fall all the way to the pool at y=13.
        for z in range(-4, 9, 3):
            self.fixture(100, 41, z, "flume_spillway", "west")
            s.box(99, 32, z - 1, 99, 39, z + 1, DARK)
            s.box(99, 33, z, 99, 38, z, TIN)
            s.box(101, 37, z, 113, 37, z, COPPER)
            for x in (102, 106, 110):
                s.set(x, 37, z, MACHINE)
            s.set(99, 38, z, SEA)
        # Fill the channel behind the outlets, with a capped connection
        # to the sluice house on the old stone face.
        s.box(102, 41, -5, 112, 41, 9, "water")
        s.box(112, 41, -5, 112, 41, 9, TIN)
        for z in range(-4, 9, 3):
            s.set(112, 41, z, "iron_bars[east=false,west=false,north=true,south=true]")

    def timberwheel(self, x, y, z, r):
        s = self.s
        for a in range(10):
            t = a * tau / 10
            for d in (-1, 1):
                s.line((x, y, z + d), (x + r * cos(t), y + r * sin(t), z + d), OAK)
        for i in range(120):
            a = i * tau / 120
            u, v = round(r * cos(a)), round(r * sin(a))
            for d in (-1, 1):
                s.set(x + u, y + v, z + d, BARK)
            if i % 6 == 0:
                s.box(x + u, y + v, z - 2, x + u, y + v, z + 2, COPPER)
                s.set(x + u, y + v, z - 2, GEAR)
        s.box(x - 1, y - 1, z - 3, x + 1, y + 1, z + 3, IRON)
        s.set(x, y, z - 3, LAMP)

    def mill(self):
        s = self.s
        s.box(46, W + 1, 16, 70, 41, 29, "air")
        self.pier(48, 18, 68, 29, 15)
        self.pavilion(58, 15, 24, 9, 4, TIN, -1)
        s.box(49, 22, 25, 67, 35, 29, BOARD)
        for u in range(50, 68, 4):
            s.box(u, 25, 25, u + 2, 32, 25, "orange_stained_glass")
            s.box(u, 25, 26, u + 2, 32, 26, GLOW)
            self.post(u - 1, 24, 20, 36, BARK, BRASS)
        self.timberwheel(58, 22, 16, 8)
        s.box(47, 34, 14, 67, 35, 24, TIMBER)
        s.box(47, 35, 14, 67, 35, 14, OXIDE)
        s.box(47, 36, 14, 67, 36, 14, RAILX)
        self.fixture(55, 33, 15, "flume_spillway", "north")
        self.fixture(61, 33, 15, "flume_spillway", "north")
        self.fixture(58, 20, 11, "splash_wheel", "north")
        self.post(58, 11, 8, 19, LOG, GEAR, 1)
        self.post(48, 17, 8, 34, LOG, GEAR)
        self.post(66, 17, 8, 34, LOG, GEAR)
        for v in (17, 23):
            self.actor(52, 36, v, -90, "guest", (61, 36, v), 8)
        self.flag(48, 36, 16, "yellow_wool")
        self.flag(66, 36, 16, "red_wool")
        # Rust-coloured canopy at the downstream mooring.
        self.pier(82, 27, 106, 36, 15)
        self.pavilion(99, 15, 32, 6, 3, CRIMSON, -1)
        self.actor(88, 16, 27, -90, "guest", (104, 16, 27), 10)
        self.actor(104, 16, 28, 150, "lifeguard")
        self.boat(87, 23, 103, 22, 8)
        self.boat(82, -23, 99, -26, 9)
        self.tree(84, 16, 33, 11, 3, 2)
        self.tree(106, 16, 35, 9, 3, 2)
        self.fixture(85, 16, 29, "index_sprinkler", "north", "large")

    def race(self, knots):
        # Section the square cut flume perpendicular to the horizontal spline.
        # Steel bands enclose a pale water trough, with bark-faced bulwarks.
        s = self.s
        cells = {}
        for a, b in zip(knots, knots[1:]):
            dx, dy, dz = (v - u for u, v in zip(a, b))
            length = hypot(dx, dz)
            for x in range(floor(min(a[0], b[0])) - 4, ceil(max(a[0], b[0])) + 4):
                for z in range(floor(min(a[2], b[2])) - 4, ceil(max(a[2], b[2])) + 4):
                    u, v = x + 0.5 - a[0], z + 0.5 - a[2]
                    t = (u * dx + v * dz) / (length * length)
                    if t < -0.04 and a == knots[0] or t > 1.04 and b == knots[-1]:
                        continue
                    t = min(1.0, max(0.0, t))
                    dist = hypot(u - t * dx, v - t * dz)
                    if dist > 4.35 or dist >= cells.get((x, z), (100,))[0]:
                        continue
                    cells[x, z] = (dist, a[1] + dy * t, "x" if abs(dx) > abs(dz) else "z", abs(dy) / length)
        for (x, z), (radius, height, axis, slope) in cells.items():
            # Set the recessed middle bed just under the uphill edge of a
            # moving two-seat hull, leaving the rails at full height.
            y = floor(height - 0.55 - (1.8 * slope if radius < 2.25 else 0.0)) - 1
            if y < W:
                continue
            if radius >= 2.75:
                c = BARK if radius < 3.6 else LOG + "[axis=" + axis + "]"
                s.box(x, y - 2, z, x, y + 1, z, c)
                if radius >= 3.4 and (x + z) % 5 == 0:
                    s.box(x, y - 2, z, x, y + 1, z, GEAR)
                    s.set(x, y + 2, z, LAMP)
                if 2.75 <= radius < 3.6:
                    s.set(x, y + 1, z, OAK)
            else:
                s.box(x, y - 2, z, x, y - 1, z, WET if radius < 1.75 else TILE)
                s.set(x, y, z, MIST if (x + z) % 7 else "white_stained_glass")
        for a, b in zip(knots, knots[1:]):
            x, y, z = map(floor, a)
            if y < W + 6:
                continue
            dx, dz = b[0] - a[0], b[2] - a[2]
            u, v = round(4 * dz / hypot(dx, dz)), round(-4 * dx / hypot(dx, dz))
            for sign in (-1, 1):
                self.post(x + sign * u, z + sign * v, 6, y - 4, LOG, GEAR)
                s.line((x + sign * u, y - 8, z + sign * v), (x, y - 4, z), BARK)
            s.line((x - u, y - 4, z - v), (x + u, y - 4, z + v), MACHINE)

    def double_drop(self):
        s = self.s
        # The left chute launches into the waterfall. The right one is visible
        # beside the rider throughout the descent into the transfer lagoon.
        self.race(BOATS[0]["points"][:5])
        self.race(BOATS[1]["points"][:7])
        self.pier(149, -15, 166, 0, 34)
        self.pier(130, 29, 149, 43, 37)
        self.pavilion(158, 34, -7, 7, 6, OXIDE)
        self.pavilion(139, 37, 36, 7, 6, CRIMSON)
        for x, y, z, sign in ((155, 34, -7, 1), (139, 37, 35, -1)):
            s.box(x - 6, y - 1, z - 2, x + 6, y - 1, z + 2, DARK)
            s.box(x - 5, y, z - 2, x + 5, y, z + 2, "water")
            s.box(x - 6, y + 1, z - 2, x + 6, y + 2, z + 2, "air")
            self.crossbeam((x - 6, y, z - 3), (x + 6, y, z - 3), LOG)
            self.crossbeam((x - 6, y, z + 3), (x + 6, y, z + 3), LOG)
            self.actor(x - 4, y + 1, z + sign * 4, -90, "guest", (x + 4, y + 1, z + sign * 4), 6)
            self.actor(x + 1, y + 1, z - sign * 4, 10, "lifeguard")
            self.boat(x - 3, z, x + 3, z, 5, y + 1)
        # An air gap above the summit. Spectators on the upper gantry watch
        # the simultaneous descent of both boats instead of blocking the track.
        s.box(153, 44, 0, 157, 44, 31, BOARD)
        for u in (153, 157):
            s.box(u, 45, 0, u, 45, 31, RAILZ)
            for z in (1, 30):
                self.post(u, z, 4, 46, BARK, GEAR)
                s.set(u, 47, z, GLOW)
                s.line((u, 36, z), (u, 43, z + (7 if z == 1 else -7)), OAK)
            for v in range(3, 29, 6):
                s.set(u, 45, v, LAMP)
        for u in (153, 157):
            self.flag(u, 46, 30, "orange_wool")
        self.actor(154, 45, 4, 0, "guest", (154, 45, 28), 15)
        self.actor(156, 45, 26, 180, "guest", (156, 45, 11), 11)
        # Timber horses support the ascending, open flume.
        for i in (13, 14, 15, 16, 17, 18):
            x, y, z = P[i]
            for sign in (-1, 1):
                v = z + sign * 4
                self.post(x, v, 7, y - 4, LOG, GEAR)
                s.line((x, y - 8, v), (x, y - 4, z), BARK)
            sill = y - (5 if i == 18 else 4)
            s.box(x, sill, z - 4, x, sill, z + 4, LOG + "[axis=z]")
            s.set(x, y - 4, z, GEAR)
        self.fixture(137, 23, 15, "bridge_spout", "south")
        self.fixture(146, 29, 17, "tipping_bucket", "south")
        self.post(137, 15, 7, 22, LOG, GEAR)
        self.post(146, 17, 3, 28, LOG, GEAR)
        self.fixture(157, 34, 5, "flume_spillway", "west")
        self.post(157, 5, 7, 33, LOG, GEAR)
        # Opposite cliff face is visible from the high part of the lift.
        for a in range(3):
            x = 134 + 14 * a
            h = 38 + 6 * a
            s.box(x - 7, W, 48, x + 7, h, 57, STONE)
            s.box(x - 7, h, 48, x + 7, h + 1, 57, MOSS)
            self.sheet(x, 47, W + 1, h - 2, 4, "north")
            self.tree(x - 4, h + 2, 52, 12, 4)
            self.tree(x + 5, h + 2, 53, 8, 3, 1)
            # Place each lip behind the gantry and cut a catch pool into
            # the rocky bank. Keep the overhangs clear of the falling arc.
            s.box(x - 1, W + 1, 44, x + 1, h - 1, 45, "air")
            s.box(x - 1, W - 2, 44, x + 1, W, 45, "water")
            s.box(x - 1, W - 3, 44, x + 1, W - 3, 45, DARK)
            self.fixture(x, h - 1, 47, "flume_spillway", "north")
            s.box(x - 1, h - 2, 46, x + 1, h - 2, 48, TIN)
        self.boat(133, 35, 144, 39, 7)

    def landing(self):
        s = self.s
        # Pair of low boardwalks at the splashdown pool.
        self.pier(162, -27, 198, -19, 14)
        self.pier(179, -18, 183, -13, 14)
        self.pavilion(171, 14, -23, 7, 3, TIN)
        self.pavilion(191, 14, -23, 6, 3, AMBER)
        self.dockside(179, -24, 21, AMBER)
        for u in (164, 169, 174, 187, 192, 197):
            s.set(u, 15, -19, LAMP)
        for u in (167, 175, 190):
            self.actor(u, 15, -20, 0, "guest")
        self.actor(179, 15, -17, 0, "lifeguard")
        self.actor(181, 15, -14, -25)
        self.boat(171, -15, 177, -11, 6.2)
        self.boat(186, -13, 196, -14, 6.5)
        self.boat(167, -5, 157, -9, 7)
        for x, z in ((167, -11), (181, -7), (184, 3), (194, 0)):
            self.fixture(x, 14, z, "fountain_nozzle", "south" if z < 0 else "north", "large")
        self.fixture(188, 14, 16, "wave_maker", "north")
        self.fixture(197, 14, 14, "wave_maker", "north")
        self.actor(161, 14, -14, 55, "swimmer", (155, 14, -18), 6)
        self.pier(182, 21, 209, 28, 14)
        self.pavilion(191, 14, 25, 7, 3, CRIMSON, -1)
        self.tree(205, 15, 24, 14, 4, 2)
        self.actor(204, 15, 21, 90, "guest", (189, 15, 21), 8)
        self.actor(201, 15, 23, 110, "lifeguard")
        self.boat(199, 17, 192, 19, 6.2)
        for u in (184, 196):
            self.fixture(u, 15, 24, "index_sprinkler", "north", "medium")
        # Mossy step waterfalls and an exposed ledge behind the transfer pier.
        for i, (u, r, k) in enumerate(((173, 6, 35), (190, 7, 44), (205, 5, 37))):
            s.box(u - r - 1, W, -47, u + r + 1, k, -32, STONE)
            s.box(u - r - 1, k, -47, u + r + 1, k + 1, -32, MOSS)
            self.sheet(u, -31, W + 1, k - 2, r, "south")
            self.tree(u + 2, k + 2, -39, 11, 3, 0)
            self.fixture(u, k, -31, "flume_spillway", "south")
            s.box(u - 1, k - 1, -34, u + 1, k - 1, -30, COPPER)

    def sinkhole(self):
        s = self.s
        for sign in (-1, 1):
            z = -2 + sign * 14
            s.box(205, 10, z - 7, 223, 30, z + 7, STONE)
            s.ellipsoid((211, 24, z), (8, 11, 8), STONE2)
            s.ellipsoid((211, 32, z), (7, 4, 8), MOSS)
            self.sheet(204, z, W + 1, 30, 4)
            self.tree(209, 35, z, 10, 3)
            self.fixture(202, 31, z, "flume_spillway", "west")
        # A break in the roof shifts to dark teal as the flume submerges.
        s.box(205, 24, -13, 216, 31, 12, STONE)
        s.box(205, 32, -14, 216, 33, 12, MOSS)
        s.box(214, 17, -14, 233, 39, 14, STONE)
        # The second fall is fed at the top of the cave. Water crosses
        # the mouth before the slide disappears below the lake.
        for z in (-6, -3, 0, 3):
            self.fixture(205, 31, z, "flume_spillway", "west")
            s.box(205, 24, z - 1, 205, 25, z + 1, OXIDE)
            s.set(205, 25, z, SEA)
        s.box(202, 24, -7, 203, 31, 4, "air")
        s.box(209, 4, -6, 236, W, 6, "water")
        for x in (212, 219, 226, 233):
            self.hoop(x, 8, 0, 5, DARK, False)
            for d in (-1, 1):
                s.ellipsoid((x, 6, 5 * d), (2, 2.3, 1.5), "prismarine_bricks")
                s.set(x - 1, 7, 4 * d, SEA)
        for x in (212, 217, 225, 231):
            for sign in (-1, 1):
                s.box(x, 4, sign * 4, x, 6, sign * 4, "brain_coral_block")
        for i in range(6):
            x = 211 + i * 4
            s.box(x, 12, -3 - i % 2, x + 1, 16, -3 - i % 2, DARK)
            s.set(x, 12, -3 - i % 2, SEA)

    def supports(self):
        for i in (0, 1, 2, 22, 23, 24, 25):
            x, y, z = P[i]
            self.post(x, z, 3, y - 4, DARK, GEAR)
        for i in (3, 4, 5, 6, 7, 8, 9, 11, 12, 19, 20, 21):
            x, y, z = P[i]
            self.post(x, z, 3, y - 4, LOG, GEAR)
            if y > 19:
                self.s.disc(x, y - 5, z, 1, COPPER)

    def populate(self):
        for x, y, z, id, face in self.fixtures:
            a = 0 if id.endswith("_medium") else 1
            h = int(a and id.startswith(("tipping_bucket", "splash_wheel")))
            self.s.box(x - a, y, z - a, x + a, y + h, z + a, "air")
            self.s.box(x - a, y - 1, z - a, x + a, y - 1, z + a, GEAR)
            if y == W + 1:
                k = y - 2
                while k >= 3 and self.s.get(x, k, z) == "water":
                    self.s.set(x, k, z, DARK)
                    k -= 1
            self.s.fixture(x, y, z, id, face)
        for p, yaw, kind, end, period in self.visitors:
            self.s.npc(p, yaw, kind, end, period)

    def sequence(self):
        s = self.s
        for idx, target, weight, span in (
            (3, (56, 23, -16), 0.22, 12),
            (4, (56, 19, -24), 0.31, 15),
            (6, (75, 26, -1), 0.26, 13),
            (8, (113, 25, -1), 0.32, 16),
            (9, (119, 27, -1), 0.67, 16),
            (10, (114, 27, 0), 1.0, 16),
            (12, (149, 35, 31), 0.22, 16),
            (14, (151, 35, 32), 0.31, 15),
            (16, (177, 22, 26), 0.55, 17),
            (17, (179, 18, 17), 0.42, 13),
            (19, (199, 20, -4), 0.26, 14),
            (21, (208, 16, -1), 0.31, 10),
        ):
            s.look(P[idx], target, weight, span)
        for i, x, y, z, kind in (
            (1, 17, 10, 1, "bubbles"),
            (2, 27, 13, -6, "bubbles"),
            (3, 31, 15, -8, "splash"),
            (4, 43, 15, -16, "foam"),
            (5, 57, 17, 11, "splash"),
            (6, 69, 23, -11, "splash"),
            (7, 77, 14, -11, "foam"),
            (8, 93, 15, 9, "splash"),
            (9, 97, 22, -3, "foam"),
            (10, 98, 22, 2, "splash"),
            (10, 98, 17, 5, "foam"),
            (11, 115, 19, 3, "splash"),
            (12, 127, 19, 6, "foam"),
            (13, 137, 25, 17, "steam"),
            (14, 145, 28, 21, "splash"),
            (15, 156, 41, 28, "glow"),
            (16, 171, 27, 27, "splash"),
            (17, 180, 16, 16, "foam"),
            (18, 184, 15, 9, "splash"),
            (19, 180, 15, 1, "splash"),
            (19, 184, 14, -1, "foam"),
            (20, 197, 15, 0, "foam"),
            (21, 204, 18, -2, "splash"),
            (22, 209, 14, -2, "bubbles"),
            (23, 217, 9, 2, "bubbles"),
            (24, 224, 8, -3, "bubbles"),
        ):
            s.cue(P[i], (x, y, z), kind)
