package net.omori_sunny.create_waterparked.attachment

import net.omori_sunny.create_waterparked.content.MachineResourceChecks.ASSET
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.DATA
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.MOD
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.fittedModel
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.image
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.json
import net.omori_sunny.create_waterparked.content.attachment.refill.RefillSize
import org.junit.jupiter.api.Test
import kotlin.math.abs

class RefillTest {
    @Test fun seatsTakeTurnsUntilAllRequestsOrTankAreEmpty() {
        // Independent reference: one mB per seat per turn, skipping full guns.
        fun reference(water: Int, needs: IntArray): IntArray {
            val given = IntArray(needs.size)
            var left = minOf(water, needs.sum())
            while (left > 0) for (seat in needs.indices) {
                if (left > 0 && given[seat] < needs[seat]) {
                    given[seat]++
                    left--
                }
            }
            return given
        }
        for (seats in 0..4) for (mask in 0 until (1 shl (3 * seats))) {
            val needs = IntArray(seats) { (mask shr (it * 3)) and 7 }
            for (water in 0..needs.sum()+1) {
                val split = RefillSize.distribute(water, needs)
                check(split.contentEquals(reference(water, needs))) { "$water: ${needs.toList()} -> ${split.toList()}" }
            }
        }
        for (size in RefillSize.entries) {
            val needs = intArrayOf(7, size.quota, size.quota / 2, size.quota)
            for (water in 0..size.capacity)
                check(RefillSize.distribute(water, needs).contentEquals(reference(water, needs)))
        }
    }

    @Test fun tankAndComparator() {
        check(RefillSize.entries.size == 4)
        for (size in RefillSize.entries) {
            check(RefillSize.byId(size.id) == size && RefillSize.byId(size.id + "_attachment") == null)
            check(size.quota * 4 <= size.capacity && size.rinseCost == 25 * size.outlets)
            check(size.signal(Int.MIN_VALUE) == 0 && size.signal(Int.MAX_VALUE) == 15)
            check(size.signal(0) == 0 && size.signal(1) == 1)
            check(size.signal(size.capacity - 1) == 14 && size.signal(size.capacity) == 15)
            check((0..size.capacity).map(size::signal).distinct() == (0..15).toList())
            check((0 until size.capacity).all { size.signal(it+1) >= size.signal(it) })
        }
    }

    @Test fun recipeChainLootTagsAndTips() {
        val blocks = RefillSize.entries.map { it.id + "_attachment" }
        val ids = blocks.map { "$MOD:$it" }
        val unlock = json("$DATA/advancement/recipes/redstone/slide_refills.json")
        check(unlock.getAsJsonObject("rewards").getAsJsonArray("recipes").map { it.asString } == ids)
        for (kind in listOf("block", "item"))
            check(json("$DATA/tags/$kind/slide_refills.json").getAsJsonArray("values").map { it.asString } == ids)
        check(json("/data/minecraft/tags/block/mineable/pickaxe.json").getAsJsonArray("values")
            .count { it.asString == "#$MOD:slide_refills" } == 1)
        for ((i, block) in blocks.withIndex()) {
            val recipe = json("$DATA/recipe/$block.json")
            val result = recipe.getAsJsonObject("result")
            check(result["id"].asString == ids[i] && result["count"].asInt == 1)
            val prior = ids.getOrNull(i-1) ?: "$MOD:waterslide_track"
            check(recipe.getAsJsonArray("ingredients").count { it.asJsonObject["item"].asString == prior } == 1)
            val loot = json("$DATA/loot_table/blocks/$block.json").getAsJsonArray("pools").single().asJsonObject
            check(loot.getAsJsonArray("entries").single().asJsonObject["name"].asString == ids[i])
        }
        for (locale in listOf("en_us", "zh_cn")) {
            val text = json("$ASSET/lang/$locale.json")
            fun get(key: String) = checkNotNull(text[key]?.asString?.takeIf { it.isNotBlank() }) { "$locale $key" }
            for ((i, block) in blocks.withIndex()) {
                val size = RefillSize.entries[i]
                check(get("block.$MOD.$block") == get("item.$MOD.$block"))
                val prefix = "item.$MOD.$block.tooltip"
                val summary = get("$prefix.summary").replace(",", "")
                check(size.quota.toString() in summary && size.capacity.toString() in summary)
                get("$prefix.condition")
                check(size.rinseCost.toString() in get("$prefix.behaviour"))
            }
            for (slot in listOf("header", "text_1", "text_2", "text_3", "text_4"))
                get("$MOD.ponder.slide_refill_ponder_0.$slot")
            for (key in listOf("stored", "supply", "rinse", "locked")) get("$MOD.refill.$key")
        }
    }

    @Test fun sprayOriginsAndPixelGrid() {
        image("block/slide_refill/manifold", 32)
        check(fittedModel("slide_refill/housing").size == 3)
        for (size in RefillSize.entries) {
            val id = size.id + "_attachment"
            image("block/$id")
            val state = json("$ASSET/blockstates/$id.json").getAsJsonObject("variants")
            check(state.keySet() == setOf("axis=x", "axis=y", "axis=z"))
            check(state.entrySet().all { it.value.asJsonObject["model"].asString == "$MOD:block/$id/block" })
            val head = json("$ASSET/models/block/$id/nozzle.json")
            check(json("$ASSET/models/item/$id.json")["parent"].asString == "$MOD:block/$id/nozzle")
            val texture = head.getAsJsonObject("textures")["face"].asString
            check(texture == "$MOD:block/slide_refill/manifold")
            val density = if (size == RefillSize.MICRO) 2.0 else 1.0
            val outlets = mutableListOf<Double>()
            for (part in head.getAsJsonArray("elements")) {
                val box = part.asJsonObject
                val lo = box.getAsJsonArray("from").map { it.asDouble }
                val hi = box.getAsJsonArray("to").map { it.asDouble }
                check((0..2).all { lo[it] < hi[it] && lo[it] >= -16 && hi[it] <= 32 })
                check((lo+hi).all { it*density%1 == 0.0 })
                if (box["name"].asString.startsWith("Brass outlet")) {
                    check(lo[0]+hi[0] == 16.0 && lo[1] == 0.0 && box.getAsJsonObject("faces").has("down"))
                    outlets.add(((lo[2]+hi[2])*.5-8)/16)
                }
                for ((side, value) in box.getAsJsonObject("faces").entrySet()) {
                    val face = value.asJsonObject
                    check(face["texture"].asString == "#face" && !face.has("rotation"))
                    val px = face.getAsJsonArray("uv").map { it.asDouble * 2 }
                    check(px.size == 4 && px.all { it in .0..32.0 && it%1 == 0.0 })
                    val u = if (side == "east" || side == "west") 2 else 0
                    val v = if (side == "up" || side == "down") 2 else 1
                    check(abs(px[2]-px[0]) == (hi[u]-lo[u])*density)
                    check(abs(px[3]-px[1]) == (hi[v]-lo[v])*density)
                }
            }
            check(outlets == List(size.outlets, size::outlet))
        }
    }
}
