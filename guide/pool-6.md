# 1.0.1-beta.pool.6

## 从 pool.5 升级

退出游戏或停服，备份整个世界存档，再用新版替换原来的 Waterparked JAR。联机双方使用同一版。[前置模组和安装方法](../README.md)保持不变。独立蓝图包有 14 份蓝图，解压后把想用的 `.nbt` 文件放入实例的 `schematics/` 文件夹。

- [雪沫冰屋](../examples/ice-kiosk/README.md)配有三个柜台和六个座位。每台黄铜刨冰机都有手摇曲柄。用一个雪球、一张纸配上一份水果，转四圈就能出一份刨冰。[三种口味和自动供料](snow-cones.zh-CN.md)
- [日晖休憩岛](../examples/parasol-island/README.md)用十二节条纹躺椅拼成六张双格躺椅，另有六个木条长椅座位。打印后带上三把海滨遮阳伞，逐一插进染好色的伞座。双手留空，右击撑开。红石可以临时收拢伞面。[架伞和收纳](parasols.zh-CN.md)

蓝图只会复制空机器、空水箱和空伞座。拆除前取出物品，给贵重的伞腾出背包空间。服务器可在配置中的 `ice_shaver` 分组调整 `iceShaverStressImpact`，默认每转速单位 2 SU。

没有供水的滑道会直接更新到干燥状态。重新供水和排空时，旧水面、接触区和出水口的水流会一起更新。旧版滚筒未出现时，请先在设备旁等待。只有存档记录显示远处的设备互相关联，才需要[同时加载两处原址](roller-links.md)。

## Upgrading from pool.5

Close the world or stop the server and back up the complete save. Replace the old Waterparked jar on every client and the server. [Dependencies and setup](../README.md) are unchanged. The separate pack contains 14 schematics. Extract the desired `.nbt` files into your instance’s `schematics/` folder.

- [Snowdrop](../examples/ice-kiosk/README.md) has three counters and six seats. Each Brass Ice Shaver has a Hand Crank. Feed it a snowball, a sheet of paper and a piece of fruit. Four turns produce one serving. [Flavours and automation](snow-cones.md)
- [Sunburst](../examples/parasol-island/README.md) uses twelve striped sections to make six full-length loungers, plus six bench seats. Bring three Beach Parasols after printing. Insert one in each coloured stand and right-click with both hands empty to open it. Redstone folds the canopies temporarily. [Setting up the shade](parasols.md)

Schematics place empty shavers, tanks and parasol stands. Collect your supplies before dismantling. Server admins can adjust `iceShaverStressImpact` under `ice_shaver`. The default is 2 SU per RPM.

A slide without a water supply can now publish a dry surface directly. Refilling or draining refreshes the contact areas and the falling water at the same time. For a missing roller in an older save, start at the original site. Only [load distant sites together](roller-links.md) if you can confirm a saved dependency between them.
