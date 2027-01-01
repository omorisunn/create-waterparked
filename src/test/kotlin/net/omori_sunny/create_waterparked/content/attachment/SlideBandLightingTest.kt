package net.omori_sunny.create_waterparked.content.attachment

import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.attachment.BandLighting
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelProvider.Quad
import net.omori_sunny.create_waterparked.content.attachment.accelerator.AcceleratorBelt
import net.omori_sunny.create_waterparked.content.attachment.detector.detectorWalls
import net.omori_sunny.create_waterparked.content.waterslide.PlacedSector
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSector
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.roundToInt

class SlideBandLightingTest {
    private val white = ResourceLocation.withDefaultNamespace("white_concrete")
    private val blue = ResourceLocation.withDefaultNamespace("blue_concrete")
    private val glass = ResourceLocation.withDefaultNamespace("glass")
    private val tinted = ResourceLocation.withDefaultNamespace("cyan_stained_glass")
    private val x = Vec3(1.0, .0, .0)
    private val y = Vec3(.0, 1.0, .0)
    private val z = Vec3(.0, .0, 1.0)

    private class Strip : SlideBandProvider() {
        override fun backDistance(data: CompoundTag) = 1.0
        override fun frontDistance(data: CompoundTag) = 1.0

        fun shell(sectors: List<PlacedSector>, count: Int = 3): List<Quad> {
            val stations = List(count) { i ->
                Station(.0, .0, i.toDouble(), 1.0, .0, .0, .0, 1.0, .0, i.toDouble(), 1.0)
            }
            val out = ArrayList<Quad>()
            for (span in wallSpans(sectors, 8)) emitSpan(stations, span, out, null)
            return out
        }
    }

    private fun sector(from: Int, to: Int, block: ResourceLocation?) = PlacedSector(
        WaterslideSector(from, if (block == null) SectorMaterial.OPEN else SectorMaterial.BLOCK, block),
        from.toFloat(), to.toFloat()
    )

    private fun detector(sectors: List<PlacedSector>, skin: ResourceLocation?) =
        detectorWalls(sectors, skin) { it == glass || it == tinted }

    @Test fun onlyMatchingOpaqueDetectorCoversExposeTheWindows() {
        val floor = sector(225, 270, white)
        val stripe = sector(270, 315, blue)
        val windows = listOf(sector(180, 225, glass), floor, stripe, sector(315, 360, tinted))
        for (roof in listOf(sector(0, 180, null), sector(0, 180, glass))) {
            val sectors = windows + roof
            val visible = detector(sectors, white)
            assertEquals(listOf(floor, stripe), visible.filter { it.sector.material == SectorMaterial.BLOCK })
            // Both glass edges must have a cap. No cap is needed between the two solid facets.
            val faces = Strip().shell(visible, 2)
            assertEquals(10, faces.size)
            val rims = faces.filter { abs(it.u1 - FRAME_WIDTH) < 1e-6 && it.z0 != it.z3 }
            assertEquals(2, rims.size)
            assertTrue(rims.any { it.x0 < .0 } && rims.any { it.x0 > .0 })
            assertSame(sectors, detector(sectors, null))
            assertSame(sectors, detector(sectors, glass))
            assertSame(sectors, detector(sectors, ResourceLocation.withDefaultNamespace("red_concrete")))
        }
    }

    @Test fun allGlassOrAnEmptyMatchingSectorKeepsTheEntireBand() {
        val walls = listOf(sector(0, 180, glass), sector(180, 360, tinted))
        for (layout in listOf(walls, walls + sector(360, 360, white))) {
            for (skin in listOf(white, glass, tinted)) assertSame(layout, detector(layout, skin))
        }
        assertTrue(Strip().shell(detector(walls, glass)).isNotEmpty())
    }

    @Test fun everyCornerOnTheSameRingSharesLightIncludingTheCapsAndBelt() {
        val faces = Strip().shell(listOf(sector(225, 315, white)))
        val lights = BandLighting(Array(3) { z.scale(it.toDouble()) })
        val raw = intArrayOf(240 shl 16, 0, 240)
        lights.sample(Vec3.ZERO, x, y, z) { raw[it.z] }
        val expected = intArrayOf(raw.first(), (60 shl 16) or 60, raw.last())
        fun checkFace(q: Quad) {
            val depth = doubleArrayOf(q.z0, q.z1, q.z2, q.z3)
            for (i in 0..3) assertEquals(expected[depth[i].roundToInt()], lights.at(q, i))
        }
        faces.forEach(::checkFace)
        val belt = AcceleratorBelt(.5, 1f)
        val first = AcceleratorBelt.Row(.0, 8) { 1.0 }
        val second = AcceleratorBelt.Row(1.0, 8) { 1.0 }
        checkFace(belt.map(faces[1], first, second, 225.0, 270.0))
    }

    @Test fun narrowFacetsKeepUnitNormalsAndIndependentCreases() {
        val faces = Strip().shell(listOf(sector(269, 271, white)), 2)
        fun normal(q: Quad) = Vec3(q.nx, q.ny, q.nz).scale(BandLighting.normalScale(q))
        for (q in faces) assertEquals(1.0, normal(q).length(), 1e-9)
        assertEquals(-1.0, normal(faces[0]).dot(normal(faces[1])), 1e-9)
        val inner = faces.filter { it.z1 > it.z0 }
        assertEquals(2, inner.size)
        assertFalse(normal(inner.first()) == normal(inner.last()))
        val flat = faces.first().copy(nx = .0, ny = .0, nz = .0)
        assertEquals(Vec3.ZERO, normal(flat))
    }

    @Test fun movingThePoseResamplesItsAxisAndSkipsRepeatedCells() {
        val lights = BandLighting(Array(9) { z.scale(it * .25).add(.0, 1.0, .0) })
        for (offset in listOf(-3, 12)) {
            val seen = mutableListOf<BlockPos>()
            lights.sample(Vec3(offset.toDouble(), 7.0, 5.0), z.reverse(), y, x) {
                seen.add(it.immutable())
                it.x
            }
            assertEquals((offset..offset + 2).map { BlockPos(it, 8, 5) }, seen)
        }
    }

    @Test fun longestBandKeepsEveryRowIndex() {
        val faces = Strip().shell(listOf(sector(225, 270, white)), 64)
        val lights = BandLighting(Array(64) { z.scale(it.toDouble()) })
        lights.sample(Vec3.ZERO, x, y, z) { it.z }
        for (corner in 0..3) assertEquals(63, lights.at(faces.last(), corner))
    }

    private companion object {
        const val FRAME_WIDTH = .11f
    }
}
