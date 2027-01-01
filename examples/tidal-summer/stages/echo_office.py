"""Four views of one office. The slide on each floor has two real ends.

Entry and exit are ordinary enclosed, level tubes. Only the physical portal
attachments below them connect the four headings. The lamps, waterline and
walls change between rooms, never under the eyes of a visitor.
"""
from dataclasses import dataclass

from stages.liminal import BASE, CEILING, EDGE, FELT, PAPER, PRISM, TILE
from worldbuild import add

YELLOW = "yellow_concrete"


@dataclass(frozen=True)
class Hall:
    origin: tuple
    forward: tuple

    def p(self, u, h=0, v=0):
        x, z = self.forward
        return add(self.origin, (u*x - v*z, h, u*z + v*x))


# Level zero, the two empty wings, then the lower storey. With the garden
# portals this yields one through ride. No floor loops back to its own inlet.
HALLS = (
    Hall((16, 8, 0), (1, 0)),
    Hall((36, 8, 47), (0, 1)),
    Hall((52, 8, -69), (-1, 0)),
    Hall((36, -10, 14), (0, -1)),
)
REJOIN = (48, 8, -9)


def route(s):
    for i, hall in enumerate(HALLS):
        p = hall.p
        if i:
            s.transfer(p(-4))
        s.rail([p(-4), p(4)], YELLOW, closed=True, wet=False)
        s.rail([p(4), p(14), p(24)], YELLOW, wet=False)
        s.rail([p(24), p(32)], YELLOW, closed=True, wet=False)
    s.transfer(REJOIN)
    s.rail([REJOIN, (56, 8, -9)], YELLOW, closed=True, wet=False)


def furnish(s, i, hall):
    def box(u, h, v, U, H, V, block):
        s.box(*hall.p(u, h, v), *hall.p(U, H, V), block)

    def lintel(u, v, U, V):
        box(u, -2, v, U, -2, V, BASE)
        box(u, -1, v, U, 2, V, PAPER)
        box(u, 3, v, U, 3, V, EDGE)

    def light(u, v, cool=False):
        trim = "led_cover_2" if cool else "led_cover"
        for a in (u, u+1):
            if s.get(*hall.p(a, 3, v)) == "air":
                s.set(*hall.p(a, 4, v), PRISM)
                s.set(*hall.p(a, 3, v), f"tidalshow:{trim}[facing=down]")

    # Trim each shell and keep short stretches of tube beyond the aperture.
    # Small service voids below the carpet house each connected pair.
    if i:
        box(-5, -4, -22, 34, 5, 22, "smooth_sandstone")
    box(-4, -2, -21, 33, 3, 21, "air")
    box(-4, -3, -21, 33, -3, 21, FELT)
    box(-4, 4, -21, 33, 4, 21, CEILING)
    for v in (-22, 22):
        lintel(-4, v, 33, v)
    for u in (-4, 33):
        lintel(u, -21, u, 21)
    for u in (2, 24):
        lintel(u, -21, u, 21)
        box(u, -2, -2, u, 2, 2, "air")
    # Two side passages repeat the same crooked double pier, low return
    # three-way junction and pocket of darker carpet. No signage is needed.
    for side in (-1, 1):
        v = lambda n: n*side
        for u, w, U, W in ((4, 6, 7, 7), (6, 7, 7, 12), (11, 11, 12, 14),
                            (11, 13, 18, 14), (9, 18, 10, 21), (16, 19, 22, 20),
                            (20, 11, 21, 12), (27, 11, 28, 18), (30, 17, 33, 18)):
            lintel(u, v(w), U, v(W))
        for u in (2, 24):
            box(u, -2, v(15), u, 2, v(17), "air")
        for u in (-2, 4, 10, 16, 21, 27, 31):
            light(u, v(16), i == 3)
            if u != 16:
                light(u, v(9), i == 3)
        # The blue and red mouths are actual separate dry flumes terminating
        # in darkness. Their lips protrude from the wallpaper by half a block.
        colour = "blue_concrete" if (side == -1) ^ (i == 2) else "red_concrete"
        box(24, -2, v(4), 24, 2, v(8), "air")
        box(25, -2, v(4), 31, 2, v(8), "black_concrete")
        box(25, -2, v(4), 30, 2, v(8), "air")
        s.rail([hall.p(23, 0, v(6)), hall.p(29, 0, v(6))], colour, r=1.36,
               ride=False, wet=False, closed=True)
        # Small splayed jambs on all three apertures.
        for w in (3, 9):
            lintel(23, v(w), 24, v(w))
        box(23, 3, v(3), 24, 3, v(9), EDGE)

    # A visual refrain. The dividing wall moves sides, a lamp goes dark,
    # then tile replaces the carpet and water starts seeping under the wall.
    lintel(11, -5, 12, -4)
    lintel(16, 5, 17, 6)
    for u in (5, 12, 20):
        if not (i == 2 and u == 12):
            light(u, 0, i == 3)
        for side in (-1, 1):
            if i != 2 or side == -1:
                light(u, 6*side, i == 3)
    if i == 1:
        lintel(12, -11, 12, -6)
        lintel(18, 7, 20, 7)
    if i == 2:
        lintel(16, 6, 16, 13)
        box(8, 3, 7, 22, 3, 8, CEILING)
    if i == 3:
        for side in (-1, 1):
            box(3, -4, side*3, 23, -4, side*13, TILE)
            box(3, -3, side*3, 23, -3, side*13, "water")
            box(5, -3, side*2, 23, -3, side*2, TILE)
            for u in (7, 15, 21):
                s.set(*hall.p(u, -4, side*8), PRISM)
    if i == 0:
        # The neighbouring corridor reappears behind the false wall. Leave
        # the receiver clear along x48..56 without cutting the blue tube.
        box(-4, -2, -2, 2, 2, 2, "air")
        box(31, -2, -11, 33, 2, -7, "air")


def build(s):
    for i, hall in enumerate(HALLS):
        furnish(s, i, hall)
