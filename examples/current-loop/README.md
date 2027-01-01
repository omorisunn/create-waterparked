# Oxbow · 牛轭湾

[Download · 下载蓝图](oxbow.nbt) · [Jet guide](../../guide/current-jets.md) · [推流器指南](../../guide/current-jets.zh-CN.md)

![Four rafts circling the island · 四艘艇环绕棕榈岛漂流](oxbow.png)

A **25 × 13 × 30** lazy river circles a palm island. Two water wheels power the four corners. Look through the wheel house windows to see the speed increase twice, then follow the arrows on the floor from a raft.

这条 **25 × 13 × 30** 格的漂流河环绕棕榈小岛。西北角玻璃机房里装有两架水车和两级增速齿轮。沿南侧楼梯上岸，把充气艇放在池底箭头正上方，就能顺时针绕岛漂流。

![View of the route from a raft · 在充气艇上观察池底箭头](ride.png)

## Fill and ride · 注水与试乘

Copy `oxbow.nbt` into your instance’s `schematics/` folder and use a Schematic Table. Place the first layer on flat ground. All coordinates start at the northwest bottom corner before rotation. If your printer skips water, follow these steps with the wheel house still dry.

把 `oxbow.nbt` 放进游戏实例的 `schematics/` 文件夹，用蓝图桌载入。底层贴地放置。坐标从未旋转蓝图的西北底角算起。若打印时省略了水，请先给河道注水，最后启动机房。

| Step | English | 中文 |
| --- | --- | --- |
| 1 | Fill X 5–19, Z 10–24 at Y 1 and 2. Leave the central island at X 10–14, Z 15–19 dry. | 在 X 5–19、Z 10–24 范围内填满 Y 1 和 2 两层水源，跳过 X 10–14、Z 15–19 的中央小岛。 |
| 2 | Waterlog the lower two sections of each ladder. Leave the top rung dry. | 四架池梯各有三段，下面两段含水，最上面一段保持干燥。 |
| 3 | Lift the two roof windows above (7, 4, 2) and (7, 4, 3). Place one source at each coordinate and replace the windows. | 临时移开机房顶的两块观察窗，分别在 (7, 4, 2) 和 (7, 4, 3) 放水源，再盖回观察窗。 |
| 4 | Check the four jets with goggles. Each should run at 32 RPM and reach 15 source blocks to the opposite wall. | 戴上护目镜，检查四台推流器。每台应为 32 RPM，直到对岸池壁共有 15 格连续水源。 |
| 5 | Put an empty raft over the arrow at (12, 0, 22). Board as it passes the south ladder at (12, 3, 24). | 把空艇放在 (12, 0, 22) 这块箭头瓷砖正上方的水面。可以站在南侧池梯 (12, 3, 24) 处等船经过时上船。 |

The other three ladders are at (5, 3, 17), (12, 3, 10) and (19, 3, 17). Use Sneak to dismount. The four sides have **392 open water sources** and **8 waterlogged ladder sections**. The wheel house adds two more sources and a pair of falling streams.

其余三架池梯的顶端分别在 (5, 3, 17)、(12, 3, 10) 和 (19, 3, 17)。按潜行键离船。河道共有 **392 格独立水源**和 **8 段含水池梯**，机房另有两个水源和两道下落水流。

## Drive · 动力路线

Two 8 RPM water wheels supply 512 SU with the default Create settings. Each large cogwheel drives a small cogwheel, taking the shaft to 16 and then 32 RPM. The first gearbox at (4, 2, 9) feeds two branches along the pool walls. Four jets draw 256 SU together with the default Waterparked settings.

两架水车以 8 RPM 运转，按默认设置合计提供 512 SU。两级大齿轮带小齿轮依次增速至 16 和 32 RPM。(4, 2, 9) 的十字齿轮箱把动力分到两侧池壁。四台推流器在默认配置下共消耗 256 SU。

| Jet · 推流器 | X, Y, Z | Aim · 朝向 | Turn · 转弯处 X, Z |
| --- | --- | --- | --- |
| West · 西 | 4, 2, 12 | East · 东 | 17, 12 |
| North · 北 | 17, 2, 9 | South · 南 | 17, 22 |
| East · 东 | 20, 2, 22 | West · 西 | 7, 22 |
| South · 南 | 7, 2, 25 | North · 北 | 7, 12 |

![A running jet at the waterline, next to a pool window · 观察窗上方，格栅前的气泡标出推流方向](jet.png)

## Materials · 用料

**1,581 items** plus water. The Schematicannon charges a plain Shaft for each of the 44 Andesite Encased Shafts and one more for the exposed shaft. For a hand build, bring Andesite Casings to cover the 44 shafts. The eight lounger sections make four paired seats.

共需 **1,581 件建材**和水。蓝图加农炮打印 44 格安山传动杆箱时，各消耗一根普通传动杆，加上机房里外露的一根，共 45 根。手工搭建时，请另带安山机壳包住那 44 根传动杆。八段条纹躺椅拼成四张双段躺椅。

| Item | 物品 | Count · 数量 |
| --- | --- | ---: |
| White Pool Tiles | 白色泳池瓷砖 | 389 |
| Cyan Pool Tiles | 青色泳池瓷砖 | 320 |
| Light Blue Pool Tiles | 淡蓝色泳池瓷砖 | 211 |
| Brass Pool Window | 黄铜泳池观察窗 | 146 |
| Wave Border Tiles | 浪花饰边瓷砖 | 99 |
| Brass Pool Railing | 黄铜泳池栏杆 | 68 |
| Brass Pool Lamp | 黄铜泳池灯 | 56 |
| Jungle Leaves | 丛林树叶 | 50 |
| Shaft | 传动杆 | 45 |
| Brass Awning Post | 黄铜遮阳篷支柱 | 41 |
| White Pool Tile Stairs | 白色泳池瓷砖楼梯 | 20 |
| Cyan Pool Tile Slab | 青色泳池瓷砖台阶 | 18 |
| White Pool Tile Slab | 白色泳池瓷砖台阶 | 16 |
| Slatted Pool Bench | 池畔木条长椅 | 15 |
| Lane Arrow Tiles | 泳道箭头瓷砖 | 12 |
| Yellow Pool Tiles | 黄色泳池瓷砖 | 12 |
| Brass Pool Ladder | 黄铜泳池梯 | 12 |
| Jungle Log | 丛林原木 | 9 |
| Cyan Pool Awning | 青色泳池遮阳篷 | 7 |
| Pool Pennants | 泳池三角彩旗 | 5 |
| Red Pool Tiles | 红色泳池瓷砖 | 4 |
| Red Sun Lounger | 红色条纹躺椅 | 4 |
| Yellow Sun Lounger | 黄色条纹躺椅 | 4 |
| Flowering Azalea Leaves | 盛开的杜鹃树叶 | 4 |
| Brass Current Jet | 黄铜推流器 | 4 |
| Gearbox | 十字齿轮箱 | 3 |
| Water Wheel | 水车 | 2 |
| Large Cogwheel | 大齿轮 | 2 |
| Cogwheel | 齿轮 | 2 |
| Brass Café Table | 黄铜咖啡桌 | 1 |
