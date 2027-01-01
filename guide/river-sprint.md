# Brass River Sprint Target

[简体中文](river-sprint.zh-CN.md) · [Inlet Run schematic and course map](../examples/river-sprint/README.md) · [Brass Current Jets](current-jets.md)

Take an inflatable raft past a life ring on the bank. Hit the front on the approach and again after passing it. Ride solo or split the shots between two passengers.

## First run

1. Mount the target on a straight bank one or two blocks above the top water sources. Face it across the channel. Aim for a course about three blocks from the bank.
2. Start roughly four blocks to either side of the target. Your raft's centre must be at least two blocks along the bank from the target. Hold right-click with a [Brass Water Blaster](rinse-showers.md) to build pressure, then release. The whole front panel counts. A direct hit from a Splash Balloon works too.
3. The amber chevron starts the clock. Drift across the centre line. Two blocks beyond it the chevron becomes a solid green arrow. Any rider on the same raft can now fire the second shot. You have **8 seconds** from the first hit.
4. Once per run, a helper standing on dry ground can hit the front to add **2 seconds**. Wait at least 6 game ticks after the start. Simultaneous opening shots, hits from other boats and repeated assists give no extra time.

Adventure visitors can play. Watch the arrow for progress and read the result on a display or comparator. The finish signal lasts two seconds and then clears. A timeout, an empty raft or leaving the channel also resets the target. A wrench turns an idle target, and sneak-wrenching picks it up. An active run locks both actions.

## Reading the result

| State | Comparator | Lit tide lamps | Side output |
| --- | ---: | ---: | ---: |
| Waiting | 0 | 0 | 0 |
| First hit | 3 | 1 | 0 |
| Ready for the second shot | 6 | 2 | 0 |
| More than 4 seconds, within the limit | 9 | 3 | 9 |
| More than 2 seconds, up to 4 | 12 | 4 | 12 |
| Up to 2 seconds | 15 | 5 | 15 |

Stack five **Brass Tide Lamps** above the target or put a comparator behind it. Connect a finish light to the side. Extra time leaves the medal thresholds unchanged.

If the chevron stays dark, clear the line of sight and check for a regular water source under the centre of the hull. Measured from the centre of the target block, the raft's centre must stay 1.5–6.5 blocks out from the bank and within 8.5 blocks to either side. Keep ladders and waterlogged slabs away from this line.

## Showing the time on the bank

Place a sign by the queue. For a wider display, put two Display Boards side by side and drive them with a cogwheel on one end. A speed of 32 RPM works with the default settings.

Right-click the sign or board with a **Display Link**. Mount the link on the back of the target and select **Last River Sprint (s)**. Leave five characters for the time so even `10.00` fits. Allow extra room for an optional label and a space.

The time stays up after the finish pulse ends. It clears when another crew starts a run or the target reloads. Powering the link pauses updates until the power goes off.

## Crafting

| Left | Centre | Right |
| --- | --- | --- |
| | Rescue Ring | |
| Brass Sheet | Brass Splash Target | Clock |
| | Andesite Casing | |
