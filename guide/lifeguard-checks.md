# 救生站联机验证 · Lifeguard station checks

[值守指南](lifeguard.zh-CN.md) · [Taking a shift](lifeguard.md)

在项目根目录使用 Java 21 运行下列命令。先检查模型、贴图和动画轨迹，再启动 NeoForge 专用 GameTest 服务器。救生站测试在 `river_rescue` 批次中。

Run these checks from the project root with Java 21. The first command checks models, sprites and trajectories. The second runs a NeoForge GameTest server. Look for the `river_rescue` batch.

```sh
./gradlew lifeguardTest test --tests '*ReelButtonTest' --tests '*ReelLineTest' --tests '*RescueCastTest' --tests '*JetFlightTest'
./gradlew -PpoolGameTests runGameTestServer
```

## 救生椅

`LifeguardSeatGameTests` 在创建机械动力座椅实体时，通过 NeoForge 的 `EntityJoinLevelEvent` 让第二名玩家尝试坐上同一把椅子。旧版产生了两个座椅实体，两人都能入座。现在同一位置只允许一人入座，第二人仍可坐在相邻的另一把椅子上。

- 取消座椅生成或取消骑乘后，原位应当没有座椅实体，下一位玩家可正常就座。
- 玩家起身，或蓝图只复制了升起的绿旗时，比较器应当归零。空椅不再安排检查。

## 救生绞盘

`RescueReelGameTests` 先让绞盘空抛，再立即拆除，原地放置新绞盘并成功救援。旧版在第 40 刻就结束了新绞盘的收绳。现在只取消原绞盘预定的复位，新绞盘在第 400 刻复位。同一位置其他方块和相邻绞盘的计划刻都保留。反过来，先拆掉正在收绳的绞盘，再用新绞盘空抛，两秒后应当就绪。

- 朝四个水平方向手动抛投，救生绳都能穿出导绳孔。玻璃能挡住救生圈。瞄准的游泳者先被击中时，同一条线路后方和旁边更缺氧的人均不补气。
- 在已通电的位置放置绞盘，再断电、通电，绞盘始终就绪。只有玩家主动抛出并命中需要补气的游泳者，比较器才会输出 15。
- 第二名玩家、旧的投掷请求和错误的实体标识都不能发射手中的圈。切换快捷栏、拿起物品、超出距离、玩家离开和拆除方块都会释放绞盘。拷贝来的绞盘没有对应救生圈时，会在一个检查周期内复位。

### 双人客户端复核

甲空手右击绞盘并按住两秒。甲在第一人称应看到手里的圈，乙应看到绳子连在绞盘上。让乙尝试拿取同一个圈，然后让甲松开右键，转向另一名游泳者再右击。检查投掷方向、落水和收绳。让甲对准绞盘，按住右键直到回收和复位都结束，确认没有再次拿起。再试一次，甲在抛出前断线，乙应能接手。

## English

`LifeguardSeatGameTests` tries to seat a second player during the first Create seat's NeoForge `EntityJoinLevelEvent`. Previously, two seat entities appeared and both players could ride them. Now only one player can sit at that position. A different chair beside it remains usable. Cancelling the spawn or mount frees the chair immediately. A copied duty flag clears without a rider, and the empty chair stops scheduling checks.

`RescueReelGameTests` removes a reel after a miss, places a replacement at the same position and casts successfully. Previously the old 40-tick timeout unlocked the new reel. The replacement now gets its full 400 ticks. A different block's pending tick at the same position and another reel's tick next door are preserved. In the reverse case, a new reel that misses resets after 40 ticks.

The tests also cover shots in all four directions, glass occlusion, first contact, redstone pulses, competing guards and duplicate throw requests. Cancelling, changing slots, losing reach and removing the holder or reel release the reservation. A copied station recovers without a saved projectile.

### Two-client check

Have one guard grab the ring and hold the button down for two seconds. The first-person hand should show the ring. A second client should see its line and be unable to take it. Release the button, turn toward a swimmer and right-click again. Check the flight, splash and return. Keep holding use while aiming at the reel through a full reset. It should stay ready until another click. Repeat the grab and disconnect before throwing. The second player should be able to take over.
