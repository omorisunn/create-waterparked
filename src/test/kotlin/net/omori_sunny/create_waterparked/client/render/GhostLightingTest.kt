package net.omori_sunny.create_waterparked.client.render

import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Polygon
import net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Vertex
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GhostLightingTest {
    @Test fun nestedViewsShareOneProbeButLightAndConnectedMaterialsInvalidateIndependently() {
        val probe = GhostLighting.Probe()
        val wall = BlockPos(-581, 58, -50)
        var reads = 0
        var lightReads = 0
        var diagonal = 11L
        var torch = 0x40
        fun poll(tick: Long, smooth: Boolean, pos: BlockPos = wall): Boolean =
            probe.changed(pos, tick, smooth) { at, lightNeeded ->
                reads++
                if (lightNeeded) lightReads++
                val neighbour = if (at == wall.offset(1, 1, 0)) diagonal else 1L
                val light = if (lightNeeded && at == wall.north()) torch else 0
                (neighbour shl 32) or light.toLong()
            }
        assertTrue(poll(8, true))
        assertTrue(probe.neighboursChanged)
        repeat(4) { assertFalse(poll(8, true)) }
        assertEquals(27, reads)
        assertEquals(27, lightReads)
        torch = 0xe0
        assertTrue(poll(9, true))
        assertFalse(probe.neighboursChanged)
        lightReads = 0
        assertTrue(poll(9, false))
        assertFalse(probe.neighboursChanged)
        assertEquals(7, lightReads)
        diagonal++
        assertTrue(poll(10, false))
        assertTrue(probe.neighboursChanged)
        assertFalse(poll(11, false))
        assertFalse(probe.neighboursChanged)
        // A moving vessel has a different world light probe even within one game tick.
        assertTrue(poll(11, false, wall.east()))
    }

    private fun point(x: Float, y: Float, z: Float = 0f) =
        Vertex(x, y, z, 0f, 0f, 1f, x, y, -1, 0, 42)

    private fun wall(smooth: Boolean) = Polygon(
        mutableListOf(point(0f, 0f), point(1f, 0f), point(1f, 1f), point(0f, 1f)), true
    ).also { face ->
        GhostLighting.bind(face, 0)
        for (v in face.vertices) {
            val block = if (smooth) (v.x * 240).toInt() else 32
            val sky = if (smooth) (v.y * 160).toInt() else 64
            val shade = if (smooth) (v.x * v.y * 160).toInt() else 128
            v.light = block or (sky shl 16)
            v.color = 0x7f000000 or (shade * 0x10101)
        }
    }

    @Test fun exteriorIntersectionPreservesBothLightChannelsAndTint() {
        val v = wall(true).vertices
        val top = v[3].interpolate(v[2], .25f)
        assertEquals(0x00a0003c, top.light)
        assertEquals(0x7f282828, top.color)
        val middle = top.interpolate(v[0].interpolate(v[1], .25f), .5f)
        assertEquals(0x0050003c, middle.light)
        assertEquals(0x7f141414, middle.color)
        assertEquals(0, middle.sourceFace)
        assertEquals(42, middle.overlay)
    }

    @Test fun liningRefreshesInPlaceEvenWhenOriginallyBakedWithSmoothLightingOff() {
        val cut = Polygon(mutableListOf(point(.25f, .5f, -.125f), point(1f, .5f), point(.25f, 1f)), false)
        val flat = listOf(wall(false))
        val smooth = listOf(wall(true))
        val mesh = WaterslideGhostCsg.inheritCutFaceAttributes(listOf(cut), flat)
        val v = cut.vertices.first()
        fun geometry() = listOf(v.x, v.y, v.z, v.u, v.v, v.nx, v.ny, v.nz)
        val before = geometry()
        repeat(3) {
            assertEquals(0x7f808080, v.color)
            assertEquals(0x00400020, v.light)
            GhostLighting.refreshMesh(mesh, smooth)
            assertEquals(0x7f141414, v.color)
            assertEquals(0x0050003c, v.light)
            assertEquals(before, geometry())
            GhostLighting.refreshMesh(mesh, flat)
            assertEquals(before, geometry())
        }
    }

    @Test fun liningUsesAllFourSpriteCoordinatesWithoutCrossingAtlasTiles() {
        val source = wall(false)
        // The UVs of a trimmed sprite need not form a parallelogram.
        for ((i, v) in source.vertices.withIndex()) {
            v.u = listOf(.5f, .625f, .625f, .5625f)[i]
            v.v = listOf(.125f, .125f, .25f, .25f)[i]
        }
        val cut = Polygon(mutableListOf(point(.5f, .5f), point(1f, .5f), point(1f, 1f)), false)
        WaterslideGhostCsg.inheritCutFaceAttributes(listOf(cut), listOf(source))
        assertEquals(.578125f, cut.vertices[0].u)
        assertEquals(.1875f, cut.vertices[0].v)
        assertEquals(.625f, cut.vertices[2].u)
        assertTrue(cut.vertices.all { it.u in 0.5f..0.625f && it.v in 0.125f..0.25f })
    }

    @Test fun aSeparateCutoutDecalCannotPaintTheInsideOfThePipe() {
        val ring = listOf(Vec3(.25, .25, -2.0), Vec3(.75, .25, -2.0),
            Vec3(.75, .75, -2.0), Vec3(.25, .75, -2.0))
        val clip = WaterslideGhostCsg.prismSolid(ring, ring.map { it.add(0.0, 0.0, 4.0) },
            Vec3(.5, .5, -2.0), Vec3(.5, .5, 2.0))
        val decal = wall(false)
        val trimmed = FixedGhostClip.trim(listOf(decal), listOf(clip))
        assertTrue(trimmed.isNotEmpty())
        assertTrue(trimmed.all { it.fromSolid })
        assertTrue(trimmed.flatMap { it.vertices }.all { it.z == 0f && it.sourceFace == 0 })
    }

    @Test fun triangularModelFaceDoesNotLeaveBlackUnboundLining() {
        val source = wall(false)
        // A triangle exported as a baked quad can repeat the first point.
        source.vertices[3] = source.vertices.first().copy()
        val cut = Polygon(mutableListOf(point(.5f, .25f), point(1f, .25f), point(1f, 1f)), false)
        val mesh = WaterslideGhostCsg.inheritCutFaceAttributes(listOf(cut), listOf(source))
        for (v in cut.vertices) {
            assertEquals(0, v.sourceFace)
            assertEquals(0x00400020, v.light)
            assertEquals(0x7f808080, v.color)
            assertEquals(v.x, v.u, 1e-6f)
            assertEquals(v.y, v.v, 1e-6f)
        }
        source.vertices.forEach { it.light = 0x00d00060 }
        GhostLighting.refreshMesh(mesh, listOf(source))
        assertTrue(cut.vertices.all { it.light == 0x00d00060 })
    }

    @Test fun relightingUsesTheRightSourceQuadAndResistsAccumulatedRounding() {
        val flat = wall(false)
        GhostLighting.bind(flat, 1)
        val v = flat.vertices[3].interpolate(flat.vertices[1], .5f)
        val sources = listOf(wall(false), wall(true))
        GhostLighting.refresh(v, sources)
        assertEquals(0x7f282828, v.color)
        assertEquals(0x00500078, v.light)
        GhostLighting.refresh(v, emptyList())
        assertEquals(0x00500078, v.light)
        for (f in sources[1].vertices) f.light = 0x00e00030
        GhostLighting.refresh(v, sources)
        assertEquals(0x00e00030, v.light)
        assertEquals(0x7f282828, v.color)
    }
}
