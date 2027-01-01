package net.omori_sunny.create_waterparked.client

import net.minecraft.client.Minecraft
import net.omori_sunny.create_waterparked.client.portal.PortalActors
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.ViewportEvent
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.raft.RaftPose
import net.omori_sunny.create_waterparked.network.BoatSyncPayload
import java.lang.ref.WeakReference
import java.util.WeakHashMap

object BoatRideClient {
    private var lastVehicle = WeakReference<InflatableBoat1x2Entity>(null)
    private var prevYaw = 0f
    private var prevPitch = 0f
    private var roll = 0f
    private var seatDelta = Vec3.ZERO
    internal fun eye(position: Vec3): Vec3? = if (lastVehicle.get() == null) null else position.add(seatDelta)
    private val previous = WeakHashMap<InflatableBoat1x2Entity, RaftPose>()

    fun basis(boat: InflatableBoat1x2Entity, pt: Float, pose: EntitySlideClientSessions.Pose? = PortalActors.pose(boat, pt)): RaftPose {
        val basis = if (pose != null) RaftPose.from(pose.tangent, pose.up, previous[boat])
            else RaftPose.flat(Mth.rotLerp(pt, boat.yRotO, boat.yRot))
        previous[boat] = basis
        return basis
    }

    @JvmStatic
    fun riderDelta(boat: InflatableBoat1x2Entity, rider: Entity, pt: Float): Vec3 =
        riderDelta(boat,rider,pt,EntitySlideClientSessions.poseFor(boat,pt),rider.getPosition(pt))

    @JvmStatic
    fun renderDelta(boat: InflatableBoat1x2Entity, rider: Entity, pt: Float): Vec3 =
        riderDelta(boat,rider,pt,PortalActors.pose(boat,pt),PortalActors.anchor(rider,pt))

    private fun riderDelta(boat: InflatableBoat1x2Entity, rider: Entity, pt: Float,
                           pose: EntitySlideClientSessions.Pose?, anchor: Vec3): Vec3 {
        val center = pose?.position ?: boat.getPosition(pt).add(0.0, boat.slideCentreOffsetY(), 0.0)
        return boat.seatPosition(rider, center, basis(boat, pt, pose))
            .subtract(rider.getVehicleAttachmentPoint(boat)).subtract(anchor)
    }

    fun frame(event: ViewportEvent.ComputeCameraAngles) {
        if (net.omori_sunny.create_waterparked.client.portal.PortalPerspective.nested() ||
            event.camera !== Minecraft.getInstance().gameRenderer.mainCamera) return
        val player = Minecraft.getInstance().player
        val vehicle = player?.vehicle as? InflatableBoat1x2Entity
        if (player == null || vehicle == null || event.camera.entity !== player || SlideClientSession.isReplayView()) {
            lastVehicle.clear()
            roll = 0f
            return
        }
        val pt = event.partialTick.toFloat()
        val pose = EntitySlideClientSessions.poseFor(vehicle, pt)
        val yaw = pose?.let { EntitySlideClientSessions.yawOf(it.tangent) } ?: Mth.rotLerp(pt, vehicle.yRotO, vehicle.yRot)
        val pitch = pose?.let { EntitySlideClientSessions.pitchOf(it.tangent) } ?: 0f
        roll = pose?.let { EntitySlideClientSessions.rollOf(it.tangent, it.up) } ?: 0f
        if (lastVehicle.get() !== vehicle) {
            lastVehicle = WeakReference(vehicle)
            prevYaw = yaw
            prevPitch = pitch
        }
        val dy = Mth.wrapDegrees(yaw - prevYaw)
        val dx = Mth.clamp(player.xRot + Mth.wrapDegrees(pitch - prevPitch), -90f, 90f) - player.xRot
        prevYaw = yaw
        prevPitch = pitch
        player.yRot += dy
        player.yRotO += dy
        player.xRot += dx
        player.xRotO += dx
        event.yaw += dy
        event.pitch += if (Minecraft.getInstance().options.cameraType.isMirrored) -dx else dx
        seatDelta = riderDelta(vehicle, player, pt, pose, player.getPosition(pt))
    }

    @JvmStatic
    fun cameraRoll(): Float? = if (lastVehicle.get() == null) null else roll

    @JvmStatic
    fun sync(payload: BoatSyncPayload) {
        val boat = Minecraft.getInstance().level?.getEntity(payload.entityId) as? InflatableBoat1x2Entity ?: return
        if (EntitySlideClientSessions.poseFor(boat, 0f) != null) return
        boat.lerpTo(payload.x, payload.y, payload.z, payload.yaw, payload.pitch, 1)
    }
}
