package net.omori_sunny.create_waterparked.content.pool

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson
import javax.imageio.ImageIO

object SwimHoopTest {
    private const val MOD = "create_waterparked"
    private const val ID = "brass_swim_hoop"
    private const val ASSETS = "/assets/$MOD"
    private const val DATA = "/data/$MOD"

    private fun json(path: String): JsonObject = checkNotNull(javaClass.getResourceAsStream(path)) { path }
        .bufferedReader().use { JsonParser.parseReader(it).asJsonObject }

    private fun passages() {
        val center = listOf(.0 to .0, .65 to .0, -.65 to .0, .0 to .65, .0 to -.65, .35 to -.35, -.35 to .35)
        val rim = listOf(.72 to .0, -.72 to .0, .0 to .72, .0 to -.72, .5 to .29, -.4 to .47)
        for (sign in listOf(-1, 1)) for (speed in listOf(.08, .14, .18, .23, .35, .5)) {
            for ((x, y) in center + rim) {
                val trace = SwimPassage()
                var count = 0
                var tick = 0L
                var depth = -.77
                while (depth <= .8) {
                    if (trace.visit(tick++, sign * depth, x, y, .3, .3)) count++
                    depth += speed
                }
                check(count == if ((x to y) in center) 1 else 0) { "$x, $y at $speed in direction $sign" }
            }
        }
        val trace = SwimPassage()
        fun sample(tick: Long, depth: Double, side: Double = .0) =
            trace.visit(tick, depth, side, .0, .3, .3)
        check(!sample(0, -.6) && !sample(1, .0) && !sample(2, -.5)) // Back out.
        check(!sample(3, -.1, .95) && !sample(4, .5)) // Leave the opening.
        check(!sample(5, .75) && !sample(6, -.75)) // Teleport.
        check(!sample(7, -.36) && !sample(8, .0) && trace.expired(12))
        check(!sample(12, .4))
        for (tick in 13L..2_000L) check(!sample(tick, .4))
        check(!sample(2_001, .0) && sample(2_002, -.4))
        check(!sample(2_003, -.4) && !sample(2_004, Double.NaN) && !sample(2_005, .4))
        check(!SwimPassage.fits(.0, .0, 1.2, .3))
        check(!SwimPassage.fits(.0, Double.NaN, .3, .3))
    }

    private fun assets() {
        val states = json("$ASSETS/blockstates/$ID.json").getAsJsonObject("variants")
        val pieces = HoopPiece.entries
        check(pieces.size == 9 && pieces.map { it.side to it.height }.distinct().size == 9)
        check(pieces.last() == HoopPiece.BASE) // The item installs its anchor last.
        val meshes = mutableSetOf<String>()
        for ((turn, facing) in listOf("north", "east", "south", "west").withIndex()) {
            for (part in pieces) for (wet in listOf(true, false)) for (high in listOf(true, false)) {
                check(part.reflected().reflected() == part && part.reflected().side == -part.side)
                val name = part.getSerializedName()
                val values = mapOf("facing" to facing, "piece" to name, "waterlogged" to wet.toString(),
                    "triggered" to high.toString())
                val match = states.entrySet().single { entry ->
                    entry.key.split(',').all { values[it.substringBefore('=')] == it.substringAfter('=') }
                }.value.asJsonObject
                check(match["y"].asInt == turn * 90)
                if (part == HoopPiece.CENTER) {
                    check(match["model"].asString == "minecraft:block/air")
                    continue
                }
                val mesh = if (part == HoopPiece.BASE && high) "base_lit" else name
                check(match["model"].asString == "$MOD:block/slalom/$mesh")
                meshes += mesh
            }
        }
        for (mesh in meshes) {
            val model = json("$ASSETS/models/block/slalom/$mesh.json")
            check(model.getAsJsonObject("textures")["ring"].asString == "$MOD:block/pool/slalom")
            val parts = model.getAsJsonArray("elements")
            check(parts.size() in 1..16)
            for (part in parts.map { it.asJsonObject }) {
                val lo = part.getAsJsonArray("from")
                val hi = part.getAsJsonArray("to")
                for (i in 0..2) check(lo[i].asDouble >= .0 && lo[i].asDouble < hi[i].asDouble && hi[i].asDouble <= 16)
                for ((_, face) in part.getAsJsonObject("faces").entrySet()) {
                    check(face.asJsonObject["texture"].asString == "#ring")
                    check(face.asJsonObject.getAsJsonArray("uv").all { it.asDouble in .0..16.0 })
                }
            }
        }
        for ((path, size) in mapOf("block/pool/slalom" to 128, "item/$ID" to 16)) {
            val png = checkNotNull(javaClass.getResourceAsStream("$ASSETS/textures/$path.png")).use { ImageIO.read(it) }
            check(png.width == size && png.height == size)
            if (path == "item/$ID") {
                for (y in 5..9) for (x in 5..10) check(png.getRGB(x, y) ushr 24 == 0)
            }
        }
    }

    private fun survival() {
        val recipe = json("$DATA/recipe/$ID.json")
        val result = recipe.getAsJsonObject("result")
        check(result["id"].asString == "$MOD:$ID" && result["count"].asInt == 1)
        check(recipe.getAsJsonArray("pattern").map { it.asString } == listOf("BCB", "T T", "BRB"))
        check(recipe.getAsJsonObject("key").getAsJsonObject("R")["item"].asString == "minecraft:redstone")
        check(json("$DATA/advancement/recipes/building_blocks/$ID.json").getAsJsonObject("rewards")
            .getAsJsonArray("recipes").single().asString == "$MOD:$ID")
        val loot = json("$DATA/loot_table/blocks/$ID.json").getAsJsonArray("pools").single().asJsonObject
        check(loot.getAsJsonArray("entries").single().asJsonObject["name"].asString == "$MOD:$ID")
        val condition = loot.getAsJsonArray("conditions").single {
            it.asJsonObject["condition"].asString == "minecraft:block_state_property"
        }.asJsonObject
        check(condition["block"].asString == "$MOD:$ID" &&
            condition.getAsJsonObject("properties")["piece"].asString == "base")
        for (path in listOf("minecraft/tags/block/mineable/pickaxe", "create/tags/block/non_movable"))
            check(json("/data/$path.json").getAsJsonArray("values").count { it.asString == "$MOD:$ID" } == 1)
        for (locale in listOf("en_us", "zh_cn")) {
            val labels = json("$ASSETS/lang/$locale.json")
            fun text(key: String) = checkNotNull(labels[key]) { key }.asString.also { check(it.isNotBlank()) }
            text("block.$MOD.$ID")
            text("block.$MOD.$ID.space")
            for (line in listOf("summary", "condition", "behaviour")) text("item.$MOD.$ID.tooltip.$line")
            val lesson = Lesson.D15
            text("$MOD.ponder.${lesson.key}.header")
            for ((i, line) in lesson.captions.withIndex()) {
                val caption = text("$MOD.ponder.${lesson.key}.text_${i + 1}")
                if (locale == "en_us") check(line == caption)
            }
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        passages()
        assets()
        survival()
        println("PASS: 156 swim paths, stationary and expired visits, 144 frame states, single drop and bilingual Ponder")
    }
}
