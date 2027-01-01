# Lily Walk · 莲池小径

[Download · 下载蓝图](lily_walk.nbt) · [Directory controls](../../guide/directory.md) · [导向牌操作](../../guide/directory.zh-CN.md)

![The garden, central plaza and ice counter from the southeast · 自东南方向俯瞰水庭、广场与冰屋](promenade.png)

A three-stop miniature park in one schematic. Enter at the middle stair and follow the cyan path for a swim under glass. Climb the northeastern ladder onto the yellow landing, then follow the promenade past the compass star for a snow cone. The two seats above the reflecting pool overlook the whole junction.

一张蓝图搭好一座有三站的迷你水上乐园。从中央楼梯进园，循青色步道到玻璃拱廊下游一圈。从东侧靠北的爬梯登上黄色地砖，再沿步道穿过罗盘星纹，去冰屋吃碗刨冰。景观水池旁的高台上还有两个座位，可以俯瞰整个路口。

## Placement · 放置

Copy `lily_walk.nbt` to the instance’s `schematics/` folder and load it at a Schematic Table. Clear **51 × 15 × 20** blocks. Place the bottom layer just above level ground with the three stairways facing south. The solid stone foundation supports the pools and the upper terrace. The schematic contains no entities or air markers.

把 `lily_walk.nbt` 放进游戏实例的 `schematics/` 文件夹，在蓝图桌上载入。预留 **51 × 15 × 20** 格空间。让最底层紧贴平地上方，三座入口楼梯朝南。水池和观景台下有实心石头地基。蓝图不含实体或空气标记。

Coordinates start at the unrotated northwest bottom corner. East increases X and south increases Z. The terrace adds three rows north of the layout described in Compass Court.

坐标原点是未旋转蓝图的西北底角，向东为 X 正方向，向南为 Z 正方向。和罗盘广场说明中的拼接方案相比，观景台在北侧多占三排，三座建筑整体向南移了三格。

| Stop · 站点 | Origin · 原点 X, Y, Z | South stair center · 南侧楼梯起点 |
|---|---|---|
| [Jade Courtyard · 翠莲水庭](../jade-courtyard/README.md) | 0, 0, 7 | 9, 0, 19 |
| [Compass Court · 罗盘广场](../compass-court/README.md) | 19, 2, 3 | 27, 0, 19 |
| [Snowdrop · 雪沫冰屋](../ice-kiosk/README.md) | 36, 2, 4 | 43, 0, 19 |

**Keep the promenade clear.** The three-wide path spans X=13–50, Z=8–10 at Y=2. From the pool landing at (14, 2, 10), head east toward the food pictogram. Turn north at the star to climb to the lookout at (27, 5, 1). The overhead boards face the central entrance at X=26–28, Y=6, Z=12.

**保持步道畅通。** 三格宽的东西步道位于 Y=2，范围为 X=13–50、Z=8–10。从泳池出口 (14, 2, 10) 向东走就能看到餐饮图案。在星纹处向北转，登上楼梯可到达观景台 (27, 5, 1)。中央入口的三块吊牌位于 X=26–28、Y=6、Z=12。

## Before opening · 开放前检查

Check **168 water sources** after printing. The garden pool needs two filled layers including the twelve ladder sections. Fill the reflecting pool and the six planter reservoirs. Replace any lotus lanterns that dropped before the water settled.

打印后检查 **168 格水源**。庭院泳池注满两层，十二段爬梯也要含水。别忘了给景观水池和六个花槽蓄水。若浮莲灯在注水前掉落，等水面稳定后再补放。

| Water · 水源 | X, Y, Z | Count · 格数 |
|---|---|---:|
| Garden pool incl. ladders · 庭院泳池，含爬梯 | 2–16, 1–2, 11–15 | 150 |
| Reflecting pool · 景观水池 | 20–23, 3, 4–6 | 12 |
| Planters below trellises · 花架下的花槽 | 5 / 13, 3, 7 / 19 | 4 |
| Planters below lanterns · 浮灯下的花槽 | 0 / 18, 3, 13 | 2 |

Keep all six yellow ladder landings clear at X=4, 9, 14 and Z=10, 16. Eight lamps stay lit. These are the four pool corners, the two planter lamps and the north pair in the reflecting pool. Leave the other ten in automatic mode.

六处黄色爬梯出口位于 X=4、9、14 和 Z=10、16 的交点，出口上方保持畅通。泳池四角、两个花槽上方和景观水池北侧的两盏灯共八盏设为常亮，其余十盏保持自动。

**Serve a first round.** The three shavers start empty at X=39, 43, 47 along Y=4, Z=7. At each counter, add a snowball, paper and one of sweet berries, glow berries or a melon slice. Hold the crank on the right for about eight seconds. Use the machine with an empty hand to collect your [snow cone](../../guide/snow-cones.md).

**制作第一轮刨冰。** 三台刨冰机都没有预装物品，位于 Y=4、Z=7，X 分别是 39、43、47。每台机器放入一个雪球和一张纸，再从甜浆果、发光浆果或西瓜片中选一种放入。按住右侧曲柄约八秒后，空手右击机器，取出[水果刨冰](../../guide/snow-cones.zh-CN.md)。

## Materials · 用料

**3,893 finished pieces plus water.** The schematic stores all eleven board colors. For hand painting, leave three cyan, use four green dyes, three yellow and one blue. Ingredients for food are extra.

**共需 3,893 件成品，另备水。** 蓝图保留十一块导向牌的颜色。手工上色时，三块保留默认青色，另用四个绿色染料、三个黄色染料和一个蓝色染料。刨冰食材另计。

| Block | 方块 | Count · 数量 |
|---|---|---:|
| Stone | 石头 | 1521 |
| Light Blue Pool Tiles | 淡蓝色泳池瓷砖 | 382 |
| Cyan Pool Tiles | 青色泳池瓷砖 | 342 |
| White Pool Tiles | 白色泳池瓷砖 | 314 |
| Wave Border Tiles | 浪花饰边瓷砖 | 216 |
| Blue Pool Tiles | 蓝色泳池瓷砖 | 183 |
| Flowering Azalea Leaves | 盛开的杜鹃树叶 | 162 |
| Brass Pool Lamp | 黄铜泳池灯 | 97 |
| Glazed Pool Planter | 釉陶花槽 | 91 |
| Yellow Pool Tiles | 黄色泳池瓷砖 | 55 |
| Brass Pool Railing | 黄铜泳池栏杆 | 48 |
| Brass Awning Post | 黄铜遮阳篷支柱 | 44 |
| Fern | 蕨 | 36 |
| White Pool Tile Stairs | 白色泳池瓷砖楼梯 | 36 |
| White Pool Tile Slab | 白色泳池瓷砖台阶 | 30 |
| Brass Ridge Light | 黄铜屋脊灯 | 29 |
| Brass Vine Trellis | 黄铜藤花架 | 24 |
| Smoked Brass Skylight | 遮光黄铜天窗 | 22 |
| Brass Skylight | 黄铜天窗 | 20 |
| Slatted Pool Bench | 池畔木条长椅 | 20 |
| Brass Pool Window | 黄铜泳池观察窗 | 18 |
| Floating Lotus Lantern | 浮莲灯 | 18 |
| Pink Tulip | 粉红色郁金香 | 16 |
| Cornflower | 矢车菊 | 15 |
| Brass Directory Post | 黄铜导向灯柱 | 14 |
| Stripped Spruce Log | 去皮云杉原木 | 14 |
| Brass Pool Ladder | 黄铜泳池梯 | 12 |
| Lane Arrow Tiles | 泳道箭头瓷砖 | 12 |
| Orange Tulip | 橙色郁金香 | 12 |
| Red Pool Tiles | 红色泳池瓷砖 | 12 |
| Brass Directory Board | 黄铜导向牌 | 11 |
| Yellow Pool Awning | 黄色泳池遮阳篷 | 11 |
| Pink Pool Tiles | 粉红色泳池瓷砖 | 10 |
| Red Pool Awning | 红色泳池遮阳篷 | 9 |
| Cyan Pool Awning | 青色泳池遮阳篷 | 7 |
| Brass Café Table | 黄铜咖啡桌 | 6 |
| Oxeye Daisy | 滨菊 | 6 |
| Orange Pool Tiles | 橙色泳池瓷砖 | 5 |
| Lime Pool Tiles | 黄绿色泳池瓷砖 | 4 |
| Brass Ice Shaver | 黄铜刨冰机 | 3 |
| Hand Crank | 手摇曲柄 | 3 |
| Lantern | 灯笼 | 3 |
