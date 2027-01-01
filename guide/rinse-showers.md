# A timed rinse for the changing rooms

[简体中文](rinse-showers.zh-CN.md) · [Seabreeze twin bays](../examples/rinse-bay/README.md) · [Changing booths](changing-rooms.md) · [Rinse riders on a slide](slide-refill.md)

A **Brass Rinse Shower** holds **2,000 mB**. Each empty-hand press or redstone pulse spends **250 mB** for a two-second rinse. One water bucket gives four rinses.

## Build the first bay

1. Put a **Brass Walkway Grate** flush with the floor. Set a wall of tiles or changing partitions along its far edge.
2. Leave two clear blocks above the grate. Attach the shower to the wall in the third block. Point the gauge toward the aisle.
3. Right-click the shower with a plain water bucket. Four turquoise marks light up. Stand below the head and right-click with an empty hand.
4. To add a wall control, place a stone button immediately beside the shower at the same height. Pressing it starts one cycle. A steady signal starts no further rinses, even when nearby chunks reload. Switch it off and on again for another dose.

The spray puts out burning players and other living creatures directly under the head. It leaves status effects, nearby blocks and loose items alone. A closed trapdoor, a solid obstruction or standing water in the spray column prevents a start. Blocking a running shower stops the spray at its next check. The dose was already spent.

## Topping up a water blaster

Hold a **Brass Water Blaster** in either hand and sneak directly below a running shower. Keep the trigger released. Each burst adds up to **25 mB** to one blaster. To catch all eight bursts (**200 mB**), get in position before a friend presses the button or a redstone timer starts the rinse. A nearly full blaster only takes what fits.

Check the windows on either side or at the back of each blaster. Each of the four blue bars represents up to **250 mB**. The light turns red below one shot (**25 mB**) and green at **1,000 mB**. If you carry two blasters, each shows its own water level.

Adventure visitors can catch the spray without drawing from the pipe. If several guests share a shower, each burst picks one eligible guest at random. The main hand fills first. Set up separate bays for simultaneous refills.

## Supply and recovery

| Action | Result |
| --- | --- |
| Connect a Create Fluid Pipe above the head | Pump plain water in, or turn the pump arrow with a wrench to recover any amount. |
| Right-click with a water bucket | Transfer exactly 1,000 mB if the tank has room. |
| Right-click with an empty bucket | Recover exactly 1,000 mB. Hold a single bucket or leave an inventory slot free for the result. |
| Look through Engineer’s Goggles | Read the water amount and remaining full rinses. |
| Point a comparator at the shower | Read 0 when empty, 1 for a trace of water and 15 when full. |

Only plain water and ordinary buckets are accepted. Failed transfers keep the bucket and its contents. Give a fresh pulse after filling a dry tank. Repeated presses during a rinse spend no extra water.

Let the spray finish and **empty the tank before moving the shower**. Use buckets for whole bucketfuls, then pump out the remainder through the top. Sneak and use a wrench to pick up an empty, idle unit. Mining the fixture or removing its support loses the stored water. Blueprints place empty fixtures.

## Craft at a workbench

| Left | Center | Right |
| --- | --- | --- |
| — | Fluid Pipe | — |
| Brass Sheet | Medium Showerhead | Brass Sheet |
| White Pool Tiles | Redstone Dust | White Pool Tiles |

This recipe makes one shower. The Medium Showerhead recipe uses one Micro Showerhead between two Fluid Pipes, with a Copper Ingot above and a Brass Ingot below.
