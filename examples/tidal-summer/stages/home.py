"""The porch, the scrap-timber launch and the pool at the end of the ride."""

from math import cos, hypot, sin
from random import Random

NS = "create_waterparked:"
LAMP = NS + "brass_pool_lamp"
BRASS = "create:brass_block"
BEAM = "stripped_spruce_log"
GX = BEAM + "[axis=x]"
GZ = BEAM + "[axis=z]"
WHITE = NS + "white_pool_tiles"
BLUE = NS + "light_blue_pool_tiles"
TEAL = NS + "cyan_pool_tiles"
GOLD = NS + "yellow_pool_tiles"
RUBY = NS + "red_pool_tiles"
WOOD = "oak_planks"
SHADE = "spruce_planks"
ROOF = "waxed_oxidized_cut_copper"
CHAIN = "chain[axis=y]"
LIGHT = "lantern[hanging=true]"
LEAVES = "[persistent=true,distance=1]"
HEDGE = "oak_leaves" + LEAVES
SHRUB = "flowering_azalea_leaves" + LEAVES
BLOOMS = ("poppy", "azure_bluet", "dandelion", "cornflower", "red_tulip", "oxeye_daisy", "allium")
DOORS = [(-18, 1, -4), (-18, 1, -3)]
# Manual entrance. The world only supplies the starting position.
SPAWN = (-29.5, 1.0, -7.5)


def door_state(index, upper=False, opened=False):
    return (
        "oak_door[facing=east,hinge="
        + ("left", "right")[index]
        + ",half="
        + ("upper" if upper else "lower")
        + ",open="
        + ("true" if opened else "false")
        + "]"
    )


def set_doors(s, opened):
    for index, (x, y, z) in enumerate(DOORS):
        for dy in (0, 1):
            s.set(x, y + dy, z, door_state(index, dy, opened))


def _pane(axis):
    return "light_blue_stained_glass_pane[" + ("north=true,south=true]" if axis == "z" else "west=true,east=true]")


def _fence(s, x, y, z, length, axis="x", kind="spruce_fence"):
    ns = "north=true,south=true" if axis == "z" else "west=true,east=true"
    s.box(
        x,
        y,
        z,
        x + (length - 1 if axis == "x" else 0),
        y,
        z + (length - 1 if axis == "z" else 0),
        kind + "[" + ns + "]",
    )


def _pendant(s, x, ceiling, z, drop=2):
    if drop > 1:
        s.box(x, ceiling - drop + 1, z, x, ceiling - 1, z, CHAIN)
    s.set(x, ceiling - drop, z, LIGHT)


def _cottage(s):
    # The gable straddles the central hall. A second, lower copper roof shelters
    # the porch so the open doorway frames the bright garden on the way out.
    s.box(-34, 0, -11, -18, 0, 8, WOOD)
    for z in (-11, -6, 1, 8):
        s.box(-34, 0, z, -18, 0, z, GX)
    for x in (-34, -30, -18):
        s.box(x, 0, -11, x, 0, 8, GZ)
    for x in (-34, -18):
        s.box(x, 1, -11, x, 5, 8, "white_terracotta")
        s.box(x, 1, -11, x, 1, 8, WOOD)
        for z in (-11, -6, -1, 3, 8):
            s.box(x, 0, z, x, 6, z, BEAM)
        for z in (-9, 0, 5):
            s.box(x, 2, z, x, 4, z + 2, _pane("z"))
            s.box(x, 1, z, x, 1, z + 2, "stripped_oak_log[axis=z]")
        s.box(x, 5, -11, x, 5, 8, GZ)
    for z in (-11, 8):
        s.box(-34, 1, z, -18, 5, z, "white_terracotta")
        s.box(-34, 1, z, -18, 1, z, "stripped_oak_log[axis=x]")
        for x in (-34, -29, -24, -18):
            s.box(x, 1, z, x, 5, z, BEAM)
        for x in (-33, -28, -22):
            s.box(x, 2, z, x + 2, 4, z, _pane("x"))
        s.box(-34, 5, z, -18, 5, z, GX)
    s.box(-34, 6, -11, -18, 6, 8, "birch_planks")
    for x in (-32, -28, -23, -19):
        s.box(x, 5, -10, x, 5, 7, GZ)
    # Transom and an oak frame around the doors.
    for z in (-5, -2):
        s.box(-18, 1, z, -18, 4, z, "stripped_oak_log")
    s.box(-18, 3, -4, -18, 3, -3, "spruce_planks")
    s.box(-18, 4, -4, -18, 4, -3, _pane("z"))
    set_doors(s, False)

    for i in range(11):
        for z, facing in ((-12 + i, "south"), (9 - i, "north")):
            y = 6 + i
            for x in (-34, -18):
                if y > 6:
                    s.box(x, 7, z, x, y - 1, z, "white_terracotta")
                s.set(x, y, z, GX)
            s.box(-35, y, z, -17, y, z, ROOF + "_stairs[facing=" + facing + "]")
            for x in (-35, -17):
                s.set(x, y, z, "dark_oak_stairs[facing=" + facing + "]")
    for z in (-2, -1):
        s.box(-35, 17, z, -17, 17, z, "dark_prismarine_slab")
    for x in (-34, -18):
        s.box(x, 7, -2, x, 15, -2, BEAM)
        s.box(x, 7, -1, x, 15, -1, BEAM)
        s.box(x, 8, -9, x, 8, 6, GZ)
        s.box(x, 9, -4, x, 10, 1, _pane("z"))
        for z in (-2, -1):
            s.box(x, 9, z, x, 10, z, BEAM)
    for z in (-12, -11):
        s.box(-26, 1, z, -24, 11, z, "bricks")
    s.box(-26, 11, -12, -24, 11, -11, "polished_tuff")
    for x in (-26, -24):
        s.set(x, 12, -11, "flower_pot")

    # The span between the posts frames both door leaves and the whole stair.
    # Moving diagonally through either door does not require a second turn.
    s.box(-17, 0, -11, -14, 0, 8, SHADE)
    s.box(-14, 0, -11, -14, 0, 8, GZ)
    for x in range(-17, -13):
        s.box(x, 6, -11, x, 6, 8, ROOF + "_slab[type=" + ("top" if x < -15 else "bottom") + "]")
    s.box(-13, 5, -11, -13, 5, 8, ROOF + "_slab[type=top]")
    s.box(-14, 5, -11, -14, 5, 8, GZ)
    for z in (-11, -7, 2, 8):
        s.box(-14, 1, z, -14, 4, z, BEAM)
        s.set(-14, 1, z, "stone_bricks")
        s.set(-15, 4, z, "spruce_stairs[half=top,facing=east]")
    for z in (-9, -4, 1, 6):
        _pendant(s, -16, 6, z, 2)
    _fence(s, -14, 1, -10, 3, "z")
    _fence(s, -14, 1, 3, 5, "z")
    for z in (-7, 2):
        s.set(-13, 1, z, "flowering_azalea")
        s.set(-13, 0, z, "moss_block")
    for z in (1, 2, 3):
        s.set(
            -17,
            1,
            z,
            NS + f"slatted_pool_bench[facing=east,left={str(z != 1).lower()},right={str(z != 3).lower()}]",
        )
    s.set(-16, 1, 4, NS + "brass_cafe_table[axis=x]")
    s.set(-16, 2, 4, "lantern")
    for z in (-10, -9, -8):
        s.set(-17, 1, z, "spruce_slab[type=top]")
        s.set(-17, 2, z, ("potted_red_tulip", "potted_fern", "potted_blue_orchid")[z + 10])
    s.set(-17, 2, -7, NS + "brass_towel_rail[facing=east,folded=false]")


def _interior(s):
    # Reading corner, old hearth, cushions, coffee and a houseplant.
    s.box(-33, 1, -10, -31, 4, -10, "bookshelf")
    s.box(-33, 1, -9, -33, 4, -5, "bookshelf")
    s.set(-32, 1, -7, "lectern[facing=east]")
    s.set(-31, 1, -8, "spruce_planks")
    s.set(-31, 2, -8, "lantern")
    for x in (-29, -22):
        s.set(x, 1, -10, "spruce_slab[type=top]")
        s.set(x, 2, -10, "potted_poppy")
    s.box(-27, 0, -10, -23, 0, -9, "polished_andesite")
    s.box(-26, 1, -10, -24, 3, -10, "bricks")
    s.box(-26, 4, -10, -24, 5, -10, "polished_tuff")
    s.set(-25, 1, -10, "campfire[facing=south,lit=true]")
    s.set(-25, 2, -10, "air")
    for x in (-26, -24):
        s.set(x, 1, -9, "polished_andesite_stairs[facing=north]")
    s.set(-25, 1, -9, "iron_bars[west=true,east=true]")
    s.box(-27, 3, -9, -23, 3, -9, "dark_oak_slab[type=top]")
    s.set(-26, 4, -9, "candle[candles=3,lit=true]")
    s.set(-24, 4, -9, "potted_lily_of_the_valley")
    s.set(-25, 4, -10, "chiseled_tuff_bricks")
    for z in (-10, -9):
        s.box(-20, 1, z, -20, 4, z, "bookshelf")
    s.set(-20, 1, -8, "barrel[facing=west]")
    s.set(-20, 2, -8, "lantern")
    for x in range(-32, -23):
        for z in range(-5, 1):
            trim = min(x + 32, -24 - x, z + 5, -z)
            wool = "red" if trim == 0 else "white" if trim == 1 else "orange"
            s.set(x, 0, z, wool + "_wool")
    for x in range(-31, -25):
        s.set(x, 1, 0, "waxed_weathered_cut_copper_stairs[facing=south]")
        s.set(x, 1, -1, "waxed_weathered_cut_copper_slab")
    for x in (-32, -25):
        s.set(x, 1, 0, SHADE)
        s.set(x, 1, -1, "spruce_slab[type=top]")
        s.set(x, 2, 0, "lantern" if x == -32 else "potted_fern")
    for x in (-30, -29, -28):
        s.set(x, 1, -3, "dark_oak_stairs[half=top,facing=north]")
    s.set(-29, 2, -3, "cake[bites=2]")
    s.set(-28, 2, -3, "potted_azure_bluet")

    # Window seat, drapes and hooks on either side of the back door.
    for z in (-6, -1):
        s.box(-19, 1, z, -19, 4, z, "stripped_warped_stem")
        s.set(-19, 3, z, "waxed_cut_copper")
    s.box(-19, 4, -5, -19, 4, -2, "dark_oak_slab[type=bottom]")
    for z in (-5, -2):
        s.set(-19, 3, z, "lantern[hanging=true]")
    for z in range(-5, -1):
        s.set(-19, 0, z, "brown_wool")
    for x in range(-23, -19):
        for z in range(-5, -1):
            hem = z in (-5, -2)
            s.set(x, 0, z, ("white" if x in (-23, -20) else "red" if hem else "cyan") + "_wool")
    for z in (0, 1, 2):
        s.set(-19, 1, z, "spruce_stairs[facing=east]")
    s.set(-20, 1, 0, "moss_block")
    s.box(-20, 2, 0, -20, 3, 0, SHRUB)
    for x, z in [(-28, -7), (-23, -4), (-28, 3), (-23, 5)]:
        _pendant(s, x, 5, z, 2 if z > 0 else 1)

    # Kitchen behind an open beam partition. No text or item-frame entities.
    for x in (-32, -25, -20):
        s.box(x, 1, 2, x, 4, 2, BEAM)
    s.box(-33, 5, 2, -19, 5, 2, GX)
    s.box(-32, 1, 7, -20, 1, 7, "smooth_quartz")
    for x in (-32, -29, -27, -26, -23, -20):
        s.set(x, 1, 7, "barrel[facing=north]")
    for x in (-25, -24):
        s.set(x, 1, 7, "smoker[facing=north]")
        s.set(x, 4, 7, "smooth_stone_slab")
    s.set(-30, 1, 7, "water_cauldron[level=3]")
    s.set(-27, 2, 7, "potted_dandelion")
    s.set(-21, 2, 7, "cake")
    s.box(-28, 1, 4, -26, 1, 4, "oak_slab[type=top]")
    for x in (-28, -26):
        s.set(x, 1, 3, "spruce_stairs[facing=north]")
        s.set(x, 1, 5, "spruce_stairs[facing=south]")
    s.set(-27, 2, 4, "potted_red_tulip")


def _tree(s, rnd, x, base, z, height, kind="oak", broad=False):
    bark = kind + "_log"
    foliage = kind + "_leaves" + LEAVES
    if kind == "oak" and broad:
        foliage = "azalea_leaves" + LEAVES
    top = base + height
    s.box(x, base + 1, z, x, top, z, bark)
    spread = max(2, height // 3)
    crown = spread + int(broad)
    for i, (dx, dz) in enumerate(((1, 0), (0, -1), (-1, 0), (0, 1))):
        extent = spread + rnd.randint(0, 1)
        tip = (x + dx * extent, top - (i % 2) - 1, z + dz * extent)
        s.line((x, top - 3, z), tip, bark)
        s.ellipsoid(tip, (crown, max(2, crown - 1), crown), foliage)
        if broad:
            s.ellipsoid((tip[0], tip[1] - 1, tip[2]), (2, 1, 2), SHRUB if kind == "oak" else foliage)
    s.ellipsoid((x, top + 1, z), (crown + 1, crown, crown + 1), foliage)
    if broad:
        for dx, dz in ((1, 0), (0, -1), (-1, 0), (0, 1)):
            s.set(
                x + dx,
                base + 1,
                z,
                "oak_stairs[facing="
                + {(1, 0): "west", (0, -1): "south", (-1, 0): "east", (0, 1): "north"}[(dx, dz)]
                + "]",
            )


def _hills(s, rnd):
    # Keep a complete horizon even if the player walks round the back of the cottage.
    s.box(-95, -5, -95, 95, -2, 95, "stone")
    s.box(-95, -1, -95, 95, -1, 95, "dirt")
    s.box(-95, 0, -95, 95, 0, 95, "grass_block")
    height = {}
    for x in range(-95, 96):
        for z in range(-95, 96):
            d = max(abs(x - 3) - 51, abs(z) - 29)
            if d <= 0:
                continue
            depth = max(0, d - 22)
            waves = (
                1.0
                + 0.38 * sin(x * 0.095 + z * 0.11)
                + 0.2 * sin(x * 0.27 - z * 0.16)
                + 0.2 * cos(x * 0.075)
            )
            y = min(
                44,
                max(0, int(0.11 * d + 0.52 * depth * waves + min(1.0, d / 7.0) * sin(x * 0.23 + z * 0.08))),
            )
            # The east horizon stays just above the rear awning. Layered trees make
            # a readable silhouette through the cabin doors and over the flume.
            if x > 53:
                u = min(1.0, (x - 53) / 37.0)
                ridge = (
                    u
                    * u
                    * (3 - 2 * u)
                    * (
                        15
                        + 3.4 * cos(z * 0.089 + 0.7)
                        + 2.3 * sin(x * 0.14 - z * 0.1)
                        + 1.4 * sin(z * 0.24)
                    )
                )
                y = max(y, int(ridge + 0.28 * sin(x * 1.7 + z * 2.05)))
            if z > 87:
                t = (z - 87) / 8.0
                y = round(y * (1 - 0.53 * t * t))
            height[x, z] = y
            if y > 1:
                s.box(x, 0, z, x, y - 1, z, "stone" if y > 17 else "dirt")
            s.set(x, y, z, "grass_block")
            if rnd.randrange(17) == 0:
                s.set(x, y + 1, z, "short_grass" if rnd.randrange(5) else rnd.choice(BLOOMS))
    for x in range(-82, 85, 8):
        for z in range(-82, 85, 8):
            if (abs(x - 3) < 52 and abs(z) < 31) or rnd.random() < 0.34:
                continue
            tx, tz = x + rnd.randint(-2, 2), z + rnd.randint(-2, 2)
            _tree(
                s,
                rnd,
                tx,
                height.get((tx, tz), 0),
                tz,
                rnd.randint(5, 10),
                rnd.choice(("oak", "oak", "birch", "oak", "cherry")),
            )


def _flowerbed(s, rnd, x, z, dx, dz, flowers=BLOOMS):
    s.box(x, 0, z, x + dx - 1, 0, z + dz - 1, "moss_block")
    for tx in range(x, x + dx):
        for tz in range(z, z + dz):
            pick = rnd.random()
            if pick < 0.13:
                s.set(tx, 1, tz, rnd.choice((HEDGE, SHRUB)))
            elif pick < 0.8:
                s.set(tx, 1, tz, rnd.choice(flowers))


def _perimeter(s, rnd):
    for x in (-40, 50):
        _fence(s, x, 1, -18, 40, "z", "oak_fence")
        s.box(x + (-1 if x < 0 else 1), 1, -19, x + (-1 if x < 0 else 1), 2, 22, HEDGE)
        for z in range(-18, 23, 5):
            s.box(x, 1, z, x, 2, z, "stripped_oak_log")
            s.set(x, 3, z, "lantern" if z % 2 == 0 else "spruce_slab")
    for z in (-18, 22):
        _fence(s, -39, 1, z, 89, "x", "oak_fence")
        for x in range(-35, 50, 5):
            s.box(x, 1, z, x, 2, z, "stripped_oak_log")
            s.set(x, 3, z, "spruce_slab")
            s.box(
                x - 4,
                1,
                z + (1 if z > 0 else -1),
                x + 1,
                1 + rnd.randrange(3),
                z + (2 if z > 0 else -2),
                rnd.choice((HEDGE, SHRUB)),
            )
    for x, z, h, k in [
        (-12, -13, 9, "cherry"),
        (4, -12, 9, "oak"),
        (17, -12, 8, "birch"),
        (37, -14, 10, "cherry"),
        (47, 12, 8, "oak"),
        (25, 16, 8, "birch"),
        (11, 14, 10, "oak"),
        (-8, 14, 9, "cherry"),
        (-28, 14, 11, "oak"),
    ]:
        _tree(s, rnd, x, 0, z, h, k, k != "birch")
    for x in range(-40, 46, 3):
        _tree(s, rnd, x, 0, (-26 if x % 2 else 26), rnd.randint(5, 8), rnd.choice(("oak", "birch")))
    for z in (-13, -6, 4, 16):
        _tree(s, rnd, 57, 0, z, rnd.randint(8, 12), "oak")
    # A small kitchen garden under the cherry trees.
    for x in (-35, -32, -29, -26):
        s.box(x, 0, 11, x + 1, 0, 17, "podzol")
        for dz in range(11, 18):
            s.set(x, 1, dz, "sweet_berry_bush[age=3]" if x % 2 else "azalea")
            s.set(x + 1, 1, dz, rnd.choice(("flowering_azalea", "fern", "cornflower")))
    for x in (-20, -19, -18):
        s.set(x, 1, 11, "composter[level=5]")
    for x, z in [(-16, -15), (-1, -16), (18, -16), (29, 18), (-13, 18), (1, 18)]:
        _flowerbed(s, rnd, x, z, 9, 2)


def _garden(s, rnd):
    # The path starts under the porch. Broad joints between warm paving stones
    # lead to the oak stair treads, with low flowers kept out of the door sightline.
    centers = [(-13, -2), (-12, -2), (-11, -1), (-10, -1), (-9, 0), (-8, 0)]
    for x, z in centers:
        s.box(x, 0, z - 2, x, 0, z + 2, "moss_block")
        for dz in (-1, 0, 1):
            s.set(
                x,
                0,
                z + dz,
                rnd.choice(
                    ("andesite", "stone_bricks", "smooth_stone", "polished_andesite", "stone_bricks")
                ),
            )
        for dz in (-2, 2):
            s.set(x, 0, z + dz, "cobblestone" if x % 3 else "stone_bricks")
    s.set(-13, 0, -4, "polished_andesite")
    for x, z in [(-13, -7), (-11, -6), (-9, -5), (-12, 3), (-10, 3), (-8, 3)]:
        _flowerbed(s, rnd, x, z, 2, 2, ("azure_bluet", "red_tulip", "oxeye_daisy"))
    for x, z in [(-13, -7), (-9, 3), (-7, -4)]:
        s.set(x, 1, z, "cobblestone_wall")
        s.set(x, 2, z, "lantern")
    # A side footpath can be followed around the right of the slide to the pool.
    for x in range(-8, 22):
        z = 4 + round(1.4 * sin((x + 8) * 0.12))
        for dz in (0, 1):
            s.set(x, 0, z + dz, rnd.choice(("coarse_dirt", "andesite", "stone_bricks", "rooted_dirt")))
    for x, z, n in [(-6, -6, 7), (3, -6, 10), (15, 8, 6), (33, 15, 8)]:
        _flowerbed(s, rnd, x, z, n, 2)

    # Two towels, a smaller wash cloth and a basket.
    for x in (3, 12):
        s.box(x, 1, 10, x, 4, 10, BEAM)
        s.set(x, 5, 10, "spruce_slab")
    s.box(4, 4, 10, 11, 4, 10, "chain[axis=x]")
    for x, c in [(4, "red"), (7, "yellow"), (10, "cyan")]:
        for a in (x, x + 1):
            s.set(a, 3, 10, c + "_wool")
            s.set(a, 2, 10, "white_wool" if c != "yellow" else "air")
            if c != "yellow":
                s.set(a, 1, 10, c + "_wool")
    s.set(5, 1, 9, "composter[level=2]")
    s.set(5, 2, 9, "white_carpet")

    # Climbing roses on a timber pergola, with the family's little picnic set.
    s.box(-13, 0, 5, -5, 0, 10, "smooth_sandstone")
    for x in (-13, -6):
        for z in (5, 10):
            s.box(x, 1, z, x, 4, z, "stripped_oak_log")
            s.set(x, 1, z, "stone_bricks")
        s.box(x, 5, 4, x, 5, 11, GZ)
    for z in range(5, 11, 2):
        s.box(-14, 6, z, -5, 6, z, GX)
        for x in range(-13, -4):
            if rnd.random() < 0.65:
                s.set(x, 7, z, rnd.choice((HEDGE, SHRUB)))
                s.set(x, 7, z + 1, HEDGE)
    s.box(-10, 1, 7, -9, 1, 7, "dark_oak_slab[type=top]")
    s.set(-10, 2, 7, "cake[bites=3]")
    s.set(-9, 2, 7, "potted_dandelion")
    for x in (-11, -8):
        s.set(x, 1, 7, "spruce_stairs[facing=" + ("west" if x == -11 else "east") + "]")
    for x, z in [(-12, 5), (-7, 9)]:
        _pendant(s, x, 6, z, 2)


def _timber(s):
    for i, x in enumerate(range(-7, -3)):
        y = 1 + i
        # The path from the double doors meets the first tread diagonally.
        # Flare the two bottom steps so neither newel catches a player's shoulder.
        rail = 3 if i < 2 else 2
        if i:
            s.box(x, 1, 1 - rail, x, y - 1, rail - 1, SHADE)
        for z in range(1 - rail, rail):
            s.set(x, y, z, "oak_stairs[facing=east]")
        for z in (-rail, rail):
            s.box(x, 1, z, x, y, z, BEAM if i % 2 == 0 else SHADE)
            s.set(x, y + 1, z, "spruce_fence[east=true,west=true]")
            if i == 2:
                side = 3 if z > 0 else -3
                s.box(x, 1, side, x, y, side, BEAM)
                s.set(x, y + 1, side, "lantern")
    s.box(-3, 4, -2, -1, 4, 2, WOOD)
    # Keep the approach level to the last half block. The low tread clears
    # the seated rider's heels when entering from either side of the mouth.
    s.box(-1, 4, -1, -1, 4, 1, "oak_stairs[facing=west]")
    for z in (-2, 2):
        s.box(-3, 1, z, -3, 5, z, BEAM)
        _fence(s, -2, 5, z, 2)
        s.set(-3, 6, z, "lantern")
    for x in (-3, -1):
        s.box(x, 3, -2, x, 3, 2, GZ)
    # Re-used planks, individual trestles and two little brass ends per crossbar.
    for x, h in [(0, 3), (5, 2), (10, 2), (15, 2), (19, 1)]:
        s.box(x, h, -2, x, h, 2, GZ)
        if x == 0:
            # Rest the entry lip on a shallow timber tread.
            # Leave the lower tread above its anchor and below the water.
            s.box(0, 3, -1, 0, 3, 1, "spruce_slab[type=bottom]")
        for z in (-2, 2):
            s.box(x, 1, z, x, h, z, BEAM)
            s.set(x, h + 1, z, "oak_slab")
            s.set(x, 1, z, "cobblestone")
            s.set(x, h, z, "waxed_cut_copper" if x % 2 else SHADE)
    for z in (-2, 2):
        s.box(1, 2, z, 18, 2, z, "spruce_slab")
        for x in (5, 10, 15):
            s.set(x, 2, z, "waxed_cut_copper")
    # An old garden hose feeds the launch from the side, with a small brass tap.
    s.box(-2, 1, -3, -2, 4, -3, "waxed_weathered_cut_copper")
    s.box(-2, 0, -7, -2, 0, -3, "waxed_weathered_cut_copper")
    s.set(-2, 4, -3, BRASS)
    s.set(-2, 5, -3, "lever[face=floor,facing=east]")


def _sun(s, x, y, z):
    # The two-colour sun and the wave from the park pass, in the pool floor.
    for dx in range(-4, 5):
        for dz in range(-4, 5):
            if dx * dx + dz * dz <= 5:
                s.set(x + dx, y, z + dz, GOLD if dx * dx + dz * dz > 1 else WHITE)
            elif abs(dx) + abs(dz) == 4 and (dx == 0 or dz == 0 or abs(dx) == 2):
                s.set(x + dx, y, z + dz, GOLD)


def _pool(s):
    # Round the four corners with nested steps. Every water cell is enclosed
    # by the tiled basin, including the shallow bench on the far end.
    s.box(19, 0, -10, 43, 0, 10, "smooth_sandstone")
    for x in range(21, 42):
        for z in range(-8, 9):
            q = hypot(max(abs(x - 31) - 5, 0), max(abs(z) - 2, 0))
            if q > 5.6:
                continue
            if q >= 4.5:
                s.box(x, -2, z, x, 0, z, WHITE)
                s.set(x, -1, z, TEAL)
                if z in (-7, 7) or x in (21, 41):
                    s.set(x, 0, z, NS + "wave_border_tiles")
                continue
            level = -1 if x >= 39 else -2
            s.box(x, -3, z, x, level, z, BLUE if (x + z) % 7 else TEAL)
            if z in (-5, 5) and x in (26, 31, 36):
                s.set(x, level, z, LAMP)
            s.box(x, level + 1, z, x, 0, z, "water")
    # The return tube displaces four blocks of coping. Start with the
    # shallow, settled edge of the pool under its lip, including the last
    # trickle on the middle tile. Leaving air here starts a fluid update.
    s.box(21, 0, -1, 21, 0, 1, "water[level=1]")
    s.set(20, 0, 0, "water[level=2]")
    _sun(s, 32, -2, -1)
    for x in range(26, 38):
        s.set(x, -2, 4 + round(sin((x - 26) * 0.52)), WHITE)
    for z in (-2, 2):
        s.set(40, 0, z, NS + "brass_pool_ladder[facing=west,waterlogged=true]")
        s.set(41, 1, z, NS + "brass_pool_railing")
    # The patio repeats the front room's lanterns, oak beams and turquoise trim.
    s.box(42, 0, -8, 47, 0, 8, SHADE)
    for z in (-7, 7):
        s.box(42, 1, z, 42, 4, z, BEAM)
        s.box(47, 1, z, 47, 4, z, BEAM)
        s.box(42, 5, z, 47, 5, z, GX)
        _pendant(s, 44, 5, z, 2)
        s.set(43, 1, z, SHRUB)
    for x in (42, 47):
        s.box(x, 5, -7, x, 5, 7, GZ)
    for z in range(-8, 9):
        cloth = "red" if (z // 2) % 2 else "white"
        s.box(41, 6, z, 48, 6, z, cloth + "_wool")
        s.set(41, 5, z, cloth + "_wool")
        if z % 2 == 0:
            s.set(41, 4, z, cloth + "_wool")
    for z, dye in [(-4, "cyan"), (-2, "yellow"), (3, "red"), (5, "cyan")]:
        s.set(44, 1, z, NS + dye + "_sun_lounger[facing=west,backrest=raised]")
        s.set(43, 1, z, NS + dye + "_sun_lounger[facing=west,backrest=flat]")
    for z in (-3, 4):
        s.set(44, 1, z, NS + "brass_cafe_table[axis=z]")
        s.set(44, 2, z, "lantern")
    # A tiny drinks shelf and towels, deliberately domestic rather than a resort.
    for z in range(-5, 6):
        s.box(47, 1, z, 47, 3, z, "stripped_oak_log")
        s.set(47, 4, z, SHADE)
    for z in (-4, 3):
        s.set(46, 2, z, NS + "brass_towel_rail[facing=west,folded=false]")
    for z, deco in [(-1, "potted_blue_orchid"), (0, "cake"), (1, "potted_fern")]:
        s.set(46, 1, z, "barrel[facing=west]")
        s.set(46, 2, z, deco)
    for z in (-5, 5):
        _pendant(s, 42, 5, z, 2)

    # Pair of small parasols with low wooden ribs and striped beach towels.
    for x, z, c in [(26, -10, "red"), (35, 10, "cyan")]:
        for dx in range(-2, 3):
            for dz in range(-2, 3):
                d = abs(dx) + abs(dz)
                if d > 3:
                    continue
                y = 5 if d <= 1 else 4
                dye = c if dx == 0 or dz == 0 else "white"
                s.set(x + dx, y, z + dz, dye + "_wool")
                if d == 1:
                    s.set(x + dx, 4, z + dz, "spruce_slab[type=top]")
        s.set(x, 6, z, "oak_slab")
        s.box(x, 1, z, x, 4, z, "oak_fence")
        sign = -1 if z < 0 else 1
        for a in range(3):
            s.set(x + 2, 1, z + sign * a, ("white" if a == 1 else c) + "_carpet")
        s.set(x - 1, 1, z, NS + "brass_cafe_table[axis=x]")
        s.set(x - 1, 2, z, "potted_dandelion")


def build(s):
    rnd = Random(983019)
    _hills(s, rnd)
    _perimeter(s, rnd)
    _cottage(s)
    _interior(s)
    _garden(s, rnd)
    _timber(s)
    _pool(s)
    s.rail([(0, 5, 0), (4, 4, 0)], color="red_concrete")
    s.rail([(4, 4, 0), (10, 4, 0), (16, 4, 0)], color="red_concrete", closed=True)
    s.rail([(16, 4, 0), (22, 2, 0), (27, 1, 0)], color="red_concrete")
    s.cue((23, 2, 0), (26, 1, 1), "foam")
    s.cue((27, 1, 0), (29, 1, 0), "splash")
