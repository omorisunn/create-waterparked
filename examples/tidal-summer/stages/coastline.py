"""The Seaside Limited.

The tide runs under an open railway viaduct between an airport concourse
and the lido. All flumes here are spectator scenery. The ride, train, stops
and their kinetic hardware are installed separately by the course builder.
"""

from math import atan2, cos, pi, sin, sqrt, tau
from random import Random

import numpy as np

from stages.skyport import (
    AQUA, BLUE, BRASS, CLOTH, COPPER, DARK, FLOWER, FOAM, GOLD,
    GREEN, HULL, IRON, LAMP, LIGHT, LINEN, MOD, OAK, ORANGE,
    POST, RED, RX, RZ, SEA, SEAM, SKY, TEAK, TILE, TRIM, VERDE, WHITE, WINDOW,
    _awning, _beam, _fixture, _flag, _palm, _post, _ring,
)

L = 224
W = -7
NAVY = "blue_concrete"
PEARL = "white_concrete"
LEMON = "yellow_wool"
SCARLET = "red_wool"
SEAFOAM = "cyan_wool"
QUARTZ = "quartz_pillar[axis=y]"

# Pier locations, not a movement schedule. Each approaches a separate gap.
APPROACH = ((8, 52, 80), (8, 52, 68), (8, 52, 56), (8, 52, 42), (8, 52, 30),
            (8, 51, 20), (11, 50, 10), (17, 46, 3), (28, 44, 0), (35, 43, 0))
LANDING = ((145, 20, 0), (154, 17, 0), (164, 14, 3), (174, 13, 10),
           (184, 11, 8), (194, 10, 1), (202, 9, 0), (209, 9, 0))
STOPS = (97, 129)


def terrain(s):
    """A tidal channel, white sand, two headlands and a wooded mainland."""
    s.biome(s.x0, s.y0, s.z0, s.x1, s.y1, s.z1, "warm_ocean")
    z, x = np.mgrid[s.z0:s.z1+1, s.x0:s.x1+1]
    wash = 1.1*np.sin(.24*x+.16*z) + .9*np.cos(.38*x-.18*z) + .41*np.sin(.41*x+.52*z)
    edge = np.minimum.reduce((x-s.x0, s.x1-x, z-s.z0, s.z1-z))
    bottom = W-11 + wash + 2*np.sin(.12*x-.08*z)
    shore = np.maximum(-z-56, z-82) + np.cos(.06*x)*3 + wash
    land = np.maximum(shore*.69, shore*1.04-16)
    horizon = 16 + 9*np.cos(.13*x+.05*z) + 6*np.sin(.07*z) - 1.7*edge
    floor = np.maximum(bottom, W+np.maximum(land, horizon))
    for cx, cz, rx, rz, lift in (
        (-18, -33, 33, 56, 39), (-20, 64, 42, 48, 46), (37, 85, 28, 29, 23),
        (36, -90, 39, 21, 52), (143, -97, 26, 26, 47), (228, -87, 17, 26, 36),
        (191, 69, 59, 36, 11), (235, 78, 24, 33, 34), (250, -50, 23, 39, 42),
        (252, 41, 18, 33, 27),
    ):
        r = np.hypot((x-cx)/rx, (z-cz)/rz) + wash*.045
        floor = np.maximum(floor, W+lift - (lift+10)*np.maximum(0, r)**1.65)
    # A continuous spine behind the old harbour hides both the mill and its
    # undercroft. Leave a sheltered cove for the cottages and sailing club.
    crest = -46 + 4*np.cos(z*.065) + 3*np.cos(z*.118)
    ridge = 68 + 6*np.sin(z*.094) + 3*np.cos(z*.22) - 1.85*abs(x-crest)
    # Two staggered hills screen the opposite shore from the train roof.
    bluff = 53 + 4*np.cos(z*.125) + 3*np.sin(z*.2) - 2.9*abs(x-262-2*np.sin(z*.13))
    valley = 54 + 9*np.cos(x*.071) + 6*np.sin(x*.112) - 1.35*abs(z+135+6*np.sin(x*.04))
    shoulder = 47 + 4*np.sin(x*.113) - 1.65*abs(z-111+3*np.cos(x*.085)) - np.maximum(0, 100-x)
    floor = np.maximum(floor, np.maximum.reduce((ridge, bluff, valley, shoulder)) + 1.45*wash)
    # From the park the back of the northern ridge should slope down towards
    # the horizon. A vertical cut here would rise behind the observation wheel.
    floor = np.minimum(floor, W+5 + (z-s.z0)*1.73 + 1.6*wash + 3*np.cos(.058*x))
    # Two visible faces: the park looks up a wooded slope while the train
    # sees its crest above the far retaining wall of the observation wheel.
    ridge_top = 98 + 4*np.cos(x*.071) + 4*np.sin(x*.124) + 1.2*wash
    crestline = z + 145 + 4*np.sin(x*.063)
    floor = np.maximum(floor, ridge_top - abs(crestline)*np.where(crestline < 0, 2.55, 1.65))
    floor[edge == 0] = np.maximum(W+2, floor[edge == 0])
    # Leave all the arches open. No terrain lip intrudes into the water line.
    clear = (x >= 2) & (x <= 236) & (z >= -51) & (z <= 33)
    floor[clear] = bottom[clear]
    floor = np.rint(floor).astype(int)
    s.box(s.x0, s.y0, s.z0, s.x1, W, s.z1, "stone")
    granite = (x < -28) | (x > 245) | (z < -110)
    strata = .2*wash + np.sin(z*.073)*2.3
    for y in range(int(floor.min()), int(floor.max())+1):
        layer = s.data[y+s.oy]
        surface = floor == y
        solid = floor >= y
        if y <= W:
            layer[~solid] = s.id("water")
        layer[solid] = s.id("stone")
        layer[solid & ((y+wash) % 8 <= 3)] = s.id("andesite")
        layer[solid & granite & ((y+strata) % 13 < 2)] = s.id("tuff")
        layer[solid & granite & (floor < y+4) & (wash > .65)] = s.id("mossy_cobblestone")
        if y <= W-5:
            layer[surface] = s.id("prismarine")
            layer[surface & (wash > .2)] = s.id("clay")
            layer[surface & (wash < -.9)] = s.id("prismarine_bricks")
        elif y <= W+5:
            layer[surface] = s.id("sandstone")
            layer[surface & (wash > -.35)] = s.id(LINEN)
        else:
            layer[surface] = s.id("moss_block")
            layer[(floor == y+1) & (wash > -.1)] = s.id("dirt")
    _west_bay(s, floor)
    rng = Random(19215)
    for i in range(425):
        u, v = rng.randrange(-24, 247), rng.randrange(-104, 104)
        h = int(floor[v+s.oz, u+s.ox])
        if h <= W+2 or abs(v) < (83 if v > 0 else 70):
            continue
        if i % 3 == 0:
            _palm(s, u, h, v, 8+i%5, rng.choice((-2, -1, 1, 2)))
        else:
            s.ellipsoid((u, h, v), (4, 1.8, 3), GREEN if i%5 else FLOWER)


def _west_bay(s, floor):
    """A fishing village along the sightline from the observation tube."""
    rng = Random(44281)
    for i in range(900):
        x = rng.randrange(s.x0+10, s.x1-10)
        z = rng.randrange(s.z0+10, s.z1-10)
        if -20 < x < 246 and z > -105:
            continue
        y = int(floor[z+s.oz, x+s.ox])
        if y < W+6 or x > 232 and abs(z) < 24 and x < 255:
            continue
        if i % 5 == 0:
            _palm(s, x, y, z, rng.randint(5, 11), rng.randrange(-2, 3))
        else:
            s.ellipsoid((x, y, z), (3, 2.5, 3), FLOWER if i%11 == 0 else GREEN)
    # Thick stone cutwater and a covered boardwalk, just west of the bogeys.
    for x in range(-21, -7):
        s.box(x, W-14, -47, x, -3, 29, HULL if x == -8 else "stone_bricks")
        s.box(x, -2, -47, x, -2, 29, TRIM if x in (-8, -10) else TEAK)
    for z in range(-45, 30, 6):
        _post(s, -8, z, W-9, 0, DARK)
        s.set(-8, 1, z, LIGHT)
    for i, z in enumerate((-39, -25, -11, 3, 17)):
        x, h = -21, 7+(i*7)%5
        tile = (VERDE, COPPER, RED, BLUE, VERDE)[i]
        s.box(x-4, W-12, z-5, x+4, -2, z+5, HULL)
        s.box(x-4, -1, z-5, x+4, h, z+5, WHITE)
        for dy in (0, 4):
            for side in (-1, 1):
                s.box(x+4, dy, z+side*3-1, x+4, dy+1, z+side*3+1, WINDOW)
                s.box(x+5, dy-1, z+side*3-1, x+5, dy-1, z+side*3+1, tile)
        s.box(x+4, -1, z, x+4, 1, z+1, DARK)
        for j in range(-5, 6):
            level = h + (5-abs(j))//2
            s.box(x+j, level, z-6, x+j, level+1, z+6, tile)
        s.box(x-2, h, z+3, x-2, h+4, z+3, "bricks")
        _awning(s, x+7, -2, z, 2, 2, (SEAFOAM, SCARLET, LEMON)[i%3])
        if i%2 == 0:
            _palm(s, x+9, -2, z-5, 9, -1)
    for z in (-35, -8, 14):
        s.box(-7, -3, z-1, -2, -3, z+1, TEAK)
        for side in (-1, 1):
            _post(s, -2, z+side, W-11, -2, DARK)
    # A striped beacon on the ridge, visible above the train cab.
    x, z = -26, -57
    y = int(floor[z+s.oz, x+s.ox])
    for i in range(-7, 21):
        r = 5 if i < 2 else 4 if i < 11 else 3
        s.disc(x, y+i, z, r, HULL if i<1 else WHITE if i//4%2 else RED)
    s.disc(x, y+21, z, 5, VERDE)
    for dx in (-2, 2):
        for dz in (-2, 2):
            _post(s, x+dx, z+dz, y+22, y+26, BRASS)
    s.box(x-1, y+22, z-1, x+1, y+25, z+1, LAMP)
    for i in range(4):
        s.disc(x, y+27+i, z, 4-i, COPPER)
    _flag(s, x, y+31, z, 5, SCARLET)


def _windsock(s, x, y, z):
    s.box(x, y, z, x, y+8, z, POST)
    s.set(x, y+9, z, SEAM)
    for i in range(1, 11):
        b = SCARLET if (i-1)//2 % 2 == 0 else CLOTH
        if i <= 4:
            s.disc(x+i, y+8, z, 1, b)
        s.box(x+i, y+8-(i//4), z, x+i, y+9-i//5, z, b)


def _floor(s):
    s.box(-29, 50, -20, -1, 50, 20, IRON)
    s.box(-29, 51, -20, -1, 51, 20, COPPER)
    s.box(-29, 52, -20, -1, 52, 20, TILE)
    s.box(-28, 52, -2, -1, 52, 2, TEAK)
    for side in (-1, 1):
        s.box(-28, 52, 3*side, -1, 52, 3*side, TRIM)
        for x in range(-26, -1, 4):
            s.set(x, 52, 2*side, LAMP)
            s.set(x, 52, 12*side, SEA)


def launch(s):
    """The entire hall now looks across the bay onto the broadside of the train."""
    from geometry import state_rot
    from stage_api import Stage

    hall = Stage(s.name)
    _departures(hall)
    x, _, z = APPROACH[0]
    for i, block in enumerate(hall.names[1:], 1):
        ys, zs, xs = np.where(hall.data == i)
        s.data[ys, z - (xs - hall.ox) + s.oz, x + (zs - hall.oz) + s.ox] = s.id(state_rot(block, 3))

    def turn(p):
        return (x+p[2], p[1], z-p[0]) if p is not None else None
    for p, yaw, style, end, period in hall.actors:
        s.npc(turn(p), yaw-90, style, turn(end), period)


def _departures(s):
    """A copper and glass departures hall, open towards the bridge."""
    for x in (-28, -16, -4):
        for z in (-13, 13):
            _post(s, x, z, W-20, 49, HULL, 1)
            _beam(s, (x, 38, z), (x, 49, 0), BRASS)
            _beam(s, (x, 38, z), (x, 49, 20 if z > 0 else -20), SEAM)
        s.box(x-1, 48, -20, x+1, 49, 20, VERDE)
    _floor(s)
    for side in (-1, 1):
        s.box(-28, 53, 20*side, -1, 53, 20*side, RX)
        s.box(-1, 53, 3*side, -1, 53, 19*side, RZ)
        s.box(-8, 53, 4*side, -1, 53, 4*side, RX)
        # Two concave roof wings rise from the pillars to the skylight.
        for x in range(-28, -2):
            for i in range(20):
                h = 60 + round(6*((i-11)/11)**2)
                metal = x in (-28, -20, -12, -4) or i in (0, 19)
                s.box(x, h, side*i, x, h+1, side*i,
                      SEAM if metal else SKY if i < 6 else VERDE)
        for x in (-28, -20, -12, -4):
            _post(s, x, 11*side, 53, 60, QUARTZ)
            _beam(s, (x, 58, 11*side), (x, 60, 7*side), BRASS)
            _beam(s, (x, 58, 11*side), (x, 60, 15*side), BRASS)
            s.set(x, 59, 10*side, LIGHT)
        _windsock(s, -2, 53, 17*side)
        for z in (4, 9):
            s.box(-2, 53, side*z, -2, 55, side*z, POST)
            s.set(-2, 56, side*z, LIGHT)
        for x in (-25, -17, -9):
            s.box(x, 53, side*16, x+4, 53, side*16, DARK)
            s.box(x, 54, side*17, x+4, 54, side*17, OAK)
            s.box(x, 53, side*17, x+4, 53, side*17, SEAM)
            s.npc((x, 53, side*13), -90, "guest", (x+4, 53, side*13), 5.5)
        s.npc((-5, 53, side*7), -100, "lifeguard")
    for z in (-6, 6):
        _post(s, -4, z, 53, 59, QUARTZ)
        s.set(-4, 56, z, BRASS)
        s.set(-4, 57, z, AQUA)
        _beam(s, (-4, 57, z), (-4, 60, z//3), VERDE)
    s.box(-4, 59, -6, -4, 60, 6, BRASS)
    for i in (-3, 0, 3):
        s.set(-4, 59, i, SEA)
    s.box(-29, 53, -18, -29, 60, 18, LINEN)
    for z in range(-16, 17, 4):
        s.box(-29, 54, z, -29, 58, z+2, WINDOW)
    # Glazed lookout perched beyond the left wing.
    _post(s, -9, -28, W-19, 64, WHITE, 2)
    for y, r, b in ((65, 5, VERDE), (66, 6, WHITE), (67, 7, SEAM),
                    (72, 7, HULL), (73, 6, VERDE), (74, 4, WHITE)):
        s.disc(-9, y, -28, r, b)
    for y in range(68, 72):
        s.disc(-9, y, -28, 6, WINDOW)
        s.disc(-9, y, -28, 5, LAMP)
    _windsock(s, -9, 75, -28)


def _viaduct(s):
    """Leave room for the flared receiver beyond the east buffer stop."""
    posts = (*range(43, 133, 18), 136)
    for i, x in enumerate(posts):
        s.box(x-2, W-18, -3, x+2, W+2, 3, "stone_bricks")
        s.box(x-2, W+3, -3, x+2, W+4, 3, HULL)
        s.box(x-1, W+5, -2, x+1, 17, 2, LINEN)
        for z in (-2, 2):
            _post(s, x, z, W+4, 16, QUARTZ)
        s.box(x-2, 4, -3, x+2, 5, 3, COPPER)
        if x == posts[-1]:
            continue
        span = posts[i+1] - x
        for d in range(1, span):
            h = 4+round(11*sqrt(1-(2*d/span-1)**2))
            s.box(x+d, h, -1, x+d, 17, 1, WHITE)
            for z in (-2, 2):
                s.box(x+d, h-1, z, x+d, h+1, z, VERDE)
                s.set(x+d, h, z, LAMP if d in (3, 9, 15) else BRASS)
    # Thin side fascia below the moving carriage. Nothing rises beside its bogies.
    s.box(43, 17, -2, 136, 17, 2, COPPER)
    s.box(43, 18, -1, 136, 18, 1, IRON)


def restore_platform(s):
    """Reinstate the deck and bridge cap if a builder used a broad clearance cut."""
    _floor(s)
    _viaduct(s)


def _clock(s, x, y, z):
    _ring(s, x, y, z, 3, 3, HULL)
    _ring(s, x-1, y, z, 3, 1.1, BRASS)
    _ring(s, x-1, y, z, 2, 2, LAMP)
    s.box(x-2, y, z, x-2, y+2, z, DARK)
    s.box(x-2, y, z, x-2, y, z+1, DARK)


def _platform(s, cx, side, width):
    """Clear the whole loading gauge. Only a low edge faces the railway."""
    z = side*10
    for x in (cx-width+1, cx, cx+width-1):
        _post(s, x, z, W-18, 19, IRON, 1)
        _beam(s, (x, 13, z), (x, 20, 3*side), COPPER)
        _beam(s, (x, 13, z), (x, 20, 14*side), COPPER)
        s.box(x-1, 19, 3*side, x+1, 20, 14*side, VERDE)
    s.box(cx-width, 21, 3*side, cx+width, 21, 14*side, SEAM)
    s.box(cx-width, 22, 3*side, cx+width, 22, 14*side, TILE)
    s.box(cx-width, 22, 3*side, cx+width, 22, 3*side, GOLD)
    s.box(cx-width, 23, 14*side, cx+width, 23, 14*side, RX)
    for x in range(cx-width, cx+width+1):
        if (x-cx)%4 == 0:
            s.set(x, 22, side*5, SEA)
        for j in range(6, 16):
            h = 28 + abs(j-10)//2
            b = ("red_wool" if abs(j-10) >= 4 else VERDE) if x%5 else BRASS
            s.box(x, h, side*j, x, h+1, side*j, b)
    for x in (cx-width+1, cx+width-1):
        _post(s, x, side*10, 23, 28, HULL)
        s.set(x, 27, side*9, LIGHT)
    for x in (cx-4, cx+2):
        s.box(x, 23, side*11, x+2, 23, side*12, TEAK)
        s.box(x, 24, side*12, x+2, 24, side*12, DARK)
    for x in (cx-width+2, cx-2, cx+2, cx+width-2):
        s.npc((x, 23, 6*side), 180 if side > 0 else 0)
    s.npc((cx-4, 23, 8*side), -90, "guest", (cx+4, 23, 8*side), 6)
    if side > 0:
        _post(s, cx, z, 23, 32, DARK)
        _clock(s, cx, 34, z)


def stations(s):
    _viaduct(s)
    # The north side is open for broadside views of the entire express.
    for cx in STOPS:
        _platform(s, cx, 1, 9 if cx == 97 else 7)
    # The leading corner is still sweeping sideways for the last few blocks.
    s.box(88, 21, 3, 93, 22, 3, "air")
    s.box(88, 22, 4, 93, 22, 4, GOLD)
    for x in (72, 115):
        for side in (-1, 1):
            _post(s, x, side*12, W-17, 16, HULL, 1)
            s.box(x-1, 16, side*12, x+1, 17, side*2, BRASS)
            _fixture(s, x, 18, side*12, "splash_wheel", "west", "jumbo")


def _pool(s, x0, z0, x1, z1, level, depth, step=12):
    bottom = level-depth
    for x in [*range(x0+1, x1-1, step), x1-1]:
        for z in (z0+2, z1-2):
            _post(s, x, z, W-18, bottom-2, HULL, 1)
        s.box(x, bottom-2, z0, x, bottom-1, z1, SEAM)
    s.box(x0, bottom-1, z0, x1, bottom-1, z1, VERDE)
    s.box(x0, bottom, z0, x1, level, z1, TILE)
    s.box(x0, level, z0, x1, level, z1, FOAM)
    s.box(x0+1, bottom+1, z0+1, x1-1, level, z1-1, "water")
    for x in range(x0+2, x1-1, 5):
        for z in (z0+1, z1-1):
            s.set(x, bottom, z, SEA)


def _high_dive(s, x, y, side, face):
    z = 13*side
    _post(s, x, z, 7, y-1, WHITE, 1)
    for h in range(7, y):
        u = x+(y-h)+1
        s.box(u, 7, z, u, h, z+side, TRIM)
        s.box(u, h+1, z, u, h+1, z+side, "smooth_quartz_stairs[facing=west,half=bottom]")
    s.box(x-1, y-1, z-side, x+1, y-1, z+side, AQUA)
    _fixture(s, x, y, z-side, "diving_platform", face, "medium")
    s.npc((x, y+.35, z-side), 180 if side > 0 else 0, "diver", (x, 7, side*5), 6.8)


def _dolphin(s):
    """The lido's old enamel dolphin vaults over a striped life preserver."""
    for d in (-1, 1):
        _post(s, 242, d*10, W-18, 20, WHITE, 1)
        _post(s, 242, d*16, W-18, 16, HULL)
        _beam(s, (242, 16, d*16), (242, 17, d*10), BRASS)
        _flag(s, 242, 17, d*16, 8, SCARLET)
    for x in range(239, 244):
        for j in range(-12, 13):
            for k in range(-12, 13):
                r = j*j+k*k
                if not 64 <= r <= 149:
                    continue
                if x in (239, 243) and not 77 <= r <= 133:
                    continue
                a = atan2(j, k) / pi
                b = ORANGE if round(4*a)%2 else PEARL
                if abs(abs(4*a-round(4*a))-.5) < .07:
                    b = COPPER
                s.set(x, 15+j, k, b)
    # Silhouette in profile, with a swept dorsal fin, tucked flippers,
    # a tapered muzzle and a pale belly over the water.
    for j in range(-16, 18):
        t = (j+16)/33
        y = 24+round(11*sin(t*pi*.94))
        w = max(1, round(4.4*sin(pi*t)**.85))
        if j < -10:
            w = 1
        for h in range(-w, w+1):
            dx = max(0, round(.85*sqrt(w*w-h*h)))
            b = WHITE if h < -.45*w else AQUA if h < .3*w else BLUE
            s.box(241-dx, y+h, j, 241+dx, y+h, j, b)
    for i in range(7):
        s.box(240, 38+i, -4-i//2, 242, 38+i, 2-i, BLUE)
        s.box(240, 24-i//2, -16-i, 242, 24+i//2, -16-i, AQUA)
        s.box(241, 24-i, -16+i//3, 242, 24-i, -14+i//3, BLUE)
    _beam(s, (239, 33, 2), (235, 28, -3), BLUE)
    s.box(239, 29, 9, 243, 33, 12, AQUA)
    for x in (238, 244):
        s.set(x, 31, 10, HULL)
        s.set(x, 32, 10, SEA)
    _beam(s, (241, 26, 16), (241, 23, 20), AQUA)
    # An inset rising sun and two rows of waves close the far end of the
    # breakwater. They are framed by the ring as the rider hits the pool.
    s.box(247, W-20, -15, 251, 10, 15, VERDE)
    for side in (-1, 1):
        _palm(s, 248, 11, 10*side, 10, -1)
        _post(s, 245, side*13, W-18, 17, HULL)
        _beam(s, (246, 11, side*13), (243, 16, side*13), BRASS)
    for v in range(-6, 7):
        h = round(sqrt(36-v*v))
        s.box(248, 12, v, 249, 12+h, v, ORANGE)
        if abs(v) < 5:
            s.box(247, 12, v, 247, 12+round(sqrt(21-v*v)), v, GOLD)
    for j in range(-12, 13):
        for a, b in enumerate((WHITE, AQUA, BLUE)):
            h = 13-a+round(sin(.87*j+.5*a))
            s.box(247-a, 8, j, 247-a, h, j, b)
    # The sculpture is a load on the two spray piers, not a floating model.
    for d in (-1, 1):
        _beam(s, (242, 20, d*10), (242, 26, d*15), SKY)
        _beam(s, (242, 17, d*16), (242, 24, d*16), SEA)


def finish(s):
    """Four blocks of water, with all decorations out of the centre lane."""
    _dolphin(s)
    _pool(s, 198, -11, 238, 11, 6, 4)
    for sign in (-1, 1):
        face = "north" if sign > 0 else "south"
        s.box(198, 2, 12*sign, 238, 5, 18*sign, VERDE)
        s.box(198, 6, 12*sign, 238, 6, 18*sign, TEAK)
        s.box(198, 7, 18*sign, 238, 7, 18*sign, RX)
        for x in range(200, 239, 9):
            _post(s, x, 17*sign, W-17, 1, IRON, 1)
            s.box(x, 7, sign*18, x, 9, sign*18, POST)
            s.set(x, 10, sign*18, LIGHT)
        for x in (200, 213, 228):
            _fixture(s, x, 7, sign*11, "bridge_spout", face, "medium")
        _high_dive(s, 204, 10 if sign < 0 else 12, sign, face)
        _awning(s, 233, 7, sign*15, 3, 2, "yellow_wool" if sign > 0 else "red_wool")
        for x in (231, 233, 235):
            s.set(x, 7, sign*15, MOD+"cyan_sun_lounger[facing="+face+",backrest=reclined]")
        for z in (6, 7):
            s.box(199, 2, sign*z, 237, 2, sign*z, TRIM)
        for x in (216, 224):
            _post(s, x, sign*13, 7, 14, QUARTZ)
        s.box(216, 14, sign*11, 224, 14, sign*13, HULL)
        for x in (217, 220, 223):
            _fixture(s, x, 15, sign*11, "flume_spillway", face, "jumbo")
        s.npc((214, 7, sign*14), 180 if sign > 0 else 0, "lifeguard")
        s.npc((217, 7, sign*15), -90, "guest", (227, 7, sign*15), 8)
        s.npc((231, 7, sign*6), 90, "swimmer", (215, 7, sign*6), 14)


def scaffold(s, approach=APPROACH, landing=LANDING):
    """Support each fixed end without obstructing the sleepers or flying car."""
    # Offset the trusses to the left. The opposite side has a clear line
    # of sight through the glass towards the windows and bogeys of the coach.
    for i, (x, y, z) in enumerate(approach):
        if z >= 10:
            _post(s, x-4, z, W-19, y-6, IRON)
            _beam(s, (x-4, y-11, z), (x-1, y-6, z), VERDE)
            s.box(x-4, y-6, z, x, y-6, z, "createdeco:brass_support[facing=east,waterlogged=false]")
        s.box(x, y-5, z, x, y-4, z, "createdeco:industrial_iron_support[facing=up,waterlogged=false]")
        if i and z < 10:
            u, h, w = approach[i-1]
            _beam(s, (u, h-6, w-3), (x, y-6, z-3), VERDE)
            _beam(s, (u, h-6, w-3), (u, h-6, w), SEAM)
            _beam(s, (x, y-6, z-3), (x, y-6, z), SEAM)
    for i, (x, y, z) in enumerate(landing):
        top = y-(7 if i == 0 else 5 if i == 1 else 4)
        if x >= 199 and abs(z) < 11:
            s.box(x, 2, z, x, top, z, SEAM)
        else:
            _post(s, x, z, W-19, top-2, HULL, 1)
            s.box(x, top-1, z, x, top, z, SEAM)
            if i == 0:
                for side in (-1, 1):
                    _beam(s, (x, top-8, z), (x, top-3, z+side*5), COPPER)
                s.box(x, top-2, z-5, x, top-2, z+5, BRASS)


def _lateral(s, points, tint, closed):
    """A native track with its own inlet and physical posts at each joint."""
    s.rail(points, tint, r=1.48, closed=closed, ride=False, wet=True)
    for x, y, z in points:
        _post(s, x, z, W-19, y-5, IRON)
        # The first cap is replaced by the creative water pump on export.
        s.set(x, y-4, z, SEAM)


def _races(s):
    """Four staggered racing flumes drop in two waves towards the beach."""
    _pool(s, 133, -50, 155, -19, 0, 3)
    profile = ((52, 43, 0), (62, 42, 0), (72, 37, -2), (82, 27, -4),
               (94, 23, -4), (105, 22, -2), (115, 17, -1), (124, 9, -1),
               (134, 5, -3), (144, 3, -4))
    for i, tint in enumerate((RED, ORANGE, GOLD, AQUA)):
        z = -24-6*i
        height = 42+2*i
        points = [(x, y+round(i*(144-x)/46), z+v) for x, y, v in profile]
        _lateral(s, points, tint, i%2 == 1)
        for x in (38, 48):
            _post(s, x, z, W-18, height-2, HULL, 1)
            s.box(x, height-3, z-3, x, height-2, z+3, COPPER)
        s.box(36, height-1, z-3, 50, height-1, z+2, VERDE)
        s.box(36, height, z-3, 50, height, z+2, TILE)
        s.box(40, height, z-1, 50, height, z+1, tint)
        s.box(36, height+1, z-3, 36, height+1, z+2, RZ)
        for v in (-3, 2):
            _post(s, 39, z+v, height+1, height+6, WHITE)
            _post(s, 46, z+v, height+1, height+6, WHITE)
        for x in range(37, 49):
            s.box(x, height+7, z-3, x, height+7, z+2, CLOTH if x//2%2 else tint)
        _flag(s, 41, height+8, z, 5, tint)
        s.npc((43, height+1, z), -90, "guest", (49, height+1, z), 5)
        s.npc((39, height+1, z-1), -95, "lifeguard")
    for a, b in zip(profile[1:-2], profile[2:-1]):
        x0, y0, z0 = a
        x1, y1, z1 = b
        _beam(s, (x0, y0-6, z0-24), (x1, y1-6, z1-24), VERDE)
        s.box(x1, y1-7, z1-42, x1, y1-6, z1-24, BRASS)
    s.npc((151, 1, -24), 180, "swimmer", (151, 1, -44), 13)


def _spiral(s):
    """A broad downhill helix around a glazed blue observation deck."""
    _pool(s, 163, -55, 179, -40, -1, 3)
    points = [(208, 43, -55), (201, 42, -62), (187, 40, -65), (173, 39, -61),
              (162, 36, -52), (158, 33, -40), (162, 28, -28), (172, 25, -20),
              (186, 23, -17), (199, 20, -21), (207, 17, -30), (209, 15, -42),
              (206, 13, -51), (198, 10, -58), (187, 8, -59), (178, 6, -55),
              (172, 4, -49)]
    _lateral(s, points, AQUA, False)
    x, z = 184, -39
    for dx, dz in ((-3, 0), (3, 0), (0, -3), (0, 3)):
        _post(s, x+dx, z+dz, W-19, 35, WHITE, 1)
    for h in range(W-12, 36):
        s.disc(x, h, z, 3, VERDE if h%6 == 0 else SKY)
        s.disc(x, h, z, 2, SEA)
    for h, r, b in ((33, 5, HULL), (34, 6, AQUA), (35, 8, BRASS),
                    (36, 10, WHITE), (37, 9, TRIM), (43, 9, WHITE), (44, 10, VERDE)):
        s.disc(x, h, z, r, b)
    for i in range(12):
        a = i*tau/12
        _post(s, x+round(8*cos(a)), z+round(8*sin(a)), 38, 42, WHITE)
    for i in range(6):
        s.disc(x, 45+i, z, 9-i, AQUA if i%2 == 0 else NAVY)
    _flag(s, x, 51, z, 6, GOLD)
    for i in range(6):
        a = i*tau/6
        s.npc((x+round(6*cos(a)), 38, z+round(6*sin(a))), 60*i-90)
    s.box(211, 41, -57, 219, 42, -49, VERDE)
    s.box(211, 42, -57, 219, 42, -49, TEAK)
    for u in (211, 218):
        for v in (-56, -50):
            _post(s, u, v, W-19, 40, IRON)
    _awning(s, 215, 43, -53, 3, 3, SCARLET)
    s.npc((212, 43, -53), 90, "lifeguard")


def _liner(s):
    """A three-deck packet with a red waterline, promenade and twin funnels."""
    z = 49
    for i in range(-54, 55):
        x = 85+i
        w = 11-round(10*(abs(i)/54)**3)
        lift = max(0, (abs(i)-44)//4)
        for y in range(W-3, 5+lift):
            r = max(0, w-max(0, W+3-y)//2)
            b = RED if y <= W+1 else NAVY if y <= W+7 else WHITE
            s.box(x, y, z-r, x, y, z+r, b)
        s.box(x, 5+lift, z-w, x, 5+lift, z+w, TEAK)
        for side in (-1, 1):
            s.set(x, 6+lift, z+w*side, RX)
            s.set(x, W+5, z+w*side, LAMP if i%4 == 0 else NAVY)
    for n, (a, b, beam) in enumerate(((47, 124, 8), (51, 118, 7), (56, 110, 6))):
        deck = 6 + n*5
        s.box(a, deck, z-beam, b, deck+3, z+beam, WHITE)
        for u in range(a+1, b):
            for side in (-1, 1):
                if u%4:
                    s.box(u, deck+1, z+beam*side, u, deck+2, z+beam*side, WINDOW)
                    s.box(u, deck+1, z+(beam-1)*side, u, deck+2, z+(beam-1)*side, LAMP)
        s.box(a-1, deck+4, z-beam-1, b+1, deck+4, z+beam+1, HULL if n == 2 else WHITE)
        if n < 2:
            for side in (-1, 1):
                s.box(a-1, deck+5, z+(beam+1)*side, b+1, deck+5, z+(beam+1)*side, RX)
    # A projecting bridge with wrap-around windows over the bow promenade.
    s.box(106, 16, z-9, 116, 19, z+9, WHITE)
    s.box(106, 17, z-9, 116, 18, z+9, WINDOW)
    s.box(107, 17, z-8, 115, 18, z+8, LAMP)
    s.box(105, 20, z-10, 117, 20, z+10, VERDE)
    for a in (68, 92):
        for i in range(15):
            r = 4 if i < 3 else 3
            x = a-i//5
            b = HULL if i in (0, 13, 14) else BRASS if i in (2, 12) else RED if i < 8 else WHITE
            s.disc(x, 21+i, z, r, b)
            s.disc(x, 21+i, z, r-1, IRON)
    for x in (50, 114):
        _post(s, x, z, 11 if x == 50 else 21, 36, WHITE)
        s.box(x, 32, z-5, x, 32, z+5, BRASS)
        _flag(s, x, 37, z, 5, SCARLET)
    for side in (-1, 1):
        for x in (58, 73, 88, 103):
            s.box(x-4, 12, z+side*9, x+4, 13, z+side*9, ORANGE)
            s.box(x-2, 11, z+side*9, x+2, 11, z+side*9, RED)
            for u in (-4, 4):
                s.box(x+u, 14, z+side*8, x+u, 15, z+side*9, BRASS)
        for x in (57, 68, 79, 90, 101):
            s.npc((x, 6, z+9*side), 180 if side < 0 else 0)
    s.npc((76, 21, z+3), -90, "guest", (86, 21, z+3), 10)


def _promenade(s):
    """Gangways down from the two outer stops to the liner and luggage quay."""
    for x in range(43, 131, 11):
        _post(s, x, 32, W-19, 2, DARK, 1)
        s.box(x, 2, 28, x, 3, 36, BRASS)
    s.box(40, 4, 28, 131, 4, 36, HULL)
    s.box(40, 5, 28, 131, 5, 36, TEAK)
    for x in (52, 125):
        s.box(x-1, 23, 14, x+1, 23, 14, "air")
        for i in range(17):
            h = 21-i
            s.box(x-2, h-1, i+15, x+2, h, i+15, SEAM)
            s.box(x-1, h+1, i+15, x+1, h+1, i+15,
                  "smooth_quartz_stairs[facing=north,half=bottom]")
            for side in (-2, 2):
                s.set(x+side, h+1, i+15, VERDE)
                s.set(x+side, h+2, i+15, RZ)
            if i in (3, 11):
                _post(s, x, i+15, W-18, h-2, IRON, 1)
        s.box(x-1, 5, 36, x+1, 5, 41, TEAK)
        s.box(x-1, 6, 36, x+1, 7, 41, "air")
    for x in (61, 78, 95, 112):
        _awning(s, x, 6, 32, 4, 2, SCARLET if x%2 else SEAFOAM)
        _fixture(s, x, 6, 28, "bridge_spout", "north")
        s.npc((x, 6, 34), 180)
        for u in (-2, 2):
            s.box(x+u, 6, 31, x+u, 6, 33, DARK)
    for x in (43, 69, 85, 104, 118):
        _post(s, x, 28, 6, 9, VERDE)
        s.set(x, 10, 28, LIGHT)
    s.npc((66, 6, 30), -90, "guest", (73, 6, 30), 6)
    s.npc((82, 6, 35), -90, "guest", (100, 6, 35), 12)


def _breakwater(s):
    """A lower level between the race-lane supports and the village."""
    for x in range(33, 149):
        z = -52-round(1.5*sin(x*.11))
        s.box(x, W-17, z-2, x, -4, z+2, "stone_bricks")
        s.box(x, -3, z-2, x, -3, z+2, LINEN)
        if x%5 == 0:
            s.box(x, -2, z-2, x, -1, z-2, IRON)
            s.set(x, 0, z-2, LIGHT)
        if x%3:
            s.box(x, W-5, z+3, x, W+1+x%2, z+4, "tuff")
    # Walk the line of lockers below the flumes, with the entire skyline
    # still readable through the openings between their steel supports.
    for x in range(57, 125, 11):
        _post(s, x, -24, W-17, -4, HULL)
        _post(s, x, -48, W-17, -4, HULL)
        s.box(x, -4, -50, x, -3, -20, IRON)
    s.box(56, -2, -50, 127, -2, -20, COPPER)
    s.box(56, -1, -50, 127, -1, -20, TILE)
    for x in range(60, 121, 10):
        color = SCARLET if x%20 else LEMON
        _awning(s, x, 0, -42, 3, 3, color)
        s.npc((x, 0, -21), 0)
    for x in range(62, 115, 13):
        _palm(s, x, 0, -47, 7, 1)
    _pool(s, 66, -34, 116, -29, 0, 3)
    s.npc((68, 1, -30), -90, "swimmer", (114, 1, -30), 25)
    for x in (59, 77, 94, 111):
        _fixture(s, x, 0, -20, "bridge_spout", "south", "medium")


def _hotel(s, x, z, floors, roof):
    """Striped balconies facing the train, shaded arcades facing the sand."""
    s.box(x-9, W-19, z-6, x+9, 2, z+6, LINEN)
    for f in range(floors):
        y = 3+f*6
        s.box(x-9, y, z-6, x+9, y+4, z+6, WHITE)
        for i in range(-8, 9, 4):
            if i < 8:
                s.box(x+i+1, y, z-6, x+i+3, y+3, z-6, WINDOW)
                s.box(x+i+1, y, z-5, x+i+3, y+3, z-5, LAMP)
            s.box(x+i, y, z-7, x+i, y+4, z-7, QUARTZ)
        for d in (-1, 1):
            for v in range(-4, 5, 3):
                s.box(x+9*d, y+1, z+v, x+9*d, y+3, z+v+1, SKY)
                s.box(x+8*d, y+1, z+v, x+8*d, y+3, z+v+1, LAMP)
        s.box(x-10, y+5, z-8, x+10, y+5, z+6, roof)
        s.box(x-9, y+6, z-8, x+9, y+6, z-8, RX)
        for i in (-6, 2):
            s.box(x+i, y+6, z-8, x+i+3, y+6, z-8, FLOWER)
    top = 3+floors*6
    for i in range(7):
        s.box(x-10+i, top+i, z-6+i, x+10-i, top+i, z+6-i, roof)
    _flag(s, x, top+7, z, 6, SCARLET)


def _beacon(s, x, z):
    """The keeper's roundhouse terminates the eastern breakwater."""
    for y in range(W-18, 36):
        r = 8 if y < 4 else 6 if y < 12 else 5 if y < 23 else 4
        b = HULL if y < 4 else RED if y%12 < 5 else WHITE
        s.disc(x, y, z, r, b)
        if y in (3, 17, 34):
            s.disc(x, y, z, r+1, SEAM)
        if y%8 in (4, 5) and y >= 4:
            s.set(x-r, y, z, LAMP)
            s.set(x, y, z-r, LAMP)
    for i, r in enumerate((5, 6, 6, 4, 4, 4, 4, 5, 6, 5, 4, 3, 2, 1)):
        b = SKY if 3 <= i <= 6 else BRASS if i in (0, 2, 7) else VERDE
        s.disc(x, 36+i, z, r, b)
        if b == SKY:
            s.disc(x, 36+i, z, r-1, LAMP)
    _windsock(s, x, 50, z)


def _seafront(s):
    """A stone esplanade leads to the lido and its stepped garden hotels."""
    for x in range(154, 244):
        z = 34+round(4*sin(.09*x))
        s.box(x, W-18, z, x, 1, 51, "stone_bricks")
        s.box(x, 2, z, x, 2, 51, LINEN)
        s.box(x, 3, z, x, 3, z+1, WHITE)
        if x%9 == 0:
            _post(s, x, z, 4, 6, VERDE)
            s.set(x, 7, z, LIGHT)
        if x%5:
            s.box(x, W-8, z-1, x, W+3, z-1, HULL)
    _hotel(s, 166, 53, 3, VERDE)
    _hotel(s, 191, 54, 5, COPPER)
    _hotel(s, 224, 53, 3, AQUA)
    _beacon(s, 161, 27)
    for x in (170, 182, 206, 220, 238):
        _palm(s, x, 3, 40, 9+x%5, 2)
    for x in (177, 200, 215, 230):
        _awning(s, x, 3, 42, 3, 2, LEMON if x%2 else SEAFOAM)
        s.npc((x, 3, 41), 180)
    for x in (171, 196, 223):
        s.npc((x, 3, 45), 90, "guest", (x+10, 3, 45), 7)
    s.box(194, 2, 18, 197, 4, 38, VERDE)
    s.box(194, 5, 18, 197, 5, 38, TEAK)
    for z in (22, 28, 34):
        _post(s, 196, z, W-17, 1, DARK)
    s.box(198, 6, 16, 198, 6, 18, TEAK)
    s.box(196, 5, 16, 197, 5, 17, "jungle_stairs[facing=east,half=bottom]")
    s.npc((195, 6, 22), 0, "guest", (195, 6, 32), 7)
    for i in range(4):
        # Mooring buoys and a rowing course inside the headland.
        z = 17+i*3
        s.box(136, W+1, z, 152, W+1, z, MOD+"floating_lane_rope[axis=x]")
        for x in (135, 153):
            _post(s, x, z, W-18, W+1, HULL)
            s.set(x, W+2, z, RED if i%2 else WHITE)
        if i != 3:
            s.npc((137, W+1, z+1), -90, "swimmer", (151, W+1, z+1), 11)


def _waterhouse(s, x, y, z):
    """A pumped spillway above each moving wheel, clear of the ride."""
    for side in (-1, 1):
        _post(s, x+2, z+side*4, W-20, y+5, HULL, 1)
        _beam(s, (x+2, y-9, z+4*side), (x, y-4, z), COPPER)
        _beam(s, (x+2, y+1, z+4*side), (x+1, y+5, z), SEAM)
    s.box(x-1, y-4, z-1, x+2, y-2, z+1, VERDE)
    s.box(x, y+5, z-4, x+3, y+5, z+4, TEAK)
    _ring(s, x, y, z, 5, 1.4, BRASS)
    _ring(s, x+1, y, z, 5, 1.4, COPPER)
    _fixture(s, x, y, z, "splash_wheel", "west", "jumbo")
    _fixture(s, x+1, y+6, z, "flume_spillway", "west", "jumbo")
    for d in (-1, 1):
        s.set(x-1, y, z+5*d, SEA)


def build(s):
    terrain(s)
    launch(s)
    stations(s)
    _breakwater(s)
    _races(s)
    _spiral(s)
    _liner(s)
    _promenade(s)
    _seafront(s)
    _waterhouse(s, 165, 15, -9)
    _waterhouse(s, 180, 13, 21)
    finish(s)
    scaffold(s)
