package net.omori_sunny.create_waterparked.content.pool

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.minecraft.core.Direction
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson
import javax.imageio.ImageIO
import kotlin.math.abs

object GlasshouseTest {
    private const val MOD = "create_waterparked"
    private const val ASSET = "/assets/$MOD"
    private const val DATA = "/data/$MOD"
    private const val CLEAR = "brass_skylight"
    private const val SMOKED = "smoked_brass_skylight"
    private const val BEAM = "brass_ridge_light"
    private val headings = listOf(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST)

    private fun json(path: String): JsonObject = checkNotNull(javaClass.getResourceAsStream(path)) { path }
        .bufferedReader().use { JsonParser.parseReader(it).asJsonObject }

    private fun connections() {
        val options = headings + listOf(null)
        val seen = mutableSetOf<SkylightProfile>()
        for (up in headings) for (l in options) for (r in options) for (front in options) for (back in options) {
            val shape = SkylightProfile.resolve(up, l, r, front, back)
            fun reflect(d: Direction?) = if (d == null || d.axis == up.axis) d else d.opposite
            val mirror = SkylightProfile.resolve(up, reflect(r), reflect(l), reflect(front), reflect(back))
            val turned = SkylightProfile.resolve(up.clockWise, l?.clockWise, r?.clockWise, front?.clockWise, back?.clockWise)
            check(mirror == shape.reflected() && turned == shape && shape.reflected().reflected() == shape)
            if (l == up && r == up) check(shape == SkylightProfile.THROUGH)
            if (l != up && r != up) check(shape == SkylightProfile.SINGLE)
            seen += shape
        }
        check(seen == SkylightProfile.entries.toSet())
    }

    private fun model(name: String) = json("$ASSET/models/block/glasshouse/$name.json")

    private fun art() {
        for (name in listOf("clear", "smoked", "hardware")) {
            val path = "$ASSET/textures/block/pool/glasshouse/$name.png"
            val png = checkNotNull(javaClass.getResourceAsStream(path)).use { ImageIO.read(it) }
            val size = if (name == "hardware") 64 else 32
            check(png.width == size && png.height == size)
            val alpha = png.getRGB(15, 14) ushr 24
            check(when (name) {
                "hardware" -> alpha == 255
                "smoked" -> alpha in 120..200
                else -> alpha in 1..90
            })
        }
        for (form in listOf("slope", "hip", "valley")) {
            val glass = model("${form}_pane").getAsJsonArray("elements").map { it.asJsonObject }
            // Check every projected pixel. A corner has one brass step per 2 × 2 diagonal cell.
            for (x in 0..15) for (z in 0..15) {
                val matching = glass.filter {
                    val from = it.getAsJsonArray("from")
                    val to = it.getAsJsonArray("to")
                    x + .5 in from[0].asDouble..to[0].asDouble && z + .5 in from[2].asDouble..to[2].asDouble
                }
                if (form != "slope" && x / 2 + z / 2 == 7) {
                    check(matching.isEmpty())
                    continue
                }
                val rotation = matching.single().getAsJsonObject("rotation")
                val north = form == "slope" || (form == "hip") == (x + z > 15)
                check(rotation["axis"].asString == if (north) "x" else "z")
                check(rotation["angle"].asInt == 45 && rotation["rescale"].asBoolean)
            }
        }
    }

    private fun panels() {
        val meshes = mutableSetOf("lintel", "upright", "item")
        for ((block, color) in mapOf(CLEAR to "clear", SMOKED to "smoked")) {
            val rules = json("$ASSET/blockstates/$block.json").getAsJsonArray("multipart").map { it.asJsonObject }
            for ((turn, d) in headings.withIndex()) for (profile in SkylightProfile.entries) for (wet in listOf(true, false)) {
                val state = mapOf("facing" to d.serializedName, "profile" to profile.getSerializedName(),
                    "waterlogged" to wet.toString())
                val parts = rules.filter { rule ->
                    rule.getAsJsonObject("when").entrySet().all { state[it.key] in it.value.asString.split('|') }
                }.map { it.getAsJsonObject("apply") }
                val corner = profile.name.startsWith("HIP") || profile.name.startsWith("VALLEY")
                val angle = if (corner && profile.name.endsWith("LEFT")) (turn + 3) % 4 else turn
                check(parts.size == if (corner) 2 else 4)
                check(parts.all { it["y"].asInt == angle * 90 })
                val names = parts.map { it["model"].asString.substringAfterLast('/') }
                val pane = model(names.single { it.startsWith(color) })
                check(pane["render_type"].asString == "minecraft:translucent")
                check(pane.getAsJsonObject("textures")["pane"].asString == "$MOD:block/pool/glasshouse/$color")
                meshes += pane["parent"].asString.substringAfterLast('/')
                meshes += names.filterNot { it.startsWith(color) }
            }
            check(json("$ASSET/models/item/$block.json").getAsJsonObject("textures")["pane"]
                .asString.endsWith("/$color"))
        }
        val variants = json("$ASSET/blockstates/$BEAM.json").getAsJsonObject("variants")
        for (axis in "xyz") {
            val spec = variants.getAsJsonObject("axis=$axis")
            check(spec["model"].asString.endsWith(if (axis == 'y') "/upright" else "/lintel"))
            check((spec.get("y")?.asInt ?: 0) == if (axis == 'x') 90 else 0)
        }
        for (name in meshes) for (element in model(name).getAsJsonArray("elements").map { it.asJsonObject }) {
            val a = element.getAsJsonArray("from")
            val b = element.getAsJsonArray("to")
            for (i in 0..2) check(a[i].asDouble >= .0 && b[i].asDouble <= 16 && a[i].asDouble < b[i].asDouble)
            if (element.has("rotation")) {
                val across = if (element.getAsJsonObject("rotation")["axis"].asString == "x") 2 else 0
                for (i in listOf(a, b)) for (j in listOf(a, b)) {
                    val offset = abs(i[1].asDouble - 8) + abs(j[across].asDouble - 8)
                    check(offset <= 8.000001) { "$name protrudes by ${offset - 8}" }
                }
            }
            for ((_, value) in element.getAsJsonObject("faces").entrySet()) {
                val face = value.asJsonObject
                check(face["texture"].asString in setOf("#trim", "#pane"))
                check(face.getAsJsonArray("uv").all { it.asDouble in .0..16.0 })
            }
        }
    }

    private fun survival() {
        val tools = json("/data/minecraft/tags/block/mineable/pickaxe.json").getAsJsonArray("values")
        for (id in listOf(CLEAR, SMOKED, BEAM)) {
            val key = "$MOD:$id"
            val recipe = json("$DATA/recipe/$id.json")
            check(recipe.getAsJsonObject("result")["id"].asString == key)
            check(recipe.getAsJsonObject("result")["count"].asInt == if (id == BEAM) 3 else 6)
            if (id != BEAM) {
                val glass = recipe.getAsJsonObject("key").getAsJsonObject("G")["item"].asString
                check(glass == if (id == CLEAR) "minecraft:glass" else "minecraft:tinted_glass")
                check(recipe.getAsJsonArray("pattern").map { it.asString } == listOf("  G", " GN", "GNB"))
            }
            check(json("$DATA/advancement/recipes/building_blocks/$id.json").getAsJsonObject("rewards")
                .getAsJsonArray("recipes").single().asString == key)
            val pool = json("$DATA/loot_table/blocks/$id.json").getAsJsonArray("pools").single().asJsonObject
            check(pool.getAsJsonArray("entries").single().asJsonObject["name"].asString == key)
            check(tools.count { it.asString == key } == 1)
        }
        for (locale in listOf("en_us", "zh_cn")) {
            val labels = json("$ASSET/lang/$locale.json")
            fun text(key: String) = checkNotNull(labels[key]) { key }.asString.also { check(it.isNotBlank()) }
            for (id in listOf(CLEAR, SMOKED, BEAM)) {
                text("block.$MOD.$id")
                for (part in listOf("summary", "condition", "behaviour")) text("item.$MOD.$id.tooltip.$part")
            }
            val lesson = Lesson.D17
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
        connections()
        art()
        panels()
        survival()
        println("PASS glasshouse: 2,500 join configurations, 134 roof and light states, meshes, survival and two languages")
    }
}
