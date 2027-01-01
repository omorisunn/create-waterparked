"""The Copper Tideworks: ceramic loading dock, interchange, glassworks, foil press."""

from math import ceil, cos, floor, pi
from random import Random

import numpy as np

P = [
    (0, 8, 0),
    (12, 8, 0),
    (24, 6, 0),
    (37, 5, 3),
    (52, 7, 9),
    (67, 10, 12),
    (81, 13, 10),
    (94, 14, 5),
    (106, 12, -4),
    (119, 8, -10),
    (134, 7, -12),
    (148, 10, -5),
    (162, 15, 4),
    (176, 21, 6),
    (190, 24, 9),
    (205, 22, 8),
    (217, 17, 3),
    (229, 15, -10),
    (241, 12, -15),
    (255, 9, -15),
    (268, 7, -9),
    (280, 6, 0),
    (295, 5, 7),
    (310, 6, 10),
    (324, 8, 9),
    (338, 11, 2),
    (350, 12, -3),
    (362, 10, -3),
    (372, 8, 0),
    (384, 8, 0),
]
BRASS = "create:brass_block"
BRICK = "bricks"
COPPER = "waxed_cut_copper"
PALE = "waxed_exposed_cut_copper"
TURQ = "waxed_oxidized_cut_copper"
MINT = "waxed_weathered_cut_copper"
RIB = "polished_deepslate"
BASE = "deepslate_bricks"
RIM = "polished_blackstone_bricks"
WHITE = "smooth_quartz"
SKY = "light_blue_stained_glass"
GLASS = "light_blue_stained_glass"
AMBER = "orange_stained_glass"
SUN = "yellow_concrete"
RED = "red_concrete"
STEEL = "iron_block"
TEAL = "cyan_concrete"
OAK = "stripped_dark_oak_log"
LINE = "create:andesite_casing"
BOX = "create:brass_casing"
BAND = "dark_prismarine"
AIR = "air"
WATER = "water"
GLOW = "sea_lantern"
FIRE = "shroomlight"
CLAY = "terracotta"
RUN = "orange_concrete"
TILE = "create_waterparked:white_pool_tiles"
RAIL = "iron_bars[east=true,west=true]"
CHAIN = "chain[axis=y]"
LIGHT = "light[level=14]"


def _route(s):
    s.rail(P[:2], RUN, closed=True)
    s.rail(P[1:7], RUN)
    s.rail(P[6:13], SKY)
    s.rail(P[12:14], "cyan_stained_glass")
    s.flight([P[13], P[15]])
    s.rail(P[15:18], "cyan_stained_glass")
    s.rail(P[17:23], SKY)
    s.rail(P[22:29], RUN)
    s.rail(P[28:], RUN, closed=True)


def build(s):
    Fab(s).build()


class Fab:
    def __init__(self, s):
        self.s = s
        self.rnd = Random(500428)
        self.set = s.set
        self.box = s.box
        self.line = s.line
        self.get = s.get
        self.tubes = []
        self.decks = []

    def build(self):
        self.building()
        self.turbines()
        self.pipelines()
        self.floors()
        self.transfer()
        self.show()
        self.foundry()
        self.hangers()

    def bulb(self, x, y, z):
        self.box(x - 1, y, z - 1, x + 1, y, z + 1, BAND)
        for dx in [-1, 1]:
            for dz in [-1, 1]:
                self.set(x + dx, y, z + dz, BRASS)
        self.box(x - 1, y - 1, z, x + 1, y - 1, z, GLOW)
        self.box(x, y - 1, z - 1, x, y - 1, z + 1, GLOW)
        self.set(x, y + 1, z, BOX)

    def building(self):
        b, p = self.box, self.set
        # Central canal, glazed shopfronts, stone quay and horizontal bands.
        b(-5, -6, -55, 389, -2, 55, BASE)
        b(-1, -1, -52, 385, 0, 52, RIB)
        for sd in [-1, 1]:
            for a, t, c in [
                (1, 19, BRICK),
                (20, 20, TILE),
                (21, 21, BAND),
                (22, 34, BRICK),
                (35, 35, BRASS),
                (36, 40, TURQ),
            ]:
                b(0, a, 50 * sd, 384, t, 52 * sd, c)
            for x in range(8, 384, 16):
                for y in [3, 22]:
                    for dx in range(-5, 6):
                        h = round((1 - (dx / 6) ** 2) ** 0.5 * 4) + 5
                        b(x + dx, y, 50 * sd, x + dx, y + h, 52 * sd, AMBER if y < 20 else SKY)
                        if abs(dx) % 3 == 0:
                            b(x + dx, y, 49 * sd, x + dx, y + h, 49 * sd, BASE)
                        p(x + dx, y + h + 1, 49 * sd, TILE)
                    b(x - 6, y - 1, 49 * sd, x + 6, y - 1, 49 * sd, WHITE)
            for z in (4, 6, 27, 42):
                b(0, 0, sd * z, 384, 0, sd * z, BRASS)
            b(0, 0, sd * 7, 384, 0, sd * 25, LINE)
            b(0, 0, sd * 28, 384, 0, sd * 41, BRICK)
            b(0, 0, sd * 44, 384, 0, sd * 48, TURQ)
            b(0, 17, sd * 42, 384, 17, sd * 49, COPPER)
            b(0, 18, sd * 42, 384, 18, sd * 42, RAIL)
            for z in (38, 44):
                for y in [8, 15, 22, 29]:
                    b(1, y, z * sd, 383, y + 1, z * sd + sd, TURQ if (y + z) % 2 else COPPER)
                    for x in range(1, 384, 7):
                        b(x, y, z * sd, x, y + 1, z * sd + sd, BRASS)
            # High ductwork, skylights and a curved roof.
            for z in range(51):
                h = 54 - floor((z / 50) ** 2 * 15)
                b(0, h, z * sd, 384, h, z * sd, SKY if z % 9 not in [3, 4] else TURQ)
                if z % 9 == 4:
                    b(0, h - 1, z * sd, 384, h - 1, z * sd, RIB)
        for x in [0, 384]:
            b(x, -1, -52, x, 39, 52, BRICK)
            for z in range(-50, 51):
                h = 54 - floor((abs(z) / 50) ** 2 * 15)
                b(x, 39, z, x, h, z, TURQ)
                if abs(z) < 18:
                    b(x, 20, z, x, 38 + round(cos(z / 18 * pi / 2) * 5), z, AMBER)
            for z in range(-44, 45, 4):
                b(x, 16, z, x, 46, z, BRASS if abs(z) < 20 else BAND)
        # An open flume feeds the settling pond.
        b(0, -2, -3, 384, 0, 3, WATER)
        b(0, -3, -3, 384, -3, 3, TILE)
        for x in [0, 384]:
            end = x + 10 * (1 if x == 0 else -1)
            b(x, -2, -4, x, 1, 4, BASE)
            b(x, 4, -4, end, 12, 4, BRASS)
            b(x, 5, -3, end, 11, 3, BAND)
            b(x, 6, -2, end, 10, 2, AIR)
            # Continue the receiver behind the transfer plane. Oblique lines
            # of sight cannot escape the hall around the edge of its mouth.
            back = x + (-3 if x == 0 else 3)
            b(back, 4, -4, x, 12, 4, BRASS)
            b(back, 5, -3, x, 11, 3, BAND)
            b(back + (1 if x == 0 else -1), 6, -2, x, 10, 2, AIR)
        for x in range(0, 385, 16):
            for sd in [-1, 1]:
                z = 46 * sd
                b(x - 1, 1, z - 1, x + 1, 40, z + 1, RIB)
                b(x, 3, z - sd, x, 35, z - 2 * sd, COPPER)
                for y in (1, 5, 18, 24, 34, 38):
                    b(x - 1, y, z - 1, x + 1, y, z + 1, BRASS)
                for y in [8, 24]:
                    b(x, y, z - 3 * sd, x, y + 5, z - 3 * sd, GLOW)
                    b(x - 1, y - 1, z - 3 * sd, x + 1, y - 1, z - 3 * sd, TURQ)
                # Tapered Pratt truss, paired chamfered knees.
                self.line((x, 23, z), (x, 37, sd * 32), RIB, 1)
                self.line((x, 33, sd * 47), (x, 42, sd * 36), BRASS)
                b(x, 37, 0, x, 37, 49 * sd, RIB)
                for dz in range(48):
                    h = 53 - floor((dz / 50) ** 2 * 15)
                    p(x, h, sd * dz, TEAL)
                    if not dz % 8:
                        b(x, 37, dz * sd, x, h, dz * sd, RIB)
                        hh = 53 - floor(((dz + 8) / 50) ** 2 * 15)
                        self.line((x, 38, dz * sd), (x, hh, (dz + 8) * sd), COPPER)
                for zz, drop in [(31, 5), (11, 2)]:
                    b(x, 37 - drop, zz * sd, x, 36, zz * sd, CHAIN)
                    self.bulb(x, 36 - drop, zz * sd)
                if 4 < x < 380:
                    for y in (0, 8, 17):
                        for zz in (4, 22):
                            old = self.get(x, y, zz * sd)
                            if old == AIR:
                                p(x, y, zz * sd, LIGHT)
                            elif old in (LINE, BRASS):
                                p(x, y, zz * sd, GLOW if zz == 4 else FIRE)
            if x % 32 == 0 and x > 0 and x < 384:
                b(x - 1, 1, -5, x + 1, 1, 5, PALE)
                for i in [-1, 1]:
                    for z in range(-5, 6):
                        p(x + i, 2, z, BRASS if z % 3 == 0 else "iron_bars[north=true,south=true]")

    def turbines(self):
        b, p = self.box, self.set
        for x in (28, 74, 128, 174, 210, 256, 304, 350):
            for sd in (-1, 1):
                z = 36 * sd
                # Porcelain water jackets with a vertical sight glass and copper outlet.
                for dy in range(21):
                    r = 5 if dy in (0, 1, 5, 14, 18) else (3 if dy > 18 else 4)
                    mat = BRASS if dy in (0, 5, 14, 18) else (TURQ if dy > 18 or dy < 5 else COPPER)
                    self.s.disc(x, dy + 1, z, r, mat)
                    if 5 < dy < 14:
                        for xx in range(-1, 2):
                            p(x + xx, dy + 1, z - (4 if xx == 0 else 3) * sd, SKY)
                        p(x, dy + 1, z - 3 * sd, GLOW)
                b(x - 1, 22, z - 1, x + 1, 26, z + 1, TURQ)
                b(x - 1, 25, z, x + 1, 27, sd * 46, TURQ)
                b(x - 1, 25, sd * 42, x + 1, 27, sd * 42, BRASS)
                # Lower cylinder drive and a row of three spur wheels.
                for i in (-5, 0, 5):
                    y = 10 if i else 8
                    zz = z - sd * 8
                    b(x + i, 1, zz, x + i, y + 1, zz, BAND)
                    b(x + i - 1, y - 1, zz, x + i + 1, y + 1, zz, LINE)
                    self.s.special.append(
                        (
                            "axle",
                            (x + i, y, zz),
                            "z",
                            sd * (48 if i else -54),
                            ["shaft", "large_cogwheel", "shaft", "flywheel"]
                            if sd < 0
                            else ["shaft", "large_cogwheel", "shaft"],
                        )
                    )
                self.s.cue((x, 9, 0), (x, 23, z - 3 * sd), "steam")
        # Four cross-hall arch frames edged with running lamps and diagonal bracing.
        for i, x in enumerate([56, 152, 216, 328]):
            for sd in [-1, 1]:
                z = sd * 27
                b(x - 1, 1, z - 1, x + 1, 35, z + 1, BAND)
                b(x, 3, z - sd, x, 34, z - 2 * sd, COPPER)
                for y in [2, 8, 15, 20, 27]:
                    b(x - 1, y, z - 1, x + 1, y, z + 1, BRASS)
                b(x - 1, 31, 0, x + 1, 33, z, TURQ)
                self.line((x, 20, z), (x, 32, sd * 15), BRASS, 1)
                self.line((x, 20, z), (x, 32, sd * 15), RIB)
                for zz in range(1, 27, 3):
                    p(x - 1, 32, zz * sd, GLOW)
                y = 7 if i % 2 == 0 else 11
                b(x - 1, y, sd * 24, x + 1, y + 1, sd * 28, BOX)
                for yy in (y + 2, y + 8):
                    self.s.special.append(
                        (
                            "axle",
                            (x - 3, yy, sd * 24),
                            "x",
                            -72 * sd,
                            ["large_cogwheel", "shaft", "shaft", "shaft", "flywheel"],
                        )
                    )
                    b(x, yy - 1, z, x, yy, z - 3 * sd, LINE)
                    b(x - 4, yy, z, x - 4, yy, z - 3 * sd, BRASS)

    def tube(self, pts, color, item, slow=False):
        self.s.rail(pts, color, closed=True, r=0.88, ride=False, wet=False)
        self.s.special.append(("parcel", len(self.s.rails) - 1, item, 8.4 if slow else 13.2))
        self.tubes.append(pts)

    def pipelines(self):
        # Braid the side walls, then pass cargo from side to side above and below the visitor.
        for i in range(7):
            x0 = 24 + i * 49
            for sd in [-1, 1]:
                y = 15 + i % 2 * 4
                # Clear the turbine jackets in bays 2 and 4 and the drive line
                # beside the last flywheel. Keep the chargers at both ends.
                self.tube(
                    [
                        (x0, y, sd * (29 if i in (0, 1, 3) else 32)),
                        (x0 + (3 if i == 6 else 6), y + 4, sd * (23 if i == 6 else 26)),
                        (x0 + 16, y + 6, sd * 19),
                        (x0 + 29, y + 5, sd * 19),
                        (x0 + 40, y + 1, sd * 24),
                        (x0 + (41 if i == 3 else 46), y - 3, sd * (30 if i == 3 else 32)),
                    ],
                    SKY if sd == -1 else "cyan_stained_glass",
                    ("copper_block", "create:brass_block", "create:andesite_casing")[i % 3],
                )
        # Each crossing is routed through a free slot in its truss bay.
        # Two run below the visitor and drive wheels, the rest alternate levels.
        crossings = [
            (42, 29),
            (87, 17),
            (114, 30),
            (142, 28),
            (161, 10),
            (199, 10),
            (241, 29),
            (266, 27),
            (293, 16),
            (317, 27),
            (348, 28),
        ]
        for i, (x, y) in enumerate(crossings):
            sd = 1 if i % 2 else -1
            self.tube(
                [
                    (x - 7, y, sd * 34),
                    (x - 3, y + 2, sd * 24),
                    (x + 3, y + 3, sd * 12),
                    (x + 4, y, sd * 2),
                    (x + 1, y - 2, -sd * 10),
                    (x - 4, y - 3, -sd * 23),
                    (x - 6, y - 2, -sd * 33),
                ],
                "cyan_stained_glass" if i % 3 else "light_gray_stained_glass",
                ("orange_concrete", "gold_block", "coral_block", "create:brass_casing", "lapis_block")[
                    i % 5
                ].replace("coral_block", "red_concrete"),
                True,
            )

    def floors(self):
        # Copper, iron and gold blanks go into actual Create presses. The way out is below the depot.
        b, t = self.box, self.set
        for i, x in enumerate(
            (
                18,
                32,
                48,
                64,
                82,
                97,
                111,
                126,
                141,
                158,
                173,
                189,
                205,
                222,
                239,
                251,
                267,
                283,
                299,
                313,
                335,
                355,
                366,
            )
        ):
            for sd in (-1, 1):
                if (x + sd * 5) % 11 == 0:
                    continue
                z0 = sd * 23
                z1 = sd * 7
                y = 2
                # Distant banks run on a raised mezzanine.
                low = min(P, key=lambda p: abs(x - p[0]))
                if low[1] > 15:
                    y = 6 if i % 2 else 9
                elif low[2] * sd < -4:
                    y = 6
                if abs(low[2] - z1) <= 6 and low[1] - y < 7:
                    z1 = sd * min(18, abs(low[2]) + 6)
                if x == 18:
                    z1 = sd * 10
                if 168 < x < 215 and y > 2:
                    y = 3
                if abs(z0 - z1) < 5:
                    continue
                # A tiled walkway frames each dark bank. Leave the upper slot clear for parcels.
                b(x - 1, y - 1, z0 + sd, x + 1, y - 1, z1 - sd, LINE)
                b(x - 1, y - 1, z0, x - 1, y - 1, z1, BRASS)
                b(x + 1, y - 1, z0, x + 1, y - 1, z1, TURQ)
                b(x - 1, 1, z0 + sd, x + 1, y + 2, z0 + 2 * sd, BAND)
                b(x - 1, 1, z1, x + 1, y - 1, z1, BOX)
                b(x - 1, y + 1, z0 + sd, x + 1, y + 2, z0 + sd, BRASS)
                t(x, y + 2, z0 + sd, FIRE)
                b(x - 1, 1, z1 + sd, x - 1, y + 3, z1 + sd, RIB)
                b(x + 1, 1, z1 + sd, x + 1, y + 3, z1 + sd, RIB)
                b(x - 1, y + 3, z1 + sd, x + 1, y + 3, z1, TEAL)
                t(x, y + 3, z1, GLOW)
                for z in range(abs(z1) + 3, 24, 5):
                    b(x, 1, sd * z, x, y - 1, sd * z, RIB)
                    t(x - 1, y - 1, sd * z, STEEL)
                    t(x + 1, y - 1, sd * z, FIRE)
                self.decks.append((x, y, z0, z1))
                item = ("copper_ingot", "iron_ingot", "gold_ingot")[i % 3]
                self.s.special.append(
                    (
                        "deck",
                        (x, y, z0),
                        abs(z0 - z1),
                        "north" if sd > 0 else "south",
                        80 + (i % 4) * 8,
                        item,
                    )
                )
                self.s.special.append(("press", (x, y, z1), sd))
                if i % 3 == 0:
                    self.s.cue((x, 6, sd * 4), (x, y + 1, z1), "spark")
                    if abs(sd * 31 - low[2]) > 9:
                        self.s.npc((x + 2, 1, sd * 29), 0 if sd < 0 else 180, "guest")
                # Feed hoppers, inspection light and a pinstripe on the floor.
                b(x + 3, 0, sd * 26, x + 3, 0, sd * 6, SUN)
                for j in (9, 13, 17, 21):
                    t(x + 3, 0, sd * j, RIB)
        for x in range(8, 378, 12):
            for sd in [-1, 1]:
                for a in range(1 + self.rnd.randrange(3)):
                    z = sd * (41 + a)
                    b(x, 1, z, x + 2, 2 + self.rnd.randrange(4), z, BOX if a % 2 else LINE)

    def transfer(self):
        # The upper flyover. Turn the view into two flights of green glass risers.
        for i, x in enumerate((21, 60, 101, 132, 169, 192, 219, 259, 308, 341, 368)):
            sd = (-1) ** i
            for off in (-1, 1):
                y = (28 + i % 3) if x < 162 or x > 228 else 15
                z = off * (13 if x == 192 else 16 + 2 * (i % 2))
                self.box(x - 3, y - 1, z - 1, x + 3, y - 1, z + 1, COPPER)
                self.box(x, y - 1, z, x, 36, z, CHAIN)
                self.box(x - 3, y, z, x + 3, y, z, LINE)
                self.set(x, y, z, GLOW)
                self.box(x - 1, y + 1, z, x + 1, y + 1, z, TURQ)
                self.box(x - 3, y + 1, z, x - 3, 36, z, CHAIN)
                self.box(x + 3, y + 1, z, x + 3, 36, z, CHAIN)
                tie = 16 * round(x / 16)
                self.box(min(x - 3, tie), 37, z, max(x + 3, tie), 37, z, RIB)
            if x in (169, 192, 219):
                self.box(x - 2, 13, -19, x + 2, 13, 19, COPPER)
                self.box(x, 13, -18, x, 13, 18, GLOW)
                for xx in (x - 2, x + 2):
                    self.box(xx, 14, -18, xx, 14, 18, "iron_bars[north=true,south=true]")
                for z in range(-14, 15, 4):
                    if x == 192 and abs(z) == 14:
                        z = 16 if z > 0 else -16
                    self.s.npc((x + sd, 14, z), -100 * sd, "guest")

    def show(self):
        s = self.s
        _route(s)
        for x, y, z in P[1:-1]:
            for d in (-4, 4):
                if self.get(x, y + 3, z + d) == AIR:
                    self.set(x, y + 3, z + d, LIGHT)
        for pt, target, w, n in [
            (2, (48, 6, 14), 0.50, 17),
            (5, (91, 4, 7), 0.58, 15),
            (7, (120, 4, -7), 0.48, 15),
            (10, (155, 17, -26), 0.44, 16),
            (13, (201, 16, 9), 0.4, 19),
            (15, (233, 6, -14), 0.54, 18),
            (18, (269, 6, -5), 0.52, 22),
            (21, (300, 6, 10), 0.53, 18),
            (24, (353, 11, -13), 0.36, 20),
        ]:
            s.look(P[pt], target, w, n)
        for x in [44, 98, 152, 208, 248, 304, 337]:
            v = min(P, key=lambda p: abs(p[0] - x))
            s.cue(v, (x + 6, v[1] - 2, v[2] + 7), "steam")

    def foundry(self):
        # The hall has real glazed apertures. Across the service courts sit
        # low furnace buildings, clerestories and tall brick chimneys.
        # Indirect light behind the two amber fanlights over the receiving bays.
        for x in (-1, 385):
            self.box(x, 20, -18, x, 45, 18, CLAY)
            for z in range(-17, 18, 4):
                self.box(x, 21, z, x, 37, z, FIRE)
                self.set(x, 39, z, GLOW)
        for sd in (-1, 1):

            def b(x, y, z, xx, yy, zz, m):
                self.box(x, y, sd * z, xx, yy, sd * zz, m)

            b(-5, -5, 52, 389, -1, 77, BASE)
            b(-5, 0, 53, 389, 0, 77, "stone_bricks")
            b(-5, 1, 73, 389, 42, 74, BRICK)
            for x in (-5, 388):
                b(x, 1, 53, x + 1, 42, 74, BRICK)
                b(x, 16, 53, x + 1, 17, 74, BASE)
                b(x, 35, 53, x + 1, 37, 74, TURQ)
            for x in range(0, 385, 16):
                b(x - 1, 1, 71, x + 1, 43, 73, RIB)
                for y in (2, 16, 33, 42):
                    b(x - 1, y, 70, x + 1, y + 1, 72, BRASS)
            for x in range(8, 384, 16):
                for y in (4, 21):
                    for dx in range(-5, 6):
                        high = y + 7 + round(2 * cos(0.3 * dx))
                        b(x + dx, y, 72, x + dx, high, 72, AMBER if y == 4 else SKY)
                        b(x + dx, y, 73, x + dx, high, 73, CLAY if y == 4 else "light_blue_terracotta")
                        if dx in (-3, 0, 3):
                            b(x + dx, y, 71, x + dx, high, 71, RIB)
                        if abs(dx) in (2, 4):
                            b(x + dx, y + 1, 73, x + dx, y + 5, 73, FIRE if y == 4 else GLOW)
                        b(x + dx, high + 1, 72, x + dx, high + 1, 72, MINT)
                    b(x - 6, y - 1, 71, x + 6, y - 1, 73, WHITE)
            for y, m in [(1, BASE), (17, RIB), (18, COPPER), (34, RIB), (35, BRASS), (40, TURQ), (42, RIB)]:
                b(-4, y, 71, 388, y, 73, m)
            for i, x in enumerate(range(12, 383, 32)):
                h = 42 + (i * 7 + sd) % 11
                b(x - 2, 1, 60, x + 2, h, 64, BRICK)
                for y in (1, 7, 15, 24, 32, h - 2):
                    b(x - 2, y, 60, x + 2, y, 64, BASE if y != 24 else COPPER)
                b(x - 3, h - 1, 59, x + 3, h, 65, RIB)
                b(x - 1, h, 61, x + 1, h, 63, "black_concrete")
                b(x - 1, 3, 59, x + 1, 8, 59, FIRE)
                b(x - 1, 3, 58, x + 1, 8, 58, AMBER)
                b(x, 9, 57, x, 10, 59, GLOW)
            for z in (56, 68):
                b(-3, 1, z, 386, 1, z, TURQ)
                for x in range(4, 385, 8):
                    b(x, 1, z, x, 1, z, BRASS)
            # Shallow sawtooth monitors behind the roof lights. They leave
            # direct skylight over the hall but mask the higher coast scenery
            # beyond the eaves when viewed from underneath the glass.
            for z in range(41, 51):
                y = 54 - floor((z / 50) ** 2 * 15)
                b(0, y - 1, z, 384, y, z, MINT if z % 4 else TURQ)
            b(-1, 43, 42, 385, 57, 42, TURQ)
            b(-1, 56, 41, 385, 57, 43, COPPER)
            for x in range(0, 385, 8):
                b(x, 44, 41, x, 57, 41, RIB)
                b(x, 48, 41, x, 49, 41, BRASS)
                b(x, 53, 41, x, 54, 41, BRASS)

    def clearance(self):
        # Reserve the swept envelopes BEFORE fitting any brackets. All tubes
        # take part, including the ones which pass a few blocks above the rider.
        # 0.4 accounts for the difference between the base and actual wall.
        space = np.zeros((400, 48, 88), bool)
        shift = np.array([6, 4, 44])
        for color, pts in enumerate([P] + self.tubes):
            radius = (1.45 if color == 0 else 0.88) + 0.4 + 0.075
            points = np.asarray(pts, float)
            delta = np.diff(points, axis=0)
            lengths = np.linalg.norm(delta, axis=1)
            axis = delta / lengths[:, None]
            tangent = np.vstack((axis[0], axis[:-1] + axis[1:], axis[-1]))
            tangent /= np.linalg.norm(tangent, axis=1)[:, None]
            if color == 0:
                tangent[1], tangent[-2] = axis[0], axis[-1]
            reach = 3 if color == 0 else 2
            offsets = np.indices((2 * reach + 1,) * 3).reshape(3, -1).T - reach
            for i, (p, q) in enumerate(zip(points, points[1:])):
                t = np.linspace(0, 1, ceil(lengths[i] * 6) + 1)[:, None]
                k = 1 - t
                h = lengths[i] / 3.0
                a, b = p + tangent[i] * h, q - tangent[i + 1] * h
                xyz = p * k**3 + 3 * a * k * k * t + 3 * b * k * t * t + q * t**3
                cells = np.rint(xyz[:, None, :]).astype(int) + offsets
                d = np.maximum(0, np.abs(cells - xyz[:, None, :]) - 0.5)
                cells = cells[(d * d).sum(2) < radius * radius] + shift
                space[tuple(cells.T)] = True
        return lambda p: space[p[0] + 6, p[1] + 4, p[2] + 44]

    def hangers(self):
        occupied = self.clearance()

        def arm(x, y, z, u, v, material):
            count = max(abs(u), abs(v))
            steps = [((x, y, z), material)]
            for j in range(1, count + 1):
                px, _, pz = steps[-1][0]
                xx, zz = x + round(u * j / count), z + round(v * j / count)
                if px != xx and pz != zz:
                    bend = (xx, y, pz) if abs(u) >= abs(v) else (px, y, zz)
                    steps.append((bend, material))
                steps.append(((xx, y, zz), material))
            return steps

        def clear(steps):
            return not any(occupied(pos) for pos, block in steps)

        def draw(steps):
            for pos, block in steps:
                if self.get(*pos) in (AIR, LIGHT, WATER):
                    self.set(*pos, block)

        # A real tie beam above each cradle reaches the nearest roof truss.
        def suspend(x, y, z, u, v, material):
            xx, zz = x + u, z + v
            support = arm(x, y - 3, z, u, v, material)
            support.append(((xx, y - 2, zz), BRASS))
            for yy in range(y - 1, 37):
                cell = (xx, yy, zz)
                if self.get(*cell) not in (AIR, LIGHT, CHAIN):
                    break
                support.append((cell, CHAIN))
            else:
                tie = round(xx / 16) * 16
                self.box(min(tie, xx), 37, zz, max(tie, xx), 37, zz, RIB)
            if clear(support):
                draw(support)
                return True
            return False

        # Front/back pads are placed BEHIND each end point. The parcels occupy
        # the centre right to the lip and no longer pass through a solid case.
        for pts in self.tubes:
            for p, q in [(pts[0], pts[1]), (pts[-1], pts[-2])]:
                x, y, z = p
                dx, dz = p[0] - q[0], p[2] - q[2]
                if abs(dx) > abs(dz):
                    dx, dz = (1 if dx > 0 else -1), 0
                else:
                    dx, dz = 0, (1 if dz > 0 else -1)
                for back in (2, 3):
                    xx, zz = x + back * dx, z + back * dz
                    for du in range(-1, 2):
                        for dh in range(-1, 2):
                            cell = (xx + dz * du, y + dh, zz - dx * du)
                            if not occupied(cell):
                                mat = BOX if du == dh == 0 else (BRASS if not du * dh else LINE)
                                self.set(*cell, mat if back == 2 else COPPER)
                foot = arm(x, y - 3, z, dx * 2, dz * 2, BAND)
                foot.append(((x + 2 * dx, y - 2, z + 2 * dz), BRASS))
                draw([q for q in foot if not occupied(q[0])])
        for number, pts in enumerate([P] + self.tubes):
            for i, (x, y, z) in enumerate(pts):
                if number == 0 and i in (0, 14, len(pts) - 1):
                    continue
                a = pts[max(0, i - 1)]
                b = pts[min(len(pts) - 1, i + 1)]
                u, v = b[2] - a[2], a[0] - b[0]
                scale = max(abs(u), abs(v), 1)
                reach = 3 if number == 0 else 2
                pier = [((x, yy, z), RIB if not number else LINE) for yy in range(1, y - 4)]
                pier.append(((x, y - 4, z), BRASS))
                if y <= 13 and clear(pier):
                    draw(pier)
                    if self.get(x, 0, z) == WATER:
                        self.box(x, -2, z, x, 0, z, TURQ)
                    continue
                count = 0
                for side in (-1, 1):
                    for length in (reach, reach + 1, reach + 2):
                        du, dv = round(u * side * length / scale), round(v * side * length / scale)
                        if suspend(x, y, z, du, dv, TURQ if not number else BAND):
                            count += 1
                            break
                if not count and clear(pier):
                    draw(pier)
