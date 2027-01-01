package net.omori_sunny.create_waterparked.content.attachment.accelerator

import net.minecraft.resources.ResourceLocation
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelProvider.Quad
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelProvider.TiledPart
import net.omori_sunny.create_waterparked.content.attachment.accelerator.AcceleratorBelt.Row
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

object AcceleratorBeltTest {
    private val face = Quad(
        0.0, 0.0, 0.0, 0.0, 0.0, 1.0, 1.0, 0.0, 1.0, 1.0, 0.0, 0.0,
        0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f, 0.0, .18, 0.0
    )

    private fun near(actual: Float, expected: Double) {
        check(abs(actual - expected) <= 1e-5) { "$actual != $expected" }
    }

    private fun direction() {
        // A regular octagon with each face exactly one block wide.
        val a = Row(2.25, 8) { .5 / sin(PI / 8) }
        val b = Row(3.25, 8) { .5 / sin(PI / 8) }
        for (degrees in listOf(0, 30, 90, 135, 180, -27, -90)) for (sign in listOf(-1, 1)) {
            val angle = Math.toRadians(degrees.toDouble())
            val belt = AcceleratorBelt(angle, sign * 1.75f)
            check(!belt.showBrakeStripes(false))
            check(belt.showBrakeStripes(true) == (sign * cos(angle) < -1e-6))
            val floor = belt.map(face, a, b, 270.0, 315.0)
            val top = belt.map(face, a, b, 90.0, 135.0)
            check(belt.running && belt.scroll == -1.75f)
            near(floor.u1 - floor.u0, sign * cos(angle))
            near(floor.u3 - floor.u0, sign * sin(angle))
            near(floor.v1 - floor.v0, -sign * sin(angle))
            near(floor.v3 - floor.v0, sign * cos(angle))
            near(top.u1 - top.u0, sign * cos(angle))
            near(top.u3 - top.u0, -sign * sin(angle))
            check(floor.ny == 1.0 && floor.nx == .0 && floor.nz == .0)
            check(floor.copy(u0 = 0f, v0 = 0f, u1 = 1f, v1 = 0f, u2 = 1f, v2 = 1f,
                u3 = 0f, v3 = 1f, ny = face.ny) == face) { "Belt moved off the frame" }
        }
    }

    private fun joints() {
        val belt = AcceleratorBelt(.85, -3f)
        for (n in 2..32) {
            val a = Row(.1, n) { .022 }
            val b = Row(.6, n) { 1.7 + .4 * cos(it) + .12 * sin(2 * it) }
            val c = Row(1.1, n) { 2.5 }
            val cuts = ((0..n).map { 90.0 + 360.0 * it / n } + listOf(162.75, 354.125)).sorted()
            var end = belt.map(face, a, b, cuts[cuts.lastIndex - 1], cuts.last())
            for ((start, stop) in cuts.zipWithNext()) {
                val q = belt.map(face, a, b, start, stop)
                val next = belt.map(face, b, c, start, stop)
                // Includes the 450 -> 90 degree seam and a cut inside a single facet.
                check(q.u0 == end.u3 && q.v0 == end.v3 && q.u1 == end.u2 && q.v1 == end.v2)
                check(q.u1 == next.u0 && q.v1 == next.v0 && q.u2 == next.u3 && q.v2 == next.v3)
                end = q
            }
        }
    }

    private fun power() {
        for (rate in listOf(0f, -0f, Float.NaN, Float.POSITIVE_INFINITY)) {
            val belt = AcceleratorBelt(1.0, rate)
            check(!belt.running && belt.scroll == 0f && !belt.showBrakeStripes(true))
        }
        check(!AcceleratorBelt(Double.NaN, 8f).running)
        val speed = AcceleratorBelt(.0, Float.MAX_VALUE).scroll
        check(speed == -2.5f)
        val part = TiledPart(emptyList(), ResourceLocation.withDefaultNamespace("test"), speed, opaque = true)
        // Old worlds still have sub-tick scrolling. UV coordinates stay small.
        val tick = 1_000_000_000.0
        near(part.offset(tick + .25) - part.offset(tick), -.03125)
        near(part.offset(tick + 8.25), part.offset(tick + .25).toDouble())
    }

    private fun textures() {
        for (suffix in listOf("", "_idle", "_brake")) {
            val path = "/assets/create_waterparked/textures/block/accelerator_belt$suffix.png"
            val image = checkNotNull(javaClass.getResourceAsStream(path)) { path }.use { ImageIO.read(it) }
            check(image.width == 16 && image.height == 16)
            val lit = IntArray(16) { -1 }
            for (y in 0..15) for (x in 0..15) {
                val pixel = image.getRGB(x, y)
                check(pixel ushr 24 == 255) { "Hole in the solid belt at $x, $y" }
                if (y in 2..13 && (pixel ushr 8 and 255) > 104) lit[y] = x
            }
            if (suffix == "_idle") {
                check(lit.max() == -1) { "An idle belt shouldn't signal a pulse" }
                continue
            }
            val mask = path.removeSuffix(".png") + "_overlay.png"
            val ink = checkNotNull(javaClass.getResourceAsStream(mask)) { mask }.use { ImageIO.read(it) }
            check(ink.width == 16 && ink.height == 16)
            for (y in 0..15) for (x in 0..15) {
                val p = ink.getRGB(x,y)
                if (p ushr 24 == 0) continue
                check(p ushr 24 < 255 && y in 2..13 && x in 1..14)
                check((p and 255) * 0x010101 == (p and 0xffffff)) { "Expected neutral ink" }
            }
            if (suffix.isEmpty()) {
                check(lit[3] >= 0 && lit[7] > lit[3] && lit[7] == lit.max()) { "Expected a +U arrow" }
                check(lit.contentEquals(lit.reversedArray()))
            } else {
                for (y in 4..11) {
                    val strokes = (0..15).filter { image.getRGB(it, y) ushr 8 and 255 > 104 }
                    check(strokes == listOf(5,6,9,10)) { "Expected two parallel brake bars" }
                }
            }
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        direction()
        AcceleratorDirectionEditTest.checkAll()
        AcceleratorSurfaceTest.checkAll()
        joints()
        power()
        textures()
    }
}
