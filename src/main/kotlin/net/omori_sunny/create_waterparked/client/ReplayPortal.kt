package net.omori_sunny.create_waterparked.client

import net.minecraft.util.Mth
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform
import net.omori_sunny.create_waterparked.network.SlideReplayFrame
import org.joml.Quaterniond
import org.joml.Vector3d
import kotlin.math.abs

/** Sample a crossing in the entrance's coordinates, then change frames at the actual plane.
 * The replay clock often falls between two recorded eyes, especially in slow motion.
 * An unrelated jump or edit must still be treated as a discontinuity. */
internal object ReplayPortal {
    fun sample(
        a: SlideReplayFrame, b: SlideReplayFrame, span: Int, age: Int,
        links: List<PortalTransform>
    ): SlideReplayFrame? {
        if (span !in 2..150 || age !in 1 until span || !a.active || !b.active ||
            a.rider != b.rider || b.ms <= a.ms || abs((b.ms - a.ms).toLong() - span) > 50) return null
        val reach = .45 + span * .085
        var least = reach * reach
        var match: PortalTransform? = null
        var cut = .0
        for (link in links) {
            if (link.exitOnly || abs(link.from.depth(a.eye)) > reach || abs(link.to.depth(b.eye)) > reach) continue
            val entering = link.inverse().point(b.eye)
            val distance = entering.distanceToSqr(a.eye)
            if (distance >= least) continue
            val at = link.crossing(a.eye, entering) ?: continue
            cut = at
            least = distance
            match = link
        }
        val link = match ?: return null
        val u = age.toDouble() / span
        val crossing = u >= cut
        val rotation = link.rotation()
        val end = rotation.conjugate(Quaterniond()).mul(orientation(b))
        val camera = orientation(a).slerp(end, u)
        if (crossing) camera.premul(rotation)
        val angles = camera.normalize().getEulerAnglesYXZ(Vector3d())
        val eye = a.eye.lerp(link.inverse().point(b.eye), u)
        val fov = if (a.fov > 0 && b.fov > 0) Mth.lerp(u.toFloat(), a.fov, b.fov) else a.fov
        return a.copy(
            ms = a.ms + age,
            carrier = a.carrier?.between(b.carrier, u),
            eye = if (crossing) link.point(eye) else eye,
            yaw = Mth.wrapDegrees(180.0 - Math.toDegrees(angles.y)).toFloat(),
            pitch = (-Math.toDegrees(angles.x)).toFloat(),
            roll = Mth.wrapDegrees(-Math.toDegrees(angles.z)).toFloat(),
            fov = fov
        )
    }

    private fun orientation(eye: SlideReplayFrame) = Quaterniond().rotationYXZ(
        Math.toRadians(180.0 - eye.yaw), Math.toRadians(-eye.pitch.toDouble()), Math.toRadians(-eye.roll.toDouble())
    )
}
