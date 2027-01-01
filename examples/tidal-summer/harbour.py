"""The main-line express and the two-turn airship transfer.
The flight spans below are empty space between the ends of unconnected slides.
"""

from stages import coastline
from sky_course import ARRIVAL, DECK, GALLERY, KEEL, LIP, support
from worldbuild import sub

# Keep the flat train track and Create piston in world axes.
piers = {"skyport": ((208, 96, 288), 0), "coastline": ((-1328, 48, 304), 0)}


def line(points):
    return [(x, y, 0) for x, y in points]


def launch(s, runs):
    for points, shell, radius in runs:
        if s.path and s.path[-1]["points"][-1] != points[0]:
            s.flight([s.path[-1]["points"][-1], points[0]])
        s.rail(points, shell, r=radius, wet=False)


def _pier_underpass(s):
    # The upper platform carries the foot traffic while the flume bends
    # underneath it. Leave the west steps and the opposite terrace open.
    for x in range(-25, -9):
        lo, hi = max(-2, round(.68*(-x-13))-4), min(14, round(.72*(-x-10))+5)
        s.box(x, 58, lo, x, 61, hi, "air")
        s.box(x, 57, lo, x, 57, hi, "waxed_oxidized_cut_copper")
        s.box(x, 62, lo, x, 62, hi, "dark_oak_planks")
        for z in (lo, hi):
            s.set(x, 62, z, "waxed_cut_copper")
        if x % 4 == 0:
            s.set(x, 57, (lo+hi)//2, "sea_lantern")


def pistes(s):
    coast = s.name == "coastline"
    # The seated capsule must cross at slide centre height. Recess the
    # last two planks and keep a matching copper tread below the step.
    x, yc, z = coastline.APPROACH[0] if coast else (0, 60, 0)
    dx, dz, facing = (0, 1, "north") if coast else (-1, 0, "east")
    for w in range(-1, 2):
        for d in (1, 2):
            u, v = x + dx*d + dz*w, z + dz*d - dx*w
            s.set(u, yc, v, "air")
            s.set(u, yc-1, v, "waxed_cut_copper")
        s.set(x+dx*3+dz*w, yc+1, z+dz*3-dx*w,
              f"dark_oak_fence_gate[facing={facing},in_wall=false,open=false,powered=false]")
    if s.name == "skyport":
        # Incoming cyan tunnel passes under the walk-in deck. Its roof is
        # the approach for /tidal sky. The fence gates never enter the bore.
        # Come into the pier from the sheltered side. The opaque bend
        # keeps the distant hull out of sight until the tracking packets
        # for the new district have arrived.
        s.rail([(-29, 60, 13), (-20, 60, 5), (-9, 60, 0)],
               "cyan_concrete", closed=True, wet=False)
        s.rail(line([(-9, 60), (0, 60)]), "cyan_stained_glass", closed=True, wet=False)
        _pier_underpass(s)
        for x in range(-18, 0):
            s.box(x, 58, -2, x, 61, 2, "air")
            s.box(x, 62, -2, x, 62, 2, "dark_oak_planks")
            for z in (-2, 2):
                s.set(x, 62, z, "waxed_cut_copper")
                s.set(x, 63, z, f"dark_oak_fence[east={str(x < -1).lower()},west={str(x > -18).lower()},north=false,south=false,waterlogged=false]")
        for z in (-1, 0, 1):
            s.set(-3, 63, z, "dark_oak_fence_gate[facing=east,in_wall=false,open=false,powered=false]")
            for j in (0, 1):
                s.set(-20+j, 61+j, z, "dark_oak_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]")
        launch(s, [
            (line([(0, 60), (8, 58), (18, 53), (28, 46), (34, 46)]), "white_concrete", 1.6),
            (line([(48, 42), (56, 40), (63, 40), (71, 39), (78, 39)]), "orange_concrete", 1.7),
            # Give the rider a shallow descent into the throat. Leave ten
            # blocks between the throat and the drop for the last sideward
            # swing to settle before the 18-block flight to the vessel.
            (line([(94, 34), (104, 32), (110, 30), (120, 28)]), "light_blue_concrete", 1.7),
            (DECK, "yellow_concrete", 1.7),
            (ARRIVAL, "white_concrete", 1.7),
        ])
        x, y, z = ARRIVAL[-1]
        s.rail([ARRIVAL[-1], (x, y, z+12)], "cyan_stained_glass", closed=True, wet=False)
        s.transfer(GALLERY[0])
        s.rail(GALLERY, "cyan_stained_glass", closed=True, wet=False)
        s.look((24, 48, 0), (63, 40, 5), .45, 23)
        # Let the ship read broadside in the gap between the two bridges.
        # Hand the framing back to the approaching lip before the last jump.
        s.look((65, 40, 0), (168, 32, 15), .90, 31)
        s.look((94, 34, 0), (168, 32, 14), .92, 39)
        s.look(LIP, (LIP[0]-3, -1, LIP[2]+29), .5, 24)
    elif s.name == "coastline":
        # The factory arrives inside the concourse. The separate pedestrian
        # pier crosses the roof of the receiving tube and drops into its open
        # continuation, so walking onto the ride never trips the reverse door.
        s.rail([(8, 52, 92), coastline.APPROACH[0]], "orange_concrete", closed=True, wet=False)
        for x in range(6, 11):
            s.box(x, 50, 80, x, 53, 92, "air")
            s.box(x, 54, 80, x, 54, 92, "waxed_cut_copper" if x in (6, 10) else "dark_oak_planks")
            if x in (6, 10):
                for z in range(80, 93):
                    n, sdir = str(z > 80).lower(), str(z < 92).lower()
                    s.set(x, 55, z, f"dark_oak_fence[east=false,north={n},south={sdir},waterlogged=false,west=false]")
            else:
                s.set(x, 55, 83, "dark_oak_fence_gate[facing=north,in_wall=false,open=false,powered=false]")
        for x in (5, 11):
            for z in (81, 86, 91):
                s.box(x, 52, z, x, 54, z, "create:brass_casing")
        for x in range(7,10):
            s.set(x,53,93,"dark_oak_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]")
            s.set(x,54,92,"dark_oak_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]")
        launch(s, [
            (coastline.APPROACH, "tidalshow:observation_glass", 1.58),
            (line([(45, 34), (54, 32), (68, 31), (82, 31), (94, 30), (100, 30)]),
                "cyan_concrete", 1.65),
            (coastline.LANDING, "white_concrete", 1.62),
        ])
        s.rail([coastline.LANDING[-1], (221, 9, 0)], "orange_concrete", closed=True, wet=False)
        s.look((8, 52, 64), (31, 17, -7), .96, 28)
        s.look((8, 52, 38), (45, 18, -2), .98, 26)
        s.look((8, 51, 21), (54, 17, 0), .98, 21)
        s.look((14, 48, 7), (58, 19, 0), .86, 15)
        s.look((26, 44, 0), (58, 26, 0), .67, 14)
        s.look((51, 33, 0), (82, 29, -13), .5, 22)
        s.look((92, 31, 0), (121, 27, 16), .53, 25)
        s.look((126, 28, 0), (157, 16, -3), .46, 18)
    else:
        raise ValueError(s.name)


def mount(a):
    from geometry import localrot

    hosts = {p: localrot(sub(a.anchors[p], a.offset), -a.r) for p in a.stage.points()}
    if a.stage.name == "coastline":
        import sky_train

        from nbtlib import Byte
        # Standard wrench option. Keep the spine and let the narrow outside
        # brackets carry the glass without masking the passing coach.
        for point in coastline.APPROACH:
            a.tiles[a.anchors[point]]["SupportBracketVisible"] = Byte(0)
        sky_train.install(a, hosts)
        return

    import sky_create

    import sky_rigging
    sky_create.install(a, hosts)
    sky_rigging.tiles(a)
    fit_deck(a, hosts)


def fit_deck(a, hosts):
    """Cantilever each upper anchor so it cannot pierce the next turn."""
    for p in DECK:
        x, y, z = hosts[p]
        assert y > KEEL[1], (x, y, z)
        # The inside of the helix has a free gallery. Over the straight tails
        # the first and last posts can go directly to the keel.
        u, v = support(x, y, z)
        def girder(cx, cy, cz, tip=False, facing="up"):
            if a.stage.get(cx, cy, cz) == "air":
                from stages.skyship import SEAM, _girder
                collar = facing == "up" and (cy-KEEL[1]) % 8 == 1
                a.stage.set(cx, cy, cz, SEAM if tip or collar else _girder("copper", facing))
        for i in range(abs(u-x)):
            girder(x+i*((u>x)-(u<x)), y-1, z, i == 0, "east")
        for i in range(abs(v-z)):
            girder(u, y-1, z+i*((v>z)-(v<z)), i == 0 and u == x, "south")
        for cy in range(KEEL[1], y):
            girder(u, cy, v, cy == y-1)
