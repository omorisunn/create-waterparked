# Jade Courtyard · 翠莲水庭

[Download · 下载蓝图](jade.nbt) · [Garden guide](../../guide/garden.md) · [花园搭建指南](../../guide/garden.zh-CN.md)

![A glazed roof over flowering trellises · 玻璃顶下的藤花架和浮莲灯](garden.png)

A **19 × 10 × 13** garden pool with a glazed arch, eight seats and six yellow ladder landings. Follow the three stars on the floor down the center of the pool. Swim close to either bank to open the lanterns.

这座 **19 × 10 × 13** 格的水庭有一座玻璃拱廊、八个座位和六处带黄色标记的爬梯出口。沿池底三颗星的方向可以直游到对岸，靠近两侧游动则能点亮浮莲灯。

## Placement · 放置

Copy `jade.nbt` into the instance’s `schematics/` folder. Load it at a Schematic Table. Match the tiles at Y=2 to the surrounding path and clear the full footprint before printing. The example contains no air markers or entities.

把 `jade.nbt` 放进游戏实例的 `schematics/` 文件夹，在蓝图桌载入。让 Y=2 的铺砖与周围步道齐平，施工前先清空整个建筑范围。蓝图不含空气标记或实体。

Coordinates start at the northwest bottom corner before rotation. East increases X and south increases Z. 坐标原点是未旋转蓝图的西北底角，向东为 X 正方向，向南为 Z 正方向。

| Feature · 位置 | X, Y, Z | Notes · 说明 |
|---|---|---|
| Entries · 出入口 | 8–10, 2, 0 / 12 | Both paths are three blocks wide. 南北两侧入口均为三格宽。 |
| Pool · 水池 | 2–16, 1–2, 4–8 | Two layers of source water. 两层均需注满水源。 |
| Clear channel · 畅通水道 | 2–16, 1–2, 5–7 | Three air blocks overhead. 上方留有三格净空。 |
| Exits · 爬梯 | 4 / 9 / 14, 1–2, 4 / 8 | Face inward. Leave the yellow landings clear. 爬梯朝池内，黄色落脚处保持畅通。 |
| Floating lights · 池面浮灯 | 2 / 5 / 7 / 11 / 13 / 16, 3, 4 / 8 | Pin the four end lamps at X=2 and X=16. 两端 X=2 和 X=16 的四盏灯设为常亮。 |
| Bowl lights · 花槽浮灯 | 0 / 18, 4, 6 | Fill each planter below the light. Pin both lamps. 灯下花槽加水，两盏均设为常亮。 |

![The clear lane between the lotus lights · 两列浮莲之间的泳道](lanterns.png)

## Before opening · 开放前检查

1. Check for **156 water sources** after printing. The design includes 138 open sources, 12 waterlogged ladder sections and six filled planters. Four of the planters sit beneath the trellises at X=5 or 13, Z=0 or 12.
2. Refit any lanterns that dropped before their supports filled. Set the six fixed lights with an empty hand. Leave the other eight in automatic mode. Each pool cell is within four horizontal steps of an exit.
3. For an optional one-way raft run, replace the wall tile at **(1, 2, 6)** with a [Brass Current Jet](../../guide/current-jets.md) facing east. Feed its side shaft at 32 RPM and add a redstone brake. Stop the current to recover the raft at the opposite wall.

1. 打印后检查 **156 格水源**。其中 138 格为普通水源，12 格为含水爬梯，另有 6 格为灌满水的花槽。除两盏花槽浮灯下方外，另外四个花槽位于 X=5 或 13、Z=0 或 12 的花架下方。
2. 如果浮灯在注水前掉落，请在水源补齐后放回。空手右击，将上表中的六盏灯设为常亮，其余八盏保持自动。池内任一格到最近的爬梯，水平方向最多走四格。
3. 若要体验单程漂流，可将 **(1, 2, 6)** 的池壁砖换成朝东的[黄铜推流器](../../guide/current-jets.zh-CN.md)。从侧面传动杆输入每分钟 32 转的动力，接好红石制动，到达对岸后先停流再收艇。

## Materials · 用料

**768 finished blocks and plants, plus water.** The optional drive is extra. Craft 13 batches of planters, six of trellises and seven of lotus lanterns. The recipes use 12 additional awning posts and seven additional pool lamps.

**共需 768 件成品建材和植物，另备水。** 可选的推流装置另计。花槽合成 13 次，藤花架合成 6 次，浮莲灯合成 7 次。合成这些方块另需 12 根黄铜遮阳篷支柱和 7 盏黄铜泳池灯。

| Block | 方块 | Count · 数量 |
|---|---|---:|
| Stone | 石头 | 184 |
| Cyan Pool Tiles | 青色泳池瓷砖 | 122 |
| White Pool Tiles | 白色泳池瓷砖 | 106 |
| Wave Border Tiles | 浪花饰边瓷砖 | 60 |
| Light Blue Pool Tiles | 淡蓝色泳池瓷砖 | 50 |
| Blue Pool Tiles | 蓝色泳池瓷砖 | 40 |
| Glazed Pool Planter | 釉陶花槽 | 26 |
| Brass Vine Trellis | 黄铜藤花架 | 24 |
| Smoked Brass Skylight | 遮光黄铜天窗 | 22 |
| Brass Skylight | 黄铜天窗 | 20 |
| Yellow Pool Tiles | 黄色泳池瓷砖 | 18 |
| Brass Pool Lamp | 黄铜泳池灯 | 15 |
| Brass Awning Post | 黄铜遮阳篷支柱 | 14 |
| Floating Lotus Lantern | 浮莲灯 | 14 |
| Brass Ridge Light | 黄铜屋脊灯 | 13 |
| Brass Pool Ladder | 黄铜泳池梯 | 12 |
| Pink Tulip | 粉红色郁金香 | 8 |
| Slatted Pool Bench | 池畔木条长椅 | 8 |
| Cornflower | 矢车菊 | 4 |
| Fern | 蕨 | 4 |
| Oxeye Daisy | 滨菊 | 4 |
