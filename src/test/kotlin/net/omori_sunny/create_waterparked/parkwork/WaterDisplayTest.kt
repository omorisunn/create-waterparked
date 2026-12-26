package net.omori_sunny.create_waterparked.parkwork

import com.google.gson.stream.JsonReader
import net.minecraft.ChatFormatting
import net.omori_sunny.create_waterparked.content.micro.MicroTranslations
import net.omori_sunny.create_waterparked.content.park.WaterGauges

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

    @JvmStatic fun main(args: Array<String>) {
        BucketSheetTest.run()
        val zh = language("zh_cn",MicroTranslations.zhCN)
        val en = language("en_us",MicroTranslations.enUS)
        check(zh.keys == en.keys)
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
