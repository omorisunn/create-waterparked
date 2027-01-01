# Create: Waterparked · 1.1.0-beta

适用于 Minecraft Java 1.21.1、NeoForge 21.1.248 和 Java 21。升级前先备份存档，客户端和服务端保持版本一致。

## 选择安装包

GitHub Release 提供普通版。需要内置布娃娃时，可用[离线打包工具](../README.md#playing-the-expansion--安装)在本地生成。

| 已有环境 | 使用的文件 |
| --- | --- |
| 普通游玩，或已单独安装 Sable: Ragdolls | 以 `-coaster0.1.5.jar` 结尾的普通版 |
| 需要内置 Sable: Ragdolls 0.8.1 | 以 `-with-ragdolls.jar` 结尾的版本 |

两版只装一个。两者都需要 Create、Create: Coasters Simulated、Sable 本体和 Kotlin for Forge 及其前置，具体版本见[安装说明](../README.md#playing-the-expansion--安装)。布娃娃的服务端开关见[滑梯内布娃娃](ragdolls.zh-CN.md)。单独提供的蓝图包解压后取出 `schematics/` 文件夹，离线图文说明位于 `waterparked-guide/`。

## 试滑与调试

- **单向传送门**　连接两座传送门底座后，按[单向入口的操作步骤](slide-portals.zh-CN.md)选择入口面。两边各试滑一次。允许进入的一面能看见出口，另一面沿原滑道滑行。客户端的 `portalNestingDepth` 控制透过门能看多远。
- **光照与玻璃**　在有明暗变化的弯道试滑，切换 Minecraft 的平滑光照。沿滑道观察管壁、嵌进墙面的填充块和传送门两侧的亮度。滑道的横截面仍保留折线。玻璃后面的加速带和减速带有独立的半透明标记。
- **移动滑梯**　乘客在移动结构上滑行时，滑道和乘客共用结构所在的坐标系。可用[Create: Waterparked Trailer Pack](../examples/tidal-summer/README.md)的车顶和飞艇滑梯观察移动、转弯和飞跃衔接。演示地图和配套的 Tidal Show 另行安装。

## 用 ReForgedPlay 回放

1. 普通游玩无需回放模组。录制端与播放端均使用支持录制镜头的 Waterparked 版本。测试使用 ReForgedPlay 0.3，涉及 Sable 移动结构的回放还使用 Sable ReForgedPlay 1.0.0。
2. 录制时切换到第一人称进入滑梯。录像保存滑行时的眼位、朝向、视野和所乘移动结构的姿态。未录入镜头数据的旧回放无法补回当时的取景。
3. 播放时关闭快速模式，等场景加载后，以第一人称跟随录制的玩家。在自由镜头和第三人称中仍可自行取景。拖动进度条后，先等待目标区域加载。
4. 检查带坡度的门时，盯住门内远处的管口。进出口的朝向可能不同，世界坐标里的俯仰数值也会随之变化。判断画面是否跳动，应看同一个管口穿门前后在画面中的位置。

## First-person replay

The GitHub release ships the standard JAR. Install just one edition. The locally bundled edition includes Sable: Ragdolls 0.8.1 and still needs Sable. See [installation](../README.md#playing-the-expansion--安装), [ragdoll settings](ragdolls.md) and [portal controls](slide-portals.md).

ReForgedPlay is optional. Use Waterparked on both the recording and playback clients. Enter the slide in first person to record the rider's view. During playback, disable Quick Mode, wait for the world to load and spectate the recorded player in first person. Switch to the free camera to frame your own shot. Footage captured without camera samples cannot recover the original view. Tests used ReForgedPlay 0.3 and Sable ReForgedPlay 1.0.0 for moving structures.
