package net.omori_sunny.create_waterparked.game.physics

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalFrame
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform
import kotlin.math.abs

/** Reconstruct the server's rigid transforms from the pairs in the trajectory.
 * There is no second path search on the client, and no dependency on a portal
 * block entity being delivered in the same packet as a ride. */
internal class PortalPlayback(path: SlideTrajectory) {
    private class Crossing(val time: Double, val tx: PortalTransform) {
        val inverse = tx.inverse()
    }
    private val crossings = path.passages.map { i ->
        val before = path.samples[i-1]
        val after = path.samples[i]
        val pass = checkNotNull(after.passage)
        Crossing(after.time,PortalTransform(frame(before,pass.departure),frame(after,pass.arrival)))
    }

    private fun frame(sample: SlideSample, axis: Vec3): PortalFrame {
        val n = axis.normalize()
        val x = sample.up.cross(n).normalize()
        return PortalFrame(sample.tubeCenter,x,n.cross(x).normalize(),n,sample.radius-SLIDE_WALL_THICKNESS)
    }

    /** Clock corrections can move time in either direction. */
    fun between(start: Double, end: Double, action: (PortalTransform) -> Unit) {
        if (end >= start) {
            for (i in crossings.indices) {
                val c = crossings[i]
                if (c.time > end) break
                if (c.time > start) action(c.tx)
            }
        } else {
            for (i in crossings.indices.reversed()) {
                val c = crossings[i]
                if (c.time <= end) break
                if (c.time <= start) action(c.inverse)
            }
        }
    }

    /** Only the deflection within a continuous tube contributes to roll or head lag. */
    fun direction(v: Vec3, start: Double, end: Double): Vec3 {
        var direction = v
        between(start,end) { direction = it.vector(direction) }
        return direction
    }

    /** Transform the eye independently of the torso. It may have already
     * crossed a rising aperture, or still trail behind after a steep descent.
     * Return the transform from this leg into the leg containing the eye. */
    fun eyeCrossing(time: Double, eye: Vec3, body: Vec3): PortalTransform? {
        var previous: Crossing? = null
        var next: Crossing? = null
        for (i in crossings.indices) {
            val c = crossings[i]
            if (c.time > time) { next = c; break }
            previous = c
        }
        fun crossed(tx: PortalTransform, sign: Double): Boolean {
            val depth = tx.from.depth(eye) * sign
            if (depth <= .0 || tx.from.depth(body)*sign > 1e-4) return false
            return tx.contains(eye) && abs(depth) <= eye.distanceTo(body)+1e-4
        }
        if (previous != null && crossed(previous.inverse,-1.0)) return previous.inverse
        if (next != null && crossed(next.tx,1.0)) return next.tx
        return null
    }

    companion object {
        fun of(path: SlideTrajectory) = if (path.passages.isEmpty()) null else PortalPlayback(path)
    }
}
