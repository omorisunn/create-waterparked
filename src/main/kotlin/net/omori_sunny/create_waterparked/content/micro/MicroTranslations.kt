package net.omori_sunny.create_waterparked.content.micro

/** Language entries for the two shared lang files, keyed by the actual item ids. */
object MicroTranslations {
    val zhCN: Map<String,String> = entries(true)
    val enUS: Map<String,String> = entries(false)

    private fun entries(zh: Boolean) = buildMap {
        fun text(cn: String, en: String) = if (zh) cn else en
        put("block.create_waterparked.micro_waterpark", text("微型水上乐园", "Micro Waterpark"))
        fun part(def: MicroPartDef, cn: String, en: String, summary: String, english: String,
                 condition: String, action: String, behaviour: String) {
            val key = "item.create_waterparked.${def.itemId}"
            put(key,text(cn,en))
            put("$key.tooltip.summary",text(summary,english))
            put("$key.tooltip.condition",text(condition, "When placed"))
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
    }
}
