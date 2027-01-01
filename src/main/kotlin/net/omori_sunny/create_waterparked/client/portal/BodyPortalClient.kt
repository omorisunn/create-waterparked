package net.omori_sunny.create_waterparked.client.portal

import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.JOMLConversion
import dev.ryanhcode.sable.companion.math.Pose3d
import dev.ryanhcode.sable.network.client.SubLevelSnapshotInterpolator.Snapshot
import dev.ryanhcode.sable.sublevel.ClientSubLevel
import net.minecraft.client.Minecraft
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.EntitySlideClientSessions
import net.omori_sunny.create_waterparked.client.SlideClientSession
import net.omori_sunny.create_waterparked.network.SlideBodyPortalPayload

/** Rebase previous samples, never interpolate through the void between the
 * portals. Keep Sable's sample times, extrapolation, scales and rotation points. */
internal object BodyPortalClient {
    private val pending = ArrayDeque<SlideBodyPortalPayload>()
    private var crossedSeat: java.util.UUID? = null

    // The torso can already be a few centimetres beyond the entry when
    // the authoritative crossing arrives. Do not send its trailing camera
    // through the same opening in the opposite direction during that tick.
    fun following(seat: net.minecraft.world.entity.Entity) = crossedSeat == seat.uuid

    fun receive(pass: SlideBodyPortalPayload) {
        if (Minecraft.getInstance().level == null) return
        pending.addLast(pass)
    }

    fun clear() {
        pending.clear()
        RagdollPortalEye.clear()
        crossedSeat = null
    }

    fun tick() {
        val mc = Minecraft.getInstance()
        if (crossedSeat != null && mc.player?.vehicle?.uuid != crossedSeat) crossedSeat = null
        if (pending.isEmpty()) return
        val level = mc.level ?: return clear()
        val container = SubLevelContainer.getContainer(level) ?: return clear()
        val clock = container.interpolation.tickPointer
        while (pending.isNotEmpty()) {
            val pass = pending.first()
            // Process before Sable interpolates between t-1 and t. Use its
            // playback clock rather than the local wall clock or game time.
            if (clock < pass.tick-2.25 && pending.size < 64) break
            pending.removeFirst()
            if (clock > pass.tick+4) continue
            // Recorded bodies still need rebasing. Leave the replay camera to its viewer.
            val rider = if (SlideClientSession.isReplayView()) null else mc.player
            val vehicle = if (rider?.isPassenger == true) Sable.HELPER.getVehicleSubLevel(rider) else null
            for (id in pass.bodies) {
                val sub = container.getSubLevel(id) as? ClientSubLevel ?: continue
                if (sub.isRemoved || sub.level !== level) continue
                rebase(sub,pass,clock)
                // The first-person ragdoll camera is already relative to
                // the torso. Only rotate a detached, world-space free look.
                if (sub === vehicle && rider != null && mc.options.cameraType.isFirstPerson) {
                    rider.vehicle?.let { RagdollPortalEye.transported(it.uuid,pass) }
                } else if (sub === vehicle && rider != null) {
                    crossedSeat = rider.vehicle?.uuid
                    val look = Vec3.directionFromRotation(rider.xRot,rider.yRot)
                    val v = JOMLConversion.toMojang(pass.rotation.transform(JOMLConversion.toJOML(look)))
                    val yaw = Mth.wrapDegrees(EntitySlideClientSessions.yawOf(v)-rider.yRot)
                    val pitch = EntitySlideClientSessions.pitchOf(v)-rider.xRot
                    rider.yRot += yaw
                    rider.yRotO = rider.yRot
                    rider.yHeadRot += yaw
                    rider.yHeadRotO = rider.yHeadRot
                    rider.xRot += pitch
                    rider.xRotO = rider.xRot
                }
            }
        }
    }

    private fun rebase(sub: ClientSubLevel, pass: SlideBodyPortalPayload, clock: Double) {
        val interpolation = sub.interpolator
        val buffer = interpolation.buffer
        synchronized(buffer) {
            for (i in buffer.indices) {
                val snapshot = buffer[i]
                if (snapshot.gameTick() >= pass.tick) break
                val pose = Pose3d(snapshot.pose())
                map(pose,pass)
                buffer[i] = Snapshot(snapshot.gameTick(),pose)
            }
            val current = sub.logicalPose()
            if (clock < pass.tick-1.0 || buffer.isEmpty()) {
                map(current,pass)
            } else {
                // A reliable portal marker can arrive after a UDP pose.
                // Re-evaluate that interpolation from the rebased samples.
                interpolation.getSampleAt(clock,current)
            }
            (interpolation.interpolatedPose as? Pose3d)?.set(current)
            sub.updateLastPose()
        }
    }

    internal fun map(pose: Pose3d, pass: SlideBodyPortalPayload) {
        val src = pass.source
        val dst = pass.exit
        val p = pose.position().sub(src.x,src.y,src.z)
        pass.rotation.transform(p).add(dst.x,dst.y,dst.z)
        pose.orientation().premul(pass.rotation).normalize()
    }
}
