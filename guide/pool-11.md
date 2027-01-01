# 1.0.1-beta.pool.11.2

## 低顶下的包裹运输

关闭游戏或服务器，备份存档，客户端与服务端一起换成 pool.11.2。可以从 pool.11 或 pool.11.1 直接升级。方块、物品、蓝图与配置均可沿用。

- 宽包裹按中心所在的滚筒排对中。包裹底部贴合滚筒表面，避免在低顶下被向上拉进方块。
- 水平出口会检查包裹尺寸和实际净空。空间不足时货物留在末端，清除障碍后继续送出。反向输送时也可从端头取货。
- 拆除或替换滚筒时，受阻货物优先落在拆除处，其次尝试紧邻的空位。铰接滚筒无法完整复位时，从剩余滚筒退回的包裹也贴合表面。拆除前请为包裹留出空间，避免将出口和周围完全封死。

旧版中已破损的包裹无法自动恢复地址。请捡回散落的物品，检查附近库存，重新打包寄出。

## Low ceilings and roller exits

Back up the world with the game or server stopped. Replace pool.11 or pool.11.1 with pool.11.2 on both clients and the server. Wide parcels follow their own roller row at deck height. Blocked horizontal exits hold freight until there is room or it is extracted. Removing a jammed hinged row now returns parcels at the height of the remaining rollers. Leave room around the roller before replacing it. Collect and repackage any contents that spilled in an older version.

## pool.11.1 的包裹修复也已包含在内

- 滚筒末端抛出机械动力包裹时，成功生成一个包裹后即移除滚筒上的对应货物。
- 传送带或滚筒向滑梯入口交货、滑道移除后退回包裹，也按实际生成结果结算。
- 若服务端阻止包裹生成，原货物留在运送装置或滑道记录中，等待重试。包裹地址和物品数据都会保留。

更新前已生成的重复包裹会继续存在。升级后重新开机前，请核对曾经自动抛出包裹的滚筒、滑梯和下游库存。

## Parcel transport fix

Roller exits, belt and roller feeders at slide entrances, and slide cargo returns now release the stored item only when its actual drop enters the world. A rejected spawn retains the original parcel for retry. Check existing output inventories for duplicates before restarting those machines. The update leaves existing parcels untouched.

[![水乐园图鉴，含 pool.10 和 pool.11 的 54 件新增物品与 8 件外观重制](images/pool11-models.png)](images/pool11-models.png)

## 从这里开始

请先关闭游戏或服务器，备份存档，按[安装说明](../README.md)替换模组。客户端与服务端请使用同一版本。保留 [pool.10](pool-10.md) 的方块、物品与蓝图，新增两张蓝图，合计 23 张。

## 13 件新增设施与物品

三种[水景设施](water-fixtures.zh-CN.md)均有微型、中型、大型和超大型。微型用于微型水路，其余可在世界中放置。另有一款供漂流河使用的竞速靶。

| 设施 | 玩法 |
| --- | --- |
| 定时水幕 | 在岸边接入水管，给几道水幕相同的红石脉冲。用不同的信号强度错开放水时间，让游客依次穿过 |
| 踏浪喷板 | 让箭头朝向泳池，接通底部水管。等踏板蓄满水后踩上去，借水浪冲入泳池 |
| 分段水环 | 让缺口绕场旋转。调到红石强度 11，穿过缺口，站在中央等下一次机会 |
| [黄铜漂流竞速靶](river-sprint.zh-CN.md) | 从充气船上射中岸边的靶子，漂过靶前再命中一次。试试[入湾接力](../examples/river-sprint/README.md)，让船上的伙伴接手第二枪 |

可以从[踏浪水门](../examples/splash-gate/README.md)开始试建。用两座水车和一台动力泵带动三种新设施，接入五桶循环水。踩下喷板后，沿信号灯的方向冲过水幕。到达水环时先看缺口往哪边转。

## 滑梯与码头

- 开启[滑梯内布娃娃](ragdolls.zh-CN.md)后，头、躯干、左臂、右臂、左腿和右腿都能分别碰到机械门的门框和门扇。关门时，最后一个部位离开后门才会继续合拢。支持左右对开、上下对开和光圈开合。[试乘记录](ragdoll-checks.md)
- 放艇前检查艇身占用的水道。码头卸载时暂停货物交接，重新加载后恢复工作。滑梯出口靠近池面时，充气船按实际水面高度接入浮力计算。修复了先经过深水、再滑入浅池时船突然停下的问题。
- 滑道网格复用相邻断面，敞口边缘贴合内壁。在远离世界原点的滑梯上，附件朝向更稳定。
- [从池边接船](roller-safety.md)时，将第一格滚筒紧贴水源，接入旋转力并让滚筒向岸上转。让载人艇正对滚道驶来，进入直角弯后，船身会逐渐回到新滚道中央。空艇也可以上岸回收。
- [救生椅和救生绞盘](lifeguard.zh-CN.md)改为每格 16 像素。有人值守时，椅子两侧升起绿旗。绞盘收绳时，岸边能看到绳索连向落水者。
- [本轮性能测量](pool-11-measurements.md)列出了放艇、滑道弧长、水景与救生设施的实测范围。局部计算耗时的变化不能直接换算为整服 TPS 或客户端帧率。

### 切换游戏语言

在本次测试的模组组合中，游戏内切换语言后立刻打开思索教程，偶尔会遇到字体图像已经释放的错误。移除 Waterparked 后，打开机械动力的传动杆教程也复现了同一错误。遇到这个问题时，保存语言设置，重启游戏后再打开教程。中文和英文分别全新启动时都已检查 74 组教程。

## Installation and changes

Stop the game or server, back up your world and follow the [installation notes](../README.md). Use matching builds on both sides.

[Performance notes](pool-11-measurements.md) cover the measured CPU time and allocation of individual operations.

The [timed water curtain, surf pad and spray ring](water-fixtures.md) each come in four sizes, including micro. Use the [brass river sprint target](river-sprint.md) on a raft or as a relay with another passenger. The [Inlet Run blueprint](../examples/river-sprint/README.md) includes a practice course. In [Splash Gate](../examples/splash-gate/README.md), two water wheels drive all three new fixtures on five buckets of recirculated water.

[In-slide ragdolls](ragdolls.md) now make independent contact with the frame and moving panels of all three mechanical door styles. A closing door waits for the last body part to leave. Raft launches check the actual hull footprint, and low slide exits hand rafts over to buoyancy at the pool surface. [Powered rollers](roller-safety.md) can lift a boat out of a pool and guide it around corners. Both [lifeguard station](lifeguard.md) models have new 16-pixel textures. See the [roller and raft measurements](roller-performance.md) for scope and results.
