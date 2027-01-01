# Waterfront · 潮汐水岸

![Waterfront from the entrance side · 从入口上方俯瞰潮汐水岸](day.png)

[Download Waterfront · 下载潮汐水岸蓝图](waterfront.nbt)

A **60 × 14 × 36** (X × Y × Z) park for Minecraft 1.21.1, Create and Create Waterparked. Two 15 m race lanes have separate scoreboards. From the ticket gate you can reach the changing booths, walk up to the sun terrace and return to the pool without getting wet.

这座 **60 × 14 × 36**（X × Y × Z）的乐园适用于安装了机械动力与 Create Waterparked 的 Minecraft 1.21.1。两条 15 米泳道各配一块成绩牌。从检票闸机出发，可以沿步道走到更衣亭，再登上日光露台，全程不用下水就能回到泳池边。

## Placement · 放置

1. Copy `waterfront.nbt` into your instance’s `schematics/` folder. Load it at a Schematic Table. The file includes all six buildings, their paths, the fountain and two empty scoreboards.
2. Preview it on a clear, level site. Align the bottom layer with the ground surface and the broad entrance steps toward the south (+Z). Clear the canopy, gallery tunnel and walkways before printing. The schematic stores occupied cells only.
3. In survival, finish the pool walls before filling the basins. Waterlog 12 grates, 14 ladder sections, two finish pads and four shallow loungers. Once the water settles, check the floating lane rope and replace any missing sections. Fill the fountain bowl last and place a source on the central lamp. Craft passes and stopwatches separately.

1. 将 `waterfront.nbt` 复制到游戏实例的 `schematics/` 文件夹，在蓝图桌载入。这份蓝图已包含六座设施、步道、喷泉和两块空白成绩牌。
2. 选择空旷平地预览，让最底层贴着地面，正门的宽楼梯朝南（+Z）。蓝图只保存有方块的位置，打印前请清理顶棚、观景通道和步道内的障碍物。
3. 生存建造时先围好池壁再注水。给 12 格格栅、14 段池梯、2 块触板和 4 格浅水躺椅 补水。等水面平稳后，再补齐缺失的泳道浮标绳。最后填满喷泉底池，在中央灯块上方放一格水源。通行证和秒表需要另行合成。

## Take the dry loop · 沿步道游览

Coordinates below are **X, Z** offsets from the northwest bottom corner, with positive X east and positive Z south. Keep the default orientation to follow them.

以下坐标均为相对蓝图**西北底角**的 **X、Z** 偏移，X 向东、Z 向南。保留默认朝向即可按表游览。

| Stop · 站点 | X, Z | Directions · 路线 |
| --- | --- | --- |
| [Boardwalk · 检票亭](../park-entrance/README.md) | 31, 25 | Use a pass or pull the center lever. Walk north to Z 22. · 使用通行证或拉下中央拉杆，向北走到 Z 22。 |
| East promenade · 东侧步道 | 38, 22 | Go south two blocks, east to X 46, then south one. · 向南两格，再向东到 X 46，向南一格。 |
| [Pavilion · 更衣亭](../changing-rooms/README.md) | 50, 27 and 56, 27 | Turn east. Both booths face north. Each lamp lights when its curtain is drawn. · 向东走，两间更衣室都朝北。拉上帘子时，同侧的灯会亮起。 |
| [Sundeck · 日光露台](../sun-terrace/README.md) | 50, 21 | From the red booth, follow X 50 north across the steps. · 从红帘更衣室沿 X 50 向北，跨过台阶。 |
| Main pool · 主泳池 | 43, 18 | Pass the loungers along X 48. Turn west at Z 18 and south at X 43. At Z 20 head west to the pool steps. · 沿 X 48 从躺椅旁经过，在 Z 18 向西转，到 X 43 向南转。在 Z 20 向西走到泳池阶梯。 |

The lamps show curtain position. Anyone can walk through the cloth. Check before entering a booth.

指示灯只反映帘子的开合状态。帘布可以穿过，进入更衣室前请先确认。

## Post a time · 记录成绩

Put a stopped [Brass Stopwatch](../../guide/race-results.md) in your offhand. Stand on either starting block with your main hand empty and right-click the platform. Swim straight east and touch the finish pad with the same watch. The board above that lane’s lamp records the three best personal times. Use paper on a populated board to print a Race Card.

将停止计时的[黄铜秒表](../../guide/race-results.zh-CN.md)放到副手。站在任意出发台上，主手空手右击脚下的台面，沿泳道向东游，用同一只秒表触碰终点触板。该泳道灯上的成绩牌会列出前三名选手的个人最佳成绩。手持纸张右击已有成绩的牌子即可打印成绩单。

## Extend an existing park · 扩建已有庭园

If you already built [Driftwater Gardens](../driftwater/README.md), leave it in place. Use the following **X, Y, Z** offsets from its northwest bottom corner to add just the eastern buildings and boards. Both boards face west and stand directly on the finish lamps.

如果已经搭建了[潮汐庭园](../driftwater/README.md)，保留原建筑即可。以庭园西北底角为原点，按下表中的 **X、Y、Z** 偏移添加东侧两座建筑和成绩牌。两块成绩牌都直接放在终点灯上，正面朝西。

| Addition · 新增设施 | X, Y, Z |
| --- | --- |
| [Sundeck · 日光露台](../sun-terrace/sundeck.nbt) | 47, 0, 14 |
| [Pavilion · 更衣亭](../changing-rooms/pavilion.nbt) | 47, 0, 23 |
| North scoreboard · 北泳道成绩牌 | 40, 4, 9 |
| South scoreboard · 南泳道成绩牌 | 40, 4, 13 |

## Materials · 材料

The **4,248 occupied cells** use **3,834 finished pieces** and 412 separate water sources. Each curtain fills two cells. Another 32 blocks are waterlogged, for 444 water sources in total. Equipment, race cards and temporary scaffolding are separate.

**4,248 个位置**共使用 **3,834 件成品建材**和 412 格独立水源。每幅更衣帘占两格。另有 32 格方块含水，水源合计 444 格。下表不含随身装备、成绩单和临时脚手架。

| Material | 建材 | Count · 数量 |
| --- | --- | ---: |
| Cyan Pool Tiles | 青色泳池瓷砖 | 562 |
| Wave Border Tiles | 浪花饰边瓷砖 | 375 |
| White Pool Tiles | 白色泳池瓷砖 | 356 |
| Smooth Sandstone | 平滑砂岩 | 303 |
| Jungle Leaves | 丛林树叶 | 300 |
| Light Blue Pool Tiles | 淡蓝色泳池瓷砖 | 215 |
| Stone | 石头 | 185 |
| Blue Pool Tiles | 蓝色泳池瓷砖 | 167 |
| Brass Pool Window | 黄铜泳池观察窗 | 154 |
| Brass Pool Railing | 黄铜泳池栏杆 | 136 |
| Brass Pool Lamp | 黄铜泳池灯 | 134 |
| White Pool Tile Slab | 白色泳池瓷砖台阶 | 81 |
| White Pool Tile Stairs | 白色泳池瓷砖楼梯 | 70 |
| Brass Awning Post | 黄铜遮阳篷支柱 | 67 |
| Brass Changing Partition | 黄铜更衣隔板 | 64 |
| Flowering Azalea Leaves | 盛开的杜鹃花树叶 | 58 |
| Cyan Pool Tile Stairs | 青色泳池瓷砖楼梯 | 55 |
| Stripped Jungle Log | 去皮丛林原木 | 54 |
| Stripped Spruce Log | 去皮云杉原木 | 48 |
| Cyan Pool Tile Slab | 青色泳池瓷砖台阶 | 37 |
| Lane Line Tiles | 泳道直线瓷砖 | 34 |
| Cyan Pool Awning | 青色泳池遮阳篷 | 32 |
| Orange Pool Tile Slab | 橙色泳池瓷砖台阶 | 32 |
| Red Pool Tile Slab | 红色泳池瓷砖台阶 | 30 |
| Orange Pool Tiles | 橙色泳池瓷砖 | 25 |
| Yellow Pool Awning | 黄色泳池遮阳篷 | 21 |
| Brass Pool Ladder | 黄铜泳池梯 | 19 |
| Lane Arrow Tiles | 泳道箭头瓷砖 | 19 |
| Brass Pool Sign | 黄铜泳池指示牌 | 18 |
| Floating Lane Rope | 泳道浮标绳 | 15 |
| Red Pool Awning | 红色泳池遮阳篷 | 14 |
| Red Pool Tiles | 红色泳池瓷砖 | 13 |
| Brass Walkway Grate | 黄铜步道格栅 | 12 |
| Orange Pool Tile Stairs | 橙色泳池瓷砖楼梯 | 12 |
| Pool Pennants | 泳池三角彩旗 | 12 |
| Red Pool Tile Stairs | 红色泳池瓷砖楼梯 | 10 |
| Brass Signal Lamp | 黄铜信号灯 | 9 |
| Spruce Stairs | 云杉木楼梯 | 9 |
| Slatted Pool Bench | 池畔木条长椅 | 8 |
| Lantern | 灯笼 | 7 |
| Brass Café Table | 黄铜咖啡桌 | 6 |
| Rooted Dirt | 缠根泥土 | 6 |
| Brass Towel Rail | 黄铜毛巾架 | 5 |
| Lever | 拉杆 | 5 |
| Cyan Sun Lounger | 青色条纹躺椅 | 4 |
| Lane End Tiles | 泳道终点瓷砖 | 4 |
| Red Sun Lounger | 红色条纹躺椅 | 4 |
| Yellow Pool Tiles | 黄色泳池瓷砖 | 4 |
| Brass Finish Pad | 黄铜终点触板 | 2 |
| Brass Scoreboard | 黄铜成绩牌 | 2 |
| Brass Starting Block | 黄铜出发台 | 2 |
| Brass Turnstile | 黄铜闸机 | 2 |
| Lane Corner Tiles | 泳道转角瓷砖 | 2 |
| Light Blue Pool Tile Stairs | 淡蓝色泳池瓷砖楼梯 | 2 |
| Yellow Pool Tile Slab | 黄色泳池瓷砖台阶 | 2 |
| Yellow Sun Lounger | 黄色条纹躺椅 | 2 |
| Redstone Comparator | 红石比较器 | 2 |
| Cyan Changing Curtain | 青色更衣帘 | 1 |
| Red Changing Curtain | 红色更衣帘 | 1 |
| Yellow Pool Tile Stairs | 黄色泳池瓷砖楼梯 | 1 |
| Block of Gold | 金块 | 1 |
| Note Block | 音符盒 | 1 |
| Stone Button | 石质按钮 | 1 |
