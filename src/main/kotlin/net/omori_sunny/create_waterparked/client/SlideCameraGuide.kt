package net.omori_sunny.create_waterparked.client

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.game.physics.SlideTrajectory
import kotlin.math.abs
import kotlin.math.sign

/**
 * A view of the actual solved tube, in its own local coordinates. The rider
 * can swing from wall to wall. Following velocity alone turns that motion into
 * a series of fast left/right pans, even on a perfectly straight slide.
 *
 * Build once when a segment arrives. Never join a chord across an aperture,
 * a launch or a change of carrier. No offset is applied to the player model.
 */
internal class SlideCameraGuide @JvmOverloads constructor(
    path: SlideTrajectory,
    private val landing: Boolean = false,
    boarding: Boolean = false
) {
    private val samples = path.samples
    private val axes = Array(samples.size) { samples[it].tangent }
    private val shift = Array(samples.size) { Vec3.ZERO }

    init {
        // Only needed while building the guide. Rendering still reads two
        // neighbouring samples, independent of frame rate or replay seeks.
        val lift = arrayOfNulls<Vec3>(samples.size)
        val heights = DoubleArray(samples.size)
        val radii = DoubleArray(samples.size) { samples[it].radius.toDouble() }
        var start = 0
        while (start < samples.size) {
            if (!samples[start].inTube) {
                start++
                continue
            }
            var end = start
            while (end < samples.lastIndex && samples[end + 1].inTube) end++
            var leg = start
            while (leg <= end) {
                var last = leg
                while (last < end && samples[last + 1].passage == null) last++
                for (i in leg..last) {
                    // A carrier transfer can start a new packet at the exact
                    // landing. Keep the same fade as a jump within one packet.
                    val enter = if (start == 0 && !landing) 1.0 else (samples[i].time - samples[start].time) / .2
                    val leave = if (end == samples.lastIndex) 1.0 else (samples[end].time - samples[i].time) / .2
                    val a = minOf(enter, leave, 1.0).coerceAtLeast(.0)
                    prepare(i, leg, last, a * a * (3 - 2 * a), lift, heights)
                }
                leg = last + 1
            }
            smoothHeight(start, end, lift, heights, radii)
            start = end + 1
        }

        // From walking to riding, pick up the body at its real contact point.
        // Ease in only the centring offset. The gaze already follows the tube.
        // A refresh or a carrier change has its own continuous eye position.
        if (boarding && !landing) for (i in samples.indices) {
            val t = (samples[i].time - samples.first().time) / .2
            if (t >= 1.0) break
            shift[i] = shift[i].scale(t * t * (3.0 - 2.0 * t))
        }
    }

    private fun prepare(i: Int, start: Int, end: Int, blend: Double, lift: Array<Vec3?>, heights: DoubleArray) {
        val s = samples[i]
        var first = i
        var last = i
        // Bound the stencil in both distance and time. Fine samples near
        // contacts and at a fast flare should not outweigh the rest.
        while (first > start && i - first < 6 && s.time - samples[first].time < .105 &&
            s.tubeCenter.distanceToSqr(samples[first].tubeCenter) < 6.25) first--
        while (last < end && last - i < 6 && samples[last].time - s.time < .105 &&
            s.tubeCenter.distanceToSqr(samples[last].tubeCenter) < 6.25) last++
        // Use the exact normals of the rigid frame at the two samples
        // sharing an aperture. A one-sided chord can tilt in a bend.
        val chord = s.passage?.arrival ?: samples.getOrNull(i + 1)?.passage?.departure
            ?: samples[last].tubeCenter.subtract(samples[first].tubeCenter)
        if (chord.lengthSqr() < 1e-5) return
        val axis = chord.normalize()
        if (axis.dot(s.tangent) < .12) return // a real reversal or a fall through an opening
        axes[i] = s.tangent.lerp(axis, blend).normalize()

        val side = axis.cross(s.up)
        if (side.lengthSqr() < 1e-6) return
        val right = side.normalize()
        val radial = s.position.subtract(s.tubeCenter)
        val up = right.cross(axis)
        lift[i] = up.scale(blend)
        heights[i] = radial.dot(up)
        val lateral = radial.dot(right)
        // A half-block weave is common even on a straight. Keep the response
        // linear through a normal trough, easing the displacement limit only
        // on broad landing flares. This changes neither height nor progress.
        val extra = (abs(lateral) - 1.2).coerceAtLeast(.0)
        val amountToCenter = abs(lateral) - extra * extra / (extra + .35)
        shift[i] = right.scale(-blend * .985 * sign(lateral) * amountToCenter)
    }

    /**
     * At a portal the two samples represent one instant. Their local up
     * axes correspond, even at a banked exit. Carry only the changes in
     * local height and radius through that instant. This gives the same
     * filter response on both sides without interpolating world positions.
     */
    private fun smoothHeight(start: Int, end: Int, lift: Array<Vec3?>, heights: DoubleArray, radii: DoubleArray) {
        var heightBase = .0
        var radiusBase = .0
        for (i in start + 1..end) {
            if (samples[i].passage != null) {
                heightBase = heights[i] - heights[i - 1]
                radiusBase = radii[i] - radii[i - 1]
            }
            heights[i] -= heightBase
            radii[i] -= radiusBase
        }
        for (i in start..end) {
            val up = lift[i] ?: continue
            val correction = heave(i, start, end, lift, heights, radii)
            if (abs(correction) > 1e-9) shift[i] = shift[i].add(up.scale(correction))
        }
    }

    /**
     * Each time a rider swings up a facet the body rises, even when the
     * slide is level. Smooth only the height relative to the local axis.
     * A symmetric, time-weighted window follows the grade without lag.
     * Downweight flared mouths so a wide section cannot pull the camera
     * towards the floor of the neighbouring narrow tube, or vice versa.
     */
    private fun heave(i: Int, start: Int, end: Int, lift: Array<Vec3?>,
                      heights: DoubleArray, radii: DoubleArray): Double {
        val here = samples[i]
        var sum = .0
        var weights = .0
        val pivot = if (i > start && here.passage != null) i - 1 else i
        for (j in maxOf(start, pivot - 18)..minOf(end, pivot + 18)) {
            if (lift[j] == null) continue
            val other = samples[j]
            val dt = (other.time - here.time) / .65
            if (abs(dt) >= 1.0) continue
            val span = samples[minOf(end, j + 1)].time - samples[maxOf(start, j - 1)].time
            val width = (radii[j] - radii[i]) / .65
            val w = (1 - dt * dt) / (1 + width * width)
            val weight = span * w * w
            sum += weight * (heights[j] - heights[i])
            weights += weight
        }
        if (weights <= 1e-9) return .0
        // Limit excursions on extreme banking. The camera still follows a
        // deliberate climb and retains a little of the contact response.
        val delta = sum / weights
        val excess = (abs(delta) - .55).coerceAtLeast(.0)
        return .985 * (delta - sign(delta) * excess * excess / (excess + .30))
    }

    private fun interpolate(values: Array<Vec3>, at: SlideTrajectory.AtTime): Vec3 {
        val i = at.index
        val a = values[i]
        if (i == samples.lastIndex || samples[i + 1].passage != null) return a
        val dt = samples[i + 1].time - samples[i].time
        if (dt <= 1e-9) return a
        return a.lerp(values[i + 1], ((at.sample.time - samples[i].time) / dt).coerceIn(.0, 1.0))
    }

    fun direction(at: SlideTrajectory.AtTime, strength: Double): Vec3 {
        val raw = at.sample.tangent
        if (strength <= .0 || !at.sample.inTube) return raw
        val smoothed = interpolate(axes, at)
        if (raw.dot(smoothed) < .1) return raw
        return raw.lerp(smoothed, strength).normalize()
    }

    fun eyeAnchor(at: SlideTrajectory.AtTime, strength: Double): Vec3 =
        if (strength <= .0 || !at.sample.inTube) at.sample.position
        else at.sample.position.add(interpolate(shift, at).scale(strength))
}
