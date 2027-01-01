package net.omori_sunny.create_waterparked.client.flywheel

import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.attachment.BandLighting
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalAccess
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalFrame
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PortalTubeLightingTest {
    private val x = Vec3(1.0, .0, .0)
    private val y = Vec3(.0, 1.0, .0)
    private val z = Vec3(.0, .0, 1.0)
    private val inlet = PortalFrame(Vec3(-8291.5, 12.0, .0), x, y, z, 1.3)
    private val outlet = PortalFrame(Vec3(.5, 84.0, 7378.5), z.reverse(), y, x, 1.6)
    private fun packed(block: Int, sky: Int) = block or (sky shl 16)

    private fun read(pos: BlockPos) = when (pos) {
        BlockPos(-8292, 12, -1) -> packed(80, 80)
        BlockPos(-8292, 12, 0) -> packed(40, 160)
        BlockPos(0, 84, 7378) -> packed(160, 64)
        BlockPos(1, 84, 7378) -> packed(200, 192)
        else -> error("Read from the imaginary path between distant portal mouths at $pos")
    }

    @Test fun signedAndFlippedOneWayLinksUseTheApproachAndTheDeparture() {
        for ((access, reverse, expected) in listOf(
            Triple(PortalAccess.FORWARD, false, packed(120, 124)),
            Triple(PortalAccess.FORWARD, true, packed(110, 92)),
            Triple(PortalAccess.BACKWARD, false, packed(100, 112)),
            Triple(PortalAccess.BACKWARD, true, packed(110, 144)),
            Triple(PortalAccess.BOTH, false, packed(110, 118)),
            Triple(PortalAccess.BOTH, true, packed(110, 118))
        )) {
            val gate = PortalTransform(inlet, outlet, reverse, access)
            assertEquals(expected, TubeSeam.shared(gate, ::read))
            assertEquals(expected, TubeSeam.shared(gate.inverse(), ::read))
        }
    }

    @Test fun pendingLightOrMissingChunkKeepsNativeLightButZeroIsValid() {
        val gate = PortalTransform(inlet, outlet)
        val missing = BlockPos.containing(outlet.center)
        for (link in listOf(gate, gate.inverse())) {
            assertNull(TubeSeam.shared(link) { if (it == missing) null else read(it) })
            assertEquals(0, TubeSeam.shared(link) { 0 })
            assertEquals(packed(120, 120), TubeSeam.shared(link) { if (it.y == 12) 0 else packed(240, 240) })
        }
    }

    @Test fun bothRingsOfDifferentlyTessellatedCutsMeetAndFadeBackAlongTheSpine() {
        val joint = packed(120, 120)
        val local = packed(0, 240)
        val remote = packed(240, 0)
        for ((radii, native) in listOf(
            doubleArrayOf(-3.0, -2.0, -1.1, -.27, .18, 1.0, 1.8, 3.0) to local,
            doubleArrayOf(-3.0, -1.8, -1.1, -.85, .45, 1.2, 2.0, 3.0) to remote
        )) {
            val strip = TubeLighting(radii.lastIndex)
            strip.sample(true) { _, _ -> native }
            strip.join(listOf(TubeSeam(5.0, joint))) { 5 + radii[it] }
            assertEquals(native, strip.start(0))
            assertEquals(native, strip.end(strip.size - 1))
            for (i in 0..8) assertEquals(joint, strip.at(3, i / 8f))
            assertTrue((strip.start(1) and 0xffff) in 1..239)
            for (i in 1 until strip.size) assertEquals(strip.start(i), strip.end(i - 1))
            strip.sample(false) { _, t ->
                assertEquals(.5, t)
                native
            }
            strip.join(listOf(TubeSeam(5.0, joint))) { error("AO disabled") }
            assertEquals(native, strip.at(3, .4f))
        }
    }

    @Test fun shortNestedStretchIsOrderIndependentAndCrossesAnchorWithoutALightStep() {
        val a = TubeSeam(0.0, packed(32, 240))
        val b = TubeSeam(2.0, packed(240, 32))
        val list = listOf(a, b)
        val strip = TubeLighting(8)
        strip.sample(true) { _, _ -> 0 }
        strip.join(list) { it * .25 }
        val reversed = TubeLighting(8)
        reversed.sample(true) { _, _ -> 0 }
        reversed.join(list.reversed()) { it * .25 }
        assertEquals(a.light, strip.start(0))
        assertEquals(b.light, strip.end(7))
        for (i in 0..7) {
            assertEquals(strip.start(i), reversed.start(i))
            assertTrue((strip.start(i) and 65535) <= (strip.end(i) and 65535))
        }
        val next = TubeLighting(2)
        next.sample(true) { _, _ -> 0 }
        next.join(list.map { it.copy(along = it.along - 1.0) }) { it * .5 }
        assertEquals(strip.start(4), next.start(0))
    }

    @Test fun attachmentsUseTheirOwnStationDistancesAndResetAfterUnlinking() {
        val band = BandLighting(Array(3) { z.scale(it * .5) }, doubleArrayOf(8.25, 8.75, 9.25))
        val local = packed(240, 0)
        val shared = packed(120, 120)
        assertEquals(shared, band.sample(Vec3.ZERO, x, y, z, listOf(TubeSeam(8.5, shared))) { local })
        assertEquals(local, band.sample(Vec3.ZERO, x, y, z) { local })
    }

    @Test fun exposedRimsUseTheirSharedWallRowOnlyWhenSmoothing() {
        val strip = TubeLighting(4)
        for (smooth in listOf(true, false, true)) {
            strip.sample(smooth) { _, _ -> 0 }
            strip.join(listOf(TubeSeam(-.1, 96), TubeSeam(4.1, 208))) { it.toDouble() }
            assertEquals(if (smooth) 96 else null, strip.rim(true))
            assertEquals(if (smooth) 208 else null, strip.rim(false))
        }
    }
}
