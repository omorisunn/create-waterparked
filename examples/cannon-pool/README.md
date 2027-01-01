# 水炮训练池 · Water Cannon Pool

[下载蓝图 · Download `cannon_pool.nbt`](cannon_pool.nbt) · [分层图和用料 · Layers and materials](../water-map.html#cannon_pool) · [水炮](../../guide/water-fixtures.zh-CN.md#用水炮射门和打靶) · [Water Cannon](../../guide/water-fixtures.md#aim-a-water-cannon)

**试试连续三炮。** 先把弹跳沙滩球送进对岸的水球门，再抬高炮口打开泼水箱。水花落下后，球还能回到原位吗？切回平射，再进一球就算完成。

**Try three shots.** Score a goal, raise the barrel and open the Drench Tank. Wait for the spray to clear. Can you score again with the same ball?

![北侧取水井、手摇曲柄、平射球路与高射落点 · North intake, crank and both firing angles](plan.png)

## 安装与注水

将蓝图文件放进游戏实例的 `schematics/` 文件夹，用蓝图桌载入。预留 **11 × 16 格**地面和 **9 格**高度。坐标从未旋转蓝图的西北底角 (0, 0, 0) 起算，X 向东，Z 向南。蓝图加农炮会跳过水源。

1. **给取水井 A 加水。** 从北侧正中的台阶进入井室，站在木板上，对准井底。先在两台动力泵下方的 (3, 1, 5)、(5, 1, 5) 各倒一桶水，再给靠近自己的 (4, 1, 4) 加水。等六格都成为水源。若关闭了水源转化，请将两台泵改接到外部水源。
2. **给泳池加水。** 沿左右两侧的楼梯登上池畔。将 X 4–6、Y 3、Z 6–12 填成一层水源，再给水球门下方 (5, 3, 13) 补水，共 **22 格**。水面要齐平，别漏掉球门下的一格。
3. **摇动曲柄 B。** 回到北岸的黄色台阶 (5, 3, 3)，按住右键摇动左侧的手摇曲柄，不要潜行。两台动力泵以 **32 RPM** 运转。右手边三盏黄铜信号灯全部亮起后松手。

## 开炮

- **开球。** 站到水下黄砖 D 正中 (5, 3, 8)，竖直向下抛出一颗弹跳沙滩球。回到北岸，等球浮稳。
- **平射。** 保持拉杆 C 断电，空出一只手右击拉杆后方的水炮。球门 F 左侧的黄铜计分器记录进球，门内的水柱将球送回黄砖附近。
- **高射。** 摇动曲柄补水。拉下拉杆，再次右击水炮。水柱应击中前方 5 格、上方 2 格的泼水箱 E。放水后关掉拉杆，摇动曲柄补水，再平射一次。
- **排查。** 面向泳池时，右侧三盏灯由近至远分别指示水炮、泼水箱和水球门。前灯不亮时，检查 (5, 2, 5) 的动力泵和上方水管。中灯或后灯不亮时，检查 (3, 2, 5) 的动力泵及沿西岸铺设的流体管道。两台泵都应朝上。人和船会挡住炮口，球偏离中线时可潜行空手右击将其捡回。

## Build and prime

Copy the NBT file to the instance’s `schematics/` folder and load it at a Schematic Table. Allow **11 × 16 blocks** of space and **9 blocks** of headroom. Coordinates start at the unrotated northwest bottom corner (0, 0, 0). X increases eastward and Z southward. The Schematicannon skips water sources.

1. **Prime well A.** Take the middle steps on the north side. Stand on the planks and aim at the well floor. Fill (3, 1, 5) and (5, 1, 5) beneath the Mechanical Pumps, then (4, 1, 4) in the near row. Wait for all six sources to form. If source conversion is disabled, connect both pumps to an external supply.
2. **Fill the lane.** Go up either side staircase. Fill X 4–6, Y 3, Z 6–12 with one layer of water sources. Include (5, 3, 13) beneath the goal for **22 sources** in all.
3. **Turn crank B.** Stand on the yellow slab at (5, 3, 3). Hold Use on the Hand Crank to your left while standing upright. Both pumps run at **32 RPM**. Release the crank when all three Brass Signal Lamps on the right light up.

## Fire three shots

- **Set the ball.** Stand on the yellow tile in the water at D (5, 3, 8). Throw a Bouncing Beach Ball straight down. Return to the north bank and let it settle.
- **Pass low.** Leave lever C off. With one hand free, right-click the Water Cannon beyond the lever. The Brass Rally Counter on the left of goal F records the point. The goal sends the ball back towards the yellow tile.
- **Aim high.** Turn the crank to refill. Switch on the lever. Fire again to open Drench Tank E, five blocks ahead and two blocks up. Switch off the lever and refill before the final low shot.
- **Check the lights.** From near to far the lamps show the cannon, tank and goal. If the first stays dark, check the pump at (5, 2, 5) and the pipe above it. For either of the other lamps, check the pump at (3, 2, 5) and the pipes along the west bank. Both pumps should face up. People and boats can block shots. If the ball drifts off centre, sneak and right-click it with an empty hand to pick it up.

## 备料 · Supplies

蓝图加农炮需 **396 件材料**和 **1 份火药**。使用两个木桶备料，另带水桶和弹跳沙滩球。

Stock two barrels with the **396 items** below and supply the Schematicannon with **one Gunpowder**. Bring water buckets and a Bouncing Beach Ball separately.

| 材料 | Material | 数量 · Count |
|---|---|---:|
| 云杉木板 | Spruce Planks | 114 |
| 青色泳池瓷砖 | Cyan Pool Tiles | 54 |
| 白色泳池瓷砖楼梯 | White Pool Tile Stairs | 34 |
| 黄铜泳池栏杆 | Brass Pool Railing | 31 |
| 去皮云杉原木 | Stripped Spruce Log | 31 |
| 白色泳池瓷砖 | White Pool Tiles | 23 |
| 淡蓝色泳池瓷砖 | Light Blue Pool Tiles | 19 |
| 流体管道 | Fluid Pipe | 18 |
| 黄铜泳池灯 | Brass Pool Lamp | 11 |
| 黄铜遮阳篷支柱 | Brass Awning Post | 9 |
| 橙色泳池瓷砖 | Orange Pool Tiles | 8 |
| 浪花饰边瓷砖 | Wave Border Tiles | 8 |
| 黄铜泳池观察窗 | Brass Pool Window | 5 |
| 黄色泳池瓷砖 | Yellow Pool Tiles | 5 |
| 黄铜信号灯 | Brass Signal Lamp | 3 |
| 白色泳池瓷砖台阶 | White Pool Tile Slab | 3 |
| 红石比较器 | Redstone Comparator | 3 |
| 红石块 | Redstone Block | 3 |
| 动力泵 | Mechanical Pump | 2 |
| 传动杆 | Shaft | 2 |
| 泳道箭头瓷砖 | Lane Arrow Tiles | 2 |
| 齿轮 | Cogwheel | 1 |
| 手摇曲柄 | Hand Crank | 1 |
| 黄铜计分器 | Brass Rally Counter | 1 |
| 中型泼水箱 | Medium Drench Tank | 1 |
| 中型水球门 | Medium Water Polo Goal | 1 |
| 中型水炮 | Medium Water Cannon | 1 |
| 黄色泳池瓷砖台阶 | Yellow Pool Tile Slab | 1 |
| 拉杆 | Lever | 1 |
