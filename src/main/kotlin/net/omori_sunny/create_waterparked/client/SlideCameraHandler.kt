package net.omori_sunny.create_waterparked.client

import net.minecraft.client.Camera
import net.minecraft.client.Minecraft
import net.minecraft.world.phys.Vec3
import org.joml.Quaternionf
import net.neoforged.api.distmarker.Dist
import net.omori_sunny.create_waterparked.client.portal.PortalRenderer
import net.omori_sunny.create_waterparked.client.portal.PortalPerspective
import net.omori_sunny.create_waterparked.client.portal.BodyPortalClient
import net.omori_sunny.create_waterparked.client.portal.RagdollPortalEye
import net.omori_sunny.create_waterparked.client.portal.PortalCameraWalls
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform
import net.neoforged.api.distmarker.OnlyIn
import net.neoforged.neoforge.client.event.ViewportEvent

// Per-frame camera override; Sable applies yaw+180 / -pitch to the camera.
@OnlyIn(Dist.CLIENT)
object SlideCameraHandler {

    private var eye: Vec3? = null
    private val boom = SlideCameraBoom()
    internal var cameraPass: PortalTransform? = null
        private set

    @JvmStatic
    fun rideEye(camera: Camera): Vec3? {
        val mc = Minecraft.getInstance()
        if (PortalPerspective.nested() || camera !== mc.gameRenderer.mainCamera) return null
        if (camera.entity !== mc.player) return SlideReplay.view(camera)?.eye
        eye?.let { return it }
        if (!camera.isDetached) {
            val drop = SpringboardPoses.eyeDrop(mc.player ?: return null, camera.partialTickTime)
            if (drop > 0f) return camera.position.add(.0, -drop.toDouble(), .0)
        }
        BoatRideClient.eye(camera.position)?.let { return it }
        // Sable's unlocked seat camera orbits the ragdoll at a configurable
        // distance. Retain its own pivot and route the boom through the gate.
        val seat = mc.player?.vehicle ?: return null
        if (!camera.isDetached || !BodyPortalClient.following(seat)) return null
        return camera.position
    }

    /** The rider and a detached camera may be on opposite sides. Keep the
     * zoom distance, camera roll and mirror selection through the same aperture. */
    @JvmStatic
    fun finalEye(camera: Camera, pivot: Vec3?): Vec3? {
        val mc = Minecraft.getInstance()
        if (PortalPerspective.nested() || camera !== mc.gameRenderer.mainCamera) return null
        cameraPass = null
        val end = camera.position
        val tx = if (pivot == null) {
            boom.clear()
            RagdollPortalEye.transform(camera) ?: return null
        } else {
            val crossing = PortalRenderer.between(pivot, end)
            val fraction = crossing?.crossing(pivot, end)
            val gate = if (fraction != null) pivot.lerp(end, fraction) else end
            val before = PortalCameraWalls.clip(pivot, gate)
            val requested = pivot.distanceTo(end)
            val distanceToGate = requested * (fraction ?: 1.0)
            val clear = if (crossing != null && fraction != null && before === gate) {
                val exit = crossing.point(gate)
                distanceToGate + exit.distanceTo(PortalCameraWalls.clip(exit, crossing.point(end)))
            } else if (before === gate) requested else pivot.distanceTo(before)
            val safe = boom.distance(requested, clear, mc.level?.gameTime ?: 0L,
                mc.timer.getGameTimeDeltaPartialTick(false))
            // Ease only the scalar boom length. Choose the side afterwards;
            // interpolating mapped endpoints would fly through both worlds.
            val current = if (safe < requested) pivot.lerp(end, safe / requested) else end
            if (crossing == null || fraction == null || before !== gate || safe < distanceToGate)
                return current.takeUnless { it === end }
            cameraPass = crossing
            return rotateEye(camera, crossing, current)
        }
        return rotateEye(camera, tx, end)
    }

    private fun rotateEye(camera: Camera, tx: PortalTransform, end: Vec3): Vec3 {
        val rotation = Quaternionf(tx.rotation())
        camera.rotation().premul(rotation)
        camera.lookVector.rotate(rotation)
        camera.upVector.rotate(rotation)
        camera.leftVector.rotate(rotation)
        return tx.point(end)
    }

    @JvmStatic
    fun onComputeCameraAngles(event: ViewportEvent.ComputeCameraAngles) {
        if (PortalPerspective.nested() || event.camera !== Minecraft.getInstance().gameRenderer.mainCamera) return
        eye = null
        SlideReplay.select(event.camera)?.let { frame ->
            event.yaw = frame.yaw
            event.pitch = frame.pitch
            event.roll = frame.roll
            return
        }
        // A spectator or a detached replay camera owns its orientation,
        // even if the local player is still travelling on a carrier.
        if (SlideClientSession.isReplayView() || event.camera.entity !== Minecraft.getInstance().player) return
        ClientSpringboardCharge.camera(event)
        // riding a sliding boat: keep the free look, but roll with the hull
        val boatRoll = BoatRideClient.cameraRoll()
        if (boatRoll != null) {
            event.roll = -boatRoll
            return
        }
        val state = SlideClientSession.cameraState(event.partialTick.toFloat()) ?: return
        eye = state.pos
        event.yaw = state.yaw
        event.pitch = state.pitch
        event.roll = state.roll
    }

    @JvmStatic
    fun onComputeFov(event: ViewportEvent.ComputeFov) {
        if (PortalPerspective.nested()) return
        if (event.usedConfiguredFov() && event.camera === Minecraft.getInstance().gameRenderer.mainCamera) {
            SlideReplay.view(event.camera)?.let { frame ->
                if (frame.fov > 0) event.fov = frame.fov.toDouble()
                return
            }
            if (event.camera.entity !== Minecraft.getInstance().player) return
            if (SlideClientSession.isSliding()) SlideReplay.rememberFov(event)
        }
        event.fov = event.fov * SlideClientSession.fovBoost(event.partialTick.toFloat())
    }
}

/** Retract immediately on contact; release gently as the wall falls away.
 * Free scroll zoom is unchanged when no wall has constrained the boom. */
internal class SlideCameraBoom {
    private val clock = SlideFrameClock()
    private var length = Double.NaN

    fun clear() { length = Double.NaN }

    fun distance(requested: Double, available: Double, tick: Long, partialTick: Float): Double {
        val dt = clock.step(tick, partialTick)
        val limit = minOf(requested, available)
        val next = if (length < limit) length + (limit - length) * SlideFrameClock.blend(.7, dt) else limit
        if (requested - next < 1e-4) {
            clear()
            return limit
        }
        length = next
        return next
    }
}
