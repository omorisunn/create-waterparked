# 1.0.1-beta.pool.12

[水乐园图鉴 · Model gallery](images/pool12-models.png) · [分层注水图 · Water map](../examples/water-map.html) · [施工清单 · Building checklist](survival-schematics.md)

## 从池边出发

从 pool.11.2 升级时，先关闭游戏或服务器并备份存档。客户端与服务端一起更换 Waterparked。旧的滚筒货物、滑梯和设施可继续使用。

本版新增 5 组、共 20 种规格。每组都有微型、中型、大型和超大型。微型池边设施可以组合在同一格内。滑梯补水喷头的四种规格都装在滑梯上。

| 设施 | 玩法 | 先试试 |
| --- | --- | --- |
| 液压跳台 | 在台面上借力跃入水池 | [双人跳水池](../examples/twin-dive/README.md) |
| 升降浮台 | 踩准台面升起的时机，跳向下一块 | [踏浪浮桥](../examples/float-crossing/README.md) |
| 水力发球器 | 用水柱把沙滩球送到对岸 | [双向发球池](../examples/ball-serve/README.md) |
| 水池旋流器 | 乘艇沿水流绕圈，用红石反转水流 | [旋流湾](../examples/whirlpool-cove/README.md) |
| 滑梯补水喷头 | 滑行时为手中的黄铜加压水枪补水，或切换到冲淋模式灭火 | [安装和供水](slide-refill.zh-CN.md) |

在物品栏中指向对应物品，按住思索键查看演示。[水景设施手册](water-fixtures.zh-CN.md)列出进水面和每次用水量。图鉴收录自 pool.9 以来的 74 个新增模型和 8 个重制模型。

本次新增 8 张蓝图。除上表 4 张外，还有[回水跳台](../examples/dive-loop/README.md)、[回水滑梯](../examples/slide-return/README.md)、[回球水道](../examples/ball-return/README.md)和[踏浪水门](../examples/splash-gate/README.md)。解压蓝图包后，打开 `waterparked-guide/examples/water-map.html`，可逐层查看全部 30 张蓝图的水源、含水方块和注水口。将相应的 NBT 文件从顶层 `schematics/` 复制到游戏实例的同名文件夹。

## 滑梯内布娃娃

[启用滑梯内布娃娃](ragdolls.zh-CN.md)后，头、躯干、两臂和两腿各自检测管壁、槽沿、端面和机械门。节日附件十字钢刀也按实际角度和转速扫过每个部位。内弯接缝挤住手脚时，解算器会检查相邻两面，限制分离关节的修正幅度。躯干离开后，手脚仍可碰到出口。[复测记录](ragdoll-checks.md)列出了重叠深度、关节间距和试滑条件。

## 滚筒传送带

空载控制器按需建立货物栏。旧存档中的待处理货物和编号仍按原有格式读取。充气艇按船底与各段的接触区域输送，铰接滚筒可以复用相同姿态的碰撞形状。另调整了低顶和边界处的净空检查。

| 局部操作 | 修改前 | 修改后 |
| --- | ---: | ---: |
| 1×2 充气艇接触 3 格滚筒 | 329 ns | 158.5 ns |
| 2×2 充气艇接触 9 格滚筒 | 901.5 ns | 335 ns |
| 查询一次铰接滚筒碰撞形状 | 88,589 ns | 116.5 ns |
| 写入空载更新标签 | 540 ns | 389 ns |
| 写入空载存档 | 1,081 ns | 707 ns |
| 首次同步读取空载控制器 | 2,042 ns | 913 ns |
| 构造并读取旧版空载存档 | 1,360 ns | 1,422 ns |

表中为各自对照实验的 CPU 耗时。旧存档首次读取在这组数据中慢了 62 ns，分配量从 1,728 B 降到 1,144 B。各行测量的操作范围不同，不能相加或换算成整服 TPS 或客户端 FPS。见[测试方法与原始读数](roller-performance.md)。

## Playing the update

Back up your world before upgrading and update both client and server. Existing roller inventories, slides and fixtures carry over from pool.11.2.

- Try the [diving platforms, hydraulic floats, ball spouts and whirlpool jets](water-fixtures.md). Each comes in four sizes. The four [slide refill nozzles](slide-refill.md) top up a rider's water blaster or rinse the occupants of a raft.
- The schematic pack includes eight new layouts. Extract the archive, open the [offline water map](../examples/water-map.html) and choose one of the 30 layouts. Check each layer for sources, waterlogged blocks and manual fills. Copy the chosen NBT from the top-level `schematics/` into the instance's matching folder.
- [In-slide ragdolls](ragdolls.md) are optional and disabled by default. Each of the six rigid bodies checks its own swept path against the walls, rim, ends, doors and seasonal cross blades. Keep the entrance clear for the initial pose. A high-speed impact can briefly stretch a joint.
- Empty roller controllers allocate inventories on demand. Existing cargo and pending transfers retain their original format. The [CPU and allocation measurements](roller-performance.md) cover individual operations, including the slower first read of an old empty save.
