# 回水跳台 · Dive Loop

[下载蓝图 · Download `dive_loop.nbt`](dive_loop.nbt) · [液压跳台指南](../../guide/water-fixtures.zh-CN.md) · [Hydraulic Diving Platform guide](../../guide/water-fixtures.md)

用一个飞溅水气球给跳台注水。每次起跳，跳台都会把这 **125 mB** 水喷进前方的回水地漏。保持泵运转，就能接着跳。

One Splash Balloon primes the platform. Each dive sends the same **125 mB** into the drain in front. Leave the pump on to dive again.

![跳水池俯视图和回水管路分层图 · Overhead view of the pool and the return circuit, layer by layer](plan.png)

## 注水和起跳

将 `dive_loop.nbt` 放入游戏实例的 `schematics/` 文件夹，在蓝图桌上载入。为蓝图留出 **5 × 12 格**，高 **3 格**。为便于远跳，建议在跳台与水池上方再留出 **5 格**净空。图中上方为北，坐标从未旋转蓝图的西北底角 (0, 0, 0) 算起。

用一台动力泵和一张黄铜板可合成三个微型黄铜泵。把黏液球放在置物台上，用上方的注液器注入 125 mB 水，即可制成一个飞溅水气球。

1. 先砌好池壁。若蓝图加农炮略过了水，铺满上下两层水源，范围为 X 1～3、Y 1～2、Z 1～6。北侧两段黄铜泳池梯都要含水。
2. 上台阶，沿箭头走到 **A**，站在紧靠池水的微型回水地漏正上方。用有建造权限的角色垂直朝下掷出一个飞溅水气球。戴上工程师护目镜可查看储水量。
3. 拉下右侧橙色瓷砖外侧的拉杆 **B**，等泵把水送进 **C** 的微型液压跳台。
4. 踏上跳台，按 **Shift** 进入，再按一次退出。按住 **W** 蓄力，松开 **W** 起跳。观察经验条位置的蓄力槽，轻按可近跳，蓄满力可远跳。落水后从北侧池梯上岸。
5. 放水时，左侧的黄铜信号灯 **D** 会亮起。试试等跳台蓄满后关泵再起跳。戴上护目镜看地漏里收回了多少水，再开泵即可继续。

回路全部装在 **(2, 2, 7)** 这一格内。顶层的地漏朝东，跳台朝北，中层的泵朝南。跳台与地漏中间的微格及上方保持畅通。若拆下管道或挡住水束，先修好回路，再补充流失的水。

## Fill and dive

Copy `dive_loop.nbt` into your instance’s `schematics/` folder. Load it at a Schematic Table. Reserve **5 × 12 blocks** with **3 blocks** of height. For longer jumps, consider leaving another **5 blocks** clear above the deck and pool. North is up. Coordinates start at the northwest bottom corner (0, 0, 0) before rotation.

Craft a Mechanical Pump with a Brass Sheet for three Micro Brass Pumps. Set a Slimeball on a Depot and use a Spout above it to add 125 mB of water. This makes one Splash Balloon.

1. Finish the walls first. If the Schematicannon skips water, fill both layers with sources at X 1–3, Y 1–2, Z 1–6. Waterlog both ladder sections at the north end.
2. Climb the steps and follow the arrow to **A**. Stand on the Micro Return Drain next to the water. With build permission, look straight down and throw one Splash Balloon. Wear Engineer’s Goggles to read the volume.
3. Pull lever **B** on the outside face of the orange tile to your right. Wait while the pump fills the Micro Hydraulic Diving Platform at **C**.
4. Step onto the platform and press **Shift** to enter. Press it again to exit. Hold **W** to charge and release **W** to jump. Watch the gauge in place of your experience bar. Tap for a short hop or fill the gauge for a longer dive. Swim to the north ladder to exit the pool.
5. The Brass Signal Lamp at **D** lights up as the water leaves the plate. Try switching the pump off after the plate fills. Dive once, check how much water the drain caught, then restart the pump.

The entire circuit fits in one block at **(2, 2, 7)**. On top, the drain faces east and the plate points north. The pump in the middle layer faces south. Keep the cell between the plate and drain clear, with space above the jet. After a broken pipe or a blocked jet, repair the circuit before replacing lost water.

## 材料 · Materials

| 材料 | Material | 数量 / Count |
|---|---|---:|
| 青色、白色、淡蓝色泳池瓷砖 | Cyan, White, Light Blue Pool Tiles | 42 / 35 / 16 |
| 黄色、橙色泳池瓷砖 | Yellow, Orange Pool Tiles | 4 / 3 |
| 白色泳池瓷砖楼梯 | White Pool Tile Stairs | 9 |
| 黄铜泳池灯、黄铜泳池梯 | Brass Pool Lamp, Brass Pool Ladder | 4 / 2 |
| 泳道箭头瓷砖、黄铜信号灯、拉杆 | Lane Arrow Tiles, Brass Signal Lamp, Lever | 1 / 1 / 1 |
| 微型铜水管 | Micro Copper Pipe | 4 |
| 微型回水地漏、微型黄铜泵、微型液压跳台 | Micro Return Drain, Micro Brass Pump, Micro Hydraulic Diving Platform | 1 / 1 / 1 |
| 飞溅水气球（初次注水） | Splash Balloon for priming | 1 |
