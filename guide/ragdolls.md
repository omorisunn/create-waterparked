# Riding as a ragdoll

[简体中文](ragdolls.zh-CN.md) · [Version matrix and measurements (Chinese)](ragdoll-checks.md)

The head, torso, left and right arms and left and right legs each make their own slide contacts. When a foot lands first, the floor supports that foot and the joints turn the body. When one arm clips the rim, the other can keep swinging.

## Setup

**Install one Waterparked JAR.** The `-with-ragdolls.jar` edition includes Sable: Ragdolls 0.8.1. Both editions still require Sable and the other Waterparked dependencies. Choose the standard edition if your pack already includes Sable: Ragdolls separately.

1. Both the client and server need **[Sable: Ragdolls](https://modrinth.com/mod/sable-ragdolls)**. Install it separately for the standard edition. Match the mod versions on both sides.
2. **In-Slide Ragdolls (Beta)** is on by default for new configurations. Existing worlds keep their setting. To turn it on, use the server settings or stop the server and set `enableRagdollReactionsCompat = true` under the existing `[slide]` section of `create_waterparked-server.toml`.
3. Make sure the main Sable ragdoll switch is on. Land before entering the slide, or launch from a grab bar. Every entry requests a ragdoll directly, including in Creative mode. Automatic targeting rules and cooldowns from [Ragdoll Reactions](https://modrinth.com/mod/ragdoll-reactions) still apply to its own triggers and to the separate exit option.

The server checks live settings on the next tick. Enter the slide again after enabling Beta. A regular slide already in progress keeps its current seat. In multiplayer the server controls this feature.

**Collisions between body parts** are controlled by Sable Player Ragdoll. Leave `partSelfCollision = true` under `[physics]` in `sable_player_ragdoll-server.toml` to allow limbs to collide with one another and the torso. Turning it off still leaves all six parts in independent contact with slides, mechanical doors and cross blades. Waterparked leaves this setting untouched.

**Ragdoll on Slide Exit** is independent and requires both mods. Its setting, `ragdollOnSlideExit`, defaults to true and applies to ordinary riders after they clear the last open end. Enabling that option alone keeps ordinary slide physics inside the tube.

## Choose a wall material

Each part uses the Sable friction coefficient of the block in the sector it touches. A head resting on ice and an arm brushing honey can feel different amounts of drag. To compare materials, turn off the water and change just the floor of a downhill tube between identical launches.

A film of water reduces friction at each covered contact. Flow pushes the head, torso and limbs along the wall. An arm brushing a dry panel keeps that panel’s usual grip. Reversing the current reverses the push. A rider already moving faster than the current can keep that speed. A stationary film still lubricates the wall.

All six parts cross a [slide portal](slide-portals.md) together. Each part keeps its own linear and angular velocity in the exit frame. Allow room for arms and legs to swing.

## Test a ride

- **Straight trough**. Watch in third person as each foot and hand reaches the floor. The two sides can turn at different times.
- **Curve**. Compare a solid outer wall with a gap in the same location. Solid sectors and their exposed edges can catch a limb. A fast rider can roll over an open side.
- **Mechanical door**. Choose a sideways, vertical or iris opening at the mount. Use positive rotation to open it and reverse as the torso passes. The door waits while a head, arm or leg is still in the path of the panels. Stopping the shaft holds the current opening.
- **Cross blade** (seasonal attachment). Aim for the gaps between the blades. The hub and support block individual body parts. Only the blades can trigger cutting damage, even at rest. A moving blade pushes the part it touches along the contact normal.
- **Exit**. Trailing limbs can still touch the rim after the torso passes. Once clear, the ragdoll continues under its own physics.

Each part uses the collision boxes supplied by the ragdoll mod. The position of a contact depends on the part’s orientation, angular speed, centre of mass and motion relative to the slide. The inner and outer skins, side rims and end faces follow the solid sectors. Sable handles the joints and ordinary world collisions. Each of the six parts can hit door frames or moving panels. The guard checks each part and holds the panels briefly after the last one clears. Station counts and approach braking still follow the torso.

On the inside of a tight bend, a limb can be close to the torso in space and far away along the slide. Each part checks the walls within its own swept volume. If the torso projection skips ahead along the curve, station triggers pause for that step and each part keeps its own wall contacts.

The cross blade checks collisions at full shaft speed. The normal speed it can impart is limited to the lower of `flowSafetySpeedLimit` and 30 blocks per second. A limb can still travel faster. Keep the exit and both sides of an open trough clear when testing at high speed.

A limb can touch both faces of a folded seam in a tight bend. If repeated pushes alternate between the faces, the final passes try to slide along the earlier face while clearing the new one. A small overlap can move just the affected part. For larger overlaps the solver finds a common translation and allows up to 0.006 block of extra travel per part. This preserves the rotations and velocities from the physics step. An obstruction or unloaded chunk in the swept path cancels that group translation.

## Limits

- Waterparked only guides the player ragdolls it launches into slides. Ragdolls spawned independently, mobs and normal raft passengers keep their own behaviour.
- The server can start one launch per tick. `ragdollMaxActive` accepts 1 to 8, defaults to 8 and includes players waiting for a seat. If a launch slot or the entrance is temporarily blocked, the rider keeps moving. The server retries from the current position during the first 20 game ticks.
- An ordinary ride continues if the dependency is missing, the master switch is off or another mod cancels the launch.
- A head or limb can start inside the wall of a narrow entrance. Leave room for the starting pose. A very fast impact can also open a short-lived gap between joint anchors. See the [test results](ragdoll-checks.md).
- Slide guidance has a 400-tick limit. Of those, at most 20 ticks can be spent clearing the exit.
