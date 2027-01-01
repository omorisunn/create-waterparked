package net.omori_sunny.create_waterparked.content.roller

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.omori_sunny.create_waterparked.client.flywheel.RollerConveyorSpin
import net.omori_sunny.create_waterparked.client.item.WaterslideItemTooltips
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Checks the actual baked-model inputs, including the copy of each rotating partial in the item. */
internal object RollerModelTest {
    private const val PATH = "block/roller_conveyor/"
    private const val ID = "create_waterparked:$PATH"

    private fun resource(path: String) = checkNotNull(javaClass.getResourceAsStream("/assets/$path")) { path }
    private fun model(path: String) = resource("create_waterparked/models/$path.json").bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
    private fun JsonObject.vector(key: String) = getAsJsonArray(key).map { it.asDouble }
    private fun JsonObject.radians() = Math.toRadians(get("angle").asDouble)

    private fun elements(name: String): List<JsonObject> {
        val root = model(PATH + name)
        val textures = root["textures"].asJsonObject.entrySet().associate { (id, ref) ->
            val namespace = ref.asString.substringBefore(':')
            val path = ref.asString.substringAfter(':')
            "#$id" to resource("$namespace/textures/$path.png").use { ImageIO.read(it) }
        }
        if (name == "roller") {
            // Even the last mip must be opaque. A strip of opaque texels on a transparent
            // shaft sprite is contaminated once the sampler takes in the surrounding pixels.
            for (image in textures.values) for (x in 0 until image.width) for (y in 0 until image.height)
                check(image.getRGB(x, y) ushr 24 == 255) { "Non-opaque spindle mip source at $x,$y" }
        }
        val stripMeans = mutableListOf<Double>()
        val parts = root["elements"].asJsonArray.map { it.asJsonObject }
        for (element in parts) {
            val (dx, dy, dz) = element.vector("to").zip(element.vector("from")) { end, start -> end - start }
            for ((side, value) in element["faces"].asJsonObject.entrySet()) {
                val face = value.asJsonObject
                val image = textures.getValue(face["texture"].asString)
                val (u, v, endU, endV) = face.vector("uv")
                val (width, height) = when (side) {
                    "up", "down" -> dx to dz
                    "east", "west" -> dz to dy
                    else -> dx to dy
                }
                val turn = (face["rotation"]?.asInt ?: 0) % 180 != 0
                check(abs((endU - u) * image.width / 16 - if (turn) height else width) < 1e-5 &&
                    abs((endV - v) * image.height / 16 - if (turn) width else height) < 1e-5) {
                    "Expected 16 texels per block on $name ${element["name"]} $side"
                }
                val xs = (u * image.width / 16).toInt() until ceil(endU * image.width / 16).toInt()
                val ys = (v * image.height / 16).toInt() until ceil(endV * image.height / 16).toInt()
                var luma = 0.0
                for (x in xs) for (y in ys) {
                    val rgb = image.getRGB(x, y)
                    check(rgb ushr 24 == 255) { "Transparent pixel in $name at $x,$y" }
                    luma += .2126 * (rgb shr 16 and 255) + .7152 * (rgb shr 8 and 255) + .0722 * (rgb and 255)
                }
                if (name == "roller") stripMeans += luma / xs.count() / ys.count()
            }
        }
        // A bright strip alternating with dark shaft texels made all six rollers flash at once.
        if (name == "roller") check(stripMeans.max() - stripMeans.min() < 12) { "Spindle brightness: $stripMeans" }
        return parts
    }

    private fun sleeve() {
        val normals = mutableSetOf<Int>()
        for (part in elements("roller")) {
            val (x0, y0, z0) = part.vector("from")
            val (x1, y1, z1) = part.vector("to")
            check(x0 in 0.0..2.0 && x1 in 14.0..16.0)
            check(y1 + y0 == 16.0 && z1 + z0 == 16.0)
            val rotation = part.getAsJsonObject("rotation")
            if (rotation != null) {
                check(rotation["axis"].asString == "x" && rotation.vector("origin").all { it == 8.0 })
                check(rotation["rescale"]?.asBoolean != true)
            }
            val angle = rotation?.get("angle")?.asDouble ?: 0.0
            for (side in part["faces"].asJsonObject.keySet()) {
                val face = listOf("up", "south", "down", "north").indexOf(side)
                check(face >= 0 && angle % 45 == 0.0 && normals.add((face * 90 + angle.toInt()).mod(360)))
                val width = if (face % 2 == 0) z1 - z0 else y1 - y0
                val diameter = if (face % 2 == 0) y1 - y0 else z1 - z0
                check(width == RollerConveyorSpin.SPINDLE_SIDE)
                // Flats must meet exactly along their edges, with no open or overlapping strips.
                check(abs(diameter * tan(Math.PI / RollerConveyorSpin.SPINDLE_FACES) - width) < 1e-6)
                check(hypot(diameter, width) < RollerConveyorSpin.ROLLER_PITCH)
            }
        }
        check(normals.size == RollerConveyorSpin.SPINDLE_FACES)
    }

    private fun hinge() {
        check(elements("shaft_inserted").size == 2)
        val frame = elements("block")
        val hinge = elements("inserted")
        check(frame.size == 2 && hinge.size == 10)
        check(hinge.take(frame.size) == frame)
        check(frame.none { it.has("rotation") })
        check(hinge.count { it.getAsJsonObject("rotation")?.get("angle")?.asDouble?.let(::abs) == 22.5 } == 4)
        for (part in hinge.drop(frame.size)) {
            // Put the shaft centre into each local frame. Even the corners of a rotating 4x4 shaft must clear it.
            val (x0, y0, z0) = part.vector("from")
            val (x1, y1, z1) = part.vector("to")
            if (x0 >= 2 && x1 <= 14) {
                check(x0 == 2.0 || x1 == 14.0) // Inner plate touches only the pin's flat end.
                continue
            }
            val rotation = part.getAsJsonObject("rotation")
            val angle = rotation?.radians() ?: 0.0
            val (_, cy, cz) = rotation?.vector("origin") ?: listOf(8.0, 8.0, 8.0)
            val y = cy + (8 - cy) * cos(angle) + (8 - cz) * sin(angle)
            val z = cz - (8 - cy) * sin(angle) + (8 - cz) * cos(angle)
            check(hypot(y - y.coerceIn(y0, y1), z - z.coerceIn(z0, z1)) > sqrt(8.0))
        }
    }

    private fun tooltipSections() {
        check(WaterslideItemTooltips.extraSection("inflatable_boat_1x2") == null)
        for (locale in listOf("en_us", "zh_cn")) {
            val lang = resource("create_waterparked/lang/$locale.json").bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
            for ((name, section) in mapOf("roller_conveyor" to "shore", "brass_plier" to "dial")) {
                check(WaterslideItemTooltips.extraSection(name) == section)
                for (suffix in listOf("summary", "condition", "behaviour", "$section.condition", "$section.behaviour")) {
                    val key = "item.create_waterparked.$name.tooltip.$suffix"
                    val line = checkNotNull(lang[key]) { "$locale $key" }.asString
                    check(line.isNotBlank() && line.count { it == '_' } % 2 == 0) { "$locale $key" }
                }
            }
        }
    }

    fun run() {
        tooltipSections()
        sleeve()
        hinge()
        check(model("item/roller_conveyor")["parent"].asString == ID + "item")
        val item = model(PATH + "item")
        check(item["loader"].asString == "neoforge:composite")
        val parts = item["children"].asJsonObject
        check(parts["frame"].asJsonObject["parent"].asString == ID + "block")
        check(parts.size() == RollerConveyorSpin.ROLLER_COUNT + 1)
        repeat(RollerConveyorSpin.ROLLER_COUNT) { slot ->
            val roller = parts["spindle_$slot"].asJsonObject
            check(roller["parent"].asString == ID + "roller")
            val (x, y, z) = roller["transform"].asJsonObject.vector("translation")
            check(x == 0.0 && y + .5 == RollerConveyorSpin.ROLLER_CENTRE_Y.toDouble())
            check(abs(z + .5 - RollerConveyorSpin.rollerSlice(slot)) < 1e-6)
        }
    }
}
