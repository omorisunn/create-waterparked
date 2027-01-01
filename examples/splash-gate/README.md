# 踏浪水门 · Splash Gate

[下载蓝图 · Download the schematic](splashgate.nbt) · [水景指南](../../guide/water-fixtures.zh-CN.md) · [Fixture guide](../../guide/water-fixtures.md)

踏上喷板，趁东侧一排信号灯亮起时穿过水幕。站稳后看准分段水环的缺口，先走进中央，再从另一端出去。这条 **15 × 8 × 17** 格的闯关泳道用两架水车驱动一台动力泵，落水经九个回水地漏回到管路。

Step onto the Surf Pad and dash under the curtain as the six lights turn green. Time your entry through the rotating gap, pause on the dry centre tile, then slip out the far side. Two Water Wheels drive a Mechanical Pump on this **15 × 8 × 17** course. Nine Return Drains collect the water for the next run.

![水环启动后的踏浪水门 · Splash Gate with the spray ring running](course.png)

![泳道、红石和管路平面图 · Course, redstone and plumbing plans](plan.png)

## 安装与注水 · Installation

把 `splashgate.nbt` 复制到游戏实例的 `schematics/` 文件夹，用蓝图桌载入。底层贴地放置。以下坐标均从未旋转蓝图的西北底角 (0, 0, 0) 算起。

Copy `splashgate.nbt` to your instance’s `schematics/` directory and load it on a Schematic Table. Place the bottom layer on flat ground. Coordinates start at the northwest bottom corner (0, 0, 0) before rotation.

| 步骤 | 中文 | English |
|---|---|---|
| 1 | 若打印时省略了水，移开水车房顶两层玻璃，在 (12, 4, 9) 和 (13, 4, 9) 各放一个水源，再装回玻璃。 | If the print skipped water, lift both layers of glass above the wheels, place one source at (12, 4, 9) and another at (13, 4, 9), then replace the glass. |
| 2 | 戴上护目镜，检查 (7, 2, 8) 的动力泵。箭头应朝东，转速为 128 RPM。两架水车经四级齿轮增速，按默认设置共提供 512 SU，刚好够这台泵使用。 | Check the Mechanical Pump at (7, 2, 8) with goggles. Its arrow should point east at 128 RPM. Four gear stages step up the speed of the wheels, which supply exactly the 512 SU this pump needs at default settings. |
| 3 | 将西侧的模拟拉杆调到 0。手持水桶右击西侧 (2, 2, 10) 的分液池。每次等约 5 秒，待水抽完再倒下一桶。共倒入 5 桶水，等三台设施蓄满再出发。 | Set the Analog Lever to 0. Right-click the west Item Drain at (2, 2, 10) with a water bucket. Wait about five seconds for the drain to empty before each refill. Add five buckets in total. Let all three fixtures fill before starting. |
| 4 | 调整 (3, 6, 10) 的模拟拉杆。空手右击提高一级，潜行右击降低一级。初次挑战建议调到 7，熟悉后再调到 11。 | Adjust the Analog Lever at (3, 6, 10). Right-click with an empty hand to increase its signal. Sneak and right-click to lower it. Try 7 first, then 11. |

## 通关 · Run the course

1. 沿北侧楼梯走到 (4, 3, 4)。喷板东侧的比较器旁接有红石块，喷板蓄满 500 mB 时，旁边的黄铜信号灯才会亮起绿色箭头。正常走上去就能借水浪向南加速。潜行可以绕过触发。
2. 喷板放水时，强度 15 的信号沿十段红石粉传到 (4, 6, 7) 的定时水幕，到达时强度为 6。此时开始倒计时，**24 游戏刻**后放出一桶水，持续 10 刻。比较器每 4 刻降低一级，东侧的灯随之依次转红。信号灯熄灭有延迟，别等到全红再走。喷板和水幕共用脚下的地漏。
3. 到 (4, 3, 8) 等待缺口。强度 11 开启六个喷口，每 12 刻顺时针轮换一次，入口每圈有 **24 刻**可通行。先走到 (4, 3, 10) 的黄铜泳池灯上，等缺口转到对面再出发。强度 15 时整圈喷水。

1. Climb the north stairs to (4, 3, 4). A redstone block at the side of the comparator keeps the Brass Signal Lamp beside the pad red until the full 500 mB is ready. Walk onto the pad for a southward boost. Sneak to bypass the trigger.
2. The pad powers ten pieces of dust. Its signal falls from 15 to 6 by the time it reaches the Timed Curtain at (4, 6, 7). After **24 game ticks** the curtain releases one bucket over 10 ticks. Its comparator drops one level every 4 ticks, turning the east lights red in sequence. The lamps take a few ticks to switch off, so go while the row is still green. The pad and curtain empty into the same drain.
3. Wait at (4, 3, 8) for the opening. At strength 11, six nozzles are open. The bank steps clockwise every 12 ticks, giving you **24 ticks** to enter each turn. Stand on the Brass Pool Lamp at (4, 3, 10) until the gap reaches the exit. At 15 the entire ring sprays.

## 水路 · Plumbing

动力泵从西侧抽水，向东供水。上方管路从 (8, 2, 8) 升到 Y 7，再从顶部供给水幕与水环。下方支路从底部供给喷板。水幕下的地漏直接接到泵的进水管，水环下的八个地漏则先排入 3 × 3 的储罐。**别向池面或地漏倒水**，给储罐注水即可。

The pump draws from the west and feeds the east side. The riser at (8, 2, 8) climbs to Y 7, then feeds the curtain and ring from above. The lower branch feeds the pad from below. The drain beneath the curtain leads straight to the pump inlet. The eight drains under the ring empty into the 3 × 3 tank. **Prime the tank** and leave the deck and grates dry.

| 模拟拉杆 · Lever | 开启的喷口 · Open nozzles | 中型水环用水量 · Medium ring | 每圈入口空档 · Entry gap per turn |
|---|---|---|---|
| 0 | 0 | 0 mB/s | 始终干燥 · Always dry |
| 7 | 4 | 320 mB/s | 48 刻 · 2.4 s |
| 11 | 6 | 480 mB/s | 24 刻 · 1.2 s |
| 15 | 8 | 640 mB/s | 无 · None |

一圈 96 刻，按每秒 20 游戏刻计算。关闭水环并等管路稳定后，踏浪喷板存水 500 mB，定时水幕与分段水环各存水 1,000 mB。储罐和水幕下的共用地漏合计应有 2,500 mB。三台设施都蓄满时，泵会等到下次用水再抽走地漏里的余水。若总量一直下降，先检查九个地漏上方是否有方块挡住水流。

A turn takes 96 ticks at 20 ticks per second. Turn off the ring and let the pump settle. The pad should hold 500 mB and the curtain and ring 1,000 mB each. The tank and the drain under the curtain should hold the remaining 2,500 mB between them. With all three fixtures full, the pump waits for the next demand before clearing the shared drain. If the total keeps falling, check for blocks intercepting the spray above the nine grates.

如果传动杆断开，设施会继续用完余水。空喷板不会再把游客推出去。接回 (11, 2, 10) 的传动杆后，动力泵会把地漏和储罐里的水重新送上来。等绿色箭头亮起再试。

If the shaft is disconnected, the fixtures can still use their stored water. An empty pad gives no push. Reconnect the Shaft at (11, 2, 10) to send the collected water back to the fixtures. Wait for the green arrow before stepping on again.

[旧版补水口改造 · Retrofit an earlier print](../../guide/fixture-fill.md)

## 用料 · Materials

**603 件建材**，另需两格水车水源和 5 桶循环水。

**603 items**, plus two water sources for the wheels and five buckets for the closed circuit.

| 数量 · Qty | 中文 | English |
|---:|---|---|
| 1 + 1 + 1 | 中型踏浪喷板、中型定时水幕、中型分段水环 | Medium Surf Pad, Medium Timed Curtain, Medium Segmented Spray Ring |
| 9 | 中型回水地漏 | Medium Return Drain |
| 1 | 分液池 | Item Drain |
| 2 + 5 + 1 | 微型流体接口、微型铜水管、微型黄铜泵 | Micro Fluid Port, Micro Copper Pipe, Micro Brass Pump |
| 9 + 25 + 1 | 流体储罐、流体管道、动力泵 | Fluid Tank, Fluid Pipe, Mechanical Pump |
| 2 + 1 + 4 + 3 | 水车、传动杆、大齿轮、齿轮 | Water Wheel, Shaft, Large Cogwheel, Cogwheel |
| 1 + 2 + 16 + 2 | 模拟拉杆、红石比较器、红石粉、红石块 | Analog Lever, Redstone Comparator, Redstone Dust, Block of Redstone |
| 7 + 7 + 5 | 黄铜泳池灯、黄铜信号灯、黄铜泳池栏杆 | Brass Pool Lamp, Brass Signal Lamp, Brass Pool Railing |
| 155 + 157 | 白色、青色泳池瓷砖 | White, Cyan Pool Tiles |
| 21 + 6 + 4 | 淡蓝色、黄色、橙色泳池瓷砖 | Light Blue, Yellow, Orange Pool Tiles |
| 23 + 4 | 白色泳池瓷砖楼梯、泳道箭头瓷砖 | White Pool Tile Stairs, Lane Arrow Tiles |
| 127 | 玻璃 | Glass |
