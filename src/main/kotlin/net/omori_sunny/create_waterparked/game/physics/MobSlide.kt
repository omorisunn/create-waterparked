package net.omori_sunny.create_waterparked.game.physics

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorLayout
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.flow.solver.FrozenEdge
import net.omori_sunny.create_waterparked.game.flow.solver.wall
import kotlin.math.*

/** Like immersion, use an upright capsule. Wire samples remain box centres, never feet or head probes. */
internal class MobSlide(width: Double, height: Double, gravity: Vec3) {
    val radius = width * .5
    private val up = gravity.normalize().reverse()
    private val stem = up.scale(max(.0, height * .5 - radius))

    private fun project(v: Vec3, axis: Vec3) = v.subtract(axis.scale(v.dot(axis)))
    fun lower(offset: Vec3, axis: Vec3) = project(offset.subtract(stem), axis)
    fun upper(offset: Vec3, axis: Vec3) = project(offset.add(stem), axis)

    /** Lower contact is solved by the integrator, except at capture and on field replacement.
     * A solid ceiling may shift the capsule, but never through the opposite wall. */
    inline fun fit(offset: Vec3, axis: Vec3, initial: Boolean, penetration: (Vec3) -> Double): Vec3? {
        var result = offset
        if (initial) {
            val bottom = lower(offset, axis)
            val excess = penetration(bottom)
            if (excess > .0) result = result.subtract(bottom.normalize().scale(excess))
        }
        val top = upper(result, axis)
        val excess = penetration(top)
        if (excess <= .0) return result
        result = result.subtract(top.normalize().scale(excess))
        return result.takeIf { penetration(lower(it, axis)) <= .012 }
    }

    data class Hit(val towardSecond: Boolean, val startT: Float?, val point: Vec3, val tangent: Vec3,
                   val fraction: Double, val inward: Double, val clearance: Double, val arc: Double)

    private fun clearance(edge: FrozenEdge, frame: Frame, point: Vec3): Double {
        val offset = point.subtract(frame.center)
        val foot = lower(offset, frame.tangent)
        // An open roof can accommodate a tall head, but is not an infinite axial entrance.
        var margin = frame.wall(atan2(foot.dot(frame.up), foot.dot(frame.lateral))) - foot.length()
        if (margin < -.012) return margin
        for (v in listOf(foot, upper(offset, frame.tangent))) {
            for (i in 0 until 24) {
                val a = i * PI / 12
                val x = v.dot(frame.lateral) + radius * cos(a)
                val y = v.dot(frame.up) + radius * sin(a)
                val angle = atan2(y, x)
                val gap = frame.wall(angle) - hypot(x, y)
                if (gap < margin && !open(edge, angle)) margin = gap
            }
        }
        return margin
    }

    private fun open(edge: FrozenEdge, angle: Double) = WaterslideSectorLayout.sectorAt(edge.placed,
        Math.toDegrees(angle).toFloat())?.sector?.material == SectorMaterial.OPEN

    /** Sweep one actual Post-to-Post displacement in the moving slide's frame. */
    fun hit(edge: FrozenEdge, start: Vec3, end: Vec3, look: Vec3, firstScan: Boolean = false,
            departed: SlideEdgeKey? = null,
            flow: (Double) -> Double? = { null }, blocked: (Boolean) -> Boolean = { false }): Hit? {
        val move = end.subtract(start)
        if (move.lengthSqr() !in 1e-12..100.0) return null
        var best: Hit? = null
        fun mouth(first: Boolean) {
            val f = if (first) edge.frames.first() else edge.frames.last()
            val inward = if (first) f.tangent else f.tangent.reverse()
            val advance = move.dot(inward)
            val a = start.subtract(f.center).dot(inward)
            val b = end.subtract(f.center).dot(inward)
            if (advance <= 1e-6 || b < .0) return
            // A late first observation must still straddle the lip and fit at both ends of the step.
            if (a > .0 && (!firstScan || b > min(radius, .2) || clearance(edge, f, start) < -.012)) return
            val t = if (a > .0) 1.0 else (-a / advance).coerceIn(.0, 1.0)
            val point = start.lerp(end, t)
            val margin = clearance(edge, f, point)
            if (margin < -.012 || blocked(first)) return
            best = Hit(first, null, point, inward, t, advance * 20, margin, if (first) .0 else edge.length)
        }
        // A jump can land back in this trough, but never recapture its own axial lip.
        val returning = edge.key == departed
        if (!returning && edge.openStart) mouth(true)
        if (!returning && edge.openEnd) mouth(false)
        if (move.dot(up) >= -1e-6 || edge.placed.none { it.sector.material == SectorMaterial.OPEN }) return best

        // Cross the actual trough opening with the lower capsule, not an imaginary closed roof.
        for (i in 1..edge.frames.lastIndex) {
            val a = edge.frames[i-1].center
            val span = edge.frames[i].center.subtract(a)
            val axis = span.normalize()
            val across = up.cross(axis).normalize()
            val above = axis.cross(across)
            val fall = -move.dot(above)
            if (fall <= 1e-6) continue
            val high = start.subtract(stem).subtract(a).dot(above)
            if (high > fall || high < .0 && !firstScan) continue
            val t = if (high < .0) 1.0 else high / fall
            if (t >= (best?.fraction ?: 2.0)) continue
            val point = start.lerp(end, t)
            val q = point.subtract(a).dot(span) / span.lengthSqr()
            if (q !in .0..1.0) continue
            val arc = edge.arc[i-1] + (edge.arc[i] - edge.arc[i-1]) * q
            val f = edge.frame(arc)
            val x = point.subtract(a).dot(across)
            val inner = (f.radius - SLIDE_WALL_THICKNESS) * (f.profile?.minOrNull() ?: 1f)
            val priorX = x - move.dot(across) * min(t, inner / fall)
            val margin = inner - max(abs(x), abs(priorX)) - radius
            if (margin < .0 || high < .0 && (clearance(edge, f, start) < -.012 || clearance(edge, f, point) < -.012)) continue
            val top = atan2(above.dot(f.up), above.dot(f.lateral))
            if (edge.interval(top + PI) == null) continue
            val lo = top - asin(((max(x, priorX) + radius) / inner).coerceIn(-1.0, 1.0))
            val hi = top - asin(((min(x, priorX) - radius) / inner).coerceIn(-1.0, 1.0))
            if (!open(edge, lo) || !open(edge, hi) || edge.placed.any {
                    it.sector.material != SectorMaterial.OPEN && it.endAngle > it.startAngle &&
                        WaterslideSectorLayout.normalize(it.startAngle - Math.toDegrees(lo).toFloat()) <= Math.toDegrees(hi - lo)
                }) continue
            val reach = radius + abs(stem.dot(axis)) + .075
            if (edge.openStart && arc <= reach && (returning || blocked(true)) ||
                edge.openEnd && edge.length - arc <= reach && (returning || blocked(false))) continue
            val along = move.dot(f.tangent) * 20
            val direction = along.takeIf { abs(it) >= .5 } ?: (-up.dot(f.tangent)).takeIf { abs(it) > .001 }
                ?: flow(arc)?.takeIf { abs(it) > .01 } ?: look.dot(f.tangent).takeIf { abs(it) > .1 } ?: 1.0
            val inward = if (direction > .0) f.tangent else f.tangent.reverse()
            best = Hit(direction > .0, f.t, point, inward, t, fall * 20, margin, arc)
        }
        return best
    }

    companion object {
        // A fresh spawn's old position may still be the origin. Do not synthesise a sweep from velocity.
        fun firstStep(old: Vec3, current: Vec3, age: Int): Vec3? =
            old.takeIf { age > 0 && old.distanceToSqr(current) in 1e-12..6.25 }
    }
}
