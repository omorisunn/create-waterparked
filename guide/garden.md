# A garden at the water’s edge

[简体中文](garden.zh-CN.md) · [Jade Courtyard schematic and material list](../examples/jade-courtyard/README.md)

Plant a flower bed beside the pool, train a wall of vines up a pillar and mark the water’s edge with floating lights. Hold the Ponder key (W by default) over any garden piece for a demonstration.

## Plant a border

1. Place **Glazed Pool Planters** side by side. Their rims join around rows, corners and islands. The soil comes with each planter.
2. Aim at the top with a small flower, fern or short grass. Each plant occupies the block above its bed. Harvest it normally. Use shears to keep a fern.
3. Fill one planter with a water bucket. Its droplet turns blue and the soil darkens. This source can hydrate nearby farmland while staying inside the ceramic walls. An empty bucket takes it back.
4. Put a comparator against the side with its input facing the planter. It reads **15** when full and **0** when empty. Each cell holds its own water, even in a joined bed.

Use a pickaxe to lift the planter. A filled planter leaves its source behind when removed, so drain it first on a dry terrace.

## Make a climbing screen

Stand facing the first **Brass Vine Trellis** and stack another on top. Aligned sections share their outer rails. Move against the vines from either side to climb. Leave room to step off onto the landing.

Place against a trellis to copy its direction. Sneak while placing to start a different direction, or turn a panel with a Create wrench. Clear the space before rotating it. A trellis can stand by itself or underwater.

## Light a route

Use a **Floating Lotus Lantern** on a still water source. The lantern occupies the air above it. You can also set one on an unplanted, filled planter.

- A bud gives off light level **3**. A swimmer at the surface, a boat or an inflatable raft can brush the lamp to open it at light level **14**. The lantern has no collision.
- One brief visit lights the flower for about three seconds. It stays open while a boat rests on it. Dropped items and fish leave the bud closed.
- Right-click with an empty hand to keep it open. Small blue clasps mark the fixed setting. Right-click again for automatic lighting.
- Leave a three-block-wide center lane for a [current jet](current-jets.md). Put the lanterns beside it and keep ladders, exits and the surface above them clear.

Pick up any garden piece with a sneaking wrench click. Collect lanterns before draining the water. When printing a schematic, check each source and refill any dry planters before replacing loose flowers or lamps. A copied lantern keeps its fixed setting. A passing raft’s temporary light resets.

## Crafting

Use a crafting table. Read each pattern from top to bottom. A dot means an empty slot.

| Result | Pattern | Ingredients |
|---|---|---|
| 2 Glazed Pool Planters | `DND` / `WCW` | D dirt, N brass nugget, W white pool tiles, C cyan pool tiles |
| 4 Brass Vine Trellises | `.L.` / `PIP` / `.L.` | L any leaves, P brass awning post, I iron bars |
| 2 Floating Lotus Lanterns | `F.F` / `NLN` / `P.P` | F any small flower, N brass nugget, L brass pool lamp, P lily pad |

Leaves and small flowers use the `minecraft:leaves` and `minecraft:small_flowers` item tags. The two slots of a pair can use different varieties.
