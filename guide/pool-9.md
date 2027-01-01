# 1.0.1-beta.pool.9

[![莲池小径 · Lily Walk](../examples/lily-walk/promenade.png)](../examples/lily-walk/README.md)

## 安装与升级

本版沿用 [pool.8 的建筑和物品](pool-8.md)，包含 21 份可单独使用的蓝图。首次游玩可以从[莲池小径](../examples/lily-walk/README.md)开始，或搭建自带两个放艇泊位的[海沫栈桥](../examples/sea-glass/README.md)。

使用 Java 21、Minecraft 1.21.1 和 NeoForge 21.1.248。[依赖和安装步骤](../README.md)与上一版相同。退出游戏或停服，备份整个世界目录，用新版 JAR 替换旧版。客户端和服务器须用同一版本。将蓝图包中的 `schematics/` 合并到游戏实例目录，保留自己的同名文件。

- **滚道补货**。末端被挡住时，加长滚道或拆开再接回，漏斗会等原来的货物离开再送入下一件。拆控制端前仍要先卸货。[拆装指南](roller-safety.md)
- **大型水幕**。独立泵持续变速时，溢流槽可以继续完成上一刻的计算。相邻水柱共用几何数据，出水前仍要检查当前障碍和区块加载情况。
- **喷泉**。单一或两种流体的喷头可以减少统计用的临时对象。流体种类更多时仍会按原顺序统计。[测试条件与开销](engineering.md)

## Installation and changes

The [pool.8 building set](pool-8.md) and all 21 blueprints are included. Try [Lily Walk](../examples/lily-walk/README.md) for a three-stop park or [Sea Glass Landing](../examples/sea-glass/README.md) for two automatic loading bays.

Use Java 21, Minecraft 1.21.1 and NeoForge 21.1.248. [Dependencies and setup](../README.md) are unchanged. Stop the game or server and back up the world directory. Replace the old jar on the server and every client. Merge the blueprint archive’s `schematics/` folder into the game instance, saving any files with matching names first.

- **Roller feeds** wait for a blocked load to clear after extending or rejoining the run. Unload a controller before taking it apart. [Roller safety](roller-safety.md)
- **Wide spillways** keep their progress when an unrelated pump changes speed. Adjacent columns can share geometry. The solver still checks current barriers and chunk availability before spending water.
- **Fountains** use fewer temporary objects for totals with one or two fluids. Larger mixtures retain their original order. [Measurements and limits](engineering.md)
