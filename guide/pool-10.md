# 1.0.1-beta.pool.10

[![41 件新增内容与 6 件重制模型](images/pool10-models.png)](images/pool10-models.png)

## 升级与试滑

保留 [pool.9](pool-9.md) 的 21 份蓝图。请先退出游戏或关闭服务器，备份存档，再按[安装说明](../README.md)替换模组。客户端和服务端请使用同一版本。

安装可选的布娃娃模组后，在服务端配置中打开 **滑梯内启用布娃娃（Beta）**，从滑梯抓杆出发。头、躯干、双臂和双腿各自接触滑道，手脚可以在躯干离开后擦过出口。[启用方法与试滑步骤](ragdolls.zh-CN.md)

## 新增 41 件可用设施与物品

| 设施 | 数量 | 可以试试 |
| --- | ---: | --- |
| [水景设施](water-fixtures.zh-CN.md) | 28 | 用跃泉喷嘴给换向喷嘴供水。把摇摆水槽叠成两级瀑布，或让三道水拱依次感应经过的船。另有间歇泉、四向轮喷器和泼水箱。每种均有微型、中型、大型、超大型 |
| [滑梯附件](slide-instruments.zh-CN.md) | 6 | 在入口装验艇器、间隔计时器和滑梯铃。用分频器计次，在弯前用测速仪和缓速器控制滑速 |
| [射水设施](splash-gallery.zh-CN.md) | 3 | 用水枪瞄准黄铜射水靶。另设两台黄铜赛鸭机，各叠五盏黄铜水位灯，比谁先拿到 15 分 |
| [排队设施](queue.zh-CN.md) | 4 | 用红、青、黄三色排队栏柱分道，再接黄铜摆闸。红石可临时开放通道 |

其中 34 件可放置或安装，7 件用于微型水路。随大型设施自动生成的支架没有单独的物品，未计入上表。

## 现有设施

- 滚筒传送带在拆分、拼接与同刻交接时保留货物的实际进度。出口堵塞时，同一步内的货物共用出口检查结果。[性能与验证](roller-performance.md)
- [放艇台](raft-docks.zh-CN.md)能从上方看出艇型和供电状态。重制了放艇台、跳板、池畔扶手、推流器、定量冲淋器和滚筒传送带的外观。

## Installation and changes

Keep your [pool.9](pool-9.md) world and all 21 blueprints. Stop the game or server, back up your world and follow the [installation notes](../README.md). Match the build on both sides.

This release adds 41 usable items. Seven [water fixtures](water-fixtures.md) come in four sizes, including micro. Add six [slide instruments](slide-instruments.md), three [splash gallery fixtures](splash-gallery.md) and four [queue controls](queue.md). Automatically placed frame blocks have no item of their own.

With both optional ragdoll mods installed, enable **In-Slide Ragdolls (Beta)** to test independent head, torso, arm and leg contacts. See the [riding guide](ragdolls.md) for setup and limits.

Roller transfers retain progress across cuts and joins. Blocked outlets reuse checks within a movement step. See [roller measurements](roller-performance.md). The redesigned [raft dock](raft-docks.md) shows both raft size and launch power from above. The springboard, handrail, current jet, rinse shower and rollers also have revised models.
