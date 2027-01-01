# 1.0.1-beta.pool.5

## 从 pool.4 升级

联机双方请安装同一版本。先停服或退出世界，备份整个存档，再替换 Waterparked 的旧 JAR。前置版本与 [pool.4](pool-4.md) 相同。蓝图包中有 12 份独立的 `.nbt` 文件，解压后把需要的蓝图放进实例的 `schematics/` 文件夹。

### 三个新去处

- [逐风球场](../examples/beach-court/README.md)提供六个发球点。潜行右击地砖放球，手持球拍潜行左击打出高球。对面的球靶命中后计分，满 15 分响铃。还可以用飞溅水气球练习投准。[发球和计分](beach-court.zh-CN.md)
- [海风冲淋亭](../examples/rinse-bay/README.md)有两个独立水箱。每个喷头可存 2,000 mB，按一次按钮喷两秒，消耗 250 mB。普通水桶可加水，顶部管道接机械动力泵也能把余水抽回。[接水和回收](rinse-showers.zh-CN.md)
- [跃浪跳水池](../examples/plunge-pool/README.md)配有弹力跳板、池畔扶手和水下观景窗。pool.5 版使用空手右击起跳。当前版本可站在底座或板面上按 Shift 进入，再按一次退出。按住 W 蓄力，松开 W 起跳。[跳板指南](springboards.zh-CN.md)

[长滩水乐园](../examples/grand-strand/README.md)把球场、冲淋亭和潮汐水岸接成一座 **95 × 14 × 36** 的园区，配好救生设备。想保留计时泳道时，可在园外单独放置跃浪跳水池。按住思索键可以在游戏内查看 13 个池畔教程。

### 滑梯和水流

修正只修改拐角模式时不同滑梯草图可能共用同一缓存的问题。长滑道按湿润区段查找接触面，静止水面省去流动计时数组，多股水流有完全相同的采样位置时可以直接按顺序计算。服务端只更新当前维度的活动附件。详见[工程记录](engineering.md)。

## Upgrading from pool.4

Stop the server or close the world, back up the entire save and replace the old Waterparked jar. Install the same version on every client and the server. Dependencies are unchanged from [pool.4](pool-4.md). The separate download contains 12 schematics. Extract the desired `.nbt` files into your instance's `schematics/` folder.

### Three new stops

- [Crosswind](../examples/beach-court/README.md) has six serving marks. Sneak and right-click a mark to place a ball. Sneak and left-click it with a paddle for a lob. Score on the opposite targets. The counter rings at 15. Water balloons work for target practice too. [Serving and scoring](beach-court.md)
- [Seabreeze](../examples/rinse-bay/README.md) has two separate 2,000 mB reservoirs. Pressing a button delivers 250 mB over two seconds. Use a bucket or supply the top with a Create pump. Reverse the pump to recover leftover water. [Plumbing guide](rinse-showers.md)
- [Skipjack](../examples/plunge-pool/README.md) includes a springboard, deck rails and underwater viewing windows. In pool.5, swimmers right-clicked the tip with empty hands. In the current version, press Shift on either half to enter or exit. Hold W to charge and release W to jump. [Springboard guide](springboards.md)

[Grand Strand](../examples/grand-strand/README.md) connects the court and showers to Waterfront across **95 × 14 × 36 blocks**, with a fitted lifeguard station. Keep the timed lanes intact by placing Skipjack separately. The Ponder key opens 13 poolside lessons across the collection.

### Slides and water

Sketches with distinct corner modes now have distinct cache keys. Contact detection searches wet segments of long slides. Resting films skip transport timing arrays, and intersecting flows can share the order of identical sample positions. The server updates active attachments in their own dimension. See the [engineering notes](engineering.md).
