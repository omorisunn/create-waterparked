package net.omori_sunny.create_waterparked.content.pool

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson
import javax.imageio.ImageIO

/** Check each visual gate state, the guest-facing text and the complete survival recipe path. */
object EntranceTest {
    private const val MOD = "create_waterparked"
    private const val ASSETS = "/assets/$MOD"
    private const val DATA = "/data/$MOD"
    private const val GATE = "brass_turnstile"
    private const val FLAGS = "pool_pennants"
    private const val PASS = "waterpark_pass"

    private fun json(path: String): JsonObject =
        checkNotNull(javaClass.getResourceAsStream("$path.json")) { path }
            .bufferedReader().use { JsonParser.parseReader(it).asJsonObject }

    private fun image(path: String, size: Int) =
        checkNotNull(javaClass.getResourceAsStream("$ASSETS/textures/$path.png")) { path }.use {
            ImageIO.read(it).also { sprite -> check(sprite.width == size && sprite.height == size) { path } }
        }

    private fun gateModels() {
        val variants = json("$ASSETS/blockstates/$GATE").getAsJsonObject("variants")
        val colors = mutableSetOf<Int>()
        for ((suffix, dial) in mapOf("" to "stop", "_open" to "enter", "_bypass" to "bypass")) {
            val model = json("$ASSETS/models/block/entry/$GATE$suffix")
            check(model.getAsJsonObject("textures")["dial"].asString == "$MOD:block/pool/entry/$dial")
            val light = image("block/pool/entry/$dial", 16)
            check(colors.add(light.getRGB(4, 9))) { "Repeated gate indicator" }
        }
        image("block/pool/entry/turnstile", 32)
        for ((yaw, face) in listOf("north", "east", "south", "west").withIndex()) {
            // Ignore waterlogging and wall adjacency. Each combination must still match exactly one model.
            repeat(16) { mask ->
                val state = mapOf("facing" to face, "open" to (mask and 1 != 0).toString(),
                    "powered" to (mask and 2 != 0).toString(), "in_wall" to (mask and 4 != 0).toString(),
                    "waterlogged" to (mask and 8 != 0).toString())
                val variant = variants.entrySet().single { (pattern, _) -> pattern.split(',').all {
                    state[it.substringBefore('=')] == it.substringAfter('=')
                } }.value.asJsonObject
                val suffix = when (mask and 3) { 1 -> "_open"; 3 -> "_bypass"; else -> "" }
                check(variant["model"].asString == "$MOD:block/entry/$GATE$suffix")
                check(variant["y"].asInt == yaw * 90)
            }
        }
        val flags = json("$ASSETS/blockstates/$FLAGS").getAsJsonObject("variants")
        check(flags.getAsJsonObject("axis=z")["y"].asInt == 90)
        check(flags.getAsJsonObject("axis=x")["model"] == flags.getAsJsonObject("axis=z")["model"])
        check(json("$ASSETS/models/block/entry/$FLAGS")["render_type"].asString == "minecraft:cutout")
        val pennants = image("block/pool/entry/pennants", 16)
        check(pennants.getRGB(0, 0) ushr 24 == 0 && pennants.getRGB(8, 8) ushr 24 == 255)
        check(listOf(2, 8, 13).map { x -> pennants.getRGB(x, 3) }.distinct().size == 3)
        val pass = image("item/$PASS", 16)
        check(pass.getRGB(0, 0) ushr 24 == 0 && pass.getRGB(8, 8) ushr 24 == 255)
    }

    private fun survival() {
        for ((id, count) in mapOf(GATE to 1, FLAGS to 6, PASS to 1)) {
            val item = json("$ASSETS/models/item/$id")
            if (id != PASS) {
                check(item["parent"].asString == "$MOD:block/entry/$id")
                val pool = json("$DATA/loot_table/blocks/$id").getAsJsonArray("pools").single().asJsonObject
                check(pool.getAsJsonArray("entries").single().asJsonObject["name"].asString == "$MOD:$id")
            } else check(item.getAsJsonObject("textures")["layer0"].asString == "$MOD:item/$PASS")
            val result = json("$DATA/recipe/$id").getAsJsonObject("result")
            check(result["id"].asString == "$MOD:$id" && result["count"].asInt == count)
            val group = if (id == PASS) "tools" else "building_blocks"
            val rewards = json("$DATA/advancement/recipes/$group/$id").getAsJsonObject("rewards")
            check(rewards.getAsJsonArray("recipes").single().asString == "$MOD:$id")
        }
    }

    private fun translations() {
        for (locale in listOf("en_us", "zh_cn")) {
            val lang = json("$ASSETS/lang/$locale")
            fun line(key: String) = checkNotNull(lang[key]) { "$locale $key" }.asString.also { check(it.isNotBlank()) }
            for (id in listOf(GATE, FLAGS, PASS)) {
                line(if (id == PASS) "item.$MOD.$id" else "block.$MOD.$id")
                for (suffix in listOf("summary", "condition", "behaviour")) line("item.$MOD.$id.tooltip.$suffix")
            }
            for (status in listOf("pass_required", "opened", "bypass")) line("block.$MOD.$GATE.$status")
            val lesson = Lesson.D5
            val prefix = "$MOD.ponder.${lesson.key}"
            val title = line("$prefix.header")
            if (locale == "en_us") check(lesson.title == title)
            for ((index, caption) in lesson.captions.withIndex()) {
                val text = line("$prefix.text_${index + 1}")
                if (locale == "en_us") check(caption == text)
            }
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        gateModels()
        survival()
        translations()
        println("PASS: 64 turnstile states, pennants, admission recipes and bilingual Ponder captions")
    }
}
