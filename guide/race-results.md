# Display the top three swimmers

![A 15 m board with three sample times in Driftwater Gardens](../examples/pool-deck/scoreboard.png)

Use one **Brass Scoreboard** per straight lane. Place the starting block and the finish pad in line, facing each other. They can be at different heights.

## Craft and install

Make one scoreboard with this shaped recipe. Use full blocks of black stained glass.

| Left | Middle | Right |
| --- | --- | --- |
| Brass Sheet | Electron Tube | Brass Sheet |
| Black Stained Glass | Redstone Comparator | Black Stained Glass |
| Brass Sheet | Leave empty | Brass Sheet |

Start at the wall block directly **behind the finish pad**. Place the scoreboard one to four blocks above it on a supporting surface. Face the board toward the starting block. If several boards in that column face the lane, the lowest matching board takes the result.

| Existing schematic | Lane one | Lane two |
| --- | --- | --- |
| [Tideway](../examples/pool-deck/README.md) | (18, 4, 4) | (18, 4, 8) |
| [Driftwater Gardens](../examples/driftwater/README.md) | (40, 4, 9) | (40, 4, 13) |

Both builds have a finish lamp under each of these positions. Coordinates are local X, Y, Z offsets from the lower northwest corner of the unrotated structure, starting at zero. The boards face west. In rotated builds, find the lamps behind the finish pads.

## Time a race and print cards

1. Put a stopped stopwatch in your off hand, leave your main hand empty and right-click the starting block under your feet.
2. Swim to the opposite pad. Touch it while holding the same watch in either hand. Each server tick counts as 0.05 seconds.
3. Right-click the board with both hands empty to read the full results in chat. Each swimmer holds one place. The fastest three personal bests appear in order. The first swimmer to post a tied time stays ahead.
4. Use a sheet of paper on a populated board to print a **Race Card**. Survival printing consumes one sheet. Empty boards consume no paper and printed cards keep their original results.
5. The placer or a server operator can use a brush to reset the board. Builders with interaction permission can reset unowned schematic boards. Breaking a board erases its results. Printed cards survive either action.

The first valid swim sets the course length in horizontal blocks. Reset the board before changing the distance. Manually started watches, watches carried across the finish by another player and finishes in other lanes can still record personal times. They cannot post to the board.

## Connect displays and redstone

A comparator reads 0 for an empty board and 5, 10 or 15 for one, two or three places. The finish pad still supplies its usual short pulse for a signal lamp.

Attach a Create **Display Link** to the board and select **Race Results**. Reserve three rows. A narrow display shortens names first and then hides ranks to preserve complete times. Dashes mean there is too little space for the whole time. Resetting the board clears all three rows.

The board checks the watch, swimmer, start, heading, distance and elapsed time. It does not track the swimmer between endpoints or distinguish swimming from other movement. Use a referee for competitive races.
