package net.omori_sunny.create_waterparked.game.physics

import net.minecraft.world.phys.Vec3
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.omori_sunny.create_waterparked.content.attachment.ModSlideAttachments
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentManager
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import kotlin.math.acos
import kotlin.math.sin

enum class SlideEndReason {
    EXITED,
    STOPPED,
    BLOCKED,
    CANCELLED
}

const val SLIDE_WALL_THICKNESS = 0.1

private const val POINT_SLOP = 1.0E-12
private const val SPAN_SLOP = 1.0E-9
private const val ANGLE_SLOP = 1.0E-6

/** Recorded only on the arrival sample of a portal. Both axes point in
 * the direction of travel. The two samples' centres and up vectors complete
 * the transform, even if the player looks away or a chunk unloads in transit. */
data class SlidePassage(
    val departure: Vec3, val arrival: Vec3,
    // Local server evidence. A wire sample cannot authorize a crossing.
    internal val host: BlockPos? = null
)

data class SlideSample(
    val time: Double,
    val center: Vec3,
    val tubeCenter: Vec3,
    val tangent: Vec3,
    val up: Vec3,
    val radius: Float,
    val speed: Double,
    val inTube: Boolean = true,
    val watered: Boolean = false,
    val flowEdge: SlideEdgeKey? = null,
    val arc: Double = 0.0,
    val flowGeneration: Long = 0,
    val flowRun: Long? = null,
    val passage: SlidePassage? = null
) {
    val position: Vec3
        get() = center
}

// One computed ride; samples are 3D positions in slide-local space.
class SlideTrajectory(
    val samples: List<SlideSample>,
    val endReason: SlideEndReason,
    val endIsOpenEnd: Boolean,
    val exitVelocity: Vec3 = Vec3.ZERO,
    val landedOnSlide: Boolean = false,
    // Server evidence only. A client playback or a truncated path has no authority to launch.
    val openExit: SlideExit? = null
) {

    val duration: Double
        get() = samples.lastOrNull()?.time ?: 0.0

    val exitPosition: Vec3
        get() = samples.lastOrNull()?.position ?: Vec3.ZERO

    val exitTangent: Vec3
        get() = samples.lastOrNull()?.tangent ?: Vec3(0.0, 1.0, 0.0)

    val exitSpeed: Double
        get() = samples.lastOrNull()?.speed ?: 0.0

    data class AtTime(val sample: SlideSample, val index: Int)

    // Arrival and departure share a timestamp. Upper-bound sampling selects
    // the arrival at the plane itself and never interpolates through the gap.
    internal val passages by lazy(LazyThreadSafetyMode.NONE) {
        samples.indices.filter { it > 0 && samples[it].passage != null }
    }

    internal fun crossesPortal(start: Double, end: Double): Boolean =
        passages.any { samples[it].time > start && samples[it].time <= end }

    /** Only visited on portal membership or orientation changes. Avoid
     * restarting unrelated rides elsewhere in the same dimension. */
    internal fun affectedByPortals(level: ServerLevel, first: Int): Boolean {
        if (passages.any { it > first }) return true
        if (!SlideAttachmentManager.hasPortals(level)) return false
        var last: SlideEdgeKey? = null
        for (i in first until samples.size) {
            val key = samples[i].flowEdge ?: continue
            if (key == last) continue
            if (SlideAttachmentManager.onEdge(level,key).any { it.type() === ModSlideAttachments.PORTAL }) return true
            last = key
        }
        return false
    }

    /** Time of the first obstruction, in this segment's clock. Use actual
     * sample pairs: the flight and both sides of each portal are disjoint.
     * This never commits detector state or advances the ride. */
    internal inline fun stopBefore(start: Double, end: Double,
                                   limit: (SlideSample, SlideSample) -> Double): Double? {
        if (start >= end || start >= duration) return null
        val now = sampleAt(start)
        var from = now.sample
        for (i in now.index + 1 until samples.size) {
            val to = samples[i]
            if (to.time > from.time && to.passage == null && from.inTube && to.inTube) {
                val scale = limit(from, to)
                if (scale < 1.0) {
                    val stop = from.time + (to.time - from.time) * scale.coerceAtLeast(.0)
                    return stop.takeIf { it <= end }
                }
            }
            if (to.time >= end) break
            from = to
        }
        return null
    }

    fun sampleAt(time: Double): AtTime {
        if (samples.isEmpty()) {
            return AtTime(
                SlideSample(0.0, Vec3.ZERO, Vec3.ZERO, Vec3(0.0, 1.0, 0.0), Vec3(0.0, 1.0, 0.0), 1f, 0.0),
                0
            )
        }
        if (time <= 0.0) return AtTime(samples[0], 0)
        if (time >= samples.last().time) return AtTime(samples.last(), samples.size - 1)

        var lo = 0
        var hi = samples.size - 1
        while (lo + 1 < hi) {
            val mid = (lo + hi) / 2
            if (samples[mid].time <= time) lo = mid else hi = mid
        }
        val a = samples[lo]
        val b = samples[hi]
        val span = b.time - a.time
        val f = if (span <= SPAN_SLOP) 0.0 else (time - a.time) / span
        val center = a.center.lerp(b.center, f)
        val velocity = a.tangent.scale(a.speed).lerp(b.tangent.scale(b.speed),f)
        val unit = if (velocity.lengthSqr() > POINT_SLOP) velocity.normalize() else a.tangent
        val upB = if (a.up.dot(b.up) < 0.0) b.up.scale(-1.0) else b.up
        val up = slerpUnit(a.up, upB, f)
        val tubeCenter = a.tubeCenter.lerp(b.tubeCenter, f)
        val radius = a.radius + (b.radius - a.radius) * f.toFloat()
        val arc = if (a.flowEdge == b.flowEdge) a.arc+(b.arc-a.arc)*f else a.arc
        return AtTime(SlideSample(time, center, tubeCenter, unit, up, radius, velocity.length(), a.inTube, a.watered,
            a.flowEdge,arc,a.flowGeneration,a.flowRun), lo)
    }

    private fun slerpUnit(a: Vec3, b: Vec3, f: Double): Vec3 {
        if (a.lengthSqr() < POINT_SLOP) return if (b.lengthSqr() < POINT_SLOP) Vec3(0.0, 1.0, 0.0) else b.normalize()
        if (b.lengthSqr() < POINT_SLOP) return a.normalize()
        val dot = (a.dot(b) / (a.length() * b.length())).coerceIn(-1.0, 1.0)
        val omega = acos(dot)
        if (omega < ANGLE_SLOP) return a.normalize()
        val sinOmega = sin(omega)
        if (sinOmega < ANGLE_SLOP) return a.normalize()
        val wa = sin((1.0 - f) * omega) / sinOmega
        val wb = sin(f * omega) / sinOmega
        return a.scale(wa).add(b.scale(wb)).normalize()
    }
}
