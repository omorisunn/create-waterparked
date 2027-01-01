package net.omori_sunny.create_waterparked.parkwork

import com.google.gson.stream.JsonReader
import net.minecraft.ChatFormatting
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.parkwork.BucketSheet
import net.omori_sunny.create_waterparked.client.parkwork.grid
import net.omori_sunny.create_waterparked.client.water.render.WaterFlecks
import net.omori_sunny.create_waterparked.content.micro.MicroTranslations
import net.omori_sunny.create_waterparked.content.park.WaterGauges
import net.omori_sunny.create_waterparked.content.parkwork.ParkworkFlow
import net.omori_sunny.create_waterparked.content.parkwork.WorkKind
import net.omori_sunny.create_waterparked.content.parkwork.WorkSize
import net.omori_sunny.create_waterparked.content.parkwork.WorkSpec
import kotlin.math.abs

object WaterDisplayTest {
    private fun language(id: String, micro: Map<String,String>): Map<String,String> {
        val path = "/assets/create_waterparked/lang/$id.json"
        val keys = mutableMapOf<String,String>()
        JsonReader(checkNotNull(javaClass.getResourceAsStream(path)).reader()).use { reader ->
            reader.beginObject()
            while (reader.hasNext()) {
                val name = reader.nextName()
                val text = reader.nextString()
                check(keys.put(name,text) == null) { "$id: duplicate $name" }
                if (name.startsWith("item.") && ".tooltip." in name)
                    check(text.isNotBlank() && text.count { it == '_' } % 2 == 0 && "__" !in text) { "$id: $name" }
            }
            reader.endObject()
        }
        for ((key,text) in micro) check(keys[key] == text) { "$id: $key differs from MicroTranslations" }
        for (key in keys.keys.filter { it.endsWith(".tooltip.summary") }) {
            val prefix = key.removeSuffix("summary")
            check(prefix+"condition" in keys && prefix+"behaviour" in keys) { "$id: incomplete $prefix" }
        }
        return keys
    }

    private fun curtainGrid() {
        val base=0xcc44c8f6.toInt()
        val layer=WaterFlecks.Curtain(0,1599.75)
        for (size in WorkSize.entries) {
            val spec=WorkSpec(WorkKind.TIPPING_BUCKET,size)
            val stops=IntArray(spec.jets.size) { -10241+it*237 }
            val last=DoubleArray(stops.size) { Double.NaN }
            val width=spec.jets.first().width*stops.size/16
            var wraps=0; var peaks=0; var lip=false
            BucketSheet.parkwork(spec,Direction.NORTH,-90.0,.45,stops,1599.75,BucketSheet.TimedSink {
                a,b,c,d,v0,v1,u0,u1,t0,t1 ->
                val lane=(u0*stops.size+.5).toInt()
                if (!last[lane].isNaN()) check(abs(t0-last[lane])<1e-9)
                check(t1>=t0); last[lane]=t1
                if (t0==.0) lip=true
                if (v0==.0 && t0>.0) wraps++
                val x0=(u0-.5)*width; val x1=(u1-.5)*width
                layer.grid(a,b,c,d,v0,v1,u0,u1,x0,x1,t0,t1,base,3.0,false,false) { p,u,v,tint,back ->
                    check(!back && u in .0..1.0 && v in .0..1.0000001)
                    if (tint!=base) peaks++
                    if (p==a) check(tint==layer.tint(base,x0,t0,WaterFlecks.fallSpeed(3.0,t0)))
                    if (p==c) check(tint==layer.tint(base,x1,t1,WaterFlecks.fallSpeed(3.0,t1)))
                }
            })
            for (i in stops.indices) check(last[i]==abs(stops[i])/ParkworkFlow.STEPS/16)
            check(wraps>0 && peaks>0 && lip)
        }
        // Simulate two adjacent microcells. The cutout back face must reuse each front tint.
        val seen=mutableMapOf<Vec3,Int>()
        var shared=0
        for (cell in -1..0) {
            val x=cell.toDouble()
            WaterFlecks.Curtain(cell,1599.75).grid(Vec3(x,.0,.0),Vec3(x+1,.0,.0),Vec3(x+1,-1.0,.0),Vec3(x,-1.0,.0),
                .0,1.0,.0,1.0,.0,1.0,.0,1.0,base,.0,true,true) { p,_,_,tint,back ->
                if (back) check(seen[p]==tint)
                if (cell==0 && p.x==.0) { check(seen[p]==tint); shared++ }
                seen[p]=tint
            }
        }
        check(shared>0 && seen.size==17*33)
        println("PASS: timed bucket grids, UV cuts, clipped flight, micro joins and reverse faces")
    }

    @JvmStatic fun main(args: Array<String>) {
        BucketSheetTest.run()
        JetMeshTest.run()
        curtainGrid()
        val zh = language("zh_cn",MicroTranslations.zhCN)
        val en = language("en_us",MicroTranslations.enUS)
        check(zh.keys == en.keys)
        FixtureAssetsTest.run(zh)
        val placeholder = Regex("%(?:[0-9]+[$])?[a-zA-Z%]")
        fun placeholders(text: String) = placeholder.findAll(text).map { it.value }.toList()
        for ((key,text) in zh) check(placeholders(text) == placeholders(en.getValue(key))) { key }
        val bar="|".repeat(22)
        for (amount in listOf(-1,0,1,25,500,975,999,1000,1001)) for (held in listOf(0,1,4,10,19,20,60)) {
            val both=WaterGauges.blaster(amount,held)
            check(both.string == "$bar  $bar")
            val runs=both.toFlatList()
            fun count(color: ChatFormatting) = runs.filter { it.style.color?.value==color.color }.sumOf { it.string.length }
            val water=count(ChatFormatting.AQUA); val pressure=count(ChatFormatting.GOLD)
            check(water == when { amount <= 0 -> 0; amount >= 1000 -> 22; amount == 500 -> 11; else -> water.coerceIn(1,21) })
            check(pressure == when { held == 0 -> 0; held >= 20 -> 22; held == 10 -> 11; else -> pressure.coerceIn(1,21) })
            check(count(ChatFormatting.DARK_GRAY) == 44-water-pressure)
        }
        println("PASS: ${zh.size} bilingual keys, micro descriptions, text-free water and pressure bars")
    }
}
