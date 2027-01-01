# Serving snow cones

[简体中文](snow-cones.zh-CN.md) · [Snowdrop schematic](../examples/ice-kiosk/README.md) · [Sunburst island](../examples/parasol-island/README.md)

![Berry snow cone on the tray below the glass hopper, with a Hand Crank on the right](../examples/ice-kiosk/counter.png)

Fit a Create **Hand Crank** to either side of a **Brass Ice Shaver**. Right-click the machine once with each ingredient. Hold the crank for four full turns. When a cone appears on the tray, right-click the machine with an empty hand to take one.

## Choose a topping

Each serving uses **one snowball, one sheet of paper and one piece of fruit**. All three cones restore four hunger points. You can eat one with a full hunger bar.

| Topping | Serving | Effect |
| --- | --- | --- |
| Sweet Berries | Berry Snow Cone | Speed for 15 seconds |
| Glow Berries | Glow Berry Snow Cone | Night Vision for 30 seconds |
| Melon Slice | Melon Snow Cone | Water Breathing for 15 seconds |

Sneak and right-click with an empty hand to retrieve unused ingredients. Collect the old flavour before making a new one. The shaver waits if the tray holds a different flavour or has no space left. It only accepts plain ingredients, so renamed or otherwise customised items stay in your hand.

## Build a production line

- Connect a shaft on the left or right. Either direction works. The default stress impact is 2 SU per RPM. A continuous 32 RPM hand crank makes one cone every 7.5 seconds at 20 ticks per second. At 64 RPM, a cone takes 3.75 seconds.
- Feed hoppers into the top or sides, leaving room for the drive. The four slots hold up to 16 snowballs, 16 sheets of paper, 16 of one fruit and 16 of one finished flavour. A hopper directly underneath collects finished cones.
- Redstone pauses shaving and keeps the partial turns. The shaft can still power machines further along the line, and the lower hopper keeps working. A comparator reads 0 for an empty tray, 1 for the first cone and 15 for a full stack of 16.
- Wear Engineer’s Goggles to check stock and shaft speed. If the machine stops, check the tray, the red brake lamp and the stress capacity of your drive.
- Stop the feed and empty the machine before picking it up with a wrench while sneaking. Breaking it with a pickaxe drops its contents nearby. A schematic of the machine carries no ingredients, finished cones or work in progress.

## Crafting table

| Left | Centre | Right |
| --- | --- | --- |
| Empty | Glass | Empty |
| Brass Sheet | Mechanical Saw | Brass Sheet |
| Cyan Pool Tiles | Shaft | Cyan Pool Tiles |

The recipe makes one shaver. Hold the Ponder key (W by default) over the shaver or any snow cone to see how to supply, power, unload and pause it.
