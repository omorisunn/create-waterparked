# 1.0.1-beta.pool.4

## 从 pool.3 升级

退出世界或关闭服务器，备份**整个存档目录**。移出旧的 Waterparked 模组文件，客户端与服务端都换成同一个新版本。使用 Java 21、Minecraft 1.21.1、NeoForge 21.1.248 和[列出的前置模组](../README.md#playing-the-expansion--安装)。建议先在存档副本中试装。

若旧存档出现「传动杆还在，滚道不见了」，先按[滚道恢复步骤](roller-safety.md)在设备原址等待区块完整加载。新版本会在装配时记录物理边界，已有的错误边界需要在设备重新出现后保存才能更新。已经从旧存档中删除的物品需要从备份找回。

### 第一次游玩

- 把[潮汐水岸](../examples/driftwater-plus/waterfront.nbt)放进游戏实例的 `schematics/` 文件夹，用蓝图桌载入。六座设施占 **60 × 14 × 36 格**。[放置、路线与用料](../examples/driftwater-plus/README.md)中也列出了从原有潮汐庭园扩建的方法。
- 站上出发台，副手拿黄铜秒表，主手空手右击台面。向东游到触板，在[成绩牌](race-results.zh-CN.md)上用纸打印成绩单。每条泳道独立记录前三名，支持机械动力显示链接。
- 在[露台](furniture.zh-CN.md)坐下休息，再到[更衣亭](changing-rooms.zh-CN.md)给帘子接指示灯。
- 按[瞭望塔改装说明](lifeguard.zh-CN.md)安放救生椅和绞盘。空手右击绞盘拿起救生圈，瞄准游泳者后再次右击抛出。把鼠标移到物品上，按住思索键查看操作。

### 运行与存档

- 装配滚道或铆钉后立即关服，再次启动时可以按实际位置找到装置。锁定的滚道会在等待传动杆恢复时保持姿态。
- 修正渐扩滑梯边缘的水面接触范围，以及多次分流后极小流量仍产生运动的情况。减少滑道扫掠、喷泉、翻斗和水流同步时生成的临时对象。
- 卸载单个维度时释放相关的滑梯、供水和乘坐缓存。复测方式见[工程说明](engineering.md)与[双进程存档测试](cold-restart.md)。

## Upgrading from pool.3

Close the world or stop the server. Back up the **entire world directory**, remove the old Waterparked jar and install the same build on every client and the server. Use Java 21, Minecraft 1.21.1, NeoForge 21.1.248 and the [listed dependencies](../README.md#playing-the-expansion--安装). Try a copy of the save first.

If an old world still has a drive shaft but the deck is missing, allow the site to load and follow the [recovery steps](roller-safety.md). Newly assembled decks and wall rivets record their bounds immediately. Existing misplaced bounds update once the device is active and saved again. Restore already deleted cargo from a backup.

### First visit

- Load [Waterfront](../examples/driftwater-plus/waterfront.nbt) at a Schematic Table. It fits six buildings in **60 × 14 × 36 blocks**. The [building guide](../examples/driftwater-plus/README.md) also covers expanding an existing Driftwater Gardens.
- Start with a stopwatch in your offhand and an empty main hand. Right-click the starting block under your feet, swim east and touch the pad. Print a race card with paper at the [scoreboard](race-results.md). The two lanes keep separate podiums and support Create Display Links.
- Try the [terrace furniture](furniture.md) and wire up a [curtain indicator](changing-rooms.md).
- [Fit out the tower](lifeguard.md) with a chair and rescue reel. Right-click the reel empty-handed to take the ring, aim at a swimmer and right-click again to throw. Hold the Ponder key over an item to see it in action.

### Runtime and saves

- A server can now stop in the assembly tick and load new decks and rivets at the build site. Locked decks hold their angle while waiting for the drive shaft.
- Tapered slides use the full contact envelope. Repeated flow splits can now settle to rest at very low flux. Sweep checks, fountains, tipping buckets and stream synchronization allocate fewer temporary objects.
- Unloading a single dimension releases the corresponding slide, water and ride caches. See the [engineering notes](engineering.md) and [cold restart check](cold-restart.md).
