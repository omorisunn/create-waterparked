# 1.0.1-beta.pool.7

[![四艘充气艇绕棕榈小岛漂流 · A lap around Oxbow](../examples/current-loop/oxbow.png)](../examples/current-loop/README.md)

## 从 pool.6 升级

退出游戏或停服后，备份整个世界目录。把客户端和服务端的 Waterparked JAR 一起换成新版。[前置模组和安装方法](../README.md)保持不变。蓝图包现有 17 份蓝图，解压后把想用的 `.nbt` 放入实例的 `schematics/` 文件夹。

- [牛轭湾](../examples/current-loop/README.md)的两架水车带动四台**黄铜推流器**。按图补齐水源，等护目镜显示 32 RPM，再把艇放到池底箭头上方。游泳时按住潜行键可避开推力。[布置直道、转弯和红石制动](current-jets.zh-CN.md)
- [珊瑚绕标池](../examples/swim-slalom/README.md)里有三道**黄铜潜泳环**。跟着池底箭头潜过环心，检查底座的灯有没有亮。每次完整穿环会输出半秒红石脉冲。[布置潜泳环](swim-hoops.zh-CN.md)
- [日晷温泉馆](../examples/glasshouse/README.md)用**黄铜天窗**和**遮光黄铜天窗**拼成斜屋面，**黄铜屋脊灯**照亮夜间的水面。[从三格檐口开始搭建](glasshouse.zh-CN.md)

延长滚道时，上层和隔了一格的滚道不会再改变新滚筒的朝向。用扳手把水平滚筒转向 90° 时，滚筒会带着本格的货物一起转。原来两侧的货物分别留在各自的滚道上。

要取回生存模式下安装滚筒铰链时消耗的传动杆，请先停料，确认滚道和控制端都已加载。手持机械动力扳手，潜行右击滚道内的滚筒铰链轴。旧存档不能区分创造和生存安装，新版沿用可核实的记录。[拆装和旧存档处理](roller-safety.md)

服务器可以用 `current_jet.currentJetStressImpact` 调整推流器的应力消耗。默认每转速单位消耗 2 SU。32 RPM 的推流器消耗 64 SU，最远推动 16 格。

## Upgrading from pool.6

Close the world or stop the server and back up the entire world directory. Replace the Waterparked jar on the server and on every client. [Dependencies and setup](../README.md) are unchanged. The pack contains 17 schematics. Extract the desired `.nbt` files into your instance’s `schematics/` folder.

- At [Oxbow](../examples/current-loop/README.md), two water wheels drive four **Brass Current Jets**. Fill in any missing water sources and check for 32 RPM with goggles. Launch a raft over a floor arrow. Swimmers can sneak to avoid the thrust. [Straights, turns and braking](current-jets.md)
- [Reef Run](../examples/swim-slalom/README.md) has three **Brass Swim Hoops**. Follow the arrows and swim all the way through each opening. Watch for a flash at the base and a half-second redstone pulse. [Setting up a slalom](swim-hoops.md)
- [Meridian Baths](../examples/glasshouse/README.md) pairs **Brass Skylights** with **Smoked Brass Skylights**. A row of **Brass Ridge Lights** illuminates the water after dark. [Build your first roof](glasshouse.md)

When extending a deck, rollers upstairs or across a gap no longer change the direction of the new roller. When you turn a horizontal roller a quarter turn with a wrench, it takes the cargo on its own tile with it. The two sections on either side keep their own cargo.

To recover the shaft spent on a roller hinge in survival, stop incoming cargo and keep the deck and its controller loaded. Sneak and right-click the Roller Hinge Shaft in the deck with a Create wrench. Older records used the same flag for creative and survival assembly. This version honours that flag when it can verify the pair. [Roller removal and older saves](roller-safety.md)

Server owners can adjust `current_jet.currentJetStressImpact`. The default is 2 SU per RPM. A 32 RPM jet uses 64 SU and reaches up to 16 blocks.
