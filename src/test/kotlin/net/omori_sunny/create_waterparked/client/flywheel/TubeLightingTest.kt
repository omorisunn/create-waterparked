package net.omori_sunny.create_waterparked.client.flywheel

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh.TubeSegmentFrame
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TubeLightingTest {
    private fun light(block: Int, sky: Int) = block or (sky shl 16)

    @Test fun noBleedBetweenLightmapAxes() {
        assertEquals(light(60, 180), TubeLighting.mix(light(0, 240), light(240, 0), .25f))
        for (b in 0..240 step 16) for (s in 0..240 step 16) {
            val a = light(b, s)
            val z = light(240 - b, 240 - s)
            for (k in 0..4) {
                val t = k * .25f
                val mixed = TubeLighting.mix(a, z, t)
                assertEquals(mixed, TubeLighting.mix(z, a, 1 - t))
                assertEquals(a, TubeLighting.mix(a, a, t))
                assertEquals(a, TubeLighting.mix(a, z, 0f))
                assertEquals(z, TubeLighting.mix(a, z, 1f))
            }
        }
    }

    @Test fun smoothJointsAreSharedAndDirectionIndependent() {
        val samples = intArrayOf(0, 0, 0, 240, 240, 240)
        val forward = TubeLighting(samples.lastIndex)
        val backward = TubeLighting(samples.lastIndex)
        forward.sample(true) { i, t -> samples[i + t.toInt()] }
        backward.sample(true) { i, t -> samples[samples.lastIndex - i - t.toInt()] }
        assertEquals(0, forward.start(0))
        assertEquals(240, forward.end(forward.size - 1))
        assertEquals(60, forward.end(1))
        assertEquals(180, forward.end(2))
        for (i in 0 until forward.size) {
            if (i != 0) assertEquals(forward.end(i - 1), forward.start(i))
            for (t in listOf(.0f, .25f, .5f, .75f, 1f))
                assertEquals(forward.at(i, t), backward.at(forward.size - i - 1, 1 - t))
        }
    }

    @Test fun optionSwitchRestoresMidpointAndKeepsSeparateCaps() {
        val strip = TubeLighting(1)
        for (smooth in listOf(true, false, true)) {
            strip.sample(smooth) { _, t -> (t * 160).toInt() }
            assertEquals(if (smooth) 0 else 80, strip.start(0))
            assertEquals(if (smooth) 160 else 80, strip.end(0))
            assertEquals(80, strip.at(0, .5f))
        }
        TubeLighting(0).sample(true) { _, _ -> error("Empty strip sampled the world") }
    }

    @Test fun samplesUseWorldSpaceAndSkipRepeatedCells() {
        val axis = Vec3(1.0, .0, .0)
        val side = Vec3(.0, .0, 1.0)
        val frames = List(16) { i ->
            TubeSegmentFrame(axis.scale(i * .25), axis.scale((i + 1) * .25), axis, axis, side, side, 1f, 1f)
        }
        val strip = TubeLighting(frames.size)
        for (smooth in listOf(true, false)) {
            val seen = mutableListOf<Int>()
            strip.sample(frames, Vec3(-48.0, .0, .0), smooth, { it.add(45.0, .0, .0) }) {
                seen.add(it.x)
                (it.x + 3) * 16
            }
            assertEquals((-3..(if (smooth) 1 else 0)).toList(), seen)
            for (i in frames.indices) {
                assertTrue(strip.start(i) <= strip.end(i))
                if (!smooth) assertEquals(strip.start(i), strip.end(i))
            }
        }
    }
}
