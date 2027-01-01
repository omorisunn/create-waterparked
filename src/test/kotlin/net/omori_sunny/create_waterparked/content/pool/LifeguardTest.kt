package net.omori_sunny.create_waterparked.content.pool

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson
import net.omori_sunny.create_waterparked.content.MachineResourceChecks
import net.omori_sunny.create_waterparked.content.park.RescueAid
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

object LifeguardTest {
    private const val MOD = "create_waterparked"
    private const val ASSETS = "/assets/$MOD"
    private const val DATA = "/data/$MOD"
    private const val CHAIR = "brass_lifeguard_chair"
    private const val REEL = "brass_rescue_reel"
    private val parts = listOf(CHAIR, REEL)

    private fun json(path: String): JsonObject = checkNotNull(javaClass.getResourceAsStream("$path.json")) { path }
        .bufferedReader().use { JsonParser.parseReader(it).asJsonObject }

    private fun models() {
        val files = mutableSetOf<String>()
        for (id in parts) {
            val prop = if (id == CHAIR) "on_duty" else "phase"
            val phases = if (id == CHAIR) listOf("false", "true") else ReelPhase.entries.map { it.serializedName }
            val models = json("$ASSETS/blockstates/$id").getAsJsonArray("multipart").map { it.asJsonObject }
            for ((index, facing) in listOf("north", "east", "south", "west").withIndex()) {
                val row = models.filter { it.getAsJsonObject("when")["facing"].asString == facing }
                check(row.size == phases.size + 1)
                check(row.mapNotNull { it.getAsJsonObject("when")[prop]?.asString }.toSet() == phases.toSet())
                for (variant in row) {
                    val model = variant.getAsJsonObject("apply")
                    check(model["y"].asInt == index * 90)
                    files += model["model"].asString
                }
            }
            files += json("$ASSETS/models/item/$id")["parent"].asString
        }
        val sheets = mutableMapOf<String, BufferedImage>()
        val models = mutableMapOf<String, List<JsonObject>>()
        for (name in files) {
            check(name.startsWith("$MOD:block/station/"))
            val textures = json("$ASSETS/models/${name.substringAfter(':')}").getAsJsonObject("textures")
            val elements = MachineResourceChecks.fittedModel(name.substringAfter("block/"))
            models[name.substringAfterLast('/')] = elements
            for (element in elements) {
                val lo = element["from"].asJsonArray.map { it.asDouble }
                val hi = element["to"].asJsonArray.map { it.asDouble }
                check((0..2).all { lo[it] >= .0 && hi[it] <= 16.0 })
                if (element["name"].asString == "eye")
                    check(lo[0] + hi[0] == 16.0 && lo[1] + hi[1] == 18.0 && lo[2] == 1.0) { "Misaligned guide on $name" }
                for ((_, value) in element.getAsJsonObject("faces").entrySet()) {
                    val face = value.asJsonObject
                    val path = textures[face["texture"].asString.removePrefix("#")].asString
                    val sheet = sheets.getOrPut(path) {
                        val png = "/assets/${path.substringBefore(':')}/textures/${path.substringAfter(':')}.png"
                        val img = checkNotNull(javaClass.getResourceAsStream(png)) { png }.use { ImageIO.read(it) }
                        check(img.width == 16 && img.height == 16) { "Expected a 16-pixel sheet on $path" }
                        img
                    }
                    // Some Create atlases include empty areas. Keep every texel on the actual coil or cushion.
                    val uv = face["uv"].asJsonArray.map { texel ->
                        check(texel.asDouble == texel.asInt.toDouble()) { "Off-grid UV on $name" }
                        texel.asInt
                    }
                    for (x in uv[0] until uv[2]) for (y in uv[1] until uv[3])
                        check(sheet.getRGB(x, y) ushr 24 != 0) { "Empty texel ($x,$y) of $path on $name" }
                }
            }
        }
        for (phase in ReelPhase.entries)
            check(models.getValue("reel_${phase.serializedName}").count { it["name"].asString == "eye" } == 1)
        check(models["reel_inventory"] == models.getValue("reel") + models.getValue("reel_ready"))
        check(models["chair_inventory"] == models.getValue("chair") + models.getValue("chair_idle"))
        check(models.getValue("chair_staffed").count { it["name"].asString == "duty flag" } == 2)
        check(models.getValue("chair_idle").none { it["name"].asString == "duty flag" })
    }

    private fun survival() {
        for (name in parts) {
            for (path in listOf("minecraft/tags/block/mineable/pickaxe", "create/tags/block/non_movable"))
                check(json("/data/$path").getAsJsonArray("values").any { it.asString == "$MOD:$name" })
            val recipe = json("$DATA/recipe/$name")
            val output = recipe.getAsJsonObject("result")
            check(output["id"].asString == "$MOD:$name" && output["count"].asInt == 1)
            val part = if (name == CHAIR) "slatted_pool_bench" else "rescue_ring"
            val inputs = recipe.getAsJsonObject("key").entrySet()
            check(inputs.any { it.value.asJsonObject["item"].asString == "$MOD:$part" })
            val unlock = json("$DATA/advancement/recipes/building_blocks/$name").getAsJsonObject("rewards")
            check(unlock.getAsJsonArray("recipes").single().asString == "$MOD:$name")
            val pool = json("$DATA/loot_table/blocks/$name").getAsJsonArray("pools").single().asJsonObject
            check(pool["rolls"].asInt == 1)
            check(pool.getAsJsonArray("entries").single().asJsonObject["name"].asString == "$MOD:$name")
        }
        check(ReelPhase.OUT.ticks in 1..20)
        check(ReelPhase.REWINDING.ticks == RescueAid.COOLDOWN_TICKS)
        check(ReelPhase.MISSED.ticks == 40 && ReelPhase.READY.ticks == 0)
    }

    private fun translations() {
        for (locale in listOf("en_us", "zh_cn")) {
            val lang = json("$ASSETS/lang/$locale")
            fun line(key: String) = checkNotNull(lang[key]) { key }.asString.also { check(it.isNotBlank()) }
            for (id in parts) {
                line("block.$MOD.$id")
                for (key in listOf("summary", "condition", "behaviour")) line("item.$MOD.$id.tooltip.$key")
            }
            check(lang.keySet().none { it.startsWith("block.$MOD.$REEL.") })
            val lesson = Lesson.D9
            val prefix = "$MOD.ponder.${lesson.key}"
            val title = line("$prefix.header")
            if (locale == "en_us") check(title == lesson.title)
            lesson.captions.forEachIndexed { i, caption ->
                val text = line("$prefix.text_${i + 1}")
                if (locale == "en_us") check(text == caption)
            }
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        models()
        survival()
        translations()
        println("PASS: lifeguard station geometry, duty flags, rewind states, crafting, loot and bilingual Ponder")
    }
}
