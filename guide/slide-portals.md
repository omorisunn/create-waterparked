# Slide portals

[简体中文](slide-portals.zh-CN.md) · [Slide ragdolls](ragdolls.md) · [Shader and version tests in Chinese](portal-compatibility.md)

The orange tube inside the blue slide is a live view of the exit. Move your head or change the exit direction to see the view change. The opening has no rim effect.

![A rider has entered the orange tube while the third-person camera is still in the blue tube.](images/slide-portal.png)

## Craft a pair

Place an ender pearl in the middle of a crafting table. Put shafts on its left and right, a brass sheet above it and a water slide track below it. Leave the corners empty.

## Connect the slides

1. Build two stretches of slide. Hold a slide portal and right-click a solid inner wall partway along the first stretch. Once the item glints, place its base nearby.
2. Pick a solid wall on the second stretch. Right-click a face of the first base to place the second one against it. The two bases pair automatically when they share a face. Diagonal neighbours cannot pair.
3. Look through the opening. **Right-click either base with both hands empty** to reverse the exit direction. Wear engineer’s goggles to check the link. Break either base to disconnect it.

The bases below show the three states from left to right. An unpaired base has a closed sleeve. A forward connection exposes turquoise inserts. A reversed connection shows crossed brass jaws. Both bases change when you reverse either one.

![Unpaired, forward and reversed portal bases](images/slide-portal-bases.png)

Both openings can be on the same slide. By default, place each base within 64 blocks of its own mounting point. Keep the same stack and hotbar slot between clicks. Select the point again if you change the slide or the placement window expires (normally 30 seconds).

Set `maxSlideAttachmentDistance` under `[slide]` in `create_waterparked-server.toml`. The default is `64` and the maximum is `1024` blocks from the center of each base to its wall mounting point. Set `0` to restore the original 8- or 16-block ranges. Longer ranges extend the placement window. Keep both the base and the slide loaded. Lowering the limit may suspend out-of-range links until the bases move closer or you restore the limit. Two portal bases still need to touch.

A green outline marks an available position. A red outline means you are out of range or cannot place the block there. Once a stationary slide leaves the client view, amber means the position is in range of the last known mount. The server checks both ends when placing the base. Attachments do not keep chunks loaded.

## Make a one-way entrance

New pairs and existing saves allow travel in both directions by default. Right-click the **end face** of the entrance base with a Wrench. Engineer’s Goggles show the selected direction.

| Click | Effect |
| --- | --- |
| First | Enter in the forward direction of the slide. The other portal becomes an exit. |
| Second | Move the entrance to the other face of the same opening. |
| Third | Restore two-way travel. |

Only the approach side shows the destination and lets riders through. From the back, riders continue along their original slide. Use the Wrench on the other base to swap the entrance and exit. Turning the exit with an empty hand preserves the entrance setting.

In [Create: Waterparked Trailer Pack](../examples/tidal-summer/README.md), two one-way pairs share the red garden slide. The first sends you to the grotto. The second brings you back from the high flume. Looking back from the pool, you see the garden slide.

## Move the opening

Right-click the side of the base with a wrench in your main hand, then approach its mount on the slide. Hold the right mouse button over the handle and drag along the tube. You can pick it through the slide wall. Release to save. Sneak and right-click or switch slots to finish. To reverse the connection, put away the wrench and empty your off hand.

## Take a test ride

- Start with straight tubes of equal width. Put coloured blocks beyond the exit to check the direction. Leave clearance for passengers and rafts.
- Velocity and the rider’s offset rotate into the exit frame. Gravity, water, friction and impacts still affect the rest of the ride. At a two-way opening, the third-person camera and rider can cross separately.
- In-slide ragdolls transfer the head, torso, arms and legs together. If a part would hit a tighter wall or an obstructing block on arrival, the whole body stays on the original side.
- Keep the slides, bases and anchors loaded in the same dimension. On a moving Sable structure, keep the entire installation on one structure.
- Use `1.1.0-beta` on both the client and server. No additional portal mod is required.

## Looking through more than one portal

Set `portalNestingDepth` under `[rendering]` in the client file `config/create_waterparked-client.toml`. The setting counts openings **after** the first one. At **0** you can still see the first exit. The default of **3** lets you see through four aligned openings. The maximum is **8** additional layers. Lower values can save GPU time and video memory without limiting how many portals you can ride through.

Up to four directly visible openings render per frame. Nested views follow the visible part of the parent opening and share a drawing budget across branches. Occlusion, viewing angle and busy scenes can reduce visible depth. For a comparison, use the four aligned portals in area 05 of the [test world](pool-18.md).
