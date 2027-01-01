package net.omori_sunny.create_waterparked.client.portal

import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.culling.Frustum
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.EntitySlideClientSessions
import net.omori_sunny.create_waterparked.client.EntitySlideClientSessions.Pose
import net.omori_sunny.create_waterparked.client.SlideCameraHandler
import kotlin.math.abs

/** Entity packets arrive at tick boundaries. Both render passes need the
 * same interpolated pose even on the frame between crossing and that packet. */
object PortalActors {
    @JvmStatic
    fun pose(entity: Entity, pt: Float): Pose? {
        val actual = EntitySlideClientSessions.poseFor(entity,pt) ?: return null
        val tx = PortalRenderer.captureView ?: SlideCameraHandler.cameraPass?.takeUnless { PortalPerspective.nested() } ?: return actual
        if (!EntitySlideClientSessions.hasPortals(entity)) return actual
        val p = actual.position
        // While straddling, draw the corresponding half on each side. The
        // world depth test and the exit clip plane meet at the aperture.
        if (abs(tx.from.depth(p)) > maxOf(entity.bbWidth,entity.bbHeight).toDouble()+.5 ||
            p.distanceToSqr(tx.from.center) >= p.distanceToSqr(tx.to.center) || !tx.contains(p)) return actual
        return Pose(tx.point(p),tx.vector(actual.tangent),tx.vector(actual.up))
    }

    @JvmStatic
    fun visible(entity: Entity, frustum: Frustum, original: Boolean): Boolean {
        if (original && !PortalRenderer.rendering) return true
        val actor = when {
            EntitySlideClientSessions.hasPortals(entity) -> entity
            else -> entity.vehicle?.takeIf(EntitySlideClientSessions::hasPortals) ?: return original
        }
        val mc = Minecraft.getInstance()
        if (entity.level() !== mc.level) return original
        // Veil calls its secondary camera detached. Do not draw the player's
        // own face in front of a first-person eye at the portal.
        if (entity === mc.player && mc.options.cameraType.isFirstPerson) return false
        if (original) return true
        val rendered = pose(actor,mc.timer.getGameTimeDeltaPartialTick(false)) ?: return false
        val size = maxOf(actor.bbWidth,actor.bbHeight).toDouble()+2.0
        return frustum.isVisible(AABB.ofSize(rendered.position,size,size,size))
    }

    /** Match LevelRenderer.renderEntity. xOld and xo can differ on a teleport. */
    @JvmStatic
    fun anchor(entity: Entity, pt: Float): Vec3 = Vec3(
        Mth.lerp(pt.toDouble(),entity.xOld,entity.x),
        Mth.lerp(pt.toDouble(),entity.yOld,entity.y),
        Mth.lerp(pt.toDouble(),entity.zOld,entity.z)
    )
}
