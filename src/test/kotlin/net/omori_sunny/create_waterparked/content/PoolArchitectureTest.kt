package net.omori_sunny.create_waterparked.content

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.DyeColor
import net.omori_sunny.create_waterparked.content.pool.PoolArchitecture
import net.omori_sunny.create_waterparked.content.waterslide.SlideDyePalette
import javax.imageio.ImageIO

/** Verify the resources on the mod classpath, including the generated color families. */
object PoolArchitectureTest {
    private const val MOD = "create_waterparked"
    private const val ASSETS = "assets/$MOD"
    private const val DATA = "data/$MOD"
    private val colors = DyeColor.entries.map { it.serializedName }
    private val directions = listOf("north", "east", "south", "west")
    private val checkedModels = mutableSetOf<String>()
    private val textures = mutableSetOf<String>()
    private val recipes = mutableSetOf<String>()
    private val unlocked = mutableSetOf<String>()
    private val translations = listOf("en_us", "zh_cn").map { json("$ASSETS/lang/$it") }

    @JvmStatic fun main(args: Array<String>) {
        val families = mapOf("pool_tiles" to "pool_tiles", "pool_tile_slabs" to "pool_tile_slab", "pool_tile_stairs" to "pool_tile_stairs")
        for ((tag, suffix) in families) for (kind in listOf("block", "item")) {
            val values = json("$DATA/tags/$kind/$tag").getAsJsonArray("values").map { it.asString }
            check(values.sorted() == colors.map { "$MOD:${it}_$suffix" }.sorted()) { "$kind/$tag" }
        }

        for (color in colors) {
            val tiles = "${color}_pool_tiles"
            val slab = "${color}_pool_tile_slab"
            val stairs = "${color}_pool_tile_stairs"
            check(block(tiles, 4).keySet() == setOf(""))
            val slabs = block(slab, 6)
            check(slabs.keySet() == setOf("type=bottom", "type=top", "type=double"))
            check(slabs.getAsJsonObject("type=double")["model"].asString == "$MOD:block/$tiles")
            stairs(block(stairs, 4))
            recipe("${tiles}_from_dyeing", tiles, 8)
            recipe("${tiles}_from_stonecutting", tiles, 1, "minecraft:${color}_terracotta")
            recipe("${slab}_from_stonecutting", slab, 2, "$MOD:$tiles")
            recipe("${stairs}_from_stonecutting", stairs, 1, "$MOD:$tiles")
            unlock("${tiles}_from_stonecutting")
            unlock("${tiles}_shapes")
        }
        for (id in PoolArchitecture.markings + "brass_pool_ladder") {
            val count = when (id) { "lane_line_tiles" -> 2; "brass_pool_ladder" -> 3; else -> 1 }
            val variants = block(id, count)
            for ((yaw, face) in directions.withIndex()) check(variants.getAsJsonObject("facing=$face")["y"].asInt == yaw * 90)
        }
        for (id in listOf("brass_starting_block", "brass_finish_pad")) {
            val platform = block(id, 1)
            for ((yaw, face) in directions.withIndex()) for (pulse in listOf(true, false)) {
                val variant = platform.getAsJsonObject("facing=$face,triggered=$pulse")
                check(variant["y"].asInt == yaw * 90)
                check(variant["model"].asString.endsWith("_active") == pulse)
            }
        }
        block("brass_pool_lamp", 2)
        block("wave_border_tiles", 3)
        check(block("brass_signal_lamp", 1).keySet() == setOf("lit=false", "lit=true"))
        block("brass_pool_railing", 3)
        for (name in listOf("pool_tiles", "dye_pool_tiles", "pool_trim", "pool_fixtures", "lane_markings")) unlock(name)
        check(unlocked == recipes) { "Missing unlocks ${recipes - unlocked}, unknown recipes ${unlocked - recipes}" }
        dyeRules(families.values)
        println("PASS: 59 pool building blocks, 640 stair states, ${recipes.size} recipes, ${textures.size} textures and slide dye rules")
    }

    private fun json(path: String): JsonObject {
        val file = checkNotNull(javaClass.getResourceAsStream("/$path.json")) { "Missing $path.json" }
        return file.bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
    }

    private fun block(id: String, count: Int): JsonObject {
        for (lang in translations) check(!lang["block.$MOD.$id"]?.asString.isNullOrBlank()) { "Translation for $id" }
        val pool = json("$DATA/loot_table/blocks/$id").getAsJsonArray("pools").single().asJsonObject
        check(pool.getAsJsonArray("entries").single().asJsonObject["name"].asString == "$MOD:$id")
        if (id.endsWith("_slab")) {
            val functions = pool.getAsJsonArray("functions")
            val double = functions[0].asJsonObject
            val condition = double.getAsJsonArray("conditions").single().asJsonObject
            check(double["function"].asString == "minecraft:set_count" && double["count"].asInt == 2)
            check(condition["block"].asString == "$MOD:$id" && condition.getAsJsonObject("properties")["type"].asString == "double")
            check(functions[1].asJsonObject["function"].asString == "minecraft:explosion_decay")
        }
        recipe(id, id, count)
        model("$MOD:item/$id")
        val state = json("$ASSETS/blockstates/$id")
        if (id == "brass_pool_railing") {
            val parts = state.getAsJsonArray("multipart")
            check(parts.size() == 5 && !parts[0].asJsonObject.has("when"))
            for (part in parts) model(part.asJsonObject.getAsJsonObject("apply")["model"].asString)
            return state
        }
        val variants = state.getAsJsonObject("variants")
        for ((_, variant) in variants.entrySet()) model(variant.asJsonObject["model"].asString)
        return variants
    }

    private fun model(name: String) {
        if (!name.startsWith("$MOD:") || !checkedModels.add(name)) return
        val model = json("$ASSETS/models/${name.substringAfter(':')}")
        model["parent"]?.let { model(it.asString) }
        for ((_, location) in model.getAsJsonObject("textures")?.entrySet().orEmpty()) {
            val texture = location.asString
            if (!texture.startsWith("$MOD:") || !textures.add(texture)) continue
            val path = "/$ASSETS/textures/${texture.substringAfter(':')}.png"
            val image = checkNotNull(javaClass.getResourceAsStream(path)) { path }.use { ImageIO.read(it) }
            check(image.width == 16 && image.height == 16) { path }
        }
    }

    private fun stairs(variants: JsonObject) {
        check(variants.size() == 40)
        val shapes = listOf("straight", "inner_left", "inner_right", "outer_left", "outer_right")
        for ((yaw, face) in directions.withIndex()) for (top in listOf(false, true)) for (shape in shapes) {
            val half = if (top) "top" else "bottom"
            val variant = variants.getAsJsonObject("facing=$face,half=$half,shape=$shape")
            val offset = when {
                !top && shape.endsWith("_left") -> -1
                top && shape.endsWith("_right") -> 1
                else -> 0
            }
            check(variant["x"].asInt == if (top) 180 else 0)
            check(variant["y"].asInt == (yaw + 3 + offset) % 4 * 90 && variant["uvlock"].asBoolean)
            val suffix = if (shape == "straight") "stairs" else "stairs_" + shape.substringBefore('_')
            check(variant["model"].asString.endsWith(suffix))
        }
    }

    private fun recipe(name: String, output: String, count: Int, cutFrom: String? = null) {
        val recipe = json("$DATA/recipe/$name")
        val result = recipe.getAsJsonObject("result")
        check(result["id"].asString == "$MOD:$output" && result["count"].asInt == count) { name }
        if (cutFrom != null) {
            check(recipe["type"].asString == "minecraft:stonecutting")
            check(recipe.getAsJsonObject("ingredient")["item"].asString == cutFrom)
        }
        recipes += "$MOD:$name"
    }

    private fun unlock(name: String) {
        val rewards = json("$DATA/advancement/recipes/building_blocks/$name").getAsJsonObject("rewards")
        for (recipe in rewards.getAsJsonArray("recipes")) unlocked += recipe.asString
    }

    private fun dyeRules(suffixes: Collection<String>) {
        fun id(path: String) = ResourceLocation.parse(path)
        val palette = SlideDyePalette()
        for (suffix in suffixes) for (source in colors) for (dye in DyeColor.entries) {
            check(palette.target(id("$MOD:${source}_$suffix"), dye) == id("$MOD:${dye.serializedName}_$suffix"))
        }
        check(palette.target(id("glass_pane"), DyeColor.LIGHT_BLUE) == id("light_blue_stained_glass_pane"))
        check(palette.target(id("light_gray_wool"), DyeColor.RED) == id("red_wool"))
        check(palette.target(id("stone"), DyeColor.WHITE) == null)
        val tile = id("$MOD:white_pool_tiles")
        fun rule(json: String) = palette.apply(tile, JsonParser.parseString(json).asJsonObject)
        rule("""{"target":"minecraft:%s_terracotta"}""")
        check(palette.target(tile, DyeColor.CYAN) == id("cyan_terracotta"))
        rule("""{"mapping":{"blue":"minecraft:ice"}}""")
        check(palette.target(tile, DyeColor.BLUE) == id("ice") && palette.target(tile, DyeColor.CYAN) == null)
        rule("""{"dyeable":false}""")
        check(palette.target(tile, DyeColor.BLUE) == null)
        rule("""{"dyeable":true}""")
        check(palette.target(tile, DyeColor.BLUE) == id("$MOD:blue_pool_tiles"))
    }
}
