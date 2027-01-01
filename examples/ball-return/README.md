# 回球水道 · Ball Return

[下载蓝图 · Download `ball_return.nbt`](ball_return.nbt) · [推流器指南](../../guide/current-jets.zh-CN.md) · [Current Jet guide](../../guide/current-jets.md)

只要一颗弹跳沙滩球，就能反复练习短传和高抛。落水的球会顺流漂回发球处。水车同时带动推流器和动力泵。

Practice passes and lobs with one Bouncing Beach Ball. The current brings the ball back to the spout. Two water wheels drive both the jet and the pump.

![回球水道俯视图和两条球路 · Plan, drive train and both shots](plan.png)

## 搭建与试运转

把 `ball_return.nbt` 放入游戏实例的 `schematics/` 目录，在蓝图桌上载入。选一块 **18 × 14 格**的平地，预留 **7 格**高度。图中坐标从未旋转蓝图的西北底角 (0, 0, 0) 算起。

1. 先建好池壁。若蓝图加农炮跳过了水，给 X 5～12、Y 3、Z 6～10 的泳池铺满一层水源，再补齐进水口 (4, 3, 10) 和 (4, 3, 11)。中间的箭头砖指向发球处。
2. 打开水车房 **A** 顶部 (15, 5, 1) 与 (15, 5, 2) 的两块黄铜泳池观察窗，在正下方各放一格水源，再装回观察窗。两道水流沿水车东侧落下。若水车已在转动，直接检查转速即可。
3. 戴上工程师护目镜。水车转速应为 8 RPM，动力泵 **B** 和黄铜推流器 **E** 为 16 RPM。动力泵箭头朝北，向流体储罐供水。中型水力发球器 **C** 每次用水 500 mB。待储满再发球。
4. 推流器上方的拉杆应处于关闭状态。接通红石可暂停回球，动力泵仍会补水。若球停在半路，查看格栅前的八格水源是否连续。若世界关闭了水源再生，需补充进水口的水，或另接供水管道。

## 练习

站在西侧箭头砖 (2, 2, 8) 上，手持弹跳沙滩球右击发球器。用装好水的黄铜加压水枪击中一侧压板。

- **橙色压板**打出高抛球。球击中黄色沙滩球靶 **D** 后弹回，信号灯亮起，黄铜计分器加一。
- **蓝色压板**打出短传球。球从靶下通过，适合在水中练习接球。用沙滩球拍右击可把球收回物品栏。
- 让球自行漂回青色发球点后再试一次。若球被拍出中间这一行，先捡回，再右击发球器放球。冒险模式游客可直接放球、发球和收球。

## Build and check

Copy `ball_return.nbt` into the instance’s `schematics/` folder and load it at a Schematic Table. Allow **18 × 14 blocks** on flat ground and **7 blocks** of height. Coordinates start at the northwest bottom corner (0, 0, 0) before rotation.

1. Finish the walls first. If the Schematicannon skipped water, place sources at X 5–12, Y 3, Z 6–10. Fill the intake at (4, 3, 10) and (4, 3, 11).
2. In wheelhouse **A**, lift the roof windows at (15, 5, 1) and (15, 5, 2). Add a water source directly below each window, then replace the windows. Water falls along the east side of both wheels. If the wheels already turn, check their speed.
3. With Engineer’s Goggles, check for 8 RPM at the wheels and 16 RPM at the Mechanical Pump **B** and Brass Current Jet **E**. The pump arrow points north to the Fluid Tank. Let the Medium Ball Spout **C** fill with 500 mB per shot.
4. Leave the lever above the jet off for automatic returns. Turn it on to pause the current while the pump keeps running. Check all eight sources in front of the grille if the ball stalls. Worlds with water source conversion disabled need fresh water at the intake or a separate pipe supply.

## Play

Stand on the west arrow at (2, 2, 8). Right-click the spout with one ball, then aim a loaded Brass Water Blaster at either plate.

- **Orange** lobs the ball into the Yellow Beach Target **D**. The ball rebounds, the lamp lights up and the Brass Rally Counter gains one point.
- **Blue** passes under the target. Try catching the ball in the pool by right-clicking it with a Beach Paddle.
- Let the ball drift back to the cyan tile before serving again. If a player knocks it out of the centre lane, pick it up and load it again. Adventure guests can load, serve and collect balls.

## 用料 · Materials

下表按蓝图加农炮的材料清单统计。手工搭建时，用安山机壳包住其中 14 根传动杆。另备水桶、弹跳沙滩球、黄铜加压水枪和沙滩球拍。

The bill uses Schematicannon costs. For a hand build, encase 14 of the shafts in Andesite Casings. Bring water buckets, a ball, a blaster and a paddle separately.

| 材料 | Item | 数量 · Count |
| --- | --- | ---: |
| 传动杆 | Shaft | 15 |
| 齿轮 | Cogwheel | 2 |
| 十字齿轮箱 | Gearbox | 2 |
| 水车 | Water Wheel | 2 |
| 流体储罐 | Fluid Tank | 1 |
| 大齿轮 | Large Cogwheel | 1 |
| 动力泵 | Mechanical Pump | 1 |
| 青色泳池瓷砖 | Cyan Pool Tiles | 81 |
| 黄铜泳池观察窗 | Brass Pool Window | 74 |
| 白色泳池瓷砖 | White Pool Tiles | 64 |
| 橙色泳池瓷砖 | Orange Pool Tiles | 55 |
| 黄铜泳池栏杆 | Brass Pool Railing | 22 |
| 浪花饰边瓷砖 | Wave Border Tiles | 22 |
| 黄铜泳池灯 | Brass Pool Lamp | 16 |
| 白色泳池瓷砖楼梯 | White Pool Tile Stairs | 14 |
| 青色泳池瓷砖台阶 | Cyan Pool Tile Slab | 10 |
| 淡蓝色泳池瓷砖 | Light Blue Pool Tiles | 10 |
| 白色泳池瓷砖台阶 | White Pool Tile Slab | 8 |
| 黄铜遮阳篷支柱 | Brass Awning Post | 6 |
| 泳道箭头瓷砖 | Lane Arrow Tiles | 5 |
| 泳池三角彩旗 | Pool Pennants | 2 |
| 中型水力发球器 | Medium Ball Spout | 1 |
| 黄铜推流器 | Brass Current Jet | 1 |
| 黄铜计分器 | Brass Rally Counter | 1 |
| 黄铜信号灯 | Brass Signal Lamp | 1 |
| 黄色沙滩球靶 | Yellow Beach Target | 1 |
| 黄色泳池瓷砖 | Yellow Pool Tiles | 1 |
| 去皮云杉原木 | Stripped Spruce Log | 85 |
| 云杉木板 | Spruce Planks | 69 |
| 拉杆 | Lever | 1 |
| **合计** | **Total** | **574** |
