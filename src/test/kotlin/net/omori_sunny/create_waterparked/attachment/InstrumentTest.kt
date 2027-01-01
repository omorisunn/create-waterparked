package net.omori_sunny.create_waterparked.attachment

import net.omori_sunny.create_waterparked.content.attachment.station.Instrument
import net.omori_sunny.create_waterparked.content.attachment.station.StationRules
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.ASSET
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.DATA
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.MOD
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.image
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.json
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.random.Random

class InstrumentTest {
    @Test fun readings() {
        check(StationRules.speed(11.96) == 120)
        check(StationRules.speed(Double.NaN) == 0 && StationRules.speed(-.1) == 0)
        check(StationRules.speed(Double.MAX_VALUE) == 9999)
        for (instrument in Instrument.entries) {
            var setting = instrument.default
            val values = mutableSetOf<Int>()
            repeat(instrument.choices.size) {
                check(values.add(setting))
                for (reading in -1..instrument.maxReading(setting) + 1) check(instrument.signal(reading) in 0..15)
                setting = instrument.next(setting)
            }
            check(values == instrument.choices.toSet() && setting == instrument.default)
            check(instrument.checked(Int.MIN_VALUE) == instrument.default)
        }
        for (cap in listOf(2, 4)) for (n in 0..cap) {
            val outputs = Instrument.MANIFEST.choices.filter { StationRules.matches(it, n, cap) }
            check(outputs == when (n) {
                0 -> listOf(0, 1)
                cap -> listOf(0, 2, 3)
                else -> listOf(0, 2, 4)
            })
        }
    }

    @Test fun motion() {
        for (dir in listOf(-1.0, 1.0)) {
            check(StationRules.crosses(-dir, .0, .0))
            check(!StationRules.crosses(.0, dir, .0))
            check(!StationRules.crosses(.0, .0, .0))
            check(!StationRules.crosses(-dir, Double.NaN, .0))
        }
        check(StationRules.reduction(-64f) == 50)
        check(StationRules.reduction(256f) == 80)
        check(StationRules.reduction(Float.NaN) == 0)
        val random = Random(291224)
        repeat(50_000) {
            val distance = random.nextDouble(.001, 15.0)
            val from = random.nextDouble(-12.0, 12.0)
            val width = random.nextInt(1, 5).toDouble()
            val loss = random.nextInt(0, 81)
            val scale = StationRules.brakeScale(from, from + distance, width, loss)
            val reverse = StationRules.brakeScale(-from, -from - distance, width, loss)
            check(scale == reverse && scale in .199999..1.0)
            // Time spent inside the brake is metered at the reduced speed. Outside, it is 1:1.
            val travelled = distance * scale
            val inside = maxOf(.0, minOf(width, from + travelled) - maxOf(-width, from))
            check(abs(travelled - inside + inside / (1.0 - loss * .01) - distance) < 1e-10)
        }
    }

    @Test fun inventory() {
        val ids = Instrument.entries.map { "$MOD:${it.blockId}" }
        val unlocks = json("$DATA/advancement/recipes/redstone/slide_instruments.json")
        check(unlocks.getAsJsonObject("rewards").getAsJsonArray("recipes").map { it.asString } == ids)
        for (kind in listOf("block", "item"))
            check(json("$DATA/tags/$kind/slide_instruments.json").getAsJsonArray("values").map { it.asString } == ids)
        for (kind in Instrument.entries) {
            val block = kind.blockId
            val id = kind.id
            check(json("$DATA/recipe/$block.json").getAsJsonObject("result")["id"].asString == "$MOD:$block")
            val pool = json("$DATA/loot_table/blocks/$block.json").getAsJsonArray("pools").single().asJsonObject
            check(pool.getAsJsonArray("entries").single().asJsonObject["name"].asString == "$MOD:$block")
            val variants = json("$ASSET/blockstates/$block.json").getAsJsonObject("variants")
            for (axis in "xyz") for (power in listOf(false, true)) {
                val modelId = id + if (power) "_on" else ""
                val model = variants.getAsJsonObject("axis=$axis,powered=$power")["model"].asString
                check(model == "$MOD:block/instrument/$modelId")
                val layer = json("$ASSET/models/block/instrument/$modelId.json")
                check(layer["textures"].asJsonObject["face"].asString == model)
                image("block/instrument/$modelId")
            }
            val item = json("$ASSET/models/item/$block.json")
            check(item["loader"].asString == "neoforge:composite")
            val children = item.getAsJsonObject("children")
            check(children.getAsJsonObject("housing")["parent"].asString == "$MOD:block/instrument/$id")
            check(children.getAsJsonObject("axle")["parent"].asString == "$MOD:block/instrument/axle")
            check(children.size() == if (kind == Instrument.DIVIDER) 4 else 3)
            image("block/instrument/${id}_band")
            for (lang in listOf("zh_cn", "en_us")) {
                val text = json("$ASSET/lang/$lang.json")
                fun phrase(k: String) = check(!text[k]?.asString.isNullOrBlank()) { k }
                phrase("block.$MOD.$block")
                for (section in listOf("summary", "condition", "behaviour")) phrase("item.$MOD.$block.tooltip.$section")
                if (kind != Instrument.BELL) {
                    phrase("$MOD.station.$id.reading")
                    phrase("$MOD.display_source.${id}_reading")
                }
                if (kind == Instrument.MANIFEST || kind == Instrument.BELL)
                    kind.choices.forEach { phrase("$MOD.station.$id.choice.$it") }
                else phrase("$MOD.station.$id.setting")
            }
        }
    }
}
