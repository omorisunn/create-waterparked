package net.omori_sunny.create_waterparked.content.attachment.portal

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.physics.MainSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.SlideSpaceAccess
import org.joml.Matrix3d
import org.joml.Quaterniond
import kotlin.math.abs
import kotlin.math.atan2

/** A slice through the tube in slide space. The positive normal is the
 * primary curve's direction, independent of which side the viewer is on. */
internal class PortalFrame(
    val center: Vec3, val lateral: Vec3, val up: Vec3, val normal: Vec3,
    val radius: Double, val profile: FloatArray? = null, val sectors: WaterslideSectorConfig? = null
) {
    // Optional local mesh data filled only for the two client-side views.
    internal var wall: PortalSection.Wall? = null

    fun depth(p: Vec3) = normal.x*(p.x-center.x) + normal.y*(p.y-center.y) + normal.z*(p.z-center.z)

    fun reach(x: Double, y: Double): Double {
        val shape = profile ?: return radius
        return radius * SlideProfile.multiplierAt(shape,Math.toDegrees(atan2(y,x)).toFloat())
    }

    fun offset(x: Double, y: Double, z: Double = .0) = Vec3(
        lateral.x*x + up.x*y + normal.x*z,
        lateral.y*x + up.y*y + normal.y*z,
        lateral.z*x + up.z*y + normal.z*z
    )

    fun map(point: (Vec3) -> Vec3, axis: (Vec3) -> Vec3): PortalFrame {
        val n = axis(normal).normalize()
        val l = axis(up).cross(n).normalize()
        // Sable normalises directions even when the plot is scaled.
        val p = point(center)
        val scale = p.distanceTo(point(center.add(lateral)))
        return PortalFrame(p,l,n.cross(l).normalize(),n,radius*scale,profile,sectors).also { it.wall = wall }
    }
}

/** The sign always refers to the entrance's CurveA -> CurveB, independent
 * of the relative rotation of the two slides and of the discovery order. */
internal enum class PortalAccess(val direction: Int, val exitOnly: Boolean = false) {
    BOTH(0), FORWARD(1), BACKWARD(-1), EXIT_FORWARD(1,true), EXIT_BACKWARD(-1,true);

    fun inverse() = when (this) {
        BOTH -> BOTH
        FORWARD -> EXIT_FORWARD
        BACKWARD -> EXIT_BACKWARD
        EXIT_FORWARD -> FORWARD
        EXIT_BACKWARD -> BACKWARD
    }

    companion object {
        // Never turn a torn or conflicting pair into a bidirectional portal.
        fun of(here: Int, there: Int): PortalAccess? = when {
            here == 0 && there == 0 -> BOTH
            here == 1 && there == 0 -> FORWARD
            here == -1 && there == 0 -> BACKWARD
            here == 0 && there == 1 -> EXIT_FORWARD
            here == 0 && there == -1 -> EXIT_BACKWARD
            else -> null
        }
    }
}

/** One rigid transform is shared by transport, the camera and the aperture.
 * Flipping also reverses the lateral axis so a turning tube never mirrors the world. */
internal class PortalTransform(val from: PortalFrame, val to: PortalFrame, val flipped: Boolean = false,
                               val access: PortalAccess = PortalAccess.BOTH) {
    val sign = if (flipped) -1.0 else 1.0
    val isOneWay get() = access != PortalAccess.BOTH
    val exitOnly get() = access.exitOnly

    fun canEnterFrom(depth: Double) = !isOneWay || !exitOnly && depth * access.direction <= .0
    fun canEnterAlong(direction: Double) = !isOneWay || !exitOnly && direction * access.direction > .0

    fun vector(v: Vec3) = to.offset(sign*v.dot(from.lateral),v.dot(from.up),sign*v.dot(from.normal))
    fun point(p: Vec3) = to.center.add(vector(p.subtract(from.center)))
    fun inverse() = PortalTransform(to,from,flipped,access.inverse())
    fun map(point: (Vec3) -> Vec3, axis: (Vec3) -> Vec3) =
        PortalTransform(from.map(point,axis),to.map(point,axis),flipped,access)
    fun world(access: SlideSpaceAccess) =
        if (access is MainSlideSpaceAccess) this else map(access::toWorld,access::toWorldNormal)

    fun rotation(): Quaterniond {
        val x = vector(Vec3(1.0,.0,.0))
        val y = vector(Vec3(.0,1.0,.0))
        val z = vector(Vec3(.0,.0,1.0))
        return Quaterniond().setFromNormalized(Matrix3d(x.x,x.y,x.z,y.x,y.y,y.z,z.x,z.y,z.z)).normalize()
    }

    // Clip to both shaped openings without stretching positions or velocities.
    fun reach(x: Double, y: Double) = minOf(from.reach(x,y),to.reach(x*sign,y))

    fun contains(p: Vec3, margin: Double = .0): Boolean {
        val d = p.subtract(from.center)
        val x = d.dot(from.lateral)
        val y = d.dot(from.up)
        val r = reach(x,y) - margin
        return r > .0 && x*x+y*y <= r*r+1e-9
    }

    /** A change of frame cannot squeeze a rider through a narrower profile.
     * Keep harmless contact slop from the source, but reject new penetration
     * beyond the two-centimetre allowance at a contracting wall. */
    fun clearsExit(p: Vec3, margin: Double): Boolean {
        if (from.profile == null && to.profile == null && to.radius >= from.radius) return true
        val d = p.subtract(from.center)
        val x = d.dot(from.lateral)
        val y = d.dot(from.up)
        val after = to.reach(x*sign,y)
        if (after >= from.reach(x,y)-1e-6) return true
        val allowed = after-margin+.02
        return allowed > .0 && x*x+y*y <= allowed*allowed
    }

    fun crossing(a: Vec3, b: Vec3, margin: Double = .0): Double? {
        val start = from.depth(a)
        if (!canEnterFrom(start)) return null
        return crossingGeometry(a,b,margin,start)
    }

    /** A trailing limb or camera can still be on the other side of the
     * plane after an authorized transfer. This test grants no new travel. */
    fun crossingGeometry(a: Vec3, b: Vec3, margin: Double = .0) = crossingGeometry(a,b,margin,from.depth(a))

    // The start is exclusive, so landing on the exit never triggers a return.
    private fun crossingGeometry(a: Vec3, b: Vec3, margin: Double, start: Double): Double? {
        val epsilon = 1e-8
        if (abs(start) <= epsilon) return null
        val end = from.depth(b)
        // Use the same tolerance on the inclusive end and exclusive start.
        // Otherwise a step ending a few ulps short of the plane is discarded
        // twice and a straight, constant-speed ride can skip the portal.
        val k = when {
            abs(end) <= epsilon -> 1.0
            start*end > .0 -> return null
            else -> start/(start-end)
        }
        return if (k in .0..1.0 && contains(a.lerp(b,k),margin)) k else null
    }
}
