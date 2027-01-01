# Reef Run · 珊瑚绕标池

[Download · 下载蓝图](reef_run.nbt) · [Swim hoop guide](../../guide/swim-hoops.md) · [潜泳环指南](../../guide/swim-hoops.zh-CN.md)

A **23 × 8 × 11** glass-sided pool with three underwater hoops, a turning line of floor arrows and lamps that light as you pass. Five ladders and an open surface let you stop for air anywhere along the course.

这座 **23 × 8 × 11** 格的观景泳池设有三个水下潜泳环。沿池底箭头转向，游过每个环时，底下的灯就会亮起。池内有五处池梯，整片水面保持开阔，途中可随时浮出水面换气。

| Pool and exits · 泳池与出口 | First approach · 入水视角 |
| --- | --- |
| ![The open course with five ladders](pool.png) | ![The first hoop frames the two turns ahead](course.png) |

## Placement · 放置

Copy `reef_run.nbt` into the instance’s `schematics/` folder, then load it at a Schematic Table. Place the first layer just above level ground. The four corner stairways face north and south. Coordinates start at the bottom northwest corner before rotation.

将 `reef_run.nbt` 放入游戏实例的 `schematics/` 文件夹，用蓝图桌载入。选一片平地，最底层贴地放置。四角楼梯的入口朝向南北两侧。以下坐标以未旋转蓝图的西北底角为原点。

| Feature · 位置 | X, Y, Z | Route · 路线 |
|---|---|---|
| West entry · 西侧入口 | 2, 1–4, 4 | Use the yellow landing and descend the ladder. 从黄色平台沿池梯下水。 |
| First hoop · 第一环 | 5, 1, 4 | Swim east. 向东游。 |
| Second hoop · 第二环 | 11, 1, 6 | Drift two blocks south. 向南偏移两格。 |
| Third hoop · 第三环 | 17, 1, 4 | Bend north again. 再向北回转。 |
| East exit · 东侧出口 | 20, 1–4, 4 | Climb out or reverse the course. 爬梯上岸或原路折返。 |
| Side exits · 沿途出口 | 8, 1–4, 8 / 11, 1–4, 2 / 14, 1–4, 8 | Use any of the three mid-course ladders. 中途可沿这三处池梯上岸。 |

Each listed hoop coordinate is the **foot**. Aim one block higher, at Y 2, and sprint-swim from one side to the other. Stop at the surface to breathe between runs.

表中的潜泳环坐标指向**底座**。请瞄准高一格的环心（Y 2），以疾游姿态从一侧游到另一侧。每趟结束后请浮出水面换气。

## Water and printing · 注水与打印

Finish the walls first. Fill **X 2–20, Z 2–8, Y 1–4** with water sources. The finished pool holds **532 wet cells**, including 485 ordinary sources, 20 ladder sections and 27 hoop cells. If your printer skipped water, sneak and wrench the three hoops off their lamps, fill the pool and waterlog the ladders. Face east and reinstall each hoop on its signal lamp.

请先围好池壁，再用水源填满 **X 2–20、Z 2–8、Y 1–4** 的区域。全池有 **532 格水**，包含 485 格普通水源、20 段含水池梯和 27 格含水环框。如果打印时跳过了水，请先潜行并用扳手右击回收三个潜泳环，注满池水并使池梯含水。随后面朝东，把每个环装回对应的信号灯上。

## Materials · 材料

The schematic needs **636 building items** plus water. One hoop item builds all nine cells together.

蓝图需要 **636 件建材**和水。每个潜泳环由一个物品架设，整环占九格。

| Block | 方块 | Count · 数量 |
|---|---|---:|
| Cyan Pool Tiles | 青色泳池瓷砖 | 149 |
| Brass Pool Window | 黄铜泳池观察窗 | 96 |
| White Pool Tiles | 白色泳池瓷砖 | 70 |
| Wave Border Tiles | 浪花饰边瓷砖 | 65 |
| Light Blue Pool Tiles | 淡蓝色泳池瓷砖 | 42 |
| Brass Awning Post | 黄铜遮阳篷支柱 | 40 |
| Red Pool Tiles | 红色泳池瓷砖 | 37 |
| Brass Pool Lamp | 黄铜泳池灯 | 34 |
| Brass Deck Handrail | 黄铜池畔扶手 | 28 |
| Brass Pool Ladder | 黄铜泳池梯 | 20 |
| White Pool Tile Stairs | 白色泳池瓷砖楼梯 | 20 |
| Lane Line Tiles | 泳道直线瓷砖 | 12 |
| Pool Pennants | 泳池三角彩旗 | 8 |
| Yellow Pool Tiles | 黄色泳池瓷砖 | 5 |
| Lane Arrow Tiles | 泳道箭头瓷砖 | 4 |
| Brass Signal Lamp | 黄铜信号灯 | 3 |
| Brass Swim Hoop | 黄铜潜泳环 | 3 |
