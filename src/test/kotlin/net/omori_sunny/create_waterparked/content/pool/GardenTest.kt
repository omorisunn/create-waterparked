package net.omori_sunny.create_waterparked.content.pool

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson
import net.omori_sunny.create_waterparked.content.pool.LotusBloom.*
import javax.imageio.ImageIO

object GardenTest {
    private const val MOD = "create_waterparked"
    private const val ASSET = "/assets/$MOD"
    private const val DATA = "/data/$MOD"
    private const val BED = "glazed_pool_planter"
    private const val VINE = "brass_vine_trellis"
    private const val LOTUS = "floating_lotus_lantern"
    private val items = listOf(BED, VINE, LOTUS)

    private fun json(path: String): JsonObject = checkNotNull(javaClass.getResourceAsStream(path)) { path }
        .bufferedReader().use { JsonParser.parseReader(it).asJsonObject }

    private fun phases() {
        check(BUD.contact() == OPEN && OPEN.advance() == FADING && FADING.advance() == BUD)
        check(FADING.contact() == OPEN && OPEN.contact() == OPEN && BUD.advance() == BUD)
        check(PINNED.advance() == PINNED && PINNED.contact() == PINNED)
        for (phase in LotusBloom.entries) {
            check(phase.brightness == if (phase == BUD) 3 else 14)
            check(phase.transient == (phase == OPEN || phase == FADING))
            check(phase.printed() == if (phase == PINNED) PINNED else BUD)
            check(phase.toggle() == if (phase == PINNED) BUD else PINNED)
        }
    }

    private fun layouts() {
        val models = mutableSetOf<String>()
        val rules = items.associateWith { key ->
            json("$ASSET/blockstates/$key.json").getAsJsonArray("multipart").map { it.asJsonObject }
        }
        fun parts(key: String, state: Map<String, String>): List<Pair<String, Int>> =
            rules.getValue(key).filter { rule ->
                rule.getAsJsonObject("when")?.entrySet()?.all {
                    state.getValue(it.key) in it.value.asString.split('|')
                } != false
            }.map { rule ->
                val part = rule.getAsJsonObject("apply")
                val name = part["model"].asString.removePrefix("$MOD:block/garden/")
                models += name
                name to (part["y"]?.asInt ?: 0)
            }

        val sides = listOf("north", "east", "south", "west")
        val switches = listOf(false, true)
        for (wet in switches) {
            for (mask in 0..15) {
                val joins = sides.mapIndexed { i, key -> key to ((mask and (1 shl i)) != 0).toString() }.toMap()
                val layers = parts(BED, joins + ("waterlogged" to wet.toString()))
                val name = if (wet) "planter_wet" else "planter_dry"
                check(layers.size == 5 && name to 0 in layers)
                for ((i, side) in sides.withIndex()) {
                    val north = joins.getValue(side).toBoolean()
                    val west = joins.getValue(sides[(i + 3) % 4]).toBoolean()
                    val trim = when {
                        north && west -> "middle"
                        north -> "west"
                        west -> "north"
                        else -> "corner"
                    }
                    check(("${name}_$trim" to 90 * i) in layers)
                }
            }
            for (axis in "xz") for (up in switches) for (down in switches) {
                val parameters = mapOf("up" to up.toString(), "down" to down.toString(),
                    "axis" to axis.toString(), "waterlogged" to wet.toString())
                val layers = parts(VINE, parameters)
                check(layers.all { it.second == if (axis == 'x') 0 else 90 })
                check(layers.map { it.first } == buildList {
                    add("trellis")
                    if (!down) add("trellis_foot")
                    if (!up) add("trellis_cap")
                })
            }
        }
        for (phase in LotusBloom.entries) {
            val layers = parts(LOTUS, mapOf("bloom" to phase.getSerializedName()))
            check(layers.map { it.first } == buildList {
                add("lotus_pad")
                add(if (phase == BUD) "lotus_bud" else "lotus_flower")
                if (phase == PINNED) add("lotus_pins")
            })
        }
        val atlases = mutableSetOf<String>()
        for (path in models.map { "block/garden/$it" } + items.map { "item/$it" }) {
            val mesh = json("$ASSET/models/$path.json")
            val tex = mesh.getAsJsonObject("textures")["all"].asString
            check(tex.startsWith("$MOD:block/pool/garden/"))
            if (atlases.add(tex)) {
                val file = "$ASSET/textures/${tex.removePrefix("$MOD:")}.png"
                val image = checkNotNull(javaClass.getResourceAsStream(file)).use { ImageIO.read(it) }
                check(image.width == 64 && image.height == 64)
            }
            for (element in mesh.getAsJsonArray("elements").map { it.asJsonObject }) {
                val low = element.getAsJsonArray("from")
                val high = element.getAsJsonArray("to")
                for (i in 0..2) {
                    val min = if (i == 1 && tex.endsWith("/lotus")) -2.0 else .0
                    check(low[i].asDouble >= min && high[i].asDouble <= 16 && low[i].asDouble < high[i].asDouble)
                }
                for ((_, f) in element.getAsJsonObject("faces").entrySet()) {
                    check(f.asJsonObject["texture"].asString == "#all")
                    check(f.asJsonObject.getAsJsonArray("uv").all { it.asDouble in .0..16.0 })
                }
            }
        }
        check(atlases.size == 3)
    }

    private fun survival() {
        fun tag(path: String) = json("/data/minecraft/tags/block/$path.json").getAsJsonArray("values").map { it.asString }
        check("$MOD:$VINE" in tag("climbable") && "$MOD:brass_pool_ladder" in tag("climbable"))
        for (item in items) {
            val key = "$MOD:$item"
            check((key in tag("mineable/pickaxe")) == (item != LOTUS))
            val recipe = json("$DATA/recipe/$item.json")
            check(recipe.getAsJsonObject("result")["id"].asString == key)
            check(recipe.getAsJsonObject("result")["count"].asInt == if (item == VINE) 4 else 2)
            val ingredients = recipe.getAsJsonObject("key")
            if (item == VINE) check(ingredients.getAsJsonObject("L")["tag"].asString == "minecraft:leaves")
            if (item == LOTUS) check(ingredients.getAsJsonObject("F")["tag"].asString == "minecraft:small_flowers")
            check(json("$DATA/advancement/recipes/building_blocks/$item.json").getAsJsonObject("rewards")
                .getAsJsonArray("recipes").single().asString == key)
            val pool = json("$DATA/loot_table/blocks/$item.json").getAsJsonArray("pools").single().asJsonObject
            check(pool.getAsJsonArray("entries").single().asJsonObject["name"].asString == key)
        }
        for (locale in listOf("en_us", "zh_cn")) {
            val labels = json("$ASSET/lang/$locale.json")
            fun text(key: String) = checkNotNull(labels[key]) { key }.asString.also { check(it.isNotBlank()) }
            for (item in items) {
                text("block.$MOD.$item")
                for (part in listOf("summary", "condition", "behaviour")) text("item.$MOD.$item.tooltip.$part")
            }
            text("block.$MOD.$LOTUS.pinned")
            text("block.$MOD.$LOTUS.automatic")
            val lesson = Lesson.D18
            val prefix = "$MOD.ponder.${lesson.key}."
            val title = text(prefix + "header")
            if (locale == "en_us") check(title == lesson.title)
            for ((index, line) in lesson.captions.withIndex()) {
                val caption = text(prefix + "text_${index + 1}")
                if (locale == "en_us") check(caption == line)
            }
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        phases()
        layouts()
        survival()
        println("PASS garden: lamp transitions, 52 states, model coverage, recipes, drops, tags and localization")
    }
}
