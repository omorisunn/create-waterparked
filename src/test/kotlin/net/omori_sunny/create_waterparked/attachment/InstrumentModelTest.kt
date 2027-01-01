package net.omori_sunny.create_waterparked.attachment

import net.omori_sunny.create_waterparked.content.MachineResourceChecks.ASSET
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.MOD
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.json
import net.omori_sunny.create_waterparked.content.attachment.station.Instrument
import net.omori_sunny.create_waterparked.content.attachment.station.StationMotion
import org.junit.jupiter.api.Test
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.sqrt

class InstrumentModelTest {
    @Test fun poseFollowsReadingsAndSurvivesSeeks() {
        val dial = StationMotion()
        dial.observe(0, false, 0.0)
        check(dial.needleDegrees == 76f && dial.bellDegrees == 0f)
        dial.observe(320, true, 4.0)
        check(dial.needleDegrees == 76f && dial.glassDegrees == 0f)
        dial.observe(320, true, 7.0)
        check(dial.needleDegrees == 0f)
        check(dial.bellDegrees in 1f..16f && dial.glassDegrees in 1f..90f)
        val pose = dial.bellDegrees
        dial.observe(320, true, 7.0)
        check(dial.bellDegrees == pose)
        dial.observe(10, false, 7.0)
        check(dial.needleDegrees == 0f) // Retarget without snapping to the preceding sample.
        dial.observe(10, false, 24.0)
        check(dial.bellDegrees == 0f && dial.glassDegrees == 180f)
        dial.observe(0, false, 3.0)
        check(dial.needleDegrees == 76f && dial.bellDegrees == 0f)
        dial.observe(9, false, 64.0)
        dial.observe(10, false, 66.0)
        dial.observe(10, false, 68.0)
        check(dial.units == 9.5f && dial.tens == .5f)
        dial.observe(10, false, 70.0)
        check(dial.units == 0f && dial.tens == 1f)
        dial.observe(2, false, 121.0)
        check(dial.pinRise == .5f)
    }

    private fun resource(path: String) = checkNotNull(javaClass.getResourceAsStream(path)) { path }

    @Test fun itemAndAnimatedPiecesUseMetricTextureCoordinates() {
        val inspected = mutableSetOf<String>()
        val textures = mutableSetOf<String>()
        for (kind in Instrument.entries) {
            val item = json("$ASSET/models/item/${kind.blockId}.json")
            val parts = item.getAsJsonObject("children").entrySet().map { it.value.asJsonObject["parent"].asString }
            for (part in parts + "$MOD:block/instrument/${kind.id}_on") {
                val model = json("$ASSET/models/${part.substringAfter(':')}.json")
                check(model["loader"].asString == "neoforge:obj")
                check(!model["flip_v"].asBoolean && !model["automatic_culling"].asBoolean)
                val palette = model.getAsJsonObject("textures")
                for ((_, value) in palette.entrySet()) {
                    val key = value.asString
                    if (key.startsWith("#") || !textures.add(key)) continue
                    val path = "/assets/${key.substringBefore(':')}/textures/${key.substringAfter(':')}.png"
                    val image = resource(path).use { ImageIO.read(it) }
                    check(image.width == 16 && image.height == 16) { path }
                }
                val id = model["model"].asString
                if (!inspected.add(id)) continue
                val points = arrayListOf(DoubleArray(3))
                val coords = arrayListOf(DoubleArray(2))
                var faces = 0
                resource("$ASSET/${id.substringAfter(':')}").bufferedReader().useLines { lines ->
                    for (line in lines) {
                        val fields = line.split(' ')
                        when (fields[0]) {
                            "v", "vt" -> {
                                val values = fields.drop(1).map { it.toDouble() }.toDoubleArray()
                                check(values.all { it in 0.0..1.0 }) { "$id $line" }
                                if (fields[0] == "v") points.add(values) else coords.add(values)
                            }
                            "usemtl" -> check(palette.has(fields[1])) { "$id $line" }
                            "f" -> {
                                val vs = fields.drop(1).map { it.split('/').map(String::toInt) }
                                check(vs.size in 3..4)
                                // Test diagonals too. A sheared mapping can preserve all four edges.
                                for (i in vs.indices) for (j in 0 until i) {
                                    val world = length(points[vs[i][0]], points[vs[j][0]])
                                    val texel = length(coords[vs[i][1]], coords[vs[j][1]])
                                    check(world > 0 && abs(world - texel) * 16 < .0001) { "$id $line" }
                                }
                                faces++
                            }
                        }
                    }
                }
                check(faces > 0)
            }
        }
        check(inspected.size == Instrument.entries.size * 2 + 2)
    }

    private fun length(a: DoubleArray, b: DoubleArray): Double =
        sqrt(a.indices.sumOf { i -> (a[i] - b[i]) * (a[i] - b[i]) })
}
