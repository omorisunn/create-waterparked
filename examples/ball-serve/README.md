# 双向发球池 · Serve & Return

[下载蓝图 · Download `ball_serve.nbt`](ball_serve.nbt) · [水力发球器指南](../../guide/water-fixtures.zh-CN.md) · [Ball Spout guide](../../guide/water-fixtures.md)

两人分站池边，用水枪轮流击中橙色压板。只用一颗弹跳沙滩球，试着连续对传四次。独自练习时，改打蓝色压板，在近岸用球拍接住反弹的球。

Take opposite ends of the pool and aim at the orange plates. Try four consecutive serves with just one ball. For solo practice, hit blue and catch the rebound with a paddle.

![俯视图与剖面图，标出水下球网、储罐和两条球路 · Plan and section showing the submerged net, tanks and both shots](plan.png)

## 放置与补水

将 `ball_serve.nbt` 放入游戏实例的 `schematics/` 文件夹，在蓝图桌上载入。在平地预留 **22 × 11 格**，高度 **7 格**。最底层贴地放置。下文的坐标从未旋转蓝图的西北底角 (0, 0, 0) 算起。

1. 建好池壁再加水。若蓝图加农炮略过了水，请在 X 5～16、Y 1、Z 3～7 铺满一层水源，包括 X 10 的五格沙滩球网。池底的青砖与橙砖标出了两处发球点。
2. 站在两端低处的箭头砖 **A** 上，手持水桶右击前方的分液池 (3, 1, 5) 和 (18, 1, 5)，各倒一桶水。约 5 秒后，两侧的微型黄铜泵就会把水送入储罐。每座中型水力发球器一次消耗 500 mB 水。两人各发两次，正好用完这两桶水。
3. 给两位游客各发一把装好水的**黄铜加压水枪**，再给一人一颗**弹跳沙滩球**。备一把**沙滩球拍**，并在物品栏中留出一个空位。冒险模式的游客可以放球、发球和收球。

## 怎样对传

1. 手持沙滩球右击发球器 **B**，主手和副手都能放球。球会浮在喷口前。若发球处被占用，等泳客离开或收走多余的球再试。
2. 用水枪击中带两道白纹的**橙色压板**。球会越过球网 **D**，在七格外的黄色瓷砖 **C** 处落水，再漂到另一端。等球在对方的喷口前浮稳，大约需要三到四秒。
3. 对岸的搭档击中自己一侧的橙色压板，把同一颗球送回来。轮流发球，看看能否让两边的**黄铜计分器 E** 都增加两分。
4. 带一道白纹的**蓝色压板**会把球传到四格外的黄砖处。球撞上水下球网后会弹回。用沙滩球拍右击它，或潜行空手右击，便能收回原来那颗球。再右击发球器即可重新放球。

黄铜信号灯在发球时亮起。每边的计分器记录这一侧的发球次数，短传也计分。到 15 分后可继续玩。有建造权限的玩家可以空手潜行右击计分器清零。

## Placement and filling

Copy `ball_serve.nbt` into your instance’s `schematics/` folder and load it at a Schematic Table. Reserve **22 × 11 blocks** on flat ground with **7 blocks** of height. Place the lowest layer just above ground. Coordinates start at the northwest bottom corner (0, 0, 0) before rotation.

1. Complete the pool walls before adding water. If the Schematicannon skips water, fill X 5–16 at Y 1 and Z 3–7 with sources. Waterlog all five Beach Nets at X 10 in this layer. The cyan and orange floor tiles mark the two serving spots.
2. From the arrow tiles **A** at either end, right-click the Item Drains at (3, 1, 5) and (18, 1, 5) with one water bucket each. The Micro Brass Pumps take about five seconds to transfer the water to the tanks. Each Medium Ball Spout uses 500 mB per serve. One bucket per side gives each player two serves.
3. Give each guest a filled **Brass Water Blaster** and one of them a **Bouncing Beach Ball**. Bring a **Beach Paddle** and keep one inventory slot free. Adventure visitors can load, serve and recover the ball.

## Playing a rally

1. Right-click the spout **B** with a ball in either hand. It floats in front of the nozzle. If the spot is occupied, wait for swimmers to move or collect any extra balls first.
2. Shoot the **orange plate** with two white bars. The lob clears the net **D** and lands on the yellow tile **C** seven blocks away. Allow three to four seconds for the ball to reach the far spout and settle.
3. Your partner shoots their own orange plate to send the same ball back. Take turns until each **Brass Rally Counter E** has gained two points.
4. The **blue plate** with one white bar makes a low pass to the yellow tile four blocks away. The ball rebounds off the submerged net. Right-click it with a Beach Paddle or sneak and right-click with an empty hand to recover it. Right-click the spout to load it again.

A Brass Signal Lamp lights on every serve. Each counter records serves from its own side, including low passes. Keep playing after the score reaches 15. A player with building permission can sneak and right-click the counter with an empty hand to reset it.

[旧版补水口改造 · Retrofit an earlier print](../../guide/fixture-fill.md)

## 材料清单 · Materials

| 材料 | Material | 数量 · Count |
|---|---|---:|
| 中型水力发球器 | Medium Ball Spout | 2 |
| 分液池 | Item Drain | 2 |
| 流体储罐 | Fluid Tank | 2 |
| 微型流体接口 | Micro Fluid Port | 4 |
| 微型铜水管 | Micro Copper Pipe | 10 |
| 微型黄铜泵 | Micro Brass Pump | 2 |
| 红石块 | Block of Redstone | 2 |
| 黄铜信号灯 | Brass Signal Lamp | 2 |
| 黄铜计分器 | Brass Rally Counter | 2 |
| 沙滩球网 | Beach Net | 9 |
| 黄铜泳池灯 | Brass Pool Lamp | 20 |
| 黄铜泳池栏杆 | Brass Pool Railing | 40 |
| 黄铜遮阳篷支柱 | Brass Awning Post | 5 |
| 泳池三角彩旗 | Pool Pennants | 5 |
| 泳道箭头瓷砖 | Lane Arrow Tiles | 2 |
| 白色泳池瓷砖楼梯 | White Pool Tile Stairs | 24 |
| 白色泳池瓷砖 | White Pool Tiles | 61 |
| 淡蓝色泳池瓷砖 | Light Blue Pool Tiles | 23 |
| 青色泳池瓷砖 | Cyan Pool Tiles | 45 |
| 黄色泳池瓷砖 | Yellow Pool Tiles | 6 |
| 橙色泳池瓷砖 | Orange Pool Tiles | 45 |
| 云杉木板 | Spruce Planks | 72 |
| 去皮云杉原木 | Stripped Spruce Log | 110 |
| **建材合计** | **Total items** | **495** |

池中有 55 格水源和 5 格含水球网。另向两个分液池各补一桶水。

The pool holds 55 water sources and five waterlogged net panels. Add a water bucket to each Item Drain separately.
