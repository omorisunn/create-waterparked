package net.omori_sunny.create_waterparked.client.render

import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh.TubeSegmentFrame
import net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Polygon
import kotlin.math.abs
import kotlin.math.sqrt

/** Local mesh tests, independent of a graphics context or running level. */
object FixedGhostClipTest {
    private val z = Vec3(0.0, 0.0, 1.0)
    private val x = Vec3(1.0, 0.0, 0.0)

    private fun tube(start: Double, end: Double, radius: Float) =
        TubeSegmentFrame(Vec3(.5, .5, start), Vec3(.5, .5, end), z, z, x, x, radius, radius)

    private fun cube(): List<Polygon> {
        val corners = listOf(Vec3.ZERO, x, Vec3(1.0, 1.0, .0), Vec3(.0, 1.0, .0))
        val shell = WaterslideGhostCsg.prismSolid(corners, corners.map { it.add(z) }, Vec3.ZERO, z)
        for (p in shell.polygons) {
            p.fromSolid = true
            for ((i, v) in p.vertices.withIndex()) {
                v.u = if (i == 1 || i == 2) 1f else 0f
                v.v = if (i >= 2) 1f else 0f
                v.light = 0x00b000a0
            }
        }
        return shell.polygons
    }

    private fun area(p: Polygon): Double {
        val vertices = p.vertices.map { Vec3(it.x.toDouble(), it.y.toDouble(), it.z.toDouble()) }
        return (2 until vertices.size).sumOf {
            vertices[it - 1].subtract(vertices[0]).cross(vertices[it].subtract(vertices[0])).length() / 2
        }
    }

    private fun near(value: Double, expected: Double) {
        check(abs(value - expected) < .0001) { "Expected $expected, got $value" }
    }

    @JvmStatic fun main(args: Array<String>) {
        val solid = cube()
        val shape = FixedGhostClip(4, .1f)
        // Two edges meet inside a single cell. Their shared cap must disappear.
        shape.add(listOf(tube(-1.0, .5, .25f)))
        shape.add(listOf(tube(.5, 2.0, .25f)))
        val cuts = shape.solids(BlockPos.ZERO)
        check(cuts.size == 2)
        check(shape.solids(BlockPos(1, 0, 0)).isEmpty())
        val mesh = FixedGhostClip.trim(solid, cuts)
        val (wall, lining) = mesh.partition { it.fromSolid }
        // Each end loses exactly the diamond's area. Duplicating overlapping
        // outside fragments incorrectly counts the corners two or more times.
        near(wall.sumOf(::area), 6 - 2 * .125)
        near(lining.sumOf(::area), sqrt(2.0))
        for (face in lining) {
            near(face.plane.nz.toDouble(), .0)
            for (v in face.vertices) {
                check(v.nx * (v.x - .5) + v.ny * (v.y - .5) < 0)
                check(v.u in 0f..1f && v.v in 0f..1f && v.light == 0x00b000a0)
            }
        }
        val bore = FixedGhostClip(8, .5f)
        bore.add(List(20) { i -> tube((i - 5) / 10.0, (i - 4) / 10.0, 2f) })
        val wide = bore.solids(BlockPos.ZERO)
        check(wide.size == 1) // merge straight spans before clipping
        check(FixedGhostClip.trim(solid, wide).isEmpty())
        near(solid.sumOf(::area), 6.0) // caching shared source quads is safe
    }
}
