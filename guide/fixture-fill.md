# 给旧蓝图加装分液池 · Retrofitting an Item Drain

生存模式下，手持水桶**右击分液池**即可注水。普通流体储罐需要从管道或流体接口进水。新版蓝图已装好这套水路。旧存档保留原有设施、储罐和泳道，只需改造补水口。

In Survival, **right-click the Item Drain with a water bucket**. A standard Fluid Tank takes water through a pipe or port. New prints include the intake. On an earlier build you can keep the tank, attraction and pool in place.

## 位置 · Positions

从未旋转的蓝图西北底角数起，坐标为 (X, Y, Z)。每行是一套独立的补水口。

Read (X, Y, Z) from the northwest bottom corner before rotation. Each row is one intake.

| 蓝图 · Schematic | 分液池 · Item Drain | 原储罐 · Existing tank | 红石块 · Block of Redstone |
|---|---|---|---|
| [双人跳水池 · Twin Dive](../examples/twin-dive/README.md) | (3, 1, 4) | (4, 1, 4) | (3, 0, 3) |
| 同上 · Second lane | (3, 1, 10) | (4, 1, 10) | (3, 0, 9) |
| [双向发球池 · Serve & Return](../examples/ball-serve/README.md) | (3, 1, 5) | (4, 1, 5) | (3, 0, 4) |
| 东岸 · East bank | (18, 1, 5) | (17, 1, 5) | (18, 0, 6) |
| [踏浪水门 · Splash Gate](../examples/splash-gate/README.md) | (2, 2, 10) | (3, 2, 10) | (2, 0, 10) |

## 从下方接管 · Plumbing from beneath

每个补水口用 1 个分液池、2 个微型流体接口、1 个微型黄铜泵、5 个微型铜水管和 1 个红石块。下图是纵剖面，水管都在方块中间一排，竖线是方块边界。双向发球池东岸要左右镜像。

Each intake uses one Item Drain, two Micro Fluid Ports, one Micro Brass Pump, five Micro Copper Pipes and one Block of Redstone. The section below shows the centre row of both blocks. Mirror it horizontally on the east bank of Serve & Return.

~~~text
    分液池        流体储罐
  Item Drain    Fluid Tank
 +-----------+-----------+
 |     I     |     O     |
 |     ↓     |     ║     |
 |     ╚═══╡─┼─╞═══╝     |
 +-----------+-----------+
~~~

1. 在原储罐旁边放置分液池。暂时挖开下方，给两个方块底面正中央各装一个朝上的接口。分液池下的接口 **I** 保持输入，空手右击储罐下的接口 **O**，切换至输出。
2. 在 **I** 下面装微型黄铜泵，箭头朝下。在泵下方放一根微型铜水管，再朝储罐平接三根，最后向上接一根，连到 **O**。泵紧贴输入接口，水桶才会很快排空。
3. 按表放置红石块。双向发球池的两块红石块上可盖回挖出的云杉木板。给分液池倒一桶水，等约 5 秒。戴上工程师护目镜，检查储罐和设施内的水量。

1. Fit the Item Drain next to the tank. Work beneath both blocks. Install a port facing up at the centre of each underside. Leave **I** under the drain in input mode. Right-click **O** under the tank with an empty hand to switch it to output.
2. Mount the pump directly below **I** with its arrow pointing down. Fit one pipe under the pump, three more across towards the tank and one above the last pipe to meet **O**. Keeping the pump next to its input gives a faster refill.
3. Place the redstone block at the listed position. At Serve & Return, cover each redstone block with the spruce plank it replaces. Use a water bucket on the drain and wait about five seconds. Check the tank and the fixture with Engineer’s Goggles.
