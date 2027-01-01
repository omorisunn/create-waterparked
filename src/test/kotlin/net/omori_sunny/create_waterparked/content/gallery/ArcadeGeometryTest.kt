package net.omori_sunny.create_waterparked.content.gallery

import net.omori_sunny.create_waterparked.content.MachineResourceChecks.fittedModel
import org.junit.jupiter.api.Test

class ArcadeGeometryTest {
    @Test
    fun fittedCabinets() {
        val target = fittedModel("gallery/frame")
        val duck = fittedModel("gallery/duck")
        check(target.any { it.getAsJsonObject("rotation")?.get("angle")?.asDouble == 22.5 })
        val roll = duck.single { it["faces"].asJsonObject.getAsJsonObject("up")
            ?.get("texture")?.asString == "#count" }
        check(roll.getAsJsonObject("rotation")["angle"].asDouble == 45.0)
        for (cabinet in listOf(target, duck)) {
            val front = cabinet.single { it["faces"].asJsonObject.getAsJsonObject("north")
                ?.get("texture")?.asString == "#front" }
            val painting = listOf(.0, .0, 16.0, 16.0)
            check(front["from"].asJsonArray.map { it.asDouble } == listOf(.0, .0, .0))
            check(front["to"].asJsonArray.map { it.asDouble }.take(2) == listOf(16.0, 16.0))
            check(front["faces"].asJsonObject["north"].asJsonObject["uv"].asJsonArray.map { it.asDouble } == painting)
        }
        for (x in 0..15) for (y in 0..15) {
            if (x in 1..14 && y in 1..14) continue
            check(GalleryArt.ring(x, y) == 0)
            for (score in 0..15) check(GalleryArt.duck(score, x, y) == 0)
        }
        val lamp = fittedModel("gallery/lamp")
        check(lamp.size <= 5 && lamp.none { it.has("rotation") })
        // Reserve inclined faces for the roll and levers. Rails and bearings stay square.
        check(duck.size <= 8 && target.size <= 7)
        check(duck.count { it.has("rotation") } <= 2 && target.count { it.has("rotation") } <= 2)
    }
}
