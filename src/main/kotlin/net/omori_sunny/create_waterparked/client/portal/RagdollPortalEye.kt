package net.omori_sunny.create_waterparked.client.portal

import net.minecraft.client.Camera
import net.minecraft.client.Minecraft
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform
import net.omori_sunny.create_waterparked.network.SlideBodyPortalPayload
import java.util.UUID
import kotlin.math.abs

/** SPR places its first-person eye on the rotating head after vanilla camera
 * setup. Follow the eye's crossing, independent of the torso's snapshot tick. */
internal object RagdollPortalEye {
    private val type = ResourceLocation.fromNamespaceAndPath("sable_player_ragdoll","ragdoll_seat")
    private var seat: UUID? = null
    private var previous: Vec3? = null
    private var offset: PortalTransform? = null
    private var since = 0L

    fun clear() {
        seat = null
        previous = null
        offset = null
    }

    fun transported(id: UUID, pass: SlideBodyPortalPayload) {
        if (id != seat) return
        val eye = previous ?: return
        if (offset != null) {
            // The head went first. Its raw coordinates now include the turn.
            previous = null
            offset = null
            return
        }
        // The torso went first. Keep the trailing eye on the old side until
        // it too crosses. Starting with the mapped previous eye also handles
        // a head and torso passing between the same two frames.
        val tx = PortalViews.current().firstOrNull {
            it.from.center.distanceToSqr(pass.source) < .25 && it.to.center.distanceToSqr(pass.exit) < .25
        } ?: return
        previous = tx.point(eye)
        offset = tx.inverse()
        since = Minecraft.getInstance().level?.gameTime ?: 0L
    }

    fun transform(camera: Camera): PortalTransform? {
        val mc = Minecraft.getInstance()
        if (PortalRenderer.rendering || camera !== mc.gameRenderer.mainCamera) return null
        val vehicle = mc.player?.vehicle
        if (camera.isDetached || camera.entity !== mc.player || vehicle == null ||
            BuiltInRegistries.ENTITY_TYPE.getKey(vehicle.type) != type) {
            if (seat != null) clear()
            return null
        }
        if (seat != vehicle.uuid) {
            clear()
            seat = vehicle.uuid
        }
        val now = vehicle.level().gameTime
        val pos = camera.position
        val last = previous
        previous = pos
        if (last == null || last.distanceToSqr(pos) > 16.0) {
            offset = null
            return null
        }
        val mapped = offset
        if (mapped != null) {
            // Finishing an authorised crossing is geometric. The inverse
            // stored for a trailing head can be an exit-only transform.
            if (now-since !in 0..5 || abs(mapped.from.depth(pos)) > 3.5 || mapped.crossingGeometry(last,pos) != null)
                offset = null
        } else {
            offset = PortalRenderer.between(last,pos)
            if (offset != null) since = now
        }
        return offset
    }
}
