# Create: Waterparked Trailer Pack

从客厅走到后院，登上木台，滑进红色水滑梯。主线穿过 17 对滑梯传送门，途中有 13 次飞跃。从起滑到落回自家水池约 3 分 18 秒，步行和取景的时间由你掌握。列车和飞艇都在主线上，也可以从车站或云港出发。

[快速上手](handbook/START-HERE.txt) · [依赖清单](handbook/dependencies.json) · [授权与致谢](handbook/NOTICE.txt)

## 安装与出发

单人地图，使用 Java 21、Minecraft Java 1.21.1、NeoForge 21.1.248。请将 **1.1.0 存档、Tidal Show 1.1.0 和 Create: Waterparked 1.1.0-beta** 配套使用。升级时先备份旧存档，再解出一份新存档。

- **整合包**　把 `Create： Waterparked Trailer Pack.mrpack` 拖进 PCL 或其他支持 Modrinth 整合包的启动器。请新建独立实例。
- **手动包**　把 `manual/Create： Waterparked Trailer Pack.zip` 里的 `mods`、`saves`、`config` 和 `options.txt` 合并到新实例根目录。按[清单](handbook/START-HERE.txt)安装 Create 6.0.10、Kotlin for Forge 5.14.0、Sable 2.0.3、Simulated Coasters 0.1.5、Create Aeronautics 1.3.3（bundled 版）和 Create Deco 2.1.3。拍摄还需安装 ReForgedPlay 0.3 和 Sable ReForgedPlay Compat 1.0.0。推荐安装 Sodium 0.8.12。
- **仅存档**　已有配套模组时，将 `map/Create： Waterparked Trailer Pack.zip` 中的 `Create Waterparked Trailer Pack` 文件夹解压到 `saves`。确认存在 `saves/Create Waterparked Trailer Pack/level.dat`，保留同一存档里的 `tidal-show.json`、`data/chunks.dat` 和 `serverconfig`。

进入单人游戏，打开《Create: Waterparked Trailer Pack》。右击客厅尽头的木门，沿花丛间的小径走上木阶。站在木台正中，向前走进红色滑槽。**开始滑行后松开移动键，沿途可自由转头。** 飞跃时无需按跳跃键。潜行（默认左 Shift）会中断滑行。

想拍一镜到底，可以在客厅切到第一人称，输入 `/tidal camera on`。步行时仍由你取景。进入滑道后，镜头会随弯道转向，根据速度调整视野。玩家的速度、起跳和落点由滑梯本身决定。

| 指令 | 用途 |
| --- | --- |
| `/tidal camera on` | 开启自动运镜，仅在第一人称滑行时生效 |
| `/tidal camera off` | 恢复自由视角，默认使用这一模式 |
| `/tidal camera` | 切换自动运镜开关 |
| `/tidal reset` | 结束滑行，回客厅，恢复冒险模式，关上木门并重置演出 |
| `/tidal free` | 退出滑梯，切换至创造模式飞行参观 |
| `/tidal train` | 直达主线的海岸车站，从列车段接着滑 |
| `/tidal sky` | 直达云港，从主线的转台、升降台和飞艇段接着滑 |
| `/tidal guide` | 主动打开简明指引，按 Esc 返回 |

界面初始隐藏。按 F1 切换界面，按 T 打开聊天栏输入指令。使用 `/tidal train` 或 `/tidal sky` 抵达木台后，等栅栏门自动打开，保持初始朝向按 W 直走，起滑后松手。列车会自行倒车就位。想重试，重新输入对应的指令。

复位会保留本次游戏的自动运镜开关。**拆改过的方块、消耗的原料和工厂库存不会回滚。** 要恢复原貌，请退出游戏，备份旧存档，再从原始压缩包解出新存档。

## 拍摄与回放

**进入单人存档时自动开始本地录制。** 如只想游玩，可在进入存档前关闭单人录制。联机服务器录制默认关闭。保存并退出后，从主菜单的回放查看器打开录像，原文件保存在 `replay_recordings`。按 B 打开玩家列表，点击自己的名字，再按 Esc 收起列表。按 P 暂停或继续。

建议第一人称，渲染距离 16 区块，模拟距离 10 区块，粒子设为全部。先在客厅选好运镜方式，收起聊天栏，关闭声音字幕和其他模组的屏幕提示。等窗外景物加载完整再录屏。整合包和手动包已预设 Flywheel 的 instancing 后端。若旧实例里远处的滑道有缺口，可以试用 `/flywheel backend flywheel:instancing`。

- **光影**　先关闭光影试滑，再按需搭配 Sodium 0.8.12、Iris 1.8.14-beta.1 和 Visual Vibrance 0.3.5a。将光影包的 ZIP 放入 `shaderpacks`。正式录制前，检查透过传送门看到的水面和滑道。
- **回放**　整合包会安装 ReForgedPlay 0.3 和 Sable ReForgedPlay Compat 1.0.0。使用普通回放，避开 Quick Mode。保留录制时使用的模组和配套的 Tidal Show。先用 `/tidal train` 或 `/tidal sky` 试录一段，检查移动装置和游客。建议同时保留直接录屏。分享回放文件前请检查聊天记录。

- **导出**　第一人称跟随录制玩家，放好时间和视角关键帧。预设使用 2560 × 1440、60 fps、CRF 16 和 Rec.709 色彩。导出需要系统 PATH 中的 FFmpeg 支持 libx264。选择新文件名，配音另加。

本包默认无光影。Iris 和光影包需另行安装。

## 参观机械

- **水滑梯**　查看[滑梯传送门](../../guide/slide-portals.zh-CN.md)和[滑梯附件](../../guide/slide-instruments.zh-CN.md)的底座。两个传送门底座共用一个面就能配对。沿线的滑梯加速器、机械门和水流共同影响滑行。飞跃的落点处，滑槽逐段收窄。
- **瀑布与喷泉**　172 台常供水装置由底座内的创造流体水泵供水，其中有 54 个瀑布口。相邻的瀑布口连成水幕，飞溅水车靠水流输出旋转力。另有 61 个喷泉喷嘴由 Tidal Show 分组定时供水。
- **铜管工厂**　50 条水运支线输送着铜块、黄铜机壳等货物。另有 42 条冲压线，沿滚筒传送带能看到金属锭送入动力冲压机。到收料桶里找找成品。原料会用完，复拍前可先备份存档。
- **后院的单向门**　出发时从红滑梯进入洞穴，回程时从高空滑道回到后院。站在水池旁回望滑梯，只能看到自家的滑道。搭建方法见[滑梯传送门](../../guide/slide-portals.zh-CN.md)。
- **海岸列车与云港**　海岸快车在主线上，进站时从弯道侧面就能看见列车。从海底廊道进入云港后，接连 4 次飞跃，先后跃上 Create 转台、升降台和 Sable 飞艇，在甲板上盘旋两圈，再飞向对岸的接驳滑道。飞艇在这两圈里横移约 72 格并转过 90°。穿过码头下方的珊瑚观景管后，就能看到高空回程滑道。
- **演出**　Tidal Show 负责游客、飞舟、海豚、场景特效和可选运镜。乐园大门跟随滑梯机械门开合。指引只在主动打开时显示。

想在自己的世界里复建长滑道，可参考本地图的 [滑梯设置](scene-server.toml)。这里把附件最远距离设为 192 格，单次滑行的轨迹长度上限设为 4096 格。两端底座与滑道所在的区块都要保持加载。

### 试着改变峡谷的落点

在存档副本里试验。先用默认设置滑一次，再按下面的顺序调整。两次都从木台正中步行入槽，尽量保持相同的朝向和步速。

1. 输入 `/tidal free`。若界面仍隐藏，按 F1 显示界面。输入 `/tp @s -258.5 29 -13.5 90 3`，面前就是洞穴出口的创造马达。
2. 马达位于 `-261 30 -14`，直接驱动旁边的滑梯加速器。记下调速面板的原值，将转速从 127 RPM 降到 90 RPM，保持转向不变。若面板显示负数，就从 −127 调到 −90。
3. 输入 `/tidal reset` 回到客厅，重新走到木台起滑。观察飞越峡谷时的高度和落点。起滑的位置、步速和朝向也会影响这次飞跃。
4. 重复前两步，将马达调回原值。复位指令会保留你对机械的修改。

<details>
<summary>沿途场景与布景文件（含剧透）</summary>

下表按一次完整滑行的录像标出各段入口，方便回看时定位。从红滑梯起滑时计时，四舍五入到秒。每次滑行的实际用时会有差异。

| 分秒 | 场景 | 布景文件 |
| --- | --- | --- |
| 00:00 | 客厅、后院与红滑梯入口 | `stages/home.py` |
| 00:01 | 繁茂洞穴、晶洞和峡谷 | `stages/grotto.py` |
| 00:16 | 黄色回廊、半淹没的办公室和白瓷大厅 | `stages/liminal.py`、`stages/pools_annex.py` |
| 00:44 | 双扇闸门与乐园中庭 | `stages/resort.py` |
| 01:15 | 铜管工厂与滑道运输线 | `stages/factory.py` |
| 01:34 | 海岸车站、渡海高架桥和车顶滑道 | `stages/coastline.py`、`sky_train.py` |
| 01:50 | 滑梯街、儿童区和跳水池 | `stages/coast.py` |
| 02:04 | 水下赛道 | `stages/reef.py` |
| 02:23 | 激流、瀑布和飞舟 | `stages/falls.py` |
| 02:33 | 海底廊道与海豚 | `stages/ocean.py` |
| 02:48 | 云港与飞艇 | `stages/skyport.py`、`stages/skyship.py`、`sky_course.py` |
| 03:08 | 高空滑梯、交错的飞舟和回程飞跃 | `stages/returnway.py` |
| 03:16 | 回到后院水池 | `stages/home.py` |

</details>

## 修改布景

本目录单独构建。地图指令只对配套单人存档的主世界玩家开放。普通回放可读取配套组件中打包的布景数据。

- `stage_api.py` 提供布景工具。`allstage.py` 的 `layout` 指定每个场景的原点与旋转。调整小屋位置时，同步检查 `stages/home.py` 和 `Director.java` 中的复位点、木门坐标。
- `course.py` 设置进水点、滑道半径、附件与转速。`geometry.py` 布置锚点、曲线、剖面和成对的传送门。`ghost_walls.py` 为穿墙滑道计算原生 GhostBlock 接缝。`worldbuild.py` 写出原生区域文件。`chunkloads.py` 保存原版强制加载区块，让远端接点与动力设备能提前运转。
- `harbour.py` 连接主线上列车和飞艇的各段滑道。`sky_create.py`、`sky_rigging.py` 和 `sky_train.py` 分别布置转台与升降台、飞艇索具和列车。`Harbour.java` 管理装配、发车和复位。
- `machinery.py` 与 `cargopilot.py` 放置机械和物流端点。`score.py` 记录场景边界、观察目标和特效位置，`escort.py` 设置海豚伴游。`dressing.py` 汇总为 `tidal-show.json`。
- `src/io/tidal/show/` 包含地图组件。`ScenicLook.java` 根据玩家实际位置和滑行方向调整可选镜头。`handbook/` 存放离线指南素材，`handbook.py` 在打包时核对沿途站点并内嵌图片。

## 从源码生成存档

在本目录执行，推荐 CPython 3.12。生成器使用 nbtlib 和 NumPy，密集路径检查另用 SciPy。每次生成请指定一个尚不存在的目录。

```sh
python -m pip install -r requirements.txt
python allstage.py work/Raw
python qa_world.py work/Raw
python qa_paths.py --dense
```

可以直接使用 `work/Raw`，由 Minecraft 计算光照。如果手头有与当前原始区块完全匹配的 `seed/lights.zip`，可还原天光、方块光和高度图。

```sh
python lighting/cache.py restore work/Raw seed/lights.zip work/TidalSummer
python qa_world.py work/TidalSummer --lit
python lighting/check_lamps.py work/TidalSummer
```

缓存会核对区块内容。更改方块或库存后，使用新的原始存档。要制作光照缓存，可复制原始存档，在副本中加载各区块，完整保存并退出后执行以下命令。

```sh
python lighting/bake.py work/Raw /path/to/warmed-copy lighting/cache-new --transparent-tracks
python lighting/verify_bake.py work/Raw /path/to/warmed-copy lighting/cache-new --transparent-tracks
python lighting/check_lamps.py lighting/cache-new
```

查看 `bake-report.json`。缺少光照或方块差异过大的区块会保留原样。全部区块验证通过后再执行下列两步。

```sh
python lighting/cache.py freeze work/Raw lighting/cache-new work/new-lights.zip
python lighting/cache.py restore work/Raw work/new-lights.zip work/TidalSummer
```

## 编译与打包

使用 JDK 21 和对应版本的 Waterparked 源码。将清单中的 `create-aeronautics-bundled-1.21.1-1.3.3.jar` 放到本目录的 `work/deps/`，或将环境变量 `TIDAL_AERONAUTICS` 指向该文件。以下从主仓库根目录执行，Windows 可使用 `gradlew.bat`。

```sh
./gradlew --no-configuration-cache -I examples/tidal-summer/classpath.gradle tidalClasspath
cd examples/tidal-summer
python -m unittest test_public test_waterworks test_press
python -m unittest discover -s lighting
python build_show.py --check work/Raw
python publish.py work/Raw
```

有匹配的光照存档时，将最后两行的 `work/Raw` 换成 `work/TidalSummer`。`--check` 会把配套的回放布景写进组件，再检查场景数据、传送门连接、可选镜头和喷泉节奏。改动布景后请用新存档重新执行这一步。可用 `--classpath /path/to/classpath.txt` 指定在同一台机器上导出的类路径。

`publish.py` 在本地生成整合包、手动包、独立存档、地图组件、离线图文指南 `Create： Waterparked Trailer Pack.html` 和校验清单。默认输出到 `work/public`，可用 `--output` 指定一个新目录。用 `--park` 与 `--show` 可分别指定主模组和地图组件的 JAR。发布时请使用未游玩过的存档，保留指南和授权说明。公开版采用原创 16 像素布景。

实机验收时，先自由转身、开门、步行入滑，再分别测试自由视角和自动运镜。检查传送门两侧、飞跃落点、机械门和后院水池。检查工厂时，先保存并退出测试存档，再运行以下只读检查。

```sh
python audit_freight.py /path/to/test-save --require-output
python audit_press.py /path/to/test-save --require-output
```
