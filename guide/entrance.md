# A working pool entrance

[简体中文](entrance.zh-CN.md) · [Boardwalk schematic and materials](../examples/park-entrance/README.md) · [Canopies and shade](terrace.md)

Build a one-block-wide lane with a **Brass Turnstile** between two railings. Stand in the direction guests will travel and place the turnstile on a solid floor. Its larger reader sits to your left. Use a Create wrench to rotate the gate a quarter turn. Hold the Ponder key over the gate, pass or pennants to see the entrance in use.

## Craft the pieces

Each table cell shows one row of the crafting grid. A dot leaves a slot empty.

| Result | Top | Middle | Bottom |
| --- | --- | --- | --- |
| 1 Brass Turnstile | `B . B` | `R C R` | `. D .` |
| 6 Pool Pennants | `S S S` | `R C Y` | `. . .` |

* For the **turnstile**, use two brass sheets (B), two brass pool railings (R), one cogwheel (C) and one redstone dust (D).
* For the **pennants**, use three string (S) above red, cyan and yellow wool (R, C, Y).
* For a **Waterpark Pass**, combine one paper, one cyan dye and one brass nugget in any order.

## Admit guests

Right-click the turnstile with a pass. To use the off hand, leave the main hand empty. The arm folds away for two seconds and the guest keeps the pass. An accepted pass has a half-second cooldown for that player. Tapping an open gate leaves the timer unchanged.

The gate waits for guests and vehicles to clear its arm before it closes. Other players can follow through the same opening. Use it to guide visitors and stage arrivals. It does not charge a fee or track individual admissions.

## Read the lane

Right-click with both hands empty to check the current state. A comparator facing away from the lane reads the same three states.

| Reader | Comparator | Lane |
| --- | ---: | --- |
| Red bar | 0 | Closed, ready for a pass |
| Green arrow | 8 | Open for entry or waiting for the lane to clear |
| Two blue arrows | 15 | Powered, open to everyone |

To open two lanes together, leave a single block between them. Put a **Brass Signal Lamp** in that space and a lever on top. The lever powers the lamp and both turnstiles. When you switch it off, an active pass keeps its remaining time. A clear lane without a pending pass closes after eight game ticks.

Hang **Pool Pennants** under a solid ceiling or a horizontal **Brass Awning Post**. They follow the beam automatically. Under a ceiling, turn them with a wrench. Guests can pass through the flags. Both the turnstile and the pennants can hold water. Use a pickaxe to recover the gate.
