package net.omori_sunny.create_waterparked.content.current

import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson
import net.omori_sunny.create_waterparked.content.MachineResourceChecks
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.ASSET
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.MOD
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.json

object CurrentJetResourcesTest {
    private const val BLOCK = "brass_current_jet"
    private const val MODEL = "$MOD:block/current/$BLOCK"

    @JvmStatic fun main(args: Array<String>) {
        val states = json("$ASSET/blockstates/$BLOCK.json").getAsJsonObject("variants")
        check(states.size() == 8)
        for ((turns, facing) in listOf("north", "east", "south", "west").withIndex()) {
            for (paused in listOf(false, true)) {
                val part = states.getAsJsonObject("facing=$facing,powered=$paused")
                check(part["model"].asString == if (paused) MODEL + "_paused" else MODEL)
                check(part["y"].asInt == 90 * turns)
            }
        }
        val model = json("$ASSET/models/block/current/$BLOCK.json")
        val idle = json("$ASSET/models/block/current/${BLOCK}_paused.json")
        check(idle["parent"].asString == MODEL)
        val running = model.getAsJsonObject("textures")
        val paused = idle.getAsJsonObject("textures")
        check(running["marker"].asString.endsWith("/arrow") && paused["marker"].asString.endsWith("/brake"))
        val parts = MachineResourceChecks.fittedModel("current/$BLOCK")
        check(parts.count { it.has("rotation") } == 2)
        check(running["bearing"].asString == "create:block/brass_gearbox")
        val faces = parts.first().getAsJsonObject("faces")
        fun ref(face: String) = faces.getAsJsonObject(face)["texture"].asString
        check(ref("north") == "#outlet" && ref("up") == "#marker")
        // The 4 px shaft swings through a circle of diameter 4*sqrt(2).
        // Each side must have an actual 8 px mouth and a recessed 6 px bore.
        for (face in listOf("west", "east")) {
            val end = if (face == "west") "from" else "to"
            val bearing = parts.filter { it.getAsJsonObject("faces").has(face) }
            for (depth in listOf(0, 2)) {
                val plane = if (face == "west") depth else 16-depth
                val bands = bearing.filter { it[end].asJsonArray[0].asInt == plane }
                check(bands.size == 4)
                val inset = if (depth == 0) 4 else 5
                for (y in 0..15) for (z in 0..15) {
                    val hits = bands.count { band ->
                        val lo = band["from"].asJsonArray
                        val hi = band["to"].asJsonArray
                        check(band.getAsJsonObject("faces").getAsJsonObject(face)["texture"].asString == "#bearing")
                        y in lo[1].asInt until hi[1].asInt && z in lo[2].asInt until hi[2].asInt
                    }
                    val rim = minOf(y,15-y,z,15-z)
                    check(hits == if (rim in (if (depth == 0) 0 else 4) until inset) 1 else 0)
                }
            }
            check(bearing.size == 8)
        }
        check(parts.none { part ->
            val lo = part["from"].asJsonArray
            val hi = part["to"].asJsonArray
            lo[1].asDouble < 11 && hi[1].asDouble > 5 && lo[2].asDouble < 11 && hi[2].asDouble > 5
        })
        for (palette in listOf(running, paused)) for ((_, texture) in palette.entrySet()) {
            val path = texture.asString
            if (path.startsWith('#')) check(running.has(path.drop(1)))
            else MachineResourceChecks.image(path)
        }
        val item = json("$ASSET/models/item/$BLOCK.json")
        check(item["loader"].asString == "neoforge:composite")
        val children = item.getAsJsonObject("children")
        check(children.getAsJsonObject("housing")["parent"].asString == MODEL)
        val shaft = children.getAsJsonObject("shaft")
        check(shaft["parent"].asString == "create:block/shaft")
        check(shaft.getAsJsonObject("transform")["rotation"].asJsonArray.map { it.asInt } == listOf(0,0,90))
        MachineResourceChecks.survival(BLOCK, "create:propeller", "create:mechanical_pump")
        MachineResourceChecks.language(BLOCK, Lesson.D16) { phrase ->
            for (key in listOf("paused", "drive", "water", "gap", "unloaded")) phrase("block.$MOD.$BLOCK.$key")
            val reach = phrase("block.$MOD.$BLOCK.reach")
            check("%1\$s" in reach && "%2\$s" in reach)
        }
        println("PASS: eight jet states, open shaft bearings, waterline markers, survival grid and bilingual instructions")
    }
}
