# Six instruments for a water slide

[简体中文](slide-instruments.zh-CN.md) · [Refill a blaster during the ride](slide-refill.md) · [Link two portals](slide-portals.md)

Aim an attachment at a connected slide and use the placement preview. **Right-click its housing with both hands empty** to change a setting. Sneak and right-click to restore the default and clear the reading. Engineer’s Goggles show both values.

| Instrument | Operation | Comparator |
| --- | --- | --- |
| Speedometer | Pulses at or above the target speed. Starts at 12 m/s, cycles from 4 to 32 m/s in steps of 4 | One level per 2 m/s |
| Raft detector | Matches all rafts, empty rafts, occupied rafts, full rafts or occupied rafts with free seats. Ignores solo swimmers | Passengers on the last raft |
| Passage divider | Pulses and starts over every 2, 3, 4, 5, 6, 8, 10, 12 or 16 passages | Count in this group |
| Dispatch timer | Holds a signal for 1, 2, 3, 5, 8, 12 or 15 seconds. Each new passage restarts the hold | Whole seconds between the last two passages |
| Slide bell | Pulses and plays a bell, dolphin, splash or experience orb sound. Changing the sound plays a sample | None |
| Slide brake | Supply rotation to slow rafts and riders on a strip 2, 4, 6 or 8 metres long | Proportional to the reduction, with level 15 representing 100% |

## Allow room between rafts

Install the timer just past a launch and set it to three seconds. Wire a warning lamp to its output. Once a raft crosses the stripe, the lamp lights. Let the next raft go when the lamp goes out. For a record of the actual interval, connect a Display Link to the timer housing and a Display Board.

* The second passage gives the first interval reading, capped at 60 seconds. The lamp follows the hold setting independently.
* Crossing in either direction counts. Waiting on a stripe never counts twice. A bell merges sounds within the same tick.
* A normal pulse lasts four game ticks. Comparators top out at 15. All five instruments with numerical readings work with Display Links.
* The brake reduces speed by 50% at 64 RPM and 80% at 256 RPM. Either direction works. A stopped shaft lets riders glide freely.
* Hold the Ponder key over each item for an installation and operation lesson.
