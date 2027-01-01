# 生存施工与注水 · Survival building and filling

[打开分层注水图 · Open the offline water map](../examples/water-map.html)

## 从蓝图到开园

1. **部署蓝图。** 解压蓝图包，将顶层 `schematics/` 中选好的 `.nbt` 文件放入游戏实例的同名目录。在蓝图桌载入空白蓝图，预览并留足净空。点下表的设施名，查看场地要求和开园步骤。
2. **备料。** 在空地上使用蓝图加农炮，并将建材装入相邻的木桶。开启保护方块实体。表中一件指清单上的一个物品。每个微型部件各算一件，同格部件可以一起发射。一个潜泳环只用一件。打印安山传动杆箱只消耗传动杆。手工包覆时另备安山机壳。
3. **先建池壁，再补水。** 解压后直接在浏览器打开 `waterparked-guide/examples/water-map.html`。在本页点蓝图文件名也能查看对应地图。按默认朝向放置时，以西北底角为 (0, 0, 0)，向东为 +X，向上为 +Y，向南为 +Z。旋转或镜像过蓝图时，请按实际朝向换算。
4. **从底层往上检查。** 高度下的小点标出有水源或注水口的层。蓝点处放水源，绿斜线处保留方块并使其含水，橙色加号处按提示给设备注水。先等附近水源再生，再补剩下的空格。水源格数和水桶数量分开算。若服务器关闭了水源再生，请逐格补水，并给抽水口另接稳定水源。
5. **检查水面。** 荷灯和泳道浮标绳需要下方有水。若打印后脱落，请在水面平稳后放回。绕标池内的潜泳环可以潜行用扳手回收，补齐水源后面朝东装回信号灯。若水车没有转动，请先按搭建说明移开机房顶窗，给水车上方补水，再装回顶窗。

**逐项备料。** 展开图下的备料单，按物品栏所需格数准备木桶。对照每项下方的物品 ID 区分同名部件。勾选已备齐的种类，选择“只看缺料”后可以单独打印缺料单。勾选记录仅保留到关闭或刷新页面。

**查看和打印。** 点选格子或用方向键查看方块和坐标。Page Up 和 Page Down 切换高度，回车跳到下一处注水点。默认每层一页。开启格内坐标后，每格边长 10 mm，大图分区打印，有水的层只输出含注水点的分区。请使用 A4 横向、实际大小或 100% 缩放，关闭浏览器页眉和页脚。图例始终列出本层和整张蓝图的数量。

## From schematic to opening day

1. **Deploy the schematic.** Extract the pack. Copy a selected `.nbt` from the top-level `schematics/` folder to the same folder in your game instance. Load an Empty Schematic at a Schematic Table and preview the build. Open the attraction name below for ground level, clearance and operating instructions.
2. **Stock the Schematicannon.** Start on a clear site, protect block entities and put the materials in adjacent barrels. Each micro part costs one item, but parts sharing a block can travel in one shot. A swim hoop needs a single item. Each Andesite Encased Shaft costs one Shaft to print. Bring Andesite Casings if building by hand.
3. **Build the walls before filling.** Open `waterparked-guide/examples/water-map.html` in a browser after extraction, or follow a schematic link below. In the default orientation the bottom northwest corner is (0, 0, 0). East is +X, up is +Y and south is +Z. Adjust the coordinates if you rotated or mirrored the plan.
4. **Work from the bottom up.** A dot marks each layer with water or inlets. Add sources on blue dots, waterlog blocks on green hatching and follow the instructions at orange crosses to fill devices. Let nearby water regenerate before filling any gaps. A source count describes the finished pool. If your server disables source conversion, fill every cell and supply pump intakes separately.
5. **Check the surface.** Replace any fallen lotus lanterns or lane ropes once the water settles. At Reef Run, sneak and use a wrench to retrieve the hoops. Face east to reinstall them on the signal lamps after filling. If a wheel is still, follow the site notes to lift its roof windows, add water above the wheel and replace the windows.

**Pack the barrels.** Expand the checklist under the map. Check how many slots you need and use the item IDs to tell similarly named parts apart. Tick each material once you have enough. Choose Hide packed items to print only what is missing. Ticks are cleared when the page closes or reloads.

**Inspect and print.** Select cells with a tap or the arrow keys. Page Up and Page Down change floors. Enter jumps to the next target. By default each floor fits on one page. Enable cell labels for a 10 mm grid with large plans tiled across sheets. On water layers only tiles with targets are printed. Choose A4 landscape, actual size or 100% scale and turn off browser headers and footers. The key gives layer and whole-plan counts on every sheet.

## 备料速查 · Supply list

蓝图加农炮默认每个火药可发射 400 次。火药数按清空场地、空炮启动估算。水源列只计独立水源，含水列另计方块内的水源。两列均不含设备储水。随身装备、载具、球和耗材按各站说明另备。

Gunpowder estimates use a clear site and an empty cannon at the default 400 shots per Gunpowder. Sources and waterlogged blocks are separate counts. Add device water, gear, rafts, balls and supplies as described in the build notes.

<!-- WATER_MAP_BEGIN -->
| 设施 · Site | 分层图 · Map | X × Y × Z | 建材 · Items | 计划发射 · Shots | 火药 · Powder | 水源 · Sources | 含水 · Logged |
|---|---|---|---:|---:|---:|---:|---:|
| [回水跳台 · Dive Loop](../examples/dive-loop/README.md) | [`dive_loop`](../examples/water-map.html#dive_loop) | 5 × 3 × 12 | 125 | 119 | 1 | 34 | 2 |
| [日光露台 · Sundeck](../examples/sun-terrace/README.md) | [`sundeck`](../examples/water-map.html#sundeck) | 12 × 5 × 9 | 192 | 192 | 1 | 11 | 7 |
| [救生瞭望塔 · Lookout](../examples/lifeguard-tower/README.md) | [`lookout`](../examples/water-map.html#lookout) | 7 × 14 × 7 | 205 | 205 | 1 | 0 | 0 |
| [海风冲淋亭 · Seabreeze](../examples/rinse-bay/README.md) | [`seabreeze`](../examples/water-map.html#seabreeze) | 11 × 6 × 8 | 206 | 206 | 1 | 0 | 0 |
| [回水滑梯 · Slide Return](../examples/slide-return/README.md) | [`slide_return`](../examples/water-map.html#slide_return) | 17 × 5 × 9 | 231 | 196 | 1 | 0 | 0 |
| [跃浪跳水池 · Skipjack](../examples/plunge-pool/README.md) | [`skipjack`](../examples/water-map.html#skipjack) | 13 × 9 × 9 | 236 | 236 | 1 | 78 | 2 |
| [迎宾检票亭 · Boardwalk](../examples/park-entrance/README.md) | [`boardwalk`](../examples/water-map.html#boardwalk) | 11 × 7 × 9 | 264 | 264 | 1 | 0 | 0 |
| [更衣亭 · Pavilion](../examples/changing-rooms/README.md) | [`pavilion`](../examples/water-map.html#pavilion) | 13 × 6 × 10 | 351 | 351 | 1 | 0 | 0 |
| [踏浪浮桥 · Float Crossing](../examples/float-crossing/README.md) | [`float_crossing`](../examples/water-map.html#float_crossing) | 11 × 4 × 13 | 351 | 336 | 1 | 22 | 0 |
| [扫水踏桩池 · Sweeper Pool](../examples/sweeper-pool/README.md) | [`sweeper_pool`](../examples/water-map.html#sweeper_pool) | 13 × 6 × 17 | 354 | 333 | 1 | 38 | 0 |
| [雪沫冰屋 · Snowdrop](../examples/ice-kiosk/README.md) | [`snowdrop`](../examples/water-map.html#snowdrop) | 15 × 13 × 10 | 370 | 370 | 1 | 0 | 0 |
| [罗盘广场 · Compass Court](../examples/compass-court/README.md) | [`compass`](../examples/water-map.html#compass) | 17 × 8 × 13 | 374 | 374 | 1 | 12 | 0 |
| [日晖休憩岛 · Sunburst](../examples/parasol-island/README.md) | [`sunburst`](../examples/water-map.html#sunburst) | 21 × 8 × 11 | 375 | 375 | 1 | 30 | 0 |
| [水炮训练池 · Water Cannon Pool](../examples/cannon-pool/README.md) | [`cannon_pool`](../examples/water-map.html#cannon_pool) | 11 × 9 × 16 | 396 | 396 | 1 | 28 | 0 |
| [潜泳回升池 · Diver's Ascent](../examples/divers-ascent/README.md) | [`divers_ascent`](../examples/water-map.html#divers_ascent) | 17 × 7 × 15 | 396 | 388 | 1 | 116 | 17 |
| [手摇造浪池 · Hand-Crank Wave Pool](../examples/wave-pool/README.md) | [`wave_pool`](../examples/water-map.html#wave_pool) | 11 × 9 × 17 | 436 | 436 | 2 | 46 | 0 |
| [双向发球池 · Serve & Return](../examples/ball-serve/README.md) | [`ball_serve`](../examples/water-map.html#ball_serve) | 22 × 7 × 11 | 495 | 483 | 2 | 55 | 5 |
| [入湾接力 · Inlet Run](../examples/river-sprint/README.md) | [`inlet_run`](../examples/water-map.html#inlet_run) | 21 × 8 × 14 | 507 | 507 | 2 | 85 | 0 |
| [双门水球场 · Water Polo Court](../examples/water-polo/README.md) | [`water_polo`](../examples/water-map.html#water_polo) | 15 × 7 × 19 | 513 | 513 | 2 | 51 | 0 |
| [双人跳水池 · Twin Dive](../examples/twin-dive/README.md) | [`twin_dive`](../examples/water-map.html#twin_dive) | 14 × 9 × 15 | 524 | 512 | 2 | 72 | 4 |
| [回球水道 · Ball Return](../examples/ball-return/README.md) | [`ball_return`](../examples/water-map.html#ball_return) | 18 × 7 × 14 | 574 | 574 | 2 | 44 | 0 |
| [踏浪水门 · Splash Gate](../examples/splash-gate/README.md) | [`splashgate`](../examples/water-map.html#splashgate) | 15 × 8 × 17 | 603 | 597 | 2 | 2 | 0 |
| [水下观景廊 · Breakwater](../examples/pool-gallery/README.md) | [`breakwater`](../examples/water-map.html#breakwater) | 15 × 10 × 12 | 604 | 604 | 2 | 156 | 19 |
| [日晷温泉馆 · Meridian Baths](../examples/glasshouse/README.md) | [`meridian`](../examples/water-map.html#meridian) | 15 × 10 × 11 | 611 | 611 | 2 | 76 | 14 |
| [珊瑚绕标池 · Reef Run](../examples/swim-slalom/README.md) | [`reef_run`](../examples/water-map.html#reef_run) | 23 × 8 × 11 | 636 | 636 | 2 | 485 | 47 |
| [逐风球场 · Crosswind](../examples/beach-court/README.md) | [`crosswind`](../examples/water-map.html#crosswind) | 25 × 5 × 19 | 716 | 716 | 2 | 0 | 0 |
| [漂流河上下客站 · River Landing](../examples/river-landing/README.md) | [`river_landing`](../examples/water-map.html#river_landing) | 17 × 8 × 21 | 735 | 735 | 2 | 77 | 0 |
| [翠莲水庭 · Jade Courtyard](../examples/jade-courtyard/README.md) | [`jade`](../examples/water-map.html#jade) | 19 × 10 × 13 | 768 | 768 | 2 | 138 | 18 |
| [双泳道泳池 · Tideway](../examples/pool-deck/README.md) | [`tideway`](../examples/water-map.html#tideway) | 21 × 7 × 16 | 812 | 812 | 3 | 204 | 6 |
| [旋流湾 · Whirlpool Cove](../examples/whirlpool-cove/README.md) | [`whirlpool_cove`](../examples/water-map.html#whirlpool_cove) | 19 × 10 × 21 | 947 | 947 | 3 | 174 | 0 |
| [海沫栈桥 · Sea Glass Landing](../examples/sea-glass/README.md) | [`seaglass`](../examples/water-map.html#seaglass) | 23 × 11 × 22 | 1,237 | 1,237 | 4 | 326 | 18 |
| [牛轭湾 · Oxbow](../examples/current-loop/README.md) | [`oxbow`](../examples/water-map.html#oxbow) | 25 × 13 × 30 | 1,581 | 1,581 | 4 | 394 | 8 |
| [潮汐庭园 · Driftwater Gardens](../examples/driftwater/README.md) | [`driftwater`](../examples/water-map.html#driftwater) | 48 × 14 × 36 | 3,289 | 3,289 | 9 | 401 | 25 |
| [潮汐水岸 · Waterfront](../examples/driftwater-plus/README.md) | [`waterfront`](../examples/water-map.html#waterfront) | 60 × 14 × 36 | 3,834 | 3,834 | 10 | 412 | 32 |
| [莲池小径 · Lily Walk](../examples/lily-walk/README.md) | [`lily_walk`](../examples/water-map.html#lily_walk) | 51 × 15 × 20 | 3,893 | 3,893 | 10 | 150 | 18 |
| [长滩水乐园 · Grand Strand](../examples/grand-strand/README.md) | [`strand`](../examples/water-map.html#strand) | 95 × 14 × 36 | 4,757 | 4,757 | 12 | 412 | 32 |
<!-- WATER_MAP_END -->

## 设备首次供水 · Priming devices

| 设施 · Site | 中文 | English |
|---|---|---|
| [回水跳台 · Dive Loop](../examples/dive-loop/README.md) | 站在地漏上方，向下投一个飞溅水气球，再开泵。 | Throw a Splash Balloon straight down into the drain, then start the pump. |
| [回水滑梯 · Slide Return](../examples/slide-return/README.md) | 用水滑梯轨道连接两个锚点，开泵，给高处锚点加一桶水。旁边的小池可另行注水。 | Connect the anchors with Water Slide Track. Start the pump and give the upper anchor a bucket of water. The small wading pool is optional. |
| [踏浪浮桥 · Float Crossing](../examples/float-crossing/README.md) | 保持拉杆关闭，给三个分液池各加一桶水，再启动。 | Leave the lever off, give each of the three Item Drains a bucket, then switch on. |
| [双人跳水池 · Twin Dive](../examples/twin-dive/README.md) / [双向发球池 · Serve & Return](../examples/ball-serve/README.md) | 各有两个分液池，每处一桶。等泵把水送进储罐。 | Each plan has two Item Drains. Add one bucket to each and let the pumps transfer it. |
| [踏浪水门 · Splash Gate](../examples/splash-gate/README.md) | 补齐水车上方两个水源。模拟拉杆调到 0。分液池共加五桶，每次等抽空再加。 | Restore both wheel sources. Set the Analog Lever to 0. Add five buckets at the Item Drain, letting it empty between pours. |
| [旋流湾 · Whirlpool Cove](../examples/whirlpool-cove/README.md) | 先补齐池水和北侧取水井的四格水源，再打开活板门，给两座水车加水。 | Fill the pool and the four sources in the north intake well. Open the trapdoors to supply both water wheels. |
| [回球水道 · Ball Return](../examples/ball-return/README.md) | 给水车和进水口补水。按默认规则，进水口旁的 (4, 3, 9) 可自行补成水源。 | Fill the wheel and intake sources. With default source conversion an extra source can form next to the intake at (4, 3, 9). |
| [海风冲淋亭 · Seabreeze](../examples/rinse-bay/README.md) / [入湾接力 · Inlet Run](../examples/river-sprint/README.md) / [长滩水乐园 · Grand Strand](../examples/grand-strand/README.md) | 手持水桶右击冲淋器，每桶可冲淋四次。 | Right-click each shower with a water bucket for four rinses. |

**核对方法。** 在 Minecraft 1.21.1、机械动力 6.0.10 的测试世界中，使用普通木桶按加农炮清单供料，按默认朝向打印。用水桶的放水逻辑补齐指定水源和含水格，等待 45 游戏刻，再核对方块、朝向和水源。施工高度、地形和玩家够得到的位置仍需按现场调整。

**How the counts were checked.** On Minecraft 1.21.1 with Create 6.0.10, the test supplied a Schematicannon from ordinary barrels using its checklist and printed in the default orientation. It restored each specified source and waterlogged cell using water bucket placement logic and checked blocks, orientation and sources after 45 game ticks. Allow for local terrain, headroom and the reach needed to place buckets by hand.
