# 回水滑梯 · Slide Return

[下载蓝图 · Download the schematic](slide_return.nbt) · [水景指南](../../guide/water-fixtures.zh-CN.md) · [Fixture guide](../../guide/water-fixtures.md)

沿南侧楼梯走到起点，给高处的锚点倒入一桶水。水滑过五格长的斜坡，落到一排地漏上，再由微型黄铜泵送回起点。关掉泵，戴上工程师护目镜，就能看到接住落水的那一格渐渐蓄满。

Climb the south stairs and pour a bucket of water into the upper anchor. The water runs down a five-block slope, falls onto a row of grates and returns to the start through a Micro Brass Pump. Switch off the pump and put on Engineer’s Goggles to see which drain is filling up.

![接水点与底层微型管路 · Landing point and bottom-layer plumbing](plan.png)

## 打印和连接 · Print and connect

将 `slide_return.nbt` 放入游戏实例的 `schematics/` 文件夹。把空白蓝图放入蓝图桌，选择这份文件。在空地上预留 **17 × 5 × 9** 格，底层与地面齐平。手持蓝图，按预览部署。把建材装进蓝图加农炮旁的木桶，向加农炮放入部署好的蓝图和一份火药，开启**保护方块实体**，开始打印。坐标从未旋转蓝图的西北底角 (0, 0, 0) 算起。

Copy `slide_return.nbt` to your instance’s `schematics/` folder. Place an Empty Schematic on a Schematic Table and select the file. Allow **17 × 5 × 9 blocks** of empty space with the base layer at ground level. Use the in-hand preview to deploy the schematic. Put the materials in a barrel beside the Schematicannon. Load the deployed schematic and one Gunpowder into the cannon, enable block entity protection and start printing. Coordinates start at the northwest bottom corner before rotation or mirroring.

| 位置 · Point | 操作 | Action |
|---|---|---|
| A (3, 3, 3) | 主手拿着水滑梯轨道，右击高处的水滑梯锚点。 | Hold the Water Slide Track in your main hand and right-click the upper Water Slide Anchor. |
| B (8, 2, 3) | 右击低处的锚点，连接滑梯。保留默认半径和末端长度。 | Right-click the lower anchor to connect the slide. Keep the default radius and end extension. |
| C (7, 1, 1) | 拉下橙色瓷砖上的拉杆。回到 A，手持水桶右击锚点，注入 1,000 mB 水。 | Switch on the lever on the orange tile. Return to A and right-click with a Water Bucket to add 1,000 mB. |
| D (11, 1, 3) | 在滑梯末端看落点。默认设置下，水流应落在最东侧方块底层正中的微型回水地漏上。 | Follow the stream to the grates. With default settings, it lands on the centre drain in the bottom layer of the easternmost block in the row. |

**打印后要用水滑梯轨道连接 A 和 B，再向 A 注水。** 蓝图会放好锚点和微型管路。东侧的 3 × 3 浅池可以另行注水，池水与滑梯水路相互独立。

**The schematic places the anchors and micro plumbing. Connect A and B by hand after printing, then prime A.** The 3 × 3 wading pool on the east side can be filled separately. It has its own basin and supplies no water to the slide.

## 滑一趟 · Take a ride

从南侧楼梯走上平台，在泳道箭头瓷砖上对准锚点 A 上方的滑梯入口。脱下潜水靴，松开潜行键，沿箭头疾跑，向前跳入滑道。出口下方是地漏，浅池还在前面。等上一位游客离开出口再出发。

Take the south stairs to the lane arrow. Line up with the mouth above A, take off your Diving Boots and release Sneak. Sprint and jump forward along the arrow. The grates are below the exit and the wading pool is farther ahead. Let the previous rider clear the exit before setting off.

## 观察回水 · Follow the return

* 九个地漏的出口都朝北，接到同一排微型铜水管。落水只进入正下方的地漏。让滑梯连续运行片刻，关闭 C 大约 4 秒。按默认流量 50 mB/s 计算，这段时间会流下约 200 mB 水。再拉动 C，观察地漏里的水被抽走。
* 管路充水时，锚点中的水量会下降。检查总水量时，要把管道、水泵、接口和地漏中的水也算上。每个地漏能接住 500 mB 水，记得在蓄满前开泵。落到地漏外或溢出的水会流失。若改过坡度、半径或末端长度，可在新的落点补上地漏，再接回进水管。
* 检查 (7, 1, 2) 的微型黄铜泵，箭头应朝西。水管在 (2, 1, 2) 转向上方。位于 (2, 3, 3) 东侧正中的微型流体接口应朝向 A，保持**输出**模式。需要切换时，空手右击接口。

* All nine drains face north into one row of Micro Copper Pipes. Only the drain under the stream collects water. Once the loop is running, turn C off for about four seconds. At the default 50 mB/s, about 200 mB falls during that time. Turn C back on to watch the pump empty the drain.
* The anchor level drops as the line fills. Include the water in the pipes, pump, port and drains when checking the total. Each drain holds 500 mB. Restart the pump before it fills up. Any missed or overflowing water is lost. If you change the slope, radius or extension, add a drain under the new landing point and connect it to the suction line.
* Check the west-facing Micro Brass Pump at (7, 1, 2). The pipe turns upwards at (2, 1, 2). The Micro Fluid Port in the centre of the east face at (2, 3, 3) should point at A in **output** mode. Right-click it with an empty hand to change modes.

### 加装滑梯铃 · Add a Slide Bell

连接滑梯后，可手持滑梯铃指向滑道，按安装预览选定位置。双手留空，右击底座可试听和切换铃声。游客经过时，滑梯铃会响起并发出红石脉冲。滑梯铃需另备。

Once the anchors are connected, aim a Slide Bell at the slide and use the mounting preview to choose a spot. With both hands empty, right-click the base to audition each sound. Passing riders trigger the bell and a redstone pulse. Supply the bell separately.

## 用料 · Materials

**打印共需 231 件建材。** 另备一份火药、水滑梯轨道和一桶水。微型部件按实际数量计入清单。打印时只保留部件的安装位置、朝向和设置，管内存水、流体样品、运行状态和微型创造水泵都不会带到新场地。

**The print takes 231 items.** Also bring one Gunpowder, a Water Slide Track and one Water Bucket. Each micro part counts towards the bill. The printed grid retains part positions, directions and settings. Stored water, fluid samples, running state and Micro Creative Pumps stay behind.

| 数量 · Qty | 中文 | English |
|---:|---|---|
| 2 | 水滑梯锚点 | Water Slide Anchor |
| 38 | 微型铜水管 | Micro Copper Pipe |
| 9 | 微型回水地漏 | Micro Return Drain |
| 1 + 1 | 微型黄铜泵、微型流体接口 | Micro Brass Pump, Micro Fluid Port |
| 1 | 拉杆 | Lever |
| 85 + 35 + 25 | 白色、青色、淡蓝色泳池瓷砖 | White, Cyan, Light Blue Pool Tiles |
| 10 + 1 + 1 | 黄色泳池瓷砖、橙色泳池瓷砖、泳道箭头瓷砖 | Yellow Pool Tiles, Orange Pool Tiles, Lane Arrow Tiles |
| 8 | 白色泳池瓷砖楼梯 | White Pool Tile Stairs |
| 8 + 6 | 黄铜泳池灯、黄铜泳池栏杆 | Brass Pool Lamp, Brass Pool Railing |
