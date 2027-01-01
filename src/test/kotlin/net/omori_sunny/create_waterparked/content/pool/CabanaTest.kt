package net.omori_sunny.create_waterparked.content.pool

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson
import javax.imageio.ImageIO

object CabanaTest {
    private const val MOD = "create_waterparked"
    private const val ASSETS = "/assets/$MOD"
    private const val DATA = "/data/$MOD"
    private const val WALL = "brass_changing_partition"
    private const val RAIL = "brass_towel_rail"
    private val colors = PoolArchitecture.awningColors.map { it.serializedName }
    private val curtains = colors.map { "${it}_changing_curtain" }
    private val directions = listOf("north", "east", "south", "west")
    private val pieces = listOf(WALL, RAIL) + curtains

    private fun json(path: String): JsonObject = checkNotNull(javaClass.getResourceAsStream("$path.json")) { path }
        .bufferedReader().use { JsonParser.parseReader(it).asJsonObject }

    private fun models() {
        val panels = json("$ASSETS/blockstates/$WALL").getAsJsonArray("multipart").map { it.asJsonObject }
        check(panels.size == 5 && !panels.first().has("when"))
        for ((index, side) in directions.withIndex()) {
            val panel = panels.single { it.getAsJsonObject("when")?.has(side) == true }
            check(panel.getAsJsonObject("when")[side].asBoolean)
            check(panel.getAsJsonObject("apply")["y"].asInt == index * 90)
        }
        val rails = json("$ASSETS/blockstates/$RAIL").getAsJsonObject("variants")
        check(rails.size() == 8)
        for ((color, id) in colors.zip(curtains)) {
            val variants = json("$ASSETS/blockstates/$id").getAsJsonObject("variants")
            check(variants.size() == 32)
            val item = json("$ASSETS/models/item/$id").getAsJsonObject("textures")["layer0"].asString
            check(item == "$MOD:item/$id")
            for ((key, size) in mapOf("item/$id" to 16, "block/pool/cabana/curtain_$color" to 64)) {
                val stream = checkNotNull(javaClass.getResourceAsStream("$ASSETS/textures/$key.png"))
                val texture = stream.use { ImageIO.read(it) }
                check(texture.width == size && texture.height == size) { key }
            }
            for ((i, face) in directions.withIndex()) for (half in listOf("upper", "lower")) {
                for (open in listOf(true, false)) for (hinge in listOf("left", "right")) {
                    val key = "facing=$face,half=$half,hinge=$hinge,open=$open"
                    val entry = variants.getAsJsonObject(key)
                    val angle = (i * 90 + if (hinge == "right") 180 else 0) % 360
                    check(entry["y"].asInt == angle)
                    val panel = if (open) "gathered" else "drawn"
                    val model = entry["model"].asString
                    check(model == "$MOD:block/cabana/${color}_${panel}_$half")
                    val child = json("$ASSETS/models/" + model.substringAfter(':'))
                    check(child["parent"].asString == "$MOD:block/cabana/curtain_${panel}_$half")
                    check(child.getAsJsonObject("textures")["cloth"].asString == "$MOD:block/pool/cabana/curtain_$color")
                }
            }
        }
    }

    private fun crafting() {
        val recipes = listOf("changing_booths", "changing_curtains", "dye_changing_curtains").flatMap { path ->
            json("$DATA/advancement/recipes/building_blocks/$path").getAsJsonObject("rewards")
                .getAsJsonArray("recipes").map { it.asString }
        }
        val ids = pieces + curtains.map { it + "_from_dyeing" }
        check(recipes.toSet() == ids.map { "$MOD:$it" }.toSet())
        for (kind in listOf("block", "item")) {
            val members = json("$DATA/tags/$kind/changing_curtains").getAsJsonArray("values").map { it.asString }
            check(members.toSet() == curtains.map { "$MOD:$it" }.toSet())
            val doors = json("/data/minecraft/tags/$kind/doors").getAsJsonArray("values")
            check(doors.any { it.asString == "#$MOD:changing_curtains" })
        }
        for (name in pieces) {
            val output = json("$DATA/recipe/$name").getAsJsonObject("result")
            check(output["id"].asString == "$MOD:$name" && output["count"].asInt == (if (name == WALL) 6 else 2))
            val pool = json("$DATA/loot_table/blocks/$name").getAsJsonArray("pools").single().asJsonObject
            check(pool["rolls"].asInt == 1)
            check(pool.getAsJsonArray("entries").single().asJsonObject["name"].asString == "$MOD:$name")
            if (name in curtains) {
                val lower = pool.getAsJsonArray("conditions").map { it.asJsonObject }
                    .single { it["condition"].asString == "minecraft:block_state_property" }
                check(lower["block"].asString == "$MOD:$name" && lower.getAsJsonObject("properties")["half"].asString == "lower")
                val dye = json("$DATA/recipe/${name}_from_dyeing")
                val result = dye.getAsJsonObject("result")
                check(result["id"].asString == "$MOD:$name" && result["count"].asInt == 1)
                val inputs = dye.getAsJsonArray("ingredients").map { it.asJsonObject["tag"].asString }
                check(inputs == listOf("$MOD:changing_curtains", "c:dyes/" + name.substringBefore('_')))
            }
        }
    }

    private fun translations() {
        for (locale in listOf("en_us", "zh_cn")) {
            val lang = json("$ASSETS/lang/$locale")
            fun line(key: String) = checkNotNull(lang[key]) { "$locale $key" }.asString.also { check(it.isNotBlank()) }
            for (id in pieces) line("block.$MOD.$id")
            for (item in listOf(WALL, RAIL, "changing_curtain"))
                for (entry in listOf("summary", "condition", "behaviour")) line("item.$MOD.$item.tooltip.$entry")
            line("block.$MOD.changing_curtain.powered")
            val lesson = Lesson.D8
            val key = "$MOD.ponder.${lesson.key}"
            val title = line("$key.header")
            if (locale == "en_us") check(title == lesson.title)
            lesson.captions.forEachIndexed { i, caption ->
                val step = line("$key.text_${i + 1}")
                if (locale == "en_us") check(step == caption)
            }
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        models()
        crafting()
        translations()
        ParkRouteTest.verify()
        println("PASS: partitions, towel rails, curtains, recipes, drops, bilingual Ponder and connected park walkways")
    }
}
