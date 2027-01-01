# 漂流河上下客站 · River Landing

[下载蓝图 · Download `river_landing.nbt`](river_landing.nbt) · [分层图和用料 · Layers and materials](../water-map.html#river_landing) · [泊艇喷口](../../guide/water-fixtures.zh-CN.md#让船在漂流河边停靠) · [Mooring Jets](../../guide/water-fixtures.md#board-a-raft-on-a-lazy-river)

在西岸放下一艘空艇，沿着河岸走到黄白色顶棚下。泊艇喷口会让船停靠两秒，等你上船。坐一圈回到站台，按下潜行键，让下一位游客接着坐。

Launch an empty boat on the west bank. Walk to the striped shelter on the south bank. The Mooring Jet gives you two seconds to board. When you return, sneak to dismount and let the next guest ride.

![漂流河、水车、取水井、放艇台、上船处和直通开关 · River, water wheel, pump intake, dock, boarding tile and bypass](plan.png)

## 启用

蓝图大小为 **17 × 8 × 21 格**。以下均为相对坐标（X，Y，Z）。原点在西北角底部，X 向东，Z 向南。未旋转时从西南角的白色台阶进入。使用蓝图加农炮打印后，先加水，再放艇。

1. **漂流河 A**。在 Y 3 层、X 4～12、Z 7～15 的范围内铺满水源，绕开中央的 3 × 3 木岛，共 72 格。四台黄铜推流器的格栅前都应是水源。
2. **取水井 B**。在南侧补齐 2 × 2 的水源。站在井东侧，向（8，3，18）和（9，3，19）各倒一桶水，等四格都变成水源。井边的动力泵朝北，直接把水送进泊艇喷口下方的流体储罐。
3. **水车 C**。从北侧木台走上水车南侧的观察窗（5，4，2）。打开活板门，朝东侧观察窗的内壁倒水，在（5，4，1）放下一格水源，再关上活板门。西侧水车以 **8 RPM** 转动。戴上工程师护目镜，确认四台推流器和动力泵均以 **16 RPM** 运转。
4. **放艇台 D**。确认直通开关 F 已断电。等中型泊艇喷口蓄满 **250 mB** 水。站在西岸橙色瓷砖上，手持一艘 **1×2 充气艇**右击黄铜放艇台（3，4，8），再双手留空右击放艇。放艇台前方的 3 × 4 水面要留空。

## 上下客

- **登船 E**。站在泊艇喷口西侧的十字齿轮箱上（7，4，16），看向河面。水柱接住船后，右击船身。一时没赶上，等它顺时针绕回来即可。冒险模式的游客也能登船。
- **提前出发**。向前划桨或转向，船就会脱离水柱。岸边的同伴也可以空手右击喷口提前放行。只想随水漂流时，松开方向键。
- **连续漂流 F**。接通喷口东侧的拉杆（9，4，16），船会直接通过。断电后恢复停靠。按潜行键下船。停运时，潜行右击空船即可收回。
- **换成大船**。此站装的是中型泊艇喷口，只能停靠 1×2 充气艇。要接待 2×2 充气艇，可另建三格宽的泊位，将大型喷口中心和航道中心相隔三格，并为底座预留 3 × 3 的位置。

## Start the river

The schematic measures **17 × 8 × 21 blocks**. Coordinates are local (X, Y, Z) from the bottom northwest corner. X increases east and Z increases south. In the original orientation, enter by the white steps in the southwest. After printing, add the water before launching a boat.

1. **River A**. Fill one layer at Y 3, X 4–12, Z 7–15. Leave the 3 × 3 wooden island in the centre. All 72 cells should be water sources, including the one in front of each Brass Current Jet.
2. **Well B**. Fill the 2 × 2 well on the south bank from its east rim. Pour a bucket at (8, 3, 18) and another at (9, 3, 19). Wait for all four cells to become sources. The north-facing Mechanical Pump feeds the Fluid Tank beneath the Mooring Jet.
3. **Wheel C**. From the north deck, climb onto the window at (5, 4, 2). Open the trapdoor, pour against the inside of the east window to place a source at (5, 4, 1), then close the hatch. The Water Wheel turns at **8 RPM**. With Engineer’s Goggles, check all four jets and the pump run at **16 RPM**.
4. **Dock D**. Leave bypass F off. Wait for the Medium Mooring Jet to store **250 mB**. Stand on the orange tile on the west bank. Right-click the Brass Raft Dock at (3, 4, 8) with a **1×2 Inflatable Boat**. Right-click again with both hands empty. Keep the 3 × 4 launch area clear.

## Take a ride

- **Board at E**. Stand on the Gearbox west of the nozzle, at (7, 4, 16). Right-click the side of the boat once the stream holds it. Adventure guests can board too. Missed the stop? The current will bring the boat back clockwise.
- **Leave early**. Paddle or turn to break away. A friend on shore can also right-click the nozzle with a free hand. Release the movement keys to drift with the current.
- **Bypass F**. Power the lever east of the nozzle at (9, 4, 16) for uninterrupted laps. Switch it off for the next stop. Sneak to dismount. When the park closes, sneak and right-click the empty boat to recover it.
- **Bigger boats**. This Medium Mooring Jet stops 1×2 boats. For 2×2 boats, build a separate berth on a three-block-wide lane with the centre of a Large Jet three blocks from the lane centre and room for its 3 × 3 base.

## 备料 · Supplies

蓝图加农炮需 **735 件材料、2 份火药**。用两个木桶备料。另带水桶和一艘 1×2 充气艇。表中的传动杆包含安山传动杆箱的用料。

Stock two barrels with **735 items** and load the Schematicannon with **two Gunpowder**. Bring water buckets and one 1×2 boat. The shaft count includes the encased shafts.

| 材料 | Material | 数量 · Count |
|---|---|---:|
| 云杉木板 | Spruce Planks | 208 |
| 白色泳池瓷砖 | White Pool Tiles | 163 |
| 青色泳池瓷砖 | Cyan Pool Tiles | 55 |
| 黄铜泳池栏杆 | Brass Pool Railing | 54 |
| 浪花饰边瓷砖 | Wave Border Tiles | 49 |
| 去皮云杉原木 | Stripped Spruce Log | 45 |
| 淡蓝色泳池瓷砖 | Light Blue Pool Tiles | 30 |
| 传动杆 | Shaft | 28 |
| 黄铜泳池观察窗 | Brass Pool Window | 22 |
| 黄铜泳池灯 | Brass Pool Lamp | 13 |
| 白色泳池瓷砖楼梯 | White Pool Tile Stairs | 12 |
| 黄色泳池瓷砖台阶 | Yellow Pool Tile Slab | 12 |
| 白色泳池瓷砖台阶 | White Pool Tile Slab | 9 |
| 黄铜遮阳篷支柱 | Brass Awning Post | 6 |
| 泳池三角彩旗 | Pool Pennants | 5 |
| 十字齿轮箱 | Gearbox | 4 |
| 黄铜推流器 | Brass Current Jet | 4 |
| 泳道箭头瓷砖 | Lane Arrow Tiles | 3 |
| 橙色泳池瓷砖 | Orange Pool Tiles | 3 |
| 齿轮 | Cogwheel | 2 |
| 流体储罐 | Fluid Tank | 1 |
| 大齿轮 | Large Cogwheel | 1 |
| 动力泵 | Mechanical Pump | 1 |
| 水车 | Water Wheel | 1 |
| 黄铜放艇台 | Brass Raft Dock | 1 |
| 中型泊艇喷口 | Medium Mooring Jet | 1 |
| 拉杆 | Lever | 1 |
| 云杉木活板门 | Spruce Trapdoor | 1 |
