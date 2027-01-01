package net.omori_sunny.create_waterparked.content.pool

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import javax.imageio.ImageIO

/** Cross-check the state enum against generated models and two-sided pictograms. */
object WayfindingTest {
    private const val MOD = "create_waterparked"
    private const val ASSETS = "/assets/$MOD"
    private const val DATA = "/data/$MOD"

    private fun json(path: String): JsonObject =
        checkNotNull(javaClass.getResourceAsStream("$path.json")) { path }.bufferedReader().use {
            JsonParser.parseReader(it).asJsonObject
        }

    private fun texture(path: String, size: Int) {
        val image = checkNotNull(javaClass.getResourceAsStream("$ASSETS/textures/$path.png")) { path }
            .use { ImageIO.read(it) }
        check(image.width == size && image.height == size) { path }
    }

    @JvmStatic fun main(args: Array<String>) {
        val signs = json("$ASSETS/blockstates/brass_pool_sign").getAsJsonObject("variants")
        val faces = listOf("floor", "wall", "ceiling")
        val yaw = mapOf("north" to 0, "east" to 90, "south" to 180, "west" to 270)
        val labels = listOf("en_us", "zh_cn").map { json("$ASSETS/lang/$it") }
        val symbols = PoolSignSymbol.entries
        check(signs.size() == faces.size * yaw.size * symbols.size)
        check(generateSequence(PoolSignSymbol.AHEAD) { it.next() }.take(symbols.size).toList() == symbols)
        check(symbols.last().next() == PoolSignSymbol.AHEAD)
        for (face in faces) {
            val parts = json("$ASSETS/models/block/pool_sign/$face").getAsJsonArray("elements")
            val panel = parts.single { it.asJsonObject.get("name").asString == "enamel" }.asJsonObject
            val sides = panel.getAsJsonObject("faces")
            check(sides.getAsJsonObject("north")["texture"].asString == "#front")
            check(sides.getAsJsonObject("south")["texture"].asString == "#reverse")
        }
        for (symbol in symbols) {
            val name = symbol.serializedName
            val reverse = when (name) { "left" -> "right"; "right" -> "left"; else -> name }
            check(symbol.reflected().serializedName == reverse && symbol.reflected().reflected() == symbol)
            texture("block/pool/sign/$name", 16)
            for (lang in labels) check(!lang["$MOD.pool_sign.$name"]?.asString.isNullOrBlank()) { name }
            for (face in faces) {
                val model = "block/pool_sign/${face}_$name"
                val wrapper = json("$ASSETS/models/$model")
                check(wrapper["parent"].asString == "$MOD:block/pool_sign/$face")
                val textures = wrapper.getAsJsonObject("textures")
                check(textures["front"].asString == "$MOD:block/pool/sign/$name")
                check(textures["reverse"].asString == "$MOD:block/pool/sign/$reverse")
                for ((direction, angle) in yaw) {
                    val key = "face=$face,facing=$direction,symbol=$name"
                    val state = signs.getAsJsonObject(key)
                    check(state["model"].asString == "$MOD:$model" && state["y"].asInt == angle) { key }
                }
            }
        }

        val rope = json("$ASSETS/blockstates/floating_lane_rope").getAsJsonObject("variants")
        check(rope.keySet() == setOf("axis=x", "axis=z"))
        check(rope.getAsJsonObject("axis=z")["y"].asInt == 90)
        val pieces = json("$ASSETS/models/block/floating_lane_rope").getAsJsonArray("elements")
        check(pieces.minOf { it.asJsonObject.getAsJsonArray("from")[1].asDouble } < -2)
        check(pieces.maxOf { it.asJsonObject.getAsJsonArray("to")[1].asDouble } > 0)
        for (path in listOf("block/pool/sign_brass", "block/pool/floating_lane_rope", "item/floating_lane_rope"))
            texture(path, 16)

        val recipes = json("$DATA/advancement/recipes/building_blocks/pool_wayfinding")
            .getAsJsonObject("rewards").getAsJsonArray("recipes").map { it.asString }
        for ((id, count) in mapOf("brass_pool_sign" to 2, "floating_lane_rope" to 8)) {
            check("$MOD:$id" in recipes)
            val result = json("$DATA/recipe/$id").getAsJsonObject("result")
            check(result["id"].asString == "$MOD:$id" && result["count"].asInt == count)
            val loot = json("$DATA/loot_table/blocks/$id").getAsJsonArray("pools").single().asJsonObject
            check(loot.getAsJsonArray("entries").single().asJsonObject["name"].asString == "$MOD:$id")
            for (lang in labels) {
                check(!lang["block.$MOD.$id"]?.asString.isNullOrBlank())
                for (key in listOf("summary", "condition", "behaviour"))
                    check(!lang["item.$MOD.$id.tooltip.$key"]?.asString.isNullOrBlank()) { "$id.$key" }
            }
        }
        println("PASS: ${signs.size()} sign variants, reflected arrows, lane rope axes, graphics and bilingual usage")
    }
}
