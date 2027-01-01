# Building a lazy river

[Oxbow schematic and bill of materials](../examples/current-loop/README.md) · [简体中文](current-jets.zh-CN.md) · [River Sprint Target](river-sprint.md)

A **Brass Current Jet** pushes inflatable rafts, vanilla boats, swimmers, floating beach balls and loose items through a straight row of water sources. Test one straightaway before building the corners. Hold the Ponder key (W by default) over the item to see a demonstration.

![A jet and the first block of its current](../examples/current-loop/jet.png)

## Start with a straight channel

1. Build a channel five blocks wide and two blocks deep. Seal the sides and bottom, fill both layers with water sources and leave clearance for boats and riders.
2. In the middle of the end wall, put a jet level with the **top layer of water**. Its grille normally faces you. Sneak while placing it to aim it away. Right-click with a wrench to turn it a quarter turn.
3. Feed a Create shaft into the left or right side. Both directions of rotation push away from the grille. The jet starts at 8 RPM.
4. Check the reach with Engineer’s Goggles. Sneak while looking at the grille to locate the first missing water source or unloaded chunk. Place a raft in the second water block in front of the grille. Try an empty raft before taking a seat. While swimming, hold Sneak to ignore new pushes. Momentum and ordinary water currents still apply.

| Shaft speed | Maximum reach | Default stress per jet |
| ---: | ---: | ---: |
| 8 RPM | 4 blocks | 16 SU |
| 16 RPM | 8 blocks | 32 SU |
| 24 RPM | 12 blocks | 48 SU |
| 32 RPM | 16 blocks | 64 SU |
| 64 RPM | 16 blocks | 128 SU |

Above 32 RPM, stress continues to rise while speed and reach stay capped. The server setting `current_jet.currentJetStressImpact` defaults to 2 SU per RPM.

## Send a ball back

Mount the jet at the far end of a lane with its grille facing a Ball Spout. For a run of eight water sources, drive it at 16 RPM. A floating ball drifts back to the spout. A serve, paddle strike or blaster shot keeps its initial speed until the ball settles again. Power the jet with redstone to pause the return while a guest picks up the ball.

The [Ball Return schematic](../examples/ball-return/README.md) uses two water wheels to drive the jet and a pump. Load one ball and fire a blaster at either plate to practice a pass or a lob.

## Turn a corner

In this overhead view, B is closer to the crossing and takes over as the raft approaches. Put any arrow tiles **on the floor** so that the line at the surface stays open.

```text
                  B
                  ↓
                  ↓
  A → → → → → → → ×
                  ↓
                  ↓
                  ↓
```

- Feed the side shafts on both jets. Set them at the same height and give A enough speed to reach the crossing. Run B across it. Leave at least two blocks of water outside the bend for the stern.
- When both jets reach a hull, the one whose first water block is closer to the hull’s centre wins. The two pushes never add together. Avoid equal distances at a planned corner.
- Redstone power pauses a jet. The shaft continues to turn and the jet still draws stress. To stop the entire channel, put a clutch on the supply shaft.

## Find a gap in the current

Start at the first block in front of the grille. Flowing water, bubble columns, waterlogged blocks and unloaded chunks break the line. Put ladders, swim hoops and decorations to one side. A wide hull need only touch the line, but its centre must also be over a water source. Check the brake, shaft speed and water with goggles.

## Crafting

| Left | Centre | Right |
| --- | --- | --- |
|  | Propeller |  |
| Brass Sheet | Mechanical Pump | Brass Sheet |
| Cyan Pool Tiles | Shaft | Cyan Pool Tiles |

Each craft makes one jet. Getting a Mechanical Pump unlocks the recipe.
