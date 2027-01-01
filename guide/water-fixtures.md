# Fountains, raft arches and cascades

[简体中文](water-fixtures.zh-CN.md)

Connect a pumped pipe to the central inlet. Feed the Drench Tank, Timed Curtain, Segmented Spray Ring and Water Polo Goal from above. Feed the others from below, or set them on a filled Create tank. Inside a Micro Waterpark, use a Micro Copper Pipe and a Micro Brass Pump. Wrench a body to turn it. Measure spout ranges from centre to centre at the same height. Rocking Troughs land two blocks or two micro cells lower.

**Bucket feed for top inlets.** Place a Create Item Drain directly on the central top inlet of a Medium, Large or Jumbo **Showerhead, Drench Tank, Timed Curtain, Segmented Spray Ring or Water Polo Goal**. Right-click the drain with a water bucket. Each fixture draws only as much plain water as it can store. A bucket fed in from the side must finish draining first. A drain beside or beneath a fixture cannot feed it this way. For a bottom inlet, use a [pumped connection](fixture-fill.md).

| Device | Micro | Medium | Large | Jumbo |
|---|---|---|---|---|
| Bridge Spout reach | 3 cells | 3 blocks | 4 blocks | 5 blocks |
| Switch Spout reach | 2 cells | 2 blocks | 3 blocks | 4 blocks |
| Indexing Sprinkler reach | 2 cells | 2 blocks | 3 blocks | 4 blocks |
| Raft Arch reach | 5 cells | 5 blocks | 7 blocks | 9 blocks |
| Drench Tank and Timed Curtain capacity | 250 mB | 1 bucket | 4 buckets | 9 buckets |
| Pulse Geyser capacity | 200 mB | 1 bucket | 4 buckets | 9 buckets |
| Rocking Trough capacity | 125 mB | 500 mB | 2 buckets | 4,500 mB |
| Rocking Trough sideways offset | 1 cell | 1 block | 2 blocks | 3 blocks |
| Hydraulic Float, Hydraulic Diving Platform and Ball Spout capacity | 125 mB | 500 mB | 2 buckets | 4,500 mB |
| Surf Pad capacity | 125 mB | 500 mB | 2 buckets | 4,500 mB |
| Surf Pad reach | 3 cells | 3 blocks | 4 blocks | 5 blocks |
| Water Polo Goal, Water Cannon and Mooring Jet capacity | 100 mB | 250 mB | 1 bucket | 2,250 mB |
| Wave Maker capacity | 250 mB | 1 bucket | 4 buckets | 9 buckets |
| Bubble Lift drive distance from centre | 1 block | 1 block | 2 blocks | 2 blocks |
| Sweeper Jet radius | 5 cells | 3 blocks | 4.5 blocks | 6 blocks |
| Whirlpool Jet capacity | 100 mB | 1 bucket | 4 buckets | 9 buckets |
| Spray Ring flow per open nozzle | 3 mB every 2 ticks | 4 mB/tick | 8 mB/tick | 12 mB/tick |

## Size the supply and read the signals

These are the maximum **mB per second** with the outlets open at 20 game ticks per second. Each row gives the total for one fixture, except the last row. A pipe feeding two Medium Raft Arches needs to supply 1,600 mB/s while both are running.

| Fixture | Micro | Medium | Large | Jumbo |
|---|---|---|---|---|
| Bridge Spout or Switch Spout | 200 | 600 | 1,200 | 1,800 |
| Indexing Sprinkler | 200 | 500 | 1,000 | 1,500 |
| Raft Arch | 200 | 800 | 1,600 | 2,400 |
| Bubble Lift | 20 | 160 | 320 | 480 |
| Mooring Jet per occupied berth | 20 | 100 | 200 | 300 |
| Sweeper Jet | 20 | 200 | 400 | 600 |
| Whirlpool Jet | 10 | 100 | 200 | 300 |
| Segmented Spray Ring, per open nozzle | 30 | 80 | 160 | 240 |

- A Pulse Geyser releases **one full charge** in 6 ticks, a Drench Tank in 12. The Rocking Trough, Timed Curtain, Surf Pad, Hydraulic Float, Hydraulic Diving Platform, Ball Spout, Water Polo Goal and Water Cannon take 10 ticks. The Micro versions of all these fixtures take 10 ticks. Allow time to refill between releases.
- A comparator reads **15** on a full Water Cannon, Water Polo Goal, Wave Maker, Hydraulic Float, Ball Spout, Hydraulic Diving Platform, Surf Pad or Drench Tank. For a ready light, put a redstone block against the side of the comparator in compare mode and a Brass Signal Lamp at its output. The lamp only comes on at full charge.
- On a Timed Curtain the comparator reads **time remaining**. A rising input of 6 starts a 24-tick countdown. The comparator falls from 6 to 1, then reads 0 as the water drops. Disconnect the input and allow the curtain to refill before the next pulse.
- A Pulse Geyser, Drench Tank, Rocking Trough, Surf Pad, Hydraulic Float, Hydraulic Diving Platform, Water Polo Goal or Ball Spout powers dust at strength 15 during release. Medium, Large and Jumbo Bridge Spouts and Indexing Sprinklers also power dust while spraying. The Switch Spout, Raft Arch, Timed Curtain, Wave Maker, Water Cannon, Bubble Lift, Sweeper Jet, Whirlpool Jet and Spray Ring accept a signal without feeding it back.
- A Micro Waterpark shares one comparator output across all 27 cells. It reports the highest reading from its buckets, metered fixtures, whirlpools, bubble lifts, mooring jets, sweeper jets and rings, including any active countdown. Isolate a Micro Timed Curtain in a separate block to read its timer.

A full rotation takes **96 ticks**. With enough water, a fixed point under a nozzle stays dry for 12 ticks per closed nozzle in a row. A Medium ring set to 11 therefore uses 480 mB/s and leaves a **24-tick gap** to cross. Wait on the dry centre tile until the gap reaches the far side.

Try the [Splash Gate schematic](../examples/splash-gate/README.md) to combine a Surf Pad, a Timed Curtain and a Segmented Spray Ring in one lane. Two Water Wheels drive the pump and nine Return Drains collect the water for the next visitor.

## Return water from a slide

1. Fill the upper **Water Slide Anchor**. Once water pours over the lip, put a **Micro Return Drain** in the exact cell where the stream lands. Raise the drain above the waterline if the pool catches the stream first.
2. Connect Micro Copper Pipes to the drain outlet. Fit a **Micro Brass Pump** along the line with its arrow pointing back towards the upper anchor. Power the pump with redstone.
3. Mount a **Micro Fluid Port** in the center of the block face touching the anchor. Right-click it empty-handed to select output mode. Connect the return pipe to the back of the port.

At the default rate of 50 mB per second, an empty Micro Return Drain holds ten seconds of flow from one anchor. When water flows from one slide to the next, only the final streams reach the drains. These outlets share the water drawn from the anchor. Water is lost if it misses a drain or the drain is full or blocked. Allow extra water to prime the circuit.

The falling stream can also feed a Bridge Spout, Switch Spout or Rocking Trough directly. Only plain water can be recovered this way.

Print the [Slide Return schematic](../examples/slide-return/README.md). Use the Water Slide Track on the upper anchor and then the lower one. Turn on the Micro Brass Pump and pour a bucket of water into the upper anchor. Stop the pump for a few seconds and use Engineer's Goggles to see which drain fills up.

## Route one supply to two buckets

1. Point a Medium Bridge Spout north. Place a north-facing Medium Switch Spout three blocks north of it, leaving two open blocks between the fixtures and ample headroom for the arc.
2. Place a Medium Tipping Bucket two blocks west of the switch and another two blocks east. Feed the bridge. Its arc enters the switch, then the blue outlet feeds the western bucket.
3. Add a lever to the switch. Power selects the red outlet and feeds the eastern bucket. Larger switches read power at the centre of each outer side. For a micro switch, power its host block.
4. Wrench the fixtures to turn the route. For a return circuit, replace the buckets with drains and pump the water back.

## Time a fountain square

- **Pulse Geysers** build a full charge, emit a redstone pulse and launch a rider standing on the central nozzle. Sneak to stay put. A comparator reads the fill level. Micro geysers also discharge other fluids, though only water can launch riders.
- **Indexing Sprinklers** turn clockwise every half second. Their timing is shared. Rotate the white mark with a wrench to offset a row. Feed a Medium Indexing Sprinkler one bucket with a Tipping Bucket at each of the four landing points. Each cup receives 250 mB if all arcs are clear.

## Spray a tunnel over a raft lane

1. Place a row of Medium Raft Arches on one bank at water level. Point the brass mouths across the channel. Leave four clear blocks between each arch and a same-height drain on the opposite bank. Leave at least four blocks of headroom.
2. Feed water from below and send an inflatable boat or a regular boat through the lane. Each valve opens as the bow approaches and stays open briefly behind the boat. The arches leave the boat’s speed and direction alone.
3. Power the row with redstone for a continuous tunnel. Medium, Large and Jumbo arches split 40, 80 and 120 mB per tick across two, three and four streams. A comparator reads the remaining water. To hold a Micro Raft Arch open, power its host block.

## Board a raft on a lazy river

The [River Landing schematic](../examples/river-landing/README.md) uses one Water Wheel to drive four Brass Current Jets and a Mechanical Pump. Launch on the west bank, then walk to the shelter on the south bank to board.

Fit a **Mooring Jet** on the bank one block above the water, facing across the river. Run a Fluid Pipe underneath and feed it with a Mechanical Pump. For a Micro Jet use the top centre cell and a Micro Copper Pipe below. Aim the Brass Current Jet along the river to move empty boats past the berth. Leave an unbroken strip of water sources between the nozzle and the lane, with space to board from the bank.

| Size | Distance from centre block | Traffic | Pause | Water per full stop |
|---|---|---|---|---|
| Micro | 1 block | Bouncing Beach Balls | 1.5 s | 40 mB |
| Medium | 2 blocks | Balls and 1×2 boats | 2 s | 250 mB |
| Large | 3 blocks | Balls and either boat size | 3 s | 700 mB |
| Jumbo | 3 and 6 blocks | One boat or ball in each lane | 3 s | 1,050 mB per berth |

Release the steering keys and drift past in either direction. Once the jet has enough water for a full stop, an approaching boat or ball docks automatically. The brass button rises as the berth engages. Right-click to board and wait for it to carry on downstream. Paddle, turn or right-click the nozzle with a free hand to leave early. A redstone signal opens all berths until power is removed.

An empty berth uses no water. A comparator reads the water reserve. Both Jumbo berths share the same tank and can serve opposite directions at once. Keep the departure lanes clear of gates, steps and low beams.

## Hang a Drench Tank over a splash pool

1. Run water into the **top** of the tank. Leave the hatch clear and point the red target toward the spectators. One water bucket in the Item Drain fills a Medium Drench Tank. A comparator reaches strength 15 when it is ready.
2. Hit the target face with a Brass Water Blaster or Splash Balloon. The hatch drops and releases a curtain straight down, powering nearby redstone while water flows. A hit that lands too early shows the current fill level.
3. The shot only trips the latch. The tank cannot refill during the release. Leave room for a same-size Return Drain beneath it to recycle the water. A micro tank takes a water pipe in the cell directly above it.

## Stagger curtains over a raft entrance

1. Hang two Medium Timed Curtains above the lane, four blocks apart and facing the bank. Keep the power off while each one fills with a bucket from above. Place a drain beneath each curtain.
2. Behind the first curtain, place a redstone block. Run four pieces of redstone dust from that block to the back of the second curtain. Each level of signal strength adds four ticks of delay. The nearer curtain receives strength 15 and waits three seconds. The other gets strength 12 and opens twelve ticks earlier.
3. A comparator counts down one level every four ticks. Removing power during the countdown leaves the timer running. Both curtains release water for half a second. Keep the power off while they refill and send a fresh pulse for the next raft.
4. Micro Timed Curtains use the same delay and release 250 mB each. To stagger them, put them in separate Micro Waterpark blocks. Parts in one block share the same input signal.

## Step onto a Surf Pad

1. Set a Surf Pad flush with the pool deck. Feed it from below and wrench the brass arrow toward the water. Keep the launch path and the space overhead clear. Once full, step on the blue plate. Sneak to pass without triggering it.
2. The pad releases a low wave. Only the visitor who stepped on the plate gets a push from the first surge. Obstructions, leaving the plate, flying and riding a vehicle prevent the push. The table gives the range of the water. A rider’s travel depends on the surface and their starting speed.
3. A pouring pad powers redstone. Put a charged Timed Curtain beside it to surprise visitors in a lower pool. The Micro Surf Pad takes only water. Collect the wave with a drain three cells ahead at the same height.

## Time a dive from a Hydraulic Diving Platform

Try the [Twin Dive schematic](../examples/twin-dive/README.md) with a friend. Each lane has a Medium platform, a tank and a pair of signal lamps.

To reuse the water, try [Dive Loop](../examples/dive-loop/README.md). Throw one Splash Balloon into the Micro Return Drain and leave the pump on for repeat dives.

1. Point the arrow in the launch direction with a wrench. A Micro platform fits in any cell layer. Large and Jumbo platforms occupy a 3 × 3 footprint. You can use the parts of the deck beyond the centre block too.
2. Supply water from below and wait for the tank to fill. Micro, Medium, Large and Jumbo platforms use **125, 500, 2,000 and 4,500 mB** per jump respectively. Each discharge sends a redstone signal for 10 game ticks.
3. Step onto the platform and press **Shift** to line up with the front of the platform. A power gauge temporarily replaces your experience bar. Holding **Shift** counts once. Release and press it again to exit without spending water. If you walked up holding W, release it before charging.
4. **Hold W to charge and release W to jump.** Tap W for a short hop. Full power takes **20 ticks** (1 second at normal speed). The gauge stays full as long as you hold W. At **15 ticks** or more the rider performs a forward somersault. Each full tank launches one rider.

You can aim for a pool or dry land. Obstacles still interrupt the jump and normal fall damage applies.

## Cross a pool on Hydraulic Floats

Try [Float Crossing](../examples/float-crossing/README.md). Prime each of its three return loops with one bucket. The pumps start one second apart.

1. Put three Medium Hydraulic Floats in a shallow pool, leaving one block between neighbours. Point the copper outlets to the same side. Place a Return Drain directly in front of each at the same height. For Large and Jumbo floats, put the drain just outside the footprint, two blocks from the centre.
2. Supply **500 mB of water** from below the first float. It rises 5/8 of a block in 10 ticks and holds for one second. It then sprays the water into the drain as it descends over 10 ticks. Pump the water from below the drain back to the inlet. A Jumbo releases 4,500 mB into a Medium drain that holds 4,000 mB. Put a Fluid Tank underneath to collect the excess.
3. Leave two clear blocks above the deck, including the corners. The entire deck pauses if a rider would hit the ceiling. Remove the obstruction to let it continue. Stagger the supply by about one second per float and jump while the deck is high.
4. A Micro Hydraulic Float and its return loop fit inside a single block. Place the float in the middle of the south edge of the top layer, facing north. Fit an upward Micro Brass Pump directly below. In the middle layer, place a Micro Return Drain in the centre, facing east. Run four Micro Copper Pipes from the drain, one cell east, down, south and west to the underside of the pump. Throw a Splash Balloon into the drain, then power the pump. Keep the cell above the drain clear to reuse the same **125 mB** on every lift.

## Serve a Beach Ball with water

1. Place a Ball Spout on the bank. Point the nozzle into the pool and the two coloured plates towards the bank. Supply water from below. Start the pool immediately beyond the 3 × 3 footprint of a Large or Jumbo spout.
2. Right-click the spout with a **Bouncing Beach Ball** to float it on the first water source in front of the nozzle, one block down. Visitors can do this in Adventure mode. An occupied spot leaves the ball in your hand. You can also guide a floating ball back with a water blaster or Beach Paddle. A Micro spout still serves a full-sized ball from the first water block outside its host. Leave the intervening micro cells clear.
3. Once the tank is full, hit the back with a **Brass Water Blaster** or a **Splash Balloon**. The blue plate with one white bar makes a low pass. The orange plate with two bars makes a high lob. The spout keeps its charge if the nozzle is obstructed or several balls crowd the serving spot.
4. The table gives the distance in blocks from the serving spot to first splashdown. The ball then coasts on the surface. For practice with a Medium spout, build a one-block-high Beach Net three blocks ahead of the ball. Bounce a low pass off the net, then lob a ball over it for a partner to return with a paddle.

| Plate | Micro | Medium | Large | Jumbo |
|---|---:|---:|---:|---:|
| Blue · low pass | 3 | 4 | 5 | 6 |
| Orange · high lob | 5 | 7 | 9 | 11 |

Try the [Serve & Return schematic](../examples/ball-serve/README.md). Load one ball, take opposite banks and shoot orange in turns. The ball lands on a yellow tile and coasts up to the other spout. Shoot blue to practice catching a rebound from the submerged net.

## Ride a whirlpool

Look for curved white streaks on the pool surface. The foam follows the current and reverses when you switch outlets.

Set a **Whirlpool Jet** one block above the pool sources. Bring the supply pipe up through the centre. Leave a 3 × 3 space above the water for Large and Jumbo models. Fit the Micro version in the middle column of a Micro Waterpark immediately above the water. All dimensions below use full blocks.

| Size | Suggested water surface | Approximate radius | What can ride |
|---|---|---|---|
| Micro | 5 × 5 | 1.25 blocks | Bouncing Beach Balls |
| Medium | 7 × 7 | 2.25 blocks | Adds swimmers wearing a Striped Swim Ring |
| Large | 11 × 11 | 3.4 blocks | Adds 1×2 Inflatable Boats |
| Jumbo | 13 × 13 | 4.5 blocks | Adds 2×2 Inflatable Boats |

1. Leave open water on both sides of the outlets. Fill every surface block with source water except for the centre feed. A wall, flowing water or a gap between the rider and the centre interrupts the current.
2. Feed the jet from below. Once the spray hits a source, the current turns clockwise when viewed from above. Power the jet with redstone to open the opposite outlet and reverse the current. If the spray lands in a Return Drain, the drain catches the water and the pool stays still.
3. Start near the radius shown above. Sneak to swim away. To leave in a boat, steer towards the bank and hold forward. Only the driver controls the boat. A newly struck ball keeps its shot until it settles on the water.
4. Check the stored water with Engineer's Goggles. Medium, Large and Jumbo jets use 5, 10 and 15 mB per tick respectively. They wait until enough water is available for one spray. A Micro jet uses 1 mB every two ticks. Once disconnected from the feed, full reservoirs run for 10, 10, 20 and 30 seconds respectively.

Try the [Whirlpool Cove schematic](../examples/whirlpool-cove/README.md) with a four-seat boat. Two wheels drive a pump beneath the pool. Board over the orange tiles when a steady spray lands on the water. Pull the central lever to light the lamp and switch to counterclockwise flow.

## Surface at the end of a dive

Set a **Medium Bubble Lift** flush with the pool floor and supply water underneath. Place a small cogwheel against one side with its axis perpendicular to the input direction. A shaft pointing into the side also works. Large and Jumbo lifts occupy 3 × 3 blocks. Centre the cogwheel against an outside edge of the frame.

Fill the pool separately. One layer of source water is enough. Bubbles follow the continuous column of water sources up to its first interruption. There is no fixed depth cap or overhead clearance requirement. Swimmers still collide with blocks, so leave room for them to breathe.

A supplied lift spends water and produces bubbles whenever its input turns, even in an empty lane. Dive over the impeller and release sneak to rise. Hold sneak to swim past. Reverse the drive or apply redstone to reverse the surface current. Stop the drive to close the outlet. A comparator reads the reserve of 1, 4 or 9 buckets on Medium, Large and Jumbo lifts.

For a ball lane, fit a **Micro Bubble Lift** in the top centre cell of a block in the pool floor. Feed it from below with a Micro Copper Pipe and drive the host from the side. The 100 mB Micro unit moves Bouncing Beach Balls only.

Try [Diver's Ascent](../examples/divers-ascent/README.md). Place a water source above the wheel and check that the shaft turns. Fill the pool, use a water bucket on the north Item Drain, then swim through the Brass Swim Hoop to start the pump.

## Jump over a Sweeper Jet

Fit a **Sweeper Jet** in the middle of a ring of stepping stones. Line up the bottom of the base with the tops of the stones. Fill the layer just below with water. The radius in the table runs from the pivot to the point where the stream reaches the pool. For Medium, Large and Jumbo jets, try stones 2, 3 and 4 blocks from the pivot respectively.

Feed the jet continuously from below. One low stream circles the pool every **96 ticks**, pushing guests and Bouncing Beach Balls outwards. Jump just before the outlet points at your feet or take cover behind glass. Power the jet to reverse it. It stops in place when dry. Flicking a lever back and forth cannot push a guest repeatedly in the same spot. One bucket runs a Medium jet for **5 seconds**, a little over one turn.

Fit a **Micro Sweeper Jet** in the bottom centre cell above the pool. Connect a Micro Copper Pipe from below and let a Bouncing Beach Ball float nearby. The micro jet only pushes balls and uses 2 mB every 2 ticks.

Try the [Sweeper Pool](../examples/sweeper-pool/README.md). Flip the lever on the west bank, dodge the stream and jump from the raised Hydraulic Float to the yellow finish.

## Make waves in a pool

Install a **Wave Maker** in the pool wall with its wooden paddle facing level water sources. Leave air above the water. Large and Jumbo housings take up 3 × 3 blocks. Count the first source beyond the housing as block one. For a Micro Wave Maker, use the top middle cell of the side facing the pool.

Feed the bottom inlet or catch a falling stream on top. Right-click with an empty hand or send a redstone pulse. Each stroke spends whole measures and leaves the change in the tank. A Medium Wave Maker holding 625 mB spends 500 mB on a four-block wave and keeps 125 mB.

| Size | Water per measure | Reach per measure | Width at each charge, in blocks |
|---|---:|---:|---|
| Micro | 125 mB | 2 blocks | 1, 1 |
| Medium | 250 mB | 2 blocks | 1, 1, 3, 3 |
| Large | 1,000 mB | 3 blocks | 1, 3, 3, 5 |
| Jumbo | 2,250 mB | 4 blocks | 1, 3, 5, 7 |

A crest travels one block every two game ticks. Glass, an overhang or a gap stops the affected lane. Keep an extra source beyond the riders for a clear run. Try a floating Bouncing Beach Ball first. The larger three sizes also lift swimmers wearing a Striped Swim Ring and carry unpowered Inflatable Boats that fit the wave. Sneak or paddle to opt out.

A dry outlet spends nothing. As soon as the tank has one stroke of water, press the paddle again or send another redstone pulse. Several wave fronts can travel at once. A comparator reads **15** at full charge. A signal held through a refill will not repeat the stroke.

Try the [Hand-Crank Wave Pool schematic](../examples/wave-pool/README.md). Press the button when the lamp lights. Compare the travel of a ball behind the glass with one in an open lane.

## Aim a Water Cannon

Use the [Water Cannon Pool schematic](../examples/cannon-pool/README.md) to practise a three-shot sequence. Turn the crank between shots, score a goal, trip the Drench Tank and score again with the same ball.

Face the cannon across a pool, one block above the water. For the Micro version, use the top centre cell of a Micro Waterpark. Feed water from below. Measure every distance in **whole blocks** from the block with the inlet, including for Micro cannons.

| Size | Floating ball | Raised target | Target height above the inlet block |
|---|---:|---:|---:|
| Micro | 2 | 3 | 1 |
| Medium | 3 | 5 | 2 |
| Large | 4 | 7 | 3 |
| Jumbo | 5 | 9 | 4 |

1. Float a **Bouncing Beach Ball** in line with the barrel. Once the comparator reads 15, right-click the cannon with a free hand. The low stream drives the ball towards a Water Polo Goal.
2. Switch on a lever beside the cannon. For a Large or Jumbo cannon, apply power to the centre of a side of its 3 × 3 frame. The next shot arcs upwards at 45°. Aim at the front of a **Brass Splash Target** or the marked panel of a full **Drench Tank**. Supply the tank separately from above.
3. Right-click again after refilling. Each click spends one charge, even on a miss. Power selects the angle for the next shot. The first obstacle stops the shot, including glass and other guests. The cannon leaves swimmers and boats in place.

## Play water polo

The [Water Polo Court schematic](../examples/water-polo/README.md) includes two medium goals, counters and poolside showers. Add a bucket to each goal and try to score eight times in a row with a partner.

1. Lay out a pool of connected water sources at least three blocks wide. Place two **Water Polo Goals** one block above the water with the white bars facing each other. Leave air between the goals. A Large or Jumbo goal needs a clear 3 × 3 footprint over the water.
2. Supply water from the top. A comparator reads **15** at full charge. Place a **Brass Rally Counter** beside each goal. In a micro grid, hang the whistle in the top centre cell and connect a Micro Copper Pipe from above. Leave the lane below clear.
3. Float a **Bouncing Beach Ball** three blocks in front of the goal. Line up with the whistle, charge a **Brass Water Blaster** for a second and release. Keep the ball skimming the water as it passes under the white bar.
4. The whole ball must cross from the front without brushing either post. The whistle sounds, a half-second redstone pulse awards a point and a jet returns the same ball towards the centre of the lane. One charge scores once, even on simultaneous shots. Strike the ball again to score at the other end.

| Goal | Opening in blocks | Approximate return over still water |
|---|---:|---:|
| Micro | ⅞ | 3 blocks |
| Medium | 1 | 5 blocks |
| Large | 1¾ | 7 blocks |
| Jumbo | 2¾ | 9 blocks |

## Walk through a rotating gap

1. Mount a Medium Segmented Spray Ring three blocks above the splash pad. Supply water from above. Leave a dry tile in the middle and surround it with eight Return Drains.
2. Place an Analog Lever beside the ring, on a wall facing the inlet. A signal of 1 or 2 opens one nozzle. Each pair of levels adds another. The bank advances clockwise every 12 ticks. At strength 11, walk through the moving gap between the six open nozzles. Strength 15 opens all eight. Switch off to stop the flow.
3. To collect eight separate streams, place the drains two levels below the ring. Offset the four side drains by one, two or three blocks for Medium, Large or Jumbo respectively. Put the corner drains at the same offset in both directions. Keep the pipes clear of all eight arcs.
4. For a Micro Spray Ring, put the ring in the centre of the top layer and the drains around the bottom layer. Connect the supply through the block above. Power the block holding the ring.

## Build a two-tier cascade

1. Place a north-facing Medium Rocking Trough above a splash pool. Face two more north, two blocks lower and one block to either side.
2. Place three Medium Return Drains another two blocks down. Centre one under the top trough and offset the others two blocks east and west. Run a pipe behind the cascade and into the bottom of the top trough. Leave all four side outlets clear.
3. Feed two buckets to the top. Each half bucket tips to the opposite side and powers nearby redstone. The lower troughs catch and tip the same water. After four pours, the centre drain holds one bucket and each outside drain holds half a bucket.
4. Use the same spacing in micro cells and supply 500 mB to the top. The three Micro Return Drains collect 125, 250 and 125 mB. **Connect only the top inlet** so the lower troughs fill entirely from the falling water.

## Crafting and placement

Combine a Micro Fountain Nozzle with each pair of ingredients below. Replace the nozzle with a **Micro Showerhead** for a Micro Drench Tank, Micro Timed Curtain or Micro Segmented Spray Ring. The Micro Rocking Trough uses a **Micro Flume** instead. The Micro Hydraulic Diving Platform starts with a **Micro Surf Pad**. The Micro Wave Maker, Micro Bubble Lift and Micro Sweeper Jet use a **Micro Copper Pipe**. Each shapeless recipe makes one fixture.

| Device | Extra ingredients |
|---|---|
| Bridge Spout | Copper Ingot and Brass Nugget |
| Switch Spout | Redstone Dust and Electron Tube |
| Pulse Geyser | Slimeball and Copper Sheet |
| Indexing Sprinkler | Cogwheel and Clock |
| Raft Arch | Smart Observer and Copper Sheet |
| Drench Tank | Target and Copper Sheet |
| Rocking Trough | Shaft and Copper Sheet |
| Timed Curtain | Clock and Redstone Torch |
| Surf Pad | Stone Pressure Plate and Andesite Alloy |
| Segmented Spray Ring | Cogwheel and Electron Tube |
| Hydraulic Diving Platform | Piston and Brass Sheet |
| Ball Spout | Piston and Target |
| Hydraulic Float | Piston and Andesite Casing |
| Water Polo Goal | Beach Net and Note Block |
| Water Cannon | Fluid Pipe and Lever |
| Wave Maker | Mechanical Piston and Andesite Casing |
| Bubble Lift | Propeller and Electron Tube |
| Mooring Jet | Iron Sheet and Lead |
| Sweeper Jet | Mechanical Bearing and Fluid Valve |
| Whirlpool Jet | Cogwheel and Fluid Valve |

Upgrade through the three larger sizes using the Fountain Nozzle recipes, substituting the preceding size of the desired fixture at the centre. When upgrading a Hydraulic Diving Platform, replace the Copper Ingots with Pistons and the Copper Blocks with Mechanical Pistons. Leave a clear 3 × 3 footprint for Large and Jumbo bases.
