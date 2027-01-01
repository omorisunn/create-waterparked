package net.omori_sunny.create_waterparked.content.pool

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson
import javax.imageio.ImageIO

object FurnitureTest {
    private const val MOD = "create_waterparked"
    private const val ASSETS = "/assets/$MOD"
    private const val DATA = "/data/$MOD"
    private const val BENCH = "slatted_pool_bench"
    private const val TABLE = "brass_cafe_table"
    private val colors = PoolArchitecture.awningColors.map { it.serializedName }
    private val chairs = colors.map { "${it}_sun_lounger" }
    private val pieces = listOf(BENCH, TABLE) + chairs
    private val facing = listOf("north", "east", "south", "west")

    private fun json(path: String): JsonObject = checkNotNull(javaClass.getResourceAsStream("$path.json")) { path }
        .bufferedReader().use { JsonParser.parseReader(it).asJsonObject }

    private fun model(name: String) = json("$ASSETS/models/block/furniture/$name")

    private fun bench() {
        val parts = json("$ASSETS/blockstates/$BENCH").getAsJsonArray("multipart").map { it.asJsonObject }
        for ((yaw, side) in facing.withIndex()) for (mask in 0..3) {
            val left = mask and 1 != 0
            val right = mask and 2 != 0
            val state = mapOf("facing" to side, "left" to left.toString(), "right" to right.toString())
            val active = parts.filter { part ->
                part.getAsJsonObject("when").entrySet().all { (key, value) -> state[key] == value.asString }
            }.map { part ->
                val apply = part.getAsJsonObject("apply")
                check(apply["y"].asInt == yaw * 90)
                apply["model"].asString.substringAfterLast('/')
            }
            check(active == listOfNotNull("bench", "bench_left".takeUnless { left }, "bench_right".takeUnless { right }))
        }
        val item = json("$ASSETS/models/item/$BENCH")
        check(item["loader"].asString == "neoforge:composite")
        val children = item.getAsJsonObject("children").entrySet().map { it.value.asJsonObject["parent"].asString }
        check(children == listOf("bench", "bench_left", "bench_right").map { "$MOD:block/furniture/$it" })
        for (child in children) check(model(child.substringAfterLast('/')).getAsJsonArray("elements").size() > 0)
    }

    private fun tables() {
        val parts = json("$ASSETS/blockstates/$TABLE").getAsJsonArray("multipart").map { it.asJsonObject }
        for ((yaw, axis) in listOf("x", "z").withIndex()) for (mask in 0..3) {
            val negative = mask and 1 != 0
            val positive = mask and 2 != 0
            val state = mapOf("axis" to axis, "negative" to negative.toString(), "positive" to positive.toString())
            val active = parts.filter { part ->
                part.getAsJsonObject("when").entrySet().all { (key, value) -> state[key] == value.asString }
            }.map { part ->
                val apply = part.getAsJsonObject("apply")
                apply["model"].asString.substringAfterLast('/') to apply["y"].asInt
            }
            val angle = yaw * 90
            check(active == listOfNotNull("cafe_table" to angle, ("table_leaf" to angle).takeIf { negative },
                ("table_leaf" to angle + 180).takeIf { positive }))
        }
        val leaf = model("table_leaf").getAsJsonArray("elements").single().asJsonObject
        check(leaf.getAsJsonArray("from").map { it.asInt } == listOf(0, 14, 2))
        check(leaf.getAsJsonArray("to").map { it.asInt } == listOf(1, 16, 14))
    }

    private fun loungers() {
        val templates = Backrest.entries.associateWith { pose ->
            model("lounger_${pose.serializedName}").getAsJsonArray("elements").associate {
                it.asJsonObject["name"].asString to it.asJsonObject
            }
        }
        val flat = templates.getValue(Backrest.FLAT)
        val bed = flat.getValue("canvas")
        check(bed.getAsJsonArray("from")[2].asInt == 0 && bed.getAsJsonArray("to")[2].asInt == 16)
        check("backrest" !in flat && "rolled pillow" !in flat)
        for ((pose, elements) in templates) {
            check(elements.getValue("canvas") == bed)
            if (pose == Backrest.FLAT) continue
            val back = elements.getValue("backrest")
            check("rolled pillow" in elements)
            if (pose == Backrest.RAISED) check(back.getAsJsonArray("to")[1].asInt == 20)
            else check(back.getAsJsonObject("rotation")["angle"].asDouble == 22.5)
        }
        for ((color, chair) in colors.zip(chairs)) {
            val variants = json("$ASSETS/blockstates/$chair").getAsJsonObject("variants")
            check(variants.size() == 12)
            for (pose in Backrest.entries.map { it.serializedName }) {
                val fabric = model("${chair}_$pose")
                check(fabric["parent"].asString == "$MOD:block/furniture/lounger_$pose")
                check(fabric.getAsJsonObject("textures")["canvas"].asString == "$MOD:block/pool/furniture/canvas_$color")
                for ((yaw, side) in facing.withIndex()) {
                    val v = variants.getAsJsonObject("backrest=$pose,facing=$side")
                    check(v["model"].asString == "$MOD:block/furniture/${chair}_$pose" && v["y"].asInt == yaw * 90)
                }
            }
            val stream = checkNotNull(javaClass.getResourceAsStream("$ASSETS/textures/block/pool/furniture/canvas_$color.png"))
            val canvas = stream.use { ImageIO.read(it) }
            for (u in 0 until canvas.width) {
                check(canvas.getRGB(u, 0) == canvas.getRGB(u, canvas.height - 1)) { "Daybed seam in $color at $u" }
            }
        }
    }

    private fun survival() {
        val rewards = listOf("pool_furniture", "sun_loungers", "dye_sun_loungers").flatMap { id ->
            json("$DATA/advancement/recipes/building_blocks/$id").getAsJsonObject("rewards")
                .getAsJsonArray("recipes").map { it.asString }
        }
        check(rewards.toSet() == (pieces + chairs.map { it + "_from_dyeing" }).map { "$MOD:$it" }.toSet())
        for (kind in listOf("block", "item")) {
            val members = json("$DATA/tags/$kind/sun_loungers").getAsJsonArray("values").map { it.asString }
            check(members.toSet() == chairs.map { "$MOD:$it" }.toSet())
        }
        for (id in pieces) {
            val recipe = json("$DATA/recipe/$id")
            val result = recipe.getAsJsonObject("result")
            val count = when (id) { BENCH -> 3; TABLE -> 1; else -> 2 }
            check(result["id"].asString == "$MOD:$id" && result["count"].asInt == count)
            val pool = json("$DATA/loot_table/blocks/$id").getAsJsonArray("pools").single().asJsonObject
            check(pool["rolls"].asInt == 1 && pool.getAsJsonArray("entries").single().asJsonObject["name"].asString == "$MOD:$id")
            if (id !in chairs) continue
            val color = id.removeSuffix("_sun_lounger")
            check(recipe.getAsJsonObject("key").getAsJsonObject("A")["item"].asString == "$MOD:${color}_pool_awning")
            val dye = json("$DATA/recipe/${id}_from_dyeing")
            check(dye.getAsJsonObject("result")["count"].asInt == 1)
            check(dye.getAsJsonArray("ingredients").map { it.asJsonObject["tag"].asString }.toSet() ==
                setOf("$MOD:sun_loungers", "c:dyes/$color"))
        }
    }

    private fun translations() {
        for (locale in listOf("en_us", "zh_cn")) {
            val lang = json("$ASSETS/lang/$locale")
            fun line(key: String) = checkNotNull(lang[key]) { "$locale $key" }.asString.also { check(it.isNotBlank()) }
            for (piece in pieces) line("block.$MOD.$piece")
            for (piece in listOf(BENCH, TABLE, "sun_lounger"))
                for (type in listOf("summary", "condition", "behaviour")) line("item.$MOD.$piece.tooltip.$type")
            for (pose in Backrest.entries) line("block.$MOD.sun_lounger.${pose.serializedName}")
            for (message in listOf("occupied", "blocked")) line("block.$MOD.pool_seat.$message")
            val lesson = Lesson.D7
            val scope = "$MOD.ponder.${lesson.key}"
            val title = line("$scope.header")
            if (locale == "en_us") check(title == lesson.title)
            lesson.captions.forEachIndexed { i, caption ->
                val text = line("$scope.text_${i + 1}")
                if (locale == "en_us") check(caption == text)
            }
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        bench()
        tables()
        loungers()
        survival()
        translations()
        println("PASS: bench and café table connections, three lounger backrests, matching fabric edges, crafting, loot and bilingual Ponder")
    }
}
