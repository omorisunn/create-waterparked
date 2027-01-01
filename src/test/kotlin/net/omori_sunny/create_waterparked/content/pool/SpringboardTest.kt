package net.omori_sunny.create_waterparked.content.pool

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.minecraft.core.Direction
import net.omori_sunny.create_waterparked.content.parkwork.DiveAim
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson
import net.omori_sunny.create_waterparked.content.MachineResourceChecks

object SpringboardTest {
    private const val MOD = "create_waterparked"
    private const val BOARD = "brass_springboard"
    private const val RAIL = "brass_deck_handrail"
    private const val ASSETS = "/assets/$MOD"
    private const val DATA = "/data/$MOD"

    private fun json(path: String): JsonObject = checkNotNull(javaClass.getResourceAsStream(path)) { path }
        .bufferedReader().use { JsonParser.parseReader(it).asJsonObject }

    /** Bound an unsteered vanilla player even if the client processes the impulse one tick airborne. */
    private fun flight() {
        for (face in listOf(Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST)) {
            val full = SpringboardFlight.impulse(face)
            check(full == SpringboardFlight.impulse(face,DiveAim.marker(900.0)))
            var prior = SpringboardFlight.impulse(face,.0)
            check(prior.y > .0 && prior.horizontalDistance() > .0)
            for (ticks in 1..DiveAim.FULL) {
                val velocity = SpringboardFlight.impulse(face,DiveAim.marker(ticks.toDouble()))
                check(velocity.y > prior.y && velocity.horizontalDistance() > prior.horizontalDistance())
                check(velocity.x*face.stepX+velocity.z*face.stepZ > .0)
                prior = velocity
            }
            check(prior == full)
        }
        for (gravity in listOf(.0799, .08, .0801)) for (grip in listOf(.6, 1.0)) {
            for (offset in listOf(-.28, .0, .28)) {
                var distance = .5 + offset
                var height = .5
                var speed = SpringboardFlight.FORWARD
                var lift = SpringboardFlight.LIFT
                var peak = height
                var ticks = 0
                while (height > -.125 && ticks < 30) {
                    distance += speed
                    height += lift
                    speed *= .91 * if (ticks == 0) grip else 1.0
                    lift = (lift - gravity) * .98
                    peak = maxOf(peak, height)
                    check(distance + .305 < SpringboardFlight.REACH)
                    check(height + 1.82 < SpringboardFlight.HEIGHT)
                    ticks++
                }
                check(ticks in 18..22 && peak > 3.5)
                check(distance > 2.0 && height in -1.0..-.125 && SpringboardFlight.DEPTH == 2)
            }
        }
    }

    private fun models() {
        val plank = json("$ASSETS/blockstates/$BOARD.json").getAsJsonObject("variants")
        val rail = json("$ASSETS/blockstates/$RAIL.json").getAsJsonObject("variants")
        fun match(variants: JsonObject, state: Map<String, String>, yaw: Int, expected: String) {
            val model = variants.entrySet().single { entry ->
                entry.key.split(',').all { state[it.substringBefore('=')] == it.substringAfter('=') }
            }.value.asJsonObject
            check(model["y"].asInt == yaw)
            check(model["model"].asString == "$MOD:block/springboard/$expected")
        }
        for ((index, facing) in listOf("north", "east", "south", "west").withIndex()) {
            for (phase in listOf("rest", "loaded", "rebound", "settling")) for (part in listOf("foot", "head")) {
                match(plank, mapOf("facing" to facing, "flex" to phase, "part" to part),
                    index * 90, if (part == "foot") "anchor" else "tip_$phase")
            }
            for (water in listOf("true", "false")) {
                match(rail, mapOf("facing" to facing, "waterlogged" to water), index * 90, "handrail")
            }
        }
        for ((phase, angle) in mapOf("loaded" to -22.5, "rebound" to 22.5)) {
            val elements = json("$ASSETS/models/block/springboard/tip_$phase.json").getAsJsonArray("elements")
            val rotation = elements.single { it.asJsonObject.has("rotation") }.asJsonObject.getAsJsonObject("rotation")
            check(rotation["axis"].asString == "x" && rotation["angle"].asDouble == angle)
        }
        val materials = mutableSetOf<String>()
        val geometry = mapOf("anchor" to 4, "tip_rest" to 3, "tip_loaded" to 3,
            "tip_rebound" to 3, "tip_settling" to 3, "tip_frame" to 2, "tip_flap" to 1, "handrail" to 5, "handrail_item" to 5, "board_item" to 7)
        for ((name, count) in geometry) {
            val path = "springboard/$name"
            val elements = if (name == "board_item") MachineResourceChecks.fittedModel(path, -8.0..24.0)
                else MachineResourceChecks.fittedModel(path)
            check(elements.size == count)
            for ((_, texture) in json("$ASSETS/models/block/$path.json").getAsJsonObject("textures").entrySet()) {
                val key = texture.asString
                if (!key.startsWith("#") && materials.add(key)) MachineResourceChecks.image(key)
            }
        }
    }

    private fun survival() {
        for ((id, result) in mapOf(BOARD to 1, RAIL to 2)) {
            val recipe = json("$DATA/recipe/$id.json")
            val output = recipe.getAsJsonObject("result")
            check(output["id"].asString == "$MOD:$id" && output["count"].asInt == result)
            check(recipe.getAsJsonObject("key").getAsJsonObject("B")["item"].asString == "create:brass_sheet")
            check(json("$DATA/advancement/recipes/building_blocks/$id.json").getAsJsonObject("rewards")
                .getAsJsonArray("recipes").single().asString == "$MOD:$id")
            val loot = json("$DATA/loot_table/blocks/$id.json").getAsJsonArray("pools").single().asJsonObject
            check(loot.getAsJsonArray("entries").single().asJsonObject["name"].asString == "$MOD:$id")
            if (id == BOARD) {
                val test = loot.getAsJsonArray("conditions").single {
                    it.asJsonObject["condition"].asString == "minecraft:block_state_property"
                }.asJsonObject
                check(test["block"].asString == "$MOD:$id" && test.getAsJsonObject("properties")["part"].asString == "foot")
            }
        }
        for (locale in listOf("en_us", "zh_cn")) {
            val lang = json("$ASSETS/lang/$locale.json")
            fun text(key: String) = checkNotNull(lang[key]) { key }.asString.also { check(it.isNotBlank()) }
            for (id in listOf(BOARD, RAIL)) {
                text("block.$MOD.$id")
                for (part in listOf("summary", "condition", "behaviour")) text("item.$MOD.$id.tooltip.$part")
            }
            check(lang.entrySet().none { it.key.startsWith("message.$MOD.springboard.") })
            val controls = text("item.$MOD.$BOARD.tooltip.behaviour")
            check("_Shift_" in controls && "_W_" in controls)
            val lesson = Lesson.D12
            text("$MOD.ponder.${lesson.key}.header")
            for ((i, line) in lesson.captions.withIndex()) {
                val caption = text("$MOD.ponder.${lesson.key}.text_${i + 1}")
                if (locale == "en_us") check(line == caption)
            }
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        flight()
        models()
        survival()
        println("PASS: continuous power in four directions, 18 flight envelopes, 40 board and handrail states, drops, recipes and both languages")
    }
}
