# Take a lifeguard shift

[简体中文](lifeguard.zh-CN.md) · [Lookout](../examples/lifeguard-tower/README.md) · [Poolside guide](poolside.md) · [Multiplayer checks](lifeguard-checks.md)

Bring one **Brass Lifeguard Chair**, one **Brass Rescue Reel** and a wrench to the pool. Hold the Ponder key over either block to see a rescue.

![The Waterfront watch deck with the chair, reel handle and swimming lanes in view](../examples/lifeguard-tower/station.png)

## Fit out Lookout

Climb the rear ladder. Replace the red stair on the watch deck with the chair. Place the reel on the front railing two blocks toward the pool, directly in line with the chair. Point the ring toward the pool and the crank toward the guard.

Coordinates below are offsets from the northwest bottom block of each unrotated schematic. Read each triple as east (+X), up (+Y), south (+Z). The pool lies to the north.

| Build | Chair, facing north | Reel, facing north |
| --- | --- | --- |
| [Lookout](../examples/lifeguard-tower/README.md) | `2, 6, 3` | `2, 7, 1` |
| [Driftwater Gardens](../examples/driftwater/README.md) or [Waterfront](../examples/driftwater-plus/README.md) | `38, 6, 21` | `38, 7, 19` |

The original schematics still work without these upgrades. The tower’s existing lever operates its signal lamp independently.

## Watch the water

- Set the chair on a solid floor with two clear, dry blocks above it. Right-click empty-handed to sit and sneak to stand. Green flags rise while a player is seated. A comparator reads 15 during a shift and returns to 0 within a quarter second of departure, plus normal redstone delay.
- Mount the reel on a solid block or a railing. Turn it with a wrench. The line reaches **ten blocks from the guide**, including the vertical drop. Keep the path clear of glass and walls.

### Throw the ring

1. When the green bar lights up, right-click the reel with your main hand empty. You can do this from the chair. The ring stays on the line and takes no inventory space.
2. Release the button. Aim your crosshair at a swimmer low on air, then right-click again to throw. Holding the button or powering the reel will never launch the ring.
3. A direct hit restores up to 150 air and grants five seconds of Water Breathing. Swimmers keep control of their movement. A stronger or longer breathing effect stays in place.

Before throwing, sneak or switch hotbar slots to put the ring back. Moving out of reach also releases it. Another lifeguard can take over when the green bar returns.

| Reel light | What happens | Comparator |
| --- | --- | ---: |
| Long green bar | Ready to pick up | 0 |
| Unlit | Held, in flight or returning | 0 |
| Two amber dots | Missed a swimmer in need. Try again after 2 seconds. | 0 |
| Short red bar | Successful rescue. Ready again after 20 seconds. | 15 |

Keep a handheld [Rescue Ring](poolside.md) nearby for swimmers beyond the line's reach.

## Crafting

Each pattern makes one block. Dots are empty slots.

| Block | Top row | Middle row | Bottom row |
| --- | --- | --- | --- |
| Lifeguard Chair | `. A .` | `N B N` | `P D P` |
| Rescue Reel | `. S .` | `H R M` | `. P .` |

**Chair** uses a red pool awning (A), two brass nuggets (N), a slatted pool bench (B), two brass pool railings (P) and redstone dust (D).

**Reel** uses string (S), a Create hand crank (H), a Rescue Ring (R), a brass sheet (M) and a brass pool railing (P). The ring stays attached to the reel and can be reused. A pickaxe or a wrench in sneak mode recovers the whole block.
