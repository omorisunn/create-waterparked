# Pool construction and rescue

Find tiles and fixtures in Waterpark – Building, and the stopwatch, rescue ring and depth gauge in Waterpark – Items.
Hold the Ponder key (W by default) over a new item to see the corresponding demonstration.

## Build a swimming lane

1. Put dye in the middle of a crafting grid and plain terracotta above, below and on both sides. This makes four tiles. Alternatively, stonecut one dyed terracotta into one matching tile. Surround a dye with eight tiles to recolor them together.
2. Stonecut one tile into two slabs or one stair. All sixteen glazes support both shapes. Stairs and single slabs can hold water. Use a pickaxe to collect them.
3. Stack two white tiles vertically with blue dye between them for two straight lane markings. Stonecut a straight marking into a corner, end or arrow. Place one facing along the lane and right-click it with a Create wrench to rotate it clockwise in 90° steps.
4. Trim the pool with wave borders, brass railings, ladders and always-on pool lamps. A brass signal lamp shows a red bar at rest and a green arrow when powered. Wire a lever to the lamp for a manual start signal. It does not physically block entry.

## Add signs and lane ropes

* Mount a brass pool sign on a railing, floor, wall or ceiling. With both hands empty, sneak and right-click to cycle through three directions, swimming, slides, no diving, lifeguard and depths of one to three meters. Right-click without sneaking to read the symbol. Turn standing and hanging signs with a wrench.
* To craft two signs, place a pool tile between two brass nuggets, with a brass sheet above the tile and a stick below.
* For eight pieces of floating lane rope, place red, white and red wool in a row, with string, a brass nugget and string directly beneath. Right-click a still water source to lay a section. Use a wrench to turn the rope. It lets swimmers pass and drops if you drain the source.

## Start a race

Place a brass starting block facing the pool. A wrench rotates the arrow. Stand on top and right-click the top face with an empty main hand to jump forward. Keep the takeoff area clear and check the landing area yourself. Walking over the platform does not activate it. Each start sends a ten-tick redstone pulse to nearby lamps or timing circuits.

Craft it with a pool tile above a slimeball, and brass sheets on the left, right and below. The [Tideway example](../examples/pool-deck/README.md) includes two starting lanes.

Craft a **brass stopwatch** by combining a clock, brass sheet, cogwheel and stone button in any order. Carry an idle watch in your off hand to start it automatically at takeoff. A jump leaves an existing run in progress. Right-click the watch to stop at the finish or to start another run manually. Sneak right-click clears the current run and both saved results.

Hold the watch in either hand to see the elapsed time. It keeps counting while stowed. Each watch saves its own last and best times. The server measures in game ticks, so each tick counts as 0.05 seconds even when the server slows down.

## Install a finish pad

Place redstone dust in the center of a crafting table, a brass sheet above and below, and a pool tile on either side. Mount the **brass finish pad** on the vertical wall at the far end of the lane, just below the waterline. It can hold a water source and lets swimmers move freely.

Touch the checkered face with a running watch in either hand. Swimming into the same water block is not enough. Two swimmers who finish together can each record a time. The pad sends a ten-tick redstone pulse through its backing block. Put a brass signal lamp on the wall above it for a visible finish.

## Check depth and help swimmers

| Tool | Shapeless recipe | Use |
| --- | --- | --- |
| Brass depth gauge | Brass sheet, cogwheel, glass pane, redstone dust and string | Right-click water. When submerged, the reading starts at eye level. |
| Rescue ring | Striped swim ring, lead, red dye and white wool | Right-click to throw toward the swimmer. Reusable after 20 seconds. |

The gauge counts contiguous water cells without collision shapes and reports the Y coordinate of the lowest water cell. It stops at a solid obstruction and reports depths over 64 blocks as out of range.

The needle starts in its resting position. A successful reading moves it along the dial and stores the depth on that gauge, even in an item frame. Hover over the gauge to read the exact number or an over-range warning. Aiming at dry ground leaves the last reading intact.

The ring helps one swimmer within three blocks of impact with a clear line of sight. Lowest remaining air fraction wins, with distance breaking ties. The ring replenishes air and grants five seconds of Water Breathing. The swimmer stays in control of their movement.

Use matching builds on the server and clients. Back up worlds before upgrading. Older versions cannot load the new content.
