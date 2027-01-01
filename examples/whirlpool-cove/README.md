# 旋流湾 · Whirlpool Cove

[下载蓝图 · Download `whirlpool_cove.nbt`](whirlpool_cove.nbt) · [水池旋流器](../../guide/water-fixtures.zh-CN.md#乘着旋流漂转) · [Whirlpool Jets](../../guide/water-fixtures.md#ride-a-whirlpool)

沿橙色瓷砖绕池一周，再请同伴拉下池心的拉杆。信号灯亮起时，旋流改道，充气船会沿原路返回。试着在下一圈经过池角时划出旋流。

Follow the orange tiles around the pool. Ask a friend to pull the lever over the jet. When the signal lamp lights up, the current reverses. Try paddling out at a corner on the return lap.

![旋流湾俯视图及甲板下的水车、齿轮和动力泵 · Pool plan with the water wheels, gears and pump below deck](plan.png)

## 建造与供水

把 `whirlpool_cove.nbt` 放入游戏实例的 `schematics/` 目录，在蓝图桌上载入。选一块 **19 × 21 格**的平地，留出 **10 格**高度。用蓝图加农炮建造。图中坐标从未旋转蓝图的西北底角 (0, 0, 0) 算起，向东为 X 正方向，向南为 Z 正方向。

1. **铺满池水。** 池壁完工后，在 X 3～15、Y 5、Z 6～18 铺一层水源。正中 (9, 5, 12) 是流体储罐，其余 168 格都要有水源。将超大型水池旋流器装在储罐正上方，朝北，给它留出 3 × 3 格空间。蓝图加农炮放好主方块后，外壳会自动展开。
2. **注满取水井 B。** 从北侧中央进入甲板下方，沿台阶走到尽头。把 X 8～9、Y 2、Z 4～5 的四格补成水源。动力泵 **C** 位于 (9, 2, 6)，箭头朝南，从井中抽水。流体管道从泵后沿 X 9、Y 2 延伸到 Z 12，再向上接入流体储罐底部。
3. **启动两座水车 A。** 水车位于 (12, 2, 1) 和 (12, 2, 2)，沿南北方向共用一根轴。从两侧楼梯登上甲板，打开 (13, 5, 1) 与 (13, 5, 2) 的活板门。在正下方 Y 4 各放一格水源，再合上活板门。两道水流应从水车东侧落下。
4. **检查转速。** 戴上工程师护目镜。水车应为 8 RPM，两对大齿轮和齿轮依次将转速提高到 16 RPM 和 32 RPM。动力泵以 32 RPM 运转时，能持续供应旋流器每刻所需的 15 mB 水。若世界关闭了水源再生，需向取水井补水，或另接水管供水。

**手工搭传动装置时**，让所有齿轮的轴都沿南北方向。从水车向南，在 (12, 2, 3) 放传动杆，在 (12, 2, 4) 装大齿轮，与西侧低一格 (11, 1, 4) 的齿轮啮合。沿这根轴在 (11, 1, 5) 接传动杆，在 (11, 1, 6) 再装大齿轮。最后把齿轮装在西侧高一格的 (10, 2, 6)，紧挨动力泵。

## 开船与换向

- **看到池心连续喷水，水柱落在池面上，就可以开船。** 无需等储罐装满。站在东侧池沿，对准 **E** 附近橙色瓷砖上方的水面，手持充气船（2×2）右击放船，再空手右击登船。松开前进和后退键，让船随水流漂行。
- 俯视时，信号灯熄灭为顺时针。拉下池心信号灯下方的拉杆 **D** 会切换喷口，信号灯亮起，水流变为逆时针。若有一段水面无法带动船，检查这段水面与池心之间是否缺水、出现流动的水或被方块挡住。
- **驶离旋流。** 船头对准池角，经过该处时按住前进键。只有驾驶员能划船。穿着条纹救生泳圈的泳客也可以在橙色砖带上下水，按住潜行键即可游开。弹跳沙滩球浮稳后也会随水流绕行。

## Build and prime

Copy `whirlpool_cove.nbt` into the instance’s `schematics/` folder and load it at a Schematic Table. Allow **19 × 21 blocks** on flat ground with **10 blocks** of headroom. Print with a Schematicannon. Coordinates start at the northwest bottom corner (0, 0, 0) before rotation. X increases eastward and Z southward.

1. **Fill the pool.** Finish the walls first. Place one layer of water sources at X 3–15, Y 5, Z 6–18. Leave the Fluid Tank at (9, 5, 12) in place. All other 168 cells need source water. The Jumbo Whirlpool Jet faces north directly above the tank. Its casing unfolds automatically when printed, so keep the 3 × 3 footprint clear.
2. **Fill well B.** Take the centre steps on the north side under the deck. Fill all four cells at X 8–9, Y 2, Z 4–5 with sources. Mechanical Pump **C** at (9, 2, 6) draws from the well. Its arrow points south. Run the outlet pipe along X 9, Y 2 to Z 12, then turn up to the bottom of the tank.
3. **Start both water wheels A.** The wheels at (12, 2, 1) and (12, 2, 2) share a north–south axis. Take either side staircase to the deck. Open the trapdoors at (13, 5, 1) and (13, 5, 2). Place a source directly below each hatch at Y 4 and close both hatches. Water should fall along the east side of each wheel.
4. **Check the speed.** With Engineer’s Goggles, look for 8 RPM at the wheels. Two pairs of large and small cogwheels raise the speed to 16 and then 32 RPM. At 32 RPM the pump keeps up with the jet’s demand of 15 mB per tick. Worlds with water source conversion disabled need the well replenished or another piped supply.

**For a manual drive train**, keep every cogwheel axis north–south. South of the wheels, fit a shaft at (12, 2, 3) and a large cogwheel at (12, 2, 4). Mesh it with a small one a block west and down at (11, 1, 4). Continue along that axis with a shaft at (11, 1, 5) and another large cogwheel at (11, 1, 6). Fit the last small cogwheel a block west and up at (10, 2, 6), directly beside the pump.

## Board and reverse

- **Launch when a steady spray lands on the pool.** There is no need to wait for a full tank. Stand on the east rim and use an Inflatable Boat 2x2 on the water over the orange tiles near **E**. Right-click the boat with an empty hand to board. Release forward and back to drift along the circuit.
- Viewed from above, the current runs clockwise while the lamp is dark. Pull lever **D** beneath the central signal lamp. The opposite outlet opens, the lamp lights and the current turns counterclockwise. If the boat slows in one section, look between the boat and the centre for gaps, flowing water or blocks over the water.
- **Leave the current.** Face a corner and hold forward as you pass it. Only the driver can paddle. Swimmers wearing a Striped Swim Ring can join over the orange tiles and sneak to swim away. A Bouncing Beach Ball joins once it settles on the water.

## 用料 · Materials

蓝图加农炮用料如下。按默认堆叠上限需 31 个物品栏位，另备 3 份火药、水桶和充气船。174 格水源包括泳池 168 格、取水井 4 格、水车水槽 2 格。

At default settings, the Schematicannon needs 31 inventory slots for the items below and 3 gunpowder. Bring water buckets and a boat separately. The 174 source cells include 168 in the pool, four in the well and two above the wheels.

| 材料 | Item | 数量 · Count |
| --- | --- | ---: |
| 流体管道 | Fluid Pipe | 8 |
| 齿轮 | Cogwheel | 2 |
| 大齿轮 | Large Cogwheel | 2 |
| 传动杆 | Shaft | 2 |
| 水车 | Water Wheel | 2 |
| 流体储罐 | Fluid Tank | 1 |
| 动力泵 | Mechanical Pump | 1 |
| 青色泳池瓷砖 | Cyan Pool Tiles | 128 |
| 淡蓝色泳池瓷砖 | Light Blue Pool Tiles | 121 |
| 黄铜泳池观察窗 | Brass Pool Window | 119 |
| 白色泳池瓷砖 | White Pool Tiles | 109 |
| 黄铜泳池栏杆 | Brass Pool Railing | 82 |
| 浪花饰边瓷砖 | Wave Border Tiles | 63 |
| 橙色泳池瓷砖 | Orange Pool Tiles | 48 |
| 黄铜泳池灯 | Brass Pool Lamp | 18 |
| 白色泳池瓷砖楼梯 | White Pool Tile Stairs | 18 |
| 黄铜遮阳篷支柱 | Brass Awning Post | 15 |
| 泳池三角彩旗 | Pool Pennants | 8 |
| 黄铜信号灯 | Brass Signal Lamp | 1 |
| 超大型水池旋流器 | Jumbo Whirlpool Jet | 1 |
| 云杉木板 | Spruce Planks | 115 |
| 去皮云杉原木 | Stripped Spruce Log | 80 |
| 云杉木活板门 | Spruce Trapdoor | 2 |
| 拉杆 | Lever | 1 |
| **合计** | **Total** | **947** |
