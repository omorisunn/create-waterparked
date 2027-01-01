# 双人跳水池 · Twin Dive

[下载蓝图 · Download `twin_dive.nbt`](twin_dive.nbt) · [液压跳台指南](../../guide/water-fixtures.zh-CN.md) · [Hydraulic Diving Platform guide](../../guide/water-fixtures.md)

和朋友各选一条泳道，约好蓄力时间。跳台放水时，两侧的黄铜信号灯会亮起。试着让两组灯同时亮起，并排落水。

Choose a lane each and agree how long to charge. Brass Signal Lamps light up on both sides of each platform as it releases water. Try to light both pairs at once and land side by side.

![两条泳道、分液池与池梯的俯视图和剖面图 · Top view and cross section of the two lanes, Item Drains and ladders](plan.png)

## 放置与补水

将 `twin_dive.nbt` 放入游戏实例的 `schematics/` 文件夹，在蓝图桌上载入。在平地预留 **14 × 15 格**，高度 **9 格**。最底层贴地放置。下面的坐标从未旋转蓝图的西北底角 (0, 0, 0) 算起。

1. 先完成池壁。若蓝图加农炮略过了水，请用水源铺满两条泳道的上下两层。两条泳道的 X 均为 5～10，Y 均为 1～2。北池 Z 为 3～5，南池 Z 为 9～11。两处池梯均可含水。
2. 站在西侧低处的箭头砖上，手持水桶右击 **A** 处的分液池 (3, 1, 4) 和 (3, 1, 10)，各倒一桶水。微型黄铜泵会在约 5 秒内把水送入储罐。每桶水可供对应的中型液压跳台起跳两次。戴上工程师护目镜可查看台内储水量。
3. 从 **E** 上台阶，踏上 **B** 处的跳台，按 **Shift** 进入。按住 **W** 蓄力，观察经验条位置的蓄力槽或台面指针 **C**。松开 **W** 起跳，蓄力越久跳得越远，1.5 秒即可蓄满。
4. 起跳前再按一次 **Shift** 可退出跳台，保留台内储水。落水后从东侧 **D** 的池梯上岸。

## Placement and filling

Copy `twin_dive.nbt` into your instance’s `schematics/` folder and load it at a Schematic Table. Reserve **14 × 15 blocks** on flat ground with **9 blocks** of height. Place the lowest layer just above ground. Coordinates start at the northwest bottom corner (0, 0, 0) before rotation.

1. Finish the walls first. If the Schematicannon skips water, fill both layers of both lanes with source water. Both pools span X 5–10 and Y 1–2. The north lane spans Z 3–5 and the south lane spans Z 9–11. The ladders can be waterlogged.
2. Stand on the arrow tiles on the lower west apron. Right-click each Item Drain at **A** with a water bucket, at (3, 1, 4) and (3, 1, 10). The Micro Brass Pumps take about five seconds to transfer the water to the tanks. Each bucket supplies two dives on its own Medium Hydraulic Diving Platform. Wear Engineer’s Goggles to check the water level.
3. Climb the steps at **E** and press **Shift** on the platform at **B** to enter. Hold **W** to charge and watch the gauge in place of your experience bar or the pointer at **C**. Release **W** to jump. Full power takes 1.5 seconds.
4. Press **Shift** again before jumping to exit without spending water. After landing, use the ladders at **D** to leave the pool on the east side.

## 双人练习 · Pair practice

每个分液池只加一桶水，足够两轮。每轮都先按 Shift 进入跳台。第一轮一起短按 W 试试近跳。第二轮都按住 W 蓄满力，由一人喊口令同时松开 W，另一人留意两组信号灯是否同时亮起。补水后交换分工，再挑战半槽起跳。

One bucket per Item Drain gives you two rounds. Press Shift to enter at the start of each round. Tap W together for the first jump. For the second, both hold W for a full charge. Have one player count down to release W and the other watch for both sets of lamps to light together. Refill both lanes, switch roles and try a half charge.

[旧版补水口改造 · Retrofit an earlier print](../../guide/fixture-fill.md)

## 材料清单 · Materials

| 材料 | Material | 数量 · Count |
|---|---|---:|
| 中型液压跳台 | Medium Hydraulic Diving Platform | 2 |
| 分液池 | Item Drain | 2 |
| 流体储罐 | Fluid Tank | 2 |
| 微型流体接口 | Micro Fluid Port | 4 |
| 微型铜水管 | Micro Copper Pipe | 10 |
| 微型黄铜泵 | Micro Brass Pump | 2 |
| 红石块 | Block of Redstone | 2 |
| 黄铜信号灯 | Brass Signal Lamp | 4 |
| 黄铜泳池梯 | Brass Pool Ladder | 4 |
| 黄铜泳池灯 | Brass Pool Lamp | 15 |
| 黄铜泳池栏杆 | Brass Pool Railing | 35 |
| 黄铜遮阳篷支柱 | Brass Awning Post | 8 |
| 泳池三角彩旗 | Pool Pennants | 8 |
| 泳道箭头瓷砖 | Lane Arrow Tiles | 4 |
| 白色泳池瓷砖楼梯 | White Pool Tile Stairs | 9 |
| 白色泳池瓷砖 | White Pool Tiles | 36 |
| 淡灰色泳池瓷砖 | Light Gray Pool Tiles | 18 |
| 淡蓝色泳池瓷砖 | Light Blue Pool Tiles | 24 |
| 青色泳池瓷砖 | Cyan Pool Tiles | 36 |
| 黄色泳池瓷砖 | Yellow Pool Tiles | 6 |
| 橙色泳池瓷砖 | Orange Pool Tiles | 37 |
| 云杉木板 | Spruce Planks | 188 |
| 去皮云杉原木 | Stripped Spruce Log | 68 |
| **建材合计** | **Total items** | **524** |

另需在两条泳道内铺满 72 格水源，给 4 格池梯注水，再向两个分液池各补一桶水。

Fill the two lanes with 72 source blocks, waterlog all four ladder blocks and add one bucket to each Item Drain.
