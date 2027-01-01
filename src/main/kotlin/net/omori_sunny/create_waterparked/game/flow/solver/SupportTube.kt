package net.omori_sunny.create_waterparked.game.flow.solver

import com.simibubi.create.content.trains.track.BezierConnection
import net.minecraft.util.Mth
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorLayout
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.TubePolygon
import net.omori_sunny.create_waterparked.game.flow.api.SlideAnchorLiftContract as Lift
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min

/** The bracket sits on the faceted wall. Physics samples of an ideal circular
 * bore cannot describe the edges of a wide, low-polygon slide. */
internal object SupportTube {
    // Keep the Bezier's own section parameters, without the optional free lip.
    // The foot is at the joint even when an open end extends past it.
    fun frames(level: Level, curve: BezierConnection, r0: Float, r1: Float, rail: Boolean, lips: Boolean = false): List<Frame> {
        val coarse = SlideCurveGeometry.sampleFrames(level, curve, r0, r1, Double.MAX_VALUE, lips)
        if (!rail) return subdivide(coarse)
        var last: Vec3? = null
        return subdivide(coarse.map { f ->
            var lateral = SlideCurveGeometry.railLateral(curve, f.t, f.tangent, level)
            if (last?.let { lateral.dot(it) < 0.0 } == true) lateral = lateral.reverse()
            last = lateral
            f.copy(lateral = lateral, up = f.tangent.cross(lateral).normalize())
        })
    }

    // Same piecewise cubic and orthonormal axes as TubeRing and the GPU shader.
    internal fun subdivide(coarse: List<Frame>): List<Frame> {
        if (coarse.size < 2) return coarse
        val steps = TubePolygon.LENGTH_SUBDIVISIONS
        val out = ArrayList<Frame>((coarse.size - 1) * steps + 1)
        for (i in 1..coarse.lastIndex) {
            val a = coarse[i - 1]
            val b = coarse[i]
            for (k in (if (i == 1) 0 else 1)..steps) {
                val t = k.toFloat() / steps
                out += SlideCurveGeometry.tubeSection(a.center, b.center, a.tangent, b.tangent,
                    a.lateral, b.lateral, t) { center, tangent, lateral, up ->
                    Frame(Mth.lerp(t, a.t, b.t), center, tangent, lateral, up,
                        Mth.lerp(t, a.radius, b.radius), SlideProfile.blendShared(a.profile, b.profile, t))
                }
            }
        }
        return out
    }

    /** A cut through a facet interpolates between its actual ends. Sampling
     * the radius again at the cut angle would put the strap back on a circle. */
    class RimPoint(private val lo: Double, private val hi: Double, val angle: Double) {
        fun at(frame: Frame, extra: Double, wall: Double): Vec3 {
            fun vertex(a: Double): Vec3 {
                val multiplier = frame.wallMultiplier(Math.toDegrees(a).toFloat())
                val r = Lift.outerRadius(frame.radius.toDouble(), wall, multiplier.toDouble())
                return frame.center.add(frame.radial(a).scale(r + extra))
            }
            if (angle <= lo) return vertex(lo)
            if (angle >= hi) return vertex(hi)
            return vertex(lo).lerp(vertex(hi), (angle - lo) / (hi - lo))
        }
    }

    private data class Span(val a: RimPoint, val b: RimPoint)

    /** Keep material seams as vertices because they split the tube facets.
     * Adjoining solid cells share one continuous skin. Only gaps get lids. */
    fun arcs(config: WaterslideSectorConfig, down: Double, sides: Int): List<List<RimPoint>> {
        val pieces = ArrayList<Span>()
        val first = down - PI / 3
        val last = down + PI / 3
        for (placed in WaterslideSectorLayout.place(config)) {
            if (placed.sector.material == SectorMaterial.OPEN) continue
            TubePolygon.visit(WaterslideSectorLayout.normalize(placed.startAngle),
                placed.endAngle - placed.startAngle, sides) { a, b, _, _, _, _ ->
                val width = Math.toRadians((b - a).toDouble())
                val mid = unwrap(Math.toRadians((a + b) * .5), down)
                val lo = mid - width * .5
                val hi = mid + width * .5
                val start = max(first, lo)
                val end = min(last, hi)
                if (end - start > 1e-6)
                    pieces += Span(RimPoint(lo, hi, start), RimPoint(lo, hi, end))
            }
        }
        val strips = ArrayList<MutableList<RimPoint>>()
        for ((a, b) in pieces.sortedBy { it.a.angle }) {
            val previous = strips.lastOrNull()
            if (previous != null && a.angle - previous.last().angle < 1e-6) previous += b
            else strips += arrayListOf(a, b)
        }
        return strips
    }
}
