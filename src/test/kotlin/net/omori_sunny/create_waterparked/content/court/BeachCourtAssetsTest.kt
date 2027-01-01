package net.omori_sunny.create_waterparked.content.court

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson
import javax.imageio.ImageIO

/** Validate the generated cases alongside the editable artwork and item models. */
object BeachCourtAssetsTest {
    private const val MOD = "create_waterparked"
    private const val ROOT = "/assets/$MOD"
    private const val DATA = "/data/$MOD"
    private const val COUNTER = "brass_rally_counter"
    private val sides = listOf("north", "east", "south", "west")
    private val targets = listOf("red", "cyan", "yellow").map { "${it}_beach_target" }
    private val blocks = targets + listOf("beach_net", COUNTER)
    private fun stream(path: String) = checkNotNull(javaClass.getResourceAsStream(path)) { path }
    private fun json(path: String): JsonObject = stream("$path.json").bufferedReader().use {
        JsonParser.parseReader(it).asJsonObject
    }
    private fun pixels(id: String): List<Int> {
        val image = stream("$ROOT/textures/block/pool/court/$id.png").use { ImageIO.read(it) }
        check(image.width == 16 && image.height == 16)
        return List(256) { i -> image.getRGB(i % 16, i / 16) }
    }

    private fun cabinet(id: String, property: String, faces: Map<String, String>) {
        val variants = json("$ROOT/blockstates/$id").getAsJsonObject("variants")
        check(variants.size() == 4 * faces.size)
        val fronts = mutableSetOf<List<Int>>()
        for ((value, art) in faces) {
            val texture = pixels(art)
            check(texture.all { it ushr 24 == 255 } && fronts.add(texture)) { "Missing or duplicate face $art" }
            val names = sides.mapIndexed { i, side ->
                val variant = variants.getAsJsonObject("facing=$side,$property=$value")
                check(variant["y"].asInt == i * 90)
                variant["model"].asString.removePrefix("$MOD:")
            }
            check(names.distinct().size == 1)
            val model = json("$ROOT/models/${names.first()}")
            check(model["parent"].asString == "minecraft:block/orientable")
            val textures = model.getAsJsonObject("textures")
            check(textures["front"].asString == "$MOD:block/pool/court/$art")
            check(textures["top"].asString == "$MOD:block/pool/court/inlay")
            check(textures["side"].asString == "$MOD:block/pool/court/vents")
        }
        check(json("$ROOT/models/item/$id")["parent"].asString == "$MOD:block/$id")
    }

    private fun buildKit() {
        cabinet(COUNTER, "points", (0..15).associate { it.toString() to "points_$it" })
        targets.forEach { name ->
            val color = name.substringBefore('_')
            cabinet(name, "triggered", mapOf("false" to "${color}_target", "true" to "${color}_hit"))
        }
        check(pixels("vents") != pixels("inlay"))
        val net = json("$ROOT/blockstates/beach_net").getAsJsonArray("multipart")
        check(net.size() == 5 && !net.first().asJsonObject.has("when"))
        for ((i, side) in sides.withIndex()) {
            val strand = net[i+1].asJsonObject
            check(strand.getAsJsonObject("when")[side].asBoolean)
            check(strand.getAsJsonObject("apply")["y"].asInt == i * 90)
        }
        for (model in listOf("item/beach_net", "block/court/net_post", "block/court/net_panel")) {
            val parts = json("$ROOT/models/$model")
            check(parts["render_type"].asString == "minecraft:cutout")
            check(parts.getAsJsonArray("elements").size() > 0)
        }
        check(pixels("net").any { it ushr 24 == 0 })
        check(pixels("post").all { it ushr 24 == 255 })
        check(pixels("paddle").any { it ushr 24 > 0 })
        check(json("$ROOT/models/item/beach_paddle")["parent"].asString == "minecraft:item/handheld")
    }

    private fun survival() {
        val mining = json("/data/minecraft/tags/block/mineable/pickaxe").getAsJsonArray("values").map { it.asString }
        for (id in blocks) {
            val table = json("$DATA/loot_table/blocks/$id").getAsJsonArray("pools").single().asJsonObject
            check(table.getAsJsonArray("entries").single().asJsonObject["name"].asString == "$MOD:$id")
            if (id != "beach_net") check("$MOD:$id" in mining)
        }
        for (id in blocks + "beach_paddle") {
            val recipe = json("$DATA/recipe/$id")
            val result = recipe.getAsJsonObject("result")
            check(result["id"].asString == "$MOD:$id")
            check(result["count"].asInt == if (id == "beach_net") 6 else 1)
            val symbols = recipe.getAsJsonArray("pattern").flatMap { it.asString.map(Char::toString) }.toSet() - " "
            check(symbols == recipe.getAsJsonObject("key").keySet())
            val award = when (id) {
                in targets -> "building_blocks/beach_targets"
                "beach_paddle" -> "tools/beach_paddle"
                else -> "building_blocks/$id"
            }
            val rewards = json("$DATA/advancement/recipes/$award").getAsJsonObject("rewards")
            check(rewards.getAsJsonArray("recipes").any { it.asString == "$MOD:$id" })
        }
    }

    private fun captions() {
        for (locale in listOf("en_us", "zh_cn")) {
            val lang = json("$ROOT/lang/$locale")
            fun text(key: String) = checkNotNull(lang[key]) { key }.asString.also { check(it.isNotBlank()) }
            for (block in blocks) text("block.$MOD.$block")
            check(text("block.$MOD.$COUNTER.score").split("%s").size == 2)
            text("item.$MOD.beach_paddle")
            for (kit in listOf(COUNTER, "beach_paddle", "beach_target", "beach_net"))
                for (field in listOf("summary", "condition", "behaviour"))
                    check(text("item.$MOD.$kit.tooltip.$field").count { it == '_' } % 2 == 0)
            val lesson = Lesson.D10
            val prefix = "$MOD.ponder.${lesson.key}."
            val title = text("${prefix}header")
            val captions = lesson.captions.indices.map { text("${prefix}text_${it+1}") }
            if (locale == "en_us") check(title == lesson.title && captions == lesson.captions.toList())
            else check(captions.all { caption -> caption.any { it in '\u4e00'..'\u9fff' } })
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        buildKit()
        survival()
        captions()
        println("PASS beach court: 16 scores, 3 targets, connected net, recipes, loot and two Ponder languages")
    }
}
