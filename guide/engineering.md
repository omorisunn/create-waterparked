# Engineering notes for the poolside expansion

The starting point is [1.0.1-beta](https://github.com/omorisunn/create-waterparked/commit/0d3450ddb814707ed89ea25cdd584a7a458dadd6). The new blocks and equipment use the existing mod namespace. Back up saves before installing. Both ends of a multiplayer connection need the same build, even though the slide flow payload format remains v11.

## Player-facing changes

- [Poolside](poolside.md) and [泳池施工与救援](poolside.zh-CN.md) cover the glazed tile set, lane markings, rails, ladders, lamps, signs, floating lane ropes and the start and finish of a timed race. A player's stopwatch keeps the current run, last time and best time in item data. Independent watches can finish together.
- The depth gauge measures a continuous clear water column. The rescue ring helps an unobstructed swimmer whose air is running low. Aiming checks for pool equipment respect solid obstructions and unloaded chunks.
- Twenty-one poolside Ponder lessons cover construction, racing, wayfinding, rescue, [terrace controls](terrace.md), [the entrance](entrance.md), [race results](race-results.md), [pool furniture](furniture.md), [changing booths](changing-rooms.md), [a staffed lifeguard station](lifeguard.md), [beach rallies](beach-court.md), [metered showers](rinse-showers.md), [springboards](springboards.md), [snow cones](snow-cones.md), [parasols](parasols.md), [swim hoops](swim-hoops.md), [currents](current-jets.md), [glass roofs](glasshouse.md), [planting](garden.md), [raft handling](raft-docks.md) and [directory signs](directory.md).
- [Skipjack](../examples/plunge-pool/README.md) includes a three-by-six landing area. The board checks the rider’s support at takeoff. The landing pool is optional. Normal collisions and fall damage still apply. [Driftwater Gardens](../examples/driftwater/README.md) combines the four standalone examples. [Waterfront](../examples/driftwater-plus/README.md) adds the Sundeck and Pavilion, two timed lanes with independent boards and a dry route to all six sites. [Grand Strand](../examples/grand-strand/README.md) extends the park with [Crosswind](../examples/beach-court/README.md) on the west and [Seabreeze](../examples/rinse-bay/README.md) on the east. A server test sweeps a player-sized collision box along the dry route from the entrance to the changing booths, six service marks and both showers. The connected pool windows use ordinary baked models. Redstone can retract an awning temporarily without erasing the manual setting.
- At [Snowdrop](../examples/ice-kiosk/README.md), three shavers share a recipe but have independent inventories. Each serving takes four turns, in either direction. [Sunburst](../examples/parasol-island/README.md) seats eighteen. A player supplies each real parasol. The schematic copies the colour of each socket and leaves it empty.
- [Oxbow](../examples/current-loop/README.md) runs a four-corner circuit on two water wheels. The jet code resolves overlapping thrust lines in a deterministic order and checks that the route contains unobstructed water sources. At [Reef Run](../examples/swim-slalom/README.md), a swimmer must travel through the aperture to pulse the lamp. [Meridian Baths](../examples/glasshouse/README.md) demonstrates joined sloping skylights and ridge lighting.
- [Sea Glass Landing](../examples/sea-glass/README.md) feeds each berth separately and checks the comparator lights before and after the two launches. The deployed boats must reconstruct the original named, dyed item stacks. [Lily Walk](../examples/lily-walk/README.md) connects three sites. The server checks water levels, individual schematic charges, dyed directions, stair clearance and all three hand-cranked shavers.

## Simulation and rendering

- The grab bar sends its pin, body yaw, arm pitch and confirmed load together. Both hands use the same ten-pixel reach. The torso faces the slide even when the player looks over a shoulder. The rendered head eases back to centre through the rear 180° seam. An interrupted charge stops moving the legs immediately after the last server interpolation step. An ordinary launch keeps the same seat so a dismount cannot insert a frame of the standing pose. On launch, the slide takes position and yaw and the joint angles fade over five game ticks. The hold payload drops three world-space doubles (24 bytes per update). Both peers use protocol 18.
- A water stream uses 90% of the configured drag coefficient. Other fluids keep their previous coefficients. Sweeper Jets rotate the clipped stream and its surface contact through the two-tick update interval. Whirlpool foam follows the radius, speed, impact and connected-water checks of the current. The renderer caches the wet segments per source and tick, including dry misses through multiple portal views.
- A springboard claims a physical sneak press until release. Keyboard repeat and changes to the crouch toggle cannot enter or cancel again. The forward key must have a fresh press after entry. A brass springboard uses its baked model at rest. Charging animates the hinged tip even if the rider started on the fixed base. The server confirms the held duration before a third-person somersault can start. The camera and collision box stay upright.
- Each roller section uses six staggered octagons. A vertex test on Mesa 25.0.7 compared four orientations at 128 RPM, sampling ten seconds at 144 Hz with the clock set to 24 hours. Identical successive angles dropped from 22.22% to 0%. The projected width of the six rollers varies by 0.215% from its minimum, down from 41.421% on the aligned four-sided model. These tests measure geometry and phase precision. Shader lighting and display refresh can still affect perceived flicker.

- Restoring a shaver or shower checks the loaded chunks within two blocks before reading neighbour power. A missing chunk cannot introduce a false signal change. The same check protects folding parasols.
- An empty slide network needs no flow traversal. The server publishes the dry geometry in layout order and withdraws the old jets and contact ranges. The lifecycle fixture checks two consecutive refills and drains.

- A level keeps a snapshot of its active attachment roles. Changes invalidate that snapshot. Handlers can remove or replace an attachment during a transfer, so every later call rechecks the binding.
- Slide sketch keys retain the corner modes when incoming handles are implicit. Adjacent radial samples share one ray. The seam keeps its original angle so that aperture tests use the same final chord.
- In long wet runs, each contact segment occupies one grid scale. Candidate order remains deterministic across scales. Co-flowing streams whose sample distances match exactly can reuse those distances during arbitration. Other paths keep the ordered union and interpolate split points.
- Moving tracks retain the integrated speed and time arrays. Static films keep their knots and skip the transport arrays.

- Index anchors per level and section. Keep immutable snapshots for scans that may unregister missing anchors. Wide searches visit occupied sections when that takes fewer lookups. Client ghost rendering only uses anchors in its own level.
- Reuse the same live slide spaces during a server tick. An empty dimension still handles field withdrawal, retries, assembly changes, deck scans and player baselines. Pending rafts wait at the lip while water geometry is rebuilt. A known empty scan allows normal ejection.
- A conveyor cut partitions cargo on both faces by world position. Tests cover a loaded middle segment, reversing a deck, rejoining it, save and reload, side branches and the length cap. Item handlers reject nonpositive extraction and respect each stack's limit.
- A returning roller claims only block entities from the current Sable plot. Reusing a retired plot in the same tick invalidates the four vanilla chunk lookup entries. Replaced or detached item handlers stop accepting calls. A parked roller releases passenger contacts. A turned roller uses the current shaft direction when it carries a mob. See the [return and recovery guide](roller-safety.md).
- The micro network processes active hosts in signed position order and keeps its 4,096-cell budget. A separate wake queue preserves callbacks during the final commit. Hosts made entirely of steady creative pumps and nozzles still mark their chunks dirty. Ports and signal sources keep full neighbor notifications.
- Reuse host-relative stream points and send only changed visual slots between refreshes. Write the same packed integers on the wire and preserve the first-use order of fluid samples. The client includes the whole stream in its render bounds, including bends that extend beyond the tip. Static pipe shells skip unused transforms in the dynamic passes. The tilting bucket reuses the same clipped polygon buffer for each candidate liquid level.
- Release attachment registrations, pending water solves, ride frames, feeder scans and routing tables for a closing dimension. The cargo ledger stays in SavedData. A repeated unload leaves other dimensions intact.
- Grab bars and accelerators look up hosts on the traversed edges. The route signature includes both adjacent wall profiles, traversal direction and the current water generation. A reverse-mounted accelerator still works, while a chord joining separate parts of the route cannot trigger a boost.
- Reuse immutable flow snapshots per space and invalidate dimension-specific data on removal. Index inlet candidates by location while keeping original tie order. Resolve jet intersections at segment boundaries, update nozzle direction on replacement and check the current world for obstructions.
- Build wet contact candidates from complete surface segments. A contact lookup and a rendered surface now share row geometry. The water solver reuses frame projections, skips unnecessary arbitration for uncontested runs and computes liquid texture progression in a single pass. Repeated snapshots reuse identical frames. A jet-only change retains the slide body and texture coordinates.
- Cache small hydraulic circuit plans with a retention limit. Keep the current water balance, throughput, obstacle and spill calculations live.
- Build slide entry candidates lazily for repeated queries in one physics step. Reuse player movement in each space, reject invalid motion and fall back to direct scans for small or impractically wide queries. Share validated slide mouths with the belt feeder.
- Encode published flow frames directly into packet pages. Client decoding can read a complete set of pages in order without joining their byte arrays. Assembly counts a duplicate page only once and rejects inconsistent contents. The writer drains complete 47 KiB pages while encoding long runs, preserving only the partial tail. It reuses one unregistered heap buffer of at most 512 KiB across snapshots. Nested writers and later retries keep their own cursors. Server shutdown releases the spare buffer.
- Track tube geometry inputs in both rendering paths, including neighbor profiles, support settings, smoothing, wall thickness and texture borders. Local edits refresh affected joints and adjacent curves. Tube model storage is bounded, and sprite edge detection reads the original image supplied by NeoForge.
- Rollers track each conveyor face independently. Restore item identities on a keyframe, discard stale references and account for pending insertions and removals when dismantling a deck. Reuse the lower-face collision sweep and compute spin targets once per tick instead of scanning cargo from every roller each frame.
- Static and moving tube visuals group profiles by the same 1/512 bins. The cache compares the full bin arrays after a hash match. Editing an unrelated handle does not change the local geometry revision. Fallback rendering receives the active sector preview.
- Mesh generation shares fluid strip rows and skips invisible layers. World water outside a known view frustum can be culled. Uncertain projections, alternate shader cameras and Ponder retain the full render path.
- Long conveyor sections hand off to their neighbors without crossing lanes or ticking a stack twice. Hinges check the configured length before consuming a shaft. Cooldowns belong to the affected controller. When a loaded deck is relocated or merged, reset its insertion segment while retaining the non-null direction required by Create's item serializer.

### Pool.7 measurements

These comparisons use isolated Java 21 fixtures. They measure the named operation only. Frame rate and whole-server tick time depend on the world, render path and hardware.

- The micro network reuses one cleared map when the same hosts stay active. In an isolated batch covering a 4,096-host plane, temporary allocation went from 168,085 to 4,045 bytes per pass. This trades repeated allocation for up to about 164 kB of reusable table capacity in that simulation. Grid edits, idle networks and dimension unloads release the table. Timing varied across repeated runs.
- A change in occupancy now builds one 3 × 3 × 3 grid and optimizes it once. The original and new builders agreed on ordered boxes, faces, edges and closest points for 1,922 grids. They also agreed on 185,172 ray and contact samples. A two-cell fountain needed 696 bytes to construct its shape, down from 1,424. Both versions reuse the resulting shape until occupancy changes.
- The slide surface renderer reuses strip coordinates. A draw pass without scene creation allocated 1,152 bytes per frame in seven fixtures and 7,488 bytes in one interrupted run before the change. The same eight passes measured zero temporary bytes after it. Mesh creation still allocates. The comparisons cover near and far views, Ponder, a jet, lava, still water, gaps and end caps.

### Pool.8 spillway checks

One sheet can span several steps when other emitters use up the budget of 256 falls. The old solver reused the first columns’ collision results. In a 257-column replay, unloading a downstream chunk after the first step could still debit all 12,850 mB. Now the solver stages only the geometric paths. It checks the current world and receivers for the whole row before charging it. The dedicated test leaves one slot after 255 showers, inserts a stone wall and requires all three deferred columns to stop on the wall.

- A loaded air block or a selected micro grid permits consecutive probes in that block to share a clearance check. Occupied microcells still stop flow. In the 256-column fixture, 1,280 host checks replaced 15,872 full world probes. A detached loop with trivial callbacks took a median of 150 µs, down from 194 µs, with 8,616 bytes of allocation in both versions.
- For a single uninterrupted 4,096-cell sheet, more than 1,365 blocks wide, validation is concentrated on the paying step. A synthetic clear step peaked at 6.06 ms, up from 1.93 ms. The solver retained 15.70 MB while waiting, up from 6.38 MB, and 1.63 MB after two dry turns. Waiting memory was flat or lower through 512 columns. These measurements exclude game-world lookups and rendering. Divide exceptionally wide curtains into separate rows when peak step cost matters.

### Pool.9 measurements

- For a straight sheet wider than two fall budgets, the server now shares the arc across columns. The same 4,096-column pending solver occupied 6.59 MB, down from 15.70 MB. A detached replay with air blocks measured 2.06 ms of median CPU time on the settlement step, down from 6.12 ms in that paired run. The whole sheet still needs validation in one step. Complicated collision shapes can cost considerably more.
- With a separate pump changing speed each step, a 257-column sheet previously kept all 12,850 mB for 36 steps. Keeping its geometry through unrelated drive changes let it pay on the second step. Turning the row invalidates the old geometry even if its origin and length stay the same.
- Detached accounting for 128 single-fluid jets allocated 256 bytes per step, down from 8,272. With 128 distinct tagged fluids, moving the first two entries into an ordered map cost an extra 256 bytes per step. These are isolated allocation measurements.

## Reproduce the checks

Start with the [build instructions](../README.md#build). Use one Gradle process at a time in a given checkout.

| Command | What it covers |
| --- | --- |
| `./gradlew clean build` | Standalone regression fixtures, generated resources and the final mod jar. Includes the presence of the mixins, required resources and isolation of test code. |
| `./gradlew test` | Check the packaged mod for missing model parents, blockstate models, textures, recipe unlocks, translation keys and formatting arguments. |
| `./gradlew -PpoolGameTests runGameTestServer` | Real registries and codecs, micro fountain lifecycle, server interactions, inventories, redstone, waterlogging and sample park structures. The task also checks the shutdown log for missed saves. |
| `./gradlew -PpoolStressTicks=12000 runGameTestServer` | Run the regular suite and repeat six in-game workloads. Use any integer from 120 through 2,000,000. |
| `./gradlew -PpoolColdRestart=deck01 runGameTestServer` | Run twice in the same checkout. The first launch writes two roller plots and a wall rivet, the second checks them after a full server restart. See [the two-stage test](cold-restart.md). |
| `./gradlew -PpoolIdleProfile runGameTestServer` | Isolated game-time and server Post fixture. Runs separately from the gameplay and endurance suites. |
| `./gradlew grabBarPoseTest springboardMotionTest` | Arm reach at raised and lowered grips, interruption, launch blending, alignment, foot contact and server-confirmed forward rotation. |
| `./gradlew slideFlowBenchmark` | Seeded comparisons of exhaustive and indexed mouth queries, full frames and projected vectors, plus liquid texture coordinates. |
| `./gradlew microHydraulicsBenchmark` | Repeatable flume, pump, circuit, free jet and 16 × 16 spillway workloads. |

The benchmark tasks are opt-in. Compare checksums first. For timings, use the same JDK and host with no other builds running. CPU time and allocated bytes apply to the measured operations. In-game frame rate and server tick time also depend on the world, other mods, render backend, player activity and hardware.


## Measuring the empty controller

Use a Java 21 HotSpot JVM. The idle fixture checks for empty dimensions and zero players, advances only the test clock and calls the slide controller. It restores the clock in a `finally` block. The report covers server-thread CPU time and bytes allocated per call. It excludes normal chunk, entity and rendering ticks.

Warm up for 200,000 calls. Collect 21 rounds of 5,000 calls and compare the two medians independently. Run each build more than once and examine the per-round numbers for compiler activity or machine load before attributing a timing change to a particular patch. The result does not measure server TPS.

## Running the endurance suite

One batch uses six independent structures. Every 40 simulated ticks it rebuilds four fountains, obstructs their jets, removes the obstructions, reconciles water volumes and checks that removed cells stopped advancing. A mock swimmer completes laps of different lengths while the finish lamp resets. A separate station cycles a copied seat, a copy of a rescue reel with its ring missing and a three-place results board. The test checks that the reel releases its reservation under steady power and the previous board is removed. Each tick the cargo fixture reloads a different two-lane inventory. Every tenth tick the hydraulic solver changes the active sources, then sends its fields through the page codec and compares the re-encoded bytes. Every 600 ticks a dense, 2,401-row edge tests a write of at least five pages between the short messages.

The dispatch fixture alternates two named and dyed rafts. A glass barrier prevents the first pulse from launching a boat. Removing it while keeping power on must leave the raft packed. A second pulse launches exactly one boat, a braked current holds it in place, then a motor-driven jet moves it toward an attendant. The attendant retrieves it with a hook. Each 80-tick cycle checks both item components and rejects duplicate or missing boats and loose items.

The GameTest server advances as fast as it can. A 192,000-tick run represents 2 hours 40 minutes at normal game speed. The log prints progress every 12,000 ticks and at completion. Heap samples include short-lived objects and garbage collection time is cumulative over the whole JVM. Inspect retained objects after comparable collections before attributing any growth to the mod.

### Long-run reference

On 27 December 2026, the five fixtures in `bcf971d` completed 2,000,000 steps apiece on a dedicated GameTest server built from `109b0cb`. The five structures ticked in parallel, for 27 hours, 46 minutes and 40 seconds of simulated play at 20 TPS. The time from the first test step to the last was about 2 hours and 41 minutes on a shared build host with no tick-rate cap.

| Check | Operations in the run |
| --- | ---: |
| Full 40-tick rebuild cycles across the set of four fountains | 50,000 |
| Swimming laps | 50,000 |
| Complete 60-tick station cycles | 33,333 |
| Cargo inventory reads | 2,000,000 |
| Hydraulic solves and page round trips | 200,000 |
| Dense edge checks within those round trips | 3,334 |

The server used OpenJDK 21, a maximum heap of 1,800 MiB and two JVM-visible processors. A live heap histogram near 1.5 million steps counted 4,195 objects in Waterparked classes. At 1,896,000 steps it counted 4,191. This sample excludes arrays and objects whose classes belong to Minecraft, the JVM or other mods. Use it to compare like workloads. It cannot establish that a world has no retained references.
