"""Sunwheel Bay.  The quay, the high diving pools and the old saltwater lift.

Only the pilot's flume is a through route.  The racing lanes, whirlpools and
playground all sit in the same drained caldera behind the entrance theatre.
"""

from math import cos, floor, hypot, pi, sin, sqrt, tau
from random import Random

L = 332
W = -12
P = [
    (0, 13, 0),
    (12, 10, 0),
    (19, 9, 0),
    (27, 8, 0),
    (38, 7, 0),
    (49, 4, -4),
    (58, 1, -13),
    (65, -2, -24),
    (75, -4, -31),
    (88, -4, -33),
    (100, -3, -29),
    (110, -1, -19),
    (113, 1, -6),
    (109, 3, 7),
    (107, 8, 19),
    (108, 7, 40),
    (112, 3, 49),
    (124, 0, 50),
    (138, -2, 46),
    (149, -4, 36),
    (155, -7, 23),
    (162, -8, 12),
    (169, -8, 0),
    (179, -6, -9),
    (190, -4, -11),
    (201, -5, -7),
    (209, -8, 3),
    (215, -8, 16),
    (224, -6, 24),
    (235, -2, 26),
    (247, 5, 22),
    (253, 10, 10),
    (256, 16, -3),
    (252, 21, -17),
    (246, 23, -31),
    (249, 22, -44),
    (261, 20, -51),
    (274, 14, -51),
    (284, 5, -42),
    (287, 0, -30),
    (288, -3, -18),
    (295, -1, -8),
    (306, 4, -2),
    (313, 8, 0),
    (320, 8, 0),
    (332, 8, 0),
]

Q = "smooth_quartz"
PILLAR = "quartz_pillar[axis=y]"
IVORY = "smooth_sandstone"
SAND = "cut_sandstone"
BLUE = "blue_concrete"
SEA = "light_blue_concrete"
LAGOON = "cyan_concrete"
MARINE = "dark_prismarine"
SKY = "light_blue_stained_glass"
CLOUD = "white_concrete"
SUN = "yellow_concrete"
CORAL = "orange_concrete"
RED = "red_concrete"
LAMP = "sea_lantern"
GLOW = "ochre_froglight"
COPPER = "waxed_cut_copper"
PATINA = "waxed_weathered_cut_copper"
TIN = "waxed_oxidized_cut_copper"
BRASS = "create:brass_block"
GEAR = "create:brass_casing"
MACHINE = "create:copper_casing"
IRON = "create:industrial_iron_block"
GOLD = "gold_block"
BEAM = "stripped_spruce_wood"
OAK = "stripped_oak_wood"
DECK = "jungle_planks"
AW = "create_waterparked:"
POOL = AW + "white_pool_tiles"
AQUA = AW + "light_blue_pool_tiles"
FOAM = AW + "wave_border_tiles"
LIGHT = AW + "brass_pool_lamp"
HEDGE = "azalea_leaves[persistent=true]"
LEAF = "jungle_leaves[persistent=true]"
SHRUB = "flowering_azalea_leaves[persistent=true]"
CYPRESS = "spruce_leaves[persistent=true]"
RAILX = AW + "brass_pool_railing[east=true,west=true]"
RAILZ = AW + "brass_pool_railing[north=true,south=true]"
POST = AW + "brass_awning_post[axis=y]"
POSTX = AW + "brass_awning_post[axis=x]"
POSTZ = AW + "brass_awning_post[axis=z]"
PENNANTX = AW + "pool_pennants[axis=x]"
PENNANTZ = AW + "pool_pennants[axis=z]"
CARDINALS = ((1, 0), (0, 1), (-1, 0), (0, -1))


def iround(x):
    return int(round(x))


def arc_points(x, z, r, num, rot=0):
    for n in range(num):
        a = tau * n / num + rot
        yield iround(x + r * cos(a)), iround(z + r * sin(a))


def _route(s):
    s.rail(P[:3], LAGOON, closed=True)
    s.rail(P[2:11], CLOUD)
    s.rail(P[10:15], SEA)
    s.flight(P[14:16])
    s.rail(P[15:19], SEA)
    s.rail(P[18:26], SUN)
    s.rail(P[25:32], CORAL)
    s.rail(P[31:39], SKY)
    s.rail(P[38:44], CORAL)
    s.rail(P[43:], CORAL, closed=True)


def build(s):
    _Bay(s).build()


class _Bay:
    def __init__(self, s):
        self.s = s
        self.random = Random(940471)
        self.f = []
        self.n = []
        self.props = []
        self.ground = {}
        self.exclusion = {}
        # Tangent-space clearance check for piers and thin scenic elements.
        self.reserve(P)

    def build(self):
        self.terrain()
        self.villages()
        self.channels()
        self.gate()
        self.parade()
        self.palace()
        self.regatta()
        self.aqueduct()
        self.galleon()
        self.surf()
        self.kraken()
        self.finale()
        self.pump_house()
        self.aerostat(271, 33, -15, 7, "red_wool")
        self.aerostat(139, 28, -47, 6, "orange_wool")
        self.aerostat(216, 26, 65, 6, "cyan_wool")
        self.stands()
        for i in (7, 8):
            # The tubes meet the mantle through real openings, with no
            # blocks inside their first lengths.
            a, b = self.props[i][0][:2]
            self.s.line(a, b, "air", radius=2.65)
        self.piling()
        self.populate()
        self.sequence()
        # Clear any overhanging fronds from the two mechanical door pockets.
        for z in (-15, 7):
            self.s.box(26, 2, z, 26, 15, z + 7, "air")

    def reserve(self, points):
        for a, b in zip(points, points[1:]):
            count = 2 * max(abs(b[i] - a[i]) for i in range(3))
            for k in range(count):
                x, y, z = (iround(v + (w - v) * k / count) for v, w in zip(a, b))
                self.exclusion.setdefault((x, z), set()).add(y)

    def safe(self, x, y, z, high, r=3):
        for u in range(x - r, x + r + 1):
            for v in range(z - r, z + r + 1):
                for h in self.exclusion.get((u, v), ()):
                    if y - r <= h <= high + r and (x - u) ** 2 + (z - v) ** 2 <= r * r:
                        return False
        return True

    def fixture(self, x, y, z, kind, face="south", size="jumbo"):
        self.f.append((x, y, z, kind + "_" + size, face))

    def npc(self, x, y, z, yaw, kind="guest", end=None, period=6.0):
        self.n.append(((x, y, z), yaw, kind, end, period))

    def wet(self, x, z, xx, zz, kind="swimmer", period=7.0):
        self.npc(x, W + 1, z, 0, kind, (xx, W + 1, zz), period)

    def disc(self, x, y, z, r, b):
        self.s.disc(x, y, z, r, b)

    def drum(self, x, z, y1, y2, r, b):
        for u in range(-r, r + 1):
            v = floor(sqrt(r * r + 0.3 - u * u))
            self.s.box(x - u, y1, z - v, x - u, y2, z + v, b)

    def collar(self, x, y, z, r, b, thick=1):
        for u in range(-r, r + 1):
            a = round(sqrt(max(0, r * r - u * u)))
            d = max(0, r - thick)
            k = round(sqrt(max(0, d * d - u * u)))
            if abs(u) > d:
                self.s.box(x + u, y, z - a, x + u, y, z + a, b)
            else:
                for sign in (-1, 1):
                    if k < a:
                        self.s.box(x + u, y, z + sign * (k + 1), x + u, y, z + sign * a, b)

    def disk_wall(self, x, y, z, r, b, ax="x", hole=None):
        """A solid or pierced circle in an elevation, not in the floor."""
        for u in range(-r, r + 1):
            v = iround(sqrt(max(0, r * r - u * u)))
            p, q = (x, z + u) if ax == "x" else (x + u, z)
            if hole is None or abs(u) > hole:
                self.s.box(p, y - v, q, p, y + v, q, b)
            else:
                h = iround(sqrt(hole * hole - u * u))
                for sign in (-1, 1):
                    if h < v:
                        self.s.box(p, y + sign * (h + 1), q, p, y + sign * v, q, b)

    def column(self, x, z, y, h, body=PILLAR, trim=PATINA, r=0):
        s = self.s
        if h < y:
            return
        s.box(x - r, y, z - r, x + r, h, z + r, body)
        for k in (y, h):
            s.box(x - r, k, z - r, x + r, k, z + r, trim)
        if h >= y + 6:
            for k in (y + 1, h - 1):
                s.box(x - r, k, z - r, x + r, k, z + r, BRASS)

    def dome(self, x, y, z, r, cap=BLUE, top=SEA, spike=True):
        s = self.s
        self.disc(x, y - 2, z, r, BRASS)
        self.disc(x, y - 1, z, r + 1, Q)
        self.disc(x, y, z, r, cap)
        height = max(3, round(r * 0.87))
        for dy in range(1, height):
            span = max(1, iround(r * sqrt(1 - (dy / height) ** 2)))
            self.disc(x, y + dy, z, span, cap)
            # Thin radial ribs catch the high sun.
            for u, v in arc_points(x, z, span, 8 if r > 6 else 4):
                s.set(u, y + dy, v, top)
        self.disc(x, y + height, z, max(1, r // 4), BRASS)
        s.set(x, y + height + 1, z, GLOW)
        if spike:
            s.box(x, y + height + 2, z, x, y + height + max(3, r // 2), z, "lightning_rod[facing=up]")

    def arch(self, x, y, z, r, base, ax="x", stone=Q, metal=PATINA, depth=1, thick=2):
        """Double trim arcade. y is the spring line, the opening radius is r."""
        s = self.s

        def stripe(u, a, b, block):
            x1, z1 = (x, z + u) if ax == "x" else (x + u, z)
            x2, z2 = (x1 + depth - 1, z1) if ax == "x" else (x1, z1 + depth - 1)
            s.box(x1, a, z1, x2, b, z2, block)

        for u in range(-r - thick, r + thick + 1):
            inner = iround(sqrt(max(0, r * r - u * u))) + y
            outer = iround(sqrt(max(0, (r + thick) ** 2 - u * u))) + y
            low = base if abs(u) > r else inner + 1
            stripe(u, low, outer, stone)
            stripe(u, outer, outer, metal)
            if abs(u) > r:
                stripe(u, y, y + 1, metal)
                stripe(u, base, base, metal)
        stripe(0, y + r + 1, y + r + thick + 1, BRASS)
        stripe(0, y + r + 2, y + r + 2, LIGHT)

    def flag(self, x, y, z, h, color, side=1):
        s = self.s
        s.box(x, y, z, x, y + h, z, POST)
        s.set(x, y + h + 1, z, LIGHT)
        for a in range(1, 6):
            u = 1 if a > 3 else 0
            s.box(x + side * a, y + h - u, z, x + side * a, y + h - u - (5 - a) // 2, z, color)
        s.set(x + side * 2, y + h - 1, z, "white_wool")

    def trim(self, x, z, xx, zz, y, typ="brass"):
        """Handrail or a string of proper Waterparked pennants with its overhead bar."""
        s = self.s
        east = x != xx
        if typ == "brass":
            s.box(x, y, z, xx, y, zz, RAILX if east else RAILZ)
        else:
            s.box(x, y, z, xx, y, zz, POSTX if east else POSTZ)
            s.box(x, y - 1, z, xx, y - 1, zz, PENNANTX if east else PENNANTZ)

    def crown_tree(self, x, y, z, h=9, bend=0):
        s = self.s
        if not self.safe(x, y, z, y + h, 2):
            return
        rng = self.random
        sign = rng.choice([-1, 1])
        bx, bz = bend, sign * (h // 7)
        a = (x, y, z)
        for j in range(1, h + 1):
            b = (x + iround(bx * (j / h) ** 1.4), y + j, z + iround(bz * (j / h) ** 1.55))
            s.line(a, b, "stripped_jungle_wood" if j % 4 else "jungle_wood")
            a = b
        x, y, z = a
        for dx, dz in CARDINALS:
            s.set(
                x + dx,
                y,
                z + dz,
                rng.choice(("brown_terracotta", "orange_terracotta", "stripped_jungle_wood")),
            )
        s.ellipsoid((x, y + 1, z), (2, 1.6, 2), HEDGE)
        for n in range(10):
            rot = n * tau / 10 + sign * 0.13
            rad = 5 + (n % 3)
            last = (x, y + 1, z)
            for d in range(1, rad + 1):
                dx, dz = iround(d * cos(rot)), iround(d * sin(rot))
                rise = iround(1 + 2.7 * sin(pi * d / rad) - 2.0 * d / rad) + (1 if n % 3 == 1 else 0)
                if d == rad:
                    rise -= 1
                b = LEAF if n % 3 != 1 else HEDGE
                s.line(last, (x + dx, y + rise, z + dz), b)
                last = (x + dx, y + rise, z + dz)
                if d <= rad - 1:
                    s.set(x + dx, y + rise - 1, z + dz, b)
                    if 2 <= d <= 4:
                        s.set(
                            x + dx + iround(0.85 * sin(rot)), y + rise, z + dz + iround(-0.85 * cos(rot)), b
                        )

    def cypress(self, x, y, z, h=8):
        s = self.s
        s.box(x, y, z, x, y + h - 2, z, "spruce_wood")
        s.ellipsoid((x, y + 2 + h // 3, z), (1.65, h * 0.41, 1.65), CYPRESS)
        s.box(x, y + h - 2, z, x, y + h, z, CYPRESS)

    def bougain(self, x, y, z, r=2):
        s = self.s
        s.ellipsoid((x, y, z), (r, 1.6, r), SHRUB)
        for i, (u, v) in enumerate(arc_points(x, z, r, 7)):
            if i % 3:
                s.set(u, y + 1, v, "pink_wool" if i % 2 else "magenta_wool")
            if i % 2 == 0:
                s.box(u, y - 1, v, u, y - i // 2 - 1, v, SHRUB)

    def terrain(self):
        s = self.s
        s.biome(-12, -60, -100, L + 12, 90, 100, "warm_ocean")
        s.box(-12, W - 2, -100, L + 12, W - 2, 100, AQUA)
        s.box(-12, W - 1, -100, L + 12, W, 100, "water")
        # Large stripes follow underwater contours instead of speckling the basin.
        for x in range(-12, L + 13):
            for v in range(-80, 81, 8):
                z = iround(v + 2.8 * sin(x / 13 + v * 0.13))
                s.box(x, W - 2, z, x, W - 2, z + 2, AW + "cyan_pool_tiles")
                if (v // 8 + x) % 16 == 0:
                    s.set(x, W - 2, z + 3, LAMP)
        for x in range(-12, L + 13):
            for z in range(-100, 101):
                side = abs(z) - (72 + 4 * sin(x * 0.103) + 3 * cos((x + z) * 0.149))
                head = max(18 - x, x - 314) + cos(z * 0.135) * 5
                q = max(head, side)
                if q < 0:
                    continue
                ridge = 0.65 + 0.16 * cos(0.075 * x - 0.082 * z) + 0.16 * sin(0.21 * z + 0.093 * x)
                h = iround(W + 1 + max(0, q - 2) * ridge * 2.1 + min(q, 7) * 0.38)
                h = min(51, h)
                self.ground[x, z] = h
                mat = SAND if h < -7 else ("calcite" if (x // 12 + z // 6) % 5 == 0 else IVORY)
                s.box(x, W - 1, z, x, h - 1, z, mat)
                if h > -6:
                    y = -6 + iround(sin(z * 0.22 + x * 0.19))
                    s.set(x, min(h - 1, y), z, "sandstone")
                s.set(
                    x,
                    h,
                    z,
                    "smooth_sandstone"
                    if h < -8
                    else ("moss_block" if sin(x * 0.3 - z * 0.09) > 0.1 else "grass_block"),
                )
        # Keep all water lines within the world skin, including the corners of the scene.
        for a, b in [
            ((-12, W - 2, -100), (L + 12, W + 2, -100)),
            ((-12, W - 2, 100), (L + 12, W + 2, 100)),
            ((-12, W - 2, -100), (-12, W + 2, 100)),
            ((L + 12, W - 2, -100), (L + 12, W + 2, 100)),
        ]:
            s.box(*a, *b, SAND)

    def villa(self, x, z, sign, w, d, stories, hue):
        s = self.s
        y = self.ground.get((x, z), W + 1) + 1
        a, b = x - w, x + w
        near, far = z - sign * d, z + sign * d
        face = near - sign
        roof = y + stories * 5
        s.box(a - 1, W, near, b + 1, y, far, IVORY)
        s.box(a, y, near, b, roof, far, CLOUD)
        s.box(a - 1, y, near, b + 1, y, face, Q)
        s.box(a - 1, y + 1, face, b + 1, roof + 3, face, "air")
        for j in range(stories):
            k = y + 5 * j
            s.box(a, k, face, b, k, face, IVORY)
            for u in range(a + 2, b, 4):
                s.box(u, k + 1, near, u, k + 3, near, "blue_stained_glass" if j else "warped_planks")
                for t in (-1, 1):
                    s.box(u + t, k + 2, face, u + t, k + 3, face, hue)
                s.set(u, k + 4, face, "smooth_quartz_slab")
                s.set(u, k + 1, face, SHRUB if j % 2 else GLOW)
            if j:
                self.trim(a, face - sign, b, face - sign, k + 1)
                s.box(a, k, face - sign, b, k, face - sign, Q)
        # Arcaded hotel foundations carry the roofline across steep ground.
        ground = max(W, self.ground.get((x, face), W) + 1)
        for k in range(y - 5, ground, -5):
            s.box(a - 1, k, face, b + 1, k, face, Q)
            for u in range(a + 1, b, 4):
                s.box(u, k + 1, near, u + 1, k + 3, near, "cyan_stained_glass")
                s.box(u, k + 1, near + sign, u + 1, k + 3, near + sign, BLUE)
                s.box(u - 1, k + 1, face, u - 1, k + 4, face, PILLAR)
                s.set(u, k + 4, face, BRASS)
            s.box(a - 1, k + 4, face, b + 1, k + 4, face, IVORY)
        s.box(a - 1, roof, near - sign, b + 1, roof, far + sign, IVORY)
        s.box(a, roof + 1, near, b, roof + 1, far, Q)
        s.box(a + 1, roof + 1, near + sign, b - 1, roof + 1, far - sign, hue)
        if stories > 1 and self.random.random() < 0.38:
            self.dome(x, roof + 3, z, min(w, d), BLUE, SEA)
        else:
            s.box(b - 2, roof + 1, z, b - 1, roof + 3, z + 1, SAND)
            s.set(b - 1, roof + 4, z, LIGHT)
            self.bougain(a + 1, roof + 1, near, 2)

    def villages(self):
        rng = self.random
        for sign in (-1, 1):
            for row in (83, 94):
                x = rng.randint(18, 29)
                while x <= 320:
                    w = rng.randint(4, 7)
                    d = rng.randint(3, 4)
                    z = sign * (row + rng.randint(-1, 1))
                    if row < 90 and any(abs(x - a) < 13 for a in [26, 93, 170, 223, 285]):
                        if abs(x - 93) > 12 or sign == 1:
                            self.cypress(x, self.ground.get((x, z), 0), z, rng.randint(8, 14))
                    elif rng.random() < 0.88:
                        self.villa(
                            x,
                            z,
                            sign,
                            w,
                            d,
                            rng.choice((1, 2, 2, 3)),
                            rng.choice((BLUE, SEA, "warped_planks", PATINA, "cyan_terracotta")),
                        )
                    x += rng.randint(2 * w + 4, 2 * w + 11)
            for i in range(48):
                x = rng.randint(14, 325)
                z = sign * rng.randint(71, 79)
                y = self.ground.get((x, z))
                if y is None:
                    continue
                if i % 4 == 0 and abs(z) < 75:
                    self.crown_tree(x, y + 1, z, 9, rng.randint(-2, 2))
                else:
                    self.cypress(x, y + 1, z, rng.randint(5, 12))

    def prop(self, points, color, closed=True, style="iron", r=1.3):
        self.s.rail(points, color, closed=closed, r=r, ride=False)
        self.reserve(points)
        self.props.append((points, color, style))

    def channels(self):
        s = self.s
        _route(s)
        # Three lanes leave one deck in parallel and sweep over the pilot.
        for delta, color in ((-5, RED), (0, SUN), (5, CORAL)):
            pts = [
                (93, 23, -65),
                (93, 22, -56),
                (89, 17, -49),
                (82, 10, -43),
                (77, 6, -35),
                (74, 4, -27),
                (73, 0, -20),
                (69, -5, -13),
                (65, -8, -6),
            ]
            self.prop([(x + delta, y, z) for x, y, z in pts], color, style="group", r=1.4)
        self.prop(
            [
                (62, 28, 52),
                (66, 28, 60),
                (78, 25, 64),
                (88, 22, 58),
                (92, 20, 45),
                (86, 17, 34),
                (74, 15, 30),
                (63, 12, 38),
                (61, 9, 49),
                (63, 6, 60),
                (78, 4, 62),
                (87, 1, 53),
                (88, -2, 42),
                (83, -4, 33),
                (73, -6, 26),
                (63, -8, 22),
            ],
            "pink_concrete",
            r=1.55,
        )
        self.prop(
            [
                (62, 21, 43),
                (53, 20, 44),
                (44, 16, 51),
                (36, 9, 51),
                (32, 3, 44),
                (35, -2, 35),
                (45, -6, 29),
                (54, -8, 28),
            ],
            SEA,
            False,
        )
        for x, b in ((152, SEA), (159, RED)):
            self.prop(
                [
                    (x, 25, -64),
                    (x, 24, -54),
                    (x + 1, 18, -45),
                    (x + 1, 8, -37),
                    (x - 2, 0, -29),
                    (x - 4, -4, -19),
                    (x - 3, -8, -8),
                ],
                b,
                False,
            )
        # Two of the octopus's arms are enclosed slides.
        self.prop(
            [
                (225, 3, -5),
                (219, 3, -11),
                (218, 5, -19),
                (224, 4, -24),
                (234, 0, -21),
                (238, -6, -14),
                (236, -6, -8),
            ],
            CORAL,
            style="tentacle",
        )
        self.prop(
            [(235, 3, 6), (238, 1, 13), (233, -3, 19), (224, -6, 17), (219, -8, 12)], RED, style="tentacle"
        )
        # Keep the glass summit clear. The rider sees the two falls through the floor.
        for off, col in ((0, "lime_concrete"), (-6, "orange_concrete")):
            pts = [
                (205, 32, -62),
                (213, 32, -62),
                (224, 28, -57),
                (233, 21, -48),
                (237, 12, -38),
                (243, 3, -32),
                (254, -5, -31),
                (261, -8, -37),
            ]
            self.prop([(x, y, z + off) for x, y, z in pts], col, closed=(off == 0), r=1.45)
        self.prop(
            [
                (270, 28, 62),
                (278, 27, 59),
                (288, 24, 52),
                (290, 21, 41),
                (286, 19, 33),
                (275, 16, 32),
                (267, 12, 40),
                (269, 7, 50),
                (276, 2, 54),
                (286, -3, 50),
                (295, -8, 39),
            ],
            SUN,
        )

    def gate(self):
        s = self.s
        dark = "polished_blackstone_bricks"
        # The first nineteen metres are deliberately lightless. The smaller
        # aperture widens just at the end of the closed flume.
        s.box(-6, -1, -9, 20, 17, 9, dark)
        s.box(-4, 6, -2, 19, 15, 2, "air")
        s.box(18, 0, -16, 29, 23, 15, MARINE)
        s.box(18, 2, -7, 30, 15, 6, "air")
        s.box(18, 1, -7, 29, 1, 6, "polished_deepslate")
        s.box(18, 16, -7, 29, 16, 6, IRON)
        for z in (-8, 7):
            s.box(19, 2, z, 29, 15, z, dark)
            for x in (20, 23, 25, 28):
                self.column(x, z, 2, 15, IRON, COPPER)
                s.box(x, 7, z, x, 10, z, GEAR)
                s.set(x, 8, z, GLOW)
        for x in (21, 24, 28):
            s.box(x, 16, -7, x, 16, 6, COPPER)
            for z in (-7, 6):
                d = 1 if z < 0 else -1
                for t in range(3):
                    s.box(x, 13 + t, z + d * t, x, 15, z + d * t, BRASS)
                    s.box(x, 2, z + d * t, x, 4 - t, z + d * t, PATINA)
                s.set(x, 14, z + d, LIGHT)
        # The side pockets receive both full leaves. The sun and the two
        # crests move with them; the black lintel and brass jambs stay put.
        s.box(26, 2, -15, 26, 15, 14, "air")
        s.gate((26, 2, -7), (26, 15, 6), TIN)
        for row, pattern in enumerate(
            (
                "BBBBBBBBBBBBBB",
                "BLcctcggctccLB",
                "BctgbtlltbgtcB",
                "BcttggggggttcB",
                "BtggoossooggtB",
                "BttgoSSSSogttB",
                "BgggsSSSSsgggB",
                "BttwwgSSgwwttB",
                "BtwwawwwwawwtB",
                "BwatbbwwbbtawB",
                "BbbwwbbbbwwbbB",
                "BwwaaWWWWaawwB",
                "BLccccttccccLB",
                "BBBBBBBBBBBBBB",
            )
        ):
            assert len(pattern) == 14, pattern
            palette = {
                "B": BRASS,
                "L": GLOW,
                "c": PATINA,
                "t": TIN,
                "g": GOLD,
                "l": GLOW,
                "b": BLUE,
                "s": SUN,
                "o": CORAL,
                "S": GLOW,
                "w": Q,
                "a": SEA,
                "W": LAMP,
            }
            for i, p in enumerate(pattern):
                s.set(26, 15 - row, i - 7, palette[p])
        for z in (-8, 7):
            self.column(25, z, 1, 16, GEAR, GOLD)
            for y in (4, 12):
                s.set(25, y, z, LIGHT)
        # Exterior: twin glazed minarets allow a backward glance from the racers.
        for zz in (-20, 20):
            self.drum(21, zz, W - 1, 19, 6, CLOUD)
            for y in (1, 10, 17):
                self.disc(21, y, zz, 7, FOAM)
            self.dome(21, 20, zz, 7)

    def shade(self, x, y, z, r, c):
        s = self.s
        s.box(x, y, z, x, y + r + 1, z, POST)
        for dx in range(-r, r + 1):
            for dz in range(-r, r + 1):
                if hypot(dx, dz) > r + 0.35:
                    continue
                color = c if ((abs(dx) > abs(dz)) != (dx * dz < 0)) else "white_wool"
                s.set(x + dx, y + r + 1 - max(abs(dx), abs(dz)) // 2, z + dz, color)
        s.set(x, y + r + 2, z, LIGHT)

    def salon(self, x, y, z, sign, color):
        s = self.s
        for a in (-3, 3):
            for b in (-2, 2):
                self.column(x + a, z + b, y + 1, y + 5, BEAM, BRASS)
        for a in range(-4, 5):
            for b in range(-3, 4):
                s.set(x + a, y + 6 - abs(b) // 2, z + b, color if (a // 2) % 2 else "white_wool")
        self.trim(x - 3, z - sign * 2, x + 3, z - sign * 2, y + 4, "bunting")
        s.box(x - 2, y + 1, z + sign, x + 2, y + 1, z + sign, "warped_planks")
        s.set(x, y + 2, z + sign, AW + "brass_cafe_table[axis=x]")
        s.set(x + 2, y + 2, z + sign, LIGHT)

    def seat(self, x, y, z, face, color="cyan", style="reclined"):
        self.s.set(x, y, z, AW + color + "_sun_lounger[facing=" + face + ",backrest=" + style + "]")

    def parade(self):
        s = self.s
        # An elevated pool over the lower bay, with the island behind it
        # still visible between the pennons from the stationary camera.
        s.box(28, W, -19, 49, -3, 19, IVORY)
        s.box(28, -3, -19, 49, -3, 19, FOAM)
        s.box(28, -2, -19, 49, -1, 19, Q)
        s.box(28, 0, -19, 49, 0, 19, POOL)
        s.box(28, 0, -6, 49, 0, 6, "water")
        s.box(28, 0, -6, 28, 0, 6, Q)
        s.box(49, 0, -6, 49, 0, 6, Q)
        s.box(29, -1, -6, 48, -1, 6, AQUA)
        for side in (-1, 1):
            z = side * 7
            s.box(28, 0, z, 49, 0, z, FOAM)
            self.trim(30, 19 * side, 48, 19 * side, 1)
            self.salon(41, 0, 15 * side, side, "red_wool" if side > 0 else "orange_wool")
            self.flag(33, 1, 9 * side, 13, RED if side > 0 else CORAL)
            for x in (35, 46):
                self.fixture(x, 1, 5 * side, "fountain_nozzle", "north" if side > 0 else "south", "large")
                self.disc(x, 0, 5 * side, 2, BRASS)
            for x, h in ((33, 10), (47, 12)):
                self.disc(x, 1, 13 * side, 2, PATINA)
                self.disc(x, 2, 13 * side, 2, SHRUB)
                self.crown_tree(x, 3, 13 * side, h, 1 if side > 0 else -1)
            for x in (36, 37, 45):
                self.seat(
                    x, 1, 10 * side, "north" if side > 0 else "south", "red" if side > 0 else "yellow"
                )
            self.npc(35, 1, 8 * side, -90, "guest", (45, 1, 8 * side), 6.8)
            self.npc(39, 1, 11 * side, 0 if side < 0 else 180)
            self.npc(43, 1, 14 * side, 120 * side)
            self.npc(48, 1, 8 * side, 90, "lifeguard" if side > 0 else "guest")
            for x in (31, 40, 48):
                s.set(x, -1, side * 4, LAMP)
                s.set(x, 1, side * 18, LIGHT)
        # Off-axis cabanas make the terrace asymmetric once the pilot has turned.
        for i in range(10):
            s.box(49 + i, -11, 7, 49 + i, -i, 18, IVORY)
            s.box(49 + i, -i, 7, 49 + i, -i, 18, POOL)
            s.set(49 + i, -i, 8, AW + "cyan_pool_tiles")
            s.set(49 + i, -i, 17, AW + "cyan_pool_tiles")
        self.wet(52, 0, 52, 6, "swimmer")
        self.wet(55, 22, 44, 21, "boat", 9)
        self.wet(49, -26, 56, -29, "dolphin", 4.2)
        self.wet(64, 5, 69, 10)

    def sluice(self, x, y, z, top, w, face="west"):
        """A visible water chamber behind glass. Nothing can spread on chunk load."""
        s = self.s
        a, b = {"west": (-1, 0), "north": (0, -1), "south": (0, 1), "east": (1, 0)}[face]
        for t in range(-w - 1, w + 2):
            u, v = x + b * t, z + a * t
            s.box(u - a, y - 1, v - b, u - a, top, v - b, BLUE if abs(t) % 3 else SEA)
            if abs(t) > w:
                self.column(u, v, y - 1, top + 1, Q, BRASS)
                self.column(u + a, v + b, y - 1, top + 1, FOAM, PATINA)
            else:
                s.set(u, y - 1, v, MARINE)
                s.box(u, y, v, u, top, v, "water")
                s.box(u + a, y, v + b, u + a, top, v + b, SKY if t % 3 else "cyan_stained_glass")
                s.set(u - a, y, v - b, LAMP)
                if abs(t) % 2:
                    s.set(u - a, top - 1, v - b, LAMP)
                s.set(u, top + 1, v, FOAM)

    def palace(self):
        s = self.s
        x, z = 89, 0
        # White steps and a broad indigo skirting frame the warm centre.
        self.drum(x, z, W - 1, -10, 19, IVORY)
        self.disc(x, -10, z, 19, POOL)
        self.collar(x, -10, z, 18, BLUE)
        for i in range(3):
            y = -9 + i * 3
            r = 16 - i * 2
            self.drum(x, z, y, y + 2, r, CLOUD)
            self.collar(x, y, z, r, FOAM)
            self.collar(x, y + 2, z, r + 1, Q)
            for a, b in arc_points(x, z, r, 16, pi / 16):
                s.set(a, y + 1, b, LIGHT)
        self.drum(x, z, 0, 2, 11, IVORY)
        self.disc(x, 3, z, 13, Q)
        self.collar(x, 3, z, 13, BRASS)
        self.drum(x, z, 4, 11, 6, "warped_planks")
        for i, (u, v) in enumerate(arc_points(x, z, 10, 16)):
            self.column(u, v, 4, 12, PILLAR, BRASS)
            for y in (4, 11):
                self.disc(u, y, v, 1, Q)
            if i % 2:
                s.set(u, 10, v, LIGHT)
        for y, b, r in ((12, BRASS, 11), (13, Q, 12), (14, POOL, 10), (15, LAGOON, 9)):
            self.disc(x, y, z, r, b)
        self.drum(x, z, 16, 23, 8, CLOUD)
        # The four gold sun dials can be read from the rear arcade too.
        for a, b in CARDINALS:
            ax = "x" if a else "z"
            self.disk_wall(x + 8 * a, 19, z + 8 * b, 5, MARINE, ax)
            self.disk_wall(x + 9 * a, 19, z + 9 * b, 4, BRASS, ax)
            self.disk_wall(x + 9 * a, 19, z + 9 * b, 3, LAGOON, ax)
            for m, n in ((0, 2), (0, -2), (2, 0), (-2, 0)):
                s.set(x + 9 * a + b * m, 19 + n, z + 9 * b + a * m, LAMP)
            for m, n in ((-1, 1), (-2, 2), (1, 1), (0, 0)):
                s.set(x + 10 * a + b * m, 19 + n, z + 10 * b + a * m, GOLD)
            for sign in (-1, 1):
                self.column(x + 6 * a + sign * b * 6, z + 6 * b + sign * a * 6, 15, 23, PILLAR, PATINA)
        self.dome(x, 25, z, 10, BLUE, "light_blue_concrete")
        for i, (u, v) in enumerate(arc_points(x, z, 10, 12)):
            s.set(u, 24, v, LIGHT if i % 2 else BRASS)
        self.drum(x, z, 34, 36, 2, GLOW)
        self.disc(x, 37, z, 3, PATINA)
        self.disc(x, 38, z, 2, BRASS)
        s.box(x, 39, z, x, 44, z, "lightning_rod[facing=up]")
        s.set(x, 45, z, GLOW)
        for side in (-1, 1):
            zz = side * 14
            self.drum(85, zz, W - 1, 0, 5, IVORY)
            self.disc(85, 0, zz, 6, FOAM)
            for a, b in arc_points(85, zz, 4, 8):
                self.column(a, b, 1, 10, Q, BRASS)
            self.dome(85, 12, zz, 5, SEA, BLUE)
            self.fixture(85, 1, zz, "fountain_nozzle", "north" if side < 0 else "south")
            self.disc(79, -4, side * 9, 3, POOL)
            self.drum(79, side * 9, W, -5, 2, Q)
            self.fixture(79, -3, side * 9, "pulse_geyser", "west", "large")
            self.crown_tree(96, -9, side * 16, 11, 1)
            self.cypress(78, -9, side * 13, 9)
            self.bougain(80, 1, side * 10, 2)
            self.npc(83, 1, zz + side * 2, 90, "guest")
            self.npc(99, -9, side * 14, 180 if side > 0 else 0)
        self.sluice(74, -10, 0, 1, 4)
        s.box(72, 2, -5, 79, 2, 5, Q)
        self.arch(75, 2, 0, 4, -8, "x", Q, PATINA, 2)
        self.fixture(73, 3, 0, "flume_spillway", "west")
        self.fixture(71, -9, 0, "splash_wheel", "west")
        self.npc(80, 4, 2, 90, "lifeguard")
        self.wet(71, 17, 62, 15, "boat", 6)
        self.wet(68, -2, 68, 6, "dolphin", 4)

    def scaffold(self, x, y, z, rx, rz, c, orient="z"):
        """Elevated launch deck, with truss landings and a counterweighted lift."""
        s = self.s
        # A braced double frame; reserve the deck middle for stairs and paths.
        for a in (-1, 1):
            for b in (-1, 1):
                # Keep the outside lanes clear of the two launch towers.
                narrow = (x == 62 and a < 0) or (x == 270 and b < 0)
                self.column(x + a * (rx - 1), z + b * (rz - 1), W - 1, y,
                            Q if b == 1 else IVORY, COPPER, 0 if narrow else 1)
        k = W + 4
        while k <= y - 5:
            for a in (-1, 1):
                u = x + a * (rx - 1)
                s.box(u, k, z - rz + 1, u, k, z + rz - 1, GEAR)
                s.line((u, k, z - a * (rz - 1)), (u, k + 6, z + a * (rz - 1)), c)
            if (x, k) != (62, 8):
                s.box(x - rx + 1, k, z - rz + 1, x + rx - 1, k, z - rz + 1, BEAM)
                s.box(x - rx + 1, k, z + rz - 1, x + rx - 1, k, z + rz - 1, BEAM)
            k += 8
        for dy, b in ((-2, MARINE), (-1, GEAR), (0, Q)):
            s.box(x - rx, y + dy, z - rz, x + rx, y + dy, z + rz, b)
        if orient == "z":
            a, b = x + rx - 1, z
            self.trim(x - rx, z - rz, x + rx, z - rz, y + 1)
        else:
            a, b = x, z + rz - 1
            self.trim(x - rx, z - rz, x - rx, z + rz, y + 1)
        s.box(a - 1, W, b - 1, a + 1, y - 2, b + 1, PATINA)
        s.box(a, W, b - 1, a, y - 2, b - 1, SKY)
        for k in range(W + 2, y - 4, 5):
            s.set(a, k, b - 1, LIGHT)
        for dx in (-rx + 1, rx - 1):
            for dz in (-rz + 1, rz - 1):
                offset = 1 if (x, dx, dz) == (62, 4, 4) else 0
                self.column(x + dx + offset, z + dz, y + 1, y + 8, PILLAR, BRASS)
        for dx in range(-rx - 1, rx + 2):
            for dz in range(-rz - 1, rz + 2):
                rise = max(0, min(rx - abs(dx), rz - abs(dz)) // 2)
                color = c if ((dx if orient == "z" else dz) // 2) % 2 else "white_wool"
                s.set(x + dx, y + 9 + rise, z + dz, color)
        for sign in (-1, 1):
            self.flag(x + sign * (rx - 1), y + 9, z - rz + 2, 5, c)
        self.trim(x - rx + 2, z - rz, x + rx - 2, z - rz, y + 8, "string")

    def regatta(self):
        s = self.s
        # A low swimming club fills the first bend inside the racing lanes.
        s.box(49, W - 1, -61, 73, -9, -45, IVORY)
        s.box(49, -9, -61, 73, -9, -45, FOAM)
        s.box(50, -8, -60, 72, -8, -46, DECK)
        self.salon(56, -8, -54, -1, "yellow_wool")
        self.crown_tree(51, -7, -48, 12, -1)
        self.crown_tree(70, -7, -55, 14, 2)
        self.shade(62, -7, -50, 3, "red_wool")
        for x in (54, 56, 59):
            self.seat(x, -7, -48, "south", "red")
        self.column(66, -48, -7, -2, POOL, BRASS, 1)
        self.fixture(66, -1, -48, "diving_platform", "south")
        self.fixture(60, -8, -45, "index_sprinkler", "south", "medium")
        self.fixture(69, -8, -45, "fountain_nozzle", "south", "medium")
        self.npc(66, 0, -48, 0, "diver")
        self.npc(62, -7, -57, -90, "lifeguard", (68, -7, -57), 6)
        self.wet(58, -40, 66, -38, "boat")
        self.scaffold(93, 20, -67, 10, 5, RED)
        self.scaffold(62, 25, 52, 5, 5, "cyan_wool")
        # The second lane leaves a distinct balcony below the spiral's main deck.
        s.box(57, 17, 42, 67, 18, 49, Q)
        s.box(57, 17, 42, 67, 17, 42, FOAM)
        self.column(66, 43, W, 17, Q, GEAR)
        self.column(58, 43, W, 17, Q, GEAR)
        # The northern shore rises in terraces to the race pavilion.
        s.box(78, W - 1, -75, 107, -9, -55, IVORY)
        s.box(78, -9, -75, 107, -9, -55, POOL)
        for i in range(5):
            s.box(79, -9, -55 + i, 107, -9 - i // 2, -55 + i, IVORY)
        for x in (81, 98, 105):
            self.crown_tree(x, -8, -59, 10, -1)
        for x in (86, 93, 101):
            self.fixture(x, -8, -54, "index_sprinkler", "south", "large")
        for u in (82, 104):
            self.fixture(u, 20, -61, "bridge_spout", "south", "medium")
        # Lifeguard tower on the inside of the bend, with a low overwater boardwalk.
        s.box(97, W - 1, -47, 115, -10, -39, COPPER)
        s.box(97, -10, -47, 115, -10, -39, DECK)
        for x in (98, 101, 104, 107, 110, 114):
            for z in (-47, -39):
                s.set(x, -9, z, LIGHT)
                s.set(x, -10, z, PATINA)
        self.shade(102, -9, -44, 3, "yellow_wool")
        self.seat(100, -9, -42, "south", "cyan")
        self.seat(106, -9, -42, "south", "red")
        self.seat(108, -9, -42, "south", "yellow")
        self.column(112, -42, -9, -4, Q, BRASS, 1)
        self.fixture(112, -3, -42, "diving_platform", "south")
        self.fixture(109, -9, -39, "bridge_spout", "south", "medium")
        s.set(99, -9, -40, AW + "brass_lifeguard_chair[facing=south]")
        self.npc(103, -9, -40, -90, "guest", (108, -9, -40), 5.1)
        self.npc(112, -2, -42, 0, "diver")
        self.npc(114, -9, -45, 20, "lifeguard")
        self.npc(90, 21, -70, 0, "guest", (96, 21, -70), 6)
        self.npc(100, 21, -66, 0, "lifeguard")
        self.npc(83, -8, -58, -90, "guest", (96, -8, -58), 7.2)
        self.wet(90, -29, 95, -26)
        self.wet(103, -34, 110, -32, "dolphin", 5)
        self.wet(87, -40, 96, -35, "boat")
        self.wet(48, 37, 53, 42, "swimmer")
        self.wet(65, 29, 72, 33, "boat")

    def wheel(self, x, y, z, r):
        s = self.s
        # Open spokes, two bearing rims and hammered copper paddles.
        for u in (z - 1, z + 1):
            self.disk_wall(x, y, u, r, BEAM, "z", r - 2)
            for m in range(12):
                a = tau * m / 12
                s.line(
                    (x, y, u), (x + cos(a) * (r - 1), y + sin(a) * (r - 1), u), BRASS if m % 2 else IVORY
                )
            self.disk_wall(x, y, u, 3, IRON, "z")
            self.disk_wall(x, y, u, 2, BRASS, "z")
            s.set(x, y, u, LAMP)
        for m in range(20):
            a = tau * m / 20
            p = iround(x + r * cos(a))
            q = iround(y + r * sin(a))
            s.box(p, q, z - 2, p, q, z + 2, COPPER)
            s.set(p, q, z - 2, GEAR)
            s.set(p, q, z + 2, GEAR)
        s.box(x, y, z - 3, x, y, z + 3, IRON)
        self.disk_wall(x, y, z - 3, 1, BRASS, "z")

    def aqueduct(self):
        s = self.s
        # A second reveal: the audience looks through the arcade into the port.
        self.arch(107, 6, 14, 8, W - 1, "z", Q, PATINA, 4)
        self.arch(107, 6, 13, 8, W - 1, "z", IVORY, BRASS, 1)
        s.box(96, 16, 12, 118, 17, 18, Q)
        s.box(96, 17, 12, 118, 17, 12, FOAM)
        s.box(96, 17, 18, 118, 17, 18, FOAM)
        for z in (12, 18):
            self.trim(96, z, 118, z, 18)
            for u in (96, 103, 111, 118):
                s.set(u, 18, z, LIGHT)
        for x in (98, 116):
            self.fixture(x, 14, 11, "flume_spillway", "north")
            s.box(x - 1, 13, 10, x + 1, 13, 14, FOAM)
            self.column(x, 12, -10, 12, Q, BRASS)
        self.fixture(107, 15, 14, "flume_spillway", "north")
        self.bougain(115, 19, 12, 2)
        self.npc(101, 18, 14, -90, "guest", (111, 18, 14), 6.8)
        self.npc(108, 18, 16, 180)
        # Mill wall, ledges, frosted doors and narrow clerestory.
        s.box(119, -12, 20, 138, 17, 25, IVORY)
        for x in range(121, 138, 4):
            s.box(x, -7, 20, x + 1, 14, 20, "cyan_stained_glass")
            s.box(x, -7, 21, x + 1, 14, 21, LAMP)
            self.column(x - 1, 19, -9, 18, Q, BRASS)
        for y in (-6, 3, 13):
            s.box(119, y, 19, 138, y, 26, DECK)
        s.box(117, 18, 19, 140, 19, 26, FOAM)
        self.wheel(128, 5, 15, 10)
        self.fixture(128, 4, 10, "splash_wheel", "north")
        self.fixture(133, 19, 16, "flume_spillway", "north")
        self.fixture(122, 19, 16, "tipping_bucket", "north")
        s.box(120, 18, 15, 135, 18, 20, COPPER)
        s.box(126, -11, 10, 130, 3, 12, MACHINE)
        for x in (119, 137):
            self.crown_tree(x, 20, 23, 8, 1)
        s.box(115, -10, 4, 135, -10, 11, DECK)
        self.npc(119, -9, 7, -90, "guest", (124, -9, 7), 4)
        self.npc(133, -9, 9, 90, "lifeguard")
        self.wet(119, -4, 122, -11, "boat")
        self.wet(115, -17, 124, -22, "swimmer")

    def galleon(self):
        s = self.s
        # A tea clipper turned into a splash playground. Rose pennants on
        # the high masts carry the reveal across the far side of the bend.
        x, z = 127, 62
        for i in range(-16, 18):
            radius = max(1, iround(6 * (1 - (abs(i) / 18) ** 2.4)))
            lift = max(0, (abs(i) - 9) // 3)
            for k in range(8 + lift):
                width = max(0, radius - max(0, 4 - k) // 2)
                mat = BEAM if k < 3 or k == 6 else (PATINA if k == 3 else DECK)
                s.box(x + i, W - 1 + k, z - width, x + i, W - 1 + k, z + width, mat)
            for sign in (-1, 1):
                s.set(x + i, -8, z + radius * sign, GLOW if i % 4 == 0 else "red_wool")
                s.set(x + i, -6 + lift, z + radius * sign, BRASS)
                if abs(i) > 9:
                    s.set(x + i, -5 + lift, z + radius * sign, RAILX)
        for dx, h, flag in ((-8, 17, "yellow_wool"), (5, 25, "red_wool")):
            mx = x + dx
            s.box(mx, -6, z, mx, h + 1, z, BEAM)
            self.flag(mx, h, z, 3, flag)
            self.disc(mx, h - 3, z, 2, COPPER)
            # Billow the canvas in two directions around the yards.
            for lo, hi, width in ((-1, h - 12, 6), (h - 10, h - 5, 5)):
                s.box(mx - width - 1, hi + 1, z, mx + width + 1, hi + 1, z, BEAM)
                for k in range(lo, hi + 1):
                    t = (k - lo) / (hi - lo)
                    d = iround(width - 1 + sin(t * pi))
                    for a in range(-d, d + 1):
                        b = 1 + iround(1.7 * (1 - (a / d) ** 2) + sin(t * pi))
                        c = flag if k in (hi, lo) or abs(a) == d else "white_wool"
                        if dx == 5 and lo < 0:
                            if abs(a) + abs(k - 6) <= 3:
                                c = "yellow_wool"
                            if abs(a) + abs(k - 6) == 4:
                                c = "orange_wool"
                        s.set(mx + a, k, z - b, c)
            for u in (-7, 7):
                s.line((mx, h - 4, z), (mx + u, -5, z + 3), OAK)
        s.line((140, -5, 62), (152, 0, 62), BEAM)
        for i in range(8):
            s.box(139 + i, -1, 61, 139 + i, 12 - 2 * i, 61, "white_wool")
        s.line((138, 14, 62), (150, 0, 62), OAK)
        self.fixture(132, 23, 62, "tipping_bucket", "north")
        for u in (116, 124, 130, 137):
            self.fixture(u, -5, 58, "water_cannon", "north", "medium")
            s.set(u, -6, 58, BRASS)
        self.trim(116, 65, 137, 65, 3, "string")
        self.npc(121, -5, 59, 180)
        self.npc(128, -5, 65, 180, "guest", (132, -5, 65), 5)
        self.npc(136, -5, 61, 110, "lifeguard")
        self.wet(117, 52, 129, 52, "boat", 7)
        self.wet(134, 54, 142, 55, "dolphin", 4)
        self.wet(111, 51, 108, 61)
        self.wet(100, 56, 100, 43, "boat", 8)
        # Sheltered quay at the far end of the ship.
        s.box(153, W - 1, 43, 174, -9, 68, IVORY)
        s.box(153, -9, 43, 174, -9, 68, DECK)
        s.box(154, -8, 44, 173, -8, 67, POOL)
        s.box(150, -9, 51, 154, -9, 65, DECK)
        self.salon(161, -8, 61, 1, "cyan_wool")
        self.crown_tree(155, -7, 46, 12)
        self.crown_tree(170, -7, 61, 15, 1)
        self.crown_tree(168, -7, 45, 9, -1)
        self.shade(163, -7, 49, 4, "red_wool")
        for u in (157, 159, 165, 167):
            self.seat(u, -7, 47, "north", "cyan" if u < 164 else "yellow")
        self.npc(156, -7, 54, -90, "guest", (170, -7, 54), 9)
        self.npc(165, -7, 58, 120)

    def surf(self):
        s = self.s
        self.scaffold(155, 22, -66, 8, 5, "light_blue_wool")
        # Raised beach. The tiers keep heads and swimmers visible above the
        # edge of the player's half pipe, even along the low skimming run.
        s.box(172, W - 1, 4, 198, -10, 32, IVORY)
        s.box(175, -9, 6, 197, -9, 30, SAND)
        s.box(177, -8, 9, 197, -8, 29, IVORY)
        s.box(180, -7, 10, 195, -7, 28, DECK)
        for i in range(4):
            u = 180 + 4 * i
            self.seat(u, -9, 5, "north", ("red", "cyan", "yellow", "cyan")[i])
            self.seat(u + 1, -9, 5, "north", ("red", "cyan", "yellow", "cyan")[i], style="flat")
            self.npc(u, -6, 11, 170, "guest" if i != 1 else "lifeguard")
        for u in (181, 189):
            self.shade(u, -7, 14, 3, "orange_wool" if u < 185 else "cyan_wool")
        for u, v in ((176, 14), (196, 9), (178, 27), (195, 26)):
            self.crown_tree(u, -8, v, 11 + u % 3, -1)
        self.salon(187, -7, 24, 1, "yellow_wool")
        self.npc(180, -6, 19, -90, "guest", (192, -6, 19), 8)
        self.npc(183, -6, 22, -60)
        self.wet(201, 12, 200, 24, "boat")
        self.wet(183, 0, 191, 1)
        # Racing hoops and jets face across the flume, sequenced warm to cool.
        for i, (cx, cz, c) in enumerate(((155, 23, CORAL), (162, 12, SUN), (169, 0, LAGOON))):
            self.arch(cx, -8, cz, 6, W - 1, "z", Q, c)
            self.arch(cx, -8, cz - 1, 6, W - 1, "z", c, BRASS)
            for side in (-1, 1):
                s.set(cx + side * 5, -3, cz + 1, LIGHT)
                s.set(cx + side * 4, -2, cz + 1, GEAR)
                self.fixture(
                    cx + side * 6, W + 1, cz + 2, "bridge_spout", "west" if side > 0 else "east", "large"
                )
                self.disc(cx + side * 6, W, cz + 2, 2, Q)
        self.fixture(144, W + 1, 22, "wave_maker", "east")
        self.fixture(147, W + 1, 14, "wave_maker", "east")
        self.fixture(174, W + 1, 9, "wave_maker", "west")
        self.wet(146, 32, 152, 31, "dolphin", 3.7)
        self.wet(165, 33, 171, 25, "swimmer", 5)
        self.wet(151, 10, 158, 3, "boat", 7.5)
        self.wet(179, -2, 188, -5, "swimmer", 5)
        # The low northern shore: a pair of falls below an open-air belvedere.
        s.box(166, W - 1, -62, 203, -9, -26, SAND)
        s.box(168, -8, -57, 201, -4, -30, IVORY)
        s.box(171, -3, -56, 199, 1, -33, CLOUD)
        s.box(171, 1, -56, 199, 1, -33, FOAM)
        for u in (175, 193):
            self.sluice(u, -9, -27, 1, 3, "south")
            s.box(u - 4, 2, -35, u + 4, 2, -26, Q)
            self.fixture(u, 3, -27, "flume_spillway", "south")
            self.arch(u, 7, -34, 4, 2, "z", Q, BRASS, 2)
            for sign in (-1, 1):
                self.cypress(u + sign * 5, 2, -38, 10)
            self.crown_tree(u, 2, -44, 11, -1)
            self.bougain(u - 4, 3, -30, 2)
            self.npc(u + 2, 3, -29, 0, "diver")
        self.disc(184, -5, -25, 5, POOL)
        self.drum(184, -25, W, -6, 4, Q)
        self.fixture(184, -4, -23, "diving_platform", "south")
        self.fixture(184, 4, -32, "tipping_bucket", "south")
        s.box(182, -4, -34, 186, 3, -30, TIN)
        self.flag(180, 1, -51, 9, RED)
        self.flag(190, 1, -51, 9, "yellow_wool")
        self.npc(183, -4, -26, 0, "lifeguard")
        self.wet(179, -19, 188, -19, "swimmer", 5)
        self.wet(195, -18, 202, -16, "dolphin", 4.1)
        self.wet(158, -3, 167, -8, "boat", 7)

    def kraken(self):
        s = self.s
        x, z = 230, 0
        # Eight curling arms: the two long play tubes are real flumes,
        # four tips spray from articulated brass heads and two carry stairs.
        self.drum(x, z, W - 1, -9, 12, IVORY)
        self.disc(x, -9, z, 13, AQUA)
        self.collar(x, -9, z, 13, FOAM)
        for u, v in arc_points(x, z, 8, 12):
            self.column(u, v, -8, -1, PILLAR, BRASS)
        self.drum(x, z, -8, 2, 5, MARINE)
        self.disc(x, -1, z, 10, CORAL)
        paths = [
            [(225, 0, 1), (218, -2, 2), (215, -4, 7), (218, -3, 11), (221, 0, 11)],
            [(230, 1, 4), (229, -2, 9), (225, -4, 12), (224, -2, 13), (225, 0, 15)],
            [(236, 0, 2), (241, -3, 4), (244, -3, 9), (245, 0, 10), (244, 3, 10)],
            [(236, 1, -2), (243, 0, -2), (246, -1, -6), (246, 1, -10), (243, 3, -10)],
            [(234, 1, -6), (233, -2, -11), (231, -6, -15), (227, -6, -15), (226, -4, -12)],
            [(224, 0, -3), (220, -3, -5), (216, -6, -7), (214, -5, -12), (216, -2, -14)],
        ]
        for idx, tube in enumerate(paths):
            for a, b in zip(tube, tube[1:]):
                s.line((a[0], a[1] - 1, a[2]), (b[0], b[1] - 1, b[2]), "pink_terracotta", radius=2.05)
                s.line(a, b, "orange_terracotta" if idx % 3 == 1 else CORAL, radius=1.88)
            for u, k, v in tube[1:-1]:
                q = -1 if u < x else 1
                s.set(u + q * 2, k - 1, v, "pink_wool")
            u, k, v = tube[-1]
            self.disc(u, k + 1, v, 2, BRASS)
            kind = [
                "fountain_nozzle",
                "index_sprinkler",
                "rocking_trough",
                "index_sprinkler",
                "fountain_nozzle",
                "bridge_spout",
            ][idx]
            self.fixture(
                u, k + 2, v, kind, ("west", "south", "east", "north", "north", "west")[idx], "large"
            )
        # Mantle and sailor's cap. Both eyes look southwest, toward the
        # incoming surf run, rather than straight at one particular frame.
        s.ellipsoid((x, 8, z), (10.15, 9.6, 10.15), "red_terracotta")
        s.ellipsoid((x - 1, 8, z + 1), (9.8, 9.45, 9.9), "orange_terracotta")
        s.ellipsoid((x - 2, 8, z + 2), (9.3, 9.1, 8.9), CORAL)
        for u, y, v in (
            (222, 11, -6),
            (228, 13, -8),
            (237, 11, -6),
            (239, 8, 0),
            (236, 12, 6),
            (232, 7, 10),
            (220, 13, 2),
            (232, 13, 7),
            (234, 3, 8),
        ):
            s.ellipsoid((u, y, v), (1.3, 1.3, 1.3), "yellow_terracotta")
        for u, v in ((220, 2), (225, 9)):
            s.ellipsoid((u, 9, v), (3.1, 3.6, 3.1), Q)
            s.ellipsoid((u - 1.9, 9, v + 1.7), (1.9, 2.4, 1.9), "black_concrete")
            s.set(u - 3, 10, v + 2, LAMP)
            s.set(u - 2, 10, v + 3, LAMP)
        for u, y, v in (
            (219, 6, 5),
            (219, 5, 5),
            (220, 4, 5),
            (221, 4, 6),
            (222, 4, 7),
            (222, 5, 8),
            (223, 6, 9),
        ):
            s.set(u, y, v, "brown_terracotta")
        self.disc(231, 15, -1, 9, MARINE)
        self.disc(231, 16, -1, 9, BLUE)
        self.disc(231, 17, -1, 10, Q)
        self.drum(231, -1, 18, 19, 9, CLOUD)
        self.disc(231, 20, -1, 7, Q)
        self.disc(231, 21, -1, 4, BRASS)
        self.fixture(231, 22, -1, "tipping_bucket", "west")
        self.flag(233, 20, -4, 5, "red_wool")
        # The shore opposite the play sculpture is terraced for spectators.
        s.box(201, -12, 36, 243, -9, 60, IVORY)
        s.box(205, -9, 37, 242, -8, 54, POOL)
        for i in range(4):
            s.box(205, -8, 42 + 3 * i, 242, -7 + i, 44 + 3 * i, DECK)
            s.box(205, -7 + i, 42 + 3 * i, 242, -7 + i, 42 + 3 * i, Q)
            for u in range(210 + i % 2, 239, 5):
                self.seat(u, -6 + i, 43 + i * 3, "north", ("cyan", "yellow", "red", "cyan")[i])
        for u in range(201, 244):
            s.set(u, -10, 36, FOAM)
            if u % 6 == 0:
                self.column(u, 35, W - 1, -8, BEAM, BRASS)
                s.set(u, -7, 35, LIGHT)
        for u in (211, 222, 233):
            for a in (-5, 5):
                self.column(u + a, 51, -4, 2, BEAM, BRASS)
            for a in range(-5, 6):
                s.box(u + a, 3, 49, u + a, 3, 54, "red_wool" if (a // 2) % 2 else "white_wool")
            self.trim(u - 5, 49, u + 5, 49, 2, "bunting")
        for u in (205, 242):
            self.crown_tree(u, -7, 39, 12)
            self.crown_tree(u, -3, 54, 15, -1)
        for u in range(209, 239, 7):
            self.npc(u, -7, 39, -25, "guest" if u != 230 else "lifeguard")
        self.npc(215, -6, 44, -90, "guest", (227, -6, 44), 8)
        self.wet(221, 30, 234, 31, "boat", 9)
        self.wet(205, 25, 213, 31, "swimmer")
        self.wet(244, 19, 249, 14, "dolphin", 4.5)

    def finale(self):
        s = self.s
        self.scaffold(203, 29, -65, 6, 8, "lime_wool", "x")
        self.scaffold(270, 25, 62, 6, 6, "orange_wool", "x")
        # The summit ring is open. Its silhouette works from both the
        # previous curve and the view down through the transparent deck.
        x, y, z = 264, 19, -51
        for v in (-1, 1):
            self.column(x, z + v * 11, W - 1, y, IVORY, GEAR, 1)
            self.column(x - 1, z + v * 11, -9, y - 2, PATINA, BRASS)
            s.line(
                (x, y - 5, z + v * 11), (x - 6, W, z + v * 16) if v < 0 else (x - 2, W, z + 20), COPPER, 1
            )
            s.line((x, y - 5, z + v * 11), (x + 6, W, z + v * 16), COPPER, 1)
            self.disc(x, -10, z + v * 11, 4, PATINA)
        for i in (-1, 0, 1):
            self.disk_wall(x + i, y, z, 11, BRASS if i == 0 else LAGOON, "x", 8)
        for i in range(24):
            a = tau * i / 24
            reach = 16 if i % 3 == 0 else 13 if i % 2 == 0 else 12
            for q in range(11, reach + 1):
                u, v = iround(q * cos(a)), iround(q * sin(a))
                s.box(x - 1, y + u, z + v, x + 1, y + u, z + v, CORAL if q < 13 else SUN)
            u, v = iround(10 * cos(a)), iround(10 * sin(a))
            s.set(x - 2, y + u, z + v, LIGHT if i % 3 == 0 else GOLD)
        # Rotunda terraces along the left bank of the final dive.
        s.box(247, W - 1, -78, 306, -5, -68, IVORY)
        s.box(248, -4, -77, 303, -3, -69, POOL)
        for u in (253, 267, 282, 297):
            self.drum(u, -72, -4, 3, 5, CLOUD)
            self.collar(u, 3, -72, 6, FOAM)
            for q, v in arc_points(u, -72, 4, 8):
                self.column(q, v, 4, 10, Q, BRASS)
            self.dome(u, 12, -72, 5, SEA if u % 2 else BLUE, BLUE if u % 2 else SEA)
            self.fixture(u, 4, -72, "fountain_nozzle", "south", "large")
        for u in range(251, 304, 6):
            self.cypress(u, -2, -69, 6 + u % 5)
        s.box(293, W - 1, -63, 313, 6, -34, IVORY)
        s.box(294, 7, -63, 312, 7, -34, POOL)
        for v in (-55, -39):
            self.sluice(293, -9, v, 8, 4)
            self.fixture(292, 9, v, "flume_spillway", "west")
            self.drum(300, v, 7, 17, 5, CLOUD)
            self.collar(300, 12, v, 5, FOAM)
            self.dome(300, 19, v, 6)
            self.crown_tree(297, 8, v - 6, 13, 1)
        self.npc(296, 8, -45, 90, "lifeguard")
        self.npc(297, 8, -49, 90)
        self.wet(260, -57, 251, -55, "boat")
        self.wet(275, -36, 279, -27, "dolphin")
        self.wet(272, -4, 266, -16, "boat")
        # A striped field of deck chairs below the final glass pass.
        s.box(215, W - 1, -49, 235, -9, -29, IVORY)
        s.box(216, -9, -47, 235, -8, -30, POOL)
        for x in (219, 226, 233):
            self.shade(x, -7, -38, 3, "cyan_wool" if x == 226 else "red_wool")
            for z in (-33, -43):
                self.seat(x, -7, z, "south" if z == -33 else "north", "yellow")
                self.seat(x + 1, -7, z, "south" if z == -33 else "north", "red")
        self.npc(218, -7, -35, -90, "guest", (232, -7, -35), 9)
        self.npc(228, -7, -42, -160)
        for u in (217, 234):
            self.crown_tree(u, -7, -46, 13, -1)
        # A palm-lined counterweight to the visually denser hotel bank.
        s.box(255, W - 1, 49, 302, -9, 75, IVORY)
        s.box(258, -8, 56, 300, -8, 72, DECK)
        for u in (260, 282, 296):
            self.crown_tree(u, -7, 59, 14, -2)
        self.salon(289, -8, 66, 1, "red_wool")

    def pump_house(self):
        s = self.s
        # Change to orange and copper ahead of the factory portal. Stations
        # are joined by visible pipes and structural ribs, not free-floating tanks.
        s.box(307, W - 1, -24, 340, 23, 23, "bricks")
        s.box(307, 0, -7, 334, 14, 6, "air")
        s.box(305, -2, -7, 333, -1, 6, IRON)
        s.box(308, 15, -7, 334, 15, 6, MACHINE)
        for x in (307, 310, 314, 320, 326, 332):
            self.arch(x, 6, -1, 6, W, "x", IRON, COPPER)
            for z in (-8, 6):
                s.set(x, 8, z, GLOW)
        self.arch(303, 4, -2, 8, W - 1, "x", IRON, MACHINE, 4)
        self.arch(302, 4, -2, 8, W - 1, "x", COPPER, BRASS)
        s.box(302, 14, -13, 310, 16, 10, MACHINE)
        s.box(301, 16, -16, 309, 16, 13, IRON)
        for i in range(-12, 10):
            s.set(301, 15, i, SUN if i % 4 < 2 else "black_concrete")
        self.trim(301, -13, 301, 9, 17)
        for i in range(-11, 10, 5):
            s.box(306, 17, i, 306, 24, i, GEAR)
            s.box(306, 18, i + 1, 306, 21, i + 3, "orange_stained_glass")
            s.box(307, 18, i + 1, 307, 21, i + 3, GLOW)
        for z in (-19, 15):
            self.drum(308, z, W - 1, 29, 7, COPPER)
            for h in (-9, -2, 8, 18, 28):
                self.collar(308, h, z, 8, IRON, 2)
                for u, v in arc_points(308, z, 8, 16):
                    s.set(u, h, v, GEAR)
            for u, v in arc_points(308, z, 7, 12):
                s.box(u, -8, v, u, 27, v, IRON)
            self.disc(308, 30, z, 7, MACHINE)
            self.disc(308, 31, z, 6, BRASS)
            self.drum(308, z, 32, 38, 3, IRON)
            self.disc(308, 38, z, 4, COPPER)
            self.drum(308, z, 39, 40, 3, "polished_blackstone")
            self.disk_wall(300, 9, z, 5, COPPER)
            self.disk_wall(299, 9, z, 4, BRASS)
            self.disk_wall(298, 9, z, 3, IRON)
            for u, v in ((0, 1), (0, -1), (1, 0), (-1, 0)):
                s.box(297, 9 + u, z + v, 297, 9 + 3 * u, z + 3 * v, RED)
            s.set(296, 9, z, GLOW)
            s.box(292, -6, z - 1, 302, -4, z + 1, GEAR)
            s.box(291, -11, z - 1, 293, -5, z + 1, IRON)
            self.fixture(293, -3, z, "splash_wheel", "west")
            self.fixture(301, 19, z, "tipping_bucket", "west", "large")
            # Brass ledges and pipe loops carry coolant around the tanks.
            s.box(299, 18, z - 2, 303, 18, z + 2, COPPER)
            s.box(295, -2, z - 2, 297, 15, z + 2, IRON)
            s.box(295, 14, z - 2, 304, 16, z + 2, COPPER)
            for h in (0, 5, 10):
                s.box(294, h, z - 2, 298, h, z + 2, BRASS)
        # Work lights in the mouth of the flume.
        for z in (-11, 7):
            self.fixture(300, 2, z, "bridge_spout", "west")
            s.box(299, -12, z - 1, 301, 1, z + 1, MACHINE)
        self.npc(303, 17, 4, 90, "guest", (303, 17, -9), 8)
        self.wet(289, 3, 280, 9, "boat")
        self.wet(286, -8, 278, -11, "swimmer")
        for i in range(4):
            u = 312 + 6 * i
            s.box(u, 22, 21, u + 2, 31 + i % 2 * 4, 23, COPPER)
            s.box(u, 31 + i % 2 * 4, 21, u + 2, 31 + i % 2 * 4, 23, IRON)

    def aerostat(self, x, y, z, r, color):
        # Tethered sightseeing balloons. A dangling basket and mooring cable
        # keep the silhouette legible while the camera banks up towards the sky.
        from math import atan2

        s = self.s
        for h in range(-r - 2, r + 1):
            width = max(2, r * sqrt(max(0, 1 - (h / (r + 1 if h > 0 else r + 3)) ** 2)))
            for u in range(-r, r + 1):
                for v in range(-r, r + 1):
                    d = hypot(u, v)
                    if d > width:
                        continue
                    b = color if floor(atan2(v, u) * 6 / pi) % 2 else "white_wool"
                    if h in (-r - 1, 0, r):
                        b = SUN if h != 0 else "white_wool"
                    s.set(x + u, y + h, z + v, b)
        self.disc(x, y - r - 3, z, 2, COPPER)
        self.disc(x, y + r + 1, z, 2, color)
        yy = y - r - 8
        for a, b in ((1, 1), (-1, 1), (1, -1), (-1, -1)):
            s.box(x + a, yy + 1, z + b, x + a, y - r - 4, z + b, POST)
        s.set(x, y - r - 4, z, GLOW)
        s.box(x - 1, yy - 1, z - 1, x + 1, yy, z + 1, DECK)
        s.box(x - 1, yy - 1, z - 1, x + 1, yy - 1, z + 1, BRASS)
        k = yy - 2
        while k > W and s.get(x, k, z) == "air":
            s.set(x, k, z, "chain[axis=y]")
            k -= 1
        if k == W:
            self.disc(x, W, z, 2, Q)
            self.disc(x, W + 1, z, 1, COPPER)

    def support(self, x, y, z, c):
        s = self.s
        top = y - 4
        if top < W + 1 or not self.safe(x, W, z, top, 2):
            return
        if any(max(abs(x - u), abs(z - v)) <= 2 and h - 2 <= top for u, h, v, *_ in self.f):
            return
        low = W
        for k in range(top, W, -1):
            if s.get(x, k, z) not in ("air", "water"):
                low = k + 1
                break
        if top < low:
            return
        self.column(x, z, low, top, Q, GEAR)
        if top - low >= 5:
            for h in (low, top - 1):
                self.disc(x, h, z, 1, BRASS)
            s.set(x, top, z, c)
        if top - low >= 13:
            for h in range(low + 5, top - 3, 7):
                # Skip collars where two racing lanes share the same bay.
                if self.safe(x, h, z, h, 4):
                    self.disc(x, h, z, 1, PATINA)
                else:
                    s.set(x, h, z, PATINA)
                s.set(x, h + 1, z, MACHINE)

    def stands(self):
        for i, (x, y, z) in enumerate(P[3:-3]):
            self.support(x, y, z, LAGOON if i < 19 else CORAL)
        for points, color, kind in self.props:
            if kind == "group":
                continue
            for x, y, z in points[1:-1]:
                self.support(x, y, z, color)
        # The three racing flumes share a steel transfer frame at each pair
        # of abutments. The central hole stays unobstructed for the rider.
        for x, y, z in self.props[1][0][1:-1]:
            if y < W + 5:
                continue
            for a in (-7, 7):
                if x == 77 and a > 0:
                    self.support(x + a, y, z - 3, BRASS)
                    self.s.line((x + a, y - 6, z - 3), (x + a, y - 4, z), IRON)
                else:
                    self.support(x + a, y, z, BRASS)
            if all(self.safe(u, y - 4, z, y - 4, 2) for u in range(x - 7, x + 8)):
                self.s.box(x - 7, y - 4, z, x + 7, y - 4, z, IRON)
                for a in (-5, 0, 5):
                    self.s.set(x + a, y - 4, z, BRASS)

    def piling(self):
        s = self.s

        def free(x, y, z):
            for i in range(-2, 3):
                for j in range(-2, 3):
                    for h in self.exclusion.get((x + i, z + j), ()):
                        if i * i + j * j + (y - h) ** 2 < 8:
                            return False
            return not any(
                abs(x - u) <= 2 and abs(z - v) <= 2 and h - 2 <= y <= h + 2 for u, h, v, *_ in self.f
            )

        # Prune the few palm tips that have grown into the summit flume.
        for x, y, z in (
            (237, 9, -43), (237, 8, -42), (236, 10, -44), (236, 10, -42), (236, 9, -42),
            (77, -5, -14), (77, -4, -14), (77, -3, -14),
        ):
            if s.get(x, y, z) in (LEAF, HEDGE, "spruce_leaves[persistent=true]"):
                s.set(x, y, z, "air")

        # Transfer brackets carry the upper sections where the return leg
        # of a spiral, an existing jet or a swimmers' lane passes below.
        for lane in [P] + [pts for pts, b, k in self.props]:
            for x, y, z in lane:
                top = y - 4
                if s.get(x, top, z) not in ("air", "water"):
                    continue
                if top == W:
                    s.set(x, W - 1, z, MARINE)
                    s.set(x, W, z, GEAR)
                    continue
                if not free(x, top, z):
                    continue
                for r in (0, 3, 4, 5, 6, 7):
                    chosen = False
                    for dx, dz in CARDINALS:
                        u, v = x + dx * r, z + dz * r
                        if any(not free(x + i * dx, top, z + i * dz) for i in range(1, r + 1)):
                            continue
                        floor = top
                        while floor >= W and s.get(u, floor, v) in ("air", "water"):
                            if not free(u, floor, v):
                                break
                            floor -= 1
                        if floor >= W and s.get(u, floor, v) in ("air", "water"):
                            continue
                        if floor < top:
                            s.box(u, floor + 1, v, u, top, v, Q)
                            s.set(u, floor + 1, v, PATINA)
                            if top - floor > 5:
                                s.set(u, top - 2, v, BRASS)
                        if r:
                            s.line((x, top, z), (u, top, v), IRON)
                        s.set(x, top, z, GEAR)
                        chosen = True
                        break
                    if chosen:
                        break
        # The steep, paired descents need their own supports beneath the
        # elbow. A horizontal tie spans the crossing over the camera flume.
        for x, top, z in (
            (153, 14, -45),
            (160, 14, -45),
            (153, 4, -37),
            (160, 4, -37),
            (232, 17, -49),
            (237, 8, -38),
            (237, 8, -44),
        ):
            self.column(x, z, W, top, Q, GEAR)
        # An offset saddle keeps the post outside the lower orange flume.
        s.box(232, 18, -49, 232, 18, -48, IRON)
        s.box(69, 0, -27, 74, 0, -27, IRON)
        for x in (69, 74):
            s.set(x, 0, -27, GEAR)
        # Every pier touching the water surface continues one block down to
        # the submerged tiled bed. The wave pool has only two blocks of water.
        for x in range(0, L + 1):
            for z in range(-85, 86):
                if (
                    s.get(x, W, z) not in ("air", "water")
                    and s.get(x, W - 1, z) == "water"
                    and s.get(x, W + 1, z) not in ("air", "water")
                ):
                    s.set(x, W - 1, z, MARINE)

    def populate(self):
        for x, y, z, id, face in self.f:
            span = 0 if id.endswith("_medium") else 1
            tall = int(id.startswith(("tipping_bucket", "splash_wheel")) and span > 0)
            self.s.box(x - span, y, z - span, x + span, y + tall, z + span, "air")
            # The outside rim remains visible when the services are installed.
            self.s.box(x - span, y - 1, z - span, x + span, y - 1, z + span, BRASS)
            if y == W + 1:
                self.s.set(x, W - 1, z, MARINE)
            self.s.fixture(x, y, z, id, face)
        for p, yaw, kind, end, period in self.n:
            self.s.npc(p, yaw, kind, end, period)

    def sequence(self):
        s = self.s
        for i, target, w, span in (
            (4, (86, 12, 0), 0.36, 15),
            (8, (93, 13, -60), 0.2, 13),
            (10, (128, 6, 15), 0.25, 15),
            (14, (127, 9, 62), 0.20, 13),
            (16, (132, 8, 62), 0.28, 13),
            (24, (222, 8, 4), 0.46, 22),
            (25, (222, 8, 6), 0.48, 14),
            (30, (271, 30, -14), 0.25, 16),
            (31, (234, 22, -54), 0.2, 17),
            (32, (244, 6, -42), 0.52, 26),
            (33, (244, 10, -55), 0.38, 17),
            (34, (245, 1, -47), 0.22, 13),
            (35, (264, 19, -51), 0.43, 16),
            (39, (305, 6, -2), 0.34, 16),
        ):
            s.look(P[i], target, w, span)
        for i, x, y, z, e in (
            (3, 34, 3, 5, "splash"),
            (3, 34, 3, -5, "splash"),
            (4, 46, 4, 5, "foam"),
            (5, 71, -5, 0, "splash"),
            (6, 65, -8, -13, "foam"),
            (7, 81, -8, -29, "splash"),
            (8, 90, -11, -29, "foam"),
            (9, 111, -9, -39, "splash"),
            (11, 128, 4, 10, "steam"),
            (12, 114, 6, 9, "splash"),
            (13, 107, 11, 14, "foam"),
            (15, 91, 2, 35, "foam"),
            (16, 132, 14, 57, "splash"),
            (17, 136, 0, 55, "splash"),
            (18, 143, -9, 45, "foam"),
            (19, 150, -10, 27, "splash"),
            (20, 156, -9, 16, "foam"),
            (21, 167, -9, 6, "splash"),
            (22, 174, -10, -2, "foam"),
            (23, 182, -8, -20, "splash"),
            (24, 196, -10, -16, "splash"),
            (25, 217, -3, -5, "foam"),
            (26, 220, 3, 11, "splash"),
            (27, 225, 3, 16, "foam"),
            (29, 244, 5, 10, "splash"),
            (30, 241, 7, -11, "splash"),
            (34, 257, 15, -55, "glow"),
            (35, 262, 25, -45, "glow"),
            (36, 282, 6, -72, "splash"),
            (37, 291, 0, -55, "foam"),
            (38, 292, 4, -39, "splash"),
            (39, 294, 3, -18, "steam"),
            (40, 300, 5, -11, "steam"),
            (41, 302, 10, 7, "steam"),
            (42, 309, 12, -5, "spark"),
        ):
            s.cue(P[i], (x, y, z), e)
