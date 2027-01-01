package net.omori_sunny.create_waterparked.content.micro

/** Language entries for the two shared lang files, keyed by the actual item ids. */
object MicroTranslations {
    val zhCN: Map<String,String> = entries(true)
    val enUS: Map<String,String> = entries(false)

    private fun entries(zh: Boolean) = buildMap {
        fun text(cn: String, en: String) = if (zh) cn else en
        put("block.create_waterparked.micro_waterpark", text("微型水上乐园", "Micro Waterpark"))
        fun part(def: MicroPartDef, cn: String, en: String, summary: String, english: String,
                 condition: String, action: String, behaviour: String, trigger: String = "When placed") {
            val key = "item.create_waterparked.${def.itemId}"
            put(key,text(cn,en))
            put("$key.tooltip.summary",text(summary,english))
            put("$key.tooltip.condition",text(condition,trigger))
            put("$key.tooltip.behaviour",text(action,behaviour))
        }
        part(MicroPartDef.COPPER_PIPE,"微型铜水管","Micro Copper Pipe","自动连接相邻的_管口_。","Links up with adjacent _pipe openings_ automatically.","用扳手右击时","打开或封住这一侧的_管口_。","Use a _wrench_ on any side to toggle its connection.")
        part(MicroPartDef.GLASS_PIPE,"微型玻璃观察管","Micro Glass Pipe","透过玻璃可查看管内的_液位_。","Shows the _water flow_ right through the glass.","用扳手右击时","改变管道的_朝向_。","Use a _wrench_ to rotate the pipe axis.")
        part(MicroPartDef.BRASS_PUMP,"微型黄铜泵","Micro Brass Pump","沿箭头方向泵送流体。可用_红石信号_或相邻的_传动杆_驱动。","Pushes water along the arrow via _redstone_ or an adjacent _shaft_.","空手右击时","给泵上弦，使其运转 _10 秒_。","_Right-click empty-handed_ to wind it up for 10 seconds.")
        put("item.create_waterparked.${MicroPartDef.CREATIVE_PUMP.itemId}",text("微型创造水泵","Micro Creative Pump"))
        put("item.create_waterparked.${MicroPartDef.CREATIVE_PUMP.itemId}.tooltip.summary",text("无需动力即可无限供应所选_流体_。可通过_微型流体接口_向外供液。","Continuously pumps an endless supply of any selected _fluid_ into micro circuits without power."))
        put("item.create_waterparked.${MicroPartDef.CREATIVE_PUMP.itemId}.tooltip.condition",text("右击时","When right-clicked"))
        put("item.create_waterparked.${MicroPartDef.CREATIVE_PUMP.itemId}.tooltip.behaviour",text("用容器设定流体，不消耗样品。用空容器取液或_空手潜行右击_可清除设定。用_扳手_调整出口方向。","Right-click with a filled container to set the fluid; fill an empty container or _sneak right-click empty-handed_ to clear. Exports via micro fluid ports; wrench to turn."))
        part(MicroPartDef.COPPER_VALVE,"微型铜阀","Micro Copper Valve","收到_红石信号_时强制关闭。","Shuts off flow when powered by _redstone_.","空手右击时","手动_打开_或_关闭_阀门。","_Right-click empty-handed_ to open or close manually.")
        part(MicroPartDef.FLUID_PORT,"微型流体接口","Micro Fluid Port","朝外装在_方块表面的中心_，连接微型水路与流体储罐或流体管道。","Mounts at the _center of a block face_ to join tanks or pumped pipes.","空手右击时","在_输入_和_输出_之间切换。","_Right-click empty-handed_ to flip between input and output.")
        part(MicroPartDef.FLUME,"微型水槽","Micro Flume","将落水引向_回水地漏_或_瀑布口_。","Catches falling water and channels it toward a _drain_ or _spillway_.","用扳手右击侧面时","接通或断开这一侧的水路。未连接的一侧可开关_出水口_。","Use a _wrench_ to cap a side or open an outer lip.")
        part(MicroPartDef.FLUME_SPILLWAY,"微型瀑布口","Micro Spillway","水从正面落下形成_瀑布_。其余五面可接水槽或管道。","Accepts flow from any non-spout face to pour a _micro waterfall_ forward.","手持微型瀑布口右击左侧或右侧时","向该侧延伸 _1 微格_。用_扳手_调整出水方向。","Right-click the left or right flank with another spillway to extend seamlessly by _1 micro cell_; wrench to turn.")
        part(MicroPartDef.TIPPING_BUCKET,"微型倾倒水桶","Micro Tipping Bucket","从上方接水，或在背面连接水管。容量为 _500 mB_。","Catches falling water or fills through a pipe at the back. Holds _500 mB_.","蓄到半桶水（250 mB）时","自动_向前倾倒_，倒空后回到原位。","Tips forward automatically when _half full_ (250 mB).")
        part(MicroPartDef.SHOWERHEAD,"微型花洒","Micro Showerhead","将上方管道送来的水分成_五股_洒下。","Splits water piped from above into _five streams_.","空手右击时","在_直喷_和_斜喷_之间切换。","_Right-click empty-handed_ to tilt the spray angle.")
        part(MicroPartDef.FOUNTAIN_NOZZLE,"微型喷泉喷嘴","Micro Fountain Nozzle","从底部接入_加压水流_，喷出水弧或垂直水柱。","Feed _pressurized water_ from below to spray an arc or a vertical jet.","用扳手右击时","依次切换北、东、南、西四向斜喷和_垂直上喷_。","Use a _wrench_ to cycle through north, east, south, west and straight up.")
        part(MicroPartDef.SPLASH_WHEEL,"微型飞溅水车","Micro Splash Wheel","落水带动_叶轮_旋转，再从底部流出。","Falling water spins the paddles and drains out the bottom.","叶轮转动时","转速越高，输出的_红石信号_越强。","Emits a _redstone signal_ scaled to wheel speed.")
        part(MicroPartDef.RETURN_DRAIN,"微型回水地漏","Micro Return Drain","收集落水和水槽流来的水，最多储存 _500 mB_。","Gathers up to _500 mB_ from flumes and falling water.","从正面接入管道时","将管道接回_泵的进水口_，让水循环流动。","Pipe the front port back into a _pump intake_ to close the loop.")
        part(MicroPartDef.BRIDGE_SPOUT,"微型跃泉喷嘴","Micro Bridge Spout",
            "接住落下的流体，向前喷射 _3 微格_。底部也可接入_微型铜水管_。",
            "Catches falling fluid and sends it _3 micro cells_ ahead. Also accepts a pipe underneath.",
            "使用扳手右击时","改变出水方向。将多个喷嘴放在_同一高度_即可接力输送流体。",
            "Turns the outlet. Line up several spouts at the _same height_ to relay a stream.","When right-clicked with a wrench")
        part(MicroPartDef.SWITCH_SPOUT,"微型换向喷嘴","Micro Switch Spout",
            "从上方接住流体，也可从底部进液。_蓝色喷口_向一侧喷射 _2 微格_。",
            "Catches falling fluid or takes it from below. The _blue outlet_ reaches _2 micro cells_ to one side.",
            "接收红石信号时","改用另一侧的_红色喷口_。对喷嘴所在的_微型水上乐园_方块供电即可换向。",
            "Switches to the opposite _red outlet_. Apply power to the _Micro Waterpark_ block.","When powered by redstone")
        part(MicroPartDef.PULSE_GEYSER,"微型间歇泉","Micro Pulse Geyser",
            "从底部的管道接收流体，容量为 _200 mB_。使用_红石比较器_可读取液位。",
            "Stores up to _200 mB_ from the pipe below. A _comparator_ reads the fill level.",
            "蓄满时","向上喷射流体，输出_红石脉冲_。只有_水_能将生物弹起。_潜行_可避免被弹起。",
            "Shoots upwards and emits a _redstone pulse_. Only _water_ gives a small lift. _Sneak_ to stay put.","When full")
        part(MicroPartDef.INDEX_SPRINKLER,"微型四向轮喷器","Micro Indexing Sprinkler",
            "从_底部_进液，四个喷口的射程均为 _2 微格_。",
            "Feed a pipe underneath. The _four outlets_ reach _2 micro cells_ in each direction.",
            "每隔半秒","沿_顺时针_方向切换喷口，与其他尺寸的轮喷器同步。",
            "Moves _clockwise_ to the next outlet, in time with the larger sprinklers.","Every half second")
        part(MicroPartDef.RAFT_ARCH,"微型水拱喷头","Micro Raft Arch",
            "有_船_经过时，向前喷出一道跨度为 _5 微格_的水弧。底部接入管道。",
            "Sprays an arc _5 micro cells_ across when a _boat_ passes. Feed the pipe underneath.",
            "接收红石信号时","持续喷射流体。在对岸放置_微型回水地漏_即可收集流体。",
            "Sprays continuously. Place a _Micro Return Drain_ on the opposite bank to catch the stream.","When powered by redstone")
        part(MicroPartDef.DRENCH_TANK,"微型泼水箱","Micro Drench Tank",
            "从顶部的管道进水，可储存 _250 mB_ 水。瞄准正面的_红色靶心_。",
            "Stores _250 mB_ of water from a pipe above the tank. Aim for the _red target_ on the front.",
            "蓄满水时","用_黄铜加压水枪_或_飞溅水气球_击中靶心，放出全部的水并输出_红石脉冲_。",
            "Hit the target with a _Brass Water Blaster_ or _Splash Balloon_ to empty the tank and emit a _redstone pulse_.","When full")
        part(MicroPartDef.ROCKING_TROUGH,"微型摇摆水槽","Micro Rocking Trough",
            "从上方接住流体，也可从底部进液。交替向两侧倾倒，每次 _125 mB_。",
            "Catches falling fluid or fills from below. Tips _125 mB_ at a time, alternating between the two sides.",
            "搭建多级水槽时","在两侧各放一个相距 _1 微格_、低 _2 微格_的水槽。每次倾倒时都会输出_红石脉冲_。",
            "Fit the next troughs _1 micro cell_ to either side and _2 micro cells_ down. Each pour emits a _redstone pulse_.","To build a cascade")
        part(MicroPartDef.TIMED_CURTAIN,"微型定时水幕","Micro Timed Curtain",
            "先断开红石信号，从顶部注入 _250 mB_ 流体。向水幕所在的方块输入_红石信号_即可开始倒计时。",
            "Supply _250 mB_ from above with the power off. Power the host block to start the timer.",
            "倒计时期间","信号强度每增加一级，延时增加 _4 刻_。用_红石比较器_读取倒计时，在正下方放置地漏可回收流体。",
            "Each signal level adds _4 ticks_. Connect a _comparator_ to read the countdown. A drain directly below can catch the entire release.","While counting down")
        part(MicroPartDef.SURF_PAD,"微型踏浪喷板","Micro Surf Pad",
            "从底部注入 _125 mB 水_，射程为 _3 微格_。",
            "Feed _125 mB of water_ from below. The stream reaches _3 micro cells_ ahead.",
            "踩上踏板时","沿箭头方向轻推踏板上的生物。_潜行_通过可避免触发。",
            "Gives a short push in the direction of the arrow. _Sneak_ to cross without firing.","When stepped on")
        part(MicroPartDef.SPRAY_RING,"微型分段水环","Micro Segmented Spray Ring",
            "从顶部进液。在下方 _2 微格_处，沿四周摆放八个地漏。",
            "Feed fluid from above. Fit eight return drains around the centre, _2 micro cells_ below.",
            "接收红石信号时","喷口每隔 _12 刻_顺时针轮换。信号越强，开启的喷口越多。强度为 _15_ 时整圈喷水。",
            "The opening turns clockwise every _12 ticks_. Stronger signals open more nozzles. At _15_ all eight spray.","When powered by redstone")
        part(MicroPartDef.DIVING_PLATFORM,"微型液压跳台","Micro Hydraulic Diving Platform",
            "从下方接入_微型铜水管_。每次起跳消耗 _125 mB 水_。",
            "Connect a _Micro Copper Pipe_ below. Each jump uses _125 mB of water_.",
            "站在跳台上时","待跳台蓄满水，按 _Shift_ 进入，再按一次退出。按住 _W_ 蓄力，松开后沿箭头方向起跳。",
            "Once the tank is full, press _Shift_ to enter or exit. Hold _W_ to charge and release it to jump along the arrow.","While standing on the platform")
        part(MicroPartDef.LIFT_PLATFORM,"微型升降浮台","Micro Hydraulic Float",
            "从下方注入 _125 mB 水_。在前方低一微格处放置_微型回水地漏_。",
            "Supply _125 mB of water_ from below. Place a _Micro Return Drain_ one cell ahead and one cell lower.",
            "蓄满水时","浮台升起，停留 _1 秒_ 后回落，将水喷向地漏。",
            "Rises and holds for _1 second_. Sprays water towards the drain as the deck lowers.","When full")
        part(MicroPartDef.SWEEPER_JET,"微型扫水转臂","Micro Sweeper Jet",
            "将转臂装在水面上方的底层中央微格。从下方接入_微型铜水管_。",
            "Fit the jet in the bottom centre cell just above the pool. Connect a _Micro Copper Pipe_ from below.",
            "接通水源时","水柱贴着水面旋转，将_弹跳沙滩球_向外推。输入_红石信号_可使转臂反转。",
            "A low stream sweeps _Bouncing Beach Balls_ outwards. Apply a _redstone signal_ to reverse the sweep.","When supplied with water")
        part(MicroPartDef.WATER_CANNON,"微型水炮","Micro Water Cannon",
            "装在水面上方的_顶层中央微格_。从下方接入_微型铜水管_，蓄满 _100 mB 水_。",
            "Fit the _top middle cell_ above the pool. Supply _100 mB of water_ through a _Micro Copper Pipe_ below.",
            "空手右击时","将前方 _2 格_处的球推远。通电后，水柱可命中前方 _3 格_、高 _1 格_处的_黄铜射水靶_。",
            "Pushes a ball placed _2 blocks_ ahead. Apply redstone to hit a _Brass Splash Target_ placed _3 blocks_ ahead and _1 block_ up.","When right-clicked empty-handed")
        part(MicroPartDef.BUBBLE_LIFT,"微型上浮喷口","Micro Bubble Lift",
            "装在池底_顶层微格_，从下方供水。在所在方块的侧面接上_齿轮_或_传动杆_。",
            "Fit a _top cell_ of the pool floor. Supply water from below and drive the side of the host with a _Cogwheel_ or _Shaft_.",
            "接入动力后","向上方的_水源_持续喷出气泡，将弹跳沙滩球托到水面。反转动力或输入_红石信号_可改变送球方向。",
            "Continuously blows bubbles into the _water sources_ above, lifting Bouncing Beach Balls. Reverse rotation or apply _redstone power_ to change the exit direction.","When driven")
        part(MicroPartDef.MOORING_JET,"微型泊艇喷口","Micro Mooring Jet",
            "装在岸边的_顶层中央微格_，从下方供水。喷口正前方 _1 格_处需有水源。",
            "Fit the _top centre cell_ on the bank. Feed water from below and leave a source _1 block_ ahead.",
            "弹跳沙滩球靠近泊位时","蓄足 _40 mB 水_后自动接住球，_1.5 秒_后送出。空手右击喷口或接通红石可提前放行。",
            "With _40 mB of water_ ready, catches the ball automatically. Releases it after _1.5 seconds_. Right-click with a free hand or apply redstone power to release it early.","When a Bouncing Beach Ball nears the berth")
        part(MicroPartDef.WAVE_MAKER,"微型造浪机","Micro Wave Maker",
            "装在池壁_最上层_、朝向水池一侧的_正中微格_。从下方注水或承接落水。",
            "Fit the _top middle cell_ of the pool-facing side. Supply water from below or catch a falling stream.",
            "空手右击或收到红石脉冲时","推动_弹跳沙滩球_。每 _125 mB 水_可让浪头前进 _2 格_，最远 _4 格_。补足水即可再次造浪。",
            "Pushes _Bouncing Beach Balls_ up to _4 blocks_. Each _125 mB of water_ adds _2 blocks_. Send another wave as soon as enough water is available.","When right-clicked empty-handed or pulsed with redstone")
        part(MicroPartDef.POLO_GOAL,"微型水球门","Micro Water Polo Goal",
            "将球门悬在_水源上方一格_的顶层中央微格。从上方注入 _100 mB 水_。",
            "Hang the goal in the _top centre cell_ one block above a _water source_. Supply _100 mB of water_ from above.",
            "沙滩球从正面越线时","鸣哨并发出_红石脉冲_。水流将_弹跳沙滩球_推回约 _3 格_。",
            "Sounds the whistle and emits a _redstone pulse_. The jet returns the _Bouncing Beach Ball_ about _3 blocks_.","When a ball crosses from the front")
        part(MicroPartDef.WHIRLPOOL_JET,"微型水池旋流器","Micro Whirlpool Jet",
            "从下方供水。喷出的水落在_水源_上时，附近的_弹跳沙滩球_会绕着旋流器打转。",
            "Feed water from below. When the jet hits a _water source_, nearby _Bouncing Beach Balls_ circle the inlet.",
            "收到红石信号时","切换喷口，使沙滩球_逆时针_转动。",
            "Switches outlets to carry the ball _counterclockwise_.","When powered by redstone")
        part(MicroPartDef.BALL_SPOUT,"微型水力发球器","Micro Ball Spout",
            "从下方注入 _125 mB 水_。手持_弹跳沙滩球_右击发球器，可将球放在水面上。",
            "Supply _125 mB of water_ from below. Right-click the spout with a _Bouncing Beach Ball_ to float it on the water.",
            "用水枪击中背面的压板时","击中_蓝色_一侧将球传出 _3 格_，击中_橙色_一侧将球高抛 _5 格_。",
            "Hit _blue_ to pass the ball _3 blocks_, or _orange_ to lob it _5 blocks_.","When the rear plate is hit with a water blaster")
    }
}
