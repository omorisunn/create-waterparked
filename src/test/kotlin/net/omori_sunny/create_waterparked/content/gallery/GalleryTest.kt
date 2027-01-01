package net.omori_sunny.create_waterparked.content.gallery

import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson
import net.omori_sunny.create_waterparked.client.ponder.catalog.SetPiece
import net.omori_sunny.create_waterparked.client.ponder.catalog.routes
import net.omori_sunny.create_waterparked.content.MachineResourceChecks
import org.junit.jupiter.api.Test
import javax.imageio.ImageIO

class GalleryTest {
    private fun face(name: String) = checkNotNull(javaClass.getResourceAsStream(
        "/assets/create_waterparked/textures/block/pool/gallery/$name.png")).use { ImageIO.read(it) }

    /** Every painted duck pixel, including the left and right ends of each turn. */
    @Test
    fun duckArtworkAndScoring() {
        val wing = setOf(0xff8151, 0xd43b34, 0xa3282b)
        val body = setOf(0xfff396, 0xffd657, 0xf1ad39, 0xad602c, 0x251c21, 0xf57a2e)
        val positions = hashSetOf<Pair<Int, Int>>()
        for (points in 0..15) {
            val art = face("duck_race_$points")
            check(art.width == GalleryArt.SIZE && art.height == GalleryArt.SIZE)
            var wingPixels = 0
            for (y in 0 until art.height) for (x in 0 until art.width) {
                val score = when (art.getRGB(x, y) and 0xffffff) {
                    in wing -> {
                        if (++wingPixels == 1) check(positions.add(x to y))
                        3
                    }
                    in body -> 1
                    else -> 0
                }
                check(GalleryArt.duck(points, x, y) == score) { "Duck $points: expected $score at $x,$y" }
            }
            check(wingPixels == 4)
            for (dx in -1..0) for (dy in -1..0)
                check(GalleryArt.duck(points, GalleryArt.wingX(points) + dx, GalleryArt.wingY(points) + dy) == 3)
        }
        check(positions.size == 16)
    }

    @Test
    fun targetArtworkAndSignals() {
        val images = (0..3).map { face("splash_target_$it") }
        check(images.all { it.width == GalleryArt.SIZE && it.height == GalleryArt.SIZE })
        for (y in 0..15) for (x in 0..15) {
            val ring = GalleryArt.ring(x, y)
            check(GalleryArt.pixel((x + .5) / 16) == x)
            check(GalleryArt.ring(15 - y, x) == ring)
            for (i in 1..3) check((images[0].getRGB(x, y) != images[i].getRGB(x, y)) == (ring == i))
        }
        check(GalleryArt.pixel(1.0) == 15)
        check((0..7).map { GalleryArt.ring(it, 8) }.distinct() == (0..3).toList())
    }

    @Test
    fun mechanicalCounterAndLever() = with(MachineResourceChecks) {
        val art = "$MOD:block/pool/gallery/"
        val counters = hashSetOf<List<Int>>()
        for (points in 0..15) {
            val model = if (points == 0) "brass_duck_race" else "gallery/duck_race_$points"
            val definition = json("$ASSET/models/block/$model.json")
            check(definition["parent"].asString == "$MOD:block/gallery/duck")
            val roll = "race_roll_$points"
            check(definition.getAsJsonObject("textures")["count"].asString == art + roll)
            val fabric = face(roll)
            check(fabric.width == 16 && fabric.height == 16)
            check(counters.add(fabric.getRGB(3, 4, 10, 8, null, 0, 10).toList()))
        }
        for (ring in 0..3) {
            val model = if (ring == 0) "brass_splash_target" else "gallery/splash_target_$ring"
            val definition = json("$ASSET/models/block/$model.json")
            check(definition["parent"].asString == "$MOD:block/gallery/frame")
            val lamp = if (ring == 0) "contact" else "contact_on"
            check(definition.getAsJsonObject("textures")["contact"].asString == art + lamp)
            check(face(lamp).width == 16)
        }
    }

    @Test
    fun movingLightAndLesson() {
        val lamp = face("gauge_lit")
        check(lamp.width == 16 && lamp.height == lamp.width * 8)
        check(face("gauge_dark").let { it.width == 16 && it.height == 16 })
        check(javaClass.getResource("/assets/create_waterparked/textures/block/pool/gallery/gauge_lit.png.mcmeta") != null)
        check(Lesson.D22.set == SetPiece.ARCADE && Lesson.D22.captions.size == 6)
        check(javaClass.getResource("/assets/create_waterparked/ponder/${SetPiece.ARCADE.path}.nbt") != null)
        MachineResourceChecks.language("brass_duck_race", Lesson.D22) { text ->
            check(text("block.create_waterparked.brass_duck_race.hit").split("%s").size == 3)
        }
    }

    @Test
    fun survivalAndVariants() = with(MachineResourceChecks) {
        for (id in listOf("brass_splash_target", "brass_duck_race", "brass_tide_lamp")) {
            check(routes.getValue(id).lessons.first() == Lesson.D22)
            val variants = json("$ASSET/blockstates/$id.json").getAsJsonObject("variants")
            val states = if (id == "brass_tide_lamp") (0..15).map { "power=$it" }
            else listOf("north", "east", "south", "west").flatMap { facing ->
                if (id == "brass_duck_race") (0..15).map { "facing=$facing,points=$it" }
                else (0..3).map { "facing=$facing,ring=$it" }
            }
            check(variants.keySet() == states.toSet())
            val recipes = json("$DATA/recipe/$id.json")
            check(recipes.getAsJsonObject("result")["id"].asString == "$MOD:$id")
            check(json("$DATA/loot_table/blocks/$id.json").getAsJsonArray("pools").single().asJsonObject
                .getAsJsonArray("entries").single().asJsonObject["name"].asString == "$MOD:$id")
            check(json("/data/minecraft/tags/block/mineable/pickaxe.json")
                .getAsJsonArray("values").count { it.asString == "$MOD:$id" } == 1)
            for (locale in listOf("en_us", "zh_cn")) {
                val lang = json("$ASSET/lang/$locale.json")
                check(lang["block.$MOD.$id"].asString.isNotBlank())
                for (key in listOf("summary", "condition", "behaviour")) {
                    val caption = lang["item.$MOD.$id.tooltip.$key"].asString
                    check(caption.isNotBlank() && caption.count { it == '_' } % 2 == 0)
                }
            }
        }
    }
}
