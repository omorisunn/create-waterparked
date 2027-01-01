package net.omori_sunny.create_waterparked.client.portal

import net.minecraft.client.renderer.culling.Frustum
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector4f
import kotlin.math.abs

internal object PortalProjection {
    /** A swept crossing includes its end point. When the camera lands exactly
     * on the plane, the last physical eye distinguishes arrival from approach.
     * Looking backwards must not change which side of the plane we occupy. */
    fun stableEye(mapping: PortalTransform, eye: Vec3, previous: Vec3?): Vec3? {
        // Test this pass's eye, never the player or look vector. At a
        // one-way exit even the arrival frame must show only the local world.
        if (mapping.exitOnly) return null
        val source = mapping.from
        val depth = source.depth(eye)
        if (abs(depth) >= .002) return eye.takeIf { mapping.canEnterFrom(depth) }
        var side = depth
        if (abs(side) <= 1e-7) {
            val last = previous ?: return null
            val local = last.distanceToSqr(eye)
            val across = last.distanceToSqr(mapping.point(eye))
            if (minOf(local,across) > 16.0) return null
            side = if (across < local) -mapping.to.depth(last)*mapping.sign else source.depth(last)
            if (abs(side) <= 1e-7) return null
        }
        if (!mapping.canEnterFrom(side)) return null
        return eye.add(source.normal.scale(Math.copySign(.002,side)-depth))
    }

    fun exitNormal(mapping: PortalTransform, eye: Vec3) =
        mapping.to.normal.scale(if (mapping.from.depth(eye) < .0) mapping.sign else -mapping.sign)

    /** The virtual eye has the same offset relative to the far opening.
     * Replace only the clip-depth row. Geometry between that eye and the exit
     * must not obscure the world beyond the exit. The XY projection (including
     * the player's actual FOV, roll and bob) stays pixel aligned. */
    fun clipped(projection: Matrix4f, view: Matrix4f, mapping: PortalTransform, eye: Vec3,
                antialiasHeight: Int = 0): Matrix4f? {
        val depth = mapping.from.depth(eye)
        val exit = exitNormal(mapping,eye)
        val plane = Vector4f(exit.x.toFloat(),exit.y.toFloat(),exit.z.toFloat(),0f)
        view.transform(plane)
        // A shader pack may jitter or filter across the cut. At a grazing
        // angle the footprint does not vanish as the eye reaches the gate:
        // d = r*cot(angle), so |dd/dAngle| = (d*d + r*r)/r. Let the exit
        // wall cover that footprint without moving the actual aperture.
        val distance = maxOf(.002f,abs(depth).toFloat())
        val guard = if (antialiasHeight > 0) {
            val focal = .5f*antialiasHeight*abs(projection.m11())
            val radius = mapping.to.radius.toFloat()
            val footprint = 1.5f*(distance*distance + radius*radius)/maxOf(1f,focal*radius)
            minOf(1f/16f,distance*.85f,footprint)
        } else 0f
        plane.w = guard - distance
        // Vanilla folds view bob and hurt roll into the projection itself.
        // Choose the farthest corner in clip space, after those transforms.
        val clip = Matrix4f(projection).invert().transformTranspose(Vector4f(plane))
        val span = abs(clip.x)+abs(clip.y)
        val far = clip.w+clip.z+span
        if (!far.isFinite() || far <= 1e-6f) return null
        // At the crossing the whole frustum can already be past the opening.
        // Keep the native depth distribution in that case, including for Iris.
        if (clip.w-abs(clip.z) >= span) return Matrix4f(projection)
        plane.mul(2f/far)
        return Matrix4f(projection)
            .m02(plane.x-projection.m03()).m12(plane.y-projection.m13())
            .m22(plane.z-projection.m23()).m32(plane.w-projection.m33())
    }

    fun frustum(view: Matrix4f, clipped: Matrix4f, eye: Vec3) =
        Frustum(view, clipped).also { it.prepare(eye.x, eye.y, eye.z) }

    fun view(original: Matrix4f, rotation: Quaternionf) =
        Matrix4f(original).rotate(rotation.conjugate(Quaternionf()))
}
