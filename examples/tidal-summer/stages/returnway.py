"""High tide regatta. A sea-borne racing arena and a monumental splash engine.

The rider leaves the rails twice. The first parabola crosses four enclosed
racing flumes as eight tandems jump the lagoon. The second crosses the mouth of a
pressure fountain as an overhead bucket pours into the transfer cistern.
"""

from math import atan2, ceil, cos, hypot, pi, sin, tau
from random import Random

from stages import flying_pairs

BOATS = flying_pairs.BOATS

L = 228
W = 13
P = [
    (0, 11, 0),
    (12, 7, 0),
    (22, 11, -2),
    # Let the lateral velocity from the moving deck settle before each
    # launch. The two long gaps still have no supporting track or water.
    (32, 17, -5),
    (42, 22, -7),
    (53, 29, -7),
    (64, 35, -7),
    (75, 39, -7),
    (86, 40, -7),
    (97, 36, -6),
    (108, 32, -6),
    (118, 28, -7),
    (127, 27, -7),
    (135, 30, -7),
    (144, 35, -7),
    (154, 39, -7),
    (164, 39, -7),
    (174, 34, -7),
    (183, 33, -7),
    (191, 26, -7),
    (199, 18, -3),
    (206, 13, 0),
    (216, 8, 0),
    (228, 8, 0),
]

CW = "create_waterparked:"
LAMP = CW + "brass_pool_lamp"
POST = CW + "brass_awning_post[axis=y]"
RAILX = CW + "brass_pool_railing[east=true,west=true]"
RAILZ = CW + "brass_pool_railing[north=true,south=true]"
TILE = CW + "wave_border_tiles"
WHITE = "white_concrete"
CREAM = "smooth_sandstone"
MARBLE = "smooth_quartz"
RUBY = "red_concrete"
SUN = "yellow_concrete"
ORANGE = "orange_concrete"
TURQ = "cyan_concrete"
SURF = "light_blue_concrete"
DEEP = "blue_concrete"
GLASS = "cyan_stained_glass"
MIST = "light_blue_stained_glass"
OIL = "polished_blackstone"
IRON = "create:industrial_iron_block"
BRASS = "create:brass_block"
RIVET = "create:brass_casing"
FEED = "create:copper_casing"
COPPER = "waxed_cut_copper"
PATINA = "waxed_oxidized_cut_copper"
GREEN = "waxed_weathered_cut_copper"
TEAL = "dark_prismarine"
LUX = "ochre_froglight"
SEA = "sea_lantern"
DARK = "stripped_dark_oak_wood"
SPAR = "stripped_spruce_log"
OAK = "stripped_oak_wood"
TREAD = "jungle_planks"
WALL = "tuff"
STONE = "andesite"
LIGHTSTONE = "diorite"
MOSS = "moss_block"
PINE = "spruce_leaves[persistent=true]"
LEAF = "jungle_leaves[persistent=true]"
BLOOM = "flowering_azalea_leaves[persistent=true]"
FOLIAGE = "azalea_leaves[persistent=true]"


def _route(s):
    s.rail(P[:4], GLASS, closed=True)
    s.rail(P[3:7], ORANGE)
    s.flight([P[6], P[10]])
    s.rail(P[10:15], SURF)
    s.flight([P[14], P[18]])
    s.rail(P[18:22], RUBY)
    s.rail(P[21:], RUBY, closed=True)


def build(s):
    _Regatta(s).build()


class _Regatta:
    def __init__(self, s):
        self.s = s
        self.rng = Random(71189)
        self.ground = {}
        self.lanes = []
        self.fixtures = []
        self.people = []

    def build(self):
        self.tracks()
        self.shoreline()
        self.reef()
        self.harbours()
        self.race()
        self.valve()
        self.bucket()
        self.pressure_head()
        self.plunge()
        self.supports()
        self.populate()
        flying_pairs.build(self.s)
        self.sequence()

    def tracks(self):
        s = self.s
        _route(s)
        # Twin straightaway decks drain into opposite wake pools. Their
        # columns are shared wherever another flume passes underneath.
        for pts, dx, dy, color in (
            (
                [
                    (53, 40, -42),
                    (59, 39, -34),
                    (71, 35, -24),
                    (81, 33, -12),
                    (86, 32, -2),
                    (89, 31, 11),
                    (92, 28, 24),
                    (103, 22, 35),
                    (112, 16, 39),
                ],
                6,
                -1,
                (RUBY, ORANGE),
            ),
            (
                [
                    (79, 35, 43),
                    (78, 32, 31),
                    (77, 29, 20),
                    (76, 27, 10),
                    (76, 24, -1),
                    (83, 22, -12),
                    (94, 20, -17),
                    (106, 18, -18),
                    (118, 16, -18),
                ],
                -6,
                -1,
                (DEEP, SURF),
            ),
        ):
            for n, b in enumerate(color):
                dz = (0, -2, -3, -3, -2, -2, -3, -5, -5) if dx > 0 else (0, 0, 0, 0, -2, -4, -5, -6, -6)
                lane = [(x + n * dx, y + n * dy, z + n * t) for (x, y, z), t in zip(pts, dz)]
                s.rail(lane, b, r=1.6, closed=True, ride=False)
                self.lanes.append(lane)

    def actor(self, x, y, z, yaw, kind="guest", end=None, time=7.0):
        self.people.append(((x, y, z), yaw, kind, end, time))

    def fixture(self, x, y, z, id, face="west", size="jumbo"):
        self.fixtures.append((x, y, z, id + "_" + size, face))

    def pier(self, x, z, y, h, body=IRON, cap=RIVET, r=0):
        if h < y:
            return
        s = self.s
        s.box(x - r, y, z - r, x + r, h, z + r, body)
        for k in (y, h):
            s.box(x - r, k, z - r, x + r, k, z + r, cap)
        if h - y > 7:
            for k in (y + 2, h - 2):
                s.box(x - r, k, z - r, x + r, k, z + r, BRASS)

    def deck(self, x, z, xx, zz, y, slat=TREAD):
        s = self.s
        s.box(x, y - 1, z, xx, y - 1, zz, DARK)
        s.box(x, y, z, xx, y, zz, slat)
        for u in set(range(x, xx, 7)) | {xx}:
            for v in (z, zz):
                self.pier(u, v, 3, y - 1, SPAR)
        for v in set(range(z, zz, 7)) | {zz}:
            for u in (x, xx):
                self.pier(u, v, 3, y - 1, SPAR)

    def ring(self, x, y, z, r, b, w=1, depth=1, rivets=0):
        """Vertical ring facing west; measurements are radial in blocks."""
        s = self.s
        for v in range(-ceil(r), ceil(r) + 1):
            for u in range(-ceil(r), ceil(r) + 1):
                if r - w < hypot(u, v) <= r:
                    s.box(x, y + u, z + v, x + depth - 1, y + u, z + v, b)
        for i in range(rivets):
            a = tau * i / rivets
            s.set(x - 1, y + (r - w * 0.5) * sin(a), z + (r - w * 0.5) * cos(a), LUX if i % 2 else BRASS)

    def pennant(self, x, y, z, col, length=7):
        s = self.s
        s.box(x, y, z, x, y + length, z, POST)
        s.set(x, y + length + 1, z, LAMP)
        for i in range(1, length + 1):
            shift = round(0.8 * sin(0.88 * i))
            h = (length + 1 - i) // 3
            s.box(
                x + i,
                y + length - 1 - h,
                z + shift,
                x + i,
                y + length - 1 + h,
                z + shift,
                WHITE if i == 2 else col,
            )

    def line_flags(self, a, b):
        s = self.s
        n = max(2, round(hypot(b[0] - a[0], b[2] - a[2])))
        prev = a
        for i in range(n + 1):
            p = tuple(round(u + (v - u) * i / n) for u, v in zip(a, b))
            x, y, z = p
            y -= round(2.6 * sin(pi * i / n))
            s.line(prev, (x, y, z), BRASS)
            prev = (x, y, z)
            if i % 3 == 1:
                s.box(x, y - 2, z, x, y - 1, z, (RUBY, SUN, TURQ, WHITE)[(i // 3) % 4])
            elif i % 3 == 0:
                s.set(x, y, z, LUX)

    def palm(self, x, y, z, height, dx=1, dz=0):
        s = self.s
        p = (x, y, z)
        for i in range(height):
            a = (i / height) ** 1.7
            q = (x + round(a * dx), y + i, z + round(a * dz))
            s.line(p, q, OAK if i % 3 else SPAR)
            p = q
        x, y, z = p
        for i in range(8):
            a = i * tau / 8
            dx, dz = cos(a), sin(a)
            length = self.rng.randint(5, 8)
            start = p
            for j in range(1, length + 1):
                h = j / length
                q = (x + j * dx, y + 4.0 * h - 6 * h * h + (i % 2), z + j * dz)
                s.line(start, q, LEAF if i % 2 else FOLIAGE)
                if j < length - 1:
                    s.set(q[0] + dz, q[1] - 0.75, q[2] - dx, PINE if i % 2 else LEAF)
                start = q
        for d in (-1, 1):
            s.set(x + d, y - 1, z, DARK)
        s.ellipsoid((x, y + 2, z), (1.8, 2, 1.8), LEAF)

    def shoreline(self):
        s = self.s
        s.biome(-12, -6, -64, 239, 94, 64, "warm_ocean")
        # A tide-filled basin. The foundations are solid below the reef, and
        # even the small rocks around the harbour meet the bed.
        s.box(-12, -3, -64, 239, 2, 64, WALL)
        s.box(-12, 3, -64, 239, W, 64, "water")
        rng = self.rng
        for x in range(-12, 240):
            for z in range(-64, 65):
                outline = abs(z) - 53 + 3.5 * sin(0.084 * x) + 1.75 * sin(0.31 * x + 0.11 * z)
                if 49 < x < 125:
                    outline -= 4
                v = max(outline, (-4 - x) * 1.4, (x - 203) * 0.61)
                # The limestone saddle narrows around the return portal.
                if x > 178:
                    v = max(v, abs(z) * 0.71 + (x - 213) * 1.2 - 1)
                if x < 12:
                    v = max(v, abs(z) * 0.55 - (x + 9) * 1.65 - 13)
                h = round(5.2 + 1.35 * cos(x * 0.12 + sin(z * 0.21)) + cos(z * 0.28) + 0.7 * rng.random())
                h += round(3.4 * max(0, min(2.5, (v + 7) * 0.2)))
                if v > 0:
                    summit = 13 + round(
                        19
                        + 8 * sin(0.17 * x + 0.24 * z)
                        + 8 * cos(0.34 * x + 0.17 * z)
                        + 4 * sin(0.48 * x - 0.4 * z)
                    )
                    h = round(14 + min(v / 8, 1) * max(7, summit - 14) + 1.1 * rng.random())
                    if x > 205:
                        h = max(h, round(14 + (x - 206) * 0.93 + 4 * sin(0.24 * z) + 2 * cos(0.34 * x)))
                # The far ridge is visible between the paired start decks.
                ridge = abs(z) - 57
                if ridge > 0:
                    seam = (
                        35 + 7 * cos(0.135 * x) + 4 * sin(0.37 * x + 0.2 * z) + 3 * cos(0.52 * x - 0.6 * z)
                    )
                    if 56 < x < 208:
                        seam += min(14, 0.55 * (x - 56), 0.55 * (208 - x))
                    h = max(h, round(13 + (seam - 13) * ridge / 7))
                if abs(z) == 64 or x in (-12, 239):
                    h = max(h, 24)
                if x < 39 and abs(z) <= 12:
                    h = min(h, 4 if x >= -7 else 20)
                if x == -12:
                    h = max(h, 20)
                self.ground[x, z] = h
                if h < 14:
                    s.box(x, 3, z, x, h, z, CREAM if h < 9 else "sandstone")
                    if (x * 5 + z * 7) % 37 == 0:
                        s.set(x, h, z, "prismarine")
                    if x % 7 == 0 and z % 7 == 0:
                        s.set(x, h, z, SEA)
                    continue
                s.box(x, 3, z, x, h, z, WALL)
                if h > 17:
                    y1 = round(14 + 1.7 * sin(0.17 * x + 0.18 * z))
                    y2 = round(y1 + 0.52 * (h - y1))
                    s.box(x, y1, z, x, y2, z, STONE)
                    s.box(x, y2 + 1, z, x, h - 1, z, LIGHTSTONE if (x // 9 + z // 14) % 3 else "calcite")
                    if h > 22:
                        q = round(2.4 + 1.3 * sin(0.15 * x + 0.2 * z))
                        s.box(x, h - q, z, x, h - 1, z, "mossy_cobblestone")
                s.set(x, h, z, MOSS)
        # Small groups of wind-shaped evergreens break up the white cliffs.
        for _ in range(580):
            x = rng.randrange(-7, 236)
            z = rng.randrange(-59, 60)
            h = self.ground[x, z]
            if h < 17 or (x > 190 and abs(z) < 22):
                continue
            s.ellipsoid((x, h + 0.7, z), (3, 1.8, 3), rng.choice((FOLIAGE, PINE, BLOOM)))
            if rng.random() < 0.42:
                k = rng.randint(7, 14)
                s.box(x, h, z, x, h + k - 2, z, SPAR)
                for i in range(k - 2):
                    r = min(3.3, (k - 2 - i) * 0.32 + 0.35)
                    s.disc(x, h + 3 + i, z, r, PINE if i % 4 else LEAF)
        for x, z in ((2, -42), (12, 51), (29, -52), (33, 44), (124, 51), (127, -47), (168, 50), (183, -46)):
            self.palm(x, self.ground[x, z], z, 15, 4, 1)

    def reef(self):
        s = self.s
        s.box(-8, 3, -8, 20, 4, 8, "prismarine_bricks")
        s.box(-8, 5, -8, 20, 13, 8, "water")
        rng = self.rng
        for i in range(140):
            x = rng.randrange(-7, 34)
            z = rng.choice((-1, 1)) * rng.randrange(5, 18) - round(max(0, x - 13) * 0.31)
            base = 5 if abs(z) <= 8 and x <= 20 else self.ground[x, z] + 1
            if base > 12:
                continue
            y = rng.randint(base, 12)
            b = rng.choice(
                (
                    "horn_coral_block",
                    "brain_coral_block",
                    "fire_coral_block",
                    "bubble_coral_block",
                    "tube_coral_block",
                )
            )
            s.box(x, base, z, x, y, z, b)
            if y < 12:
                s.set(x, y + 1, z, b)
            if i % 5 == 0:
                s.set(x, base, z, SEA)
        for x, y, z, r in ((13, 8, 0, 5), (22, 11, -2, 6), (31, 16, -6, 7)):
            self.ring(x, y, z, r, PATINA, 1.3, 2, 12)
            self.ring(x - 1, y, z, r - 0.7, BRASS, 1, 1)
            for d in (-1, 1):
                self.pier(x, z + d * (r - 1), 3, y, TEAL)
        s.box(38, 8, -24, 43, 14, -17, TEAL)
        s.box(38, 14, -24, 43, 14, -17, RIVET)
        self.fixture(40, 15, -20, "index_sprinkler", "east")
        self.actor(39, 14, -1, 110, "swimmer", (33, 14, 0), 7.5)
        self.actor(28, 14, -16, -35, "dolphin", (35, 14, -15), 5.5)

    def harbours(self):
        s = self.s
        # Race stands have a row of front-facing box seats, standing room,
        # a scalloped canvas awning and a small flagstaff on the windward edge.
        for x, z, sign, c in (
            (21, 13, 1, RUBY),
            (20, -27, -1, TURQ),
            (116, 19, 1, ORANGE),
            (113, -32, -1, DEEP),
        ):
            self.deck(x, min(z, z + sign * 10), x + 23, max(z, z + sign * 10), 15)
            for i in range(3):
                a = z + sign * (3 + i * 2)
                s.box(x + 1, 16, a, x + 22, 16 + i, a + sign, CREAM)
                s.box(x + 1, 16 + i, a, x + 22, 16 + i, a, c if i == 0 else TREAD)
            s.box(x + 1, 16, z, x + 22, 16, z, RAILX)
            for u in (x, x + 11, x + 23):
                for v in (z, z + 10 * sign):
                    self.pier(u, v, 15, 23, WHITE)
                    s.set(u, 24, v, LAMP)
                s.line((u, 21, z), (u, 23, z + sign * 6), DARK)
            for u in range(x, x + 24):
                b = c if (u - x) % 6 < 4 else WHITE
                for i in range(-1, 12):
                    y = 24 - round(((i - 6) / 5) ** 2)
                    s.set(u, y, z + sign * i, b)
                if (u - x) % 6 not in (0, 3):
                    s.set(u, 21, z - sign, b)
            self.pennant(x, 24, z + 5 * sign, c, 6)
            for i in (2, 6, 9, 14, 17, 21):
                j = (i + 1) % 3
                self.actor(x + i, 17 + j, z + (3 + 2 * j) * sign, 180 if sign > 0 else 0)
            self.actor(x + 17, 16, z + sign, 84, "lifeguard", (x + 4, 16, z + sign), 9.7)
            self.palm(x + 2, 16, z + sign * 9, 14, 3, -sign)
            for u in (x + 5, x + 19):
                self.pier(u, z - 4 * sign, 4, 14, PATINA)
                self.fixture(u, 15, z - 4 * sign, "fountain_nozzle", "north" if sign > 0 else "south")
        # Colour-coded floating dividers define the two landing pools.
        for d in (-1, 1):
            x0, z0 = (120, -21) if d < 0 else (114, 36)
            for x in range(x0, x0 + 20, 4):
                for v in (-1, 1):
                    s.set(x, W, z0 + v * 5, WHITE)
                    s.set(x, W + 1, z0 + v * 5, ORANGE if d > 0 else SURF)
            self.actor(x0 + 8, W + 1, z0, 90, "swimmer", (x0 + 13, W + 1, z0 + 1), 6.0)
        for x, z, ex, ez in ((43, 7, 57, 7), (66, 13, 65, 22), (124, -9, 133, -8), (179, 10, 189, 8)):
            self.actor(x, W + 1, z, round(-atan2(ex - x, ez - z) * 180 / pi), "boat", (ex, W + 1, ez), 7.5)

    def tower(self, x, z, sign, y, b):
        s = self.s
        # Paired start decks sit just behind the open mouths of the lanes.
        a = z + 3 * sign
        for u in (x - 7, x + 7):
            for v in (a, a + 7 * sign):
                self.pier(u, v, 4, y + 9, WHITE, BRASS, 1)
                s.box(u - 1, 14, v - 1, u + 1, 19, v + 1, b)
                s.box(u - 1, y - 5, v - 1, u + 1, y - 2, v + 1, b)
                s.box(u - 1, y + 5, v - 1, u + 1, y + 7, v + 1, b)
                s.set(u, y + 10, v, LUX)
            for v in range(16, y - 3, 7):
                s.line((u, v, a), (u, v + 6, a + 7 * sign), BRASS)
                s.line((u, v + 6, a), (u, v, a + 7 * sign), IRON)
        for k in (18, y - 10):
            s.box(x - 7, k, a, x + 7, k, a + 7 * sign, IRON)
            for u in range(-6, 7, 3):
                s.set(x + u, k, a - sign, LUX)
        s.box(x - 8, y - 1, a, x + 8, y, a + 8 * sign, CREAM)
        s.box(x - 8, y, a, x + 8, y, a, BRASS)
        s.box(x - 8, y + 1, a + 8 * sign, x + 8, y + 1, a + 8 * sign, RAILX)
        for dx in range(-9, 10):
            h = y + 9 + round(3 * sin(pi * (dx + 9) / 18))
            s.box(x + dx, h, a - 2 * sign, x + dx, h, a + 9 * sign, b if (dx + 9) % 6 < 4 else WHITE)
            s.box(x + dx, h - 1, a - 3 * sign, x + dx, h, a - 3 * sign, COPPER)
            for dy in range(2):
                s.set(x + dx, y + 7 + dy, a - sign, OIL if (dx + dy) % 2 else WHITE)
        for u in (x - 7, x + 7):
            self.pennant(u, y + 11, a, b)
            port = u + (4 if u > x else -4)
            self.fixture(port, y + 2, a - sign, "fountain_nozzle", "up")
            s.box(port - 1, y, a - 2 * sign, port + 1, y + 1, a, BRASS)
            s.box(u, y, a, port, y + 1, a, BRASS)
        self.actor(x, y + 1, a + 2 * sign, 180 if sign > 0 else 0, "lifeguard")
        for i in (-4, 3):
            self.actor(x + i, y + 1, a + 4 * sign, 180 if sign > 0 else 0)

    def drive(self, x, y, z, rpm):
        # Motor on the negative X end. The three exposed moving parts share
        # one speed and the final flywheel faces away from the mounting wall.
        s = self.s
        s.box(x - 2, y - 1, z - 1, x - 1, y + 1, z + 1, RIVET)
        s.set(x - 3, y, z, SEA)
        s.special.append(("axle", (x, y, z), "x", rpm, ["large_cogwheel", "shaft", "flywheel"]))

    def race(self):
        s = self.s
        self.tower(56, -42, -1, 38, RUBY)
        self.tower(76, 43, 1, 33, DEEP)
        # Hydraulic launch rails. The air above the orange lip stays clear.
        for x, z, d in ((55, -22, -1), (56, -2, 1)):
            self.pier(x, z, 4, 31, CREAM, RIVET, 1)
            for k, b, r in (
                (14, IRON, 3),
                (15, PATINA, 3),
                (16, BRASS, 2),
                (23, COPPER, 2),
                (24, ORANGE, 2),
                (29, RIVET, 2),
                (30, IRON, 2),
                (31, COPPER, 2),
            ):
                s.disc(x, k, z, r, b)
            s.box(x, 17, z + 3 * d, x, 28, z + 3 * d, PATINA)
            s.line((x, 28, z + 3 * d), (x, 28, z), BRASS)
            self.drive(x + 1, 26, z + 3 * d, 64 * d)
            self.fixture(x, 32, z, "fountain_nozzle", "up")
            self.pennant(x, 31, z + 3 * d, RUBY if d < 0 else ORANGE, 8)
            s.line((x, 24, z), (63, 30, -10), BRASS)
            s.line((x, 17, z), (63, 28, -10), IRON)
        for x, z, d in ((65, -29, -1), (65, 29, 1)):
            self.pier(x, z, 4, 28, WHITE, RIVET, 1)
            s.disc(x, 28, z, 2, COPPER)
            self.fixture(x, 29, z, "index_sprinkler")
            self.line_flags((x, 27, z), (48 if d < 0 else 68, 42, z + d * 16))
        for d in (-1, 1):
            x, z = (105, 4) if d < 0 else (106, 18)
            self.pier(x, z, 4, 21, TEAL, RIVET, 1)
            s.disc(x, 21, z, 2.5, COPPER)
            self.fixture(x, 22, z, "index_sprinkler", "south" if d < 0 else "north")
            for j in (0, 1):
                xx, zz = 114 + j * 9, 12 + d * 5
                self.pier(xx, zz, 4, 15, RUBY)
                self.fixture(xx, 16, zz, "fountain_nozzle", "up")
        # Beneath the crossed tracks four launchers draw a V in the lagoon.
        for x, z in ((87, 6), (81, 10), (93, -8), (98, -13)):
            self.pier(x, z, 5, 14, COPPER)
            self.fixture(x, 15, z, "pulse_geyser", "up")

    def valve(self):
        s = self.s
        # A single six-spoke shutoff wheel in silhouette over the pressure
        # head. The axial bonnet sits on the tall branch behind the handwheel.
        x, y, z = 175, 42, -32
        for k in range(4, 48):
            b, r = PATINA, 4.25
            if k in (13, 15, 23, 25, 33, 35, 46):
                b, r = IRON, 5.5
            if k in (14, 24, 34, 47):
                b, r = BRASS, 5.9
            s.disc(x + 8, k, z, r, b)
        for i in range(4, 11):
            s.ellipsoid((x + i, y, z), (0.1, 4.3, 4.3), COPPER)
        self.ring(x + 3, y, z, 6, BRASS, 6.1, 2, 12)
        self.ring(x + 2, y, z, 4.7, IRON, 4.8, 1)
        for i in range(6):
            a = pi / 6 + i * tau / 6
            b = y + 11.4 * sin(a)
            c = z + 11.4 * cos(a)
            s.line((x, y, z), (x, b, c), RUBY, 1.25)
            s.line((x - 1, y, z), (x - 1, b, c), "red_terracotta")
            s.ellipsoid((x, b, c), (1.8, 2.0, 2.0), RUBY)
            s.set(x - 2, b, c, LUX)
        self.ring(x - 1, y, z, 13.7, RUBY, 2.7, 3)
        self.ring(x - 2, y, z, 13.5, "red_terracotta", 0.7, 1)
        self.ring(x - 2, y, z, 12.3, RUBY, 1.1, 1)
        self.ring(x - 2, y, z, 4.1, RUBY, 4.2, 5)
        self.ring(x - 3, y, z, 3.1, BRASS, 3.2, 1, 8)
        self.ring(x - 4, y, z, 2.2, IRON, 2.3, 1)
        s.set(x - 5, y, z, RIVET)
        for i in range(12):
            a = i * pi / 6
            s.set(x - 3, y + 12 * sin(a), z + 12 * cos(a), RIVET if i % 2 else LUX)
        # Oversize copper elbow. Individual flanges are perpendicular to
        # the pipe at each bend, with a water wheel over each inspection bay.
        for u in range(159, 184):
            s.ellipsoid((u, 21, z), (0.1, 3.5, 3.5), BRASS if u in (160, 169, 179) else COPPER)
            if u in (161, 168, 178):
                self.ring(u, 21, z, 4.4, IRON, 1, 1)
        for v in range(-32, -13):
            r = 4.4 if v in (-30, -24, -18) else 3.3
            b = BRASS if r > 4 else PATINA
            s.ellipsoid((159, 21, v), (r, r, 0.1), b)
        for u, d in ((165, -1), (176, 1)):
            self.pier(u, z + 5, 4, 24, CREAM, IRON, 1)
            self.drive(u - 1, 19, z + 8, 56 * d)
            self.fixture(u, 25, z + 5, "splash_wheel", "south")
            s.disc(u, 24, z + 5, 2, BRASS)
        # Parallel pressure gauges: warm white faces, diverging needles.
        for u, v, amount in ((149, -29, 2.5), (145, -40, 0.64)):
            self.pier(u + 5, v, 4, 30, IRON, RIVET, 1)
            self.ring(u, 31, v, 6, PATINA, 6.2, 5)
            self.ring(u - 1, 31, v, 5.7, BRASS, 5.8, 1, 12)
            self.ring(u - 2, 31, v, 4.75, CREAM, 4.8, 1)
            for j in range(9):
                a = -0.5 + j * (pi + 1) / 8
                s.set(u - 3, 31 + 4 * sin(a), v + 4 * cos(a), RUBY if j < 3 else IRON)
            s.line((u - 3, 31, v), (u - 3, 31 + 3.3 * sin(amount), v + 3.3 * cos(amount)), RUBY)
            s.set(u - 4, 31, v, RIVET)
            s.disc(u + 5, 27, v, 2.7, BRASS)
            self.pier(u + 6, v, 25, 37, PATINA, RIVET, 1)
            self.fixture(u + 6, 38, v, "fountain_nozzle", "up")

    def bucket(self):
        s = self.s
        cx, cy, cz = 158, 44, 18
        # Sample the shell in the tilted cup's coordinates. The rim rolls
        # forward by 55 degrees; the waterline stays level in world space.
        co, si = cos(0.955), sin(0.955)
        for x in range(cx - 15, cx + 15):
            for y in range(cy - 14, cy + 16):
                h = -(x - cx) * si + (y - cy) * co
                if h < -8.6 or h > 8.9:
                    continue
                u = (x - cx) * co + (y - cy) * si
                r = 7.4 + (h + 8.6) * 0.188
                rolled = h > 6.6 or h < -7
                for z in range(cz - 12, cz + 13):
                    d = hypot(u, z - cz)
                    if d > r + (0.9 if rolled else 0):
                        continue
                    if d < r - 1.5 and h > -7:
                        if y <= 42:
                            s.set(x, y, z, "light_blue_stained_glass" if y > 40 else SURF)
                        continue
                    if rolled:
                        b = BRASS if h > 7.5 or h < -8 else IRON
                    elif abs(h - 3.6) < 1.3:
                        b = WHITE
                    elif abs(h + 4.6) < 0.75:
                        b = ORANGE
                    elif h < -6:
                        b = "red_terracotta"
                    else:
                        b = RUBY
                    s.set(x, y, z, b)
        # Raised bail and the heavy grip bridge the two trunnions.
        for d in (-1, 1):
            z = cz + d * 13
            s.box(cx - 1, cy - 1, z, cx + 1, cy + 1, cz + d * 8, IRON)
            s.box(cx, cy, z, cx, cy + 11, z, COPPER)
            s.line((cx, cy + 11, z), (cx, cy + 19, cz + d * 6), BRASS, 1.18)
            s.line((cx, cy + 19, cz + d * 6), (cx, cy + 19, cz), IRON, 1.4)
            for x in (cx - 8, cx + 8):
                self.pier(x, z, 4, 18, CREAM, BRASS, 1)
                s.line((x, 18, z), (cx, 44, z), PATINA, 1.7)
                s.line((x, 18, z - d), (cx, 44, z - d), GREEN)
            for k in (21, 31, 39):
                dx = round(8 * (44 - k) / 26)
                s.box(cx - dx, k, z - 1, cx + dx, k, z + 1, IRON)
                s.set(cx - dx - 1, k, z, LUX)
            s.ellipsoid((cx, cy, z), (3, 3, 2.3), RIVET)
            s.ellipsoid((cx, cy, z + 2 * d), (2.25, 2.25, 1.1), BRASS)
            s.set(cx, cy, z + 3 * d, SEA)
            self.drive(cx - 3, 24, z + d * 2, 72 * d)
            self.pennant(cx + 6, 23, z + d * 2, RUBY)
        for z in range(cz - 4, cz + 5):
            s.ellipsoid((cx, cy + 19, z), (2, 2, 0.1), DARK if abs(z) < 4 else BRASS)
        # The gallery catches the high fall, then tips three independent
        # buckets over the second drop. The upper row shares a single
        # fifteen-block lip, set back so the arc lands inside the cistern.
        for z in range(12, 25, 3):
            self.fixture(146, 39, z, "flume_spillway", "west")
            s.box(144, 40, z - 1, 146, 41, z + 1, MIST)
            s.box(146, 40, z - 1, 148, 42, z + 1, GLASS)
            for u in range(3):
                s.box(143, 40, z - 1 + u, 143, 41 + (u == 1), z - 1 + u, MIST)
        for z in (10, 26):
            self.pier(145, z, 4, 28, PATINA, RIVET, 1)
            s.line((145, 18, z), (140, 26, z), BRASS)
            s.box(139, 26, z, 149, 27, z, IRON)
            s.set(139, 27, z, LUX)
        s.box(141, 25, 10, 148, 27, 26, TEAL)
        s.box(141, 27, 10, 148, 28, 26, BRASS)
        s.box(143, 28, 11, 147, 28, 25, "water")
        for z in (13, 18, 23):
            self.fixture(140, 27, z, "tipping_bucket")
            s.box(138, 26, z - 1, 143, 26, z + 1, RIVET)
            s.box(141, 26, z - 1, 142, 28, z + 1, COPPER)
        for z in (14, 22):
            self.pier(144, z, 4, 15, TEAL, BRASS, 1)
            self.fixture(144, 16, z, "index_sprinkler", "west")

    def pressure_head(self):
        s = self.s
        x, z = 159, -9
        # The broad bell is pitched high enough that the centre jet just
        # misses the hull. Four pulsing cylinders surround nine steady jets.
        for k in range(4, 32):
            r = 6.7
            b = PATINA
            if k < 17:
                r, b = 10.2, TEAL
            if k in (13, 15, 17):
                r, b = 11.3, IRON
            if k in (14, 16):
                r, b = 11.3, BRASS
            if k in (22, 24):
                r, b = 8.3, IRON
            if k == 23:
                r, b = 8.5, BRASS
            if k >= 25:
                r, b = 8 + 0.75 * (k - 25), COPPER
            if k in (28, 30):
                r, b = 11.8, IRON
            if k == 29:
                r, b = 12.0, BRASS
            if k == 31:
                r, b = 11.3, ORANGE
            s.disc(x, k, z, r, b)
        s.disc(x, 31, z, 10.4, BRASS)
        s.disc(x, 31, z, 9.0, TEAL)
        s.disc(x, 31, z, 7.5, PATINA)
        s.disc(x, 31, z, 6.4, IRON)
        for i in range(24):
            a = tau * i / 24
            u, v = cos(a), sin(a)
            s.set(x + 10.9 * u, 32, z + 10.9 * v, LUX if i % 2 else RIVET)
            if i % 3:
                continue
            xx, zz = x + 9 * u, z + 9 * v
            self.pier(round(xx), round(zz), 16, 27, RUBY, BRASS)
            s.line((xx, 26, zz), (x + 11 * u, 28, z + 11 * v), COPPER, 1.05)
            s.set(x + 10 * u, 24, z + 10 * v, SEA)
        for du, dv in ((0, 0), (-4, 0), (4, 0), (0, -4), (0, 4), (-4, -4), (4, -4), (-4, 4), (4, 4)):
            xx, zz = x + du, z + dv
            k = 33 if du == dv == 0 else 32
            s.disc(xx, k - 1, zz, 2.15, BRASS)
            self.fixture(xx, k, zz, "fountain_nozzle", "up")
        for du, dv in ((8, 0), (-8, 0), (0, 8), (0, -8)):
            xx, zz = x + du, z + dv
            s.disc(xx, 31, zz, 2.25, GREEN)
            self.fixture(xx, 32, zz, "pulse_geyser", "up")

    def plunge(self):
        s = self.s
        # A striped lifebuoy around the bore throws the eye back to the red
        # pipe. Keep the pool on the west side of the retaining wall dry-side
        # transition so that no source flows into the return tunnel.
        s.box(201, 2, -12, 239, 13, 12, WALL)
        s.box(201, 12, -14, 202, 13, 14, BRASS)
        for x in range(202, 239):
            y = round(max(8, 15 - (x - 202) * 0.54))
            r = 5.5 if x < 214 else 4.2
            s.ellipsoid((x, y, 0), (0.05, r, r), "air")
            if x in (203, 207, 211, 217, 223, 229, 234):
                self.ring(x, y, 0, r - 0.1, IRON, 1, 1)
                for d in (-1, 1):
                    for dz in (-1, 1):
                        s.set(x, y + d * round(r * 0.72), dz * round(r * 0.72), LUX)
                self.ring(x + 1, y, 0, r - 0.5, RUBY, 1, 1)
        for d in (-1, 1):
            self.pier(196, -3 + d * 10, 4, 17, PATINA, BRASS, 1)
            s.box(191, 13, -3 + d * 7, 199, 14, -3 + d * 14, TEAL)
            self.fixture(192, 15, -3 + d * 9, "fountain_nozzle", "up")
            self.fixture(187, 15, -6 + d * 6, "index_sprinkler", "north" if d > 0 else "south")
            self.pier(187, -6 + d * 6, 4, 14, COPPER)
            self.pier(196, -3 + d * 13, 14, 17, RIVET)
            self.pennant(196, 17, -3 + d * 13, RUBY)
        # Bound rope, four white cloth patches, recessed brass band.
        x, y, z = 196, 18, -3
        self.ring(x + 1, y, z, 11.1, BRASS, 4.4, 2)
        for i in range(192):
            a = tau * i / 192
            r = 9.0 + 0.24 * cos(16 * a)
            b = WHITE if abs(cos(2 * a)) < 0.54 else RUBY
            s.ellipsoid((x, y + r * sin(a), z + r * cos(a)), (1.8, 2, 2), b)
        self.ring(x - 1, y, z, 11.8, CREAM, 0.85, 1)
        self.ring(x - 1, y, z, 7.7, BRASS, 0.8, 1, 16)
        for i in range(8):
            a = tau * i / 8
            s.line(
                (x - 2, y + 7.8 * sin(a), z + 7.8 * cos(a)),
                (x - 2, y + 11.6 * sin(a), z + 11.6 * cos(a)),
                COPPER,
            )
        for d in (-1, 1):
            self.pier(188, 17 * d, 4, 19, PATINA, BRASS, 1)
            self.pier(185, 22 * d, 4, 24, PATINA, BRASS, 1)
            self.fixture(188, 20, 17 * d, "fountain_nozzle", "up")
            self.fixture(185, 25, 22 * d, "fountain_nozzle", "up")
            for u in (183, 188):
                self.palm(u, 13, d * (32 + (u % 7)), 13, 2, -d)

    def supports(self):
        s = self.s
        # Keep support columns clear of every crossing. Where a prop flume
        # would cut a column, carry the load out to a pair of side piles.
        links = []
        for lane in self.lanes + [P]:
            for (x, y, z), (u, v, w) in zip(lane, lane[1:]):
                for k in range(16):
                    t = k / 16
                    links.append((x + (u - x) * t, y + (v - y) * t, z + (w - z) * t))

        def clear(x, z, y):
            return all(v > y + 2.45 or (x - u) ** 2 + (z - w) ** 2 > 10 for u, v, w in links)

        def tower(x, y, z, b):
            # Carry the red span on a short steel knee over the two blue lanes.
            if (x, z) in ((76, -7), (86, -17)):
                bridge = 26
                foot = x - 1
                self.pier(foot, z, 3, bridge, WHITE, RIVET)
                s.line((foot, bridge, z), (x, bridge + 1, z), IRON)
                self.pier(x, z, bridge + 1, y - 4, WHITE, RIVET)
                return
            self.pier(x, z, 3, y - 4, WHITE, RIVET)
            if y < 21:
                return
            s.disc(x, 14, z, 1.5, IRON)
            s.disc(x, 15, z, 1.15, b)
            s.disc(x, y - 5, z, 1.1, BRASS)
            for yy in range(18, y - 6, 5):
                s.set(x, yy, z, b)

        for lane, b in zip(self.lanes + [P], (RUBY, ORANGE, DEEP, SURF, PATINA)):
            for i, (x, y, z) in enumerate(lane):
                if lane is P and i in (7, 8, 9, 15, 16, 17):
                    continue
                if y < 9:
                    self.pier(x, z, 2, 4, IRON)
                    continue
                if clear(x, z, y - 4):
                    tower(x, y, z, b)
                    continue
                # A low track under this pier has its own supports.
                for ax, az in (
                    (5, 0),
                    (0, 5),
                    (5, 5),
                    (5, -5),
                    (7, 0),
                    (0, 7),
                    (7, 3),
                    (3, 7),
                    (7, -3),
                    (3, -7),
                ):
                    if clear(x - ax, z - az, y - 4) and clear(x + ax, z + az, y - 4):
                        for d in (-1, 1):
                            tower(x + d * ax, y, z + d * az, b)
                        s.line((x - ax, y - 4, z - az), (x + ax, y - 4, z + az), IRON)
                        break

        # Staggered upper orange lane is carried by the adjacent red
        # lane's truss; two lower racing lines pass directly under it.
        s.line((86, 28, -17), (87, 28, -15), IRON)
        s.set(87, 28, -15, RIVET)

    def populate(self):
        s = self.s
        for x, y, z, id, face in self.fixtures:
            h = int(id.startswith(("splash_wheel", "tipping_bucket")))
            s.box(x - 1, y, z - 1, x + 1, y + h, z + 1, "air")
            s.box(x - 1, y - 1, z - 1, x + 1, y - 1, z + 1, RIVET)
            s.fixture(x, y, z, id, face)
        for p, yaw, style, end, t in self.people:
            s.npc(p, yaw, style, end, t)

    def sequence(self):
        s = self.s
        # Look over the lips as the two arcs crest, rather than out at the
        # horizon. On landing the mouth of the next flume stays in view.
        for i, target, weight, span in (
            (2, (42, 20, -9), 0.21, 10),
            (4, (62, 36, -17), 0.21, 13),
            (5, (76, 35, -6), 0.22, 12),
            (6, (83, 31, -2), 0.42, 14),
            (7, (90, 29, 6), 0.55, 14),
            (8, (99, 28, 13), 0.56, 15),
            (9, (114, 24, 12), 0.39, 16),
            (10, (147, 40, 14), 0.23, 14),
            (11, (151, 44, 17), 0.38, 13),
            (12, (152, 44, 17), 0.48, 14),
            (13, (149, 39, 13), 0.37, 13),
            (14, (159, 35, -6), 0.46, 15),
            (15, (164, 32, -10), 0.59, 13),
            (16, (176, 36, -23), 0.32, 13),
            (17, (196, 20, -4), 0.34, 13),
            (19, (197, 17, -2), 0.35, 15),
        ):
            s.look(P[i], target, weight, span)
        for i, x, y, z, effect in (
            (1, 19, 10, -2, "bubbles"),
            (2, 30, 14, -5, "bubbles"),
            (3, 36, 15, -11, "splash"),
            (4, 52, 26, -7, "steam"),
            (5, 56, 34, -3, "splash"),
            (5, 55, 34, -21, "splash"),
            (6, 67, 35, -10, "foam"),
            (7, 82, 34, -9, "glow"),
            (7, 88, 26, 5, "splash"),
            (8, 95, 29, 16, "splash"),
            (9, 105, 27, 8, "foam"),
            (10, 115, 20, 6, "splash"),
            (11, 124, 21, 17, "splash"),
            (12, 139, 26, 18, "steam"),
            (12, 145, 30, 12, "foam"),
            (13, 145, 37, 15, "splash"),
            (14, 151, 35, -9, "foam"),
            (14, 155, 34, -6, "splash"),
            (15, 159, 38, -9, "splash"),
            (15, 163, 36, -13, "foam"),
            (16, 168, 34, -9, "splash"),
            (17, 183, 23, -9, "foam"),
            (18, 191, 20, -10, "splash"),
            (19, 196, 20, 4, "glow"),
            (20, 204, 15, 0, "steam"),
            (21, 210, 11, 1, "glow"),
        ):
            s.cue(P[i], (x, y, z), effect)
