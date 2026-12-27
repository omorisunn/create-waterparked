package net.omori_sunny.create_waterparked.game.physics

import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.flow.solver.wall

/** Recorded only by the outward mouth branch, never by leaving through a missing wall sector. */
class SlideExit internal constructor(val sampleIndex: Int, val first: Boolean, private val geometryRev: Long) {
    internal fun eligible(path: SlideTrajectory, at: SlideTrajectory.AtTime, key: SlideEdgeKey, revision: Long,
                          open: Boolean, center: Vec3, outward: Vec3, radius: Double): Boolean {
        if (path.openExit !== this || !path.endIsOpenEnd || path.endReason != SlideEndReason.EXITED ||
            path.landedOnSlide || !open || revision != geometryRev || at.sample.inTube || at.index < sampleIndex ||
            sampleIndex !in 1..path.samples.lastIndex || !path.samples[sampleIndex - 1].inTube) return false
        val start = path.samples[sampleIndex]
        val edge = start.flowEdge ?: return false
        if (edge != key || edge.primaryDirection != key.primaryDirection || start.inTube ||
            !(start.tangent.dot(outward) > 0.0) || !(at.sample.tangent.dot(outward) * at.sample.speed > 0.0)) return false

        // A short hop may return through the very same opening during the solver's self-reentry
        // cooldown. Test the crossing, not just the final position (which might be far below it).
        var a = start.position
        var d = a.subtract(center).dot(outward)
        if (!d.isFinite() || d < -1e-6) return false
        for (i in sampleIndex + 1..path.samples.lastIndex) {
            val next = path.samples[i]
            if (next.inTube) return false
            val b = next.position
            val e = b.subtract(center).dot(outward)
            if (!e.isFinite()) return false
            if (d > .0 && e <= .0 && crossed(a, b, center, outward.reverse(), radius)) return false
            a = b
            d = e
        }
        return true
    }

    internal companion object {
        /** In the receiving slide's local space. Never clamp to a spherical cap beyond a lip. */
        fun insideSpan(a: Frame, b: Frame, point: Vec3, radius: Double): Boolean {
            val axis = b.center.subtract(a.center)
            val t = point.subtract(a.center).dot(axis) / axis.lengthSqr()
            if (t !in .0..1.0 || point.subtract(a.center).dot(a.tangent) < .0 ||
                point.subtract(b.center).dot(b.tangent) > .0) return false
            val r = point.subtract(a.center.lerp(b.center, t))
            fun wall(f: Frame) = f.wall(kotlin.math.atan2(r.dot(f.up), r.dot(f.lateral)))
            return r.length() + radius <= wall(a) * (1.0 - t) + wall(b) * t
        }

        /** A free flight crossing the lip plane outside the rim is not a return to this slide. */
        fun crossed(before: Vec3, after: Vec3, center: Vec3, outward: Vec3, radius: Double): Boolean {
            val a = before.subtract(center).dot(outward)
            val b = after.subtract(center).dot(outward)
            if (!(a < .0 && b >= .0 && radius > .0)) return false
            return before.lerp(after, -a / (b - a)).distanceToSqr(center) <= radius * radius
        }

        /** SPR 0.7.5 builds the limbs above the feet along the swim tilt, with arm centres at ±.36.
         * The vanilla prone box alone is only .6 high, and doesn't contain the assembled body. */
        fun body(bounds: AABB, feet: Vec3, yawDegrees: Float, swim: Float, pitchInWater: Float): AABB {
            val yaw = Math.toRadians(yawDegrees.toDouble())
            val tilt = Math.toRadians(swim * (90.0 + pitchInWater))
            val forward = 2.0 * kotlin.math.sin(tilt)
            val head = feet.add(-kotlin.math.sin(yaw) * forward, 2.0 * kotlin.math.cos(tilt), kotlin.math.cos(yaw) * forward)
            return bounds.minmax(AABB(feet, head).inflate(.5, .05, .5))
        }

        /** The mouth is in carrier space, the player's box in world space. Include scale and tilt. */
        inline fun cleared(body: AABB, center: Vec3, outward: Vec3, toLocal: (Vec3) -> Vec3): Boolean {
            for (i in 0..7) {
                val corner = Vec3(if (i and 1 == 0) body.minX else body.maxX,
                    if (i and 2 == 0) body.minY else body.maxY, if (i and 4 == 0) body.minZ else body.maxZ)
                if (!(toLocal(corner).subtract(center).dot(outward) > .001)) return false
            }
            return true
        }

        /** The end packet and normal flight use blocks/s; only the launch callback uses blocks/tick. */
        inline fun handoff(velocity: Vec3, launch: (Vec3) -> Boolean): Vec3? =
            if (launch(velocity.scale(.05))) null else velocity
    }
}
