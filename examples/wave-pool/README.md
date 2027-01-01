# 手摇造浪池 · Hand-Crank Wave Pool

[下载蓝图 · Download the schematic](wave_pool.nbt) · [分层注水图 · Filling map](../water-map.html#wave_pool) · [造浪机](../../guide/water-fixtures.zh-CN.md#在水池中造浪) · [Wave Makers](../../guide/water-fixtures.md#make-waves-in-a-pool)

给西侧青色泳道放一只弹跳沙滩球，在东侧橙色泳道登上充气船。请同伴摇动曲柄，等灯亮后按下按钮。看哪一边先漂到池中央的玻璃方块旁。

Float a Bouncing Beach Ball over the turquoise lane and board an Inflatable Boat on the orange side. Ask a friend to crank the pump and press the button when the lamp lights. See who passes the glass block first.

![造浪池甲板、进水井与动力泵示意图 · Pool deck, intake well and pump](plan.png)

## 建造与试车

把 `wave_pool.nbt` 放入游戏实例的 `schematics/` 目录，在蓝图桌上载入。选一块 **11 × 17 格**的平地，留出 **9 格**高度。图中坐标从未旋转蓝图的西北底角 (0, 0, 0) 算起，向东为 X 正方向，向南为 Z 正方向。

1. **先注满井水。** 蓝图加农炮跳过水源。从北侧中间的小台阶进入甲板下方，向井内斜对角的两格 (5, 1, 4)、(6, 1, 5) 各倒一桶水。等四格水面铺平，再启动动力泵。若关闭了水源再生，请另接持续供水的管道。
2. **铺好池面。** 从两侧楼梯登上甲板。在 X 3～7、Y 4、Z 6～14 铺一层水源。保留中央玻璃 (5, 4, 10)，其余 **44 格**都要有水源。池水与井水分开使用。
3. **摇动曲柄 A。** 站在 (4, 5, 4)，按住使用键转动手摇曲柄。齿轮带动动力泵以 32 RPM 向上抽水。黄铜信号灯 **B** 亮起时，中型造浪机已蓄满 **1,000 mB** 水，可以松手。戴上工程师护目镜即可查看剩余水量。
4. **按下石头按钮 C。** 满蓄时，浪头宽 3 格，最远推进 8 格。两岸的黄色瓷砖依次标出 2、4、6、8 格的位置。玻璃 **D** 挡住中路的浪。按键弹起、浪头过去后，再摇动曲柄补水。下方流体储罐里若有余水，造浪机会先取用这些水。

## 逐浪玩法

- **双人竞速。** 西侧球和东侧 1×2 充气船分别放在 (4, 4, 8)、(6, 4, 8) 的水面。面朝南，瞄准橙色瓷砖中心略偏东处放船，给玻璃留出余地。先让球浮稳。驾驶员松开前进和后退键，等同伴按下按钮。想自己操舵时再划桨。穿着条纹救生泳圈的泳客也能乘浪，按住潜行键可避开浪头。
- **比较两次浪。** 在池边用工程师护目镜观察储量。蓄到 500～749 mB 时按一次按钮，再蓄到满灯试一次。前者只推动中路四格，后者还能推到两旁的船和球。试着把另一只球放在玻璃南侧 (5, 4, 11)，它会留在原地。
- **检查装置。** 从下到上，X 5、Z 5 处是取水井、动力泵、流体储罐和朝南的中型造浪机。相邻的 X 4、Z 5 处从 Y 2 起是一个齿轮、两段安山传动杆箱和手摇曲柄。若按钮没有反应，检查推板正前方 (5, 4, 6) 是否为水源，以及水面上方是否留空。

## Build and prime

Copy `wave_pool.nbt` into the instance’s `schematics/` folder and load it at a Schematic Table. Allow **11 × 17 blocks** on flat ground and **9 blocks** of headroom. Coordinates start at the northwest bottom corner (0, 0, 0) before rotation. X increases eastward and Z southward.

1. **Fill the intake well.** The Schematicannon skips water. Take the central steps under the north deck. Place a bucket of water in each of the opposite corners (5, 1, 4) and (6, 1, 5). Let the other two cells become sources before turning the crank. If water source conversion is disabled, connect a separate supply.
2. **Fill the pool.** Go up either side staircase. Fill X 3–7, Y 4, Z 6–14 with a single layer of water sources, leaving the glass block at (5, 4, 10). All **44** other cells need sources. The well feeds the machine separately.
3. **Turn crank A.** Stand at (4, 5, 4) and hold Use on the Hand Crank. A cogwheel drives the upward Mechanical Pump at 32 RPM. Release the crank when Brass Signal Lamp **B** lights. The Medium Wave Maker now holds **1,000 mB**. Wear Engineer’s Goggles to see the level.
4. **Press stone button C.** A full stroke sends a wave three blocks wide up to eight blocks south. Yellow tiles on either bank mark two, four, six and eight blocks. Glass **D** stops the middle lane. Let the button pop back up and the wave pass. Turn the crank again to refill. The paddle draws any water left in the Fluid Tank first.

## Catch a wave

- **Race a friend.** Float the ball at (4, 4, 8) and a 1×2 boat at (6, 4, 8). Face south and place the boat slightly east of the orange tile’s centre to clear the glass. Wait for the ball to settle before the next stroke. Release forward and reverse to ride the wave, then paddle to regain control. Swimmers in Striped Swim Rings can ride too. Sneaking lets a wave pass.
- **Compare strokes.** Check the level with Engineer’s Goggles. Press once at 500–749 mB and try again with a full charge. The first stroke covers four blocks in the middle. A full stroke reaches the ball and boat on either side. A second ball south of the glass at (5, 4, 11) stays put.
- **Troubleshooting.** At X 5, Z 5, check the well, upward pump, Fluid Tank and south-facing Medium Wave Maker, in that order. At X 4, Z 5, the drive starts at Y 2 with a cogwheel, two Andesite Encased Shafts and the Hand Crank. Keep a water source in front of the paddle at (5, 4, 6) and leave air above the water.

## 备料 · Supplies

蓝图加农炮使用下表的建材和 **2 份火药**。另备水桶，带上弹跳沙滩球、充气船或条纹救生泳圈。

Supply the Schematicannon with the materials below and **2 gunpowder**. Bring water buckets and a ball, boat or swim ring separately.

| 建材 | Material | 数量 · Count |
|---|---|---:|
| 青色泳池瓷砖 | Cyan Pool Tiles | 98 |
| 云杉木板 | Spruce Planks | 92 |
| 去皮云杉原木 | Stripped Spruce Log | 49 |
| 白色泳池瓷砖 | White Pool Tiles | 36 |
| 淡蓝色泳池瓷砖 | Light Blue Pool Tiles | 28 |
| 白色泳池瓷砖楼梯 | White Pool Tile Stairs | 24 |
| 浪花饰边瓷砖 | Wave Border Tiles | 23 |
| 黄铜泳池栏杆 | Brass Pool Railing | 22 |
| 黄铜泳池灯 | Brass Pool Lamp | 14 |
| 黄铜遮阳篷支柱 | Brass Awning Post | 11 |
| 黄色泳池瓷砖 | Yellow Pool Tiles | 10 |
| 泳道箭头瓷砖 | Lane Arrow Tiles | 6 |
| 橙色泳池瓷砖 | Orange Pool Tiles | 6 |
| 泳池三角彩旗 | Pool Pennants | 5 |
| 传动杆 | Shaft | 2 |
| 齿轮 | Cogwheel | 1 |
| 流体储罐 | Fluid Tank | 1 |
| 手摇曲柄 | Hand Crank | 1 |
| 动力泵 | Mechanical Pump | 1 |
| 黄铜信号灯 | Brass Signal Lamp | 1 |
| 中型造浪机 | Medium Wave Maker | 1 |
| 红石比较器 | Redstone Comparator | 1 |
| 玻璃 | Glass | 1 |
| 红石块 | Redstone Block | 1 |
| 石头按钮 | Stone Button | 1 |
| **合计** | **Total** | **436** |
