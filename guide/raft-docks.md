# Running a raft dock

[中文](raft-docks.zh-CN.md) · [Sea Glass Landing schematic](../examples/sea-glass/README.md) · [Connecting a lazy river](current-jets.md)

A **Brass Raft Dock** holds one two-seat or four-seat inflatable. Guests launch from the deck. An attendant with a **Brass Boat Hook** can recover an empty raft from the water.

![A two-seat and a four-seat raft at Sea Glass Landing](../examples/sea-glass/berths.png)

## Build a berth

1. Face the pool and set the dock into the walkway. Point the arrow over the water. Right-click with a Create wrench to turn it a quarter turn.
2. Starting at the arrow, leave **three blocks across and four blocks out** filled with ordinary source water. The top sources sit one block below the dock. Keep two blocks clear above them. Ladders, bubble columns and waterlogged fittings interrupt the launch zone.
3. Right-click with an inflatable. The dock stores one raft with its name and dye intact. One turquoise bundle marks a two-seater. Two red bundles mark a single four-seater. The bundle colour indicates capacity, regardless of hull colour.
4. Right-click with both hands empty. The raft appears on the water three blocks ahead. Keep swimmers and other boats clear. If the lane is obstructed or unloaded, clear it and try again. The dock keeps the raft until it can launch.
5. To collect the packed raft, sneak and right-click with both hands empty. Empty the dock before removing it with a wrench. Mining normally releases the packed raft as an item.

Right-click the dock with a **Brass Boat Hook** to inspect the lane without launching. A missing water source or a low ceiling gives the coordinates of the first problem. Fix it and check again. If the lane is occupied, wait for the swimmers or boats to move out of the way.

## Feed, signal and launch

| Connection | Behaviour |
| --- | --- |
| Top or sides | A hopper can supply an inflatable. Extra rafts stay in the feeder. |
| Bottom | A hopper takes the packed raft. Lock or remove this hopper when you want guests to use the dock. |
| Comparator | Face the pair of torches toward the dock. The signal is 15 with a raft and 0 without one. |
| Redstone | The lamp on the rear rim turns red while powered. A rising edge attempts one launch. Sustained power, restocking, clearing a lane and reopening a world do not repeat it. Turn the signal off and on again to retry. |

For a moving launch, set a [Brass Current Jet](current-jets.md) in the wall at water level. Run the current through the third block in front of the dock. Allow space to board. A redstone brake on the jet lets you hold the raft while guests take their seats.

## Retrieve a raft

Hold the hook and right-click an empty inflatable floating on water within **nine blocks**. Wait for it to clear glass screens and other obstacles. Passengers, a slide run, riding another vehicle or a full inventory prevent retrieval. The boat stays in place until you have room to collect it.

## Crafting

| Item | Top row | Middle row | Bottom row |
| --- | --- | --- | --- |
| Brass Raft Dock | Brass sheet, empty, brass sheet | Cyan pool tiles, dispenser, cyan pool tiles | Cut copper, redstone dust, cut copper |
| Brass Boat Hook | Empty, brass sheet, brass sheet | Empty, stick, chain | Stick, empty, empty |

Schematics preserve the dock’s orientation. Supply the rafts after printing the dock, hoppers and barrels.
