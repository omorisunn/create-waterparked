package net.omori_sunny.create_waterparked.content.river

import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson
import net.omori_sunny.create_waterparked.client.ponder.catalog.SetPiece
import net.omori_sunny.create_waterparked.client.ponder.catalog.routes
import net.omori_sunny.create_waterparked.content.MachineResourceChecks
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.ASSET
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.MOD
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.json
import org.junit.jupiter.api.Test
import javax.imageio.ImageIO

class RiverSprintResourcesTest {
    private val id = "brass_river_sprint_target"
    private val directory = "$MOD:block/river/"

    @Test
    fun mountingAndAimingFaces() {
        val variants = json("$ASSET/blockstates/$id.json").getAsJsonObject("variants")
        val seen = mutableSetOf<List<Int>>()
        check(variants.size() == SprintPhase.entries.size * 4)
        for (phase in SprintPhase.entries) {
            val name = phase.serializedName
            for ((turn, direction) in listOf("north", "east", "south", "west").withIndex()) {
                val part = variants.getAsJsonObject("facing=$direction,phase=$name")
                check(part["model"].asString == directory + name)
                check((part["y"]?.asInt ?: 0) == turn * 90)
            }
            val model = json("$ASSET/models/block/river/$name.json")
            if (phase != SprintPhase.IDLE) check(model["parent"].asString == directory + "idle")
            val textures = model.getAsJsonObject("textures")
            for ((_, texture) in textures.entrySet()) {
                if (texture.asString.startsWith('#')) check(textures.has(texture.asString.drop(1)))
                else MachineResourceChecks.image(texture.asString)
            }
            check(textures["dial"].asString == "$MOD:block/pool/river/$name")
            val path = "$ASSET/textures/block/pool/river/$name.png"
            val picture = checkNotNull(javaClass.getResourceAsStream(path)).use { ImageIO.read(it) }
            val pixels = picture.getRGB(0, 0, 16, 16, null, 0, 16).toList()
            check(pixels.all { it ushr 24 == 255 } && seen.add(pixels))
        }
        val parts = MachineResourceChecks.fittedModel("river/idle")
        val plate = parts.single { it.getAsJsonObject("faces").getAsJsonObject("north")?.get("texture")?.asString == "#dial" }
        check(plate.getAsJsonArray("from").all { it.asInt == 0 })
        check(plate.getAsJsonArray("to").map { it.asInt } == listOf(16, 16, 2))
        check(json("$ASSET/models/item/$id.json")["parent"].asString == directory + "idle")
    }

    @Test
    fun survivalAndInstructions() {
        MachineResourceChecks.crafting(id, "redstone", listOf(
            listOf(null, "$MOD:rescue_ring", null),
            listOf("create:brass_sheet", "$MOD:brass_splash_target", "minecraft:clock"),
            listOf(null, "create:andesite_casing", null)))
        MachineResourceChecks.machineLoot(id)
        val story = Lesson.D23
        check(routes.getValue(id).lessons == listOf(story, Lesson.D24, Lesson.D16, Lesson.D19))
        check(story.set == SetPiece.G && story.captions.size == 6)
        val display = Lesson.D24
        check(display.set == SetPiece.G && display.captions.size == 5)
        MachineResourceChecks.language(id, display) { text ->
            check(text("$MOD.display_source.river_sprint_time") in text("$MOD.ponder.${display.key}.text_3"))
        }
        MachineResourceChecks.language(id, story) {}
        for (locale in listOf("en_us", "zh_cn")) {
            val lang = json("$ASSET/lang/$locale.json")
            check(lang.keySet().none { it.startsWith("block.$MOD.$id.") })
        }
    }
}
