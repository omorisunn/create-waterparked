package net.omori_sunny.create_waterparked.content.pool

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.minecraft.core.Direction
import net.minecraft.world.item.DyeColor
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson
import javax.imageio.ImageIO
import kotlin.math.pow

object DirectoryTest {
    private const val MOD = "create_waterparked"
    private const val ASSET = "/assets/$MOD"
    private const val DATA = "/data/$MOD"
    private const val BOARD = "brass_directory_board"
    private const val POST = "brass_directory_post"
    private val sides = listOf(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST)

    private fun json(path: String): JsonObject = checkNotNull(javaClass.getResourceAsStream(path)) { path }
        .bufferedReader().use { JsonParser.parseReader(it).asJsonObject }

    private fun navigation() {
        check(ParkDestination.entries.size == 8 && DirectoryArrow.entries.size == 4)
        for (destination in ParkDestination.entries) {
            var symbol = destination
            val cycle = buildSet { repeat(8) { add(symbol); symbol = symbol.next() } }
            check(cycle.size == 8 && symbol == destination)
        }
        for (side in sides) for (back in listOf(false, true)) {
            val right = (if (back) side.opposite else side).counterClockWise
            val dx = .3 * right.stepX
            val dz = .3 * right.stepZ
            check(DirectoryArrow.hitArrow(side, back, dx, dz))
            check(!DirectoryArrow.hitArrow(side, back, -dx, -dz))
            for (arrow in DirectoryArrow.entries) {
                check(arrow.visible(back).visible(back) == arrow)
                val edited = arrow.visible(back).next().visible(back)
                check(edited.visible(back) == arrow.visible(back).next())
            }
        }
    }

    private fun contrast() {
        fun light(rgb: Int): Double {
            fun value(shift: Int): Double {
                val v = (rgb ushr shift and 255) / 255.0
                return if (v <= .04045) v / 12.92 else ((v + .055) / 1.055).pow(2.4)
            }
            return .2126 * value(16) + .7152 * value(8) + .0722 * value(0)
        }
        val enamels = DyeColor.entries.map { DirectoryEnamel.tint(it, 0) }
        check(enamels.toSet().size == 16)
        for (dye in DyeColor.entries) {
            val ground = light(DirectoryEnamel.tint(dye, 0))
            val ink = light(DirectoryEnamel.tint(dye, 1))
            check((maxOf(ink, ground) + .05) / (minOf(ink, ground) + .05) >= 6.0) { "Faint ink on $dye" }
            check(DirectoryEnamel.tint(dye, -1) == -1)
        }
        val file = "$ASSET/textures/block/pool/directory/symbols.png"
        val image = checkNotNull(javaClass.getResourceAsStream(file)).use { ImageIO.read(it) }
        check(image.width == 64 && image.height == 64)
        val masks = (0..11).map { n ->
            (0..255).map { i -> image.getRGB(16 * (n % 4) + i % 16, 16 * (n / 4) + i / 16) }
        }
        check(masks.toSet().size == 12)
        for (mask in masks) {
            check(mask.count { it == -1 } in 45..155 && mask.all { it == 0 || it == -1 })
        }
        for (dir in 0..3) for (x in 0..15) for (y in 0..15)
            check(masks[8 + dir][x + 16 * y] == masks[8 + (dir + 1) % 4][15 - y + x * 16])
    }

    private fun layouts() {
        val models = mutableMapOf<String, JsonObject>()
        fun mesh(name: String) = models.getOrPut(name) { json("$ASSET/models/block/directory/$name.json") }
        val rules = listOf(BOARD, POST).associateWith { key ->
            json("$ASSET/blockstates/$key.json").getAsJsonArray("multipart").map { it.asJsonObject }
        }
        fun parts(id: String, state: Map<String, String>) = rules.getValue(id).filter { rule ->
            rule.getAsJsonObject("when")?.entrySet()?.all { state.getValue(it.key) in it.value.asString.split('|') } != false
        }.map { it.getAsJsonObject("apply") }
        for ((i, side) in sides.withIndex()) for (face in listOf("floor", "wall", "ceiling"))
            for (destination in ParkDestination.entries) for (arrow in DirectoryArrow.entries) for (wet in listOf(true, false)) {
                val state = mapOf("face" to face, "facing" to side.serializedName,
                    "destination" to destination.getSerializedName(), "arrow" to arrow.getSerializedName(),
                    "waterlogged" to wet.toString())
                val layers = parts(BOARD, state)
                check(layers.size == if (face == "wall") 3 else 4)
                check(layers.all { (it.get("y")?.asInt ?: 0) == 90 * i })
                val names = layers.map { it["model"].asString.substringAfterLast('/') }
                val prefix = if (face == "wall") "wall_" else "center_"
                check(prefix + "frame" in names && (face == "wall" || face in names))
                for (icon in listOf(destination.getSerializedName(), arrow.getSerializedName())) {
                    val model = prefix + icon
                    check(model in names)
                    val glyphs = mesh(model).getAsJsonArray("elements")
                    check(glyphs.size() == if (face == "wall") 1 else 2)
                    for ((j, glyph) in glyphs.withIndex()) {
                        val sideName = if (j == 0) "north" else "south"
                        val mask = glyph.asJsonObject.getAsJsonObject("faces").getAsJsonObject(sideName)
                        check(mask["tintindex"].asInt == 1 && mask["texture"].asString == "#symbols")
                        val uv = mask.getAsJsonArray("uv")
                        val index = if (icon == arrow.getSerializedName()) arrow.visible(j == 1).ordinal + 8 else destination.ordinal
                        check(uv[0].asInt == index % 4 * 4 && uv[1].asInt == index / 4 * 4)
                    }
                }
                names.forEach { mesh(it) }
            }
        for (mask in 0..127) {
            val state = listOf("north", "east", "south", "west", "up", "down", "waterlogged")
                .mapIndexed { i, key -> key to ((mask and (1 shl i)) != 0).toString() }.toMap()
            val layers = parts(POST, state)
            val names = layers.map { it["model"].asString.substringAfterLast('/') }
            check(names.count { it == "post_arm" } == Integer.bitCount(mask and 15))
            check(("post_cap" in names) == (mask and 16 == 0))
            check(("post_foot" in names) == (mask and 32 == 0))
            names.forEach { mesh(it) }
        }
        for (key in listOf(BOARD, POST)) models[key] = json("$ASSET/models/item/$key.json")
        check(models.size == 34)
        for (model in models.values) for (element in model.getAsJsonArray("elements")) {
            val lo = element.asJsonObject.getAsJsonArray("from")
            val hi = element.asJsonObject.getAsJsonArray("to")
            for (axis in 0..2) check(lo[axis].asDouble >= 0 && hi[axis].asDouble <= 16 && lo[axis].asDouble < hi[axis].asDouble)
            for ((_, value) in element.asJsonObject.getAsJsonObject("faces").entrySet()) {
                val face = value.asJsonObject
                check(face.getAsJsonArray("uv").all { it.asDouble in .0..16.0 })
                if (face.has("tintindex")) check(face.getAsJsonObject("neoforge_data")["block_light"].asInt == 14)
            }
        }
    }

    private fun survival() {
        val tools = json("/data/minecraft/tags/block/mineable/pickaxe.json").getAsJsonArray("values").map { it.asString }
        for (item in listOf(BOARD, POST)) {
            val id = "$MOD:$item"
            check(id in tools)
            val recipe = json("$DATA/recipe/$item.json")
            check(recipe.getAsJsonObject("result")["id"].asString == id)
            check(recipe.getAsJsonObject("result")["count"].asInt == 2)
            check(json("$DATA/advancement/recipes/building_blocks/$item.json").getAsJsonObject("rewards")
                .getAsJsonArray("recipes").single().asString == id)
            val pool = json("$DATA/loot_table/blocks/$item.json").getAsJsonArray("pools").single().asJsonObject
            val drop = pool.getAsJsonArray("entries").single().asJsonObject
            check(drop["name"].asString == id)
            if (item == BOARD) check(drop.getAsJsonArray("functions").single().asJsonObject.getAsJsonArray("include")
                .single().asString == "minecraft:base_color")
        }
        for (locale in listOf("en_us", "zh_cn")) {
            val labels = json("$ASSET/lang/$locale.json")
            fun text(key: String) = checkNotNull(labels[key]) { key }.asString.also { check(it.isNotBlank()) }
            for (item in listOf(BOARD, POST)) {
                text("block.$MOD.$item")
                for (part in listOf("summary", "condition", "behaviour")) text("item.$MOD.$item.tooltip.$part")
            }
            val format = text("$MOD.directory.read")
            check("%1\$s" in format && "%2\$s" in format)
            for (dest in ParkDestination.entries) text("$MOD.directory.destination.${dest.getSerializedName()}")
            for (arrow in DirectoryArrow.entries) text("$MOD.directory.arrow.${arrow.getSerializedName()}")
            val lesson = Lesson.D20
            val prefix = "$MOD.ponder.${lesson.key}."
            val title = text(prefix + "header")
            if (locale == "en_us") check(title == lesson.title)
            for ((i, line) in lesson.captions.withIndex()) {
                val caption = text(prefix + "text_${i + 1}")
                if (locale == "en_us") check(caption == line)
            }
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        navigation()
        contrast()
        layouts()
        survival()
        println("PASS park directory: 896 states, 16 enamel pairs, 12 masks, front and back controls, drops and localization")
    }
}
