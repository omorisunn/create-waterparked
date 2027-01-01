"""Two buildable, powered bridges for the air harbour.

The sole moving elements are assembled by Create. Both slides and their
supports sit on the same glued steelwork. Coordinates are stage-local.
"""

from nbtlib import Byte as B
from nbtlib import Compound as C
from nbtlib import Float as F
from nbtlib import Int as I
from nbtlib import String as S

from worldbuild import MOD

IRON = "create:industrial_iron_block"
SEAM = "create:brass_casing"
BRASS = "create:brass_block"
TEAL = "waxed_oxidized_cut_copper"
MINT = "waxed_weathered_cut_copper"
WHITE = "smooth_quartz"
DARK = "dark_prismarine"
RED = "red_concrete"
GOLD = "ochre_froglight"


def _tower(s, x, h):
    """Four fluted steel columns with a visible cross brace every seven blocks."""
    for y in range(h + 1):
        cap = y <= 1 or y >= h - 1
        band = y % 7
        for u in range(-3, 4):
            for v in range(-3, 4):
                outer = max(abs(u), abs(v))
                inner = min(abs(u), abs(v))
                if outer == 3 and inner == 3:
                    continue
                block = None
                if cap:
                    block = IRON if outer < 3 else SEAM if inner == 2 else TEAL
                elif outer == 2 and inner == 2:
                    block = SEAM if band == 0 else IRON
                elif outer == 3 and inner == 2:
                    block = BRASS if band == 0 else MINT
                elif outer == 2 and (not band or inner == min(2, abs(band - 3))):
                    block = SEAM if not band else WHITE
                elif outer == 1:
                    block = GOLD if band in (2, 3, 4) else DARK
                elif outer == 3 and not band:
                    block = IRON
                if block:
                    s.set(x + u, y, v, block)


def _truss(s, left, right, y, rim):
    """A rigid, open cantilever with lights at the tips and two pennant gates."""
    mid = (left + right) // 2
    for x in range(left, right + 1):
        end = min(x - left, right - x)
        cross = end in (0, 4, 8, 12) or x == mid
        s.set(x, y, 0, SEAM if cross else IRON)
        for side in (-1, 1):
            if cross:
                for d in range(1, 5):
                    s.set(x, y, side * d, IRON if d < 4 else SEAM)
            s.set(x, y, side * 5, BRASS if cross else TEAL)
            s.set(x, y + 2, side * 5, WHITE if cross else rim)
            if cross or end % 2:
                s.set(x, y + 1, side * 5, GOLD if cross else IRON)
            if end == 0:
                s.set(x, y + 3, side * 5, GOLD)
    # Keep the pennants at rail height. Tall poles here would cross
    # the silhouette of the ferry throughout the second flight.
    for x, height in ((left + 8, 7), (right - 4, 5)):
        for side in (-1, 1):
            z = side * 5
            for rise in range(3, height+1):
                block = SEAM if rise == 3 else GOLD if rise == height else BRASS
                s.set(x, y + rise, z, block)
            for dx in range(1, 5):
                for row in range(1, 2 if dx == 4 else 3):
                    s.set(x + dx, y + height - row, z, WHITE if dx == 2 else rim)
    for x in range(mid - 3, mid + 4):
        for z in range(-3, 4):
            d = (x - mid) ** 2 + z * z
            if 0 < d <= 10:
                s.set(x, y, z, SEAM if d >= 8 else DARK)


def _machine(a, p, state, kind, **data):
    # Idle until the stage has tickets for the full assembly and the glue is in
    # place. The first motor speed change creates the real kinetic network.
    a.put(p, "create:" + state, C(id=S("create:" + kind), Speed=F(0), NeedsSpeedUpdate=B(1), **data))


def install(a, anchors):
    """Install after build_rails. The caller may already have fitted support posts."""
    assert not a.r, "The harbour drives face +Y and +X in world coordinates"
    s = a.stage
    for left, right, y, top, rim in ((48, 78, 33, 29, RED), (94, 120, 23, 16, TEAL)):
        mid = (left + right) // 2
        _tower(s, mid, top)
        _truss(s, left, right, y, rim)
        hosts = {base for point, base in anchors.items() if left <= point[0] <= right and point[2] == 0}
        assert {left, right} <= {p[0] for p in hosts}, (left, right, hosts)
        for x, height, z in hosts:
            assert z == 0 and y < height <= y + 13, (x, height, z)
            assert s.get(x, height, z).startswith(MOD + "waterslide_anchor")
            for row in range(y + 1, height):
                if s.get(x, row, z) == "air":
                    s.set(x, row, z, SEAM if row == height - 1 else IRON)

    # The brass collar stays on the tower while the 31-block deck swings.
    for u in range(-3, 4):
        for v in range(-3, 4):
            d = u * u + v * v
            if 0 < d <= 10:
                s.set(63 + u, 30, v, BRASS if d >= 8 else IRON)
                s.set(63 + u, 31, v, GOLD if d == 9 else TEAL)
            if 3 < d <= 5:
                s.set(63 + u, 32, v, SEAM)
    s.set(63, 30, 0, IRON)
    _machine(a, (63, 31, 0), "creative_motor[facing=up]", "motor", ScrollValue=I(0))
    _machine(a, (63, 32, 0), "mechanical_bearing[facing=up]", "mechanical_bearing",
             ScrollValue=I(2), Running=B(0), Angle=F(0))

    # Fourteen real extension blocks. The dock is two blocks out and the
    # raised position is thirteen, so neither stop runs into a hard limit.
    # Keep clearance behind the tail for Create's swept collision check.
    for row in (6, 7):
        s.set(107, row, 0, "air")
    # The two guide cheeks stop below the lowest deck position.
    for side in (-1, 1):
        for row in range(17, 21):
            for x in range(105, 110):
                s.set(x, row, side * 2, SEAM if row in (17, 20) else TEAL if x % 2 else GOLD)
        for z in range(-1, 2):
            s.set(107 + side * 2, 20, z, IRON)
    s.set(108, 20, 0, SEAM)
    _machine(a, (106, 20, 0), "creative_motor[facing=east]", "motor", ScrollValue=I(0))
    _machine(a, (107, 20, 0), "sticky_mechanical_piston[facing=up,axis_along_first=true,state=extended]",
             "mechanical_piston", ScrollValue=I(2), Running=B(0), Offset=F(2), ExtensionLength=I(14))
    for row in (*range(8, 20), 21):
        s.set(107, row, 0, "create:piston_extension_pole[facing=up]")
    s.set(107, 22, 0, "create:mechanical_piston_head[facing=up,type=sticky]")
