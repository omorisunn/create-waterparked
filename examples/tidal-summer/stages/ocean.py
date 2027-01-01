"""The Drowned Coast. A blue-water run through sand bars and an ancient port."""

from math import atan2, ceil, cos, floor, hypot, pi, sin, sqrt, tau
from random import Random

L = 236
W = 13
P = [
    (0, 12, 0),
    (12, 8, 0),
    (23, 7, 1),
    (34, 5, 6),
    (44, 2, 14),
    (56, -2, 18),
    (69, -7, 15),
    (80, -12, 5),
    (90, -16, -7),
    (101, -20, -17),
    (113, -24, -21),
    (125, -26, -18),
    (136, -25, -9),
    (145, -23, 3),
    (153, -22, 16),
    (164, -21, 24),
    (177, -18, 25),
    (188, -12, 19),
    (197, -6, 9),
    (206, 1, 2),
    (215, 6, 0),
    (224, 8, 0),
    (236, 8, 0),
]
GLASS = "cyan_stained_glass"
SEA = "water"
BLUE = "prismarine"
DEEP = "dark_prismarine"
BRICK = "prismarine_bricks"
LIME = "smooth_sandstone"
SAND = "sandstone"
IVORY = "calcite"
CUT = "cut_sandstone"
TUFF = "tuff"
LAMP = "sea_lantern"
GLOW = "verdant_froglight"
MOSS = "mossy_cobblestone"
STONE = "stone_bricks"
ROCK = ("andesite", "stone", "stone", "tuff", "tuff", "cobblestone")
SILT = ("smooth_sandstone", "sandstone", "sandstone", "cut_sandstone", "smooth_sandstone", "calcite")
FACED = (
    "stone_bricks",
    "stone_bricks",
    "cracked_stone_bricks",
    "tuff_bricks",
    "stone_bricks",
    "mossy_stone_bricks",
)
FACED2 = (
    "cut_sandstone",
    "smooth_sandstone",
    "sandstone",
    "sandstone",
    "cut_sandstone",
    "chiseled_sandstone",
)
MALACHITE = ("dark_prismarine", "dark_prismarine", "prismarine", "dark_prismarine", "mossy_stone_bricks")
PICKLE = "sea_pickle[pickles=4,waterlogged=true]"
WET = ("water", "seagrass", "kelp_plant", "kelp[age=25]", PICKLE)
KELP = "kelp[age=25]"


def path(x):
    for a, b in zip(P, P[1:]):
        if a[0] <= x <= b[0]:
            t = (x - a[0]) / (b[0] - a[0])
            return (a[1] + t * (b[1] - a[1]), a[2] + t * (b[2] - a[2]))
    return 8, 0


def _near(x, z):
    # Approximate horizontal distance normal to the pilot's track.
    y, w = path(x)
    slope = (path(x + 2)[1] - path(x - 2)[1]) * 0.25
    return y, (z - w) / hypot(1, slope)


def _floor(s, rng):
    # The sea level, adjacent reefs and glass colour are shared with the falls
    # and the festival. The shallow shelf gives way to an ultramarine trench.
    for a, b, biome in [
        (-12, 31, "warm_ocean"),
        (32, 63, "lukewarm_ocean"),
        (64, 95, "ocean"),
        (96, 175, "deep_cold_ocean"),
        (176, 207, "deep_ocean"),
        (208, 248, "lukewarm_ocean"),
    ]:
        s.biome(a, -60, -100, b, 94, 100, biome)
    s.box(-12, -60, -95, 248, -49, 95, "deepslate")
    s.box(-12, -48, -95, 248, W, 95, SEA)
    bed = {}
    for x in range(-12, 249):
        y0, z0 = path(x)
        q = max(0.0, min(1.0, (x - 40) / 54, (206 - x) / 30))
        descent = 7 + 7 * q
        for z in range(-95, 96):
            y, d = _near(x, z)
            swell = (
                2.1 * sin(x * 0.14 + z * 0.18)
                + 1.8 * cos(z * 0.13 - x * 0.19)
                + 0.9 * sin(z * 0.34 + x * 0.25)
            )
            ripple = 0.68 * sin(x * 0.65 - z * 0.34 + swell * 0.63) + 0.46 * sin(x * 0.27 + z * 0.82)
            dike = max(0, abs(d) - 13) * 0.43
            # Eroded side valleys and a second sill beyond the ruins.
            bank = min(0.12 * abs(d), 1.0) * (3.1 * sin(x * 0.074 + z * 0.15) + 3.9 * cos(z * 0.091))
            delta = 0.55 * swell + 0.8 * ripple + bank + dike
            h = min(max(-47, y0 - descent + delta), y0 - 5 if abs(d) < 6 else y0 - 3 + max(0, abs(d) - 7))
            end = min(x + 12, 248 - x, 95 - abs(z))
            if end < 15:
                h = max(h, 19 - 2.6 * end + swell)
            if end <= 1:
                h = max(h, W + 1)
            h = round(h)
            bed[x, z] = h
            mineral = swell * 1.08 + ripple + sin(z * 0.11 - x * 0.13)
            if x < 13 or x > 222:
                palette = (BLUE, BRICK, DEEP, LAMP) if abs(d) < 9 else ROCK
                cap = palette[rng.randrange(3)] if rng.randrange(11) else (LAMP if abs(d) < 9 else TUFF)
            elif abs(d) > 18 or mineral < -2.7:
                cap = rng.choice(
                    ROCK if x < 91 or x > 190 else ("tuff", "tuff", "andesite", "stone", "clay")
                )
            elif abs(d) < 5 or mineral > 0.15:
                # Parallel pale ripples under the shoals; darker silt below.
                lines = sin(x * 0.63 + z * 0.92 + 0.35 * swell)
                if 83 < x < 190:
                    cap = (
                        ("clay" if lines > -0.55 else "light_gray_terracotta")
                        if lines < 0.87
                        else "diorite"
                    )
                else:
                    cap = SAND if lines < 0.52 else (LIME if lines < 0.9 else IVORY)
            else:
                cap = "clay" if q > 0.4 else "sandstone"
            if h > W:
                cap = TUFF if mineral > 0 else "stone"
            s.box(x, -48, z, x, h - 1, z, "stone")
            s.box(x, h - rng.randint(1, 2), z, x, h, z, cap)
            # Scattered natural light. Bright beds are embedded one block down
            # and grouped in tiny pools, avoiding a regular runway of lamps.
            if h < W - 1 and abs(d) < 29 and rng.random() < (0.037 if q > 0.4 else 0.021):
                s.set(x, h, z, LAMP)
    return bed


def _rock(s, rng, p, radius, palette=ROCK):
    x, y, z = p
    rx, ry, rz = radius
    s.ellipsoid((x, y, z), radius, rng.choice(palette))
    for j in range(6):
        a = j * tau / 6 + 0.44 * rng.random()
        s.ellipsoid(
            (x + 0.73 * rx * cos(a), y - 0.26 * ry, z + 0.69 * rz * sin(a)),
            (rx * 0.46, ry * 0.65, rz * 0.5),
            rng.choice(palette),
        )


def _shelf(s, rng, bed, x, z, base, width, depth, pinholes):
    # A basalt overhang perforated by natural skylights. All the shadows
    # beneath it come from actual solid blocks above the water column.
    apex = min(W + 3, base + 8)
    for dx in range(-width, width + 1):
        for dz in range(-depth, depth + 1):
            rr = (dx / width) ** 2 + (dz / depth) ** 2
            w = 0.06 * sin(dx * 0.63 + dz * 0.27) + 0.04 * cos(dz * 0.95)
            if rr > 1 + w:
                continue
            if any(((dx - a) / u) ** 2 + ((dz - b) / v) ** 2 < 1 + 2 * w for a, b, u, v in pinholes):
                continue
            u, v = x + dx, z + dz
            py, d = _near(u, v)
            y = max(round(py) + 6, round(base + 3 * rr + w * 20))
            high = max(y + 1, round(apex + 2.2 * cos(0.53 * dx) + 1.6 * sin(dz * 0.42)))
            s.box(u, y, v, u, high, v, TUFF)
            s.set(u, y, v, rng.choice(ROCK))
            s.set(u, high, v, "moss_block" if high > W else MOSS)
            if rng.random() < 0.04:
                s.set(u, y, v, "glowstone")
    for da, db, r in [(-0.59, -0.45, 6), (0.61, 0.58, 6), (-0.2, 0.77, 5), (0.26, -0.76, 4)]:
        u, v = x + round(width * da), z + round(depth * db)
        if abs(_near(u, v)[1]) < 10:
            continue
        low = bed[u, v]
        for j in range(low, base + 2, 5):
            _rock(s, rng, (u + 1.6 * sin(j * 0.22), j, v), (r, 5, r * 0.82))
        _rock(s, rng, (u, base, v), (r + 2, 4, r + 1))


def _headlands(s, rng, bed):
    for i in range(150):
        x = rng.randint(12, 224)
        z = round(path(x)[1]) + rng.choice((-1, 1)) * rng.randint(14, 58)
        h, d = _near(x, z)
        if abs(d) < 12 or 80 < x < 185 and abs(z) < 47:
            continue
        r = rng.randint(3, 7)
        y = bed[x, z]
        _rock(s, rng, (x, y, z), (r, rng.randint(4, 11), r * 0.8))
    _shelf(s, rng, bed, 66, 11, 4, 23, 28, [(-11, 6, 7, 5), (1, -3, 5, 7), (11, 5, 6, 9), (10, -13, 4, 5)])
    _shelf(s, rng, bed, 183, 19, 1, 20, 30, [(-10, 1, 6, 7), (0, 9, 5, 6), (8, -10, 6, 8), (-8, -17, 5, 5)])
    # The last narrow gorge curves up to an opening in the daylight.
    for x in range(196, 228):
        y, w = path(x)
        for side in (-1, 1):
            z = round(w + side * (11 + 1.8 * sin(0.33 * x)))
            base = bed[x, z]
            rise = round(W - 1 + 4 * sin(0.31 * x + side * 1.31))
            for j in range(9):
                v = z + j * side
                s.box(x, min(base, bed[x, v]), v, x, rise + j // 4, v, TUFF)
                s.set(x, rise + j // 4, v, "moss_block" if rise > W else BLUE)
            if x % 5 == 0:
                _rock(s, rng, (x, rise - 5, z), (4, 5, 3.2))


def _plinth(s, rng, x, z, rx, rz, low, y, palette=FACED):
    # Silt has already covered the lowest steps. Courses interlock rather
    # than sitting on a perfectly flat pedestal.
    for j in range(3):
        a, b = rx - j, rz - j
        for u in range(-a, a + 1):
            for v in range(-b, b + 1):
                if abs(u) == a and abs(v) == b:
                    continue
                m = rng.choice(palette)
                if j == 0:
                    s.box(x + u, low, z + v, x + u, y - 2, z + v, m)
                else:
                    s.set(x + u, y - 2 + j, z + v, m)


def _pier(s, rng, x, z, y, top, r=1, cap=True):
    for j in range(y, top + 1):
        for dx in range(-r, r + 1):
            for dz in range(-r, r + 1):
                if abs(dx) == abs(dz) == r and j > y + 1:
                    continue
                block = rng.choice(FACED2) if j % 7 else rng.choice(FACED)
                if j == y or j == top:
                    block = rng.choice(MALACHITE)
                if j in (y + 3, top - 2) and abs(dx) + abs(dz) == r:
                    block = IVORY
                s.set(x + dx, j, z + dz, block)
    if not cap:
        _rock(s, rng, (x, top, z), (r + 0.8, 1.6, r + 0.8), FACED)
        return
    for j in (0, 1):
        r1 = r + j
        s.box(x - r1, top + j, z - r1, x + r1, top + j, z + r1, DEEP if j else LIME)
    s.set(x, top - 1, z - r, LAMP)
    s.set(x - r, top - 1, z, LAMP)


def _chapel(s, rng, x, z, base, height, facing):
    dx, dz = facing

    def at(u, y, v):
        return x + dz * u + dx * v, base + y, z - dx * u + dz * v

    _plinth(s, rng, x, z, 8, 7, -46, base)
    for a in (-5, 5):
        for v in (-4, 0, 4):
            xx, yy, zz = at(a, 1, v)
            broken = (v == 4 and a == 5) or (v == 0 and a == -5 and z < 0)
            _pier(s, rng, xx, zz, yy, base + (rng.randint(4, 7) if broken else height), 1, not broken)
    for a in range(-6, 7):
        for j in range(height):
            if abs(a) < 2 and j < 6:
                continue
            if j > height - 3 and a > 3:
                continue
            s.set(*at(a, j, -4), rng.choice(FACED))
            if a in (-3, 3) and j in (2, 5, 8):
                s.set(*at(a, j, -3), LAMP)
    # Fallen corner, only the far end of the pediment is still attached.
    for v in range(-5, 6):
        for a in range(-7, 8):
            if a + v > 6:
                continue
            y = height + 1 + (7 - abs(a)) // 2
            s.set(*at(a, y, v), rng.choice(MALACHITE))
            if v in (-5, 5):
                for h in range(height + 1, y):
                    s.set(*at(a, h, v), rng.choice(FACED2))
    s.set(*at(0, height + 2, 5), LAMP)
    for _ in range(7):
        a, v = rng.randint(1, 6), rng.randint(1, 6)
        _rock(s, rng, at(a, 0, v), (1.8, 1.45, 1.4), FACED)


def _watcher(s, rng):
    # A giant worn stone face is built into the submerged harbour cliff.
    # Its malachite headdress is missing one side. Two recessed sea lanterns
    # catch the first light as the flume comes around the west breakwater.
    x, z = 140, -25
    _plinth(s, rng, x + 4, z, 11, 15, -47, -32)
    for v in range(-7, 11):
        for w in range(-14, 15):
            if w > 7 and v < 0:
                continue
            h = round(-8 - abs(w) * 0.7 + v * 0.25 + sin(v * 0.77 + w * 0.53) * 1.54)
            if v < 0:
                h -= round(abs(w) * 0.64)
            s.box(x + v, -32, z + w, x + v, h, z + w, rng.choice(ROCK))
    for h in range(20):
        # Broad jaw, flared temples and a long central keel.
        y = h - 31
        r = 5 if h < 2 else 6 if h < 6 else 7 if h < 16 else 8
        for a in range(-r, r + 1):
            u = abs(a)
            depth = 7 - (u // 3)
            stone = rng.choice(FACED2)
            if h < 2 or h > 15:
                stone = rng.choice(MALACHITE)
            if h == 3 and u < 4:
                depth -= 1
                stone = DEEP
            if h == 4 and u < 3:
                depth += 1
            if 6 <= h <= 13 and u <= 1:
                depth += 2 if h <= 9 else 1
            if 7 <= h <= 9 and u == 2:
                depth += 1
            if 10 <= h <= 11 and 2 <= u <= 5:
                depth -= 1
                stone = DEEP if u in (2, 5) or h == 10 else LAMP
            if h == 12 and 1 <= u <= 6:
                depth += 1
                stone = rng.choice(FACED)
            if 13 <= h <= 14 and u == 0:
                stone = IVORY
            if h >= 16:
                depth += 1 if h in (16, 19) else 0
                stone = LAMP if u == 0 and h == 17 else STONE if u == 2 else rng.choice(MALACHITE)
            # Remove the host rock at recesses so the eye sockets, cheeks
            # and the mouth are legible from the incoming bend.
            s.box(x - 10, y, z + a, x - 1, y, z + a, SEA)
            s.box(x - depth, y, z + a, x + 1, y, z + a, stone)
    for side in (-1, 1):
        w = z + side * 8
        s.box(x - 6, -26, w, x - 4, -18, w, rng.choice(MALACHITE))
        for j in range(7 if side < 0 else 4):
            s.box(x - 8 + j // 3, -11 + j, w, x + 1, -11 + j, w + side * 2, DEEP)
            s.set(x - 8 + j // 3, -11 + j, w, IVORY)
        s.set(x - 6, -23, w, LAMP)
        for j in range(4):
            u = x - 8 + j * 2
            s.box(u, -32, w + side * 3, u + 1, -30 + j, w + side * 4, rng.choice(FACED))
    for j in range(5):
        s.box(x - 6 + j, -11 + j, z - 6 + j, x + 3, -11 + j, z + 6 - j, rng.choice(MALACHITE))
        s.set(x - 6 + j, -11 + j, z, GLOW if j == 2 else CUT)
    for u, w in [(130, -29), (131, -23), (132, -32), (135, -15), (136, -35)]:
        _rock(s, rng, (u, -33, w), (3.6, 3, 2.8), FACED)
    for u, w, y in [(134, -34, -25), (133, -17, -26), (130, -26, -32)]:
        s.box(u, y, w, u + 1, y + 1, w, LAMP)


def _aqueduct(s, rng, bed):
    # A breached aqueduct straddles the avenue, not a race gate. Half the
    # upper run has fallen down the face of the rocks toward the sea floor.
    x = 106
    for z in (-46, -32, -8, 6, 20):
        _pier(s, rng, x, z, bed[x, z], -12 if z < 5 else -19, 2, z < 5)
    for a, b in [(-46, -32), (-32, -8), (-8, 6)]:
        for z in range(a, b + 1):
            t = (2 * z - a - b) / (b - a)
            low = round(-18 + 8 * sqrt(max(0, 1 - t * t)))
            high = -7 if z < 0 else -7 - z
            if low > high:
                continue
            s.box(x - 1, low, z, x + 1, high, z, rng.choice(FACED))
            s.set(x - 1, low, z, rng.choice(FACED2))
            if (z - a) % 5 == 2:
                s.set(x - 1, low + 1, z, LAMP)
            s.set(x - 1, high, z, DEEP)
            s.set(x + 1, high, z, DEEP)
            if z % 6 == 0 and rng.randrange(3):
                s.set(x - 1, high + 1, z, STONE)
    # A second relic lies at an angle in the sand.
    for j in range(11):
        u, v = x + j, 8 + j
        s.ellipsoid((u, bed[u, v] + 1, v), (2.1, 2.3, 2), rng.choice(FACED))


def _ruins(s, rng, bed):
    _aqueduct(s, rng, bed)
    _watcher(s, rng)
    for x, z, b, h, look in [
        (87, -30, -22, 12, (0, 1)),
        (112, -45, -29, 13, (0, 1)),
        (122, -1, -31, 15, (0, -1)),
        (132, 18, -32, 13, (1, 0)),
        (155, -3, -27, 14, (-1, 0)),
        (169, 5, -24, 16, (-1, 0)),
        (162, 48, -27, 12, (0, -1)),
        (178, 40, -25, 11, (0, -1)),
    ]:
        _chapel(s, rng, x, z, b, h, look)
    # Part of the ceremonial avenue, now buried. A broken row of piers gives
    # the camera a near field while the ruined city occupies the middle ground.
    for k, (x, z) in enumerate(
        [
            (91, -20),
            (98, -23),
            (111, -28),
            (118, -29),
            (119, -12),
            (127, -10),
            (137, 3),
            (145, 13),
            (154, 27),
            (164, 34),
            (171, 35),
            (180, 31),
        ]
    ):
        y = bed[x, z]
        h = (19, 13, 11, 18, 14, 21, 22, 17, 19, 8, 16, 14)[k]
        _pier(s, rng, x, z, y, min(y + h, -11), 1, k % 3 == 0)
        s.set(x - 1, y + 3, z, LAMP)
        # A broken frieze of luminous inset tiles at the height of the
        # old walkway. Only replace masonry on the face towards the water.
        level, lane = path(x)
        front = 1 if z < lane else -1
        belt = min(int(level), y + h - 3, -13)
        for j in range(belt - 1, belt + 2):
            if s.get(x, j, z + front) not in WET:
                s.set(x, j, z + front, LAMP if j == belt else BRICK)
        for _ in range(3):
            p, q = x + rng.randint(-3, 3), z + rng.randint(-3, 3)
            _rock(s, rng, (p, bed[p, q], q), (1.8, 1.7, 1.9), FACED)
    # A living border of small lights and fallen masonry between fragments
    # of a nautilus pavement. Its centre lies directly beneath the long bend.
    for i in range(510):
        a = i * 0.024
        radius = 0.8 + i * 0.031
        u = round(142 + radius * cos(a))
        w = round(3 + radius * sin(a))
        y = bed[u, w]
        s.set(u, y, w, LAMP if i % 19 in (0, 1) else (IVORY if i % 13 else DEEP))
        if i % 13 in (0, 1):
            for j in range(1, 6):
                uu, ww = round(142 + (radius + j) * cos(a)), round(3 + (radius + j) * sin(a))
                s.set(uu, bed[uu, ww], ww, BLUE if j > 1 else IVORY)


def _coral(s, rng, x, y, z, h, kind):
    block = kind + "_coral_block"
    tip = kind + "_coral[waterlogged=true]"
    fan = kind + "_coral_fan[waterlogged=true]"
    # Reef flats carry low plate corals; the taller branching formations grow
    # along the steeper margins. Both are rooted in a weathered limestone foot.
    _rock(s, rng, (x, y, z), (2.3, 1.4, 2.2), SILT)
    s.box(x, y, z, x, y + h, z, block)
    if h < 4:
        s.disc(x, y + h, z, rng.uniform(1.6, 2.8), block)
        s.set(x, y + h + 1, z, fan)
    else:
        for i, (a, b) in enumerate(((1, 0), (0, 1), (-1, 0), (0, -1))):
            k = rng.randint(1, 3)
            u, v = x + k * a, z + k * b
            j = y + rng.randint(1, h - 1)
            m = j + rng.randint(1, 3)
            s.box(x, j, z, u, j, v, block)
            s.box(u, j, v, u, m, v, block)
            if s.get(u, m + 1, v) == SEA:
                s.set(u, m + 1, v, tip if i % 2 else fan)
            if i % 3 == 0:
                s.set(u, m - 1, v, LAMP)
    if s.get(x, y + h + 1, z) == SEA:
        s.set(x, y + h + 1, z, tip)


def _reefs(s, rng, bed):
    for x in list(range(8, 72)) + list(range(184, 236)):
        y0, z0 = path(x)
        for z in range(-53, 55):
            h, d = _near(x, z)
            if abs(d) < 6.7 or abs(d) > 34:
                continue
            height = bed[x, z]
            if height > W - 4:
                continue
            colony = sin(0.26 * x - 0.18 * z) + cos(0.31 * z + 0.14 * x)
            if colony < -0.68 or rng.random() > 0.026 * (1 + colony * 0.55):
                continue
            count = rng.randint(1, 3)
            kind = rng.choice(("tube", "brain", "bubble", "fire", "horn", "fire", "tube"))
            for i in range(count):
                u = x + rng.randint(-2, 2)
                v = z + rng.randint(-2, 2)
                base = bed[u, v]
                dy, dw = _near(u, v)
                high = min(rng.randint(2, 7), W - base - 3)
                if high < 2 or abs(dw) < 6.25 or s.get(u, base + 3, v) != SEA:
                    continue
                _coral(s, rng, u, base, v, high, kind)
    # Bright patches at the upstream and downstream transitions.
    for x, z in [(10, 9), (18, -8), (26, 13), (34, -4), (48, 7), (204, -10), (215, 7), (225, -8)]:
        height = bed[x, z]
        h = min(W - height - 3, rng.randint(4, 7))
        if h > 1:
            _coral(s, rng, x, height, z, h, rng.choice(("horn", "fire", "brain")))


def _vegetation(s, rng, bed):
    # Patches follow the bathymetry. Room around the glass and in front of
    # the watcher's eyes is left clear; only the window ledges grow short grass.
    for (x, z), y in bed.items():
        if not 5 <= x <= 232 or abs(z) > 62 or y >= W - 1:
            continue
        wave = cos(x * 0.36 - z * 0.19) + sin(0.61 * z + x * 0.19) + 0.34 * cos(0.42 * z - x * 0.53)
        wetness = rng.random()
        height, d = _near(x, z)
        if wetness < 0.045 and s.get(x, y + 1, z) == SEA and s.get(x, y, z) not in WET:
            s.set(x, y + 1, z, PICKLE if wave > 0.17 else "seagrass")
        elif wetness < 0.31 and wave > -0.44 and s.get(x, y + 1, z) == SEA:
            s.set(x, y + 1, z, "seagrass")
        elif wetness < 0.7 and wave > 0.81 and 5.6 < abs(d) < 29 and y < W - 4:
            if 91 < x < 138 and -33 < z < -15:
                continue
            target = min(W - 1, y + rng.randint(3, 17 if 46 < x < 195 else 9))
            h = y
            while h < target and s.get(x, h + 1, z) == SEA:
                h += 1
            if h - y >= 3:
                s.box(x, y + 1, z, x, h - 1, z, "kelp_plant")
                s.set(x, h, z, KELP)
    # Stone surfaces catch life on the lintels as well as the bottom.
    for i in range(5200):
        x, z = rng.randint(84, 183), rng.randint(-46, 47)
        high = bed[x, z]
        if abs(_near(x, z)[1]) < 5:
            continue
        for y in range(-5, high + 2, -1):
            block = s.get(x, y, z)
            if block in WET:
                continue
            if block in FACED + FACED2 + MALACHITE and s.get(x, y + 1, z) == SEA:
                s.set(x, y + 1, z, PICKLE if i % 5 == 0 else "seagrass")
            break


def _supports(s, bed):
    for x, y, z in P:
        h = bed[x, z]
        if h >= y - 3:
            continue
        s.box(x, h, z, x, y - 3, z, DEEP)
        # The diver sees the top of the pier through the glass. Two
        # porcelain arms put the lanterns to either side of the support,
        # keeping the pump and accelerator shaft accessible from below.
        s.set(x, h + 1, z, LAMP)
        if x not in (0, L):
            s.set(x, y - 4, z, "cut_copper")
            cross = (1, 0) if abs(path(x + 1)[1] - path(x - 1)[1]) > 2 else (0, 1)
            for side in (-1, 1):
                u, v = x + side * cross[0], z + side * cross[1]
                s.set(u, y - 4, v, LAMP)
                s.set(u, y - 5, v, BRICK)
                if h < y - 6:
                    s.set(u, y - 6, v, DEEP)
        if y - h > 11:
            s.box(x - 1, h, z, x + 1, h, z, BLUE)
            s.set(x, h + 2, z, BLUE)


def _beacons(s, bed):
    # Part of the flooded port's old channel markers still glow above the
    # silt. Leave a wide opening for the dolphins and a clear view across
    # the avenue to the stone face. Uprights stop at existing masonry.
    for x, side, rise in (
        (48, -6, -1), (60, 6, 2), (64, -5, -1), (76, 5, 1),
        (85, -6, 0), (95, 5, -1), (107, 6, 1), (118, 6, -2),
        (131, 5, -1), (142, -6, 1), (149, 6, -2), (159, -5, 1),
        (171, 5, 0), (183, -6, 1), (192, 6, -1), (201, -6, 2),
    ):
        y, z = path(x)
        heading = atan2(path(x + 2)[1] - path(x - 2)[1], 4)
        u, v = round(x - side * sin(heading)), round(z + side * cos(heading))
        top = round(y) + rise
        if abs(_near(u, v)[1]) < 4 or s.get(u, top, v) not in WET:
            continue
        foot = top
        while foot > bed[u, v] and s.get(u, foot - 1, v) in WET:
            foot -= 1
        if top - foot < 3:
            continue
        s.box(u, foot, v, u, top - 2, v, CUT)
        s.set(u, foot, v, BLUE)
        s.set(u, top - 2, v, DEEP)
        s.set(u, top - 1, v, LAMP)
        s.set(u, top, v, LAMP)
        if s.get(u, top + 1, v) in WET:
            s.set(u, top + 1, v, DEEP)
        if top - foot > 6:
            s.set(u, foot + 1, v, BRICK)
            s.set(u, top - 5, v, "chiseled_sandstone")
        for dx, dz in ((0, 1), (0, -1), (-1, 0), (1, 0)):
            if abs(_near(u + dx, v + dz)[1]) >= 4 and s.get(u + dx, foot, v + dz) in WET:
                s.set(u + dx, foot, v + dz, BRICK if side > 0 else MOSS)


def _pods(s):
    # Swim lanes are resolved against the finished reef, including the broken
    # architecture. Three uneven groups pass close enough to read their motion.
    def free(a, b):
        for i in range(54):
            x, y, z = (u + (v - u) * i / 53 for u, v in zip(a, b))
            yy, side = _near(x, z)
            if hypot(side, y - yy) < 3.3:
                return False
            for u in range(floor(x), ceil(x) + 1):
                for v in range(floor(z), ceil(z) + 1):
                    for j in range(floor(y), ceil(y) + 2):
                        if s.get(u, j, v) not in WET:
                            return False
        return True

    def at(x, side, dy):
        y, z = path(x)
        a = atan2(path(x + 2)[1] - path(x - 2)[1], 4)
        return round(x - side * sin(a)), round(y + dy), round(z + side * cos(a))

    lanes = [
        (10, 25, 4, 1),
        (14, 33, -5, -1),
        (18, 36, -7, 1),
        (21, 39, -4, 2),
        (28, 49, 5, 0.5),
        (30, 52, 7, 1),
        (31, 52, 4, 3),
        (36, 51, -5, 2),
        (50, 68, 4, 1),
        (54, 69, 7, 2),
        (58, 73, 5, 3),
        (69, 85, -5, 2),
        (73, 89, -7, 3),
        (74, 92, -4, 1),
        (110, 123, 5, 4),
        (113, 127, 7, 6),
        (153, 172, -5, 2),
        (155, 175, -7, 4),
        (159, 177, -4, 0.3),
        (173, 188, 5, 1),
        (178, 192, 7, 2),
        (181, 197, 5, 3),
        (196, 213, -4, 1),
        (199, 216, -6, 2),
        (205, 222, -4, -1),
    ]
    for i, (left, right, side, h) in enumerate(lanes):
        for shift in (0, 1, -1, 2):
            a = at(left, side, h + shift)
            b = at(right, side, h + shift - 0.7)
            if free(a, b):
                yaw = atan2(a[0] - b[0], b[2] - a[2]) * 180 / pi
                s.npc(a, round(yaw, 1), "dolphin", b, 5.9 + (i % 4) * 0.33)
                break


def _offshore(s, bed):
    # A long, uneven basalt ridge separates these waters from the much higher
    # final harbour. The inner face drops into the trench; the seaward flank
    # runs down gently and has its own smaller breaks in the skyline.
    rng = Random(405506)
    for x in range(36, 226):
        spine = 68 + 3.4 * sin(0.113 * x) + 1.6 * cos(0.27 * x)
        taper = max(0, 72 - x, x - 190) ** 1.55 * 0.46
        peak = 48.8 + 3.7 * sin(0.27 * x) + 3.4 * cos(0.132 * x) + 1.8 * sin(0.53 * x) - taper
        for z in range(55, 94):
            offset = abs(z - spine + 1.1 * sin(x * 0.21 + z * 0.55))
            fall = 1.75 * offset**1.66 if z < spine else 0.82 * offset**1.45
            y = round(peak - fall + 1.35 * sin(z * 0.8 + x * 0.19) + rng.uniform(-0.7, 0.7))
            foot = bed[x, z]
            if y <= foot + 1:
                continue
            s.box(x, foot, z, x, y, z, rng.choice(ROCK))
            for seam in (-13, 1, 17, 33):
                k = seam + round(1.7 * sin(x * 0.21) + cos(0.3 * z))
                if foot < k < y - 4:
                    s.box(x, k, z, x, k + 2, z, "andesite" if seam > 0 else TUFF)
            if y < W:
                s.set(x, y, z, BLUE if rng.randrange(4) == 0 else TUFF)
            elif y < W + 3:
                s.set(x, y, z, IVORY if rng.randrange(3) == 0 else SAND)
            else:
                s.set(x, y, z, "moss_block" if rng.randrange(3) == 0 else "grass_block")
                if rng.randrange(7) == 0:
                    s.set(x, y + 1, z, "fern")
                if rng.randrange(32) == 0:
                    s.ellipsoid((x, y + 1, z), (2.6, 1.75, 2.5), "oak_leaves[persistent=true,distance=1]")


def _route(s):
    s.rail(P[:2], GLASS, closed=True)
    s.rail(P[1:-1], "light_blue_stained_glass")
    s.rail(P[-2:], GLASS, closed=True)
    s.look((24, 7, 1), (40, 6, 9), weight=0.29, span=14)
    s.look((59, -3, 17), (74, -1, 9), weight=0.31, span=14)
    s.look((117, -25, -20), (134, -20, -25), weight=0.51, span=20)
    s.look((155, -22, 18), (170, -14, 8), weight=0.30, span=12)
    s.look((187, -13, 20), (198, 3, 10), weight=0.26, span=14)
    for pos, target, kind in [
        ((16, 8, 0), (20, 8, 6), "bubbles"),
        ((35, 5, 6), (39, 5, 15), "bubbles"),
        ((51, 0, 18), (55, 3, 22), "bubbles"),
        ((69, -7, 15), (73, -5, 8), "bubbles"),
        ((79, -12, 6), (83, -10, 0), "glow"),
        ((93, -17, -10), (98, -17, -20), "bubbles"),
        ((105, -22, -18), (111, -22, -23), "glow"),
        ((123, -25, -19), (131, -20, -22), "glow"),
        ((139, -24, -5), (144, -23, 5), "bubbles"),
        ((153, -22, 16), (157, -20, 17), "bubbles"),
        ((171, -20, 25), (175, -17, 28), "glow"),
        ((185, -15, 21), (191, -10, 18), "bubbles"),
        ((201, -3, 6), (205, 1, 0), "bubbles"),
        ((218, 7, 0), (222, 8, -5), "bubbles"),
    ]:
        s.cue(pos, target, kind)


def build(s):
    rng = Random(531985)
    bed = _floor(s, rng)
    _headlands(s, rng, bed)
    _ruins(s, rng, bed)
    _reefs(s, rng, bed)
    _vegetation(s, rng, bed)
    _offshore(s, bed)
    _supports(s, bed)
    _beacons(s, bed)
    _pods(s)
    _route(s)
