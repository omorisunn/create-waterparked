# Pavilion · 更衣亭

![A tiled booth with a bench, lamp and towel rail · 更衣间内的长椅、灯与毛巾架](inside.png)

[Download the schematic · 下载蓝图](pavilion.nbt) · [Changing booth guide](../../guide/changing-rooms.md) · [更衣间指南](../../guide/changing-rooms.zh-CN.md)

Two changing booths share a tiled wall under a striped awning. Each has a two-seat bench, a table, two towels and a lamp tied to its own curtain. The **13 × 6 × 10** (X × Y × Z) schematic is for Minecraft 1.21.1, Create and Create Waterparked.

青红两间更衣室共用一面瓷砖隔墙，正面是条纹遮阳篷。每间都配有双人长椅、咖啡桌、两条毛巾和一盏与更衣帘联动的指示灯。蓝图尺寸为 **13 × 6 × 10**（X × Y × Z），适用于安装了机械动力与 Create Waterparked 的 Minecraft 1.21.1。

## Placement · 放置

Copy `pavilion.nbt` to your instance’s `schematics/` folder and load it at a Schematic Table. Preview the lowest layer on level ground. The entrances face north (−Z). Keep the front walkway clear.

将 `pavilion.nbt` 复制到游戏实例的 `schematics/` 文件夹，在蓝图桌载入。在平地上预览最底层。两个入口均朝北（−Z），请留出门前步道。

### Connect all three builds · 拼接整园

Place [Driftwater Gardens](../driftwater/README.md) first. Measure from its **northwest bottom corner** to the same corner of each new schematic. Keep all three at the same height without rotating them. The combined footprint is **60 × 36**. Both additions use the park’s empty eastern edge, so preserve existing blocks during placement.

先放置[潮汐庭园](../driftwater/README.md)。以庭园的**西北底角**为原点，将另外两份蓝图的西北底角分别移到下表位置。三份蓝图的底面保持同高，均不旋转。整园占地 **60 × 36**。两座新建筑利用了庭园东侧的空地，放置时请保留原有方块。

| Building · 建筑 | East (+X) · 向东 | South (+Z) · 向南 |
| --- | ---: | ---: |
| Driftwater Gardens · 潮汐庭园 | 0 | 0 |
| [Sundeck · 日光露台](../sun-terrace/README.md) | 47 | 14 |
| Pavilion · 更衣亭 | 47 | 23 |

After passing the entry gate, follow the tiled promenade east to Pavilion’s west aisle. Walk north from the booths and cross the six-wide steps to reach Sundeck. From there, head west to the main pool.

通过入口闸机后沿瓷砖步道向东，进入更衣亭西侧过道。从更衣亭朝北走，经过六格宽的台阶即可到达日光露台。沿露台向西走可回到主泳池。

## Floor plan · 平面图

North is up. Each arrow marks a straight aisle with three blocks of clearance up to the bench. The curtains, towel rails and tracks do not obstruct the aisles.

俯视图上方为北。从每个箭头向南直走即可到达长椅，沿途净高三格。更衣帘、毛巾架和顶部滑轨均不会阻挡通行。

```text
                 Sundeck / 露台
                   ┌─────────────┐
                   │.______......│
                   │.vvvvvv......│
Driftwater / 庭园 →│...v.....v...│
                   │......T......│
                   │LQ#R#####C#QL│
                   │.#....#....#.│
                   │*#T..T#T..T#*│
                   │*#....#....#*│
                   │*#tBB.#.BBt#*│
                   │.###########.│
                   └─────────────┘
```

`R` red curtain · 红帘　`C` cyan curtain · 青帘　`Q` comparator · 比较器　`L` signal lamp · 指示灯<br>
`T` towel rail · 毛巾架　`B` bench · 长椅　`t` table · 桌　`#` wall · 墙　`*` leaves · 树叶<br>
`_` slab · 台阶　`v` southbound step or arrow · 朝南的楼梯或箭头

Both curtains start open. Right-click a tab or track to draw the curtain. The lamp at that end of the façade lights up. Open the curtain again to turn it off. If printing by hand, face each comparator’s input toward the solid white tile next to its curtain. The lamp reports the curtain position only. Check before entering.

两幅帘子起初都已收起。右击拉牌或顶部滑轨将帘子拉上，同侧外墙的指示灯就会亮起。再次收帘即可熄灯。手动搭建时，将比较器的输入端朝向紧邻帘子的白色实心瓷砖。指示灯只反映帘子的开合状态，进入前请先确认。

## Materials · 材料

**351 finished pieces** fill 353 cells. Each curtain uses one item for both halves.

**351 件成品建材**共占 353 格。每幅更衣帘的上下两段只使用一件物品。

| Piece · 建材 | Count · 数量 |
| --- | ---: |
| Brass Changing Partition · 黄铜更衣隔板 | 64 |
| Brass Towel Rail · 黄铜毛巾架 | 5 |
| Red Changing Curtain · 红色更衣帘 | 1 |
| Cyan Changing Curtain · 青色更衣帘 | 1 |
| Brass Signal Lamp · 黄铜信号灯 | 2 |
| Redstone Comparator · 红石比较器 | 2 |
| Slatted Pool Bench · 池畔木条长椅 | 4 |
| Brass Café Table · 黄铜咖啡桌 | 2 |
| Brass Awning Post · 黄铜遮阳篷支柱 | 13 |
| Red Pool Awning · 红色泳池遮阳篷 | 4 |
| Cyan Pool Awning · 青色泳池遮阳篷 | 4 |
| Yellow Pool Awning · 黄色泳池遮阳篷 | 5 |
| Brass Pool Lamp · 黄铜泳池灯 | 13 |
| Brass Pool Sign · 黄铜泳池指示牌 | 2 |
| Cyan Pool Tile Slab · 青色泳池瓷砖台阶 | 23 |
| Cyan Pool Tile Stairs · 青色泳池瓷砖楼梯 | 2 |
| Cyan Pool Tiles · 青色泳池瓷砖 | 88 |
| Lane Arrow Tiles · 泳道箭头瓷砖 | 2 |
| Light Blue Pool Tiles · 淡蓝色泳池瓷砖 | 18 |
| Flowering Azalea Leaves · 盛开的杜鹃花树叶 | 6 |
| Lantern · 灯笼 | 5 |
| Pool Pennants · 泳池三角彩旗 | 2 |
| Wave Border Tiles · 浪花饰边瓷砖 | 37 |
| White Pool Tile Slab · 白色泳池瓷砖台阶 | 24 |
| White Pool Tile Stairs · 白色泳池瓷砖楼梯 | 4 |
| White Pool Tiles · 白色泳池瓷砖 | 18 |
