# 滚筒传送带的拆装和货物回收

升级前先退出世界或关闭服务器，备份**整个世界目录**，再换模组。联机时请让客户端和服务器使用相同版本。旧版本如果已经把空货道写进存档，新版无法推断被删掉的物品种类和数量，请从备份找回。

## 合成滚筒传送带

获得传动杆后即可解锁配方。在工作台中按下表摆放，一次合成 **6 个滚筒传送带**。

| 左 | 中 | 右 |
| --- | --- | --- |
| 铁板 | 留空 | 铁板 |
| 传动杆 | 传动杆 | 传动杆 |
| 安山合金 | 留空 | 安山合金 |

侧面接入的传送带与上方的漏斗共用上层货道。前一件货物离开进料口一格后，下一件货物才能进入。下层货道单独排队。

## 从池边接船

在池壁顶部平放一排滚筒，让第一格紧贴水源。从侧面接入**旋转力**，使滚筒向岸上转动。接船需要动力。已装配到铰链上的活动滚道不能接船。

正对滚道驶来，船头和航向各自偏离滚道方向约 14° 以内，船身中心偏离中线不超过 3/8 格。船底触水，船头越过岸沿时，滚筒最多将船抬高 7/16 格。停在岸边、侧撞或腾空越过水面的船不会被吸上岸。请为宽船的两侧和乘客的头顶留出空间。

**载人船**连同乘客驶上滚道。平放的滚筒在转弯处先将船身送回中线，再沿下一段滚道前进。**空船**进入有空位的滚道后可变回物品，保留染色和自定义名称。

## 调整平放的滚道

未装铰链的滚道即使断开外接动力也会运货。改道前先暂停供货，再取走货物，或紧贴出货端放一个实心方块挡货。

- **转向**时，用机械动力的扳手右击滚筒顶面。这一节带着货物转过 90°，和新方向上的滚筒连成一排。
- **拆中段**时，潜行并用扳手右击。及时捡起断口弹出的货物，两侧仍会各自运货。长滚道可能有多个控制端，拆掉其中一个会弹出整段货物。
- **认控制端**时，戴上工程师护目镜，潜行看向滚筒。未装铰链的多格滚道上有货时，控制端会显示金色警告，哪怕货物都在其他滚筒上。分不清控制端时请先卸货。
- **接回**时，把拆下的滚筒放回缺口。检查两侧的传送方向，再恢复供货。

![左边有货，右边空着的控制端仍会显示警告](images/controller-zh.png)

## 拆下铰链前

1. 关闭供货的漏斗、机械臂和投掷装置，检查上下两条货道。第一次升级时建议先卸货。
2. 检查传送带原来水平放置的位置。清掉临时支架，避免原有传送带在回位时与另一条同向传送带连在一起。
3. 保持整段滚道所在的区块已加载，在滚道上方留出取回掉落物的空间。如果附近有岩浆、仙人掌或其他收集装置，先隔开。

## 取回安装时消耗的传动杆

从 `1.0.1-beta.pool.7` 起，在生存模式下手动装入的传动杆可以取回。先让滚道和原控制端所在的区块保持加载，确认铰链已经装配。**手持机械动力的扳手，潜行右击滚道内的「滚筒铰链轴」**。旁边的「传动杆」只负责外接动力。背包已满时到拆卸位置附近拾取。普通挖掘、爆炸或直接删掉方块都没有这项退还保证。

相邻动力装置自带的轴、新版创造模式装配的轴，以及无法和滚道核对位置的复制品，都不会额外返还物品。旧存档把创造和生存安装都记成同一个标记，新版沿用已有记录。如果滚道未加载，或记录缺失、无法核实，请先按下方方法恢复滚道，再拆轴。

## 拆装后会发生什么

| 现场情况 | 处理方式 |
| --- | --- |
| 原位完整，传送带独立成段 | 滚筒回到原来的位置，货物随控制端恢复。原位是水源的滚筒会含水。 |
| 原位有石头、别的滚筒或其他障碍物 | 障碍物保留。能回位的滚筒正常放回，剩下的滚筒按世界掉落规则处理。到滚道沿线及上方收取两条货道的物品。 |
| 滚道接上了其他传送带，或原控制端不再安全 | 保留原有物品，回收的货物会以掉落物形式出现。 |
| 卸载了部分区块，或没有空位可安置物品 | 保留待回收的滚道和货物。重新加载整段区块，在原位置上方腾出空间，等待自动重试。 |

从 `1.0.1-beta.pool.3` 起，新装配的铰链会记录传动杆的安装位置。如果滚道卸载期间传动杆被拆掉，重新加载后会核对滚道编号、控制端和转轴位置，再尝试回位。旧装配缺少这条记录。升级后可先清空货道，在原位置畅通时拆装一次以建立记录。

掉落物仍受游戏规则、火焰、收集装置和消失时间影响。遇到回位受阻，请先检查原位置及其上方，避免在同一处反复装拆。

## 旧存档里传动杆还在，滚筒却没出现

从 `1.0.1-beta.pool.4` 起，新滚道和铆钉会在装配时记录所在范围。更早的版本如果在装配当刻保存，可能留下全零的边界记录。**先在原址等待，无需把玩家或强制加载区块安排到世界原点。** Sable 2.0.3 可以在加载旧装置时修复一部分全零边界。仅凭设备出现得较晚，不能判断存档已经损坏。

1. 关闭世界或停服，备份**整个世界目录**。用存档副本和同版本客户端、服务端检查。保持传动杆和铆钉原样，暂停供货，暂时不要重复安装。
2. 站到设备旁边，让整段装置和周围区块都进入模拟距离。大型存档或服务器繁忙时，先等区块加载完成，再观察装置。日志中可能出现 `Recovering zeroed out bounds`。
3. 若相隔较远的滚道仍未出现，请在 `logs/latest.log` 核对上述提示。两条记录的 `relations` 应互列对方的 `uuid`，且 `position` 分别靠近两处原址。确认关联后，让玩家分别留在同一维度的两处原址，使两段滚道同时处于模拟距离内。[核对编号与单人恢复方法](roller-links.md)
4. 装置出现后核对上、下两条货道的物品种类和数量，检查传动杆、角度及铆钉连接。保持设备加载数秒，正常保存并退出。重新打开世界，在设备原址再次核对。
5. 如果仍未恢复，请保留备份、原址坐标与 `logs/latest.log`。不要用新装置覆盖原址。缺失的组件或已被删除的货物需要从备份恢复。

如果你已经按旧说明临时加过强制加载，管理员应在**当时操作的维度**，只撤销自己刚才成功添加的条目。先用 `/forceload query` 核查，按原记录逐条执行 `/forceload remove X Z`，完成后再次查询。原先已有的加载设置要保留。切勿使用 `/forceload remove all`。

# Returning a hinged roller conveyor

Back up the **whole world directory** with the world closed. Use the same build on clients and server. If an older build already saved an empty deck, restore a backup to recover the missing cargo.

## Crafting roller conveyors

Pick up a Shaft to unlock the recipe. Place Iron Sheets in the two top corners, three Shafts across the middle and Andesite Alloy in the bottom corners. This makes **six Roller Conveyors**.

A side feed and a hopper above share the upper lane. Each incoming stack needs one block of space from its neighbour. The lower lane has its own queue.

## Bringing boats ashore

Lay a flat row on top of the pool wall with its first roller next to a water source. Supply **rotational force** from the side so the rollers turn inland. Lifting a boat requires power and a stationary row. An assembled hinge cannot take boats from the water.

Aim both the bow and the direction of travel within about 14° of the row. Keep the hull centre within 3/8 of a block of the centreline. The bow must cross the bank while the hull touches water. The rollers can lift it by up to 7/16 of a block. Boats that are stationary, moving sideways or airborne stay clear. Leave room on both sides for a wide boat and above each occupied seat for its rider.

A **ridden boat** carries its passengers ashore. At a corner the rollers bring the boat back to the centreline before moving it along the new row. An **empty boat** can turn back into an item once there is room on the row. It keeps its colour and custom name.

## Adjusting a flat row

A row without a hinge keeps carrying items even with its drive disconnected. Pause incoming deliveries. Unload the row or place a solid block against the output end to catch items.

- **Turn** a roller by right-clicking its top with a Create wrench. It turns 90° and joins the rollers along its new axis. Its cargo turns with it.
- **Remove a middle roller** by sneaking and right-clicking it with the wrench. Pick up the cargo ejected at the gap. Both sides can still move items. Removing a controller ejects the entire section’s cargo. Long rows can have several controllers.
- **Find the controller** by sneaking while wearing Engineer's Goggles. On a loaded section of two or more rollers without a hinge, the controller shows a gold warning even if all the cargo sits on other rollers. Unload first if you are unsure.
- **Reconnect** by placing the recovered roller in the gap. Check which way each side runs before restarting deliveries.

![The empty controller warns about the pickaxe on the next roller](images/controller-en.png)

## Before removing a hinge

1. Pause funnels, mechanical arms and other inputs. Check both lanes and unload cargo before your first upgrade.
2. Clear the original horizontal footprint. Separate it from any adjacent conveyor that could merge with it.
3. Keep the full row loaded and leave space for item drops above it. Keep hazards and collection systems away from the landing area.

A complete, independent row takes back both lanes. Water sources become waterlogged rollers. If some cells are occupied, the existing blocks stay in place. The free cells receive rollers and blocked rollers follow normal block drop rules. Look for loose cargo along the row and above it. A merge or a replacement controller can also cause cargo to drop.

If part of the row is unloaded or no drop position is available, the plot waits with its cargo. Load the entire row and clear space above it to let the return retry. Collect loose items promptly. They can despawn or be picked up by other machines.

Starting with `1.0.1-beta.pool.3`, new hinge assemblies record the world shaft installation. If the shaft disappears while the plot is unloaded, reloading checks the run ID, controller and pivot before returning the row. Older assemblies lack this record. To add it, unload the cargo, clear the original footprint and reassemble once after upgrading.

## Recovering the installation shaft

From `1.0.1-beta.pool.7`, load the assembled row and its original controller, then **sneak and right-click the Roller Hinge Shaft in the row with a Create wrench in survival**. The adjacent Shaft connects the external drive. A shaft you paid to install comes back. Pick it up near the pivot if the inventory is full. Mining, explosions and direct block removal do not guarantee this refund.

Neighbouring drives, new creative installations and unmatched copies do not grant a spare shaft. Old saves used a single ownership flag for creative and paid installations. The updated game honours that flag where it can verify the assembly. If the row is unloaded or a record is missing, recover the row before wrenching.

## A shaft remains but its roller deck is missing in an older save

Starting with `1.0.1-beta.pool.4`, new decks and wall rivets record their bounds during assembly. Older builds could save a newly assembled device with all six bounds zero. **Start at the equipment itself.** Sable 2.0.3 can recover some zeroed bounds as the site loads. There is no need to start by visiting or force-loading the world origin.

1. Close the world or stop the server. Back up the **entire world directory**. Test a copy with matching client and server builds. Pause incoming cargo. Leave the shaft, anchors and rivet in place.
2. Stand near the equipment with the entire device and adjacent chunks inside simulation distance. Let the chunks finish loading, especially on a busy server. The log may show `Recovering zeroed out bounds`.
3. If distant decks are still missing, compare the entries in `logs/latest.log`. Each `relations` list should contain the other record’s `uuid`, and each `position` should be near the corresponding equipment. For a confirmed link, have one player stay at each site in the same dimension until both decks appear. [Check shaft IDs and recover solo](roller-links.md)
4. When the assembly appears, check the items and counts on both lanes, the shaft, angle and rivet connections. Keep the site active for several seconds, save normally and exit. Reopen the world and repeat the checks at the same site.
5. If the assembly is still missing, keep the backup, coordinates and `logs/latest.log`. Leave the original site intact. Missing components and deleted cargo require a backup.

If you already added temporary forced chunks under earlier instructions, an operator should use `/forceload query` in the **original dimension**. Run `/forceload remove X Z` only for entries you personally added successfully and check the list again. Preserve the previous settings. Never use `/forceload remove all`.
