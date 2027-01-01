package net.omori_sunny.create_waterparked.content.pool

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.minecraft.core.Direction
import net.minecraft.world.level.block.Rotation
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson
import javax.imageio.ImageIO

object QueueTest {
    private const val MOD = "create_waterparked"
    private const val ASSETS = "/assets/$MOD"
    private const val DATA = "/data/$MOD"
    private const val GATE = "brass_swing_gate"
    private const val MODEL = "$MOD:block/queue/"
    private val colors = listOf("red", "cyan", "yellow")
    private val sides = listOf(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST)

    private fun json(path: String): JsonObject = checkNotNull(javaClass.getResourceAsStream(path)) { path }
        .bufferedReader().use { JsonParser.parseReader(it).asJsonObject }

    private fun model(key: String) = json("$ASSETS/models/block/queue/$key.json")

    private fun multipart(id: String): List<JsonObject> =
        json("$ASSETS/blockstates/$id.json").getAsJsonArray("multipart").map { it.asJsonObject }

    private fun List<JsonObject>.matched(state: Map<String, String>) = mapNotNull { part ->
        if (part.getAsJsonObject("when")?.entrySet()?.any { (k, v) -> state.getValue(k) != v.asString } == true)
            return@mapNotNull null
        val apply = part.getAsJsonObject("apply")
        val name = apply["model"].asString
        check(name.startsWith(MODEL))
        name.removePrefix(MODEL) to apply["y"].asInt
    }

    private fun stanchions() {
        var mode = QueueAlignment.AUTO
        check(buildSet { repeat(3) { add(mode); mode = mode.next() } }.size == 3 && mode == QueueAlignment.AUTO)
        for (setting in QueueAlignment.entries) for (rotation in Rotation.entries) for (side in sides)
            check(setting.rotated(rotation).allows(rotation.rotate(side)) == setting.allows(side))
        for (color in colors) {
            val variants = multipart("${color}_queue_post")
            for (kind in listOf("stanchion", "rope")) {
                val m = model("${kind}_$color")
                check(m.getAsJsonObject("textures")["fabric"].asString == "$MOD:block/pool/queue/$color")
                if (color != "red") check(m["parent"].asString == "${MODEL}${kind}_red")
            }
            for (alignment in QueueAlignment.entries) repeat(32) { mask ->
                val state = mutableMapOf("alignment" to alignment.getSerializedName(),
                    "waterlogged" to (mask and 16 != 0).toString())
                val parts = mutableListOf("stanchion_$color" to 0)
                parts += when (alignment) {
                    QueueAlignment.AUTO -> "dial_auto" to 0
                    QueueAlignment.EAST_WEST -> "dial_axis" to 0
                    QueueAlignment.NORTH_SOUTH -> "dial_axis" to 90
                }
                for ((i, side) in sides.withIndex()) {
                    val connected = mask and (1 shl i) != 0
                    state[side.serializedName] = connected.toString()
                    if (connected) parts += "rope_$color" to i * 90
                }
                check(variants.matched(state) == parts)
            }
        }
    }

    private fun gate() {
        val variants = multipart(GATE)
        for ((i, side) in sides.withIndex()) repeat(32) { mask ->
            val flags = listOf("open", "powered", "held", "waterlogged", "in_wall")
            val state = flags.withIndex().associate { (bit, name) -> name to (mask and (1 shl bit) != 0).toString() }
            val expected = when {
                mask and 1 == 0 -> listOf("gate_closed")
                mask and 2 != 0 -> listOf("gate_folded", "light_powered")
                mask and 4 != 0 -> listOf("gate_folded", "light_free")
                else -> listOf("gate_folded", "light_waiting")
            }
            check(variants.matched(state + ("facing" to side.serializedName)) == expected.map { it to i * 90 })
        }
        val lights = mutableSetOf<String>()
        for (name in listOf("gate_closed", "light_powered", "light_free", "light_waiting")) {
            val panels = model(name).getAsJsonArray("elements").map { it.asJsonObject }
                .filter { it["name"].asString == "lane status" }
            check(panels.size == 2)
            val faces = panels.flatMap { it.getAsJsonObject("faces").entrySet().map { (_, v) -> v.asJsonObject } }
            check(faces.size == 4 && faces.all { it.getAsJsonObject("neoforge_data")["block_light"].asInt == 13 })
            check(lights.add(faces.map { it["uv"].toString() }.distinct().single()))
        }
        for (part in model("gate_folded").getAsJsonArray("elements")) {
            val e = part.asJsonObject
            check(e.getAsJsonArray("to")[0].asDouble <= 3 || e.getAsJsonArray("from")[0].asDouble >= 13) {
                "Folded leaf crosses the center of the passage"
            }
        }
    }

    private fun geometry() {
        val models = listOf("gate_closed", "gate_folded", "dial_auto", "dial_axis", "rope_red",
            "stanchion_red", "stanchion_item", "light_free", "light_powered", "light_waiting")
        for (name in models) {
            val m = model(name)
            val textures = m.getAsJsonObject("textures")
            for (part in m.getAsJsonArray("elements")) {
                val p = part.asJsonObject
                val a = p.getAsJsonArray("from")
                val b = p.getAsJsonArray("to")
                val extent = DoubleArray(3) { b[it].asDouble - a[it].asDouble }
                check(extent.all { it > 0 && it <= 16 })
                if (p.has("rotation")) {
                    check(p["name"].asString == "woven rope")
                    check(kotlin.math.abs(p.getAsJsonObject("rotation")["angle"].asDouble) == 22.5)
                }
                for ((side, data) in p.getAsJsonObject("faces").entrySet()) {
                    val face = data.asJsonObject
                    val key = face["texture"].asString.removePrefix("#")
                    check(textures.has(key)) { "$name / $key" }
                    val uv = face.getAsJsonArray("uv").map { it.asDouble }
                    check(uv.all { it in 0.0..16.0 })
                    val w = if (side == "west" || side == "east") extent[2] else extent[0]
                    val h = if (side == "up" || side == "down") extent[2] else extent[1]
                    check(kotlin.math.abs(uv[2] - uv[0] - w) < 1e-5 &&
                        kotlin.math.abs(uv[3] - uv[1] - h) < 1e-5) { "$name / $side / $uv" }
                }
            }
        }
    }

    private fun materials() {
        for (name in colors + listOf("post", "sunrise", "signals")) {
            val path = "$ASSETS/textures/block/pool/queue/$name.png"
            val image = checkNotNull(javaClass.getResourceAsStream(path)).use { ImageIO.read(it) }
            check(image.width == 16 && image.height == 16)
        }
        val posts = colors.map { "${it}_queue_post" }
        val postTag = json("$DATA/tags/item/queue_posts.json").getAsJsonArray("values").map { it.asString }
        check(postTag == posts.map { "$MOD:$it" })
        val tools = json("/data/minecraft/tags/block/mineable/pickaxe.json").getAsJsonArray("values").map { it.asString }
        for (item in posts + GATE) {
            val id = "$MOD:$item"
            check(id in tools)
            val recipe = json("$DATA/recipe/$item.json")
            val output = recipe.getAsJsonObject("result")
            check(output["id"].asString == id && output["count"].asInt == if (item == GATE) 1 else 4)
            check(json("$DATA/advancement/recipes/building_blocks/$item.json").getAsJsonObject("rewards")
                .getAsJsonArray("recipes").single().asString == id)
            val entry = json("$DATA/loot_table/blocks/$item.json").getAsJsonArray("pools").single().asJsonObject
                .getAsJsonArray("entries").single().asJsonObject
            check(entry["name"].asString == id)
            if (item != GATE) {
                val copy = entry.getAsJsonArray("functions").single().asJsonObject
                check(copy["block"].asString == id && copy.getAsJsonArray("properties").single().asString == "alignment")
            }
            val icon = json("$ASSETS/models/item/$item.json")
            model(icon["parent"].asString.removePrefix(MODEL))
        }
        for (lang in listOf("en_us", "zh_cn")) {
            val texts = json("$ASSETS/lang/$lang.json")
            fun text(key: String) = checkNotNull(texts[key]) { key }.asString.also { check(it.isNotBlank()) }
            for (item in posts + GATE) text("block.$MOD.$item")
            for (key in listOf("auto", "x", "z", "blocked", "palette")) text("block.$MOD.queue_post.$key")
            for (key in listOf("powered", "waiting")) text("block.$MOD.$GATE.$key")
            for (item in listOf("queue_post", GATE)) for (key in listOf("summary", "condition", "behaviour"))
                text("item.$MOD.$item.tooltip.$key")
            val lesson = Lesson.D21
            val prefix = "$MOD.ponder.${lesson.key}."
            val title = text(prefix + "header")
            if (lang == "en_us") check(title == lesson.title)
            for ((i, line) in lesson.captions.withIndex()) {
                val caption = text(prefix + "text_${i + 1}")
                if (lang == "en_us") check(caption == line)
            }
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        stanchions()
        gate()
        geometry()
        materials()
        println("PASS queue: 416 states, 4 distinct gate indicators, open clearance, recipes, axis recovery and two languages")
    }
}
