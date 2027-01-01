package net.omori_sunny.create_waterparked.content.food

import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson
import net.omori_sunny.create_waterparked.content.MachineResourceChecks
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.ASSET
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.MOD
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.image
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.json

object ShaverResourcesTest {
    private const val BLOCK = "brass_ice_shaver"
    private const val PREFIX = "$MOD:block/ice/"

    private fun models() {
        val parts = json("$ASSET/blockstates/$BLOCK.json").getAsJsonArray("multipart").map { it.asJsonObject }
        val trays = listOf("empty", "loaded") + Flavour.entries.map { it.key }
        val names = mutableSetOf<String>()
        for ((turns, facing) in listOf("north", "east", "south", "west").withIndex()) {
            for (power in listOf(false, true)) for (tray in trays) {
                val state = mapOf("facing" to facing, "powered" to power.toString(), "tray" to tray)
                val selected = parts.filter { part ->
                    part.getAsJsonObject("when").entrySet().all { (key, match) -> state[key] == match.asString }
                }.map { it.getAsJsonObject("apply") }
                val expected = listOf(BLOCK, if (power) "brake_on" else "brake_off") +
                    if (tray == "empty") emptyList() else listOf(tray)
                check(selected.all { it["y"].asInt == 90 * turns }) { "Rotation of $state" }
                check(selected.map { it["model"].asString }.sorted() == expected.map { PREFIX + it }.sorted()) { state }
                names.addAll(expected)
            }
        }
        val textures = mutableSetOf<String>()
        for (name in names) {
            val model = json("$ASSET/models/block/ice/$name.json")
            val palette = model.getAsJsonObject("textures")
            for ((_, path) in palette.entrySet()) {
                if (path.asString.startsWith("#")) check(palette.has(path.asString.drop(1)))
                else {
                    check(path.asString.startsWith("$MOD:block/pool/ice/"))
                    textures.add(path.asString.removePrefix("$MOD:"))
                }
            }
            val elements = model.getAsJsonArray("elements")
            check(elements.size() > 0)
            for (element in elements) {
                val box = element.asJsonObject
                for (i in 0 until 3) {
                    val low = box.getAsJsonArray("from")[i].asDouble
                    val high = box.getAsJsonArray("to")[i].asDouble
                    check(low >= 0.0 && low < high && high <= 16.0) { "$name element $box" }
                }
                for ((_, face) in box.getAsJsonObject("faces").entrySet()) {
                    val ref = face.asJsonObject["texture"].asString
                    check(ref.startsWith("#") && palette.has(ref.drop(1))) { "$name $ref" }
                }
            }
        }
        textures.forEach(::image)
        check(json("$ASSET/models/item/$BLOCK.json")["parent"].asString == PREFIX + BLOCK)
        for (kind in Flavour.entries) {
            val cone = kind.key + "_snow_cone"
            check(json("$ASSET/models/item/$cone.json").getAsJsonObject("textures")["layer0"].asString == "$MOD:item/$cone")
            image("item/$cone")
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        models()
        MachineResourceChecks.survival(BLOCK, "minecraft:glass", "create:mechanical_saw")
        MachineResourceChecks.language(BLOCK, Lesson.D13, Flavour.entries.map { it.key + "_snow_cone" }) { phrase ->
            check(phrase("block.$MOD.$BLOCK.stock").count { it == '%' } == 6)
        }
        println("PASS: 40 shaver states, overlays, rotations, three cones, survival recipe and bilingual instructions")
    }
}
