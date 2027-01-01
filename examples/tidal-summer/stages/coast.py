"""A seaside sprint, from the gelato paseo to the aquatic stadium."""

from math import atan2, ceil, cos, floor, hypot, pi, sin, sqrt, tau
from random import Random

L = 266
W = "white_concrete"
MILK = "smooth_quartz"
LIP = "smooth_quartz_slab[type=bottom]"
SOFFIT = "smooth_quartz_slab[type=top]"
SUN = "yellow_concrete"
POP = "orange_concrete"
CHERRY = "red_concrete"
SORBET = "pink_concrete"
CRUST = "smooth_sandstone"
PEACH = "white_terracotta"
MINT = "waxed_oxidized_cut_copper"
SURF = "cyan_concrete"
LAGOON = "light_blue_concrete"
NAVY = "blue_concrete"
TIDE = "dark_prismarine"
GLASS = "light_blue_stained_glass"
BLUE_GLASS = "cyan_stained_glass"
WINDOW = "gray_stained_glass"
DECK = "jungle_planks"
PALM = "jungle_leaves[persistent=true]"
HEDGE = "azalea_leaves[persistent=true]"
FLOWER = "flowering_azalea_leaves[persistent=true]"
LAMP = "sea_lantern"
WARM = "ochre_froglight"
IRON = "create:industrial_iron_block"
BRASS = "create:brass_block"
MOD = "create_waterparked:"
POOL = MOD + "white_pool_tiles"
POOL_BLUE = MOD + "light_blue_pool_tiles"
POOL_CYAN = MOD + "cyan_pool_tiles"
WAVE = MOD + "wave_border_tiles"
POST = MOD + "brass_awning_post[axis=y]"
PX = MOD + "brass_awning_post[axis=x]"
PZ = MOD + "brass_awning_post[axis=z]"
RX = MOD + "brass_pool_railing[east=true,west=true]"
RZ = MOD + "brass_pool_railing[north=true,south=true]"
PENNANT_X = MOD + "pool_pennants[axis=x]"
PENNANT_Z = MOD + "pool_pennants[axis=z]"
LANTERN = MOD + "brass_pool_lamp"
RACE = MOD + "floating_lane_rope[axis=x]"

ROUTE = [
    (0, 15, 0),
    (12, 11, 0),
    (19, 9, 1),
    (29, 7, 1),
    (39, 7, -5),
    (49, 9, -14),
    (58, 13, -19),
    (66, 19, -19),
    (75, 24, -19),
    (83, 25, -19),
    (94, 17, -19),
    # Catch both the high and low arcs before they spread across the wave lanes.
    (97, 24, -17),
    (110, 13, -19),
    (120, 9, -19),
    (128, 7, -19),
    (136, 6, -17),
    (145, 6, -11),
    (152, 5, -3),
    (161, 6, 4),
    (171, 9, 7),
    (181, 12, 5),
    (192, 13, -1),
    (202, 11, -7),
    (212, 11, -10),
    (222, 11, -8),
    (231, 13, -3),
    (239, 16, 0),
    (246, 13, 0),
    (254, 8, 0),
    (266, 8, 0),
]
WAVE_LANES = (
    (-34, NAVY),
    (-29, LAGOON),
    (-24, "lime_concrete"),
    (-13, POP),
    (-8, CHERRY),
    (-3, SORBET),
    (2, "purple_concrete"),
)
WAVE_PROFILE = ((75, 23), (83, 23), (94, 15), (102, 13), (110, 14), (120, 7), (128, 5), (136, 3))
# Crossing at four distinct elevations above the shopfronts.
HIGHWAYS = (
    (
        SORBET,
        [
            (-3, 33, -34),
            (7, 32, -25),
            (15, 29, -11),
            (24, 25, 4),
            (35, 19, 15),
            (48, 17, 21),
            (54, 12, 29),
            (47, 7, 35),
            (36, 4, 35),
        ],
    ),
    (
        SURF,
        [
            (3, 24, -34),
            (8, 22, -19),
            (18, 18, -8),
            (27, 15, 1),
            (35, 13, 9),
            (43, 12, 19),
            (44, 10, 27),
            (36, 6, 31),
            (25, 4, 31),
        ],
    ),
    (
        SUN,
        [
            (47, 31, 30),
            (40, 30, 23),
            (33, 26, 10),
            (33, 20, -4),
            (38, 16, -17),
            (48, 14, -24),
            (59, 10, -24),
            (64, 4, -32),
        ],
    ),
    (
        NAVY,
        [
            (52, 29, -36),
            (51, 28, -23),
            (46, 21, -12),
            (41, 18, 0),
            (43, 16, 10),
            (52, 13, 19),
            (60, 8, 26),
            (69, 4, 24),
        ],
    ),
    (
        POP,
        [
            (80, 31, 13),
            (91, 30, 20),
            (97, 27, 29),
            (105, 24, 34),
            (117, 21, 31),
            (120, 18, 20),
            (111, 15, 14),
            (101, 12, 14),
            (94, 9, 23),
            (95, 6, 32),
            (101, 4, 38),
        ],
    ),
)
KIDS = (
    (SUN, [(135, 16, 29), (129, 15, 24), (128, 10, 16), (134, 7, 11), (141, 4, 11)]),
    (CHERRY, [(161, 13, 30), (168, 12, 25), (167, 8, 16), (161, 5, 10)]),
    (LAGOON, [(157, 17, -25), (165, 16, -31), (171, 12, -24), (168, 8, -15), (161, 5, -12)]),
)


def _outline(x, z, r, n, start=0):
    for i in range(n):
        a = tau * i / n + start
        yield x + round(r * cos(a)), z + round(r * sin(a))


def _rim(s, x, z, y, r, w, block):
    for j in range(-r, r + 1):
        high = floor(sqrt(r * r + 1 - j * j))
        if abs(j) > r - w:
            s.box(x + j, y, z - high, x + j, y, z + high, block)
        else:
            low = floor(sqrt((r - w) ** 2 - j * j)) + 1
            if low <= high:
                for a in (-1, 1):
                    s.box(x + j, y, z + a * low, x + j, y, z + a * high, block)


def _circle(s, x, y, z, r, w, block, side=False):
    """Façade medallion, or an open hoop if the inner radius is positive."""
    for i in range(-r, r + 1):
        h = floor(sqrt(r * r - i * i))
        a, b = (x + i, z) if side else (x, z + i)
        if w >= r or abs(i) > r - w:
            s.box(a, y - h, b, a, y + h, b, block)
        else:
            k = 1 + floor(sqrt((r - w) ** 2 - i * i))
            if k <= h:
                for u in (-1, 1):
                    s.box(a, y + k * u, b, a, y + h * u, b, block)


def _column(s, x, y, z, top, material=W, trim=SURF):
    if top < y:
        return
    s.box(x, y, z, x, top, z, material)
    for h in (y, top):
        s.set(x, h, z, trim)
    if top - y >= 9:
        for h in (y + 1, top - 1):
            s.set(x, h, z, IRON)


def _pool(s, x, z, X, Z, level, depth, color=POOL):
    """Inclusive outside dimensions, with a continuous submerged liner."""
    b = level - depth
    s.box(x, b, z, X, level, Z, color)
    s.box(x + 1, b + 1, z + 1, X - 1, level, Z - 1, "water")
    for a in range(x + 3, X - 1, 6):
        for c in (z + 1, Z - 1):
            s.set(a, b, c, LAMP)


def _beach_ball(s, x, y, z, r):
    for i in range(-r, r + 1):
        for j in range(-r, r + 1):
            if i * i + j * j > r * r:
                continue
            h = floor(sqrt(r * r - i * i - j * j))
            for k in range(-h, h + 1):
                a = (atan2(k + 0.4, i + 0.2) + pi) / tau
                v = (CHERRY, W, SUN, W, LAGOON, W)[int(6 * a) % 6]
                s.set(x + i, y + k, z + j, W if abs(j) == r else v)


def _scene_rails():
    for color, points in HIGHWAYS:
        yield color, points, True, 1.42, False
    for z, color in WAVE_LANES:
        # Drop just the lime lane's second crest below the flared receiver.
        points = [(x, y-1 if z == -24 and x == 110 else y, z) for x, y in WAVE_PROFILE]
        yield color, points, False, 1.97, z in (-24, -13)
    for color, points in KIDS:
        yield color, points, False, 1.12, True


class _Coast:
    def __init__(self, stage):
        self.s = stage
        self.rng = Random(62941)
        self.machines = []
        self.people = []
        self.slides = list(_scene_rails())
        self.volume = {}
        for path, r in [(ROUTE, 1.45)] + [(p, r) for _, p, _, r, _ in self.slides]:
            for a, b in zip(path, path[1:]):
                n = 2 * max(abs(i - j) for i, j in zip(a, b))
                for i in range(n + 1):
                    x, y, z = (round(u + (v - u) * i / n) for u, v in zip(a, b))
                    self.volume.setdefault((x, z), set()).add((y, r))

    def free(self, x, z, base, top, gap=0.8):
        for u in range(x - 3, x + 4):
            for v in range(z - 3, z + 4):
                for h, r in self.volume.get((u, v), ()):
                    if (x - u) ** 2 + (v - z) ** 2 + max(base - h, 0, h - top) ** 2 < (r + gap) ** 2:
                        return False
        return True

    def machine(self, x, y, z, kind, facing="north", size="large"):
        self.machines.append((x, y, z, kind + "_" + size, facing))

    def guest(self, x, y, z, yaw, style="guest", end=None, period=6.0):
        self.people.append(((x, y, z), yaw, style, end, period))

    def build(self):
        self.shore()
        self.skyline()
        self.marina()
        self.paseo()
        self.crossovers()
        self.racing()
        self.nursery()
        self.stadium()
        self.deep_pool()
        self.headlands()
        self.supports()
        self.sequence()

    def headlands(self):
        """Shelter the yacht basin and the far end of the stadium."""
        s = self.s
        rng = Random(3519)
        heights = {}

        def bank(x, z, crest, across, left, right, peak):
            # Two-sided slopes keep the reverse view from the next bay open.
            width = crest - left if across < crest else right - crest
            r = abs(across - crest) / width
            wash = sin(.32*x + .21*z) + .7*cos(.19*x - .43*z) + .9*sin(.08*x + .38*z)
            h = round((peak + 4) * (1 - r**1.45) + wash - 4)
            if h < -3 or h <= heights.get((x, z), -4):
                return
            # Both banks grow out of the sandstone seabed. Veins of exposed
            # rock continue across the little coves between the wooded spurs.
            s.box(x, -5, z, x, h, z, "stone")
            for j in range(max(-5, round(1.8*wash)-3), h-3, 10):
                s.box(x, j, z, x, j+2, z, "andesite")
            if h <= 2:
                s.set(x, h, z, "sandstone")
            else:
                if wash > -.3:
                    s.box(x, h-4, z, x, h-2, z, "mossy_cobblestone")
                s.set(x, h-1, z, "dirt")
                s.set(x, h, z, "moss_block")
                heights[x, z] = h

        # Behind the six moored yachts. Leave the channel and the last
        # ticket office clear, including the overhang of every sail.
        for x in range(61, 293):
            crest = 98 + 2.7*sin(.077*x) + 1.6*cos(.19*x)
            shoulder = min(1., max(0., (x-101)/39))
            peak = 15 + 15*shoulder + 4*sin(.093*x) + 2*cos(.22*x)
            peak = min(peak, (x-61)*.85, (294-x)*1.45)
            for z in range(86, 111):
                bank(x, z, crest, z, 85, 111, peak)

        # A taller limestone ridge stands beyond the roofs of the stands.
        # The deep pool, its glass flume and both grandstands end by x=278.
        s.box(278, -5, -96, 279, -2, 99, "sandstone")
        for z in range(-97, 109):
            crest = 292 + 2.6*sin(.083*z) + 1.5*cos(.19*z)
            peak = 44 - .14*z + 4*cos(.135*z) + 3*sin(.24*z)
            peaks = max(58 - .25*abs(z+24), 52 - .47*abs(z-22), 38 - .55*abs(z-88))
            peak = max(peak, peaks + 2.3*sin(.27*z))
            peak = min(peak, (z+97)*1.9, (109-z)*2.5)
            for x in range(279, 303):
                bank(x, z, crest, x, 278, 303, peak)

        # Low, broad evergreen crowns soften the profile seen from the wave
        # slides. Use a separate stream so the rest of the park never shifts.
        for (x, z), h in heights.items():
            if h < 4 or z > 106 or x > 298 or 271 < x < 283 or rng.random() > .026:
                continue
            top = h + rng.randint(3, 7)
            leaf = rng.choice((PALM, PALM, HEDGE, HEDGE, FLOWER))
            s.box(x, h+1, z, x, top, z, "stripped_jungle_wood")
            for dx, dz in ((0, 0), (1, -1), (-1, 1)):
                y = top + (dx == 0)
                for u in range(x+dx-2, x+dx+3):
                    for v in range(z+dz-2, z+dz+3):
                        if (u-x-dx)**2 + (v-z-dz)**2 > 5:
                            continue
                        for j in range(max(y-1, heights.get((u, v), 0)+1), y+2):
                            if s.get(u, j, v) == "air":
                                s.set(u, j, v, leaf)

    def palm(self, x, z, y=1, height=10, lean=1):
        s = self.s
        old = dx = 0
        for j in range(height):
            dx = round(lean * (j / height) ** 1.5)
            s.set(x + dx, y + j, z, "stripped_jungle_wood")
            if j and dx != old:
                s.set(x + old, y + j, z, "stripped_jungle_wood")
            old = dx
        x += dx
        k = y + height
        s.set(x, k, z, PALM)
        s.set(x, k + 1, z, PALM)
        phase = self.rng.random() * 0.6
        for i in range(8):
            a = i * pi / 4 + phase
            d = 5 + (i % 3 == 1)
            ph, pv = k, z
            for j in range(1, d + 1):
                u = x + round(cos(a) * j)
                v = z + round(sin(a) * j)
                h = k + round((1.6 if i % 2 else 2.3) * sin(j * pi / d) - j * j * 0.063)
                if not self.free(u, v, min(h, ph), max(h, ph), 1.15):
                    break
                if not self.free(u, pv, ph, ph, 1.15):
                    break
                s.set(u, ph, pv, PALM)
                s.box(u, ph, v, u, h, v, PALM)
                if 2 <= j <= d - 2:
                    dx, dz = (0, round(cos(a))) if abs(cos(a)) >= 0.70 else (-round(sin(a)), 0)
                    if self.free(u + dx, v + dz, h - 1, h, 1.15):
                        s.box(u + dx, h - 1, v + dz, u + dx, h, v + dz, PALM)
                ph, pv = h, v
        for u, v in ((x + 1, z), (x, z - 1)):
            s.set(u, k - 1, v, "jungle_wood")

    def shade(self, x, z, y, c, r=3):
        s = self.s
        s.box(x, y, z, x, y + 3, z, POST)
        for i in range(-r, r + 1):
            for j in range(-r, r + 1):
                a = atan2(i, j)
                d = hypot(i, j)
                if d > r + 0.35:
                    continue
                h = y + 4 - (d > r * 0.54)
                s.set(x + i, h, z + j, c if floor(a * 4 / pi) % 2 else W)
        s.set(x, y + 5, z, BRASS)

    def shore(self):
        s = self.s
        s.biome(-11, -40, -100, 277, 90, 100, "warm_ocean")
        # Bed, dune and lagoon. A stone return runs round the seaward edge.
        s.box(-11, -2, -99, 277, 0, 57, CRUST)
        s.box(-11, -5, 57, 277, -5, 99, "sandstone")
        s.box(-11, -4, 57, 277, -2, 57, CRUST)
        s.box(-11, -4, 58, 277, -2, 99, "water")
        for x in (-11, 277):
            s.box(x, -4, 57, x, -2, 99, TIDE)
        s.box(-11, -4, 99, 277, -2, 99, TIDE)
        for x in range(-10, 277):
            edge = 58 + round(2.8 * cos(x * 0.11) + 2 * sin(x * 0.05) + 1)
            if edge >= 58:
                s.box(x, -4, 58, x, -1, edge, CRUST)
            s.box(x, 0, -95, x, 0, 39, MILK)
            s.box(x, 0, 39, x, 0, 44, DECK)
            s.set(x, 0, 38, MINT)
        for x in range(-5, 276, 10):
            for z in (-94, -82):
                h = self.rng.randrange(11, 27)
                tx = min(268, max(-2, x))
                s.ellipsoid((tx, 0, z), (10, h, 6), "stone")
                s.ellipsoid((tx, h - 2, z), (6, 4, 5), HEDGE)
            if x % 30 == 5:
                for i in range(4):
                    xx = min(274, x + i * 3)
                    h = self.rng.randrange(1, 6)
                    s.ellipsoid((xx, -2, 95), (4, h, 4), "andesite")
                    if h >= 4:
                        s.ellipsoid((xx, h - 2, 95), (3, 2, 3), HEDGE)

    def hotel(self, x, z, width, depth, stories, color):
        # Rounded streamline balconies, a central stair fin and stepped,
        # planted penthouses. The public frontage always faces the sea.
        s = self.s
        for i in range(stories):
            y = i * 4 + 1
            b = min(i // (stories - 2), 1) * 3 if stories > 3 else 0
            if i == stories - 1:
                b += 2
            u = x + b
            U = x + width - 1 - b
            for xx in range(u, U + 1):
                edge = min(xx - u, U - xx)
                Z = z + depth - (4, 2, 1, 1, 0)[min(4, edge)]
                s.box(xx, y, z, xx, y + 3, z, W)
                s.box(xx, y, z, xx, y, Z, MILK)
                s.box(xx, y + 1, Z - 2, xx, y + 3, Z - 2, WINDOW if edge % 5 else color)
                s.set(xx, y + 1, Z, GLASS if edge % 5 else W)
                s.set(xx, y + 2, Z - 3, WARM if (i + edge * 3) % 13 == 0 else PEACH)
                if edge in (0, 1):
                    s.box(xx, y, z, xx, y + 3, Z, W)
                if i in (0, stories - 1):
                    s.box(xx, y + 4, z, xx, y + 4, Z, W)
                if edge % 9 == 4 and i > 0:
                    s.set(xx, y + 2, Z, FLOWER)
        a = x + width // 2
        h = stories * 4 + 1
        s.box(a - 2, 1, z + depth - 5, a + 2, h + 4, z + depth + 2, color)
        for j in (-2, 0, 2):
            s.box(a + j, 1, z + depth + 3, a + j, h + 4 - abs(j), z + depth + 3, W)
        s.box(a - 1, h + 5, z + depth - 1, a + 1, h + 6, z + depth + 1, W)
        for xx in (x + 7, x + width - 8):
            self.palm(xx, z + depth - 5, h + 1, 6, 1)
        for xx in range(x + 3, x + width - 2, 6):
            s.box(xx, 1, z + depth + 5, xx + 2, 1, z + depth + 7, color)
            s.box(xx, 2, z + depth + 5, xx + 2, 3, z + depth + 7, HEDGE)

    def skyline(self):
        s = self.s
        for i, (x, width, floors, tone) in enumerate(
            (
                (-8, 29, 10, SORBET),
                (24, 38, 14, SURF),
                (66, 27, 9, POP),
                (97, 35, 12, SURF),
                (136, 29, 15, SORBET),
                (169, 40, 8, MINT),
                (214, 27, 10, PEACH),
                (245, 31, 13, LAGOON),
            )
        ):
            self.hotel(x, -76 + (i % 3) * 2, width, 16, floors, tone)
        for x in range(-3, 277, 10):
            self.palm(x, -56 if 168 < x < 240 else -49, 1, 11 + (x % 5), -1)
        s.box(-9, 0, -46, 276, 0, -42, DECK)
        for z in (-47, -41):
            s.box(-9, 0, z, 276, 0, z, MINT)
        for x in range(-6, 277, 7):
            s.box(x, 1, -48, x + 1, 1, -46, CRUST)
            s.set(x, 2, -47, LANTERN)

    def yacht(self, x, z, length, color, reverse=False):
        s = self.s
        for i in range(-length, length + 1):
            w = max(0, round(3.2 * (1 - (i / length) ** 2)))
            s.box(x + i, -2, z - w, x + i, -1, z + w, W)
            s.box(x + i, -1, z - w, x + i, -1, z + w, DECK)
            for zz in (z - w, z + w):
                s.set(x + i, 0, zz, W)
        s.box(x - 3, 0, z - 1, x + 2, 1, z + 1, WINDOW)
        s.box(x - 3, 2, z - 1, x + 2, 2, z + 1, W)
        s.box(x, 0, z, x, length + 8, z, "stripped_oak_wood")
        d = -1 if reverse else 1
        for i in range(length + 5):
            w = round(length * 0.8 * (1 - i / (length + 5)))
            if w:
                s.box(x + d, 3 + i, z, x + d * w, 3 + i, z, color if i in (2, 3, 7) else W)
            if i < length:
                k = max(1, round(length * 0.65 * (1 - i / length)))
                s.box(x - d, 2 + i, z + 1, x - d * k, 2 + i, z + 1, W if i != 2 else color)
        s.box(x, length + 8, z, x + 2, length + 8, z, CHERRY)

    def marina(self):
        s = self.s
        for i, x in enumerate((16, 58, 105, 150, 204, 254)):
            self.yacht(x, 72 + 8 * (i % 2), 9 + (i % 3), (SUN, SURF, POP)[i % 3], i % 2)
        for i, x in enumerate(range(1, 273, 9)):
            if 167 < x < 240:
                continue
            z = 50 + (i % 2)
            self.shade(x, z, 1, (SURF, SORBET, POP, NAVY)[i % 4])
            for u in (x - 2, x + 2):
                s.set(
                    u,
                    1,
                    z + 2,
                    MOD + ("cyan" if i % 2 else "red") + "_sun_lounger[facing=south,backrest=raised]",
                )
            if i % 3 == 0:
                self.palm(x - 3, 46, 1, 9 + (i % 4), 1)
        for x in (6, 84, 157, 250):
            s.box(x - 2, 0, 43, x + 2, 0, 69, DECK)
            for z in range(47, 70, 5):
                for a in (x - 2, x + 2):
                    s.box(a, -4, z, a, 1, z, "stripped_spruce_wood")
                    s.set(a, 2, z, LANTERN)
            s.box(x - 5, 0, 68, x + 5, 0, 70, DECK)

    def gelato(self, x, y, z, hue):
        s = self.s
        for h in range(6):
            r = 1 + round(h * 0.4)
            s.disc(x, y + h, z, r, "cut_sandstone")
            if h % 2:
                for u, v in _outline(x, z, r, 8, h * pi / 8):
                    s.set(u, y + h, v, "yellow_terracotta")
        s.disc(x, y + 6, z, 3, CRUST)
        s.ellipsoid((x, y + 7, z), (3.4, 2.8, 3.4), hue)
        for i, (u, v) in enumerate(_outline(x, z, 3, 10)):
            s.box(u, y + 6 - i % 3, v, u, y + 7, v, hue)
        s.ellipsoid((x, y + 9, z), (2, 1.7, 2), W)
        s.ellipsoid((x + 1, y + 11, z), (1.2, 1.2, 1.2), CHERRY)
        s.set(x + 1, y + 12, z, "oak_fence")
        s.set(x + 1, y + 13, z, HEDGE)
        s.set(x + 2, y + 13, z, HEDGE)

    def ice_lolly(self, x, y, z, c, side):
        s = self.s
        s.box(x, y, z, x, y + 3, z, "stripped_oak_wood")
        for i in range(-2, 3):
            h = 8 if abs(i) == 2 else 9
            s.box(x + i, y + 3, z - 1, x + i, y + h, z + 1, c)
            s.box(x + i, y + 3, z - 1, x + i, y + 4, z + 1, W)
            s.box(x + i, y + 5, z - 1, x + i, y + 5, z + 1, SUN)
        s.box(x - 1, y + 6, z + side, x - 1, y + 8, z + side, W)
        s.set(x, y + 8, z + side, W)

    def shop(self, x, X, z, side, c, flavor):
        # Shopfronts have real depth. Shallows in the façade mark each seat
        # and counter; there is no lettering even on the projecting badges.
        s = self.s
        back = z - 9 * side
        s.box(x, 0, z, X, 0, back, DECK)
        s.box(x, 1, back, X, 6, back, PEACH)
        for a in (x, X):
            s.box(a, 1, z, a, 6, back, BLUE_GLASS)
            s.box(a, 1, z, a, 6, z, W)
            s.box(a, 1, back, a, 6, back, W)
        s.box(x, 6, z, X, 6, back, W)
        s.box(x - 1, 7, z + side, X + 1, 7, back - side, c)
        s.box(x - 1, 8, z + side, X + 1, 8, back - side, LIP)
        for a in range(x + 1, X):
            s.set(a, 1, z, MILK)
            if a % 4:
                s.set(a, 2, z, "light_blue_stained_glass")
                s.set(a, 1, z - side, (c, SORBET, CRUST, MINT)[a % 4])
            else:
                s.set(a, 2, z, LANTERN)
            s.set(a, 4, back, WARM if a % 4 == 0 else MILK)
            s.set(a, 3, back, (c, W, CRUST, POP)[a % 4])
            s.set(a, 5, z, IRON)
        for i in range(3):
            for a in range(x, X + 1):
                h = 5 - (i == 2)
                s.set(a, h, z + (i + 1) * side, c if (a - x) % 4 < 2 else W)
                if i == 1:
                    s.set(a, h - 1, z + side * 2, SOFFIT)
        for a in (x, X):
            s.box(a, 1, z + 3 * side, a, 3, z + 3 * side, POST)
            s.set(a, 6, z + side, LANTERN)
        if flavor == "cone":
            self.gelato((x + X) // 2, 8, z - 4 * side, SORBET)
        elif flavor == "pop":
            self.ice_lolly(x + 1, 8, z - 3 * side, c, side)
        elif flavor == "orange":
            a = (x + X) // 2
            _circle(s, a, 12, z - 3 * side, 4, 4, SUN, True)
            _circle(s, a, 12, z - 2 * side, 3, 3, POP, True)
            for i in (-2, 0, 2):
                s.line((a, 12, z - 2 * side), (a + i, 12 + 3 - abs(i) // 2, z - 2 * side), W)
                s.line((a, 12, z - 2 * side), (a + i, 12 - 3 + abs(i) // 2, z - 2 * side), W)
            s.set(a + 1, 16, z - 3 * side, HEDGE)
            s.set(a + 1, 17, z - 3 * side, HEDGE)
            s.set(a + 2, 17, z - 3 * side, HEDGE)
        else:
            s.box(x + 1, 8, back + side, X - 1, 8, back + side, HEDGE)
        for a in range(x + 3, X, 6):
            s.set(a, 1, z + 2 * side, MOD + "brass_cafe_table[axis=x]")
            for dx, face in ((-1, "east"), (1, "west")):
                s.set(a + dx, 1, z + 2 * side, MOD + "slatted_pool_bench[facing=" + face + "]")

    def paseo(self):
        s = self.s
        # A low tunnel packed into the podium of the first hotel.
        s.box(-9, 0, -24, 11, 16, 23, PEACH)
        s.box(-9, 1, -7, 12, 14, 7, "air")
        for a in (0, 4, 8, 12):
            _circle(s, a, 8, 0, 7, 2, SURF if a == 12 else POP)
            _circle(s, a, 8, 0, 5, 2, MILK)
            for z in (-5, 5):
                s.set(a, 8, z, LAMP)
        s.box(-9, 16, -24, 12, 16, 23, MILK)
        s.box(-9, 17, -24, 12, 17, 23, HEDGE)
        for z in (-16, -10, 10, 16):
            s.box(12, 3, z - 2, 12, 12, z + 2, BLUE_GLASS)
            s.box(13, 7, z - 2, 13, 7, z + 2, W)
            s.box(13, 12, z - 2, 13, 12, z + 2, W)
        for z in (-4, 4):
            s.box(13, 0, z, 55, 0, z, SURF)
            s.box(13, 0, z // 2, 55, 0, z // 2, CRUST)
        for x in range(13, 60, 6):
            s.box(x, 0, -3, x + 1, 0, 3, PEACH)
        for a, b, z, f, c, k in (
            (15, 26, -10, 1, SORBET, "cone"),
            (29, 41, -11, 1, LAGOON, "pop"),
            (44, 54, -20, 1, SUN, "awning"),
            (15, 26, 10, -1, POP, "orange"),
            (29, 41, 12, -1, MINT, "awning"),
            (45, 59, 6, -1, SORBET, "cone"),
            (61, 72, 8, -1, LAGOON, "awning"),
        ):
            self.shop(a, b, z, f, c, k)
        for x, z in ((14, 6), (28, -7), (43, 8), (42, -14), (63, 3)):
            s.box(x - 1, 1, z - 1, x + 1, 1, z + 1, CRUST)
            s.box(x - 1, 2, z - 1, x + 1, 2, z + 1, HEDGE)
            self.palm(x, z, 2, 10 + x % 3, 1 if z > 0 else -1)
        for x, z in ((16, -5), (26, 5), (38, 6), (44, -9), (57, 2)):
            s.box(x, 1, z, x, 4, z, POST)
            s.set(x, 5, z, LANTERN)
        for x, z, face in (
            (19, -6, 180),
            (22, 5, 0),
            (35, -6, 180),
            (38, 7, 0),
            (47, 2, 0),
            (50, -14, 180),
            (54, 1, 0),
        ):
            self.guest(x, 1, z, face)
        self.guest(17, 1, -2, -90, "guest", (28, 1, -2), 6.2)
        self.guest(29, 1, 2, -90, "lifeguard", (42, 1, 2), 7.1)
        self.guest(42, 1, -6, 90, "guest", (31, 1, -6), 6.8)
        for x, z in ((20, -12), (49, 8)):
            self.guest(x, 1, z, 0 if z < 0 else 180)

    def tower(self, x, z, y, tone):
        s = self.s
        for i, j in ((-5, -5), (-5, 5), (5, -5), (5, 5)):
            if (x, i, j) in ((0, 5, 5), (47, 5, -5), (80, 5, 5)):
                continue
            if x == 47 and j == -5:
                j = -3
            _column(s, x + i, 0, z + j, y + 5, material=MILK, trim=tone)
        for h in range(y - 3, 2, -7):
            for j in (-5, 5):
                if all(self.free(xx, z + j, h, h, 1.4) for xx in range(x - 5, x + 6)):
                    s.box(x - 5, h, z + j, x + 5, h, z + j, IRON)
            for i in (-5, 5):
                if x == 47 and h == 7 and i > 0:
                    continue
                if all(self.free(x + i, zz, h, h, 1.4) for zz in range(z - 5, z + 6)):
                    s.box(x + i, h, z - 5, x + i, h, z + 5, IRON)
        s.box(x - 6, y - 4, z - 6, x + 6, y - 4, z + 6, tone)
        s.box(x - 6, y - 3, z - 6, x + 6, y - 3, z + 6, DECK)
        s.box(x - 6, y + 4, z - 6, x + 6, y + 4, z + 6, MILK)
        for i in range(-6, 7):
            s.box(x + i, y + 5, z - 6, x + i, y + 5, z + 6, tone if i % 4 < 2 else W)
        s.box(x - 5, y + 6, z - 5, x - 5, y + 11, z - 5, POST)
        s.box(x - 4, y + 9, z - 5, x - 1, y + 11, z - 5, tone)
        if x != 47:
            s.box(x - 5, y - 2, z - 5, x + 5, y - 2, z - 5, RX)
        for u in (-5, 5):
            if x not in (0, 80) or u < 0:
                s.box(x + u, y - 2, z - 4, x + u, y - 2, z + 4, RZ)
        s.set(x - 5, y - 1, z - 5, LANTERN)

    def crossovers(self):
        s = self.s
        _pool(s, 14, 27, 42, 39, 1, 3, POOL_BLUE)
        _pool(s, 59, -40, 69, -26, 1, 3)
        _pool(s, 63, 19, 78, 31, 1, 3)
        _pool(s, 97, 34, 115, 43, 1, 3, POOL_BLUE)
        self.tower(0, -34, 33, SORBET)
        self.tower(47, 35, 31, SUN)
        self.tower(52, -37, 29, NAVY)
        self.tower(80, 13, 31, POP)
        s.box(-5, 20, -39, 6, 21, -31, W)
        s.box(-5, 22, -39, 6, 22, -39, RX)
        for x, z, y in ((-2, -36, 31), (48, 37, 29), (53, -39, 27), (81, 10, 29)):
            self.guest(x, y, z, 0, "lifeguard")
        self.guest(18, 2, 33, 90, "swimmer", (23, 2, 33), 5.1)
        self.guest(73, 2, 25, 0, "swimmer", (73, 2, 28), 5.9)
        self.guest(105, 2, 37, -90, "swimmer", (112, 2, 37), 5.3)
        for x, z in ((16, 23), (32, 22), (55, 38), (72, 34), (89, 39), (119, 38)):
            self.palm(x, z, 1, 10 + (x % 4), 1)
        for x, z, color in ((21, 23, SORBET), (37, 22, SUN), (61, 34, SURF), (89, 29, SUN)):
            self.shade(x, z, 1, color)
            s.set(x + 2, 1, z, MOD + "cyan_sun_lounger[facing=south,backrest=raised]")

    def racing(self):
        s = self.s
        # The centre lane rises BETWEEN the two launch decks. The gaps in
        # the front edge let the riders see all seven neighbouring troughs.
        for z, Z in ((-38, -23), (-15, 6)):
            s.box(67, 18, z, 76, 18, Z, SURF)
            s.box(67, 19, z, 76, 19, Z, DECK)
            s.box(67, 20, z, 67, 20, Z, RZ)
            for x in (68, 72):
                for v in (z + 1, Z - 1):
                    _column(s, x, 0, v, 29, MILK, NAVY)
                    s.box(x - 1, 0, v - 1, x + 1, 1, v + 1, NAVY)
            for v in (z, Z):
                s.box(68, 20, v, 75, 20, v, RX)
            for v in range(z, Z + 1):
                y = 29 + round(1.7 * sin(pi * (v - z) / (Z - z)))
                s.box(66, y, v, 77, y, v, W if v % 6 else LAGOON)
                s.set(66, y - 1, v, SURF)
            s.box(68, 24, z, 68, 24, Z, PENNANT_Z)
            for h in (6, 12):
                s.box(68, h, z, 75, h, z, IRON)
                s.box(68, h, Z, 75, h, Z, IRON)
                s.box(68, h, z, 68, h, Z, IRON)
                s.box(75, h, z, 75, h, Z, IRON)
        # The beachside spiral has its own higher take-off. Both decks are
        # connected by the white central timing bridge and its gold sun rim.
        s.box(67, 18, -15, 68, 20, -15, "air")
        s.box(68, 29, -23, 71, 29, -15, W)
        s.box(68, 28, -23, 71, 28, -15, SURF)
        for z in (-23, -15):
            s.set(68, 27, z, LAMP)
        for z, c in WAVE_LANES:
            s.box(71, 20, z - 1, 75, 20, z + 1, c)
            s.box(69, 20, z, 70, 20, z, W)
            self.guest(70, 21, z, -90, "lifeguard" if z == -3 else "guest")
        for x, y in WAVE_PROFILE[1:-2]:
            h = y - 5
            s.box(x, h, -36, x, h, 3, IRON)
            for z in (-36, -26, -16, -6, 3):
                _column(s, x, 0, z, h - 1, MILK, SURF)
                if h > 6:
                    s.box(x, 2, z - 1, x, 2, z + 1, BRASS)
        for z in (-38, 5):
            s.box(69, 20, z, 69, 36, z, W)
            s.box(69, 33, z, 74, 36, z, POP if z < 0 else SURF)
            s.box(69, 33, z, 70, 34, z, SUN)
        # A second street runs under the crest. Low, striped concessions
        # and a string of lamps are visible from the entry climb.
        for x in range(85, 119, 7):
            s.box(x, 0, -39, x + 1, 0, 33, PEACH)
            if x < 110:
                s.box(x, 1, 7, x + 4, 3, 11, GLASS)
                for u in range(x, x + 5):
                    s.box(u, 4, 6, u, 4, 12, SORBET if u % 2 else W)
            if x < 105:
                self.shade(x, -42, 1, POP)
        for x in (87, 106, 122):
            self.palm(x, -41, 1, 12, -1)
        for x, z in ((84, 15), (101, 20), (111, 26), (119, 7)):
            self.palm(x, z, 1, 8, 1)
        self.guest(85, 1, 5, -90, "guest", (93, 1, 5), 6.4)
        self.guest(101, 1, 5, 90, "guest", (94, 1, 5), 5.2)

    def _duck(self, x, z):
        s = self.s
        # A bath toy large enough to act as a shaded play island. Viewed
        # from the racing run-out the projecting bill is also a little spout.
        s.ellipsoid((x, 4, z), (8, 4, 5.6), SUN)
        s.ellipsoid((x + 5, 6, z), (3.8, 2, 3.7), SUN)
        s.ellipsoid((x + 8, 7, z), (1.8, 1.6, 2), SUN)
        s.ellipsoid((x - 4, 9, z), (4.7, 4.7, 4.7), SUN)
        s.ellipsoid((x - 9, 8, z), (2.8, 1.1, 3.6), POP)
        s.box(x - 10, 8, z - 3, x - 8, 8, z + 3, POP)
        for d in (-1, 1):
            s.ellipsoid((x + 1, 5, z + 5 * d), (4.7, 2.3, 1.9), SUN)
            s.box(x - 7, 10, z + 3 * d, x - 6, 11, z + 4 * d, "black_concrete")
            s.set(x - 7, 11, z + 4 * d, W)
            s.box(x, 5, z + 6 * d, x + 3, 5, z + 6 * d, "yellow_terracotta")
        self.machine(x - 11, 7, z, "bridge_spout", "west", "medium")
        s.box(x - 11, 0, z, x - 11, 6, z, BRASS)

    def _lookout(self, x, y, z, color, side):
        s = self.s
        for dx in (-4, 4):
            for dz in (-4, 4):
                if self.free(x + dx, z + dz, 0, y + 6, 1.4):
                    _column(s, x + dx, 0, z + dz, y + 6, MILK, color)
        s.box(x - 4, y - 4, z - 4, x + 4, y - 4, z + 4, color)
        s.box(x - 4, y - 3, z - 4, x + 4, y - 3, z + 4, DECK)
        for h in range(6):
            r = 5 - h
            s.box(x - r, y + 4 + h, z - r, x + r, y + 4 + h, z + r, W if h % 2 else color)
        s.box(x, y + 10, z, x, y + 13, z, POST)
        s.box(x + 1, y + 12, z, x + 3, y + 13, z, color)
        s.box(x - 4, y - 2, z + 3 * side, x + 1, y - 2, z + 3 * side, RX)
        self.guest(x + 2, y - 2, z + 2 * side, 180 if side > 0 else 0)

    def nursery(self):
        s = self.s
        _pool(s, 126, -39, 172, 38, 1, 2, POOL_BLUE)
        for z in (-38, 37):
            s.box(127, -1, z, 171, -1, z, WAVE)
        for x in range(129, 170, 7):
            for z in range(-36, 38, 7):
                s.disc(x, -1, z, 2, POOL)
                s.set(x, -1, z, LAMP)
        # Split the long run-out into seven splash lanes, leaving a clear
        # channel for the central flume to peel off towards the play fort.
        for z in (-36, -31, -26, -11, -6, -1, 4):
            s.box(126, -1, z, 144, 1, z, POOL)
            s.box(131, 1, z, 138, 1, z, "water")
            s.box(139, 2, z, 144, 2, z, LIP)
            s.set(144, 2, z, LANTERN)
        s.box(144, -1, -36, 146, 1, -25, POOL)
        s.box(144, -1, -4, 146, 1, 4, POOL)
        self._duck(150, 15)
        self._lookout(135, 16, 29, CHERRY, 1)
        self._lookout(161, 13, 30, SUN, 1)
        self._lookout(157, 17, -25, SURF, -1)
        # A suspended timber bridge with dipping brass handrails between
        # the red and gold towers. Its two catenaries end at deck height.
        for x in range(139, 158):
            t = (x - 139) / 18
            h = round(13 - 3 * t - 3 * sin(pi * t))
            s.box(x, h, 28, x, h, 31, DECK)
            for z in (28, 31):
                s.set(x, h + 1, z, RX)
                if x % 3 == 1:
                    s.box(x, h + 2, z, x, h + 4, z, POST)
                s.set(x, h + 5, z, PX)
        s.box(143, 0, 27, 153, 4, 32, POOL_CYAN)
        s.box(143, 4, 27, 153, 4, 32, DECK)
        self.machine(148, 5, 29, "splash_wheel", "north")
        self.machine(135, 14, 32, "tipping_bucket", "south")
        self.machine(154, 15, -28, "tipping_bucket", "north")
        for x, z in ((155, -6), (159, -5), (163, -4), (167, -3)):
            s.disc(x, 1, z, 1, POOL)
            s.set(x, 0, z, POOL)
            self.machine(x, 2, z, "fountain_nozzle", "south", "medium")
        for x, z in ((145, -33), (151, -14), (152, -22), (162, 22), (135, 20)):
            s.disc(x, 1, z, 2, SUN if z > 0 else W)
            s.set(x, 0, z, POOL)
            s.set(x, 1, z, LAMP)
        for x, z in ((141, 5), (154, -14), (165, 18), (168, -32), (142, 35), (150, -36)):
            _rim(s, x, z, 2, 2, 1, CHERRY if x % 2 else SUN)
        for x, z in ((147, -26), (155, 7), (140, 21), (164, -22)):
            _beach_ball(s, x, 3, z, 2)
        for x, z in ((142, -29), (142, 1), (155, -21), (157, -8), (159, 18), (155, 27)):
            self.guest(x, 2, z, 90, "swimmer")
        self.guest(145, 2, -33, 90, "lifeguard")
        self.guest(151, 2, -14, 90)
        self.guest(147, 5, 31, 180, "lifeguard")
        self.guest(135, 1, -41, -90, "guest", (150, 1, -41), 9.1)

    def _stands(self, side, start, rows):
        """Individual stepped seating blocks divided by four gangways."""
        s = self.s
        for i in range(rows):
            z = (start + 2 * i) * side
            h = 5 + i
            s.box(174, 4, z, 233, h, z + side, W)
            for x in range(175, 233):
                seat = (x - 175) % 15
                if seat < 2:
                    s.set(
                        x, h, z, "smooth_quartz_stairs[facing=" + ("north" if side < 0 else "south") + "]"
                    )
                else:
                    stripe = round(2 * sin((x - 174) * 0.21))
                    tone = (NAVY, SURF, LAGOON, W, SUN, POP, CHERRY)[(i + stripe + 14) % 7]
                    s.set(x, h, z + side, tone)
                    if i % 2 and seat in (2, 14):
                        s.set(x, h + 1, z + side, LANTERN)
        s.box(174, 5, start * side - side, 233, 5, start * side - side, RX)
        s.box(174, rows + 4, (start + 2 * rows) * side, 233, rows + 4, (start + 2 * rows) * side, W)
        s.box(174, rows + 5, (start + 2 * rows) * side, 233, rows + 5, (start + 2 * rows) * side, RX)
        # A crowd broken into small groups with an aisle between each.
        for i in range(1, rows, 2):
            for group in range(4):
                if (group + i) % 4 == 0:
                    continue
                x = 175 + 15 * group + self.rng.randrange(4, 12)
                z = (start + 2 * i + 1) * side
                self.guest(x, 6 + i, z, (0 if side < 0 else 180) + self.rng.randrange(-16, 17))
                if (i + group + side) % 7 == 0:
                    self.guest(x + 1, 6 + i, z, (0 if side < 0 else 180))

    @staticmethod
    def _height(z):
        return 19 + round(18 * sqrt(max(0, 1 - (z / 50) ** 2)))

    def _sails(self):
        # The side roofs rise off the stands in a series of scalloped
        # cantilevers. The pool axis remains entirely open to sunlight.
        s = self.s
        for side in (-1, 1):
            z = 50 * side
            s.box(172, 2, z, 237, 18, z, BLUE_GLASS)
            s.box(172, 5, z, 237, 7, z, SURF)
            s.box(172, 15, z, 237, 16, z, W)
            s.box(172, 18, z, 237, 19, z, SURF)
            for x in range(174, 236, 12):
                _column(s, x, 1, z, 21, MILK, NAVY)
                s.box(x - 1, 1, z - 1, x + 1, 5, z + 1, W)
            for x in range(174, 234):
                phase = (x - 174) % 12
                depth = 20 + round(4 * cos(phase * pi / 6))
                for j in range(50, depth - 1, -1):
                    yy = self._height(j)
                    top = yy + round(1.4 * sin(phase * pi / 12))
                    upper = self._height(j - 1) + round(1.4 * sin(phase * pi / 12))
                    block = W if phase < 10 else GLASS
                    if (j - 2) % 13 == 0:
                        block = SURF
                    s.box(x, top, j * side, x, upper, j * side, block)
                    if j == depth:
                        s.set(x, top - 1, j * side, NAVY)
                        s.set(x, top - 2, j * side, SOFFIT)
        for x in range(174, 236, 12):
            for z in range(-50, 51):
                h = self._height(z)
                above = self._height(max(0, abs(z) - 1))
                s.box(x, h - 2, z, x, above, z, MILK)
                s.set(x, h - 3, z, SURF)
                if z % 7 == 0:
                    s.set(x, h - 3, z, LAMP)
                if z % 5 == 0:
                    s.set(x, h - 4, z, IRON)
            for z in (-30, -12, 6, 24):
                y = self._height(z) - 6
                s.box(x, y + 1, z, x, y + 4, z, IRON)
                s.box(x, y, z - 2, x, y, z + 2, IRON)
                s.box(x, y - 1, z - 2, x, y - 1, z + 2, LAMP)
        for z in (-12, 6):
            s.box(174, 30, z, 234, 30, z, IRON)
        for x in (174, 234):
            # Alternating colourful pennants run along the gables.
            for z in range(-46, 46):
                h = 21 + round(3 * (abs(z) / 46) ** 2)
                s.set(x, h, z, PZ)
                if z % 5 < 4:
                    k = 1 + min(z % 5, 3 - z % 5)
                    s.box(x, h - k, z, x, h - 1, z, (SUN, LAGOON, CHERRY, W)[(z // 5) % 4])

    def _lanes(self):
        s = self.s
        # Exactly 50 m from touch wall to touch wall, eight marked lanes.
        _pool(s, 178, -27, 229, 7, 4, 3, POOL)
        for z in range(-26, 7, 4):
            s.box(179, 5, z, 228, 5, z, RACE)
            s.box(179, 1, z, 228, 1, z, POOL_BLUE)
            for x in (180, 184, 223, 227):
                s.set(x, 1, z, LAMP)
        for i, z in enumerate(range(-24, 5, 4)):
            s.box(178, 4, z - 1, 178, 4, z + 1, NAVY)
            s.set(178, 5, z, MOD + "brass_starting_block[facing=east,triggered=false]")
            s.box(229, 3, z - 1, 229, 4, z + 1, SUN)
            s.set(229, 5, z, MOD + "brass_finish_pad[facing=west,triggered=false]")
            s.box(181, 1, z, 226, 1, z, TIDE)
            for x, face in ((181, "west"), (226, "east")):
                s.box(x, 1, z - 1, x, 1, z + 1, TIDE)
                s.set(x, 1, z, MOD + "lane_end_tiles[facing=" + face + "]")
            self.guest(181 + i % 2, 5, z, -90, "swimmer", (226 - i % 3, 5, z), 12.7 + 0.53 * ((i * 5) % 8))
        for x in (184, 223):
            for z in (-29, 9):
                s.box(x, 5, z, x, 18, z, POST)
                s.set(x, 19, z, LANTERN)
            s.box(x, 18, -28, x, 18, 8, PENNANT_Z)
        for x in range(176, 231, 6):
            for z in (-28, 8):
                s.set(x, 4, z, LAMP)
        self.guest(176, 5, -16, -90, "lifeguard")
        self.guest(231, 5, -8, 90, "lifeguard")
        self.guest(191, 5, -29, -90, "lifeguard", (202, 5, -29), 7.2)
        self.guest(187, 5, 10, -90, "guest", (198, 5, 10), 7.5)
        for x in (182, 205, 225):
            s.set(x, 5, -29, MOD + "brass_lifeguard_chair[facing=south]")
        for x in (195, 216):
            s.set(x, 5, 11, MOD + "brass_lifeguard_chair[facing=north]")

    def _diving(self):
        s = self.s
        _pool(s, 181, 13, 222, 34, 4, 6, POOL_BLUE)
        for x in range(183, 221, 5):
            s.box(x, -2, 15, x, -2, 32, POOL)
            for z in (17, 24, 30):
                s.set(x, -2, z, LAMP)
        # Three boards at three distinct heights. The four to six metre
        # clear run-outs double as the animated divers' impact points.
        s.box(212, -2, 18, 215, 16, 27, MILK)
        s.box(214, 5, 17, 215, 17, 28, SURF)
        s.box(214, 4, 19, 222, 4, 26, MILK)
        s.box(216, 5, 19, 217, 16, 26, BLUE_GLASS)
        for y, z, x, landing in ((14, 20, 203, 198), (9, 26, 205, 199)):
            s.box(x, y - 1, z - 1, 213, y - 1, z + 1, NAVY)
            s.box(x + 1, y, z - 1, 213, y, z + 1, MILK)
            s.box(x + 4, y + 1, z - 1, 212, y + 1, z - 1, RX)
            s.box(x + 4, y + 1, z + 1, 212, y + 1, z + 1, RX)
            self.machine(x, y, z, "diving_platform", "west", "medium")
            self.guest(x, y + 1, z, 90, "diver", (landing, 5, z), 7.1 if y > 10 else 6.5)
        s.box(188, -2, 32, 192, 7, 34, MILK)
        s.box(188, 6, 28, 192, 6, 33, SURF)
        s.box(189, 7, 29, 191, 7, 33, MILK)
        self.machine(190, 7, 28, "diving_platform", "north", "medium")
        self.guest(190, 8, 28, 180, "diver", (190, 5, 23), 5.3)
        self.guest(207, 5, 12, 0, "lifeguard")
        self.guest(185, 5, 17, 0, "swimmer", (185, 5, 26), 6.4)
        self.guest(202, 5, 30, 90, "swimmer", (196, 5, 30), 5.5)
        self.guest(221, 5, 13, 90, "lifeguard")

    def stadium(self):
        s = self.s
        s.box(172, 0, -50, 240, 4, 50, MILK)
        for d in range(4):
            s.box(168 + d, 0, -8, 168 + d, 1 + d, 12, W)
            s.box(168 + d, 2 + d, -8, 168 + d, 2 + d, 12, "smooth_quartz_stairs[facing=east]")
        for x in (172, 173, 233, 234):
            s.box(x, 4, -48, x, 4, 48, SURF)
        for z in (-30, 11, 35):
            s.box(173, 4, z, 234, 4, z, LAGOON)
        self._stands(-1, 31, 9)
        self._stands(1, 36, 6)
        self._lanes()
        self._diving()
        self._sails()
        for x in (174, 234):
            for z in (-40, 38):
                s.box(x, 5, z, x, 20, z, W)
                s.box(x, 5, z + 1, x, 19, z + 1, SURF)
                s.box(x, 17, z + 2, x, 19, z + 5, POP)

    def deep_pool(self):
        s = self.s
        # A raised warm-up tank behind the finish wall. Actual source water
        # surrounds and fills the glass tube on both sides of the portal.
        _pool(s, 240, -27, 275, 27, 13, 14, POOL_BLUE)
        for side in (-1, 1):
            z = 27 * side
            s.box(241, 4, z, 275, 12, z, BLUE_GLASS)
            s.box(241, 4, z, 275, 4, z, W)
            s.box(241, 13, z, 275, 13, z, MILK)
            for x in range(242, 275, 5):
                s.box(x, 0, z, x, 14, z, W)
                s.set(x, 15, z, LANTERN)
            s.box(240, 13, 26 * side, 275, 13, 32 * side, W)
            for x in range(242, 275, 6):
                _column(s, x, 0, 31 * side, 12, MILK, SURF)
            s.box(241, 14, 32 * side, 275, 14, 32 * side, RX)
            for x in (247, 261, 270):
                self.shade(x, 30 * side, 14, SURF if side > 0 else SUN, 2)
                self.guest(x + 2, 14, 28 * side, 180 if side > 0 else 0)
        s.box(240, 5, -24, 240, 12, 24, GLASS)
        for z in range(-24, 25, 6):
            s.box(240, 4, z, 240, 13, z, W)
            s.set(240, 12, z, LAMP)
        for x in (248, 254, 262, 270):
            for z in (-17, -9, 9, 17):
                s.box(x, -1, z - 1, x, 0, z + 1, LAMP)
                s.box(x, 1, z - 1, x, 1, z + 1, POOL)
        for x, y, r, col in ((250, 10, 7, SURF), (255, 8, 6, W), (265, 8, 5, LAGOON), (270, 8, 5, W)):
            _circle(s, x, y, 0, r, 2, col)
            for z in (-r, r):
                s.set(x, y, z, LAMP)
                s.box(x, 0, z, x, y - 1, z, POOL_CYAN)
            for z in (-3, 3):
                s.set(x, y - r + 1, z, LAMP)
        for z in (-14, 14):
            s.box(245, -1, z, 272, -1, z, POOL_CYAN)
            for x in range(246, 274, 5):
                s.set(x, -1, z, LAMP)
        self.guest(247, 14, -21, -90, "swimmer", (270, 14, -21), 10.0)
        self.guest(271, 14, 21, 90, "swimmer", (248, 14, 21), 9.2)
        # A sequence of lower and lower ribs brings the stadium canopy down
        # to the submerged hoops before the camera reaches the waterline.
        for x, r, tone in ((247, 19, SURF), (259, 15, LAGOON), (274, 11, NAVY)):
            for z in range(-r, r + 1):
                h1 = 8 + floor(sqrt(max(0, (r - 2) ** 2 - z * z)))
                h2 = 8 + floor(sqrt(r * r - z * z))
                s.box(x - 1, h1, z, x + 1, h2, z, MILK)
                s.set(x - 1, h1, z, tone)
                if abs(z) % 5 == 0:
                    s.set(x, h1, z, LAMP)
                if abs(z) > r - 2:
                    s.box(x - 1, 0, z, x + 1, 8, z, POOL)
        # Terminate both side views past the transparent walls. Stagger the
        # two rooflines so a strip of open horizon frames the diving tank.
        for side in (-1, 1):
            color = SURF if side < 0 else SORBET
            for i in range(24, 58):
                z = i * side
                front = 276 if i < 30 or i > 54 else 274
                levels = 3 + (30 <= i <= 53) + (side < 0) + (34 <= i <= 45)
                s.box(front, 0, z, 278, 3, z, PEACH)
                for j in range(levels):
                    h = 4 + 4 * j
                    s.box(front, h, z, 278, h, z, MILK)
                    s.box(front + 1, h + 1, z, 278, h + 3, z, color if i % 6 == 0 else BLUE_GLASS)
                    s.set(front, h + 1, z, W if i % 6 == 0 else GLASS)
                    s.set(front + 2, h + 2, z, WARM if (i + j) % 9 == 0 else WINDOW)
                s.box(front, h + 4, z, 278, h + 4, z, W)
                if 33 <= i <= 35:
                    s.box(front - 1, 3, z, front, h + 7, z, color if i != 34 else W)
            for x, z in ((244, 44), (258, 40), (267, 51)):
                self.palm(x, z * side, 1, 13 if x != 258 else 16, 1)
            if side > 0:
                for z, h in ((60, 7), (66, 4), (88, 6)):
                    s.ellipsoid((274, -2, z), (4, h, 6), "stone")
                    s.ellipsoid((274, h - 2, z), (3, 2, 4), HEDGE)

    def supports(self):
        from course import local_base

        s = self.s
        for n, (path, color, r) in enumerate(
            [(ROUTE, POP, 1.45)] + [(p, c, r) for c, p, _, r, _ in self.slides]
        ):
            for x, y, z in path:
                if n == 0 and x in (83, 94):
                    continue
                drop = max(3, ceil(r + 1.15))
                top = y - drop - 1
                if n == 0 and (x, y, z) == ROUTE[11]:
                    # The flared catch has a deeper mount and a pump below it.
                    top = local_base(s, (x, y, z), dict(ride=True, r=r))[1] - 2
                if n == 0 and 178 < x < 229:
                    # Hang from the roof trusses. The eight lanes remain
                    # uninterrupted by a single pier or submerged support.
                    s.box(x, top, z - 3, x, top, z + 3, IRON)
                    s.box(x, 30, min(z - 3, -12), x, 30, max(z + 3, 6), W)
                    for zz in (z - 3, z + 3):
                        s.box(x, top + 1, zz, x, 29, zz, "chain[axis=y]")
                        s.set(x, top, zz, BRASS)
                    continue
                if top < 0:
                    continue
                if n == 0 and x >= 239:
                    if x >= 250:
                        s.box(x, 0, z, x, top, z, POOL_CYAN)
                        s.set(x, top, z, LAMP)
                    continue
                base = -1
                for k in range(top, -2, -1):
                    if s.get(x, k, z) not in ("air", "water"):
                        base = k + 1
                        break
                if base > top or not self.free(x, z, base, top, 1.15):
                    continue
                if any(abs(u - x) < 2 and abs(v - z) < 2 for u, h, v, *_ in self.machines):
                    continue
                _column(s, x, base, z, top, MILK, BRASS)
                if top - base >= 5:
                    s.set(x, top - 1, z, color)
                    s.set(x, base + 1, z, SURF)
                if top - base >= 14:
                    for a in range(base + 5, top - 3, 7):
                        s.set(x, a, z, BRASS)

    def sequence(self):
        s = self.s
        # The open glass section preserves the view of all three divers and
        # the race beneath the rim. The final submerged tube stays enclosed.
        _route(s)
        for color, points, closed, r, wet in self.slides:
            s.rail(points, color, closed=closed, r=r, ride=False, wet=wet)
        for x, y, z, name, facing in self.machines:
            d = 0 if name.endswith("_medium") else 1
            s.box(x - d, y, z - d, x + d, y + (2 if d else 0), z + d, "air")
            s.box(x - d, y - 1, z - d, x + d, y - 1, z + d, BRASS)
            s.fixture(x, y, z, name, facing)
        for args in self.people:
            s.npc(*args)
        for i, target, w, span in (
            (2, (31, 14, -4), 0.52, 14),
            (4, (54, 14, 6), 0.40, 16),
            (7, (84, 28, -19), 0.24, 15),
            (9, (111, 11, -18), 0.38, 22),
            (11, (132, 7, -8), 0.32, 18),
            (15, (151, 9, 15), 0.54, 19),
            (18, (187, 16, 5), 0.31, 16),
            (20, (204, 12, 20), 0.61, 23),
            (22, (218, 5, -11), 0.52, 19),
            (24, (231, 7, -2), 0.31, 16),
            (26, (254, 8, 0), 0.42, 18),
        ):
            s.look(ROUTE[i], target, w, span)
        for i, x, y, z, fx in (
            (1, 18, 5, 4, "foam"),
            (3, 37, 5, -4, "splash"),
            (6, 68, 13, -22, "steam"),
            (8, 84, 24, -24, "foam"),
            (9, 97, 16, -14, "splash"),
            (11, 112, 14, -24, "splash"),
            (12, 125, 8, -14, "foam"),
            (14, 136, 3, -24, "splash"),
            (14, 136, 3, -9, "splash"),
            (15, 142, 4, 9, "splash"),
            (16, 153, 2, -7, "foam"),
            (17, 161, 2, 10, "splash"),
            (19, 183, 5, 1, "foam"),
            (20, 195, 5, 19, "splash"),
            (21, 202, 5, -8, "foam"),
            (22, 214, 5, -13, "splash"),
            (23, 224, 5, -1, "foam"),
            (25, 243, 14, 2, "splash"),
            (27, 251, 10, -2, "bubbles"),
            (27, 252, 9, 2, "bubbles"),
            (28, 258, 8, -2, "bubbles"),
        ):
            s.cue(ROUTE[i], (x, y, z), fx)


def _route(s):
    s.rail(ROUTE[:2], POP, closed=True)
    s.rail(ROUTE[1:9], POP)
    s.flight([ROUTE[8], ROUTE[11]])
    s.rail(ROUTE[11:16], SUN)
    s.rail(ROUTE[15:19], SURF)
    s.rail(ROUTE[18:24], GLASS)
    s.rail(ROUTE[23:27], W)
    s.rail(ROUTE[26:], GLASS, closed=True)


def build(s):
    _Coast(s).build()
