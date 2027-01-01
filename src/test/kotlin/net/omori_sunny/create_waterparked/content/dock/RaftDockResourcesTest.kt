package net.omori_sunny.create_waterparked.content.dock

import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson
import net.omori_sunny.create_waterparked.content.MachineResourceChecks
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.ASSET
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.MOD
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.json

object RaftDockResourcesTest {
    private const val DOCK = "brass_raft_dock"
    private const val HOOK = "brass_boat_hook"
    private const val DIRECTORY = "$MOD:block/dock/"

    @JvmStatic fun main(args: Array<String>) {
        val parts = json("$ASSET/blockstates/$DOCK.json").getAsJsonArray("multipart").map { it.asJsonObject }
        val stock = listOf("empty", "tandem", "crew")
        val models = mutableSetOf<String>()
        for ((quarter, face) in listOf("north", "east", "south", "west").withIndex()) {
            for (load in stock) for (power in listOf(false, true)) {
                val properties = mapOf("facing" to face, "stock" to load, "powered" to power.toString())
                val active = parts.filter { part ->
                    part.getAsJsonObject("when").entrySet().all { properties[it.key] == it.value.asString }
                }.map { part ->
                    val placement = part.getAsJsonObject("apply")
                    check(placement["y"].asInt == quarter * 90)
                    placement["model"].asString
                }
                val chassis = DIRECTORY + DOCK + if (power) "_powered" else ""
                check(active == if (load == "empty") listOf(chassis) else listOf(chassis, DIRECTORY + load))
                models.addAll(active)
            }
        }
        check(models.size == 4)
        for (name in models) {
            val model = json("$ASSET/models/${name.removePrefix("$MOD:")}.json")
            for ((_, texture) in model.getAsJsonObject("textures").entrySet())
                MachineResourceChecks.image(texture.asString)
            if (name.endsWith("_powered")) {
                check(model["parent"].asString == DIRECTORY + DOCK)
                check(model["textures"].asJsonObject["signal"].asString.endsWith("/signal_lit"))
            } else {
                val pieces = MachineResourceChecks.fittedModel(name.substringAfter(":block/"))
                when (name) {
                    DIRECTORY + DOCK -> {
                        check(pieces.size == 4)
                        check(pieces.last()["faces"].asJsonObject["up"].asJsonObject["texture"].asString == "#signal")
                    }
                    DIRECTORY + "tandem" -> check(pieces.size == 1)
                    DIRECTORY + "crew" -> check(pieces.size == 2)
                    else -> error(name)
                }
            }
        }
        check(json("$ASSET/models/item/$DOCK.json")["parent"].asString == DIRECTORY + DOCK)
        val hook = json("$ASSET/models/item/$HOOK.json")
        check(hook["parent"].asString == "minecraft:item/handheld")
        check(hook.getAsJsonObject("textures")["layer0"].asString == "$MOD:item/$HOOK")
        MachineResourceChecks.image("item/$HOOK")

        val brass = "create:brass_sheet"
        val tile = "$MOD:cyan_pool_tiles"
        val copper = "minecraft:cut_copper"
        MachineResourceChecks.crafting(DOCK, "redstone", listOf(
            listOf(brass, null, brass), listOf(tile, "minecraft:dispenser", tile),
            listOf(copper, "minecraft:redstone", copper)))
        MachineResourceChecks.machineLoot(DOCK)
        val stick = "minecraft:stick"
        MachineResourceChecks.crafting(HOOK, "equipment", listOf(
            listOf(null, brass, brass), listOf(null, stick, "minecraft:chain"), listOf(stick, null, null)))
        MachineResourceChecks.language(DOCK, Lesson.D19, listOf(HOOK)) { phrase ->
            for (key in listOf("occupied", "empty", "ready") + LaunchLane.Issue.entries.map { it.name.lowercase() })
                phrase("block.$MOD.$DOCK.$key")
            for (key in listOf("busy", "full")) phrase("item.$MOD.$HOOK.$key")
        }
        println("Raft dock resources passed for 24 states, both recipes, three storage displays and the boat hook.")
    }
}
