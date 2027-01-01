package net.omori_sunny.create_waterparked.content.pool

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import javax.imageio.ImageIO
import kotlin.math.abs

/** Test the baked model inputs, including which physical edge each reflected UV samples. */
object TerraceTest {
    private const val MOD = "create_waterparked"
    private const val ASSETS = "/assets/$MOD"
    private const val DATA = "/data/$MOD"
    private val yaw = mapOf("north" to 0, "east" to 90, "south" to 180, "west" to 270)
    private val colors = PoolArchitecture.awningColors.map { it.serializedName }

    private fun json(path: String) = checkNotNull(javaClass.getResourceAsStream("$path.json")) { path }
        .bufferedReader().use { JsonParser.parseReader(it).asJsonObject }

    private fun texture(name: String, size: Int) = checkNotNull(javaClass
        .getResourceAsStream("$ASSETS/textures/block/pool/terrace/$name.png")) { name }.use {
        ImageIO.read(it).also { image -> check(image.width == size && image.height == size) { name } }
    }

    private fun variants(id: String) = json("$ASSETS/blockstates/$id").getAsJsonObject("variants")

    private fun windowMasks() {
        val atlas = texture("window", 64)
        fun checkCell(face: JsonObject) {
            val (u1, v1, u2, v2) = face.getAsJsonArray("uv").map { it.asDouble }
            check(abs(u2 - u1) * atlas.width / 16 == 16.0 && abs(v2 - v1) * atlas.height / 16 == 16.0)
            check(listOf(u1, v1, u2, v2).all { it in 0.0..16.0 && it % 4 == 0.0 })
        }
        val item = json("$ASSETS/models/item/brass_pool_window").getAsJsonArray("elements")
            .single().asJsonObject.getAsJsonObject("faces")
        check(item.size() == 6)
        item.entrySet().forEach { checkCell(it.value.asJsonObject) }
        val parts = json("$ASSETS/blockstates/brass_pool_window").getAsJsonArray("multipart").map {
            val part = it.asJsonObject
            val whenState = part.getAsJsonObject("when").entrySet().associate { (k, v) -> k to v.asBoolean }
            val name = part.getAsJsonObject("apply")["model"].asString.substringAfter(':')
            val model = json("$ASSETS/models/$name")
            check(model["render_type"].asString == "minecraft:cutout" && whenState.size == 4)
            val faces = model.getAsJsonArray("elements").single().asJsonObject.getAsJsonObject("faces")
            faces.entrySet().forEach { checkCell(it.value.asJsonObject) }
            whenState to faces
        }
        // Clockwise from the top, as seen while looking directly at each exterior face.
        val edges = mapOf(
            "north" to listOf("up", "west", "down", "east"), "south" to listOf("up", "east", "down", "west"),
            "east" to listOf("up", "north", "down", "south"), "west" to listOf("up", "south", "down", "north"),
            "up" to listOf("north", "east", "south", "west"), "down" to listOf("south", "east", "north", "west")
        )
        val samples = listOf(.5 to .02, .98 to .5, .5 to .98, .02 to .5)
        check(parts.size == 48)
        repeat(64) { mask ->
            val connected = edges.keys.withIndex().associate { (i, side) -> side to (mask and (1 shl i) != 0) }
            val hits = parts.filter { (whenState, _) -> whenState.all { (key, expected) -> connected[key] == expected } }
            check(hits.size == 3)
            val seen = mutableSetOf<String>()
            for ((_, faces) in hits) for ((side, face) in faces.entrySet()) {
                check(seen.add(side) && face.asJsonObject["cullface"].asString == side)
                val (u1, v1, u2, v2) = face.asJsonObject.getAsJsonArray("uv").map { it.asDouble }
                fun solid(x: Double, y: Double): Boolean {
                    val u = ((u1 + x * (u2 - u1)) * atlas.width / 16).toInt()
                    val v = ((v1 + y * (v2 - v1)) * atlas.height / 16).toInt()
                    return atlas.getRGB(u, v) ushr 24 != 0
                }
                check(!solid(.5, .5))
                for ((i, neighbor) in edges.getValue(side).withIndex()) {
                    val (x, y) = samples[i]
                    check(solid(x, y) != connected.getValue(neighbor)) { "Mask $mask $side border toward $neighbor" }
                }
            }
            check(seen == edges.keys)
        }
    }

    private fun framesAndFabric() {
        texture("hardware", 32)
        texture("grate", 16)
        val post = variants("brass_awning_post")
        check(post.getAsJsonObject("axis=y")["model"].asString.endsWith("/post"))
        for ((axis, turn) in mapOf("x" to 0, "z" to 90)) {
            val beam = post.getAsJsonObject("axis=$axis")
            check(beam["model"].asString.endsWith("/ridge") && (beam["y"]?.asInt ?: 0) == turn)
            for ((half, flip) in mapOf("bottom" to 0, "top" to 180)) {
                val grate = variants("brass_walkway_grate").getAsJsonObject("axis=$axis,half=$half")
                check(grate["x"].asInt == flip && grate["y"].asInt == turn)
            }
        }
        for (color in colors) {
            texture("awning_$color", 32)
            val id = "${color}_pool_awning"
            val models = variants(id)
            for ((face, turn) in yaw) for (power in listOf(true, false)) for (rolled in listOf(true, false)) {
                val props = setOf("facing=$face", "powered=$power", "rolled=$rolled")
                val match = models.entrySet().single { props.containsAll(it.key.split(',')) }.value.asJsonObject
                val suffix = if (power || rolled) "_rolled" else ""
                check(match["y"].asInt == turn && match["model"].asString == "$MOD:block/terrace/$id$suffix")
                val wrapper = json("$ASSETS/models/block/terrace/$id$suffix")
                check(wrapper["parent"].asString == "$MOD:block/terrace/awning$suffix")
                check(wrapper.getAsJsonObject("textures")["cloth"].asString == "$MOD:block/pool/terrace/awning_$color")
            }
        }
    }

    private fun survivalResources() {
        val names = listOf("brass_pool_window", "brass_walkway_grate", "brass_awning_post")
        val awnings = colors.map { "${it}_pool_awning" }
        val translations = listOf("en_us", "zh_cn").map { json("$ASSETS/lang/$it") }
        val unlocked = listOf("pool_terrace", "pool_awnings", "dye_pool_awnings").flatMap {
            json("$DATA/advancement/recipes/building_blocks/$it").getAsJsonObject("rewards")
                .getAsJsonArray("recipes").map { entry -> entry.asString }
        }.toMutableSet()
        fun result(id: String, count: Int, suffix: String = ""): JsonObject {
            check(unlocked.remove("$MOD:$id$suffix"))
            val recipe = json("$DATA/recipe/$id$suffix")
            val output = recipe.getAsJsonObject("result")
            check(output["id"].asString == "$MOD:$id" && output["count"].asInt == count)
            return recipe
        }
        for (id in names + awnings) {
            json("$ASSETS/models/item/$id")
            val loot = json("$DATA/loot_table/blocks/$id").getAsJsonArray("pools").single().asJsonObject
            check(loot.getAsJsonArray("entries").single().asJsonObject["name"].asString == "$MOD:$id")
            result(id, if (id in names) 4 else 3)
            if (id in awnings) {
                val inputs = result(id, 1, "_from_dyeing").getAsJsonArray("ingredients").map { it.asJsonObject["tag"].asString }
                check(inputs == listOf("$MOD:pool_awnings", "c:dyes/${id.substringBefore('_')}"))
            }
            val key = if (id in names) id else "pool_awning"
            for (lang in translations) {
                check(!lang["block.$MOD.$id"]?.asString.isNullOrBlank())
                for (part in listOf("summary", "condition", "behaviour"))
                    check(!lang["item.$MOD.$key.tooltip.$part"]?.asString.isNullOrBlank())
            }
        }
        check(unlocked.isEmpty())
        for (kind in listOf("block", "item")) {
            val tag = json("$DATA/tags/$kind/pool_awnings").getAsJsonArray("values")
            check(tag.map { it.asString }.toSet() == awnings.map { "$MOD:$it" }.toSet())
        }
        val mineable = json("/data/minecraft/tags/block/mineable/pickaxe").getAsJsonArray("values").map { it.asString }
        check(names.all { "$MOD:$it" in mineable })
    }

    @JvmStatic fun main(args: Array<String>) {
        windowMasks()
        framesAndFabric()
        survivalResources()
        println("PASS: 64 joined window states, 1536 border samples, grate and post axes, roll-up shades, loot and recipes")
    }
}
