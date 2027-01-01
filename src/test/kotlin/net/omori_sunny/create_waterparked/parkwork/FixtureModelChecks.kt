package net.omori_sunny.create_waterparked.parkwork

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.minecraft.client.renderer.block.model.BlockModel
import net.omori_sunny.create_waterparked.content.parkwork.WorkKind
import net.omori_sunny.create_waterparked.content.parkwork.WorkSize
import net.omori_sunny.create_waterparked.content.parkwork.WorkSpec
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.round

/** Check model faces against decoded pixels, including the actual Create
 * sprites from the test classpath. A micro part occupies one third of a block. */
internal object FixtureModelChecks {
    private fun resource(path: String) = checkNotNull(javaClass.getResourceAsStream("/assets/$path")) { path }
    private fun json(path: String) = resource("create_waterparked/models/$path.json").reader().use {
        JsonParser.parseReader(it).asJsonObject.also { data ->
            // Standalone checks have no client loader registry. Parse the
            // display transforms here and verify both child models below.
            val block = if (!data.has("loader")) data else data.deepCopy().apply {
                remove("loader")
                remove("children")
            }
            BlockModel.fromString(block.toString())
        }
    }

    private class Model(path: String, budget: Int) {
        private val data = json(if (path.startsWith("item/")) path else "block/$path")
        private val textures = data["textures"].asJsonObject
        private val images = mutableMapOf<String, BufferedImage>()
        val elements = data["elements"].asJsonArray.map { it.asJsonObject }

        fun image(face: JsonObject): BufferedImage {
            val key = face["texture"].asString.removePrefix("#")
            return images.getOrPut(key) {
                val file = textures[key].asString.replace(":", "/textures/") + ".png"
                resource(file).use { stream -> checkNotNull(ImageIO.read(stream)) { file } }
            }
        }

        init {
            val density = if (path.startsWith("micro/") || path.startsWith("item/micro_")) 32 else 16
            val units = if (density == 32) 48 else 16
            // Micro-cell seams and the original bucket lip have fixed
            // coordinates. Only the far edge may cut a texel to fit them.
            val crop = when {
                path.startsWith("micro/bucket_") -> 6
                path.startsWith("micro/spillway") || path.startsWith("micro/flume_") -> 3
                else -> 1
            }
            var count = 0
            for (e in elements) {
                val size = List(3) { e["to"].asJsonArray[it].asDouble - e["from"].asJsonArray[it].asDouble }
                for ((side, value) in e["faces"].asJsonObject.entrySet()) {
                    val face = value.asJsonObject
                    val image = image(face)
                    val uv = face["uv"].asJsonArray.mapIndexed { i, coordinate ->
                        val px = coordinate.asDouble * (if (i % 2 == 0) image.width else image.height) / 16
                        val grid = if (i >= 2) px*crop else px
                        check(coordinate.asDouble in .0..16.0 && abs(grid - round(grid)) < 1e-6) { "$path $side $face" }
                        px
                    }
                    val (u,v) = when (side) {
                        "up","down" -> 0 to 2
                        "east","west" -> 2 to 1
                        else -> 0 to 1
                    }
                    val turn = (face["rotation"]?.asInt ?: 0) % 180 != 0
                    for ((i,axis) in (if (turn) listOf(v,u) else listOf(u,v)).withIndex()) {
                        val actual = abs(uv[i+2] - uv[i]) * units / size[axis]
                        check(abs(actual - density) < 1e-5) { "$path $side $actual px/block, expected $density" }
                    }
                    count++
                }
            }
            check(count in 1..budget) { "$path has $count faces, budget $budget" }
        }
    }

    private fun shower(size: WorkSize?) {
        val path = if (size == null) "micro/showerhead" else "parkwork/showerhead_${size.name.lowercase()}"
        val model = Model(path, 48)
        val id = if (size == null) "micro_showerhead" else path.substringAfter('/')
        check(json("item/$id")["parent"].asString == "create_waterparked:block/$path")
        val plate = model.elements.single { it["from"].asJsonArray[1].asDouble == 4.0 }
        val down = plate["faces"].asJsonObject["down"].asJsonObject
        val uv = down["uv"].asJsonArray.map { it.asDouble }
        val image = model.image(down)
        val scale = if (size == null) 2.0 / 3.0 else 1.0
        // Check both sides of a texel boundary. A blocked hole or a flipped
        // panel would otherwise leave the stream emerging from a solid rim.
        fun hole(x: Double, z: Double) {
            for (offset in listOf(-.1,.1)) {
                val u = ((uv[0]+uv[2])*image.width/32 + (x+offset)*scale).toInt()
                val v = ((uv[1]+uv[3])*image.height/32 - (z+offset)*scale).toInt()
                val pixel = image.getRGB(u,v)
                check((pixel shr 16 and 255) < 60) { "$id outlet at $x, $z misses its bore" }
            }
        }
        if (size == null) {
            hole(.0,.0)
            for (d in listOf(-2.7,2.7)) { hole(d,.0); hole(.0,d) }
        } else for (jet in WorkSpec(WorkKind.SHOWERHEAD, size).jets) {
            check(jet.y == 4.0)
            hole(jet.x,jet.z)
        }
    }

    private fun JsonObject.at(end: String, axis: Int) = this[end].asJsonArray[axis].asDouble

    private fun composite(id: String, frame: String, rotor: String) {
        val icon = json("item/$id")
        check(icon["loader"].asString == "neoforge:composite")
        for ((key, parent) in mapOf("base" to frame, "drive" to rotor))
            check(icon["children"].asJsonObject[key].asJsonObject["parent"].asString == "create_waterparked:block/$parent")
    }

    private fun wheel(size: WorkSize?) {
        val spec = size?.let { WorkSpec(WorkKind.SPLASH_WHEEL, it) }
        val frame = spec?.let { "parkwork/${it.id}" } ?: "micro/wheel_frame"
        val rotor = if (size == null) "micro/wheel_rotor" else "${frame}_moving"
        composite(spec?.id ?: "micro_splash_wheel", frame, rotor)

        // A turn about X preserves the axial interval and the radius of every
        // corner. Check the whole swept envelope, including intermediate poses.
        val pivot = (spec?.pivot ?: 8).toDouble()
        val moving = Model(rotor, 144).elements
        val left = moving.minOf { it.at("from",0) }
        val right = moving.maxOf { it.at("to",0) }
        check(left + right == 16.0)
        var radius = .0
        for (e in moving) {
            e["rotation"]?.asJsonObject?.let {
                check(it["axis"].asString == "x" && it.at("origin",1) == pivot && it.at("origin",2) == 8.0)
            }
            for (y in listOf("from","to")) for (z in listOf("from","to"))
                radius = maxOf(radius, hypot(e.at(y,1) - pivot, e.at(z,2) - 8))
        }
        val headroom = (spec?.height ?: 16) - pivot
        check(radius in (headroom - 1.5)..headroom) { "$rotor radius $radius, clearance $headroom" }
        for (e in Model(frame, 48).elements) {
            if (e.at("to",0) <= left || e.at("from",0) >= right) continue
            check(!e.has("rotation") && e.at("to",1) < pivot - radius) { "$frame obstructs the rotor" }
        }
    }

    private fun bucket(size: WorkSize?) {
        val spec = size?.let { WorkSpec(WorkKind.TIPPING_BUCKET, it) }
        val frame = spec?.let { "parkwork/${it.id}" } ?: "micro/bucket_frame"
        val drum = if (size == null) "micro/bucket_drum" else "${frame}_moving"
        composite(spec?.id ?: "micro_tipping_bucket", frame, drum)

        val moving = Model(drum, 24).elements
        check(moving.none { it.has("rotation") })
        val bottom = moving.minBy { it.at("to",1) }
        val lip = moving.minBy { it.at("from",2) }
        val left = moving.minOf { it.at("from",0) }
        val right = moving.maxOf { it.at("to",0) }
        val top = moving.maxOf { it.at("to",1) }
        val base = moving.minOf { it.at("from",1) }
        val front = lip.at("from",2)
        val back = moving.maxOf { it.at("to",2) }
        val pivot = (spec?.pivot ?: 8).toDouble()
        val n = size?.span ?: 0

        // The water is inset by .03 in a micro drum and .05–.2 at normal
        // scale. At -90 degrees the lip must meet the actual launch line.
        val half = listOf(4.0,3.0,9.0,17.0)[n]
        val reach = if (spec == null) 3.75 else 3.0*n-1
        check(bottom.at("from",0) == 8-half && bottom.at("to",0) == 8+half)
        check(bottom.at("from",2) == 8-reach && bottom.at("to",2) == 8+reach)
        check(bottom.at("to",1) == pivot-reach)
        check(left == 7-half && right == 9+half)
        check(lip.at("to",1) == top && lip.at("to",2) == 8-reach)
        if (spec == null) check(top == 12.75 && front == 3.25) else {
            val jet = spec.jets[spec.jets.size / 2]
            check(top == pivot-jet.z && 8+jet.y-pivot in front..lip.at("to",2))
        }

        // Four different pairs of corners give the exact extremes of a
        // quarter-turn. This checks the entire arc, including the recoil.
        val low = pivot-hypot(pivot-base,8-front)
        val high = pivot+hypot(top-pivot,back-8)
        val near = 8-hypot(top-pivot,8-front)
        val far = 8+hypot(pivot-base,back-8)
        check(low > 0 && high < (spec?.height ?: 16))
        val radius = 8*maxOf(1,n)
        check(near > 8-radius && far < 8+radius)
        for (e in Model(frame, 64).elements) {
            check(!e.has("rotation"))
            if (e.at("to",0) <= left || e.at("from",0) >= right) continue
            val clear = e.at("to",1) < low || e.at("from",1) > high || e.at("from",2) > far || e.at("to",2) < near
            check(clear) { "$frame obstructs the drum at ${e["name"]}" }
        }
    }

    private fun fountain(size: WorkSize?) {
        val spec = size?.let { WorkSpec(WorkKind.FOUNTAIN_NOZZLE, it) }
        val path = spec?.let { "parkwork/${it.id}" } ?: "micro/nozzle"
        val rim = if (spec == null) "micro/nozzle_rim" else "parkwork/fountain_nozzle_rim"
        val model = Model(path, 100)
        val guide = Model(rim, 2).elements.single()

        // Every actual stream, including the diagonal branches, must start
        // inside a dark outlet on the top of a horizontal fitting.
        fun outlet(x: Double, y: Double, z: Double) {
            val head = model.elements.single { e ->
                val from = e["from"].asJsonArray
                val to = e["to"].asJsonArray
                y == to[1].asDouble && x in from[0].asDouble..to[0].asDouble && z in from[2].asDouble..to[2].asDouble
            }
            val top = head["faces"].asJsonObject["up"].asJsonObject
            val image = model.image(top)
            val from = head["from"].asJsonArray
            val uv = top["uv"].asJsonArray
            val scale = if (spec == null) 2.0 / 3 else 1.0
            val u = uv[0].asDouble * image.width / 16 + (x - from[0].asDouble) * scale
            val v = uv[1].asDouble * image.height / 16 + (z - from[2].asDouble) * scale
            val color = image.getRGB(u.toInt(),v.toInt())
            check((color and 255) > (color shr 16 and 255)) { "$path outlet at $x, $y, $z misses its bore" }
        }

        val top = if (spec == null) 12.0 else 16.0
        check(guide["to"].asJsonArray[1].asDouble == top)
        check(guide["to"].asJsonArray[2].asDouble < 8)
        if (spec == null) return outlet(8.0,top,8.0)
        for (jet in spec.jets) outlet(jet.x + 8,jet.y,jet.z + 8)
        val parts = resource("create_waterparked/blockstates/${spec.id}.json").reader().use {
            JsonParser.parseReader(it).asJsonObject["multipart"].asJsonArray.map { obj -> obj.asJsonObject }
        }
        for ((turn, facing) in listOf("north","east","south","west").withIndex()) for (vertical in listOf(false,true)) {
            val selected = parts.filter {
                val condition = it["when"].asJsonObject
                condition["facing"].asString == facing && (condition["vertical"]?.asBoolean ?: vertical) == vertical
            }
            val expected = if (vertical) listOf(path,rim) else listOf(path)
            check(selected.map { it["apply"].asJsonObject["model"].asString } == expected.map { "create_waterparked:block/$it" })
            check(selected.all { it["apply"].asJsonObject["y"].asInt == turn * 90 })
        }
    }

    private fun microDrain() {
        val model = Model("micro/drain", 50)
        val grille = model.elements.single { it.at("to",1) == 7.0 }
        check(grille.at("from",1) > 2.03 + 3.9)
        check(model.elements.single { it.at("from",2) == .0 }.let {
            it.at("from",0) == 5.0 && it.at("to",0) == 11.0 && it.at("from",1) == 5.0 && it.at("to",1) == 11.0
        })
        // The three open sides accept troughs. Both sides of the grate
        // must show the same openings above the full water surface.
        for (axis in listOf(0,2)) check(grille.at("from",axis) == 2.0 && grille.at("to",axis) == 14.0)
        for (side in listOf("up","down")) {
            val face = grille["faces"].asJsonObject[side].asJsonObject
            val image = model.image(face)
            val uv = face["uv"].asJsonArray
            val u = (uv[0].asDouble * image.width / 16).toInt()
            val v = (uv[1].asDouble * image.height / 16).toInt()
            for (x in 0..7) for (y in 0..7) {
                val open = x%4 in 1..2 && y%4 in 1..2
                check(image.getRGB(u+x,v+y) ushr 24 == if (open) 0 else 255) { "micro drain slot at $x,$y" }
            }
        }
    }

    private fun spillway() {
        val pieces = listOf("floor","lip","back","wall_left","wall_right","rib","neck","neck_long","flange","shoulder")
        for (piece in pieces) Model("parkwork/spillway/$piece", 6)
        for (size in WorkSize.entries) {
            val spec = WorkSpec(WorkKind.FLUME_SPILLWAY, size)
            val shell = Model("parkwork/${spec.id}", 40)
            val lip = shell.elements.single { it.at("to",1) == 9.0 && it.at("from",2) == 8.0-8*size.span &&
                it["faces"].asJsonObject.has("up") }
            check(lip.at("to",0) - lip.at("from",0) == round(spec.jets.sumOf { it.width }))
            check(spec.jets.all { it.y == lip.at("to",1) && it.z == lip.at("from",2) - 8 })
        }

        val item = json("item/micro_flume_spillway")
        check(item["loader"].asString == "neoforge:composite")
        val children = item["children"].asJsonObject
        for (part in listOf("base","left_wall","right_wall","back_pipe")) {
            val suffix = if (part == "base") "" else "_$part"
            check(children[part].asJsonObject["parent"].asString == "create_waterparked:block/micro/spillway$suffix")
        }
        val core = Model("micro/spillway", 3).elements.single()
        check(core.at("from",0) == 2.0 && core.at("to",0) == 14.0)
        check(core.at("from",2) == .0 && core.at("to",2) == 14.0 && core.at("to",1) == 2.0)
        for (side in listOf("left","right","back")) {
            for (edge in listOf("wall","pipe","flume")) Model("micro/spillway_${side}_$edge", 16)
            if (side == "back") continue
            val seam = Model("micro/spillway_${side}_join", 9).elements.single { it.at("from",2) == .0 }
            val x = if (side == "left") .0 else 14.0
            check(seam.at("from",0) == x && seam.at("to",0) == x+2 && seam.at("to",1) == 2.0)
            check(seam.at("to",2) == 14.0 && seam.at("from",1) == core.at("from",1))
        }
        Model("micro/spillway_up_pipe", 16)
        Model("micro/spillway_down_pipe", 5)
    }

    private fun microFlume() {
        val floor = Model("micro/flume_core", 26).elements.single { it.at("to",1) == 2.0 }
        val wall = Model("micro/flume_wall", 4).elements.single()
        val arm = Model("micro/flume_arm", 3).elements.single()
        for (axis in listOf(0,2)) check(floor.at("from",axis) == 2.0 && floor.at("to",axis) == 14.0)
        for (part in listOf(wall,arm)) {
            check(part.at("from",0) == 2.0 && part.at("to",0) == 14.0)
            check(part.at("from",2) == .0 && part.at("to",2) == 2.0)
        }
        check(arm.at("to",1) == 2.0 && wall.at("to",1) == 8.0)
        Model("item/micro_flume", 20)
    }

    fun run() {
        microFlume()
        microDrain()
        spillway()
        for (size in listOf(null) + WorkSize.entries) {
            shower(size)
            wheel(size)
            bucket(size)
            fountain(size)
        }
    }
}
