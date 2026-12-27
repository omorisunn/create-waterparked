package net.omori_sunny.create_waterparked.parkwork

import com.google.gson.JsonParser
import net.omori_sunny.create_waterparked.client.parkwork.BasinGeometry
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs

object BasinModelTest {
    private val assets = File("src/main/resources/assets/create_waterparked")
    private fun json(path: String) = assets.resolve("$path.json").reader().use { JsonParser.parseReader(it).asJsonObject }

    // Independent reference solid. Index faces by their occupied pixel AND outward normal.
    private class Surface(val width: Int, val depth: Int, val drain: Boolean) {
        private val pixels = IntArray(width * depth * 16)
        private fun index(x: Int, y: Int, z: Int) = x + width * (z + depth * y)
        private val normals = listOf("west", "east", "down", "up", "north", "south")
        private fun solid(x: Int, y: Int, z: Int): Boolean {
            if (x !in 0 until width || y !in 0..15 || z !in 0 until depth) return false
            if (y < 4 || x < 2 || x >= width - 2 || z < 2 || z >= depth - 2) return true
            if (!drain) return false
            val beam = if (depth == 32) z in 13..14 else z % 16 in 5..6
            return (y == 12 && beam) || (y in 13..14 && x % 8 in listOf(1, 3, 4, 6))
        }
        fun add(name: String, lo: IntArray, hi: IntArray) {
            val side = normals.indexOf(name)
            val axis = side / 2
            check(side >= 0 && (0..2).all { it == axis || hi[it] > lo[it] })
            if (side % 2 == 1) lo[axis] = hi[axis] - 1 else hi[axis] = lo[axis] + 1
            for (x in lo[0] until hi[0]) for (y in lo[1] until hi[1]) for (z in lo[2] until hi[2]) {
                val k = index(x, y, z)
                val mask = 1 shl side
                check(pixels[k] and mask == 0) { "duplicate $name at ($x,$y,$z)" }
                pixels[k] = pixels[k] or mask
            }
        }
        fun verify() {
            for (x in 0 until width) for (y in 0..15) for (z in 0 until depth) {
                val mask = pixels[index(x, y, z)]
                val occupied = solid(x, y, z)
                if (!occupied && mask == 0) continue
                for (side in normals.indices) {
                    val delta = if (side % 2 == 1) 1 else -1
                    val exposed = occupied && !solid(x + (if (side < 2) delta else 0),
                        y + (if (side in 2..3) delta else 0), z + (if (side >= 4) delta else 0))
                    check((mask and (1 shl side) != 0) == exposed) {
                        "$width x $depth drain=$drain: ${if (exposed) "missing" else "internal"} ${normals[side]} at ($x,$y,$z)"
                    }
                }
            }
        }
    }

    private fun assembly(drain: Boolean, depth: Int, extra: Int = 0, caps: Int = 0, split: Boolean = false): List<String> {
        val width = depth + extra
        val surface = Surface(width, depth, drain)
        val offset = if (drain && depth == 32) 8 else 0
        val result = mutableListOf<String>()
        for (x in -offset until width step 16) for (z in -offset until depth step 16) {
            val origin = if (depth == 48) 16 else offset
            val first = maxOf(0, -x); val last = minOf(16, width - x)
            // An extension ghost can own just the second half of an otherwise full drain cell.
            val span = if (split) 8 else 16
            for (start in first until last step span) {
                val end = minOf(last, start + span)
                val edges = (if (x + start == 0) 1 else 0) + (if (x + end == width) 2 else 0) +
                    (if (z <= 0) 4 else 0) + (if (z + 16 >= depth) 8 else 0)
                val tile = BasinGeometry(drain, x == origin && z == origin, start, end,
                    maxOf(0, -z), minOf(16, depth - z), edges, caps)
                for (q in tile.faces()) {
                    val name = q.side.name.lowercase()
                    check(q.x0 in tile.x0..q.x1 && q.x1 <= tile.x1 && q.z0 in tile.z0..q.z1 && q.z1 <= tile.z1)
                    check(q.y0 in 0..q.y1 && q.y1 <= 16)
                    val uv = q.uv()
                    val horizontal = name == "up" || name == "down"
                    val dx = if (name == "west" || name == "east") q.z1 - q.z0 else q.x1 - q.x0
                    val dy = if (horizontal) q.z1 - q.z0 else q.y1 - q.y0
                    check(uv.all { it in 0f..16f } && (uv[2] - uv[0]) * 4 == dx.toFloat() && (uv[3] - uv[1]) * 4 == dy.toFloat()) { "stretched $q" }
                    val lo = intArrayOf(q.x0 + x, q.y0, q.z0 + z)
                    val hi = intArrayOf(q.x1 + x, q.y1, q.z1 + z)
                    surface.add(name, lo, hi)
                    result += "$name ${lo.toList()} ${hi.toList()} ${uv.toList()}"
                }
            }
        }
        surface.verify()
        return result.sorted()
    }

    private fun staticModel(id: String, size: Int) {
        val model = "create_waterparked:block/parkwork/$id"
        val item = json("models/item/$id")
        val cornerAnchor = id == "flume_large"
        val states = json("blockstates/$id")["variants"].asJsonObject
        if (cornerAnchor) check(states[""].asJsonObject["model"].asString == model)
        else for ((turn, side) in listOf("north", "east", "south", "west").withIndex()) {
            val state = states["facing=$side"].asJsonObject
            check(state["model"].asString == model && state["y"].asInt == turn * 90)
        }
        if (!cornerAnchor) check(item["parent"].asString == model && !item.has("elements"))
        val gui = item["display"].asJsonObject["gui"].asJsonObject
        check(gui["scale"].asJsonArray.all { abs(it.asDouble * size - .65) < .001 })
        val block = json("models/block/parkwork/$id")
        val body = if (cornerAnchor) item else block
        val min = 8 - 8 * size
        val max = 8 + 8 * size
        val parts = body["elements"].asJsonArray
        if (cornerAnchor) {
            // The two-block trough uses the NW corner in the world, but the centre when held or dropped.
            val aligned = block["elements"].asJsonArray
            check(parts.size() == aligned.size())
            for ((i, part) in parts.withIndex()) {
                val world = aligned[i].asJsonObject
                check(part.asJsonObject["faces"] == world["faces"])
                for (key in listOf("from", "to")) for (a in 0..2) {
                    val delta = world[key].asJsonArray[a].asInt - part.asJsonObject[key].asJsonArray[a].asInt
                    check(delta == if (a == 1) 0 else 8)
                }
            }
        }
        for (a in 0..2) {
            val low = parts.minOf { it.asJsonObject["from"].asJsonArray[a].asDouble }
            val high = parts.maxOf { it.asJsonObject["to"].asJsonArray[a].asDouble }
            check(low == (if (a == 1) 0 else min).toDouble() && high == (if (a == 1) 16 else max).toDouble()) {
                "$id inventory axis $a is not centred: $low..$high"
            }
        }
        val surface = Surface(size * 16, size * 16, id.startsWith("return_drain"))
        val faces = mutableListOf<String>()
        for (part in parts) {
            fun point(key: String) = IntArray(3) { a -> part.asJsonObject[key].asJsonArray[a].asInt - if (a == 1) 0 else min }
            for ((name, data) in part.asJsonObject["faces"].asJsonObject.entrySet()) {
                val lo = point("from"); val hi = point("to")
                surface.add(name, lo, hi)
                check(data.asJsonObject["texture"].asString == "#basin")
                val uv = data.asJsonObject["uv"].asJsonArray.map { it.asFloat }
                faces += "$name ${lo.toList()} ${hi.toList()} $uv"
            }
        }
        surface.verify()
        check(faces.sorted() == assembly(id.startsWith("return_drain"), 16 * size)) { "$id static and tiled geometry differ" }
        val texture = body["textures"].asJsonObject["basin"]
        check(texture?.asString == "create_waterparked:block/parkwork/basin") { "$id is not using the enamel basin atlas" }
    }

    fun run() {
        for ((i, name) in listOf("medium", "large", "jumbo").withIndex()) {
            staticModel("return_drain_$name", i + 1)
            staticModel("flume_$name", i + 1)
            for (extra in listOf(16, 32)) for (drain in listOf(false, true)) assembly(drain, 16 * (i + 1), extra)
        }
        assembly(true, 32, extra = 16, split = true)
        assembly(true, 32, extra = 48, split = true)
        check((0..15).map { assembly(false, 16, caps = it) }.distinct().size == 16)
        for (id in listOf("flume_cell", "return_drain_cell")) {
            val state = json("blockstates/$id")["variants"].asJsonObject[""].asJsonObject["model"].asString
            val cell = json("models/${state.substringAfter(':')}")
            check(cell["elements"].asJsonArray.size() == 0)
            check(cell["textures"].asJsonObject["particle"].asString == "create_waterparked:block/parkwork/basin")
        }
        val atlas = ImageIO.read(assets.resolve("textures/block/parkwork/basin.png"))
        check(atlas.width == 64 && atlas.height == 64)
        println("PASS: 6 centred basin items match tiled shells; 12 extensions, 2 half-slice joins, 16 valve masks, UV scale and normals")
    }

    @JvmStatic fun main(args: Array<String>) = run()
}
