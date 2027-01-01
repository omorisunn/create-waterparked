# 双门水球场 · Water Polo Court

[下载蓝图 · Download `water_polo.nbt`](water_polo.nbt) · [分层图和用料 · Layers and materials](../water-map.html#water_polo) · [水球门](../../guide/water-fixtures.zh-CN.md#来一场水球赛) · [Water Polo Goals](../../guide/water-fixtures.md#play-water-polo)

两人各守一端。同伴把球射进你身后的球门时，转身看一眼比分，再等回球越过黄线。轮到你了！

Take opposite ends of the pool. When your partner scores behind you, glance back at the counter and wait for the return to cross the yellow line. Your turn!

![双门水球场俯视图和北门正面 · Court plan and north goal](plan.png)

## 开放球场

把 `water_polo.nbt` 放入游戏实例的 `schematics/` 目录，在蓝图桌上载入。留出 **15 × 19 格**的平地和 **7 格**高度。按默认配置，蓝图加农炮需 513 件建材和 2 份火药。另备水桶、**一颗弹跳沙滩球**和**两把黄铜加压水枪**。

下列坐标从未旋转蓝图的西北底角 (0, 0, 0) 算起，向东为 X 正方向，向南为 Z 正方向。

1. **铺满池水。** 待池壁完工，在 Y 1、X 4～10、Z 6～12 铺一层水源。补齐两座中型水球门正下方的 (7, 1, 5) 和 (7, 1, 13)，共 51 格。池面应当平静。
2. **给两座球门供水。** 站上池外的箭头砖，手持水桶右击横梁上方的分液池 **A**。每端倒一桶水，可回球四次。比较器检测到球门蓄满时，黄铜信号灯 **E** 亮起。分液池直接向下供水，无需动力泵。
3. **给水枪加水。** 手持水桶右击池边的黄铜定量冲淋器 **B**，每侧倒一桶水，可各冲淋四次。游客将水枪放在副手，站到喷头下的黄砖上，主手空手右击喷头，随即潜行约两秒。等水停后再松开潜行。冒险模式下也能这样接水。

## 开球与回球

1. 站在池心三块黄砖正中的 **C** 上，朝正下方右击抛出球。等球浮稳。两人分站水下的箭头砖 **D**，面向对方球门。
2. 南侧的玩家先攻，站在 (7, 1, 11) 上朝北射门。瞄准球心，按住右键约一秒，再松开。整颗球从正面越过门线且未擦碰门柱时，北门鸣哨，旁边的黄铜计分器得一分。
3. 北门将原球送回约五格。等球越过黄线停稳，北侧玩家站在 (7, 1, 7) 上朝南射门。每次回球后都要重新击球。试试用两桶水连续打进八球！
4. **换场。** 灯灭且不再亮起时，给该端的分液池补水。主手空手，潜行右击球即可拾回。计分器最高显示 15 分，有建造权限的玩家主手空手，潜行右击计分器即可清零。

若球总是擦柱，站到箭头砖正中，使自己、球心和球门的哨口对齐。若球自行漂向一边，先检查两处球门下的水源。

## Open the court

Place `water_polo.nbt` in the instance's `schematics/` folder and load it at a Schematic Table. Allow **15 × 19 blocks** of level ground and **7 blocks** of height. At default settings the Schematicannon uses 513 building items and 2 gunpowder. Bring a water bucket, **one Bouncing Beach Ball** and **two Brass Water Blasters**.

Coordinates start at the lower northwest corner (0, 0, 0) before rotation. X increases eastward and Z southward.

1. **Fill the pool.** Once the walls are up, fill X 4–10, Z 6–12 at Y 1 with water sources. Add a source under each Medium Water Polo Goal at (7, 1, 5) and (7, 1, 13). All 51 sources should be still.
2. **Charge both goals.** From each arrow tile on the deck, right-click the Item Drain **A** above the crossbar with one water bucket. Each bucket powers four returns. A comparator lights the Brass Signal Lamp **E** when the goal is full. The drain feeds the goal directly, so no pump is needed.
3. **Fill the blasters.** Right-click each poolside Brass Rinse Shower **B** with a water bucket for four rinses apiece. Guests can put a blaster in their off hand, stand on the yellow tile below a shower and right-click it with an empty main hand. Sneak immediately and hold for about two seconds until the spray stops. This works in Adventure mode.

## Play a rally

1. Stand on **C**, the middle of the three yellow tiles. Look straight down and right-click to throw the ball. Let it settle. Move to the two underwater arrows **D**, facing opposite goals.
2. The south player shoots north from (7, 1, 11). Aim at the centre of the ball. Hold right-click for a second, then release. When the whole ball crosses the goal line from the front without clipping a post, a whistle sounds and the Brass Rally Counter at the north end scores a point.
3. The goal returns the same ball about five blocks. Once it comes to rest across the yellow line, the north player shoots south from (7, 1, 7). Each return needs a fresh hit to score. Try to make eight consecutive goals on two buckets!
4. **Start another round.** Refill the drain at either end if its lamp stays dark. Sneak and right-click the ball with an empty main hand to pick it up. Each counter displays up to 15 points. Players with building permission can reset it by sneaking and right-clicking it with an empty main hand.

If you keep hitting a post, stand in the middle of your arrow tile and line up the ball with the whistle on the goal. If the ball drifts sideways, check the sources under both goals.
