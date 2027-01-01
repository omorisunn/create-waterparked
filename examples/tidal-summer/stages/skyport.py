"""Cloud Harbour, a flight between two bathing piers above a tidal lagoon.

Distances here are in local blocks. The airship, transfer machinery and
waterslide remain distinct assemblies. The scenery leaves the flight paths
open and does not simulate anything about the rider's movement.
"""

from math import atan2, cos, pi, sin, sqrt, tau
from random import Random

import numpy as np

from sky_course import ARRIVAL, GALLERY
from stages import skyship

L = 224
W = -30
MOD = "create_waterparked:"
IRON = "create:industrial_iron_block"
BRASS = "create:brass_block"
SEAM = "create:brass_casing"
MOTOR = "create:copper_casing"
COPPER = "waxed_cut_copper"
VERDE = "waxed_oxidized_cut_copper"
TIN = "waxed_weathered_cut_copper"
HULL = "dark_prismarine"
BLUE = "cyan_concrete"
AQUA = "light_blue_concrete"
WHITE = "smooth_quartz"
LINEN = "smooth_sandstone"
RED = "red_concrete"
GOLD = "yellow_concrete"
ORANGE = "orange_concrete"
CLOTH = "white_wool"
WINDOW = "cyan_stained_glass"
SKY = "light_blue_stained_glass"
LAMP = "ochre_froglight"
SEA = "sea_lantern"
OAK = "stripped_oak_wood"
DARK = "stripped_dark_oak_wood"
TEAK = "jungle_planks"
BARK = "jungle_wood"
LEAVES = "jungle_leaves[persistent=true]"
GREEN = "azalea_leaves[persistent=true]"
FLOWER = "flowering_azalea_leaves[persistent=true]"
TILE = MOD + "white_pool_tiles"
FOAM = MOD + "wave_border_tiles"
TRIM = MOD + "cyan_pool_tiles"
POST = MOD + "brass_awning_post[axis=y]"
LIGHT = MOD + "brass_pool_lamp"
RX = MOD + "brass_pool_railing[east=true,west=true]"
RZ = MOD + "brass_pool_railing[north=true,south=true]"
FLAGS = MOD + "pool_pennants[axis=x]"


def _beam(s, a, b, block):
    """Manhattan steps, including on a bias. Every joint has a bearing face."""
    n = max(abs(i-j) for i, j in zip(a, b))
    s.set(*a, block)
    first = a
    for i in range(1, n+1):
        q = tuple(round(u + (v-u)*i/n) for u, v in zip(first, b))
        for j in range(3):
            if q[j] != a[j]:
                a = a[:j] + (q[j],) + a[j+1:]
                s.set(*a, block)


def _post(s, x, z, low, high, block=IRON, r=0):
    s.box(x-r, low, z-r, x+r, high, z+r, block)
    for h in (low, high):
        s.box(x-r, h, z-r, x+r, h, z+r, SEAM)
    for h in range(high-3, low+1, -9):
        s.box(x-r, h, z-r, x+r, h, z+r, BRASS)


def _ring(s, x, y, z, r, thick, block):
    """Circular trim in a vertical plane, viewed from the approach."""
    for j in range(-r, r+1):
        k = round(sqrt(r*r-j*j))
        for t in range(-k, k+1):
            if t*t + j*j >= (r-thick)**2:
                s.set(x, y+t, z+j, block)


def _flag(s, x, y, z, h, color):
    s.box(x, y, z, x, y+h, z, POST)
    s.set(x, y+h+1, z, BRASS)
    for i, block in enumerate((color, CLOTH, color, CLOTH, color), 1):
        s.box(x+i, y+h-2+int(i>3), z, x+i, y+h, z, block)


def _palm(s, x, y, z, h=10, lean=1):
    _beam(s, (x, y, z), (x+lean, y+h, z), BARK)
    x, y = x+lean, y+h
    s.ellipsoid((x, y, z), (2, 1.7, 2), LEAVES)
    for i in range(7):
        a = i * tau / 7 + x*.7
        prev = x, y, z
        n = 4 + i%3
        for j in range(1, n+1):
            q = (x+round(j*cos(a)), y+round(1.8*sin(j*pi/n)-j*.34), z+round(j*sin(a)))
            _beam(s, prev, q, GREEN if i%3 == 1 else LEAVES)
            prev = q


def _shelf(s):
    """Continuous sea floor, tidal sand bars, limestone pinnacles, green rim."""
    s.biome(s.x0, s.y0, s.z0, s.x1, s.y1, s.z1, "warm_ocean")
    z, x = np.mgrid[s.z0:s.z1+1, s.x0:s.x1+1]
    folds = 1.6*np.sin(.21*x-.11*z) + np.sin(.27*z+.29*x) + .4*np.sin(.7*x+.4*z)
    floor = W - 13 + 3*np.sin(.07*x-.13*z) + 2*np.cos(.15*z) + folds
    edge = np.minimum.reduce((x-s.x0, s.x1-x, z-s.z0, s.z1-z))
    rim = 23 + 11*np.sin(.105*x+.053*z) + 8*np.cos(.121*z-.037*x)
    height = np.maximum(floor, W+rim - edge*1.95 + folds*1.6)
    # Vary the skyline without making the whole lagoon a circular crater.
    for u, v, a, b, peak in (
        (-14,  12, 24, 31,  35), (  1, -69, 28, 31,  37),
        ( 28,  77, 41, 32,   5), ( 34, -49, 17, 20, -21),
        ( 69, -86, 36, 27,  25), ( 85, -49, 22, 19, -12),
        (111,  59, 25, 24, -19), (143, -80, 18, 21,   6),
        (138, 144, 37, 25,  28), (184, -81, 40, 24,  -1),
        (227, 199, 35, 26,  54), (231, -68, 22, 29,  22),
        (268,  43, 17, 26,  52), (246, -39, 22, 31,  47),
        (248,   0, 15, 21,  -2),
    ):
        r = np.hypot((x-u)/a, (z-v)/b) - .04*folds
        h = peak - (peak-W+5) * np.maximum(0, r-.14)**1.6 * 1.4
        height = np.maximum(height, h + folds*1.5)
    height[edge == 0] = np.maximum(W+2, height[edge == 0])
    height = np.rint(height).astype(int)
    # Preserve the water between the two piers even under the high ramp.
    channel = (x >= 6) & (x < 230) & (np.abs(z) <= 25)
    channel |= (x >= 125) & (x < 249) & (z >= -25) & (z <= 128)
    # Carve the new terminal berth too. _place overlays non-air cells, so
    # the hillside must end behind the arcade and the pool, not in the arches.
    pier_x, _, pier_z = ARRIVAL[0]
    channel |= (np.abs(x-pier_x) <= 53) & (z >= pier_z-10) & (z <= pier_z+57)
    # The relocated spa and the water-stair under its deck.
    channel |= (x >= 82) & (x < 165) & (z >= 85) & (z <= 122)
    height[channel] = np.minimum(height[channel], np.rint(floor[channel]))
    s.box(s.x0, s.y0, s.z0, s.x1, W, s.z1, "stone")
    for y in range(int(height.min()), int(height.max())+1):
        layer = s.data[y+s.oy]
        rock = height >= y
        cap = height == y
        if y <= W:
            layer[~rock] = s.id("water")
        layer[rock] = s.id("stone")
        layer[rock & ((folds*1.6 + .61*y) % 7 < 2.5)] = s.id("andesite")
        layer[rock & ((folds - y) % 11 < 1.8)] = s.id("tuff")
        if y > W+2:
            layer[cap] = s.id("moss_block")
            layer[(height == y+1) & (folds < .8)] = s.id("dirt")
        elif y > W-5:
            layer[cap] = s.id("sandstone")
            layer[cap & (folds > 0)] = s.id(LINEN)
        else:
            layer[cap] = s.id("clay")
            layer[cap & (folds > -.7)] = s.id("prismarine")
            layer[cap & (folds > 1.1)] = s.id("prismarine_bricks")
    rng = Random(55114)
    for i in range(400):
        u, v = rng.randrange(-24, 248), rng.randrange(-104, 104)
        y = height[v+s.oz, u+s.ox]
        if abs(v) < 32 or y < W+3:
            continue
        if i % 3 == 0:
            _palm(s, u, y, v, rng.randint(7, 12), rng.choice((-2, 1, 2)))
        else:
            s.ellipsoid((u, y, v), (3, 1.6, 3), FLOWER if i%4 == 1 else GREEN)


def _sloop(s, x, z, paint):
    # Dark keel below the waterline, with the boom on the leeward side.
    for i in range(-7, 8):
        r = 2 if abs(i) < 5 else 1 if abs(i) < 7 else 0
        s.box(x+i, W, z-r, x+i, W+1, z+r, WHITE)
        s.box(x+i, W+2, z-r, x+i, W+2, z+r, paint)
        if r:
            s.box(x+i, W+2, z-r+1, x+i, W+2, z+r-1, TEAK)
    s.box(x, W+2, z, x, W+15, z, DARK)
    for side, h in ((1, 10), (-1, 7)):
        for k in range(h+1):
            length = max(1, 6 - round(k*5/h))
            for i in range(1, length+1):
                b = paint if k in (0, 1) or i == length else CLOTH
                s.set(x+i*side, W+4+k, z, b)
        s.set(x+side, W+3, z, SEAM)


def _jetty(s, x, z, length, side):
    """A finger pier and bollards from the reef to the channel."""
    h = W+2
    s.box(x-2, h-1, z, x+2, h-1, z+length*side, DARK)
    s.box(x-2, h, z, x+2, h, z+length*side, TEAK)
    for i in range(0, length+1, 6):
        for a in (x-2, x+2):
            _post(s, a, z+i*side, W-21, h+1, BARK)
            s.set(a, h+2, z+i*side, LIGHT)
    s.npc((x, h+1, z+side*2), 0, "guest", (x, h+1, z+side*(length-6)), 8)


def _beacon(s, x, z):
    """Candy-striped taper, keeper's gallery and a luminous Fresnel room."""
    for y in range(W-12, 39):
        r = 9 if y <= -6 else 7 if y < 3 else 6 if y < 16 else 5 if y < 28 else 4
        block = HULL if y < -7 else LINEN if y < 0 else RED if y%16 < 7 else WHITE
        s.disc(x, y, z, r, block)
        if y in (-6, 0, 15, 31, 38):
            s.disc(x, y, z, r+1, COPPER)
        if y >= -3 and y % 8 in (2, 3, 4):
            for dx, dz in ((0, 1), (0, -1), (1, 0), (-1, 0)):
                s.set(x+dx*r, y, z+dz*r, SKY)
                s.set(x+dx*(r-1), y, z+dz*(r-1), LAMP)
    for y, r, b in ((39, 6, SEAM), (40, 7, WHITE), (41, 7, VERDE),
                    (42, 4, BRASS), (48, 5, COPPER), (49, 6, HULL)):
        s.disc(x, y, z, r, b)
    for y in range(43, 48):
        s.disc(x, y, z, 4, SKY)
        s.disc(x, y, z, 3, LAMP)
        for sign in (-1, 1):
            s.set(x+sign*4, y, z, BRASS)
            s.set(x, y, z+sign*4, BRASS)
    for h, r in enumerate((5, 4, 4, 3, 2, 1)):
        s.disc(x, 50+h, z, r, VERDE if h < 5 else BRASS)
    _flag(s, x, 56, z, 6, RED)


def _awning(s, x, y, z, width, depth, color):
    # Arched fabric roof supported by four brass uprights.
    for u in (-width, width):
        for v in (-depth, depth):
            s.box(x+u, y, z+v, x+u, y+4, z+v, POST)
    for i in range(-width-1, width+2):
        b = CLOTH if ((i+width+1)//2) % 2 == 0 else color
        for j in range(-depth-1, depth+2):
            rise = 2 - round(2*abs(j)/(depth+1))
            s.set(x+i, y+4+rise, z+j, b)
            if abs(j) == depth+1 or i in (-width, width):
                s.set(x+i, y+3+rise, z+j, b if abs(j) > depth else DARK)


def _hangar(s, x, y, z, side, paint, thread):
    """A sister ship tied to a service gallery on the far side of its berth."""
    for (u, v, w), b in skyship.plans(paint, thread).items():
        s.set(x+u*side, y+v, z+w, b)
    # Static ferries have cabins in place of the open slide. Keep the
    # pusher propellers outside the pier and connect the two gangplanks.
    s.box(x-17, y, z-5, x+17, y, z+5, TEAK)
    for end in (-1, 1):
        for d in range(18, 22):
            r = 22-d
            s.box(x+d*end, y, z-r, x+d*end, y, z+r, VERDE)
    s.box(x-9, y+1, z-4, x+9, y+5, z+4, LINEN)
    for i in range(-8, 9):
        if i%4:
            for dz in (-1, 1):
                s.box(x+i, y+2, z+dz*4, x+i, y+4, z+dz*4, WINDOW)
                s.box(x+i, y+2, z+dz*3, x+i, y+4, z+dz*3, LAMP)
    for j in range(-3, 4):
        for dx in (-1, 1):
            s.box(x+9*dx, y+2, z+j, x+9*dx, y+4, z+j, WINDOW)
            s.box(x+8*dx, y+2, z+j, x+8*dx, y+4, z+j, LAMP)
    s.box(x-10, y+6, z-5, x+10, y+6, z+5, VERDE)
    s.box(x-8, y+7, z-2, x+8, y+7, z+2, BRASS)
    edge = z+side*14
    s.box(x-29, y-2, edge, x+29, y-1, edge+side*10, HULL)
    s.box(x-29, y, edge, x+29, y, edge+side*10, TEAK)
    for u in (-27, -14, 0, 14, 27):
        for j in (1, 9):
            _post(s, x+u, edge+side*j, W-20, y-1, IRON, 1)
        s.box(x+u-1, y-3, edge, x+u+1, y-2, edge+side*10, COPPER)
        for sign in (-1, 1):
            _beam(s, (x+u, y-11, edge+side), (x+u+sign*6, y-4, edge+side), SEAM)
        if abs(u) == 14:
            s.box(x+u-1, y, z+side*5, x+u+1, y, edge+side, TEAK)
            s.box(x+u, y+1, z+side*6, x+u, y+2, z+side*6, "air")
            _post(s, x+u, edge+side, y+1, y+21, DARK)
            _beam(s, (x+u, y+21, edge+side), (x+u, y+20, z+side*5), OAK)
            s.set(x+u, y+22, edge+side, LAMP)
    for u in (-21, 1, 21):
        _awning(s, x+u, y+1, edge+side*6, 5, 3, paint)
    for u in (-23, -11, 3, 18):
        s.npc((x+u, y+1, edge+side*2), 0 if side < 0 else 180)
    s.npc((x-20, y+1, edge+side*4), 90, "guest", (x+22, y+1, edge+side*4), 26)


def _balloon(s, x, z, mooring, basket, r, cloth, edge):
    """Tether the striped aerostats to the tops of the height gauges."""
    s.box(x, mooring, z, x, basket-1, z, POST)
    s.box(x-2, basket, z-2, x+2, basket, z+2, DARK)
    for sign in (-1, 1):
        s.box(x-2, basket+1, z+2*sign, x+2, basket+1, z+2*sign, TEAK)
        s.box(x+2*sign, basket+1, z-2, x+2*sign, basket+1, z+2, TEAK)
        for u in (-2, 2):
            s.box(x+u, basket+1, z+2*sign, x+u, basket+6, z+2*sign, POST)
    s.box(x-2, basket+6, z-2, x+2, basket+6, z+2, BRASS)
    s.disc(x, basket+5, z, 1, LAMP)
    # From a long tapered throat to a round crown, with a belt of diamonds.
    for i in range(2*r+4):
        t = i/(2*r+3)
        v = 2*t-1
        width = max(1, round(r*sqrt(1-v*v)*(1+.35*v)))
        y = basket+7+i
        for u in range(-width, width+1):
            depth = round(sqrt(width*width-u*u))
            for j in range(-depth, depth+1):
                angle = 6*atan2(j, u)/pi
                b = CLOTH if round(angle)%2 else cloth
                if abs(i-r-2) == 2 or i < 2:
                    b = edge
                if abs(i-r-2) < 2 and abs(angle-round(angle/2)*2) < .5:
                    b = edge if i != r+2 else LAMP
                s.set(x+u, y, z+j, b)
    s.disc(x, basket+10+2*r, z, 2, BRASS)


def _bathhouse(s, x, z, floors, roof):
    """A terraced limestone villa, opening towards the water."""
    y = -6
    for storey in range(floors):
        a = y+storey*6
        s.box(x-7, a, z-5, x+7, a+5, z+5, LINEN)
        for i in range(-6, 7, 3):
            s.box(x+i, a+1, z-6, x+i, a+4, z-6, WHITE)
            if i < 6:
                s.box(x+i+1, a+1, z-5, x+i+2, a+4, z-5, WINDOW)
                s.box(x+i+1, a+1, z-4, x+i+2, a+4, z-4, LAMP)
        for sign in (-1, 1):
            for j in range(-4, 5, 3):
                s.box(x+sign*7, a+1, z+j, x+sign*7, a+4, z+j+1, SKY)
                s.box(x+sign*6, a+1, z+j, x+sign*6, a+4, z+j+1, LAMP)
        s.box(x-8, a+5, z-7, x+8, a+5, z+6, WHITE)
        s.box(x-7, a+6, z-7, x+7, a+6, z-7, RX)
        for j in (-5, 4):
            s.box(x+j, a+6, z-7, x+j+2, a+6, z-7, FLOWER)
    top = y+floors*6
    for level in range(6):
        s.box(x-8, top+level, z-6+level, x+8, top+level, z+6-level, roof)
    for u in (-8, 8):
        _flag(s, x+u, top+6, z, 4, "red_wool")


def _spa(s):
    """South-facing bathhouses and the tiled outdoor pool above the ferry pier."""
    for x in (135, 146, 157, 168, 179, 190, 201):
        for z in (39, 51, 60):
            _post(s, x, z, W-20, -10, LINEN, 1)
        s.box(x-1, -13, 38, x+1, -10, 61, HULL)
    s.box(133, -10, 37, 203, -9, 62, VERDE)
    s.box(133, -8, 37, 203, -7, 62, LINEN)
    s.box(134, -7, 38, 202, -7, 61, TILE)
    s.box(147, -9, 40, 166, -7, 48, TRIM)
    s.box(148, -8, 41, 165, -7, 47, "water")
    for x in (149, 157, 164):
        s.set(x, -9, 44, SEA)
    for u in range(21):
        h = W+3+u
        s.box(172, W+1, 32+u, 174, h-1, 32+u, WHITE)
        s.box(172, h, 32+u, 174, h, 32+u, "smooth_quartz_stairs[facing=south,half=bottom]")
        s.box(172, h+1, 32+u, 174, -4, 32+u, "air")
        if h < -7:
            for i in (171, 175):
                s.box(i, h, 32+u, i, -7, 32+u, TILE)
                s.set(i, -6, 32+u, RZ)
    for x, h, b in ((142, 2, VERDE), (160, 3, COPPER), (193, 4, VERDE)):
        _bathhouse(s, x, 56, h, b)
    for x in (136, 145, 168, 181, 197):
        _palm(s, x, -6, 41, 11+x%5, 2)
    _awning(s, 189, -6, 44, 4, 3, "yellow_wool")
    s.npc((150, -6, 44), -90, "swimmer", (163, -6, 44), 12)
    s.npc((180, -6, 39), 180, "guest", (196, -6, 39), 12)
    _balloon(s, 193, 56, 24, 33, 5, "red_wool", "orange_wool")


def _walkway(s):
    """A sloping gangway joins the revolving bridge gallery to the blue liner."""
    for z in range(27, 61):
        h = 37 - sum(z >= step for step in (29, 39, 49))
        s.box(72, h-1, z, 76, h-1, z, VERDE)
        s.box(72, h, z, 76, h, z, TEAK)
        for x in (72, 76):
            s.set(x, h+1, z, RZ)
        if z%10 == 0:
            _post(s, 74, z, W-20, h-2, IRON)
            s.box(72, h-2, z, 76, h-2, z, BRASS)
            for x in (72, 76):
                s.box(x, h+1, z, x, h+3, z, POST)
                s.set(x, h+4, z, LIGHT)
    s.box(73, 38, 27, 75, 38, 27, "air")
    s.npc((74, 38, 26), 0, "guest", (74, 38, 28), 6)


def _reef_gallery(s):
    """A dry quarter-turn window through a pair of backlit reef tanks."""
    from scipy.spatial import cKDTree
    from worldbuild import cbezier, makepath

    # Sample the actual curve: the water tanks and the dry glass shoulder
    # must turn together at the handoff under the western pier.
    edges = makepath([dict(points=GALLERY, kind="rail")])
    samples = [cbezier(e["p"], e["q"], e["u"], e["v"], e["h1"], e["h2"], j/80)
               for e in edges for j in range(80)] + [GALLERY[-1]]
    centres = np.asarray(samples)[:, (0, 2)]
    station = np.r_[0, np.linalg.norm(np.diff(centres, axis=0), axis=1).cumsum()]
    grid = np.mgrid[tuple(slice(low-8, high+9) for low, high in
                          zip(centres.min(0).astype(int), centres.max(0).astype(int)))]
    cells = grid.reshape(2, -1).T
    distance, nearest = cKDTree(centres).query(cells)
    rng = Random(821)
    y = GALLERY[0][1]
    for (x, z), radius, i in zip(cells.tolist(), distance, nearest):
        if radius > 7.8:
            continue
        s.box(x, y-5, z, x, y+5, z, HULL)
        if radius > 6.65:
            continue
        at = round(station[i])
        rib = at % 8 == 0
        if radius <= 2.65:
            # A seated player's foot box extends .12 below the old
            # y-2 lamp. Keep every fitting and the keel at y-3 or lower.
            s.box(x, y-2, z, x, y+2, z, "air")
            for level in (y-3, y+3):
                block = (SEA if radius < .8 else VERDE) if rib else SKY
                s.set(x, level, z, TRIM if level < y and not rib and radius < .65 else block)
            continue
        if radius <= 3.85:
            s.box(x, y-3, z, x, y+3, z, COPPER if rib else SKY)
            if rib:
                s.set(x, y, z, LAMP)
            continue
        s.box(x, y-4, z, x, y+3, z, "water")
        s.set(x, y+4, z, SEA if (x+z) % 3 == 0 else TILE)
        if radius < 4.6 and not rib:
            continue
        block = rng.choice(("tube", "brain", "bubble", "fire", "horn")) + "_coral_block"
        top = rng.randrange(-3, 3 if radius > 5.5 else 0)
        s.box(x, y-4, z, x, y+top, z, block)


def terrain(s):
    _shelf(s)
    _beacon(s, 84, -49)
    _hangar(s, 47, 34, 43, 1, "cyan_wool", "light_blue_wool")
    _hangar(s, 175, 19, -49, -1, "blue_wool", "yellow_wool")
    for x, z, n, side in ((43, -22, 18, -1), (89, -19, 12, -1),
                          (110, 25, 24, 1), (173, 20, 12, 1), (198, -32, 24, -1)):
        _jetty(s, x, z, n, side)
    for x, z, b in ((32, -26, RED), (78, 25, BLUE), (100, 36, GOLD),
                    (136, -29, ORANGE), (159, 28, AQUA), (215, -36, RED)):
        _sloop(s, x, z, b)
    _place(s, _spa, (-48, 0, 56))
    _reef_gallery(s)


def _fixture(s, x, y, z, kind, face, size="large"):
    """The machinery pass exchanges the centre of this plinth for a pump."""
    r = 0 if size == "medium" else 1
    s.box(x-r, y-1, z-r, x+r, y-1, z+r, SEAM)
    s.box(x-r, y, z-r, x+r, y, z+r, "air")
    s.fixture(x, y, z, kind+"_"+size, face)


def _gate(s, x, y, z, r, clear, body):
    """A transverse barrel rib with an open soffit."""
    for side in (-1, 1):
        _post(s, x, z+r*side, y, y+clear, body)
    for v in range(-r, r+1):
        h = y + clear + round(.62*sqrt(r*r-v*v))
        soffit = h-2 if abs(v) == r-1 else h-1
        s.box(x, soffit, z+v, x, h+1, z+v, body)
        s.set(x, h, z+v, LAMP if v%4 == 0 else BRASS)


def launch(s):
    """A walkable upper concourse. Its last plank is flush with x=0."""
    for x in (-20, -10, -2):
        for z in (-10, 10):
            _post(s, x, z, W-17, 57, HULL, 1)
            for dx in (-1, 1):
                _beam(s, (x, 49, z), (x+dx*5, 56, z), COPPER)
            _beam(s, (x, 49, z), (x, 56, 0), SEAM)
        s.box(x-1, 56, -12, x+1, 57, 12, IRON)
    s.box(-24, 58, -13, -1, 58, 13, VERDE)
    s.box(-24, 59, -13, -1, 59, 13, SEAM)
    s.box(-24, 60, -13, -1, 60, 13, TEAK)
    s.box(-22, 60, -2, -1, 60, 2, OAK)
    for z in (-1, 1):
        s.box(-22, 60, z*3, -1, 60, z*3, FOAM)
        s.box(-21, 61, z*13, -1, 61, z*13, RX)
        s.box(-1, 61, z*3, -1, 61, z*12, RZ)
        for x in (-20, -14, -8, -2):
            s.set(x, 60, z*2, SEA)
            s.box(x, 61, z*12, x, 63, z*12, POST)
            s.set(x, 64, z*12, LIGHT)
        for x in (-18, -10):
            face = "south" if z < 0 else "north"
            for i in (-2, 2):
                s.set(x+i, 61, z*8, MOD+"cyan_sun_lounger[facing="+face+",backrest=reclined]")
            s.set(x, 61, z*8, MOD+"brass_cafe_table[axis=x]")
        s.box(-5, 61, z*4, -2, 61, z*4, RX)
        s.set(-2, 61, z*4, POST)
        s.set(-2, 62, z*4, LIGHT)
        _flag(s, -3, 61, z*11, 13, RED)
        s.npc((-6, 61, z*6), -60 if z < 0 else -120, "lifeguard")
        if z < 0:
            s.npc((-15, 61, -5), -90, "guest", (-9, 61, -5), 6)
        else:
            s.npc((-12, 63, 3), -90, "guest", (-17, 63, 3), 6)
    # Diffuse skylight between the copper ribs, leaving the last five metres
    # completely open so the rider sees the sea before stepping onto the lip.
    _gate(s, -2, 61, 0, 6, 3, VERDE)
    for j in (-1, 1):
        s.box(-3, 61, 5*j, -1, 61, 5*j, DARK)
        s.box(-3, 62, 5*j, -1, 62, 5*j, FLOWER)
        s.set(-2, 64, 4*j, LAMP)
    for x in range(-23, -5):
        for v in range(-11, 12):
            h = 67 + round(.62*sqrt(121-v*v))
            b = ("red_wool" if (x+1)//3%2 else CLOTH) if abs(v) > 6 else SKY
            s.set(x, h, v, b)
    for x in (-23, -17, -11, -5):
        _gate(s, x, 61, 0, 11, 6, VERDE)
    s.box(-24, 61, -13, -24, 67, 13, LINEN)
    for i in range(-9, 10, 3):
        s.box(-24, 62, i-1, -24, 65, i, WINDOW)
    for z in (-8, 8):
        s.box(-22, 64, z, -6, 64, z, FLAGS)
        s.box(-23, 61, z, -23, 64, z, POST)
        s.box(-5, 61, z, -5, 64, z, POST)
    for i in range(-17, -5, 4):
        s.box(i, 70, 0, i, 73, 0, POST)
        s.set(i, 69, 0, LIGHT)


def _base(s, x):
    """Bearing and piston load paths meet this seven-wide table at y=0."""
    start = W-19
    for h, r, b in ((W-1, 6, "andesite"), (W, 5, HULL), (W+2, 4, VERDE),
                    (-8, 3, IRON), (-6, 4, COPPER), (-2, 3, IRON), (-1, 3, SEAM)):
        s.box(x-r, start, -r, x+r, h, r, b)
        start = h+1
    for i in (-3, 3):
        for j in (-3, 3):
            _post(s, x+i, j, W+1, -2, VERDE)


def _rotor(s, x, y, z, r):
    """Raked wooden paddles and a brass boss in a copper safety ring."""
    _ring(s, x+1, y, z, r+2, 1.45, VERDE)
    _ring(s, x, y, z, r+2, 1.25, SEAM)
    for a, b in ((0, 1), (1, 0), (-1, 0), (0, -1)):
        s.box(x+2, y, z, x+2, y+a*(r+1), z+b*(r+1), IRON)
        for i in range(1, r+1):
            d = int(i > 2)
            s.set(x, y+i*a-d*b, z+i*b+d*a, RED if i == r else DARK)
            if 2 <= i < r:
                s.set(x, y+i*a, z+i*b, OAK)
    s.box(x, y-1, z-1, x+3, y+1, z+1, MOTOR)
    s.set(x-1, y, z, BRASS)
    s.set(x-2, y, z, LAMP)


def _gallery(s, x, y, sign):
    """Each moving section has its own boarding pier and height gauge."""
    z = sign * 23
    for i in (-13, 0, 13):
        _post(s, x+i, z, W-20, y-3, HULL, 1)
        for d in (-1, 1):
            _beam(s, (x+i, y-10, z), (x+i+6*d, y-3, z), COPPER)
        s.box(x+i, y-4, z-4, x+i, y-2, z+4, IRON)
    s.box(x-16, y-2, z-4, x+16, y-1, z+4, VERDE)
    s.box(x-16, y, z-4, x+16, y, z+4, TEAK)
    for j in (-4, 4):
        s.box(x-16, y+1, z+j, x+16, y+1, z+j, RX)
        for i in range(-15, 16, 5):
            s.set(x+i, y, z+j, SEA)
    _awning(s, x+4, y+1, z+sign, 6, 2, RED if x == 63 else BLUE)
    _flag(s, x+14, y+1, z+sign*3, 8, RED)
    # Tall gauges give the moving deck a fixed reference at the lip.
    gx = x-12
    s.box(gx-1, y-5, z-1, gx+1, y+11, z+1, IRON)
    for j in range(12):
        s.set(gx-2, y+j, z, WHITE if j//3%2 else RED)
        s.set(gx, y+j, z-2*sign, LAMP if j%3 == 2 else BRASS)
    s.disc(gx, y+12, z, 2, VERDE)
    s.set(gx, y+13, z, LAMP)
    for i in (-9, -6, 0, 6, 12):
        s.npc((x+i, y+1, z-sign*3), 0 if sign < 0 else 180,
              "lifeguard" if i == 6 else "guest")
    s.npc((x-7, y+1, z), -90, "guest", (x+12, y+1, z), 13)
    _fixture(s, x-5, y+1, z-3*sign, "bridge_spout",
             "south" if sign < 0 else "north", "medium")


def scaffold(s):
    # Fixed pedestal tops. The active gantries take over from y=0.
    for x, deck in ((63, 37), (107, 26)):
        _base(s, x)
        width = 23
        s.box(x-1, -6, -width, x+1, -4, width, SEAM)
        for sign in (-1, 1):
            _gallery(s, x, deck, sign)
            _beam(s, (x, -17, 0), (x, -6, sign*(width-1)), BRASS)
    _walkway(s)
    _balloon(s, 51, -23, 51, 57, 7, "orange_wool", "red_wool")
    _balloon(s, 95, 23, 40, 44, 6, "cyan_wool", "yellow_wool")
    # Paired column drums on the static approach. The vertical centreline
    # stops below the sliding hardware and its Create motor.
    for x, y in ((0, 60), (8, 58), (18, 53), (28, 46), (34, 46)):
        _post(s, x, 0, W-20, y-7, IRON, 1)
        s.box(x, y-6, 0, x, y-4, 0, SEAM)
        for sign in (-1, 1):
            _beam(s, (x, y-17, 0), (x, y-7, sign*4), COPPER)
        s.box(x, y-7, -4, x, y-7, 4, BRASS)
    for side in (-1, 1):
        s.box(26, 40, side*4, 35, 41, side*6, VERDE)
        _flag(s, 30, 42, side*6, 11, RED)
        _fixture(s, 33, 42, side*5, "bridge_spout", "west", "medium")
    for x in (23, 98):
        z, y = (27, 32) if x == 23 else (-36, 20)
        _post(s, x+2, z, W-19, y, HULL, 1)
        _rotor(s, x, y, z, 7)


def _terminal(s):
    """A sun compass on the crown of the arrivals arcade."""
    for sign in (-1, 1):
        s.ellipsoid((251, -3, sign*12), (4, 18, 10), "tuff")
        s.ellipsoid((251, 11, sign*12), (4, 5, 8), GREEN)
    for z in range(-48, 49, 16):
        _post(s, 245, z, W-16, 20, WHITE, 2)
        if z < 48:
            for x in (242, 246):
                _gate(s, x, -14, z+8, 8, 26, LINEN)
    for y, b in ((18, VERDE), (19, BRASS), (20, WHITE)):
        s.box(241, y, -51, 249, y, 51, b)
    for z in range(-50, 51):
        b = WHITE if z%4 == 0 else WINDOW
        s.box(242, 21, z, 248, 25, z, b)
        if z%4:
            s.box(243, 21, z, 247, 24, z, "air")
            s.set(245, 24, z, LAMP)
    for x in range(241, 250):
        h = 28 - abs(x-245)//2
        s.box(x, 26, -51, x, h, 51, VERDE if abs(x-245) < 4 else HULL)
    for side in (-1, 1):
        for z in (20, 36):
            r = 6 if z == 20 else 5
            for y in range(21, 34):
                s.disc(245, y, z*side, r, WHITE if y < 32 else VERDE)
            for i in range(r+1):
                s.disc(245, 34+i, z*side, r-i, COPPER)
            _flag(s, 245, 35+r, z*side, 7, RED)
            for i in range(-3, 4, 3):
                edge = 245-int(sqrt(r*r-i*i))
                s.box(edge, 24, z*side+i, edge, 29, z*side+i, WINDOW)
                s.box(edge+1, 24, z*side+i, edge+1, 29, z*side+i, LAMP)
            s.disc(245, 31, z*side, r+1, BRASS)
    for y in range(-8, 32):
        s.disc(246, y, 0, 7, LINEN if y < 28 else VERDE)
    s.box(240, 3, -7, 247, 24, 7, HULL)
    _rose(s)


def _rose(s):
    # A compass rose raised from the dark face. The white half of each
    # cardinal point catches the light. Ruby marks the point uppermost.
    cy = 15
    _ring(s, 239, cy, 0, 10, 10, HULL)
    _ring(s, 238, cy, 0, 10, 1.2, COPPER)
    _ring(s, 238, cy, 0, 9, 1.2, BRASS)
    for a, b in ((0, 1), (1, 0), (0, -1), (-1, 0)):
        for i in range(2, 6):
            s.set(238, cy+a*i-b*i, b*i+a*i, LINEN)
        for i in range(1, 8):
            for d in range(-((8-i)//3), (8-i)//3+1):
                cloth = (RED if d < 1 else ORANGE) if a == 1 else (WHITE if d < 0 else GOLD)
                s.set(238, cy+i*a-d*b, i*b+d*a, cloth)
        s.set(237, cy+a*9, b*9, SEA)
        s.set(237, cy+a*6-b*6, b*6+a*6, LAMP)
    _ring(s, 237, cy, 0, 2, 2, SEAM)
    s.set(237, cy, 0, LAMP)


def _diving_tower(s, x, side, h):
    face = "north" if side > 0 else "south"
    z = side*13
    for u in (x-1, x+1):
        _post(s, u, z, 7, h-1, WHITE)
    s.box(x-1, h-1, z, x+1, h-1, z+side*2, AQUA)
    for i in range(h-7):
        a = x+i+2
        s.box(a, 7, z, a, h-i-1, z+side, WHITE)
        s.box(a, h-i, z, a, h-i, z+side, "smooth_quartz_stairs[facing=west,half=bottom]")
    _fixture(s, x, h, z-side, "diving_platform", face, "medium")
    s.npc((x, h+.35, z-side), 180 if side > 0 else 0, "diver", (x, 7, 5*side), 6.4)


def lagoon(s):
    """A four-block-deep run-out. No guard crosses the receiving lane."""
    _terminal(s)
    for x in (194, 207, 222, 236):
        for z in (-14, 0, 14):
            _post(s, x, z, W-20, 0, IRON, 1)
        for side in (-1, 1):
            _beam(s, (x, -10, 14*side), (x, -1, 6*side), VERDE)
        s.box(x-1, 0, -17, x+1, 0, 17, SEAM)
    s.box(192, 1, -18, 238, 1, 18, VERDE)
    s.box(192, 2, -18, 238, 6, 18, TILE)
    s.box(194, 6, -11, 237, 6, 11, FOAM)
    s.box(195, 3, -10, 236, 6, 10, "water")
    for z in (-9, 9):
        s.box(196, 2, z, 235, 2, z, TRIM)
        for x in range(196, 236, 4):
            s.set(x, 2, z, SEA)
    for i in range(-7, 8):
        for j in range(-7, 8):
            if i*i+j*j <= 49:
                b = TRIM if i*i+j*j >= 31 else TILE
                if abs(i)+abs(j) <= 3 or min(abs(i), abs(j)) == 0:
                    b = GOLD if i*j else SEA
                s.set(222+i, 2, j, b)
    for x, top in ((198, 3), (205, 4), (212, 4)):
        s.box(x, 2, 0, x, top, 0, SEAM)
    for sign in (-1, 1):
        face = "north" if sign > 0 else "south"
        s.box(192, 7, sign*18, 238, 7, sign*18, RX)
        s.box(192, 7, sign*11, 192, 7, sign*17, RZ)
        s.box(193, 6, sign*15, 238, 6, sign*17, TEAK)
        for x in range(194, 237, 6):
            s.box(x, 7, sign*18, x, 9, sign*18, POST)
            s.set(x, 10, sign*18, LIGHT)
        _awning(s, 198, 7, sign*15, 3, 2, "red_wool")
        _awning(s, 232, 7, sign*15, 3, 2, "cyan_wool")
        for x in (196, 198, 200, 230, 232, 234):
            s.set(x, 7, sign*15, MOD+"yellow_sun_lounger[facing="+face+",backrest=reclined]")
        _diving_tower(s, 204, sign, 11 if sign < 0 else 13)
        # Twin pumped spillways discharge over a line of brass knees.
        x = 221
        for u in (-4, 4):
            _post(s, x+u, sign*13, 7, 15, HULL)
            _beam(s, (x+u, 10, sign*13), (x+u, 14, sign*11), BRASS)
        s.box(x-4, 14, sign*11, x+4, 15, sign*13, VERDE)
        for dx in (-3, 0, 3):
            _fixture(s, x+dx, 16, sign*11, "flume_spillway", face, "jumbo")
        for i in (213, 228):
            _fixture(s, i, 7, sign*11, "bridge_spout", face, "medium")
        s.npc((212, 7, sign*14), 180 if sign > 0 else 0, "lifeguard")
        s.npc((215, 7, sign*15), -90, "guest", (226, 7, sign*15), 8)
        s.npc((230, 7, sign*6), 90, "swimmer", (215, 7, sign*6), 14)
    s.box(238, 7, -17, 238, 7, 17, RZ)


def _place(s, build, shift, turn=0):
    """Place a complete pier, carrying its visitors and powered fixtures."""
    from geometry import rdir, rotvec, state_rot
    from stage_api import Stage
    from worldbuild import add

    src = Stage(s.name)
    build(src)
    y, z, x = np.nonzero(src.data)
    u, h, v = add(rotvec((x-src.ox, y-src.oy, z-src.oz), turn), shift)
    assert u.min() >= s.x0 and u.max() <= s.x1 and v.min() >= s.z0 and v.max() <= s.z1
    assert h.min() >= s.y0 and h.max() <= s.y1
    palette = np.array([s.id(state_rot(b, turn)) for b in src.names], np.uint16)
    s.data[h+s.oy, v+s.oz, u+s.ox] = palette[src.data[y, z, x]]

    def at(p):
        return add(rotvec(p, turn), shift) if p is not None else None
    for p, yaw, style, end, duration in src.actors:
        s.npc(at(p), yaw + 90*turn, style, at(end), duration)
    for pos, kind, face in src.fixtures:
        s.fixture(*at(pos), kind, rdir(face, turn))


def build(s):
    terrain(s)
    launch(s)
    scaffold(s)
    # Place the first receiving bell at (198,10,0) on the pier. All approach
    # hardware here is fixed to the world, across open air from the ship.
    x, y, z = ARRIVAL[0]
    _place(s, lagoon, (x, y-10, z-198), turn=1)
    skyship.build(s)
