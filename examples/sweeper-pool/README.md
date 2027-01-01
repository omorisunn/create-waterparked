# 扫水踏桩池 · Sweeper Pool

从西岸出发，沿南侧六根踏桩跳过水柱。到第六根踏桩时，等升降浮台托你跳上黄色高台。一桶水能让中型扫水转臂转过一圈多，另一桶在浮台和回水地漏之间循环。

Start on the west bank, jump the sweeping stream and cross six stepping stones on the south side. Ride the Hydraulic Float up to the yellow finish. One bucket powers just over a turn of the Medium Sweeper Jet. A second bucket circulates between the float and its Return Drain.

[蓝图 · Schematic](sweeper_pool.nbt) · [分层注水图与备料表 · Layers and supplies](../water-map.html#sweeper_pool)

![踏桩路线、两条水路与最后一跳 · Stepping stones, water circuits and the last jump](plan.png)

## 建造与注水

将 `sweeper_pool.nbt` 放入游戏实例的 `schematics/` 目录，在蓝图桌上载入。选一块 **13 × 17 格**的平地。结构高 **6 格**，顶上再留 **4 格**给泳客起跳。图中坐标从未旋转蓝图的西北底角 (0, 0, 0) 算起，向东为 X 正方向，向南为 Z 正方向。

1. **先关掉两个拉杆。** 蓝图加农炮会装好水管和中继器。由南侧楼梯上甲板，在 X 3～9、Y 3、Z 5～11 的水池内铺一层水源。保留踏桩、管道和设备，补齐其余 **38 格**水源。
2. **给升降浮台注水。** 站在北岸淡蓝色瓷砖上，手持水桶右击分液池 **B** (6, 3, 4)。浮台每次使用 500 mB 水，回落时向北排入回水地漏。地漏下方的微型黄铜泵将水抽回浮台。
3. **给扫水转臂注水。** 移到旁边的橙色瓷砖上，手持水桶右击分液池 **C** (7, 3, 4)。这条水管沿池底通往中央喷口。中型转臂每游戏刻消耗 10 mB 水，**一桶可工作 5 秒**。池水不会替它补水。

## 单人过关

- **拨动 A。** 站在西岸的箭头瓷砖 (2, 3, 8) 上，打开身后的拉杆，转身面向东。透过地板玻璃可看到中继器依次亮起。水泵延时 2 秒启动，首次开关约 4 秒后喷口才有水。
- **跟着水柱起跳。** 新建的转臂起初朝北。在水柱开始顺时针旋转时跳上 1 号踏桩。沿南侧的 2、3、4、5、6 号踏桩前进。水柱接近脚边时跳起。若按每次落脚稍停再起跳的节奏前进，水柱会在 3 号与 4 号之间从脚下扫过。
- **跳上 H，再跳到 F。** 在 6 号踏桩上等浮台刚刚升到最高处，向西北跳上去。浮台在高处停留 **1 秒**，落脚后立即向西跳到黄色高台 (4, 5, 6)。
- **换向重玩。** 站在 5 号踏桩上，拨动旁边的拉杆 **D** 可使转臂反转。关掉 A，等中继器熄灭、转臂停稳。只需给 C 再添一桶水，然后回到起点。转臂会从停下的位置继续转动。断电后管道中若有余水，重新通电即可用完。

## Build and fill

Copy `sweeper_pool.nbt` into the instance’s `schematics/` folder and load it at a Schematic Table. Allow a flat **13 × 17** site. The build is **6 blocks** high. Leave another **4 blocks** clear for jumping. Coordinates start at the northwest bottom corner (0, 0, 0) before rotation. X increases eastward and Z southward.

1. **Leave both levers off.** The Schematicannon installs the pipes and repeaters. Take the south stairs to the deck. Fill the pool at X 3–9, Y 3, Z 5–11 with a single layer of water sources. Keep the stones, pipes and equipment in place. The remaining **38 cells** need water.
2. **Prime the float.** Stand on the light blue tile on the north bank and right-click Item Drain **B** (6, 3, 4) with a water bucket. Each lift uses 500 mB. As the float drops it empties north into the Return Drain. The Micro Brass Pump below draws the water back.
3. **Fill the jet.** Stand on the adjacent orange tile and right-click Item Drain **C** (7, 3, 4) with a water bucket. This pipe runs under the pool to the central outlet. The Medium Sweeper Jet spends 10 mB per tick. **One bucket lasts five seconds.** Pool water never refills the jet.

## Solo run

- **Flip A.** Stand on the west arrow tile (2, 3, 8), switch on the lever behind you and face east. Watch the repeaters light up through the glass floor. Both pumps start after two seconds. On the first run the stream appears about four seconds after you throw the lever.
- **Jump the stream.** A new jet faces north. Jump onto stone 1 as it starts turning clockwise. Follow the south arc through stones 2, 3, 4, 5 and 6. Jump as the stream approaches your feet. With a brief pause between jumps you can cross it in midair between stones 3 and 4.
- **Hop onto H and finish at F.** Wait on stone 6 until the float reaches full height. Jump northwest onto it. It holds for **one second**. As soon as you land, jump west to the yellow finish (4, 5, 6).
- **Reverse and replay.** From stone 5, flip the nearby lever **D** to reverse the sweep. Switch A off, wait for the repeaters to go dark and let the arm stop. Refill only C and return to the start. The jet resumes where it stopped. Switching A back on will also use any water left in the line.

## 备料 · Supplies

蓝图加农炮需要 **1 份火药**，装填下表中的 354 件材料，共发射 333 次。每个微型水上乐园方块内的部件会一同发射。另备水桶，铺好水池后还需两桶水启动设备。

Supply the Schematicannon with **1 gunpowder** and the 354 items below. It fires 333 times, sending the parts of each Micro Waterpark together. Bring water buckets for the pool and two more fills for the machinery.

| 建材 | Material | 数量 · Count |
|---|---|---:|
| 去皮云杉原木 | Stripped Spruce Log | 82 |
| 青色泳池瓷砖 | Cyan Pool Tiles | 62 |
| 白色泳池瓷砖 | White Pool Tiles | 38 |
| 淡蓝色泳池瓷砖 | Light Blue Pool Tiles | 36 |
| 云杉木板 | Spruce Planks | 36 |
| 微型铜水管 | Micro Copper Pipe | 23 |
| 黄铜泳池灯 | Brass Pool Lamp | 13 |
| 白色泳池瓷砖楼梯 | White Pool Tile Stairs | 12 |
| 玻璃 | Glass | 12 |
| 红石粉 | Redstone Dust | 10 |
| 红石中继器 | Redstone Repeater | 6 |
| 微型流体接口 | Micro Fluid Port | 5 |
| 橙色泳池瓷砖 | Orange Pool Tiles | 5 |
| 黄色泳池瓷砖 | Yellow Pool Tiles | 4 |
| 分液池 | Item Drain | 2 |
| 微型黄铜泵 | Micro Brass Pump | 2 |
| 拉杆 | Lever | 2 |
| 泳道箭头瓷砖 | Lane Arrow Tiles | 1 |
| 中型升降浮台 | Medium Hydraulic Float | 1 |
| 中型回水地漏 | Medium Return Drain | 1 |
| 中型扫水转臂 | Medium Sweeper Jet | 1 |
| **合计** | **Total** | **354** |
