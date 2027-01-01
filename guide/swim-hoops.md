# Swimming through a Brass Swim Hoop

[简体中文](swim-hoops.zh-CN.md) · [Reef Run course](../examples/swim-slalom/README.md) · [Pool safety tools](poolside.md)

A **Brass Swim Hoop** turns a completed underwater pass into a half-second redstone pulse. Swim through the blue and coral rim in either direction. The small lens at the foot lights up and bubbles mark the crossing.

![Aim between the two arrows, then follow the tiles to the next hoop.](../examples/swim-slalom/course.png)

## Build a lane

1. Face along the lane. Aim at the solid block that will support the **bottom center** of the frame. A **Brass Signal Lamp** makes a visible marker under the foot.
2. Set aside an upright **3 × 3** square across the lane. Its bottom row starts immediately above the support. Clear all nine cells of blocks and flowing fluids. Air and ordinary water sources are suitable.
3. Place one hoop. The frame keeps the source water in each cell. Dry rings are decorative. For a working checkpoint, fill all nine cells with sources. An easy way to finish a dry build is to pick up the hoop, fill the pool, then reinstall it underwater.
4. Leave room to approach and leave each side. Four layers of water give swimmers room to surface above the rim. Keep the top open and provide frequent exits.

## Trigger the pulse

Dive below the surface, start a sprint swim and aim between the two white arrows. Move your whole body through the middle. Keep swimming until the ring is behind you. A swimmer can return through the same ring after it resets.

| At the checkpoint | Result |
|---|---|
| Complete swim in either direction | Strength 15 at the foot for 10 game ticks. The support below also receives power. |
| Swim into the opening and back out | No pulse. Cross all the way to the opposite side. |
| Walk, crawl, throw an item or drift through on a vehicle | No pulse. The sensor looks for a submerged player in swimming pose. |
| Second swimmer arrives during a pulse | The current pulse runs to its original end. Allow a short gap for separate signals. |

Wire the foot to lights or counters under the floor. On **Reef Run**, follow the arrows past the three lamp bases. Surface whenever you need air. A hoop has no effect on breath.

## Turn or remove the hoop

Right-click any solid part of the rim with a Create wrench for a quarter turn. Wait for the pulse to finish and clear the new plane first. **Sneak and wrench** the rim to recover the whole item, or mine it with a pickaxe. Removing the frame leaves its source water behind.

Keep the whole frame loaded during installation and adjustments. A schematicannon needs **one hoop** for the entire frame. Its printed foot starts unpowered. Check the water afterward, especially if your printer skipped fluids.

## Craft one hoop

| Left | Center | Right |
|---|---|---|
| Brass Sheet | Cyan Pool Tiles | Brass Sheet |
| Red Pool Tiles | Empty | Red Pool Tiles |
| Brass Sheet | Redstone Dust | Brass Sheet |
