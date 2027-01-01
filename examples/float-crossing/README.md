# 踏浪浮桥 · Float Crossing

[下载蓝图 · Download `float_crossing.nbt`](float_crossing.nbt) · [升降浮台指南](../../guide/water-fixtures.zh-CN.md) · [Hydraulic Float guide](../../guide/water-fixtures.md)

从西岸起跳，跟着淡蓝、黄、橙三块浮台过池。试试每次都落在刚刚升起的台面上。熟悉节奏后，从东岸逆着顺序跳回来。

Start on the west bank. Jump from blue to yellow to orange, trying to land just as each deck comes up. Once you know the rhythm, try going back against the wave.

![三座浮台的位置、中继器档位和一条回水支路的剖面图 · Float positions, repeater settings and one return circuit](plan.png)

## 搭建与游玩

将 `float_crossing.nbt` 放入游戏实例的 `schematics/` 文件夹，在蓝图桌上载入。留出 **11 × 13 格**的场地，高 **4 格**。跳跃路线和池边楼梯上方再留 **4 格**净空。图中坐标从未旋转蓝图的西北底角数起。

1. 从北侧楼梯上来，保持拉杆关闭。蓝图加农炮会略过水源。砌好池壁后，在 Y = 2、X = 2～8、Z = 8～11 的空位铺满 **22 格水源**。保留地漏和浮台下方的六格微型水路。
2. 站到 **A** 处的彩色瓷砖上。手持水桶右击前方的分液池，三处分液池各倒一桶。池水不参与供水。
3. 站在北侧的橙色瓷砖上，低头拉下 **B** 处的拉杆。走到西侧箭头。首次启动约 5 秒后，第一座浮台升到最高处，停留约一秒。这时起跳，落稳后赶在台面下降前跳向下一座。落水后从泳道南侧绕回岸边。
4. 收起拉杆可停泵。已经蓄满的浮台会完成本轮升降。重新打开拉杆即可续玩，回路完好时无需再次注水。

## Setup and play

Copy `float_crossing.nbt` into your instance’s `schematics/` folder and load it at a Schematic Table. Reserve **11 × 13 blocks**, **4 blocks** high. Leave **4 more blocks** clear above the jumps and stairs. Coordinates start at the northwest bottom corner before rotation.

1. Come up the north steps and leave the lever off. The Schematicannon skips water. After the walls are in place, fill the openings at Y = 2, X = 2–8, Z = 8–11 with **22 source blocks**. Keep the six Micro Waterpark blocks beneath the drains and floats.
2. Stand on each coloured tile marked **A**. Right-click the Item Drain in front of you with a water bucket. Use one bucket per drain. The pool water stays separate.
3. Stand on the orange tile in the north. Look down and switch on **B**. Move to the west arrow. On a fresh start, the first deck reaches the top in about five seconds. Jump onto it, then jump again before it descends. Each deck stays up for about a second. If you fall in, wade around the south side and climb back out.
4. Switch off to stop the pumps. Charged floats finish the current lift. Switch on again to resume. An intact loop needs no more water.

## 水路与节拍 · Water and timing

每座中型升降浮台每次用水 **500 mB**。下降时，铜喷口把水喷进北侧紧邻的回水地漏。地漏下的微型黄铜泵朝南，能同时从北侧分液池和上方地漏取水。若拆开维修，把浮台正下方的微型流体接口调到输出，其余两个接口保持输入。

Each Medium Hydraulic Float uses **500 mB per lift**. As it descends, its copper spout returns the water to the Return Drain immediately north of it. The south-facing Micro Brass Pump beneath that drain draws from the Item Drain to the north and the Return Drain above. When rebuilding, set only the Micro Fluid Port beneath the float to output. Both other ports take water in.

玻璃下的中继器将信号分成三路，三台泵依次启动，相隔 **20 游戏刻**。图中的数字是中继器档位。表中是拉下拉杆后信号抵达各路的时间，浮台还需等待进水。途中停泵或挡住台面后，实际升起的时刻会随各路余水而变化。

Repeaters under the glass start the pumps **20 game ticks apart**. The diagram shows repeater settings. The table gives signal delays from the lever. Each float then needs time to fill. Stopping mid-cycle or obstructing a deck can change the next lift time on that branch.

| 浮台 · Float | 分液池 · Item Drain | 回水地漏 · Return Drain | 台面 · Deck | 信号延时 · Signal delay |
|---|---|---|---|---|
| 1 淡蓝 · Blue | (3, 2, 7) | (3, 3, 8) | (3, 3, 9) | 8 刻 · 0.4 s |
| 2 黄色 · Yellow | (5, 2, 7) | (5, 3, 8) | (5, 3, 9) | 28 刻 · 1.4 s |
| 3 橙色 · Orange | (7, 2, 7) | (7, 3, 8) | (7, 3, 9) | 48 刻 · 2.4 s |

## 材料清单 · Materials

| 材料 | Material | 数量 · Count |
|---|---|---:|
| 中型升降浮台 | Medium Hydraulic Float | 3 |
| 中型回水地漏 | Medium Return Drain | 3 |
| 分液池 | Item Drain | 3 |
| 微型流体接口 | Micro Fluid Port | 9 |
| 微型铜水管 | Micro Copper Pipe | 9 |
| 微型黄铜泵 | Micro Brass Pump | 3 |
| 拉杆 | Lever | 1 |
| 红石中继器 | Redstone Repeater | 10 |
| 红石粉 | Redstone Dust | 7 |
| 玻璃 | Glass | 15 |
| 黄铜泳池灯 | Brass Pool Lamp | 9 |
| 泳道箭头瓷砖 | Lane Arrow Tiles | 2 |
| 白色泳池瓷砖楼梯 | White Pool Tile Stairs | 17 |
| 白色泳池瓷砖 | White Pool Tiles | 68 |
| 淡灰色泳池瓷砖 | Light Gray Pool Tiles | 44 |
| 青色泳池瓷砖 | Cyan Pool Tiles | 111 |
| 淡蓝色泳池瓷砖 | Light Blue Pool Tiles | 23 |
| 黄色泳池瓷砖 | Yellow Pool Tiles | 5 |
| 橙色泳池瓷砖 | Orange Pool Tiles | 9 |
| **建材合计** | **Total items** | **351** |

另需 22 格池水和 3 桶循环水。按默认设置，蓝图加农炮用 1 个火药即可完成打印。

Add 22 source blocks for the pool and three buckets for the loops. One Gunpowder powers the entire print under the default Schematicannon settings.
