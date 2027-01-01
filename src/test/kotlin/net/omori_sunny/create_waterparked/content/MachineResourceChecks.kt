package net.omori_sunny.create_waterparked.content

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Shared survival and client resource checks for machinery and its equipment. */
internal object MachineResourceChecks {
    const val MOD = "create_waterparked"
    const val ASSET = "/assets/$MOD"
    const val DATA = "/data/$MOD"

    private fun open(path: String) = checkNotNull(javaClass.getResourceAsStream(path)) { path }

    fun json(path: String): JsonObject =
        open(path).bufferedReader().use { JsonParser.parseReader(it).asJsonObject }

    fun image(name: String, size: Int = 16) {
        val domain = name.substringBefore(':', MOD)
        val icon = open("/assets/$domain/textures/${name.substringAfter(':')}.png").use { ImageIO.read(it) }
        check(icon != null && icon.width == size && icon.height == size) { name }
        check((0 until size).any { x -> (0 until size).any { y -> icon.getRGB(x, y) ushr 24 != 0 } }) { name }
    }

    fun survival(block: String, cap: String, centre: String) {
        val brass = "create:brass_sheet"
        val tile = "$MOD:cyan_pool_tiles"
        crafting(block, "redstone", listOf(listOf(null, cap, null), listOf(brass, centre, brass),
            listOf(tile, "create:shaft", tile)))
        machineLoot(block)
    }

    fun crafting(name: String, group: String, expected: List<List<String?>>) {
        val id = "$MOD:$name"
        val recipe = json("$DATA/recipe/$name.json")
        check(recipe["category"].asString == group)
        val key = recipe.getAsJsonObject("key")
        val rows = recipe.getAsJsonArray("pattern").map { row -> row.asString.map { symbol ->
            if (symbol == ' ') null else key.getAsJsonObject(symbol.toString())["item"].asString
        } }
        check(rows == expected) { "$id has a different crafting grid from the guide: $rows" }
        val result = recipe.getAsJsonObject("result")
        check(result["id"].asString == id && (result["count"]?.asInt ?: 1) == 1)
        val unlock = json("$DATA/advancement/recipes/$group/$name.json")
        check(unlock.getAsJsonObject("rewards").getAsJsonArray("recipes").single().asString == id)
    }

    fun machineLoot(block: String) {
        val id = "$MOD:$block"
        val loot = json("$DATA/loot_table/blocks/$block.json")
        check(loot.getAsJsonArray("pools").single().asJsonObject.getAsJsonArray("entries")
            .single().asJsonObject["name"].asString == id)
        for (tag in listOf("create/tags/block/non_movable", "minecraft/tags/block/mineable/pickaxe"))
            check(json("/data/$tag.json").getAsJsonArray("values").count { it.asString == id } == 1)
    }

    fun language(block: String, lesson: Lesson, items: List<String> = emptyList(), checkText: ((String) -> String) -> Unit) {
        for (locale in listOf("en_us", "zh_cn")) {
            val lang = json("$ASSET/lang/$locale.json")
            fun phrase(key: String) = checkNotNull(lang[key]?.asString?.takeIf { it.isNotBlank() }) { "$locale $key" }
            for (id in listOf(block) + items) {
                phrase((if (id == block) "block" else "item") + ".$MOD.$id")
                for (section in listOf("summary", "condition", "behaviour"))
                    phrase("item.$MOD.$id.tooltip.$section")
            }
            checkText(::phrase)
            for ((i, line) in (listOf(lesson.title) + lesson.captions).withIndex()) {
                val slot = if (i == 0) "header" else "text_$i"
                val translated = phrase("$MOD.ponder.${lesson.key}.$slot")
                if (locale == "en_us") check(line == translated) { "${lesson.key} $slot" }
            }
        }
    }

    /** Verify UV density and all eight corners even when a working surface is tilted. */
    fun fittedModel(name: String, bounds: ClosedFloatingPointRange<Double> = -.0001..16.0001) =
        fittedElements("block/$name", bounds)

    fun fittedItem(name: String, atlas32: Set<String> = emptySet()) =
        fittedElements("item/$name", -.0001..16.0001, atlas32)

    private fun fittedElements(name: String, bounds: ClosedFloatingPointRange<Double>, atlas32: Set<String> = emptySet()) =
        json("$ASSET/models/$name.json").getAsJsonArray("elements").map { part ->
            val e = part.asJsonObject
            val lo = e["from"].asJsonArray.map { it.asDouble }
            val hi = e["to"].asJsonArray.map { it.asDouble }
            check((0..2).all { lo[it] < hi[it] })
            for (f in e.getAsJsonObject("faces").entrySet()) {
                val uv = f.value.asJsonObject["uv"].asJsonArray
                check(uv.size() == 4 && uv.all { it.asDouble in .0..16.0 })
                // Face widths in UV space match cuboid edges even after rotating the element.
                val (width, height) = when (f.key) {
                    "north", "south" -> 0 to 1
                    "east", "west" -> 2 to 1
                    else -> 0 to 2
                }
                val turns = (f.value.asJsonObject["rotation"]?.asInt ?: 0) % 180 == 90
                val u = if (turns) height else width
                val v = if (turns) width else height
                val density = if (f.value.asJsonObject["texture"].asString.removePrefix("#") in atlas32) 2 else 1
                fun span(i: Int) = abs(uv[i + 2].asDouble - uv[i].asDouble) * density
                check(abs(span(0) - (hi[u] - lo[u])) < .0001) { "$name ${f.key} width" }
                check(abs(span(1) - (hi[v] - lo[v])) < .0001) { "$name ${f.key} height" }
            }
            for (v in corners(e)) {
                check(v.all { it in bounds }) { "$name corner out of range: ${v.toList()}" }
            }
            e
        }

    /** Bit i in a corner number selects the upper endpoint on axis i before rotation. */
    fun corners(e: JsonObject): List<DoubleArray> {
        val lo = e["from"].asJsonArray.map { it.asDouble }
        val hi = e["to"].asJsonArray.map { it.asDouble }
        val rot = e.getAsJsonObject("rotation")
        return (0..7).map { mask ->
            val v = DoubleArray(3) { i -> if ((mask and (1 shl i)) == 0) lo[i] else hi[i] }
            if (rot != null) {
                val a = "xyz".indexOf(rot["axis"].asString)
                val angle = rot["angle"].asDouble
                check(a >= 0 && angle in listOf(-45.0, -22.5, 22.5, 45.0))
                val b = (a + 1) % 3
                val c = (a + 2) % 3
                val origin = rot["origin"].asJsonArray.map { it.asDouble }
                val x = v[b] - origin[b]
                val y = v[c] - origin[c]
                val theta = Math.toRadians(angle)
                v[b] = origin[b] + x * cos(theta) - y * sin(theta)
                v[c] = origin[c] + x * sin(theta) + y * cos(theta)
            }
            v
        }
    }
}
