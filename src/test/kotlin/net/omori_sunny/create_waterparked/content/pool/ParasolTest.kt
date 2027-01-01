package net.omori_sunny.create_waterparked.content.pool

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson
import javax.imageio.ImageIO

object ParasolTest {
    private const val MOD = "create_waterparked"
    private const val STAND = "brass_parasol_stand"
    private const val PART = "parasol_part"
    private const val ASSETS = "/assets/$MOD"
    private const val DATA = "/data/$MOD"
    private val colors = listOf("cyan", "red", "yellow")

    private fun json(path: String): JsonObject = checkNotNull(javaClass.getResourceAsStream(path)) { path }
        .bufferedReader().use { JsonParser.parseReader(it).asJsonObject }

    private fun parts() {
        val expected = mapOf(ParasolMode.EMPTY to 0, ParasolMode.FOLDED to 2, ParasolMode.OPEN to 10,
            ParasolMode.PAUSED to 2)
        for ((mode, count) in expected) {
            val parts = ParasolPiece.entries.filter { it.inMode(mode) == it }
            check(parts.size == count)
            check(parts.map { Triple(it.dx, it.height, it.dz) }.distinct().size == count)
            check(parts.all { it.dx in -1..1 && it.dz in -1..1 && it.height in 1..2 })
            check(parts.count { it.outer } == if (mode == ParasolMode.OPEN) 8 else 0)
        }
    }

    private fun models() {
        val feet = json("$ASSETS/blockstates/$STAND.json").getAsJsonObject("variants")
        val cloth = json("$ASSETS/blockstates/$PART.json").getAsJsonObject("variants")
        val sides = listOf("north", "east", "south", "west")
        val corners = listOf("north_east", "south_east", "south_west", "north_west")
        val models = mutableSetOf<String>()
        check(feet.size() == colors.size && cloth.size() == colors.size * ParasolPiece.entries.size)
        for (color in colors) {
            fun variant(data: JsonObject, key: String, shape: String, turn: Int = 0) {
                val variant = checkNotNull(data[key]) { key }.asJsonObject
                val name = "${color}_$shape"
                check(variant["model"].asString == "$MOD:block/parasol/$name")
                check((variant["y"]?.asInt ?: 0) == turn)
                val model = json("$ASSETS/models/block/parasol/$name.json")
                check(model["parent"].asString == "$MOD:block/parasol/$shape")
                check(model.getAsJsonObject("textures")["fabric"].asString == "$MOD:block/pool/parasol/$color")
                models += shape
            }
            variant(feet, "trim=$color", "foot")
            for (piece in ParasolPiece.entries) {
                val name = piece.getSerializedName()
                val key = "piece=$name,trim=$color"
                when (name) {
                    in sides -> variant(cloth, key, "side", sides.indexOf(name) * 90)
                    in corners -> variant(cloth, key, "corner", corners.indexOf(name) * 90)
                    else -> variant(cloth, key, name)
                }
            }
            val png = checkNotNull(javaClass.getResourceAsStream("$ASSETS/textures/block/pool/parasol/$color.png"))
                .use { ImageIO.read(it) }
            check(png.width == 128 && png.height == 128)
        }
        for (shape in models) {
            val geometry = json("$ASSETS/models/block/parasol/$shape.json")
            val elements = geometry.getAsJsonArray("elements")
            check(elements.size() in 1..48)
            for (part in elements.map { it.asJsonObject }) {
                val from = part.getAsJsonArray("from")
                val to = part.getAsJsonArray("to")
                for (i in 0..2) check(from[i].asDouble >= .0 && from[i].asDouble < to[i].asDouble && to[i].asDouble <= 16.0)
                for ((_, face) in part.getAsJsonObject("faces").entrySet()) {
                    check(face.asJsonObject.getAsJsonArray("uv").all { it.asDouble in .0..16.0 })
                    val texture = face.asJsonObject["texture"].asString.removePrefix("#")
                    check(geometry.getAsJsonObject("textures").has(texture))
                }
            }
        }
    }

    private fun survival() {
        val recipe = json("$DATA/recipe/$STAND.json")
        check(recipe.getAsJsonArray("pattern").map { it.asString } == listOf(" S ", "BAB", "TTT"))
        check(recipe.getAsJsonObject("key").getAsJsonObject("B")["item"].asString == "create:brass_sheet")
        check(recipe.getAsJsonObject("result")["id"].asString == "$MOD:$STAND")
        check(json("$DATA/advancement/recipes/building_blocks/$STAND.json").getAsJsonObject("rewards")
            .getAsJsonArray("recipes").single().asString == "$MOD:$STAND")
        val pool = json("$DATA/loot_table/blocks/$STAND.json").getAsJsonArray("pools").single().asJsonObject
        val drop = pool.getAsJsonArray("entries").single().asJsonObject
        check(drop["name"].asString == "$MOD:$STAND")
        val keep = drop.getAsJsonArray("functions").single().asJsonObject
        check(keep["function"].asString == "minecraft:copy_state" && keep.getAsJsonArray("properties").single().asString == "trim")
        check(javaClass.getResource("$DATA/loot_table/blocks/$PART.json") == null)
        check(javaClass.getResource("$ASSETS/models/item/$PART.json") == null)
        for (locale in listOf("en_us", "zh_cn")) {
            val lang = json("$ASSETS/lang/$locale.json")
            fun text(key: String) = checkNotNull(lang[key]) { key }.asString.also { check(it.isNotBlank()) }
            text("block.$MOD.$STAND")
            text("block.$MOD.$PART")
            for (reason in listOf("mount", "single", "occupied", "dyes", "blocked", "bounds", "powered"))
                text("block.$MOD.$STAND.$reason")
            for (line in listOf("summary", "condition", "behaviour")) text("item.$MOD.$STAND.tooltip.$line")
            val lesson = Lesson.D14
            text("$MOD.ponder.${lesson.key}.header")
            for ((i, line) in lesson.captions.withIndex()) {
                val caption = text("$MOD.ponder.${lesson.key}.text_${i + 1}")
                if (locale == "en_us") check(line == caption)
            }
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        parts()
        models()
        survival()
        println("PASS: parasol footprints, 36 model variants, fabric UVs, dry drops and bilingual lesson")
    }
}
