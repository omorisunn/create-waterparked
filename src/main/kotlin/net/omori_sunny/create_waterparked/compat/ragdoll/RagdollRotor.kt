package net.omori_sunny.create_waterparked.compat.ragdoll

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentGeometry
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelContext
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.BladeFaces
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.BladeMount
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.BladePart
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.BladePhase
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.CrossBladeMesh
import org.joml.Vector3d
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Keep moving triangles in rotor coordinates and stationary triangles in slide coordinates.
 * The renderer and the solver get the same pivot, bevels, tip cuts and gaps from BladeMount. */
internal class RagdollRotor(val pose: PartPose, bearing: Double,
                            private val strike: (Vec3,Float) -> Unit = { _,_ -> }, build: (BladeFaces) -> Unit) {
    companion object {
        private val alongX = cos(CrossBladeMesh.FIRST_ARM)
        private val alongY = sin(CrossBladeMesh.FIRST_ARM)
        private fun u(p: Vec3) = abs(p.x * alongX + p.y * alongY)
        private fun v(p: Vec3) = abs(p.y * alongX - p.x * alongY)

        fun from(ctx: SlideAttachmentModelContext, angle: Float, strike: (Vec3,Float) -> Unit): RagdollRotor {
            val mount = BladeMount(ctx,angle)
            val (x,y,z) = SlideAttachmentGeometry.basis(ctx)
            val p = mount.pivot
            val center = ctx.position.add(x.scale(p.x)).add(y.scale(p.y)).add(z.scale(p.z))
            return RagdollRotor(PartPose(center,x,y,z),mount.support,strike) { mount.mesh(it) }
        }
    }

    val blades: WallStrip
    val hub: WallStrip
    val support: WallStrip
    val reach: Double
    private val halfDepth: Double
    private val band: Double
    private var radians = .0
    var omega = .0
        private set
    private var rpm = 0f

    // Bindings belong to one rider. A pinched limb limits the stroke of this
    // spindle for the current substep, without changing the actual shaft phase.
    var stroke = 1.0
        private set

    fun limitStroke(fraction: Double) {
        stroke = minOf(stroke,fraction)
    }

    init {
        val center = pose.p
        val cosBearing = cos(bearing)
        val sinBearing = sin(bearing)
        fun fixed(v: Vec3) = center.add(pose.vector(Vec3(
            v.x*cosBearing-v.y*sinBearing,v.x*sinBearing+v.y*cosBearing,v.z)))
        val groups = Array(BladePart.entries.size) { arrayListOf<WallTriangle>() }
        var depth = .0
        var width = .0
        var radiusSq = .0
        build { part,a,b,c,d ->
            val out = groups[part.ordinal]
            fun triangle(i: Vec3, j: Vec3, k: Vec3) {
                val cross = j.subtract(i).cross(k.subtract(i))
                val area = cross.length()
                if (area > 1e-12) out.add(WallTriangle(i,j,k,cross.scale(1.0/area)))
            }
            if (part == BladePart.SUPPORT) {
                val u = fixed(a)
                val v = fixed(c)
                triangle(u,fixed(b),v)
                triangle(u,v,fixed(d))
            } else {
                // Enclose each quad (including the hub) in one of the two
                // perpendicular strips. A whole quad must fit in the same strip.
                val along = maxOf(u(a),u(b),u(c),u(d))
                val across = maxOf(v(a),v(b),v(c),v(d))
                width = maxOf(width,minOf(along,across))
                for (v in arrayOf(a,b,c,d)) {
                    radiusSq = maxOf(radiusSq,v.x*v.x+v.y*v.y)
                    depth = maxOf(depth,abs(v.z))
                }
                triangle(a,b,c)
                triangle(a,c,d)
            }
        }
        blades = WallStrip(groups[BladePart.BLADE.ordinal].toTypedArray())
        hub = WallStrip(groups[BladePart.HUB.ordinal].toTypedArray())
        support = WallStrip(groups[BladePart.SUPPORT.ordinal].toTypedArray())
        reach = sqrt(radiusSq)
        halfDepth = depth
        band = width
    }

    fun update(phase: BladePhase, tick: Long, partial: Double) {
        stroke = 1.0
        radians = Math.toRadians(phase.at(tick,partial))
        omega = Math.toRadians(phase.step) * 20.0
        rpm = phase.rpm
    }

    fun contact(hull: RagdollHull, row: RagdollImpulse.Row) {
        strike(hull.impact(row),rpm)
    }

    /** Conservative cylinder test, before changing frames or enumerating triangles. */
    fun near(mid: Vec3, radius: Double): Boolean {
        val dx = mid.x - pose.p.x
        val dy = mid.y - pose.p.y
        val dz = mid.z - pose.p.z
        val z = dx*pose.z.x + dy*pose.z.y + dz*pose.z.z
        val r = reach + radius
        return abs(z) <= halfDepth + radius && dx*dx + dy*dy + dz*dz - z*z <= r*r
    }

    /** Lower bound on distance to the moving mesh, in instantaneous rotor coordinates. */
    fun separation(p: Vector3d): Double {
        val u = abs(p.x * alongX + p.y * alongY)
        val v = abs(p.y * alongX - p.x * alongY)
        return maxOf(abs(p.z) - halfDepth, minOf(u,v) - band)
    }

    /** The body axes move into the instantaneous local frame. Its inertia, contact
     * points and lever arms remain in the body's own coordinates. */
    fun toLocal(part: SweepPose, time: Double) {
        val angle = radians + omega*time
        val c = cos(angle)
        val s = sin(angle)
        fun inverse(v: Vector3d) {
            val x = pose.x.dot(v)
            val y = pose.y.dot(v)
            v.set(x*c+y*s,y*c-x*s,pose.z.dot(v))
        }
        inverse(part.p.sub(pose.p.x,pose.p.y,pose.p.z))
        inverse(part.x)
        inverse(part.y)
        inverse(part.z)
    }
}
