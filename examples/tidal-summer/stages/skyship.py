"""The Coralie, a 69-block airship carrying a two-turn spiral flume.

The keel, lift cell, rudder and engine pods share one six-connected hull.
The assembly contains no inventory, water, ticking machinery or gravity blocks.
The moving anchors are fitted over the promenade by the course builder.
"""

BOX = ((137, -10, -20), (199, 66, 48))
PIVOT = (168, -7, 14)

IRON = "create:industrial_iron_block"
BRASS = "create:brass_block"
SEAM = "create:brass_casing"
ENGINE = "create:copper_casing"
COPPER = "waxed_cut_copper"
TEAL = "waxed_oxidized_cut_copper"
WOOD = "stripped_dark_oak_wood"
TEAK = "jungle_planks"
DARK_KEEL = "dark_prismarine"
CANVAS = "aeronautics:white_envelope"
TAIL = "white_wool"
RUBY = "red_wool"
MANGO = "orange_wool"
LAMP = "ochre_froglight"

# Centred at y=22 above the keel. Test centres against semi-axes 22.5
# and 7.5, then retain a connected, closed skin instead of a solid ballast.
CELL_Y = 22


def _envelope(ship):
    for x in range(-22, 23):
        for y in range(-7, 8):
            for z in range(-7, 8):
                if 4 * (x*x + 9*(y*y + z*z)) > 45**2:
                    continue
                corner = (abs(x)+1)**2 + 9*((abs(y)+1)**2 + (abs(z)+1)**2)
                if 4 * corner > 45**2:
                    ship[x, CELL_Y + y, z] = CANVAS


def _fins(ship, paint, thread):
    # Keep the approaching end round and unobstructed. Trim only the
    # separate stabilisers at the far end, leaving the gas cell pure white.
    for x in range(13, 22):
        reach = min(9, x - 7, 30 - x)
        for d in range(3, reach+1):
            trim = paint if d == reach else thread if d == reach-1 else TAIL
            ship.setdefault((x, CELL_Y + d, 0), trim)
            for side in (-1, 1):
                ship.setdefault((x, CELL_Y, side*d), trim)


def _engines(ship, side, paint):
    # Two pushers, clear of both the passenger compartment and the rigging.
    z = side * 9
    for u in range(5, 10):
        ship[-9, 0, side * u] = IRON
    for y in range(1, 8):
        ship[-9, y, z] = SEAM if y in (1, 6) else IRON
    for x in range(-12, -5):
        for dy, dz in ((0, 0), (1, 0), (-1, 0), (0, 1), (0, -1)):
            ship[x, 7 + dy, z + dz] = (
                BRASS if x in (-12, -7) else TEAL if x == -6 else ENGINE
            )
    ship[-6, 7, z] = LAMP
    for dy, dz in ((0, 1), (1, 0), (0, -1), (-1, 0)):
        for d in (1, 2, 3):
            ship[-13, 7 + dy * d, z + dz * d] = paint if d == 3 else WOOD
        ship[-13, 7 + 2 * dy - dz, z + 2 * dz + dy] = COPPER
    ship[-13, 7, z] = BRASS
    ship[-14, 7, z] = LAMP


def _girder(material="industrial_iron", facing="up"):
    return f"createdeco:{material}_support[facing={facing},waterlogged=false]"


def _bracket(facing):
    return f"createdeco:brass_support_wedge[facing={facing},orientation=1,waterlogged=false]"


def _cradle(ship):
    # The load path stays visible from the flume. Two narrow truss bents
    # carry the crossheads, and two longerons cradle the white gas cell.
    for x in (-12, 12):
        for z in range(-6, 7):
            ship[x, 14, z] = SEAM if abs(z) in (6, 5, 0) else _girder("copper", "south")
        # Bolted bronze corbels reach inwards from the towers. Keeping these
        # in the transverse plane leaves a clear run for the diagonal stays.
        for side in (-1, 1):
            for h in range(3, 14):
                ship[x, h, 6*side] = SEAM if h in (3, 12) else _girder()
            ship[x, 13, 5*side] = _bracket("north" if side == 1 else "south")
            ship[x-1, 13, 6*side] = _bracket("west")
            ship[x+1, 13, 6*side] = _bracket("east")
            for h in (4, 12):
                ship[x, h, 7*side] = COPPER
            ship[x, 13, 7*side] = LAMP
            ship[x, 14, 7*side] = TEAL
            # Diagonal knees at deck level, away from the cable shrouds.
            for d in (-1, 1):
                ship[x+d, 3, 6*side] = BRASS
    for side in (-1, 1):
        for x in range(-16, 17):
            saddle = abs(x) in (0, 6, 12, 16)
            ship[x, 15, side*5] = SEAM if saddle or abs(x) in (1, 10, 14) else _girder("industrial_iron", "east")
            if saddle:
                # A short arm carries each saddle inboard to the curve. Never
                # replace a fabric block, even on the widest station.
                for z in range(2, 5):
                    ship.setdefault((x, 15, side*z), _girder("brass", "south"))
                for h in range(16, 22):
                    if (x, h, side*3) in ship:
                        break
                    ship[x, h, side*3] = COPPER if h == 16 else _girder("brass")
            if abs(x) in (5, 7, 15):
                ship[x, 2, side*6] = SEAM
        for x in range(-15, 16):
            ship[x, -1, side*5] = SEAM if abs(x) in (0, 8, 12, 15) else DARK_KEEL


def plans(paint=RUBY, thread=MANGO):
    """The docked ferries differ in tail and propeller trim only."""
    ship = {}
    _envelope(ship)
    _fins(ship, paint, thread)
    for x in range(-22, 23):
        ship[x, 0, 0] = BRASS if x in (-22, 0, 22) else IRON
        if abs(x) <= 15:
            ship[x, -1, 0] = SEAM if x % 5 == 0 else WOOD
    for side in (-1, 1):
        # A slotted teak deck with iron floor beams below the open flume.
        for x in range(-17, 18):
            rib = abs(x) in (0, 8, 15, 17)
            for z in range(1 if rib else 4, 7):
                ship[x, 0, z * side] = IRON if rib else TEAK
            ship[x, 1, 6 * side] = SEAM if rib else TEAL
            ship[x, 2, 6 * side] = LAMP if abs(x) in (4, 12, 17) else COPPER
        for u in (-1, 1):
            for d in (16, 17):
                ship[d*u, 3, side*6] = BRASS
            ship[17*u, 4, side*6] = LAMP
        _engines(ship, side, paint)
    _cradle(ship)
    return ship


# Draw the vessel bow-to-stern along local X. Turn that axis onto world Z
# at the loading berth. Both flume mouths cross the ship at station -14,
# one high on the near side, the other low on the far side.
LIFT = 55
HANGERS = (-21, -7, 7, 21)


def _fabric(a, b):
    """Keep the outer voxel faces and stitch disconnected rings from inside."""
    import numpy as np
    from scipy.ndimage import label

    # Work in one octant so seams are mirrored. The strict ellipsoid has
    # the right silhouette but only edge contact at a few stepped diagonals.
    x, y, z = np.indices((35, 16, 16))
    q = x*x / a + (y*y + z*z) / b
    step = np.maximum((2*x+1) / a, (2*np.maximum(y, z)+1) / b)
    skin = (q <= 1) & (q + step > 1)
    bands, _ = label(np.pad(skin, ((0, 1),)*3))
    joins = {}
    # One fabric block per neighbouring pair of bands is enough for
    # Sable's face search. Do not fill the rest of the interior with mass.
    for i, j, k in np.argwhere((q <= 1) & ~skin & (q + step*1.25 > 1)):
        adjacent = frozenset((bands[i+1, j, k], bands[i, j+1, k], bands[i, j, k+1])) - {0}
        if len(adjacent) > 1:
            joins.setdefault(adjacent, (i, j, k))
    for pos in joins.values():
        skin[pos] = True
    return skin


def _lift_cell(ship):
    a, b = 34.125**2, 15.125**2
    skin = _fabric(a, b)
    for x in range(-34, 35):
        for v in range(-15, 16):
            for z in range(-15, 16):
                q = x*x / a + (v*v + z*z) / b
                if skin[abs(x), abs(v), abs(z)]:
                    ship[x, LIFT + v, z] = CANVAS
                elif abs(x) == 21 and q > 1:
                    # Two narrow cloth bands under the outer saddles.
                    inward = max(0, abs(v)-1)**2 + max(0, abs(z)-1)**2
                    if x*x / a + inward / b <= 1:
                        clasp = v == 0 or (v < 0 and abs(z) in (5, 10))
                        ship[x, LIFT + v, z] = SEAM if clasp else "smooth_sandstone"

    # A swept rudder and matching fins. Nothing cuts into the white cell.
    for x in range(17, 33):
        reach = min(18, x - 3, 44 - x)
        for d in range(6, reach + 1):
            stripe = reach - d
            trim = RUBY if stripe == 0 else MANGO if stripe == 1 else TAIL
            if (x, LIFT + d, 0) not in ship and x*x / a + d*d / b > 1:
                ship[x, LIFT + d, 0] = trim
                for side in (-1, 1):
                    ship[x, LIFT, d * side] = trim


def _promenade(ship):
    # Two long stringers, a keel, and the annular inspection walk underneath
    # all possible helix anchors. The bays between beams are open to the sea.
    for x in range(-30, 31):
        rib = abs(x) in (0, 7, 21, 25, 30)
        width = min(20, 45 - abs(x))
        ship[x, 0, 0] = BRASS if rib else IRON
        for z in range(1, width+1):
            r2 = x*x + z*z
            if rib:
                block = SEAM if z in (7, 14, 20) else _girder("industrial_iron", "south")
            elif (abs(x), z) in ((6, 4), (10, 4), (6, 6)):
                block = SEAM
            elif abs(x) == 5 and z <= 14:
                # Inboard landings for the upper turn's cantilevered pylons.
                block = SEAM if z in (5, 8, 10) else _girder("copper", "south")
            elif z == 5 and abs(x) <= 14:
                block = SEAM if abs(x) in (8, 10) else _girder("copper", "east")
            elif x == -14 or 13**2 <= r2 < 15**2:
                block = TEAK if 13**2 < r2 < 14.6**2 else COPPER
            elif z == width or (z == 6 and abs(x) <= 25):
                block = DARK_KEEL
            elif z >= width - 2:
                block = TEAK
            else:
                continue
            for side in (-1, 1):
                ship[x, 0, z * side] = block
        if abs(x) <= 25:
            ship[x, -1, 0] = SEAM if rib else WOOD
        if abs(x) <= 19:
            ship[x, -2, 0] = TEAL if rib else DARK_KEEL
    for side in (-1, 1):
        # Copper rub rails above the slotted deck, with brass tie plates
        # and inset running lights. The outer rail carries the lower hooks.
        for x in range(-25, 26):
            if x == -14:
                continue  # direct support for the upper inlet and lower exit
            station = abs(x) in (3, 7, 9, 18, 21, 25)
            ship[x, 1, side*20] = SEAM if station else TEAL
            ship[x, 3, side*22] = SEAM if station else COPPER
            if station or x % 5 == 0:
                ship[x, 2, side*20] = BRASS if station else LAMP
                ship[x, 3, side*20] = IRON
                ship[x, 3, side*21] = _girder("brass", "south")
            if abs(x) in (7, 21, 25):
                for z in range(7, 21):
                    ship[x, -1, z*side] = SEAM if z == 14 else DARK_KEEL
                for z in (7, 14, 20):
                    ship[x, -2, z*side] = LAMP


def _outriggers(ship):
    """The two landing balconies sit directly below the ends of the flume."""
    for side in (-1, 1):
        for d in range(18, 31):
            width = min(4, 32 - d)
            for u in range(-width, width + 1):
                station = -14 + u
                if d < 21 and u:
                    continue
                edge = abs(u) == width
                ship[station, 0, d*side] = (SEAM if u == 0 and d in (22, 30)
                                            else TEAL if edge else TEAK)
                if edge and d >= 21:
                    ship[station, 1, d*side] = COPPER
                    if d in (21, 26, 30):
                        ship[station, 2, d*side] = LAMP
            ship[-14, -1, d*side] = SEAM if d in (18, 22, 29, 30) else DARK_KEEL
            if d <= 26:
                ship[-14, -2, d*side] = _girder("copper", "south")


def _wheelhouse(ship):
    """A lit, stepped pilot house aft, opposite the two propellers."""
    for x in range(21, 29):
        for z in range(-5, 6):
            corner = x in (21, 28) and abs(z) == 5
            rim = x in (21, 28) or abs(z) == 5
            if corner:
                continue
            if rim:
                post = (x in (21, 28) and z in (-4, 0, 4)) or x in (22, 25, 27)
                ship[x, 1, z] = SEAM if post else DARK_KEEL
                ship[x, 2, z] = COPPER
                ship[x, 3, z] = TEAK
                for y in range(4, 7):
                    ship[x, y, z] = BRASS if post else "light_blue_stained_glass"
                ship[x, 7, z] = SEAM if post else "smooth_sandstone"
            ship[x, 8, z] = TEAL if rim else COPPER
            if 22 <= x <= 27 and abs(z) <= 3:
                ship[x, 9, z] = TEAL
    for z in (-3, 3):
        ship[24, 7, z] = LAMP
    for h in range(10, 16):
        ship[25, h, 0] = _girder("brass") if h < 15 else LAMP
    for dx in range(1, 6):
        for h in range(13 if dx >= 4 else 12, 15):
            ship[25+dx, h, 0] = TAIL if dx in (2, 3) else RUBY


def _chines(ship):
    # Recess the portholes one block behind the main rub rail. The keel
    # draws in at both ends, leaving the open inspection well visible.
    for x in range(-27, 28):
        width = min(19, 44-abs(x))
        for side in (-1, 1):
            ship[x, -1, side*width] = SEAM if x % 7 == 0 else TEAL
            if abs(x) <= 25:
                glass = LAMP if x % 5 == 0 else BRASS if x % 5 == 1 else DARK_KEEL
                ship[x, -2, side*width] = glass
            if abs(x) <= 18:
                ship[x, -3, side*width] = COPPER


def _pusher(ship, side):
    # A radial planked rotor in front of each coopered engine, on the
    # inboard side of the two mouths. The transverse shaft is visible.
    z = side * 6
    for h in range(1, 17):
        ship[-25, h, z] = SEAM if h in (1, 5, 14) else _girder()
    for w in range(6):
        ship[-25, 17, side*w] = _girder("brass", "south")
    for x in range(-29, -21):
        for dy, dz in ((0, 0), (1, 0), (-1, 0), (0, 1), (0, -1)):
            ship[x, 17+dy, z+dz] = BRASS if x in (-29, -23) else TEAL if x == -22 else ENGINE
        if x in (-28, -24):
            for dy, dz in ((-1, -1), (-1, 1), (1, -1), (1, 1)):
                ship[x, 17+dy, z+dz] = COPPER
    ship[-22, 17, z] = LAMP
    ship[-30, 17, z] = BRASS
    ship[-31, 17, z] = LAMP
    for dy, dz in ((1, 0), (0, 1), (-1, 0), (0, -1)):
        for r in range(1, 6):
            ship[-30, 17+r*dy, z+r*dz] = (BRASS, WOOD, WOOD, MANGO, RUBY)[r-1]
            if r in (2, 3, 4):
                ship[-30, 17+r*dy-dz*side, z+r*dz+dy*side] = COPPER if r == 4 else TEAK


def _gantries(ship):
    # Crossheads sit just below the lift cell. Brass saddles follow its
    # lower surface. Attach each post to the fabric, never through it.
    for x in HANGERS:
        for z in range(-21, 22):
            joint = abs(z) in (0, 5, 10, 20, 21)
            ship[x, 35, z] = SEAM if joint else _girder("copper", "south")
        for side in (-1, 1):
            for z in (5, 10):
                for h in range(36, LIFT):
                    if (x, h, side*z) in ship:
                        break
                    ship[x, h, side*z] = COPPER if h == 36 else _girder("brass")
            # The open columns stand outside the flume. Put the diagonal
            # knees in the longitudinal plane so they never foul the entry.
            for h in range(4, 35):
                ship[x, h, side*20] = SEAM if h in (4, 14, 24, 33) else _girder()
            for dx in (-1, 1):
                ship[x+dx, 34, side*20] = _bracket("east" if dx > 0 else "west")
            for h in (5, 15, 25):
                ship[x + (1 if x < 0 else -1), h, side*20] = LAMP
            for h in (13, 23):
                for dx in (-1, 1):
                    ship[x+dx, h, side*20] = _bracket("east" if dx > 0 else "west")

    for side in (-1, 1):
        for x in range(-22, 23):
            if x not in HANGERS:
                ship[x, 35, side*21] = SEAM if abs(x) in (6, 8, 21) else _girder("brass", "east")
                ship[x, 35, side*5] = _girder("industrial_iron", "east")
            # Leave the full height clear for the two boarding windows.
            if -7 < x < 21 and x not in HANGERS:
                ship[x, 14, side*20] = _girder("copper", "east")
                ship[x, 24, side*20] = _girder("industrial_iron", "east")
        for x in (-7, 7):
            # The two inner truss bents frame the downward view through
            # the eye of the spiral, leaving a broad slot down its centre.
            for h in range(1, 35):
                ship[x, h, side*5] = SEAM if h in (1, 9, 17, 25, 34) else _girder("brass")
            for h in (9, 17, 25):
                for z in range(5):
                    ship[x, h, side*z] = LAMP if z == 0 else _girder("copper", "south")


def _signal_lamp(ship):
    """Hang a small version of the harbour beacon in the eye of the helix."""
    for z in range(-4, 5):
        ship[0, 35, z] = SEAM if z == 0 else _girder("brass", "south")
    for h in range(26, 35):
        ship[0, h, 0] = BRASS if h in (26, 32) else _girder()
    # Oxidised copper hood, brass collar and a tapered counterweight.
    for h, radius, trim in (
        (12, 0, BRASS), (13, 1, COPPER), (14, 2, TEAL), (15, 3, DARK_KEEL),
        (16, 3, BRASS), (22, 3, SEAM), (23, 4, TEAL), (24, 3, TEAL), (25, 2, COPPER),
    ):
        for x in range(-radius, radius + 1):
            for z in range(-radius, radius + 1):
                if x*x + z*z <= radius * (radius + 1):
                    ship[x, h, z] = trim
    for h in range(17, 22):
        for x in range(-2, 3):
            for z in range(-2, 3):
                if abs(x) == abs(z) == 2:
                    block = _girder("brass")
                elif max(abs(x), abs(z)) == 2:
                    block = "light_blue_stained_glass"
                else:
                    block = LAMP
                ship[x, h, z] = block


def flagship():
    """Full-size flying flume. The smaller sister ships keep their own plans."""
    ship = {}
    _lift_cell(ship)
    _promenade(ship)
    _outriggers(ship)
    _wheelhouse(ship)
    _chines(ship)
    _gantries(ship)
    _signal_lamp(ship)
    for side in (-1, 1):
        _pusher(ship, side)

    # Rotate directional Create Deco wedges and girders along with the hull.
    from geometry import rotvec, state_rot
    return {rotvec(p, 1): state_rot(state, 1) for p, state in ship.items()}


def build(s, dx=0, dy=0, dz=0):
    """Install the airborne ship before fitting the moving slide and its mounts."""
    x, y, z = PIVOT
    blocks = {}
    from sky_rigging import fit
    ship = flagship()
    fit(ship)
    for (i, j, k), material in ship.items():
        pos = x + i + dx, y + j + dy, z + k + dz
        if s.get(*pos) != "air":
            raise ValueError(("skyship obstruction", pos, s.get(*pos)))
        blocks[pos] = material
    for pos, material in blocks.items():
        s.set(*pos, material)
    return set(blocks)
