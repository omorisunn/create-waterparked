# Roller conveyor checks

## Spacing and automation

An inlet checks for space where the new load will sit, including arrivals accepted earlier in the same tick. A hopper and two perpendicular inputs can share a station. Leave one block of space between stack centres on the same face. The upper and lower faces queue independently. A load that rolls clear backwards frees the inlet. Hoppers, Create side inputs and dropped stacks respect the stack size stored on the item. A partial delivery leaves the remaining items with the source. Physical packages and rafts stay whole.

A Create press receives each crossed centre once, including loads moving against the drive. Both faces use one drive sample per step. A machine that reverses the shaft mid-step changes the direction of the whole row on the next step. With bulk pressing disabled, the remaining ingots wait on the approach side of the centre even when the shaft reverses during a stroke. A saved speed of −1 block per tick is now distinct from a missing speed tag. Older saves that omitted this value cannot recover the previous velocity.

When two opposing rows join, the new controller maps current and previous offsets to `pivot − offset` and reverses the sign of stored velocities. This keeps incoming cargo in place and preserves its motion through the join. A powered shaft can set a new travel direction on the next tick. A load crossing into a new controller after moving retains its previous offset for rendering and skips any second movement that tick. These handoff records expire without being written to a save. At an open end a rejected entity spawn leaves the original stack and its components on the conveyor for another attempt.

The server keeps valid cargo identifiers across saves and repairs duplicate or missing identifiers before the next update. If an offset is non-finite, the other position sample takes priority over the recorded inlet. A normal update assigns identifiers while serializing and only scans for stale references when the tracked count differs.

A saved tail waits while its controller chunk is absent. When the chunk becomes available it checks ownership before accepting automation. A missing controller or a different row at the old position triggers a rebuild. Neighbouring heads spread their maintenance over 20 ticks. The straight-row test checks one update per head per second and one per tick for 20 adjacent heads at 20 TPS.

Hinge recovery tries the last recorded offset first. The fallback walk reuses a position and checks availability when crossing chunks. For an aligned 64-cell row with no hinge and the default hint, the test counts 4 chunk checks, down from 64. All 64 block states still need inspection in that case.

## Repeating the checks

Use Java 21 and the same dependencies as the main build.

- `./gradlew rollerRoutingTest rollerMotionTest` checks both lane orders, turns, spacing, passenger contacts and motion. The spacing oracle checks object identity in 384 seeded queues of up to 512 loads, including duplicate offsets and departures.
- `./gradlew -PpoolGameTests runGameTestServer` exercises the actual blocks and Create behaviours. Look for the roller intake, speed, routing, handoff, hopper, depot, press and particle tests.
- `./gradlew rollerRoutingTest --args=--benchmark` adds a lane benchmark to the first task. This requires a JVM supporting per-thread CPU time and allocation counters. It does not start a game server.

Each measured pass rebuilds the links between neighbouring loads, looks up the neighbour in the actual direction of each load, then clears the links. The reference uses the two identity maps from pool.9. Both implementations see the same objects in the same order. Every pair must produce the same ordered checksum. The two-face workload interleaves upper and lower cargo and includes stationary and reversing loads.

The script alternates execution order and queue orientation. For each workload, 11 warm-up pairs precede 15 measured pairs. Each sample repeats a whole pass `floor(150000 / loads)` times. The printed ratio is the median of **paired** CPU times, which can differ from the ratio of the two individual medians.

| Loads | Faces | Indexed CPU divided by reference CPU, three JVM runs |
| ---: | ---: | :--- |
| 2 | 2 | 0.977 / 0.835 / 0.841 |
| 32 | 1 | 0.298 / 0.293 / 0.268 |
| 64 | 1 | 0.336 / 0.310 / 0.305 |
| 64 | 2 | 0.391 / 0.320 / 0.362 |
| 128 | 2 | 0.371 / 0.415 / 0.398 |
| 512 | 2 | 0.381 / 0.334 / 0.357 |

These samples used Temurin 21.0.13.1 with `-Xms256m -Xmx1g -Xbatch -XX:ActiveProcessorCount=2 -XX:+UseSerialGC` on a shared host. Both paths reuse storage after warm-up. With just one load on each face there are no links, and small differences can change sign on a different JVM run. Heap warm-up and JIT compilation affect the result. The benchmark excludes world queries, item processing, rendering, packet encoding and the rest of the server tick.

## Blocked cargo on a dedicated server

A separate NeoForge GameTest measured a complete inventory step in a loaded server world. The fixture built eastbound rows ending in andesite and placed one iron ingot per cell on each tested face. The two-face case also filled the lower lane directly, without simulating a hinge. Each ingot entered with a speed of 0.125 blocks per tick. After 20 steps the queue had stopped with each load 0.55 blocks into its cell.

The inventories shared a controller, movement helpers, dependencies and world. The reference used the inventory and neighbour code from `06049fc`, with renamed classes and an assertion against reaching a second controller. The candidate used the roller sources in `b168a8c`. Both ran their private `step()` through pre-bound method handles during one game tick. That isolates inventory work from the scheduler, scheduled network updates, world generation and rendering. These results describe a stopped queue. They do not estimate total server tick time or moving throughput.

| Cells | Faces | CPU time saved in three JVMs | Median | Bytes per step |
| ---: | ---: | :--- | ---: | ---: |
| 4 | 1 | 58.3% / 47.5% / 84.0% | 58.3% | 96 → 24 |
| 4 | 2 | 58.4% / 60.4% / 68.0% | 60.4% | 192 → 48 |
| 16 | 1 | 62.3% / 60.8% / 63.3% | 62.3% | 96 → 24 |
| 16 | 2 | 63.8% / 62.5% / 65.2% | 63.8% | 192 → 48 |
| 64 | 1 | 66.0% / 62.0% / 63.3% | 63.3% | 96 → 24 |
| 64 | 2 | 67.6% / 60.7% / 63.2% | 63.2% | 192 → 48 |

The test used Temurin 21.0.13.1 with `-Xms256m -Xmx1650m -Xbatch -XX:ActiveProcessorCount=2 -XX:+UseSerialGC`. For each case run 12 warm-up pairs then 15 measured pairs, alternating order. Each sample runs `max(128, 8192 / loads)` steps. Check positions, counts and lane membership after each pair. Read current-thread CPU time and allocated bytes from `ThreadMXBean`, then compare the two median samples within each JVM. The final columns report medians across the three JVMs on a shared host. The four-cell, one-face case varied most. Treat its median as a rough estimate.

## From the rollers to the pool

A raft leaving a short downhill run can still overhang the last roller. The launcher checks the plate against the actual tilted keel. A hinge pin, a neighbouring deck or the ceiling above a passenger still blocks the path. The boat keeps its heading and launch momentum through the rim. A submerged outlet releases it when the hull reaches water. The `RollerSlideGameTests` cover both hulls, all four headings, a three-block slide and pools one to three blocks deep. Two rides start in a second pool, use the passenger’s paddle input to board the powered rollers and follow the raft until it is afloat again.

The splash ray samples the water height at each column it crosses. In Minecraft 1.21.1 a water source in a deep pool can share a cached shape with an exposed source. Their surface heights differ by 1/9 of a block, enough for a pitched bow to miss the landing and lose its horizontal speed. The test alternates between covered and exposed water for both source and flowing states.

The server builds a grid of slide sections for each raft clearance check. It now includes only curves in the same space whose bounds intersect the route expanded by the hull's half-length and the nearest-section search radius. Nearby branches and parallel walls keep their original order. There is no grid to invalidate after editing a slide.

Use `./gradlew raftSlideEntryTest --args=--clearance-benchmark`. Both modes build the same grid and test 33 samples along a 16-block course for an empty 1×2 inflatable. The reference indexes the entire park. The candidate bounds the search to the route. Each row holds up to eight consecutive curves, with six blocks between rows. Only the first curve and its immediate continuation need indexing in this layout.

| Curves in the park | CPU time saved in three JVMs | Median | Bytes per route |
| ---: | :--- | ---: | ---: |
| 1 | Same code path | — | 10,896 → 10,896 |
| 8 | 19.0% / 27.5% / −3.3% | 19.0% | 32,776 → 14,184 |
| 32 | 60.5% / 79.6% / 64.6% | 64.6% | 107,608 → 14,184 |
| 128 | 91.2% / 90.9% / 93.7% | 91.2% | 406,648 → 14,184 |
| 512 | 97.7% / 98.5% / 98.0% | 98.0% | 1,602,520 → 14,184 |

These samples used Temurin 21.0.13.1 with `-Xmx1g -Xbatch -XX:ActiveProcessorCount=2 -XX:CICompilerCount=2`. Each JVM warms up on 3,000 routes, then runs seven measured pairs per layout with alternating order. Compare the two median thread CPU times within each JVM. Allocation is measured by the same thread. On short runs the timings varied even for the identical single-curve path. Tightly packed or winding courses may keep more curves. The measurements exclude trajectory generation, world collisions, water simulation and the rest of the server tick.

## Client contact sampling

Run `./gradlew rollerRoutingTest --args=--target-benchmark` to compare collecting contacts separately for each segment against sharing one collection along a straight run. Both paths use the same six-roller sampler, drift the loads through four positions, and check every output speed by checksum. A separate differential test covers rider footprints, opposite headings and both faces. A tilted run keeps per-segment projection.

These figures measure CPU spent sampling cargo. They exclude world entity searches, model drawing, GPU work and server simulation. Each populated face has one moving stack per segment. Six warm-up pairs precede eleven alternating measurements of 8,192 segment updates apiece. With the JVM settings above, the ratios of median shared time to median separate time were as follows.

| Segments | Faces | CPU ratios in three JVMs |
| ---: | ---: | :--- |
| 4 | 1 | 1.045 / 1.481 / 0.977 |
| 4 | 2 | 1.238 / 1.019 / 0.903 |
| 16 | 1 | 1.001 / 0.907 / 0.763 |
| 16 | 2 | 0.816 / 0.534 / 0.950 |
| 64 | 1 | 0.470 / 0.321 / 0.459 |
| 64 | 2 | 0.401 / 0.593 / 0.344 |
| 256 | 1 | 0.146 / 0.140 / 0.161 |
| 256 | 2 | 0.141 / 0.144 / 0.153 |

For four segments the median cargo-only cost rose about 2–5%. Over 64 segments it fell 54–60%. Each populated cell allocated the same 56 bytes per tick in both versions of this workload. In a loaded straight run the client also queries riders once per shared sample. The application can resample in the same tick when an inventory packet, drive or layout change arrives.

### Checking short runs in a real client

The cargo-only comparison omits the repeated entity lookup on a short row. A separate development client with Flywheel enabled measured the same two sampling layouts with a real `ClientLevel.getEntitiesOfClass(Entity::class.java, box)` call for each collection. Six 64-block rows were present. The test band contained no rider. The harness ran on Minecraft 1.21.1, NeoForge 21.1.248, Create 6.0.10 and Java 21 with two active processors, a 2 GB heap and software OpenGL.

To reproduce the comparison in a client test world, use an east-facing strip one block wide. Query from 1.3125 blocks below the base to 1.1875 above it. The separate path queries one cell at a time and the shared path queries the whole strip. Supply either no cargo or two synthetic contacts per cell at offsets .375 and .625, one on each face. The stationary case skips zero steps. The moving case uses .125 and .08 blocks per tick and the four offsets from the cargo-only benchmark. Compare the six output speeds of every cell by checksum.

The QA harness warmed up a four-block row, then visited lengths 2, 3, 4, 6, 8, 16, 32 and 64 in order. It alternated the paths for 7 warm-up pairs and 11 measured pairs per workload. One sample processed `max(64, 2048 / length)` row ticks. The table shows the median CPU time reduction over three sweeps in the same JVM, using the ratio of the two median thread CPU times in each sweep.

| Cells | Empty | Stationary, both faces | Moving, both faces |
| ---: | ---: | ---: | ---: |
| 2 | 42.1% | 32.0% | 40.6% |
| 3 | 55.6% | 59.0% | 39.2% |
| 4 | 50.3% | 47.7% | 28.8% |
| 8 | 52.6% | 48.0% | 33.1% |
| 16 | 62.0% | 69.2% | 41.6% |
| 64 | 55.1% | 78.1% | 65.0% |

All tested lengths benefited from one search per straight run, including the shortest occupied rows. These numbers describe sampling and an empty rider search. They cannot predict the effect on frame rate or tick rate. Crowded and tilted runs need separate measurements.

### Tilted contact boxes

Run `./gradlew rollerRoutingTest --args=--bounds-benchmark` to time one moving contact band and one rider box per pair. The reference uses the original arrays and immutable corner vectors. The shared helper reuses one local vector per box, preserving the eight Sable transforms. Both Flywheel and the server pickup strip use this helper. The checks compare exact corners in 128 rotated and non-uniformly scaled poses at each length of 1, 2, 16 and 64 cells.

The timing uses one-cell bands with 128 poses repeated 64 times per sample. There are 12 warm-up pairs and 15 measured pairs in alternating order. On the same Java 21 configuration as the lane test, the three median times were 421.3 → 275.6, 332.2 → 245.8 and 393.2 → 259.9 ns per band and rider. Median CPU time fell 33.9%. Allocation fell from 576 to 128 bytes per pair in all runs. The timing excludes entity queries, the rest of the animation and GPU work.

Create fan particles now follow the stack pivot, including sideways drift. The handler test checks both drift directions and every horizontal heading at 7/16 above the block base on the upper face and 9/16 below it on the lower face.

### Animation cache

A flight recording of the six-row client scene showed allocations for boxed positions and a Kotlin adapter in the frame callback. Both render paths now reuse the immutable block position and a shared deck factory. The cache still takes a copy of a mutable cursor.

For an isolated cache check, compare the long-keyed frame lookup at `c0a9839` and the current one in the same JVM. Use six 64-block rows with X from −32 through 31, Y = −57 and Z = 0, 2, 4, 6, 8, 10. Each sample visits all 384 positions 1,024 times, advancing a common render clock by 1/240 second after each pass and summing the identity hashes of the returned deck objects. Alternate order, discard 9 pairs, and take the median of 15 pairs per JVM. Across three Java 21 forks with `-Xbatch -XX:+UseSerialGC`, thread allocations fell from 40.02 to 0.02 bytes per lookup. The median of the three median thread CPU times fell from 53.9 to 20.7 ns. These figures cover the cache alone, excluding contact sampling and drawing.

## Roller model checks

The reference paths below are relative to Create's `src/main/resources/assets/create/models/block` at tag `mc1.21.1-6.0.10`. Element and face counts cover each JSON file alone. The density column counts faces whose UV spans correspond to 16 texels per block in both dimensions, after texture size and face rotation.

| Create reference | Elements | Faces at 16 px/block | Application on the roller |
| --- | ---: | ---: | --- |
| `shaft.json` | 1 | 6 of 6 | A single square spindle turns around its long axis. Its hidden ends need no quads. |
| `shaft_half.json` | 1 | 6 of 6 | Each hinge stub uses the opaque strip of `create:block/axis` and a centred `axis_top` cap. |
| `belt/middle.json` | 2 | 7 of 7 | Two straight side rails define the span between transfer points. |
| `belt_casing/horizontal_pulley.json` | 3 | 11 of 11 | The shaft ends meet an inset bearing plate. |
| `gearbox/block.json` | 3 | 12 of 16 | A dark gearbox socket separates the axle from its housing. |
| `chain_conveyor/block.json` | 10 | 25 of 34 | Casing edges and iron feet are drawn with UVs on the same rail. |
| `mechanical_roller/frame.json` | 5 | 20 of 24 | Each inclined stay uses one rotated element. The rails and cap are rectangular. |

The roller uses the installed Create textures via resource IDs. `rollerRoutingTest` checks all 78 faces across the four unique part models for pixel density and opacity, verifies that moving corners clear neighbouring spindles and the pivot, and checks the six item transforms. In the world the six spindle copies bring the ordinary segment to 36 faces, down from 48 in pool.9. A hinged segment with visible pins has 86, down from 168. These counts precede visibility culling.

### Checking indirect rendering on Mesa

Software rendering exposed missing spindles in a stress scene. Place six 64-block east-facing rows at Y = −57, X = −32 through 31, Z = 0, 2, 4, 6, 8 and 10. Stop the ends with andesite. Look straight down in spectator mode from (4.5, −52.6, 7.7) at yaw 180°. The affected view also occurred without a hinge, with the pool.9 renderer and models at `06049fc`, and after marking all instances dirty.

To distinguish the roller implementation from the backend, repeat the following control using Minecraft 1.21.1, NeoForge 21.1.248, Create 6.0.10, Ponder 1.0.82 and Flywheel 1.0.6. The clean test loaded only these mods and a local QA helper. Waterparked and Sable were absent.

1. Use a fresh default flat world, seed 41, render and simulation distance 5, fast graphics, default FOV and an 854 × 480 viewport. Keep the spectator at (0, −41, 29.5) during placement.
2. Place 2,304 vertical `create:shaft` blocks at Y = −57. Fill X = −32 through 31 for each Z from −18 through 17, placing three rows per server tick.
3. Look straight down at yaw 180° from (4.5, −46, 2.5). Count the 405 shaft caps with X = −9 through 17 and Z = −5 through 9, well inside the view. Compare indirect rendering on first load with instancing, then switch back to indirect and rebuild the renderer. For a full view move to (0, −31, 0).

The clean control yielded the same counts on Mesa 25.0.7 llvmpipe, LLVM 19.1.7, OpenGL 4.5, at both 128-bit and 256-bit vector widths.

| View | Flywheel backend | Shaft caps drawn |
| --- | --- | ---: |
| Near, first load | Indirect | 370 / 405 |
| Near | Instancing | 405 / 405 |
| Near, renderer rebuilt | Indirect | 390 / 405 |
| Far | Indirect | 2,304 / 2,304 |
| Near again | Indirect | 390 / 405 |

The QA helper read the indirect buffers after rendering. All 2,304 positions matched the CPU instances and all page entries were valid. For the central 405 cells the missing caps in each screenshot matched the omissions in Flywheel's draw index buffer after culling. The installed mod leaves the player's backend selection alone. These checks cover the tested software renderer only. Dedicated GPU behaviour remains unverified.

## Water under an inflatable

Free inflatables sample the highest water touching their hull at each server step. This includes boats crossing a roller inlet or leaving a slide. The sampler checks each intersecting chunk once and searches from the top down. Once a lower layer cannot raise the observed surface it stops searching that layer. The 0.025-block tolerance still covers a newly placed hull. Boats with gravity disabled skip the scan.

`RaftWaterLevelGameTests` compares the result with the earlier per-block search for 8,192 hull positions and headings plus nine samples around block edges and the flotation tolerance. It uses a real server level with exposed sources, flowing water and columns of varying depth. The two paths must return exactly the same height, including dry results.

Run `WATERPARKED_RAFT_BENCH=1 ./gradlew -PpoolGameTests runGameTestServer` to include the timing pass. It uses precomputed arrays of 512 boxes, eight passes per measurement and nine measurements per path after warming both methods. The order alternates. Each cell below shows the median server-thread CPU nanoseconds per query before and after grouping by chunk. The final column is the median of the three paired percentage reductions.

| Hull and surface | JVM 1 | JVM 2 | JVM 3 | CPU saved |
| :--- | ---: | ---: | ---: | ---: |
| 1×2 on still water | 1,622 → 1,172 | 809 → 583 | 952 → 761 | 27.7% |
| 2×2 on still water | 2,326 → 1,592 | 1,236 → 864 | 1,575 → 1,013 | 31.6% |
| 2×2 across varying depths | 1,831 → 974 | 823 → 523 | 1,484 → 816 | 45.0% |
| 1×2 above dry ground | 674 → 369 | 346 → 190 | 522 → 310 | 45.1% |

Median allocation across JVMs fell from 80 to 24 bytes per query in all four cases. Each run used a fresh NeoForge 21.1.248 server on a shared Linux host with JDK 21, two active processors, two compiler threads, serial GC and `-Xbatch`. World coordinates and host load varied. The measurements cover the water search alone. They do not estimate frame rate or total server tick time.

## Hull contact and hinge collision

For each moving hull, the first valid roller contact wins. Further contacts that tick can skip the controller lookup. A horizontal interior segment outside the hull centre can also skip it. Ends still check the stern and water intake. Rotated plots still transform the contact into local space. The tests in `RollerHullContactGameTests` include a family raft covering a 3×3 patch and travel in both directions across a seam.

The optional `roller-contact-probe` package builds a separate GameTest project from an extracted source tree. Its two paths run in the same JVM. The three launches below used JDK 21 and NeoForge 21.1.248 with two active processors, two compiler threads, serial GC and `-Xbatch`. Each launch measured two groups of 11 alternating rounds after warmup. Times and allocations are the medians of the six group medians. The percentage column takes the median of the six paired reductions.

| Server operation | CPU time before → after | Allocated bytes before → after | Paired CPU reduction |
|---|---:|---:|---:|
| 1×2 raft, 3 contacted cells | 329 → 158.5 ns | 144 → 64 | 50.5% |
| 2×2 raft, 9 contacted cells | 901.5 → 335 ns | 384 → 64 | 61.6% |
| One hinged collision shape query | 88,589 → 116.5 ns | 42,180 → 4 | 99.88% |

One contact round runs 4,096 complete sets of `entityInside` callbacks in cell order and verifies that the next motion claim selects the middle roller. Boat travel and passenger clearance take place outside the timed loop. One hinge round issues 256 collision queries with a player context across four facings and both hinge sides. The test checks the plate and both pin boxes against the earlier per-query union. These figures describe the measured calls only. JVM load, coordinates and world activity can change the absolute times.

A rider can still hit a beam beyond the inlet. `RollerPassengerClearanceGameTests` covers the pause before a low obstacle, automatic resumption after removal, a right-angle turn and a narrow post between occupied seats. A beam over an empty side seat leaves the route open.

## Boat orientation and seat offsets

When the hull points along a block axis, its passengers, pickup sweep and placement box can all read one of four immutable bases. Steering at other angles still builds the basis for that exact yaw. The test compares every vector and a seat offset with the previous calculation at 11,521 angles from −720° to 720°, plus the neighbouring floating-point values around the common axis headings.

Run `./gradlew raftSlideEntryTest --args=--pose-benchmark` to time a flat orientation and one seat transform. Each batch samples 32,768 headings. After 24 mixed warm-up pairs, each scenario uses 16 more warm-up pairs and 15 measured pairs in alternating order. The table reports medians of three JVM medians, measured on the current thread with `ThreadMXBean` on a shared host using Temurin 21.0.13.1, `-Xms96m -Xmx256m -Xbatch -XX:+UseSerialGC -XX:ActiveProcessorCount=1 -XX:CICompilerCount=2`.

| Headings | CPU time before → after | Allocated bytes before → after |
|---|---:|---:|
| Straight, 90° | 60.6 → 10.3 ns | 184 → 40 |
| Randomly selected axis headings | 64.9 → 25.9 ns | 184 → 40 |
| Half axis headings, half arbitrary | 63.0 → 43.7 ns | 184 → 112 |
| Arbitrary turns | 69.5 → 68.3 ns | 184 → 184 |

The straight case avoids allocating the basis and its three vectors. The remaining 40 bytes are the transformed seat position. Arbitrary turns varied from 2% faster to 25% slower across processes, with unchanged allocation. The results exclude collision queries, passenger movement, network traffic and rendering.

## Hopper reads and item landings

A hopper can read a roller again before the controller removes an extracted load. The inventory now checks the load's position before looking it up in the list of pending removals. A dropped item also needs its original speed only when the intake asks it to retry. A successful first attempt skips the weak map insertion and removal.

Run `WATERPARKED_ROLLER_BENCH=1 ./gradlew -PpoolGameTests runGameTestServer` and look for `Roller slot` and `Roller landing`. Both GameTests check the result of each timed batch against the previous algorithm. Each JVM runs 16 warm-up pairs and 11 measured pairs per case, alternating the order of the measured runs. The table gives the median of three process medians per column. The tests read the current thread's CPU and allocation counters with `ThreadMXBean` and round down to whole nanoseconds and bytes per call. These local server runs used Temurin 21.0.13.1 on a shared host with `-Xms256m -Xmx1650m -Xbatch -XX:ActiveProcessorCount=2 -XX:+UseSerialGC -XX:CICompilerCount=2`.

| Operation | CPU time before → after | Allocated bytes before → after |
|---|---:|---:|
| Slot read, 4 loads, 2 pending | 9 → 9 ns | 0 → 0 |
| Slot read, 16 loads, 8 pending | 39 → 19 ns | 0 → 0 |
| Slot read, 64 loads, none pending | 67 → 51 ns | 0 → 0 |
| Slot read, 64 loads, 1 pending | 96 → 61 ns | 0 → 0 |
| Slot read, 64 loads, 32 pending | 546 → 63 ns | 0 → 0 |
| Landing accepted immediately | 38 → 9 ns | 72 → 0 |
| Landing, 4 attempts per item | 19 → 19 ns | 18 → 18 |
| Landing, 16 attempts per item | 13 → 15 ns | 4 → 4 |

`RollerSlotLookupGameTests` reads 8,192 slot offsets in order per batch. With half of 64 loads awaiting removal, paired CPU reductions were 82%, 82% and 92%. `RollerEntryGameTests` reuses 64 item entities for 4,096 individual retention decisions per batch, accepting each on its final attempt. Immediate acceptance saved 71–81% of the measured CPU time. Repeated attempts kept the same allocation and cost up to 2 ns more per attempt. The measurements exclude collisions, stack copying, item insertion and the rest of the server tick.

## Idle roller controllers

New rows keep the controller, drive, rider scan and hinge state. Automation, cargo insertion and nonempty snapshots can create the inventory on demand. The disk reader recognizes only the original five inventory fields with their original types. It skips allocation when the item list and ID array are empty, the next load ID is 1 and the order is positive. Any other state, including a pending raft or delayed item, takes the regular read path.

A separate server using the pool.11.1 binary saved a three-cell controller in the untouched, reverse-ordered, delayed, loaded and drained states, plus its tail segment. A fresh process read and rewrote all six records. The retained inventories matched field by field apart from the sync tick. Refills on the untouched and drained rows received IDs 1 and 3 respectively. The same replica accepted seven old update tags, including demotion and promotion, then cleared on a new compact update.

`RollerIdleGameTests` checks server saves, old packets, controller demotion and reuse of the same inventory across full, empty and refilled updates. For 64 copper ingots, NeoForge's inventory signal goes 0 → 15 → 0. The roller has no direct analog output, so a vanilla comparator beside the row stays at zero. The test also sends a pristine snapshot without an inventory to a client that still has a load and a delayed item.

Run `WATERPARKED_ROLLER_BENCH=1 ./gradlew -PpoolGameTests runGameTestServer` and find the `Roller idle` lines. The same warm-up and three-JVM median protocol as the hopper cases uses 512 writes or 128 new block entities per batch. These runs used a 1,250 MiB maximum heap. Packet and save writes compare an explicitly materialized empty inventory with a pristine one. The initial update test creates a server-side block entity and applies `readClient` using each packet. The legacy load test uses identical disk data with and without constructing the inventory first.

| Operation | CPU time before → after | Allocated bytes before → after |
|---|---:|---:|
| Write an update tag | 540 → 389 ns | 1,264 → 840 |
| Write a disk snapshot | 1,081 → 707 ns | 1,936 → 1,512 |
| Construct and read an update | 2,042 → 913 ns | 1,424 → 840 |
| Construct and read an old disk snapshot | 1,360 → 1,422 ns | 1,728 → 1,144 |

Each column is a separate median. Paired CPU reductions ranged from 22.0% to 28.0% for updates, 3.0% to 48.7% for saves and 39.6% to 59.7% for initial updates. Legacy loading varied from 42.1% faster to 4.6% slower. Its median CPU time rose by 62 ns, while all three runs saved 584 allocated bytes per legacy read. These isolated operations do not measure frame rate or server tick time.

A single untouched controller's update tag measured 342 → 249 bytes with `FriendlyByteBuf.writeNbt`. The measurement excludes packet headers, compression, chunk I/O and network transit. A row with cargo or a used ID counter keeps its full inventory tag.

For the renderer check before the change to boat spacing, use a seven-cell eastbound row, a fixed camera and the Flywheel fallback. Place a stone stop at the outlet to hold back the built-in 32 rpm drive. Load 64 copper blocks, one inflatable boat, one gold block and one redstone block at zero-based offsets 3, 4, 5 and 6. Extract each through its segment handler, refill, then supply a pristine controller update at the same position and refill again. The integrated client reported 0 → 4 → 0 → 4 → 0 → 4 loads with the same block entity. At 854 × 480 the distant terrain was still loading in the first frame. Within the fixed 316 × 156 region containing the row, both clear frames matched every RGB pixel of the original empty row. The loaded frames differed in 2,986, 3,015 and 3,773 pixels. Both clear screenshots also matched one another across the entire frame.

For a replay with hull spacing enabled, insert the four loads at offsets 1, 3, 5 and 6. Check the current slot when extracting each load. The original pixel counts apply to the earlier layout.

## Space for loaded boats

Both inflatable models extend one block ahead of the centre and one behind it. On a straight roller line, each face now reserves space for the whole load. A stack of ordinary items or a package still takes one slot. Existing overlapping boats keep their order and spread apart when the leading boat moves. A controller keeps its load IDs through a save and reload. A transfer allocates an ID in the receiving controller's own sequence.

| Consecutive loads on the same face | Previous centre gap | Current centre gap |
| --- | ---: | ---: |
| Two ordinary stacks | 1 | 1 |
| One boat and one ordinary stack, in either order | 1 | 1.5 |
| Two boats, either size | 1 | 2 |

The server checks both pending and active loads on the same face. A hopper or Create belt gets the same answer during simulation and insertion. A removed load releases the space immediately. At a controller seam, the check follows only loaded, aligned rollers within reach. Even a line of single-cell controllers needs at most three additional controllers for a moving hull. Neighbour checks leave pristine inventories unallocated. Parallel lines and the opposite face stay independent.

At a solid stop, a boat's centre stays 0.999 blocks from the wall. The 0.001-block tolerance keeps the centre inside the final slot for extraction. Ordinary loads keep the 0.45-block margin. A boat already closer when a wall appears waits at its current position until the path opens. Feeders, machines and slide launches use their existing approach distances.

Run `./gradlew -PpoolGameTests runGameTestServer` to exercise the cases in `RollerHullsGameTests.kt`. These compare a four-cell row against smooth stone with the same row split between two or four controllers. A Creative Motor from Create drives the three rows at +120 and −120 rpm across a chunk boundary. The tests also reload overlapping hulls with IDs 107 and 112 and a next ID of 130. Custom names survive the transfers.

A separate flow test on those three rows feeds stacks of one to eight copper ingots, one stack every 16 ticks. The built-in 32 rpm drive delivered all 24 stacks in order. This is the tested input cadence. The test does not determine peak throughput.

## Queue checks with ordinary cargo

An offer first checks the likely occupied slot of a full queue or the nearest end load. This shortcut only rejects blocked offers. Every miss still checks the active and pending lists, including when another mod has reordered them. Each allocated inventory can retain two immutable endpoint coordinates. The lookup checks the coordinates against the current origin, length and direction. It reads the actual block, controller and loads each time, so replacing a stop within a single tick takes effect immediately.

The separate `roller-hull-probe` archive contains three server logs and the source snapshots. Before spacing is `2928b7e9`. The spacing and wall check is `afee2eb5`. The tuned version is `77811f2a`. Each server tested all three implementations on one loaded controller with 4, 16 and 64 cells. Each case rotated the order for 15 warm-up groups and 15 measured groups, using current-thread CPU time and allocated bytes on Temurin 21.0.13.1. The table shows median nanoseconds per operation across three JVMs. The last column gives the range of paired changes from the spacing and wall check to the tuned version. Negative percentages indicate less CPU time.

| Cells | Operation | Before spacing | Spacing and wall | Tuned | Paired change |
| ---: | --- | ---: | ---: | ---: | ---: |
| 4 | Step one full face | 168.1 | 168.0 | 145.7 | −13.3% to −3.1% |
| 4 | Step two full faces | 562.0 | 672.8 | 523.8 | −22.9% to −2.0% |
| 16 | Step one full face | 300.3 | 316.8 | 281.4 | −11.3% to −4.3% |
| 16 | Step two full faces | 550.8 | 608.3 | 596.0 | −12.1% to −2.0% |
| 64 | Step one full face | 954.5 | 947.3 | 889.9 | −21.4% to −3.7% |
| 64 | Step two full faces | 1,845.7 | 1,993.7 | 1,842.5 | −9.8% to −4.2% |
| 64 | Offer at full ends | 37.3 | 43.6 | 16.8 | −61.4% to −59.6% |
| 64 | Offer at full middle | 37.6 | 45.4 | 17.3 | −62.5% to −57.9% |
| 64 | Offer at empty ends | 21.9 | 79.6 | 71.8 | −14.8% to −2.7% |
| 64 | Offer at sparse middle | 36.3 | 47.3 | 49.0 | +0.9% to +13.0% |

A step advances the whole iron queue against an andesite stop. A simulated handler offer sends 64 copper ingots to alternating ends or to the middle. The sparse row has one load every four cells. Steady-state allocations dropped from 24 to 0 bytes per step for one face and from 48 to 0 for two. Empty endpoint offers went from 0 to 24 to 0 bytes across the three versions. These measurements exclude the retained coordinate objects.

Empty ends now have to check for a neighbouring hull. The sparse middle also cost more in these runs. The shared host had substantial timing variation, particularly in the second run. For example, the 16-cell full endpoint change ranged from −39.0% to +21.6%. These results describe individual inventory operations. Whole-server tick times, chunk loading and client frame rates were outside this test.
