"""The sun wells. An overgrown river, a broken geode and a long daylight leap."""

from math import atan2, ceil, cos, floor, hypot, pi, sin, sqrt
from random import Random

ENTRY = [(0, 12, 0), (12, 8, 0)]
LUSH = [ENTRY[-1], (24, 7, 0), (35, 4, -4), (45, 1, -13), (56, 0, -18), (68, -1, -16)]
GEODE = [LUSH[-1], (78, -2, -10), (86, -5, 2), (96, -6, 11), (106, -3, 14)]
BOOST = [GEODE[-1], (116, 3, 14), (124, 11, 14)]
AIR = [BOOST[-1], (172, 12, 17)]
LAND = [AIR[-1], (180, 5, 17), (188, -3, 15), (196, -8, 6), (204, -8, -4)]
DEEP = [LAND[-1], (214, -3, -10), (224, 3, -7), (232, 7, -1)]
EXIT = [DEEP[-1], (240, 8, 0), (252, 8, 0)]
# Station, Z of the bottom of the tunnel, radius, floor, vault. Sections pinch
# together on both sides of the chasm. Fingers of daylight reach the river below.
PROFILE = [
    (-12, 0, 0, 4, 14),
    (4, 0, 0, 4, 14),
    (8, 0, 10, 0, 17),
    (15, 0, 27, -9, 31),
    (34, -3, 48, -13, 42),
    (54, -13, 43, -14, 35),
    (62, -16, 30, -10, 29),
    (68, -16, 21, -6, 20),
    (79, -9, 25, -15, 26),
    (93, 6, 34, -22, 36),
    (104, 11, 24, -15, 26),
    (115, 14, 17, -6, 19),
    (124, 14, 12, 3, 24),
    (130, 14, 0, 7, 30),
    (166, 14, 0, 5, 29),
    (172, 17, 20, 0, 27),
    (180, 17, 25, -12, 22),
    (194, 3, 34, -22, 17),
    (206, -7, 31, -20, 15),
    (218, -9, 27, -16, 22),
    (231, -1, 18, -3, 21),
    (240, 0, 6, 3, 13),
    (245, 0, 0, 4, 12),
    (264, 0, 0, 5, 11),
]
RIVER = -18
LAGOON = -7
MOSS = "moss_block"
GOLD = "create:brass_block"
IVORY = "calcite"
DARK = "deepslate"
PEARL = "pearlescent_froglight"
AMBER = "ochre_froglight"
LAMP = "sea_lantern"
GREEN = "verdant_froglight"
LEAF = "azalea_leaves[persistent=true,distance=1]"
FLOWER = "flowering_azalea_leaves[persistent=true,distance=1]"
OAK = "oak_leaves[persistent=true,distance=1]"
BIRCH = "birch_leaves[persistent=true,distance=1]"
MAIN = LUSH + GEODE[1:] + BOOST[1:] + AIR[1:] + LAND[1:] + DEEP[1:]
INLAND = ("mossy_cobblestone", "mossy_cobblestone", MOSS, MOSS, MOSS, "mossy_stone_bricks")
SHALE = ("tuff", "tuff", "andesite", "stone", "stone", "stone", "cobblestone")


def sample(x, profile):
    for left, right in zip(profile, profile[1:]):
        if left[0] <= x <= right[0]:
            t = (x - left[0]) / (right[0] - left[0])
            return tuple(a + (b - a) * t for a, b in zip(left[1:], right[1:]))
    return profile[0][1:] if x <= profile[0][0] else profile[-1][1:]


def _biomes(s):
    for xmin, xmax, name in [
        (-12, 111, "lush_caves"),
        (112, 175, "river"),
        (176, 207, "dripstone_caves"),
        (208, 264, "deep_dark"),
    ]:
        s.biome(xmin, -60, -100, xmax, 94, 100, name)


def _cross_section(s, rng):
    # The central fissure has its own elevation field, cutting right through
    # the four caverns. A second field controls the different mineral beds.
    bed, vault = {}, {}
    s.box(-12, -60, -98, 264, -33, 98, DARK)
    for x in range(-12, 265):
        cz, width, bottom, roof = sample(x, PROFILE)
        for z in range(-98, 99):
            w = sin(z * 0.18 + x * 0.32) + cos(z * 0.35 - x * 0.13)
            n = cos(x * 0.8 + z * 0.41) + sin(z * 0.57 - x * 0.48)
            rift = abs(x - (148 + 4.5 * sin((z - 14) * 0.061) + 1.2 * sin((z - 14) * 0.21)))
            bluff = -27 + 0.36 * rift + max(0, rift - 16) ** 2 * 0.35 + w * 1.15 + 0.58 * n
            bluff += max(0, abs(z) - 61) * 2.85
            high = 59 + 5 * sin(0.094 * x) + 7 * sin(0.081 * z + 0.033 * x) + 3.3 * w + n
            skyline = round(min(bluff, high) + rng.uniform(-0.7, 0.7))
            rel = abs(z - cz) + w * 1.8 + n * 0.65
            radial = min(1.2, max(0, (rel / max(0.15, width) - 0.19) / 0.81)) ** 1.9
            lo = round(
                bottom + (roof - bottom) * 0.55 * radial + w * 0.83 + n * 0.6 + rng.uniform(-0.55, 0.55)
            )
            hi = round(roof - (roof - bottom) * 0.52 * radial + w * 0.85 - n * 1.04 + rng.uniform(-1, 1))
            cavity = width > 1 and hi - lo > 3
            skylight = min(
                ((x - 33) / 16) ** 2 + ((z - 7) / 21) ** 2,
                ((x - 49) / 11) ** 2 + ((z + 26) / 13) ** 2,
                ((x - 95) / 6) ** 2 + ((z - 21) / 6) ** 2,
            )
            lid = cavity and hi + 3 < skyline and skylight > 1 + 0.10 * w + 0.04 * n
            ground = min(lo, skyline) if cavity else skyline
            ground = max(-32, ground)
            if 64 <= x <= 70:
                ground = max(ground, LAGOON + 1)
            waterline = LAGOON if x <= 66 else RIVER
            bed[x, z] = ground
            basis = "stone"
            if 72 <= x < 114:
                basis = "smooth_basalt"
            elif 181 <= x < 207:
                basis = "granite"
            elif x >= 207:
                basis = DARK
            s.box(x, -32, z, x, ground, z, basis)
            if lid:
                vault[x, z] = hi
                s.box(x, hi, z, x, skyline, z, basis)

            # Keep the mountains quiet. Concentrate texture on visible faces.
            if cavity or skyline < high - 1:
                depth = rng.randint(2, 5)
                if x < 72:
                    cap = rng.choice(INLAND)
                    inner = rng.choice(SHALE)
                    underside = rng.choice((MOSS, "tuff", "rooted_dirt", "stone"))
                elif x < 112:
                    band = sin((x - 93) * 0.4 + (z - 5) * 0.28 + w * 0.63)
                    cap = IVORY if band > 0.24 else ("amethyst_block" if band < -0.32 else "smooth_basalt")
                    inner, underside = (IVORY if cap == "amethyst_block" else "smooth_basalt"), cap
                elif x < 181:
                    cap, inner = rng.choice(INLAND), rng.choice(SHALE)
                    underside = "stone"
                    if ground <= waterline:
                        cap = (
                            "prismarine",
                            "prismarine_bricks",
                            "blue_ice",
                            "light_blue_concrete",
                            "cyan_terracotta",
                            "clay",
                        )[round((w + n) * 0.63 + z * 0.08 + x * 0.18) % 6]
                        if rng.randrange(33) == 0:
                            cap = LAMP
                elif x < 208:
                    cap = ("dripstone_block", "granite", "brown_terracotta", "terracotta")[
                        round(abs(0.4 * w + 0.4 * n + z * 0.12 + x * 0.16)) % 4
                    ]
                    inner, underside = "granite", "dripstone_block"
                else:
                    cap = (
                        "sculk"
                        if w + 0.5 * n > 0.02
                        else rng.choice(("deepslate", "deepslate_tiles", "tuff"))
                    )
                    inner, underside = DARK, cap
                s.box(x, max(-32, ground - depth), z, x, ground - 1, z, inner)
                s.set(x, ground, z, cap)
                if lid:
                    s.box(x, hi, z, x, hi + depth // 2, z, underside)
            if ground < waterline:
                s.box(x, ground + 1, z, x, waterline, z, "water")
            if ground < 34 and 105 <= x <= 195 and not cavity:
                # White mineral bands follow the fault, visible under the falls.
                for base in (-10, 4, 23):
                    y = base + round(w * 0.5 + 2.7 * sin(0.13 * z + 0.08 * x))
                    if y + 1 <= ground:
                        s.box(x, y, z, x, y + 1, z, IVORY if base == 4 else "andesite")
            if not lid and skyline == ground and ground >= 33:
                s.set(x, ground, z, "grass_block" if rng.randrange(6) else MOSS)
    return bed, vault


def _chain(s, path, block, radius=0):
    for a, b in zip(path, path[1:]):
        s.line(a, b, block, radius=radius)


def _vine(s, x, top, z, length, rng, ripe=False):
    if s.get(x, top, z) == "air":
        return
    run = []
    for y in range(top - 1, top - length - 1, -1):
        if s.get(x, y, z) != "air":
            break
        run.append(y)
    for y in run:
        lit = (ripe and y == run[-1]) or rng.random() < 0.24
        berry = "true" if lit else "false"
        plant = "cave_vines[age=25,berries=" if y == run[-1] else "cave_vines_plant[berries="
        s.set(x, y, z, plant + berry + "]")


def _foliage(s, rng, bed, vault):
    for (x, z), y in bed.items():
        if not (11 <= x < 69 or 115 <= x < 182) or abs(z) > 78:
            continue
        if y < 0 and s.get(x, y + 1, z) == "water":
            if x < 66 and s.get(x, LAGOON, z) == "water" and rng.random() < 0.084:
                s.set(x, LAGOON + 1, z, "lily_pad")
            continue
        if s.get(x, y, z) in (MOSS, "grass_block"):
            if rng.random() < 0.32:
                s.set(
                    x,
                    y + 1,
                    z,
                    rng.choice(
                        ("short_grass", "fern", "moss_carpet", "fern", "flowering_azalea", "azalea")
                    ),
                )
            elif rng.random() < 0.024 and y < 39 and abs(z - sample(x, MAIN)[1]) >= 5:
                s.ellipsoid((x, y + 1, z), (2, 2, 2), FLOWER if rng.randrange(4) == 0 else LEAF)
    for (x, z), y in vault.items():
        if not (8 < x < 76 or 112 < x < 180) or y < 4:
            continue
        dy = y - bed[x, z]
        chance = rng.random()
        if chance < 0.09:
            length = min(dy - 3, rng.randint(2, 15))
            if length > 1:
                _vine(s, x, y, z, length, rng)
        elif chance < 0.117:
            if s.get(x, y - 1, z) == "air":
                s.set(x, y - 1, z, "hanging_roots")
        elif chance < 0.121 and x < 70:
            s.set(x, y - 1, z, "spore_blossom")


FALLING = "water[level=8]"
FALLS = [
    (49, 3, LAGOON, 24, 9, (0, -1)),
    (45, -35, LAGOON, 33, 11, (0, 1)),
    (166, -5, RIVER, 33, 9, (-1, 0)),
    (174, 33, RIVER, 46, 11, (-1, 0)),
    (129, 41, RIVER, 23, 7, (1, 0)),
    (158, -49, RIVER, 16, 5, (-1, 0)),
]


def _falls(s, rng, x, z, depth, crest, width, direction):
    """Build the banks and the ribbed ice face behind each waterfall.
    Direction points out from the cliff. The local cross axis is along the lip."""
    dx, dz = direction

    def at(across, y, r=0):
        return (x + dz * across + dx * r, y, z - dx * across + dz * r)

    half = width // 2
    for across in range(-half - 4, half + 5):
        edge = abs(across) - half
        top = crest + round((max(edge, 0) * 1.6) + sin(across * 0.6) + rng.uniform(-1, 1))
        lip = round(0.85 * cos(across * 0.75))
        base = lip + (max(1, 4 - edge) if edge > 0 else 0)
        s.box(*at(across, depth - 3, -7), *at(across, top, base), "stone")
        for k in range(depth - 2, top - 2, 4):
            ledge = rng.randint(-2, 1)
            s.box(*at(across, k, -1), *at(across, k + 3, base + ledge), rng.choice(SHALE))
        if edge > 0:
            s.box(*at(across, top, -7), *at(across, top + 1, base), rng.choice(INLAND))
            if rng.random() < 0.8:
                _vine(s, *at(across, top, base), rng.randint(4, 12), rng, True)
            continue
        # Thin breaks and a deep centre keep the face from looking like a sheet.
        for y in range(depth - 1, crest + 1):
            band = (across + half) % 5
            strip = ("blue_ice", "packed_ice", LAMP, "blue_ice", "light_blue_concrete")[band]
            s.set(*at(across, y, lip), strip if strip != LAMP or y % 7 in (1, 2) else "blue_ice")
        s.box(*at(across, crest + 1, -6), *at(across, crest + 2, lip), MOSS)
        for r in range(1, 6):
            if r < 3 or rng.random() < 0.68:
                block = rng.choice((IVORY, "blue_ice", "packed_ice", LAMP))
                s.set(*at(across, depth, lip + r), block)
                if r < 3 and rng.random() < 0.69:
                    s.set(*at(across, depth + 1, lip + r), "packed_ice")
    for side in (-1, 1):
        for j in range(7):
            p = at(side * (half + rng.randint(1, 4)), crest + rng.randrange(4), rng.randint(-3, 3))
            s.ellipsoid(p, (3, 2.5, 3), rng.choice((OAK, LEAF, FLOWER)))
            for dl in (-2, 0, 2):
                a, b, c = p
                _vine(s, a + dl, b - 2, c, rng.randint(2, 8), rng, True)


def _flow(s):
    # Place water after the trees and overhangs. A single leaf in a falling
    # column would otherwise turn the stack into a shelf of spreading water.
    # Each source has a closed lip. A non-source block has a direct route
    # downward to the pool at all times, including on a fluid update.
    for x, z, base, top, width, (dx, dz) in FALLS:
        lanes = set()
        for across in range(-width // 2 + 1, width // 2 + 1):
            lip = round(0.85 * cos(across * 0.75))
            for r in range(lip + 1, lip + (3 if (across + width // 2) % 5 in (1, 2, 4) else 2)):
                lanes.add((x + dz * across + dx * r, z - dx * across + dz * r))
        for a, b in sorted(lanes):
            for u, v in ((a - 1, b), (a + 1, b), (a, b - 1), (a, b + 1)):
                if (u, v) in lanes:
                    continue
                s.set(u, top + 1, v, "mossy_cobblestone" if (u + v) % 3 else "tuff")
                s.set(u, top + 2, v, MOSS)
                # Close only the bottom rim. Leave the basin water outside
                # its original banks untouched, including the meeting edge.
                if s.get(u, base, v) != "water":
                    s.set(u, base, v, (IVORY, "blue_ice", "packed_ice", LAMP)[(u + 2 * v) % 4])
            s.set(a, top + 2, b, MOSS)
            s.set(a, top + 1, b, "water")
            s.box(a, base + 1, b, a, top, b, FALLING)
            s.set(a, base, b, "water")
            s.set(a, base - 1, b, LAMP if (a + 2 * b) % 5 == 0 else "packed_ice")


def _tree(s, rng, x, z):
    # An ancient tree, its crown breaking through the first skylight.
    log = "dark_oak_wood"
    s.ellipsoid((x, -9, z), (8, 7, 8), "rooted_dirt")
    s.disc(x, -3, z, 5, MOSS)
    for i in range(8):
        a = pi * i / 4
        _chain(
            s,
            [(x, 4, z), (x + cos(a) * 4, -3, z + sin(a) * 4), (x + cos(a) * 9, -7, z + sin(a) * 9)],
            log,
            1.6,
        )
    _chain(s, [(x, -5, z), (x + 1, 5, z), (x - 1, 11, z), (x + 3, 19, z), (x + 2, 29, z)], log, 2.45)
    for i in range(11):
        a = i * 2.361
        y = 16 + round(i * 1.56)
        r = 13 - i * 0.52 + rng.uniform(-1, 1)
        tx, tz = round(x + r * cos(a)), round(z + r * sin(a))
        elbow = (round(x + 2 + r * 0.63 * cos(a)), y - 4, round(z + r * 0.63 * sin(a)))
        _chain(s, [(x + 1, y - 10, z), elbow, (tx, y, tz)], log, 1.54 if i < 7 else 1.3)
        s.ellipsoid((tx, y, tz), (6, 3.5, 5), OAK)
        for j in range(5):
            aa = j * 2 * pi / 5 + 0.27 * i
            u, v = round(tx + 4 * cos(aa)), round(tz + 3.5 * sin(aa))
            s.ellipsoid((u, y + rng.randint(0, 2), v), (4, 3, 4), rng.choice((LEAF, FLOWER, LEAF, LEAF)))
            for dx in (-2, 0, 2):
                base = y - 6
                while s.get(u + dx, base, v) == "air" and base < y:
                    base += 1
                length = rng.randint(2, 10)
                if v <= 1:
                    length = min(length, base - 11)
                if length > 1:
                    _vine(s, u + dx, base, v, length, rng, True)
        if tz > 4 or y > 21:
            s.set(*elbow, AMBER)
            s.set(elbow[0], elbow[1] - 2, elbow[2], AMBER)


def _lotus(s, x, z, radius, bloom):
    # Broad leaves and a cut-out notch laid on the water surface.
    for dx in range(-radius, radius + 1):
        for dz in range(-radius, radius + 1):
            d = hypot(dx, dz)
            if d > radius + 0.3 or dz >= 1 and abs(dx) < 0.54 * dz:
                continue
            if s.get(x + dx, LAGOON, z + dz) == "water":
                s.set(x + dx, LAGOON, z + dz, MOSS if d > radius - 0.8 or dx == dz else "green_terracotta")
                if s.get(x + dx, LAGOON + 1, z + dz) == "lily_pad":
                    s.set(x + dx, LAGOON + 1, z + dz, "air")
    if not bloom:
        return
    for a in (-1, 0, 1):
        for b in (-1, 0, 1):
            s.set(x + a, LAGOON + 1, z + b, "pink_wool" if a * b else "pink_concrete")
            if a * b:
                s.set(x + a, LAGOON + 2, z + b, "pink_stained_glass")
            elif a or b:
                s.set(x + a * 2, LAGOON + 2, z + b * 2, "pink_wool")
                s.set(x + a * 2, LAGOON + 3, z + b * 2, "white_stained_glass")
    s.set(x, LAGOON + 2, z, AMBER)


def _arch(s, rng, x, z, base, spring, radius, height):
    # Crumbled limestone above the water. The columns stand on the river bed.
    for d in (-1, 1):
        _chain(
            s,
            [
                (x + 1, base, z + d * (radius + 2)),
                (x - 1, spring - 3, z + d * radius),
                (x, spring, z + d * radius),
            ],
            "stone",
            3.8,
        )
    for i in range(45):
        a = i * pi / 44
        y, w = round(spring + height * sin(a)), round(z + radius * cos(a))
        xx = x + round(sin(a * 5))
        s.ellipsoid((xx, y, w), (3.7, 3.3, 3.9), "stone")
        s.ellipsoid((xx - 2, y, w), (2.1, 2.8, 2.5), rng.choice(("andesite", "tuff", IVORY)))
        s.ellipsoid((xx, y + 2, w), (3.1, 2.1, 3.4), rng.choice(INLAND))
        if i % 3 == 0:
            s.ellipsoid((xx + 1, y + 4, w), (2.4, 2.1, 2.3), rng.choice((FLOWER, OAK, LEAF)))
    for zz in range(z - radius + 3, z + radius - 2):
        for xx in range(x - 3, x + 3):
            if rng.random() < 0.38:
                top = spring + height + 4
                for b in range(spring - 1, top):
                    if s.get(xx, b, zz) != "air":
                        _vine(s, xx, b, zz, min(rng.randint(3, 10), b - spring - 1), rng, True)
                        break


def _lagoon(s, rng):
    for args in FALLS[:2]:
        _falls(s, rng, *args)
    _arch(s, rng, 40, -10, -14, 8, 17, 11)
    _tree(s, rng, 31, 10)
    for x, z, r, petals in [
        (21, -8, 4, 1),
        (27, -14, 3, 0),
        (30, -21, 4, 1),
        (30, -2, 2, 0),
        (49, -20, 3, 1),
        (44, -5, 4, 1),
        (54, -11, 3, 0),
        (57, -24, 4, 1),
        (57, 3, 4, 0),
        (50, -28, 2, 0),
        (22, 11, 3, 1),
        (39, 18, 4, 1),
    ]:
        _lotus(s, x, z, r, petals)


def _crystal(s, pos, height, radius, lean_x, lean_z, variant):
    # Six alternating faces, a straight prism and a long cut tip. Both upright
    # and inverted formations share the same minerals; only the tip colour shifts.
    x, y, z = pos
    glass = ("magenta_stained_glass", "purple_stained_glass", "pink_stained_glass")[variant % 3]
    for i in range(abs(height) + 1):
        t = i / abs(height)
        xx, zz = x + t * lean_x, z + t * lean_z
        r = max(0.46, radius * min(1.0, (1 - t) * 3.75 + 0.10))
        yy = y + i * (1 if height > 0 else -1)
        for a in range(floor(xx - r), ceil(xx + r) + 1):
            for b in range(floor(zz - r * 1.1), ceil(zz + r * 1.1) + 1):
                u, v = a - xx, b - zz
                d = max(abs(u), 0.5 * abs(u) + 0.87 * abs(v))
                if d > r + 0.06:
                    continue
                if d < r - 0.98:
                    mineral = PEARL if i % 4 in (0, 1) else "amethyst_block"
                elif v < -0.57 * r:
                    mineral = "purpur_block" if t < 0.74 else "pink_stained_glass"
                elif u > 0.57 * r:
                    mineral = "purple_concrete" if t < 0.74 else "magenta_stained_glass"
                elif u < -0.78 * r and t < 0.7 and v > 0:
                    mineral = glass
                else:
                    mineral = "amethyst_block" if t < 0.8 else glass
                s.set(a, yy, b, mineral)
    tip = x + lean_x, y + height, z + lean_z
    s.set(*tip, PEARL)
    s.set(
        tip[0],
        tip[1] + (1 if height > 0 else -1),
        tip[2],
        "amethyst_cluster[facing=" + ("up" if height > 0 else "down") + "]",
    )


def _geode(s, rng, bed, vault):
    for (x, z), y in bed.items():
        if x < 69 or x > 114 or (x, z) not in vault:
            continue
        z0 = sample(x, PROFILE)[0]
        h = vault[x, z]
        if h - y < 9 or abs(z - z0) < 4:
            continue
        if rng.random() < 0.038:
            s.set(x, h, z, PEARL if rng.randrange(5) == 0 else "amethyst_block")
            s.set(x, h - 1, z, "amethyst_cluster[facing=down]")
        if y >= RIVER and rng.random() < 0.085:
            s.set(x, y, z, PEARL if rng.randrange(6) == 0 else "amethyst_block")
            s.set(x, y + 1, z, "amethyst_cluster[facing=up]")
    for i, (x, z, height, r, lx, lz) in enumerate(
        [
            (72, -25, 13, 2, 2, 2),
            (75, 1, 14, 2, 3, -2),
            (81, -19, 26, 3, 1, -3),
            (86, -11, 31, 4, 4, 0),
            (91, -14, 23, 3, 5, -3),
            (92, 17, 29, 4, -4, 3),
            (96, 24, 23, 2, -5, 1),
            (99, 0, 20, 3, 6, -4),
            (104, 24, 17, 3, 4, -4),
            (105, 3, 18, 2, -1, -4),
            (110, 19, 10, 1, 2, 1),
        ]
    ):
        y = bed[x, z] - 2
        s.ellipsoid((x, y, z), (r + 3, 4, r + 3), IVORY)
        s.ellipsoid((x, y + 2, z), (r + 2, 3, r + 2), "amethyst_block")
        _crystal(s, (x, y + 2, z), height, r, lx, lz, i)
        for j in range(3):
            a = j * 2 * pi / 3 + i * 2.1
            x2, z2 = x + round((r + 1) * cos(a)), z + round((r + 1) * sin(a))
            # Shorter outward growths must not protrude into the trough on
            # the return curve. Aim the nearest ones back into the formation.
            u, v = round(3 * cos(a)), round(3 * sin(a))
            h2 = max(5, height // 2)
            t = min(1.0, max(0.0, (sample(x2, MAIN)[0] - y - 3) / h2))
            if abs(z2 + t * v - sample(x2 + t * u, MAIN)[1]) < r + 3.5:
                u, v = -u, -v
            _crystal(s, (x2, y + 3, z2), h2, max(1, r - 1), u, v, i + j)
    for i, (x, z, drop, lx, lz) in enumerate(
        [
            (76, -13, 12, 1, -1),
            (80, -2, 13, -3, 0),
            (88, 12, 18, -2, -3),
            (94, -5, 23, 2, 2),
            (98, 11, 17, 1, 3),
            (104, 19, 15, -2, 0),
        ]
    ):
        h = vault.get((x, z))
        if h is not None:
            _crystal(s, (x, h, z), -drop, 2 + i % 2, lx, lz, i)


def _accelerator(s):
    # The launch hoops stand normal to the climbing chute. Narrower spacing,
    # bigger radii and three progressive bursts lead into the open sky.
    for i, (x, y, z, slope, r) in enumerate(
        [(109, -2, 13, 0.47, 4.55), (115, 2, 14, 0.74, 5.1), (120, 7, 14, 1.0, 5.75)]
    ):
        c = 1 / sqrt(1 + slope * slope)
        u = c * slope
        for xx in range(x - 7, x + 8):
            for yy in range(y - 8, y + 9):
                for zz in range(z - 8, z + 9):
                    d = (xx - x) * c + (yy - y) * u
                    a = (yy - y) * c - (xx - x) * u
                    b = zz - z
                    radius = hypot(a, b)
                    if abs(d) > 1.45 or not r - 1.05 < radius < r + 1.1:
                        continue
                    angle = atan2(b, a)
                    if radius < r - 0.23:
                        block = AMBER if d < 0.65 else "yellow_stained_glass"
                    elif abs(sin(angle * 4)) < 0.44:
                        block = GOLD if d < -0.42 else "waxed_cut_copper"
                    elif d < -0.36:
                        block = "create:industrial_iron_block"
                    else:
                        block = "waxed_weathered_cut_copper"
                    s.set(xx, yy, zz, block)
        for side in (-1, 1):
            q = z + round(r) * side
            s.box(x - 1, y - 9, q, x + 1, y - 1, q, "polished_deepslate")
            s.box(x - 1, y - 3, q, x + 1, y - 2, q, GOLD)
            s.set(x - 1, y, q, AMBER)
            s.set(x - 1, y + 1, q, "gold_block")
            s.cue((x - 4, y - 3, z), (x, y, z + side * 3), "spark")


def _bridge(s, rng):
    # One slender, drooping miners' bridge crosses the ravine, offset to the
    # left so the rider can look down through the arch to the river.
    left, right, z = 118, 168, -17

    def rise(x):
        t = (x - left) / (right - left)
        return round(19 + 4 * t - 11 * 4 * t * (1 - t))

    for x in range(left, right + 1):
        y = rise(x)
        s.box(
            x,
            y,
            z - 1,
            x,
            y,
            z + 1,
            rng.choice(("spruce_planks", "spruce_planks", "stripped_spruce_log[axis=z]")),
        )
        for side in (-2, 2):
            a = z + side
            if (x - left) % 5 == 0:
                s.box(x, y - 1, a, x, y + 2, a, "stripped_dark_oak_log")
                s.set(x, y + 3, a, "lantern")
                s.box(x, y + 4, a, x, y + 6, a, "chain[axis=y]")
                s.set(x, y + 7, a, GOLD)
                _vine(s, x, y - 1, a, rng.randint(4, 8), rng, True)
            else:
                s.set(x, y + 1, a, "spruce_fence[east=true,west=true]")
                s.line((x, y + 7, a), (x + 1, rise(x + 1) + 7, a), "dark_oak_log[axis=x]")
        if x in (left, right):
            for side in (-2, 2):
                s.box(x, y - 6, z + side, x, y + 9, z + side, "dark_oak_log")
                s.set(x, y + 10, z + side, AMBER)


def _ravine(s, rng, bed):
    _bridge(s, rng)
    # A series of sunken pale gravel bars read through the water like caustics.
    for z in range(-60, 63):
        for i in range(6):
            x = 130 + i * 6 + round(4.7 * sin(z * 0.13 + i * 0.36) + 1.3 * cos(z * 0.37 - i))
            if bed[x, z] < RIVER - 2:
                s.set(x, bed[x, z], z, "prismarine_bricks" if z % 7 else LAMP)
    for args in FALLS[2:]:
        _falls(s, rng, *args)
    _arch(s, rng, 175, 14, -17, 10, 12, 13)
    for side in (-1, 1):
        z = 14 + side * 6
        s.box(171, -3, z, 173, 6, z, "tuff_bricks")
        s.box(171, 4, z, 173, 4, z, "waxed_oxidized_cut_copper")
        s.box(171, 7, z, 173, 7, z, GOLD)
        s.set(172, 8, z, LAMP)
        s.set(172, 9, z, "cyan_stained_glass")
        for i in range(5):
            s.line((172, 10 + i, z + side * i), (173, 10 + i, z + side * i), "prismarine_bricks")
            s.set(171, 10 + i, z + side * i, LAMP if i % 2 == 0 else "light_blue_concrete")
    # Distant cliffs carry trees growing sideways out of the fault.
    for z in range(-57, 64, 6):
        for side in (-1, 1):
            x = 148 + side * 27 + round(4.5 * sin((z - 14) * 0.061) + 1.2 * sin((z - 14) * 0.21))
            if abs(z - 14) < 14 or bed[x, z] < 4:
                continue
            y = bed[x, z]
            s.ellipsoid((x, y - 2, z), (3, 2, 4), "stone")
            s.ellipsoid((x - side, y, z), (3, 1, 3), MOSS)
            x0 = x - 3 * side
            _chain(s, [(x, y, z), (x0, y + 3, z), (x0, y + 7, z)], "spruce_log", 1.12)
            for dx, dy, dz in [(-3, 5, 2), (1, 8, -2), (2, 6, 3), (-1, 10, 1)]:
                s.ellipsoid((x0 + dx, y + dy, z + dz), (4, 2.5, 4), rng.choice((OAK, LEAF, FLOWER, BIRCH)))
                _vine(s, x0 + dx, y + dy - 2, z + dz, rng.randint(3, 7), rng, True)


def _cone(s, rng, x, y, z, h, r):
    direction = 1 if h > 0 else -1
    for i in range(abs(h)):
        f = (1 - i / abs(h)) ** 1.45
        radius = max(0.68, r * f)
        s.disc(
            x,
            y + direction * i,
            z,
            radius,
            "dripstone_block" if f < 0.78 or rng.randrange(5) else "granite",
        )
        if i < abs(h) * 0.67 and i % 5 in (0, 1):
            s.set(x - round(radius), y + direction * i, z, "raw_copper_block" if i % 5 else "shroomlight")
    s.set(
        x,
        y + h,
        z,
        "pointed_dripstone[vertical_direction=" + ("up" if h > 0 else "down") + ",thickness=tip]",
    )


def _dripstone(s, rng, bed, vault):
    for (x, z), top in vault.items():
        if not 180 <= x < 209:
            continue
        base = bed[x, z]
        if top - base < 9:
            continue
        side = abs(z - sample(x, PROFILE)[0])
        if rng.random() < 0.043:
            s.set(x, top - 1, z, "pointed_dripstone[vertical_direction=down,thickness=tip]")
        if base >= RIVER and side > 4 and rng.random() < 0.09:
            s.set(x, base, z, rng.choice(("raw_copper_block", "granite", "magma_block", "shroomlight")))
        if side > 6 and rng.random() < 0.055:
            hh = min((top - base) // 2, rng.randint(5, 18))
            _cone(s, rng, x, top, z, -hh, hh * 0.19)
        if side > 6 and rng.random() < 0.047:
            hh = min((top - base) // 2, rng.randint(5, 17))
            _cone(s, rng, x, base, z, hh, hh * 0.21)
    for x, z, r in [(184, 20, 4), (187, 2, 3), (193, -5, 4), (198, 12, 4), (204, -16, 3)]:
        if (x, z) in vault:
            base, top = bed[x, z], vault[x, z]
            h = top - base
            _cone(s, rng, x, base, z, round(0.54 * h), r)
            _cone(s, rng, x, top, z, -round(0.37 * h), r + 1)


def _bend(s, bed, vault):
    # A shoulder high on the outer wall hides the straight sightline through
    # the entire cave on short view distances. Its lower edge turns with the
    # flume, leaving an asymmetric arch over the underwater basin.
    rng = Random(98021)
    for z in range(-28, 39):
        ridge = 191 + round(1.4 * sin(z * 0.39) + cos(z * 0.73))
        for x in range(ridge - 3, ridge + 5):
            top = vault.get((x, z))
            if top is None:
                continue
            y, w = sample(x, MAIN)
            k = abs(z - w)
            drip = y + 8.55 + 0.89 * sin(z * 0.77) + 0.61 * cos(x * 1.63)
            drip += 0.19 * (x - ridge) ** 2 - max(0, k - 4) ** 1.68 * 0.42
            low = max(bed[x, z], round(drip))
            if low > top:
                continue
            rock = rng.choice(("dripstone_block", "granite", "terracotta", "dripstone_block"))
            s.box(x, low, z, x, top, z, rock)
            s.set(x, low, z, "dripstone_block")
            if rng.random() < 0.07:
                s.set(x, low, z, "shroomlight")
            if low > bed[x, z] + 4 and rng.random() < 0.17:
                _cone(s, rng, x, low, z, -rng.randint(1, 3), 1.1)
    # The opposing limestone rib ends the view below that arch. Its far edge
    # picks up the same cool blue-green as the sanctuary beyond.
    for y in range(-19, 16):
        width = 5.5 + 0.43 * sin(0.53 * y)
        s.ellipsoid(
            (201, y, 9), (3.7, 1, width), rng.choice(("dripstone_block", "granite", "dripstone_block"))
        )
        if y % 5 == 0:
            s.set(197, y, 9, "shroomlight")
            s.set(201, y, 4, "dark_prismarine")
            s.set(202, y + 1, 4, GREEN)


def _sanctum(s, rng, bed, vault):
    # The level darkens as the river vanishes behind. Sparse cool light, two
    # broken, half-sunk ruins and a last pale gateway mark the sealed exit.
    for (x, z), top in vault.items():
        if not 207 <= x <= 234:
            continue
        bottom = bed[x, z]
        wave = sin(z * 0.5 + x * 0.25) + sin(z * 0.22 - x * 0.37)
        if wave > 1.22:
            s.set(x, bottom, z, "sculk" if wave < 1.7 else "warped_wart_block")
            if wave > 1.69 and rng.randrange(4) == 0:
                s.set(x, bottom, z, GREEN)
                s.set(x, bottom + 1, z, "cyan_stained_glass")
        if top - bottom > 8 and rng.random() < 0.014:
            drop = rng.randint(1, 4)
            s.box(x, top - drop, z, x, top - 1, z, "chain[axis=y]")
            s.set(x, top - drop - 1, z, "soul_lantern[hanging=true]")
    for x, y, z, r in [(212, -4, -10, 9), (221, 1, -8, 8), (230, 6, -2, 6)]:
        for sign in (-1, 1):
            zz = z + sign * r
            low = bed[x, zz]
            high = y + r - 3
            if low >= high:
                continue
            s.box(x - 2, low, zz - 2, x + 2, low + 3, zz + 2, "deepslate_bricks")
            s.box(x - 1, low, zz - 1, x + 1, high, zz + 1, "polished_deepslate")
            for j in range(low + 1, high - 2):
                if j % 5 == 2:
                    s.box(x - 1, j, zz - 1, x + 1, j, zz + 1, "cracked_deepslate_bricks")
                s.set(x - 1, j, zz, "dark_prismarine" if j % 4 else "cyan_stained_glass")
                s.set(x, j, zz, LAMP)
            s.box(x - 2, high - 2, zz - 2, x + 2, high, zz + 2, "deepslate_tiles")
            s.box(x - 2, high, zz - 2, x + 2, high, zz + 2, "sculk")
            s.box(x - 2, high - 1, zz - 1, x - 2, high - 1, zz + 1, "chiseled_deepslate")
            s.set(x - 2, high - 1, zz, GREEN)
            for i in range(1, r + 1):
                p = (x, high + round((r * 0.51) * sqrt(1 - ((r - i) / r) ** 2)), zz - sign * i)
                s.ellipsoid(p, (1.5, 1.45, 1.5), "deepslate_tiles")
                s.set(p[0] - 1, p[1], p[2], "dark_prismarine" if i % 2 else GREEN)
    # Lit entrance and an interior collar for a very short transition to grey.
    for dx in (-1, 0, 1):
        for a in range(-5, 6):
            for b in range(-5, 6):
                d = hypot(a, b)
                if 3.15 < d < 4.7:
                    s.set(233 + dx, 7 + a, b - 1, LAMP if dx < 0 and d < 4 else "polished_deepslate")


def _piers(s, bed):
    # Only tube anchors under rail sections receive posts. A pilot crossing
    # the river sees no structure beneath the ballistic path.
    for x, y, z in LUSH + GEODE[1:] + BOOST[1:] + LAND + DEEP[1:]:
        if bed[x, z] < y - 3:
            s.box(x, bed[x, z], z, x, y - 3, z, "create:industrial_iron_block")
            s.set(x, y - 4, z, GOLD)
            for yy in range(bed[x, z] + 1, y - 5, 6):
                s.set(x, yy, z, "waxed_oxidized_copper")


def _route(s):
    s.rail(ENTRY, "red_concrete", closed=True)
    s.rail(LUSH, "red_concrete")
    s.rail(GEODE, "light_blue_stained_glass")
    s.rail(BOOST, "orange_concrete")
    s.flight(AIR)
    s.rail(LAND, "light_blue_stained_glass")
    s.rail(DEEP, "cyan_concrete")
    s.rail(EXIT, "gray_concrete", closed=True)
    s.look((19, 8, 0), (34, 6, 4), weight=0.29, span=11)
    s.look((36, 4, -5), (45, 3, -28), weight=0.26, span=12)
    s.look((72, 0, -14), (86, 6, -10), weight=0.28, span=13)
    s.look((144, 25, 14), (157, -16, 12), weight=0.68, span=24)
    s.look((156, 24, 14), (171, 1, 14), weight=0.52, span=12)
    s.cue((17, 8, 0), (22, 8, 1), "glow")
    s.cue((34, 4, -4), (39, 5, -7), "glow")
    s.cue((39, 3, -8), (45, 0, -31), "splash")
    s.cue((45, 1, -13), (49, -3, -1), "foam")
    s.cue((53, -1, -17), (57, -3, -24), "glow")
    s.cue((76, -1, -11), (83, 1, -12), "glow")
    s.cue((85, -5, -1), (91, 1, 12), "glow")
    s.cue((96, -6, 8), (101, -2, 2), "spark")
    s.cue((121, 8, 14), (125, 11, 14), "splash")
    s.cue((142, 24, 14), (164, 10, -5), "splash")
    s.cue((157, 23, 14), (170, 5, 33), "foam")
    s.cue((169, 12, 14), (173, 7, 14), "splash")
    s.cue((181, -2, 14), (186, -4, 4), "steam")
    s.cue((194, -9, 4), (199, -5, 10), "steam")
    s.cue((209, -5, -9), (214, 0, -14), "glow")
    s.cue((219, 0, -9), (223, 2, -4), "glow")
    s.cue((228, 5, -4), (232, 7, -1), "foam")


def build(s):
    rng = Random(110619)
    _biomes(s)
    bed, vault = _cross_section(s, rng)
    _foliage(s, rng, bed, vault)
    _lagoon(s, rng)
    _geode(s, rng, bed, vault)
    _accelerator(s)
    _ravine(s, rng, bed)
    _dripstone(s, rng, bed, vault)
    _bend(s, bed, vault)
    _sanctum(s, rng, bed, vault)
    _piers(s, bed)
    _flow(s)
    _route(s)
