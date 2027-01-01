package net.omori_sunny.create_waterparked.client.render

import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.omori_sunny.create_waterparked.client.flywheel.TubeRing
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh.TubeSegmentFrame
import net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Polygon
import net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Solid
import net.omori_sunny.create_waterparked.game.TubePolygon
import kotlin.math.cos
import kotlin.math.sin

/** In the anchor's local frame, even when Sable stores it millions of blocks
 * away. All wall cells on an edge share its rings and convex cutting planes. */
internal class FixedGhostClip(sides: Int, private val wall: Float) {
    private val count = maxOf(3, sides)
    private val degrees = FloatArray(count) { 90f + it * (360f / count) }
    private val x = FloatArray(count) { cos(Math.toRadians(degrees[it].toDouble())).toFloat() }
    private val y = FloatArray(count) { sin(Math.toRadians(degrees[it].toDouble())).toFloat() }
    private val spans = ArrayList<Span>()

    private inner class Ring(val sample: TubeRing) {
        val vertices = List(count) { k -> sample.point(x[k], y[k], degrees[k], false, wall) }
        val bounds by lazy(LazyThreadSafetyMode.NONE) {
            AABB(vertices.minOf { it.x }, vertices.minOf { it.y }, vertices.minOf { it.z },
                vertices.maxOf { it.x }, vertices.maxOf { it.y }, vertices.maxOf { it.z })
        }

        fun followsChord(a: Ring, b: Ring, t: Double): Boolean {
            for (i in 0 until count) {
                if (vertices[i].distanceToSqr(a.vertices[i].lerp(b.vertices[i], t)) > CHORD_ERROR_SQ)
                    return false
            }
            return true
        }
    }

    private inner class Span(val first: Ring, val last: Ring) {
        val bounds = first.bounds.minmax(last.bounds).inflate(1e-4)
        val solid by lazy(LazyThreadSafetyMode.NONE) {
            WaterslideGhostCsg.prismSolid(first.vertices, last.vertices, first.sample.spine, last.sample.spine)
        }
    }

    fun add(frames: List<TubeSegmentFrame>) {
        if (frames.isEmpty()) return
        // A straight, constant-radius run needs only its two end rings.
        var start = Ring(TubeRing.at(frames.first(), 0f))
        var end: TubeSegmentFrame? = null
        for (frame in frames) {
            val chord = frame.currSpine.subtract(frame.prevSpine)
            if (chord.lengthSqr() < 1e-12) continue
            val straight = frame.prevProfile == null && frame.currProfile == null &&
                frame.prevRadius == frame.currRadius &&
                frame.prevTangent.distanceToSqr(frame.currTangent) < 1e-12 &&
                frame.prevLateral.distanceToSqr(frame.currLateral) < 1e-12 &&
                frame.prevTangent.distanceToSqr(chord.normalize()) < 1e-12
            if (straight) {
                end = frame
                continue
            }
            if (end != null) {
                val next = Ring(TubeRing.at(end, 1f))
                spans.add(Span(start, next))
                start = next
                end = null
            }
            // Keep the real tube subdivisions at sharp bends. On a gentle
            // bend, verify every intermediate vertex before merging slices.
            val rings = Array(TubePolygon.LENGTH_SUBDIVISIONS + 1) { i ->
                if (i == 0) start else Ring(TubeRing.at(frame, i.toFloat() / TubePolygon.LENGTH_SUBDIVISIONS))
            }
            var i = 0
            while (i < rings.lastIndex) {
                var j = rings.lastIndex
                while (j > i + 1 && (i+1 until j).any {
                    !rings[it].followsChord(rings[i], rings[j], (it-i).toDouble() / (j-i))
                }) j--
                spans.add(Span(rings[i], rings[j]))
                i = j
            }
            start = rings.last()
        }
        if (end != null) spans.add(Span(start, Ring(TubeRing.at(end, 1f))))
    }

    fun solids(cell: BlockPos): List<Solid> {
        val box = AABB(cell)
        val result = ArrayList<Solid>()
        for (span in spans) if (span.bounds.intersects(box)) result += span.solid
        return result
    }

    companion object {
        private const val CHORD_ERROR_SQ = 1.0 / (512.0 * 512.0)

        fun trim(faces: List<Polygon>, cuts: List<Solid>): List<Polygon> {
            if (faces.isEmpty() || cuts.isEmpty()) return faces
            val outside = WaterslideGhostCsg.difference(faces, cuts)
            return outside + WaterslideGhostCsg.cutFace(faces, cuts)
        }
    }
}
