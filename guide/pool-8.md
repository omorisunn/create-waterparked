# 1.0.1-beta.pool.8

[![莲池小径 · Lily Walk](../examples/lily-walk/promenade.png)](../examples/lily-walk/README.md)

## 从 pool.7 升级

退出游戏或停服，备份整个世界目录，在客户端和服务器上一起替换 Waterparked JAR。[前置模组和安装方法](../README.md)保持不变。本版增加六种建筑方块和一件工具。蓝图包现有 21 份蓝图，解压后将要用的 `.nbt` 放进实例的 `schematics/` 文件夹。

初次搭建可以先用[莲池小径](../examples/lily-walk/README.md)。从中间的楼梯上去，沿青色指示牌去游泳。出水后跟着黄色餐具图案走，就能找到手摇刨冰机。如果已有园区，也可以只安装下面三处设施。

- [翠莲水庭](../examples/jade-courtyard/README.md)的**釉陶花槽**可以蓄水。沿着**黄铜藤花架**爬上平台，或从池中的**浮莲灯**间游过，看看花瓣如何随人和船经过而亮起。[搭建水庭](garden.zh-CN.md)
- [罗盘广场](../examples/compass-court/README.md)用**黄铜导向灯柱**支起**黄铜导向牌**。潜行右击牌面左侧切换目的地，右侧转动箭头。牌子支持十六种染色，空手右击可读出方向。[布置路标](directory.zh-CN.md)
- [海沫栈桥](../examples/sea-glass/README.md)的两个木桶可分别给**黄铜放艇台**补艇。绿灯亮起后按石按钮放艇。手持**黄铜船钩**，可从岸边收回九格内的空艇。蓝图中的泊位为空，请自备船只。[操作放艇台](raft-docks.zh-CN.md)

拆滚道前，戴上工程师护目镜并潜行看向滚筒。未装铰链的多格滚道上有货时，控制端会显示整段卸货警告。[滚道拆装说明](roller-safety.md)

跨游戏刻计算的微型溢流槽现在会在扣水前复查整排落点。如果水幕下方有区块卸载，整排会保留水量，等区块恢复。极宽水幕会在出水时集中检查。[测试与开销](engineering.md)

## Upgrading from pool.7

Close the world or stop the server, back up the entire world directory and replace the Waterparked jar on the server and every client. [Dependencies and setup](../README.md) are unchanged. This release adds six building blocks and one tool. The pack contains 21 schematics. Extract the desired `.nbt` files into your instance’s `schematics/` folder.

Start with [Lily Walk](../examples/lily-walk/README.md). Climb the middle stair and follow the turquoise sign to the pool. Take the yellow fork-and-knife route to the hand-cranked snow cone counter. To expand an existing park, try the three smaller builds.

- At [Jade Courtyard](../examples/jade-courtyard/README.md), fill the **Glazed Pool Planters** with water. Climb a **Brass Vine Trellis** to the terrace or swim past **Floating Lotus Lanterns** to see them bloom. [Plant a courtyard](garden.md)
- At [Compass Court](../examples/compass-court/README.md), fit a **Brass Directory Board** to a **Brass Directory Post**. Sneak and right-click the left half to change the destination or the right half to turn the arrow. Pick one of sixteen dyes. Right-click with empty hands to read a route. [Set up the signs](directory.md)
- [Sea Glass Landing](../examples/sea-glass/README.md) has two **Brass Raft Docks**. Stock the barrels, wait for the green arrows and press the stone buttons. Use a **Brass Boat Hook** to retrieve an empty raft within nine blocks. Supply your own boats after printing. [Run a berth](raft-docks.md)

Before dismantling a roller run, sneak and look through Engineer’s Goggles. On a loaded multi-block run without a hinge, the controller warns that removing it will eject the entire section’s cargo. [Roller safety](roller-safety.md)

Micro spillways that span several simulation steps recheck the entire sheet before spending water. An unloaded path keeps the water in the trough. Very wide sheets concentrate the final checks on one step. [Measurements and tradeoffs](engineering.md)
