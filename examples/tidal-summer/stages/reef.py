"""Below the tide line. Pool islands, the brass regatta, the living galleries."""

from math import atan2, ceil, cos, floor, hypot, pi, sin, sqrt, tau
from random import Random

L = 268
W = 11
ENTRY = [(0, 11, 0), (12, 8, 0)]
# Remain below the racing pool after the diving boards. Looking through
# the wave surface a second time spoiled the single, continuous plunge.
POOL = [ENTRY[-1], (22, 7, 0), (32, 7, -2), (43, 6, -5), (55, 4, -6)]
DIVE = [POOL[-1], (67, 0, -3), (78, -6, 3), (87, -11, 12), (96, -15, 19), (108, -17, 21)]
SPORT = [
    DIVE[-1],
    (120, -17, 16),
    (130, -18, 6),
    (140, -21, -7),
    (151, -22, -16),
    (164, -20, -20),
    (176, -16, -16),
    (185, -13, -6),
    (193, -11, 7),
]
RISE = [SPORT[-1], (203, -11, 17), (214, -8, 21), (225, -4, 19), (235, 1, 12), (245, 6, 4), (256, 8, 0)]
EXIT = [RISE[-1], (L, 8, 0)]
TRACK = ENTRY + POOL[1:] + DIVE[1:] + SPORT[1:] + RISE[1:] + EXIT[1:]
PROFILE = [
    (-12, 2),
    (42, 2),
    (55, -3),
    (73, -16),
    (90, -28),
    (105, -33),
    (184, -35),
    (205, -30),
    (232, -15),
    (250, -3),
    (280, 2),
]
GOLD = "create:brass_block"
IRON = "create:industrial_iron_block"
TILE = "create_waterparked:white_pool_tiles"
LAPIS = "create_waterparked:light_blue_pool_tiles"
REEF = "create_waterparked:cyan_pool_tiles"
BORDER = "create_waterparked:wave_border_tiles"
Q = "smooth_quartz"
IVORY = "cut_sandstone"
WHITE = "white_concrete"
SEA = "light_blue_concrete"
PINE = "dark_prismarine"
AQUA = "prismarine_bricks"
BRONZE = "waxed_cut_copper"
TIN = "waxed_weathered_cut_copper"
PATINA = "waxed_oxidized_cut_copper"
BEACON = "sea_lantern"
PEARL = "pearlescent_froglight"
GLOW = "ochre_froglight"
MINT = "verdant_froglight"
CLEAR = "light_blue_stained_glass"
TEAL = "cyan_stained_glass"
LEAF = "jungle_leaves[persistent=true,distance=1]"
SAP = "oak_leaves[persistent=true,distance=1]"
WATER = "water"
BUBBLE = "bubble_column[drag=false]"


def _interp(x, seq=TRACK):
    for a, b in zip(seq, seq[1:]):
        if a[0] <= x <= b[0]:
            t = (x - a[0]) / (b[0] - a[0])
            return tuple(i + (j - i) * t for i, j in zip(a[1:], b[1:]))
    return seq[0][1:] if x <= seq[0][0] else seq[-1][1:]


def _orient(x):
    y, z = _interp(x)
    y1, z1 = _interp(x - 3)
    y2, z2 = _interp(x + 3)
    yaw = atan2(z2 - z1, 6)
    pitch = atan2(y2 - y1, hypot(z2 - z1, 6))
    tx, ty, tz = cos(yaw) * cos(pitch), sin(pitch), sin(yaw) * cos(pitch)
    ux, uy, uz = -cos(yaw) * sin(pitch), cos(pitch), -sin(yaw) * sin(pitch)
    rx, rz = -sin(yaw), cos(yaw)
    return (x, y, z), (tx, ty, tz), (ux, uy, uz), (rx, 0, rz)


def _drum(s, x, z, low, high, r, block):
    for dx in range(-floor(r), floor(r) + 1):
        dz = floor(sqrt(r * r - dx * dx))
        s.box(x + dx, low, z - dz, x + dx, high, z + dz, block)


def _rim(s, x, y, z, r, block, w=0.98):
    for a in range(-ceil(r), ceil(r) + 1):
        for b in range(-ceil(r), ceil(r) + 1):
            if r - w < hypot(a, b) <= r:
                s.set(x + a, y, z + b, block)


def _line(s, a, b, block, thickness=0.0):
    s.line(a, b, block, radius=thickness)


def _seabed(s, rng):
    s.biome(-12, -60, -100, 280, 94, 100, "warm_ocean")
    s.box(-12, -60, -98, 280, -46, 98, "stone")
    s.box(-12, -45, -98, 280, W, 98, WATER)
    bed = {}
    for x in range(-12, 281):
        ref = _interp(x, PROFILE)[0]
        path_height, path_z = _interp(x)
        for z in range(-98, 99):
            wave = sin(x * 0.16 + z * 0.21) + sin(z * 0.31 - x * 0.18) + 0.43 * sin(z * 0.69 + x * 0.51)
            wave2 = cos(z * 0.12 - 0.072 * x) + sin(z * 0.21 + 0.16 * x)
            arena = ((x - 145) / 65) ** 2 + (z / 35) ** 2
            if x < 66 and abs(z) < 31:
                bottom = round(ref)
                cap = LAPIS if abs(z) < 23 else REEF
            elif arena <= 1:
                bottom = -34
                cap = AQUA
            else:
                # Sloping banks beyond the aquarium; island edges frame both
                # exposed ends without leaving any free sides to the water.
                factor = min(1.0, max(0.0, (abs(z) - 27) * 0.09))
                bottom = round(ref + 1.34 * wave + factor * (4 * wave2 - 7) + rng.uniform(-0.51, 0.51))
                bottom = max(-44, min(bottom, round(path_height - 6)))
                cap = IVORY if wave2 > 0.4 else ("prismarine" if wave > -0.8 else "clay")
            edge = min(x + 12, 280 - x, 98 - abs(z))
            ridge = round((14 - edge) * 2.8 + 3 * wave2 + wave - 5)
            if edge < 22 and (abs(z) > 60 or edge < 10) and bottom < ridge:
                bottom = ridge
                cap = "sandstone" if bottom <= W + 2 else "andesite"
            if edge <= 1:
                bottom = max(W + 1, bottom)
            bed[x, z] = bottom
            s.box(x, -45, z, x, bottom, z, "sandstone" if cap in (IVORY, TILE, REEF, LAPIS) else "stone")
            s.set(x, bottom, z, cap)
            if bottom > W and abs(z) > 55:
                s.set(x, bottom, z, "grass_block" if wave > 0 else "moss_block")
    return bed


def _lanes(s, bed):
    # A shallow tiled racing pool empties into an unswerving, inlaid sprint lane.
    for x in range(-2, 84):
        z0 = round(_interp(x)[1])
        for dz in range(-24, 25):
            z = z0 + dz
            b = bed[x, z]
            if x > 61 and abs(dz) > 16:
                continue
            tile = LAPIS if abs(dz) % 6 else REEF
            if dz % 6 in (2, 3, 4) and (x - 4) % 17 in (0, 1):
                tile = TILE if dz % 6 != 3 else BEACON
            if abs(dz) in (3, 9, 15, 21):
                tile = BEACON if x % 5 == 0 else ("blue_concrete" if x % 5 == 1 else TILE)
            if 12 <= x <= 16 and abs(dz) <= 15 and x - 12 == abs(dz) % 5:
                tile = GLOW
            s.set(x, b, z, tile)
        for d in (-1, 1):
            for offset in (4, 10, 16):
                z = z0 + d * offset
                if x <= 53 and x >= 8 and abs(z) < 29:
                    c = "orange" if offset == 4 else "cyan" if offset == 10 else "blue"
                    color = c if (x % 6 in (0, 1, 2, 3)) else "white"
                    s.set(x, W, z, color + "_concrete")
                    if x % 9 == 2:
                        s.set(x, W - 1, z, BEACON)
    # The end wall is open only over the descent. The glass nose of the return
    # portal remains in water and the approach is lit all the way to the join.
    for x in range(242, 271):
        _, z0 = _interp(x)
        for dz in range(-17, 18):
            z = round(z0) + dz
            cap = BEACON if dz % 6 == 0 and x % 5 == 0 else TILE if dz % 6 == 0 else REEF
            s.set(x, bed[x, z], z, cap)


def _palm(s, x, y, z, lean):
    trunk = "jungle_log"
    s.box(x, y, z, x, y + 3, z, trunk)
    s.box(x + lean, y + 3, z, x + lean, y + 6, z, trunk)
    s.box(x + 2 * lean, y + 6, z, x + 2 * lean, y + 8, z, trunk)
    x += lean * 2
    for i in range(8):
        a = i * pi / 4
        size = 5 - (i % 2)
        for d in range(1, size + 1):
            u, v = round(x + d * cos(a)), round(z + d * sin(a))
            h = y + 10 - round(((d - 2) * 0.51) ** 2)
            s.set(u, h, v, LEAF if i % 2 else SAP)
            if 1 < d < 4:
                s.set(u, h - 1, v, LEAF)
            if d == 1:
                s.set(u, y + 8, v, "brown_terracotta")
    s.set(x, y + 9, z, LEAF)
    s.set(x, y + 10, z, SAP)


def _spectators(s, rng):
    for sign in (-1, 1):
        x, z = (32, -27) if sign < 0 else (38, 21)
        dye = "orange" if sign < 0 else "cyan"
        for dx in range(-17, 18):
            for dv in range(-13, 14):
                rr = (dx / 17) ** 2 + (dv / 13) ** 2
                if rr > 1:
                    continue
                yy = 12 if rr < 0.95 else 11
                u, v = x + dx, z + dv * sign
                s.box(u, -5, v, u, yy - 2, v, IVORY)
                s.set(u, yy - 1, v, BORDER if rr > 0.79 else Q)
                s.set(u, yy, v, TILE if rr > 0.79 else Q)
                if rr > 0.9 and round(atan2(dv, dx) * 7) % 5 == 0:
                    s.set(u, yy - 1, v, BEACON)
        for row in range(5):
            h = 13 + row
            for dx in range(-12, 13):
                pad = round(0.024 * dx * dx)
                xx = x + dx
                zz = z + sign * (row * 2 - 6 - pad)
                s.box(xx, 12, zz, xx, h, zz + sign, Q)
                if abs(dx) % 6:
                    color = dye if (row + abs(dx) // 6) % 3 else "yellow"
                    s.set(xx, h, zz + sign, color + "_concrete")
                else:
                    s.set(
                        xx, h, zz, "smooth_quartz_stairs[facing=" + ("south" if sign > 0 else "north") + "]"
                    )
                if abs(dx) in (0, 6, 12):
                    s.set(xx, h, zz + sign, BEACON)
            for dx in (-10, -7, -4, -1, 2, 4, 8, 10):
                if (row * 7 + dx * 3) % 5 > 1:
                    continue
                xx = x + dx
                zz = z + sign * (row * 2 - 5 - round(0.024 * dx * dx))
                s.npc((xx, h + 1, zz), 0 if sign < 0 else 180, "guest")
        # Raked, scalloped sunshade and its outer frame. The middle is open
        # above the fans and the wet edge glows from below.
        for dx in (-12, -4, 4, 12):
            xx, zz = x + dx, z + sign * (4 - round(0.024 * dx * dx))
            s.box(xx, 12, zz, xx, 23, zz, Q)
            s.set(xx, 21, zz, GOLD)
            s.set(xx, 23, zz, GLOW)
            _line(s, (xx, 22, zz), (xx, 22, zz - 7 * sign), TIN)
        for dx in range(-13, 14):
            for r in range(-3, 7):
                xx, zz = x + dx, z + sign * (r - round(0.024 * dx * dx))
                h = 23 + round(0.035 * (r + 2) ** 2 + cos((dx - 1) * pi / 4) * 0.58)
                col = "white" if dx % 4 in (0, 1) else dye
                s.set(xx, h, zz, col + "_wool")
                if r == -3:
                    s.set(xx, h - 1, zz, col + "_wool")
        for dx in (-14, 14):
            _palm(s, x + dx, 13, z + sign * 2, 1 if dx > 0 else -1)
        for dx in (-7, 5):
            xx, zz = x + dx, z - sign * 10
            s.box(xx - 1, 12, zz, xx + 1, 13, zz, Q)
            s.set(xx, 13, zz, GOLD)
            s.set(xx, 14, zz, BEACON)
        s.npc((x, 13, z - sign * 10), 0 if sign < 0 else 180, "lifeguard")
    for x, z, lean in [(16, 24, -1), (45, -29, 1), (55, 19, 1), (12, -24, -1)]:
        _drum(s, x, z, -4, 10, 5, IVORY)
        s.disc(x, 11, z, 4, "grass_block")
        _palm(s, x, 12, z, lean)


def _aqueduct(s):
    for x in (5, 61, 252, 263):
        y, z = map(round, _interp(x))
        r = 7
        for v in range(-r, r + 1):
            for h in range(-r, r + 1):
                radius = hypot(v, h)
                if r - 1.7 < radius <= r:
                    mat = GOLD if abs(v) == abs(h) else (BEACON if v * h == 0 else PATINA)
                    s.box(x - 1, y + h, z + v, x + 1, y + h, z + v, mat)
                    if radius < r - 0.7:
                        s.set(x - 1, y + h, z + v, GLOW)
        for d in (-1, 1):
            s.box(x - 1, y - 8, z + d * r, x + 1, y, z + d * r, Q)
            s.box(x - 1, y - 7, z + d * r, x + 1, y - 6, z + d * r, GOLD)
            s.box(x - 1, y + 1, z + d * r, x + 1, y + 1, z + d * r, BEACON)


def _mosaic(s, bed):
    for x in range(80, 214):
        z0 = _interp(x)[1]
        for z in range(-35, 36):
            r = hypot((x - 145) / 65, z / 35)
            if r > 1:
                continue
            a = atan2(z, x - 145)
            yy = bed[x, z]
            wave = round(abs(z - z0))
            tile = ("prismarine", "prismarine_bricks", "dark_prismarine")[
                floor((r * 26 + sin(8 * a)) * 0.5) % 3
            ]
            if wave in (3, 8, 13):
                tile = BEACON if x % 6 < 2 else Q
            if wave in (4, 9, 14):
                tile = TIN
            if 0.81 < r < 0.85 or 0.935 < r < 0.975:
                tile = GOLD if 0.81 < r < 0.85 else BEACON
            if r < 0.42:
                length = hypot(x - 145, z)
                spoke = cos(8 * a)
                if length <= 10 + spoke * 4:
                    tile = GLOW if length < 4 or spoke > 0.89 else GOLD
                elif 15.5 < length < 17.1:
                    tile = BEACON
            s.set(x, yy, z, tile)


def _glass(s):
    # Two wet galleries are held apart by nearly invisible windows. Dark ribs
    # run up from the foundations to a filigree of oxidized copper at the top.
    for d in (-1, 1):
        z = d * 35
        s.box(77, -42, z, 221, -31, z, IRON)
        s.box(77, -30, z, 221, 8, z, "cyan_stained_glass")
        s.box(77, 9, z - 1, 221, 10, z + 1, TIN)
        s.box(77, 11, z - 1, 221, 11, z + 1, GOLD)
        for x in range(77, 222):
            # A double span in front of the whale shark keeps its face and
            # gills in view throughout the bank, clear of the normal mullion.
            span = 36 if d < 0 and 131 < x < 167 else 18
            offset = (x - 131) % span
            a = 2 * offset / span - 1
            curve = sqrt(max(0, 1 - a * a))
            h = round(-4 + 11 * curve)
            b = round(-31 + 4 * (1 - curve))
            if offset == 0:
                s.box(x - 1, -40, z - 1, x + 1, 10, z + 1, PINE)
                s.box(x, -30, z - d, x, 6, z - d, GOLD)
                s.box(x, -30, z - 2 * d, x, 5, z - 2 * d, TEAL)
                for y in (-30, -25, -12, -5, 4):
                    s.box(x - 1, y, z - 1, x + 1, y + 1, z + 1, TIN)
                    s.set(x, y, z - 2 * d, BEACON)
                    s.set(x, y + 1, z - 2 * d, GOLD)
            else:
                s.box(x, h, z, x, 8, z, TEAL)
                s.box(x, h, z - d, x, h + 1, z - d, TIN)
                s.set(x, h, z - 2 * d, GOLD if offset % 3 else BEACON)
                s.box(x, -31, z, x, b, z, PINE)
                s.box(x, b, z - d, x, b + 1, z - d, PATINA)
                s.set(x, b + 1, z - d, BEACON if offset % 5 == 0 else GOLD)
                if offset == span // 2:
                    s.box(x, h - 1, z - d, x, h + 2, z - d, GOLD)
                    s.set(x, h - 2, z - d, BEACON)
        for x in range(78, 221, 4):
            s.set(x, 10, z - 2 * d, BEACON)


def _spire(s, x, z, base, top, r, scale):
    # Lit arcades and onion domes of the stadium's underwater pavilions.
    _drum(s, x, z, base, top, r, PINE)
    for yy, rr, mat in [
        (base + 2, r + 2, Q),
        (base + 3, r + 1, GOLD),
        (top - 3, r + 1, TIN),
        (top - 2, r + 1, GOLD),
        (top - 1, r + 1, Q),
        (top, r + 2, PATINA),
    ]:
        s.disc(x, yy, z, rr, mat)
    n = max(8, r * 2 + 2)
    for i in range(n):
        a = i * tau / n
        u, v = round(x + r * cos(a)), round(z + r * sin(a))
        s.box(u, base + 4, v, u, top - 4, v, Q)
        s.set(u, top - 5, v, GOLD)
        s.set(u, base + 5, v, BEACON)
        b = a + pi / n
        u, v = round(x + r * cos(b)), round(z + r * sin(b))
        s.box(u, base + 4, v, u, top - 4, v, TEAL)
        for yy in range(base + 5, top - 3, 4):
            s.set(u, yy, v, BEACON if i % 2 else GLOW)
    for j in range(scale + 1):
        t = j / scale
        dome = max(1, round((r + 1) * sqrt(1 - t * t) * (1 - 0.18 * t)))
        s.disc(x, top + j + 1, z, dome, TIN if j % 2 else PATINA)
        for i in range(8):
            a = i * pi / 4
            s.set(x + dome * cos(a), top + j + 1, z + dome * sin(a), GOLD if j % 4 else BEACON)
    s.box(x, top + scale + 1, z, x, top + scale + 4, z, GOLD)
    s.set(x, top + scale + 5, z, BEACON)


def _grandstand(s, d, x, length, low):
    # Lower terraces of the aquatic coliseum, facing into the arena.
    for u in range(-length, length + 1):
        squash = round(4 * (u / length) ** 2)
        for j in range(6):
            z = d * (19 + j * 2 - squash)
            y = low + j * 2
            s.box(x + u, -37, z, x + u, y, z + d, AQUA)
            s.set(x + u, y, z, BEACON if u % 5 == 0 else GOLD if j in (0, 5) else TIN)
            s.set(x + u, y, z + d, Q if u % 5 == 0 else PINE)
            if u % 5 == 0:
                s.set(x + u, y - 1, z, Q)


def _city(s, bed):
    _mosaic(s, bed)
    _glass(s)
    # Keep both main windows clear on the side toward which the flume banks.
    _grandstand(s, -1, 97, 16, -24)
    _grandstand(s, 1, 154, 17, -27)
    _grandstand(s, -1, 204, 16, -23)
    for x, z, top, r, h in [
        (72, -23, 0, 5, 6),
        (90, -14, -8, 4, 5),
        (110, -9, -6, 4, 5),
        (132, 23, -8, 4, 5),
        (147, 18, -10, 5, 7),
        (163, 13, -11, 5, 7),
        (194, -21, -7, 4, 5),
        (208, -12, -3, 5, 6),
        (224, -8, 0, 4, 6),
        (229, 34, 0, 4, 5),
    ]:
        _spire(s, x, z, min(-20, bed[x, z]), top, r, h)
    # An aqueduct of pale stone links the two vaulted side chapels. Three
    # points on its crest form the trident which repeats on the race gates.
    for z in range(-31, 32):
        y = round(5.5 - abs(z) * 0.18 + 2 * cos(z * 0.31))
        s.box(166, y, z, 169, y + 2, z, AQUA)
        s.set(166, y, z, GOLD if z % 3 else BEACON)
        if z % 8 == 0:
            s.box(166, y - 2, z, 169, y + 1, z, TIN)
            s.set(166, y - 3, z, BEACON)
    for z in (-30, 30):
        s.box(166, -35, z - 1, 169, 3, z + 1, Q)
        s.box(166, -4, z - 1, 169, -1, z + 1, GOLD)
        s.box(165, -30, z, 165, -3, z, BEACON)
    # Heraldic mark inset on the face of the viaduct, entirely above the rider.
    s.box(165, -8, 0, 166, 8, 0, GOLD)
    s.box(165, -5, -5, 166, -4, 5, GOLD)
    for z in (-5, 5):
        s.box(165, -5, z, 166, 4, z, GOLD)
        s.box(165, 3, z - 1, 166, 3, z + 1, GLOW)
        s.set(165, 5, z, BEACON)
    s.box(165, 6, -1, 166, 6, 1, GLOW)
    s.set(165, 9, 0, BEACON)


def _race_ring(s, bed, x, r, dye, n):
    # A thick mechanical ring is sampled in the normal plane of the spline.
    # This keeps the light strip in one piece through yaw and pitch changes.
    p, t, u, v = _orient(x)
    y, z = round(p[1]), round(p[2])
    reach = ceil(r + 3)
    for xx in range(x - reach, x + reach + 1):
        for yy in range(y - reach, y + reach + 1):
            for zz in range(z - reach, z + reach + 1):
                ax, ay, az = xx - p[0], yy - p[1], zz - p[2]
                f = ax * t[0] + ay * t[1] + az * t[2]
                if abs(f) > 1.35:
                    continue
                h = ax * u[0] + ay * u[1] + az * u[2]
                w = ax * v[0] + az * v[2]
                d = hypot(h, w)
                if d < r - 1.15 or d > r + 1.4:
                    continue
                a = atan2(h, w)
                tooth = abs(sin(a * 6))
                if tooth < 0.35:
                    mat = GOLD if f < 0.45 else BRONZE
                    if d >= r + 0.3 and f < -0.7:
                        mat = GLOW
                elif d < r - 0.32:
                    mat = BEACON if f < 0.4 else CLEAR
                elif d > r + 0.58:
                    mat = IRON
                elif f < -0.4:
                    mat = dye
                else:
                    mat = PATINA
                s.set(xx, yy, zz, mat)
    # The sockets are fastened to the floor, including rings above a deep ledge.
    for side in (-1, 1):
        xx, zz = round(x + side * v[0] * r), round(p[2] + side * v[2] * r)
        base = bed[xx, zz]
        if y - 3 > base:
            s.box(xx, base, zz, xx, y - 2, zz, IRON)
            s.set(xx, y - 3, zz, GOLD)
            s.set(xx, y - 4, zz, BEACON)
            s.box(xx - 1, base, zz - 1, xx + 1, base + 1, zz + 1, AQUA)
    marker = (round(x - u[0] * r), round(p[1] - u[1] * r), round(p[2] - u[2] * r))
    s.set(*marker, GLOW if n % 2 else PEARL)
    s.cue((x - 3, y, z), (x, y + 2, z), "bubbles")


def _tournament(s, bed):
    for i, (x, r, color) in enumerate(
        [
            (70, 6.3, "orange_concrete"),
            (84, 7.4, "orange_concrete"),
            (104, 7.1, "yellow_concrete"),
            (124, 6.6, "yellow_concrete"),
            (136, 6.5, "light_blue_concrete"),
            (145, 6.6, "light_blue_concrete"),
            (164, 7.8, "light_blue_concrete"),
            (179, 7.1, "white_concrete"),
            (195, 7.7, "white_concrete"),
            (211, 6.7, "pink_concrete"),
            (226, 6.9, "pink_concrete"),
            (239, 5.6, "yellow_concrete"),
        ]
    ):
        _race_ring(s, bed, x, r, color, i)
    for x, y, z in TRACK:
        b = bed[x, z]
        if b < y - 3:
            s.box(x, b, z, x, y - 3, z, TIN)
            s.set(x, y - 4, z, GOLD)
            s.set(x, y - 5, z, BEACON)
            s.set(x, b + 1, z, BEACON)


def _jelly(s, x, y, z, r, variant):
    # A luminous bell of translucent glass with four curling feeding arms.
    shell, fringe, core = (
        ("pink_stained_glass", "magenta_stained_glass", PEARL),
        (CLEAR, TEAL, BEACON),
        ("yellow_stained_glass", "orange_stained_glass", GLOW),
    )[variant % 3]
    for dx in range(-r, r + 1):
        for dz in range(-r, r + 1):
            d = hypot(dx, dz)
            if d > r:
                continue
            a = atan2(dz, dx)
            h = round(0.72 * sqrt(r * r - d * d))
            ridge = abs(sin(5 * a)) < 0.22
            s.set(x + dx, y + h, z + dz, fringe if ridge else shell)
            if d > r - 1:
                s.box(x + dx, y - 1, z + dz, x + dx, y + h, z + dz, shell)
                if ridge:
                    s.set(x + dx, y - 2, z + dz, core)
            elif d < r * 0.72 and ridge:
                s.set(x + dx, y + h - 1, z + dz, core if d > r * 0.42 else shell)
    s.ellipsoid((x, y + 1, z), (r * 0.42, 2, r * 0.42), core)
    for j in range(9):
        a = j * tau / 9
        for i in range(3, 3 + r * 2 + j % 4):
            u = round(x + (r * 0.61 + 1.47 * sin(i * 0.43 + j)) * cos(a))
            v = round(z + (r * 0.61 + 1.47 * sin(i * 0.43 + j)) * sin(a))
            s.set(u, y + 1 - i, v, core if i % 7 == j % 7 else (shell if j % 2 else fringe))
    for i in range(r * 2 + 1):
        s.disc(x + 1.1 * sin(i * 0.45), y - i, z + 1.1 * cos(i * 0.45), 1.36, fringe if i % 4 else core)


def _shark(s, x, y, z):
    # Long, round-nosed whale shark travelling by the north wall. The white
    # underside, spotted flank and crescent tail face the arena.
    back = "blue_terracotta"
    flank = "cyan_terracotta"
    under = "white_terracotta"
    for i in range(-16, 18):
        t = (i + 16) / 33
        k = (0.65 + 0.35 * sin(min(t * 4, pi * 0.5))) * (1 - t**1.45) + 0.12
        if i in (-16, -15):
            k = 0.54 if i == -16 else 0.8
        h, r = 5.3 * k, 6.7 * k
        py, pz = y + 0.69 * sin(i * 0.21), z + 1.86 * sin(i * 0.17)
        for dh in range(-ceil(h), ceil(h) + 1):
            for dv in range(-ceil(r), ceil(r) + 1):
                if (dh / h) ** 2 + (dv / r) ** 2 > 1:
                    continue
                shade = under if dh < -h * 0.34 else (flank if dh < h * 0.48 else back)
                if dh >= 0 and i % 4 in (0, 1) and (dh + dv + i // 4) % 4 == 0:
                    shade = "light_gray_concrete" if i % 4 else "white_concrete"
                s.set(x + i, py + dh, pz + dv, shade)
    for d in (-1, 1):
        # Paired gills, a dark eye and a pale catchlight.
        s.set(x - 13, y, z - 1 + 6 * d, "black_concrete")
        s.set(x - 12, y + 1, z - 1 + 6 * d, BEACON)
        for i in (-9, -7, -5):
            s.box(x + i, y - 1, z - 2 + 6 * d, x + i, y + 1, z - 2 + 6 * d, "gray_terracotta")
        for i in range(10):
            for j in range(-max(0, 4 - i // 2), max(0, 4 - i // 2) + 1):
                s.set(x - 3 + round(i * 0.67) + j, y - 2 - i // 4, z - 1 + (4 + i) * d, back)
    # Broad mouth on the front-facing side.
    s.box(x - 16, y - 1, z - 3, x - 16, y - 1, z + 2, "black_terracotta")
    for i in range(7):
        width = 4 - i // 2
        s.box(x + 1 + i - width, y + 3 + i, z, x + 1 + i + width, y + 3 + i, z, back)
    for j in range(-7, 11):
        k = abs(j) // 2
        w = max(0, 3 - abs(j) // 3)
        s.box(x + 17 + k - w, y + j, z, x + 17 + k + w, y + j, z, flank if j < 0 else back)


def _shoal(s, rng, x, y, z, side, n):
    # Tiny chevrons of gold and white against the deeper side of the glass.
    for i in range(n):
        u = x + (i % 4) * 5 + (i // 4) % 2 * 2
        v = z + (i // 4) * 3 * side
        h = y + round(sin(i * 2.1) * 2) + rng.randint(-1, 1)
        col = ("orange_concrete", "yellow_concrete", "pink_concrete", "white_concrete")[i % 4]
        s.set(u, h, v, col)
        s.set(u + 1, h, v, GLOW if i % 3 == 0 else WHITE)
        s.set(u + 2, h + 1, v, col)
        s.set(u + 2, h - 1, v, col)


def _coral(s, rng, x, y, z, height, kind):
    main = kind + "_coral_block"
    accent = kind + "_coral[waterlogged=true]"
    s.box(x, y, z, x, y + height, z, main)
    for i, (a, b) in enumerate(((1, 0), (-1, 0), (0, 1), (0, -1))):
        length = rng.randint(1, 3)
        h = y + rng.randint(1, height - 1)
        u, v = x + a * length, z + b * length
        s.box(x, h, z, u, h, v, main)
        s.box(u, h, v, u, h + length, v, main)
        if s.get(u, h + length + 1, v) == WATER:
            s.set(u, h + length + 1, v, accent)
        if i % 2 == 1 and s.get(u, h - 1, v) == WATER:
            s.set(u, h - 1, v, rng.choice((MINT, PEARL, BEACON)))
    if s.get(x, y + height + 1, z) == WATER:
        s.set(x, y + height + 1, z, accent)


def _gardens(s, rng, bed):
    for (x, z), bottom in bed.items():
        if x < 46 or x > 252 or abs(z) > 75 or bottom >= 4:
            continue
        if 77 <= x <= 221 and abs(z) < 40:
            continue
        if abs(z - _interp(x)[1]) < 12:
            continue
        chance = rng.random()
        if chance < 0.028 and s.get(x, bottom + 1, z) == WATER:
            kind = rng.choice(("tube", "brain", "bubble", "fire", "horn"))
            _coral(s, rng, x, bottom, z, min(W - bottom - 3, rng.randint(3, 8)), kind)
        elif chance < 0.095 and s.get(x, bottom + 1, z) == WATER:
            s.set(x, bottom + 1, z, "seagrass")
        elif chance < 0.108:
            k = bottom + 1
            while k < W and s.get(x, k, z) == WATER and k < bottom + 17:
                k += 1
            if k >= bottom + 5:
                h = rng.randint(bottom + 4, k - 1)
                s.box(x, bottom + 1, z, x, h - 1, z, "kelp_plant")
                s.set(x, h, z, "kelp[age=25]")
        elif chance < 0.117 and s.get(x, bottom + 1, z) == WATER:
            s.set(x, bottom + 1, z, "sea_pickle[pickles=4,waterlogged=true]")
    # The rings have their own low beds so the only tall shapes on this side
    # of the glazing are the athletes and brass instrument towers.
    for x, z in [
        (83, 22),
        (94, 9),
        (107, 29),
        (118, 3),
        (126, -7),
        (136, -18),
        (148, -26),
        (158, -5),
        (168, -28),
        (177, -3),
        (184, 9),
        (207, 26),
        (220, 10),
        (226, 28),
        (232, 20),
        (239, 0),
    ]:
        y = bed[x, z]
        if s.get(x, y + 3, z) == WATER:
            _coral(s, rng, x, y, z, 4, rng.choice(("brain", "fire", "horn", "bubble")))
    _shark(s, 167, -13, -47)
    for x, y, z, r, c in [
        (94, -10, 44, 6, 1),
        (113, -10, 45, 8, 0),
        (123, -4, 41, 4, 2),
        (129, -14, -45, 6, 1),
        (142, -8, -44, 4, 0),
        (193, -5, -49, 4, 0),
        (195, -5, 44, 6, 2),
        (204, -11, 44, 8, 1),
        (215, -7, 47, 5, 0),
    ]:
        _jelly(s, x, y, z, r, c)
    _shoal(s, rng, 91, -20, 38, 1, 9)
    _shoal(s, rng, 142, -22, -39, -1, 10)
    _shoal(s, rng, 194, -14, 38, 1, 8)


def _bubbles(s, bed):
    # Only use complete columns of source water, with a physical soul-sand
    # base. Splitting a column at a ring would spill water into the glass.
    for x, delta in [
        (52, 5),
        (59, -5),
        (75, 7),
        (78, -7),
        (92, 6),
        (98, -7),
        (112, 6),
        (115, -6),
        (128, -9),
        (134, 9),
        (142, -9),
        (147, 9),
        (156, 7),
        (159, -7),
        (170, 8),
        (174, -7),
        (187, 11),
        (191, -11),
        (199, 7),
        (202, -7),
        (217, 6),
        (224, -6),
        (231, 7),
        (246, -5),
    ]:
        y, z0 = _interp(x)
        z = round(z0) + delta
        for dx, dz in [(0, 0), (-1, 0), (1, 0), (0, 1), (0, -1)]:
            a, b = x + dx, z + dz
            bottom = bed[a, b]
            if bottom >= y - 4 or any(s.get(a, j, b) != WATER for j in range(bottom + 1, W + 1)):
                continue
            s.set(a, bottom, b, "soul_sand")
            s.box(a, bottom + 1, b, a, W, b, BUBBLE)
            for da, db in [(1, 0), (0, 1), (-1, 0), (0, -1)]:
                if bed[a + da, b + db] == bottom and s.get(a + da, bottom, b + db) != "soul_sand":
                    s.set(a + da, bottom, b + db, BEACON)
            break


def _swimmers(s):
    # Short legs, paired on opposite sides of the camera. Each leg clears both
    # the hoops and the supporting frame; turns are hidden behind the next gate.
    def clear(a, b):
        for i in range(51):
            x, y, z = (u + (v - u) * i / 50 for u, v in zip(a, b))
            for xx in range(floor(x), ceil(x) + 1):
                for zz in range(floor(z), ceil(z) + 1):
                    for yy in (floor(y), ceil(y), ceil(y) + 1):
                        if s.get(xx, yy, zz) not in (WATER, BUBBLE):
                            return False
            h, w = _interp(x)
            if hypot(z - w, y - h) < 2.86:
                return False
        return True

    def position(x, side, d, h):
        (xx, y, z), _, _, v = _orient(x)
        return round(x + side * d * v[0]), round(y + h), round(z + side * d * v[2])

    for i, (a, b) in enumerate(
        [
            (45, 59),
            (63, 77),
            (88, 101),
            (115, 130),
            (136, 149),
            (158, 173),
            (181, 195),
            (202, 216),
            (222, 235),
        ]
    ):
        for d in (-1, 1):
            if d > 0 and i in (0, 2, 5):
                continue
            for k in range(12):
                off = 3.5 + 0.35 * (k // 3)
                h = (0.4, 1.3, -0.6)[k % 3]
                start = position(a, d, off, h)
                end = position(b, d, off, h)
                if clear(start, end):
                    yaw = atan2(start[0] - end[0], end[2] - start[2]) * 180 / pi
                    s.npc(start, round(yaw, 1), "swimmer", end, 4.4 + (i % 3) * 0.56 + d * 0.12)
                    break
    # Overtake a second heat just below the floating orange lane markers.
    for dz in (-8, -4, 4, 8):
        a = (16, 7, dz)
        b = (44, 6, dz - 5)
        assert clear(a, b), (a, b)
        s.npc(a, -90, "relay", b, 7.5 + 0.065 * dz)
    for a, b in [
        ((59, 5, 8), (78, -2, 16)),
        ((102, -7, 26), (118, -9, 26)),
        ((180, -10, 20), (193, -7, 27)),
        ((214, -1, 13), (234, 5, 1)),
    ]:
        if clear(a, b):
            s.npc(a, round(atan2(a[0] - b[0], b[2] - a[2]) * 180 / pi, 1), "dolphin", b, 6.5)


def _sunshade(s):
    # Overlapping louvres shade the finish from the distant cliff while
    # admitting shafts of zenith light above the ascent. Their undersides
    # follow the scallop of a shell, with a pearl at each end of every rib.
    for i, x in enumerate(range(203, 274, 5)):
        for z in range(-42, 47):
            high = round(14 + 5 * cos((z - 2) * pi / 91))
            edge = GOLD if i % 3 == 0 else Q
            s.box(x, high, z, x, high + 10, z, TIN if i % 2 else PATINA)
            s.set(x, high, z, edge)
            s.set(x, high + 1, z, PINE)
            s.set(x, high + 10, z, GOLD)
            if (z - 2) % 7 == 0:
                s.set(x, high, z, BEACON)
            if z in (-42, 46):
                s.box(x, -36, z, x, high, z, Q)
                for y in (0, 10, high - 2):
                    s.set(x, y, z, GOLD)
        if i % 3 == 0:
            for z in (-41, 45):
                s.box(x, 13, z, x, 15, z, BEACON)
    for z in (-42, 46):
        s.box(202, 5, z, 274, 13, z, AQUA)
        for x in range(203, 274, 5):
            s.box(x, 5, z, x, 13, z, PINE)
            s.set(x, 6, z, BEACON)
            s.set(x, 12, z, GOLD)
            s.box(x + 1, 5, z, x + 3, 5, z, TIN)
        s.box(202, 14, z, 274, 14, z, PINE)
        s.box(202, 15, z, 274, 15, z, GOLD)


def _route(s):
    s.rail(ENTRY, CLEAR, closed=True)
    s.rail(POOL, "white_concrete")
    s.rail(DIVE, CLEAR)
    s.rail(SPORT, "cyan_stained_glass")
    s.rail(RISE, CLEAR)
    s.rail(EXIT, "cyan_stained_glass", closed=True)
    s.look((24, 8, 0), (39, 7, -10), weight=0.24, span=14)
    s.look((98, -16, 20), (113, -12, 43), weight=0.42, span=14)
    s.look((152, -22, -16), (159, -13, -43), weight=0.65, span=23)
    s.look((190, -11, 2), (204, -10, 42), weight=0.35, span=15)
    s.cue((16, 8, 0), (18, 7, 4), "bubbles")
    s.cue((35, 7, -3), (41, 6, -9), "bubbles")
    s.cue((48, 9, -6), (51, 8, -6), "bubbles")
    s.cue((91, -13, 16), (95, -12, 23), "glow")
    s.cue((115, -17, 19), (121, -15, 17), "bubbles")
    s.cue((145, -22, -12), (151, -19, -18), "glow")
    s.cue((174, -17, -17), (178, -13, -12), "glow")
    s.cue((196, -11, 10), (201, -8, 17), "bubbles")
    s.cue((242, 5, 6), (247, 7, 4), "glow")
    s.cue((251, 7, 2), (255, 8, 0), "bubbles")


def build(s):
    rng = Random(7739)
    bed = _seabed(s, rng)
    _lanes(s, bed)
    _spectators(s, rng)
    _aqueduct(s)
    _city(s, bed)
    _tournament(s, bed)
    _gardens(s, rng, bed)
    _bubbles(s, bed)
    _swimmers(s)
    _sunshade(s)
    _route(s)
