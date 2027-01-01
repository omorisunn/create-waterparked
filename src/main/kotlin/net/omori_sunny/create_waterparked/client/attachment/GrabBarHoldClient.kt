package net.omori_sunny.create_waterparked.client.attachment

import net.minecraft.client.Minecraft
import net.minecraft.client.model.HumanoidModel
import net.minecraft.client.model.geom.ModelPart
import net.minecraft.client.player.LocalPlayer
import net.minecraft.util.Mth
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.Vec3
import net.neoforged.api.distmarker.Dist
import net.neoforged.api.distmarker.OnlyIn
import net.neoforged.neoforge.network.PacketDistributor
import net.omori_sunny.create_waterparked.client.SlideClientSession
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.sit.SlideSitEntity
import net.omori_sunny.create_waterparked.network.GrabBarHoldPayload
import net.omori_sunny.create_waterparked.network.GrabBarInputPayload

/** Positions, grip pitch and load come from the same server solve. */
@OnlyIn(Dist.CLIENT)
object GrabBarHoldClient {
    private const val TIMEOUT_TICKS = 10L
    private const val PROGRESS_LAUNCH = -2f

    private class Hold(var latest: GrabBarHoldPayload, var received: Long) {
        var previous = latest
        var current = latest
        var seq = 0L
        var suppressed = false
        var launchTick: Long? = null

        fun advance() {
            previous = current
            current = latest
        }

        fun yaw(partial: Float) = previous.yaw + partial * GrabBarPose.turn(current.yaw - previous.yaw)
    }

    private val holds = HashMap<Int, Hold>()

    fun isHolding(entityId: Int): Boolean = holds[entityId]?.let { it.launchTick == null } ?: false

    fun apply(packet: GrabBarHoldPayload) {
        val level = Minecraft.getInstance().level ?: return
        val id = packet.entityId
        if (level.getEntity(id)?.uuid != packet.uuid) return
        val old = holds[id]?.takeIf { it.latest.uuid == packet.uuid }
        if (old != null && (old.latest.tick > packet.tick || old.latest.holdId > packet.holdId)) return
        val hold = old?.takeIf { it.latest.holdId == packet.holdId }
        if (packet.progress < 0f) {
            if (packet.progress <= PROGRESS_LAUNCH && hold != null) {
                // After launch the slide owns both position and yaw. Fade only
                // the frozen joint angles, even if a portal is crossed at once.
                if (hold.launchTick == null) {
                    hold.launchTick = level.gameTime
                    hold.current = hold.latest
                    hold.previous = hold.current
                }
            } else holds.remove(id)
            return
        }
        if (hold == null) holds[id] = Hold(packet, level.gameTime)
        else if (hold.launchTick == null) {
            hold.latest = packet
            hold.received = level.gameTime
        }
    }

    fun clear() = holds.clear()

    fun onClientTick() {
        if (holds.isEmpty()) return
        val mc = Minecraft.getInstance()
        val level = mc.level ?: return clear()
        holds.entries.removeIf { (id, hold) ->
            val launch = hold.launchTick
            level.getEntity(id)?.uuid != hold.latest.uuid ||
                if (launch != null) level.gameTime - launch >= GrabBarPose.RELEASE_TICKS
                else level.gameTime - hold.received > TIMEOUT_TICKS
        }
        val hold = mc.player?.let { holds[it.id] } ?: return
        if (hold.launchTick == null && !SlideClientSession.isReplayView()) sendInput(hold)
    }

    // The mounted vanilla path does not carry the rider's charge input.
    private fun sendInput(hold: Hold) {
        val mc = Minecraft.getInstance()
        val up = mc.options.keyUp.isDown
        val down = mc.options.keyDown.isDown
        if (mc.screen != null || !mc.isWindowActive || SlideClientSession.isSliding()) {
            if (!hold.suppressed)
                PacketDistributor.sendToServer(GrabBarInputPayload(false, false, hold.latest.holdId, ++hold.seq))
            hold.suppressed = true
            return
        }
        if (hold.suppressed && (up || down)) return
        hold.suppressed = false
        PacketDistributor.sendToServer(GrabBarInputPayload(up, down, hold.latest.holdId, ++hold.seq))
    }

    @JvmStatic
    fun onClientTickPost(event: net.neoforged.neoforge.client.event.ClientTickEvent.Post) {
        if (holds.isEmpty()) return
        for (hold in holds.values) hold.advance()
        if (SlideClientSession.isReplayView()) return
        val player = Minecraft.getInstance().player ?: return
        val hold = holds[player.id] ?: return
        if (hold.launchTick != null || SlideClientSession.isSliding() || hold.latest.uuid != player.uuid) return
        if (player.vehicle != null && player.vehicle !is SlideSitEntity) return
        // Advance once per game tick, not once per packet. The render origin
        // interpolates between the same two solves as the arms and torso.
        val from = hold.previous
        val to = hold.current
        player.setPos(to.x, to.y, to.z)
        player.xo = from.x
        player.yo = from.y
        player.zo = from.z
        player.xOld = from.x
        player.yOld = from.y
        player.zOld = from.z
        player.deltaMovement = Vec3.ZERO
        player.fallDistance = 0f
        player.yBodyRotO = from.yaw
        player.setYBodyRot(to.yaw)
    }

    private fun visible(player: Player): Hold? {
        val hold = holds[player.id] ?: return null
        if (player.uuid != hold.latest.uuid || !player.isAlive ||
            player.vehicle != null && player.vehicle !is SlideSitEntity) return null
        return hold
    }

    /** Vanilla already applied 180° - renderedYaw. Never rotate the camera. */
    @JvmStatic
    fun bodyCorrection(player: Player, renderedYaw: Float, partial: Float): Float {
        val hold = visible(player) ?: return 0f
        if (hold.launchTick != null) return 0f
        return GrabBarPose.turn(renderedYaw - hold.yaw(partial))
    }

    @JvmStatic
    fun applyPose(player: Player, model: HumanoidModel<*>, partial: Float): Boolean {
        val hold = visible(player) ?: return false
        val weight = hold.launchTick?.let { GrabBarPose.remaining((player.level().gameTime - it) + partial) } ?: 1f
        if (weight <= 0f) return false
        val from = hold.previous
        val to = hold.current
        val pose = GrabBarPose(
            Mth.lerp(partial, from.progress, to.progress),
            Mth.lerp(partial, from.armPitch, to.armPitch),
            to.seated
        )
        fun align(part: ModelPart, y: Float, z: Float, pitch: Float, yaw: Float, roll: Float) {
            part.y = Mth.lerp(weight, part.y, y)
            part.z = Mth.lerp(weight, part.z, z)
            part.xRot = Mth.lerp(weight, part.xRot, pitch)
            part.yRot = Mth.lerp(weight, part.yRot, yaw)
            part.zRot = Mth.lerp(weight, part.zRot, roll)
        }
        // Free look is independent of the direction the body launches in.
        val look = Mth.rotLerp(partial, player.yHeadRotO, player.yHeadRot)
        val headYaw = GrabBarPose.headYaw(look - hold.yaw(partial)) * Mth.DEG_TO_RAD
        align(model.head, pose.neckY, pose.neckZ, model.head.xRot.coerceIn(-.85f, pose.headLimit), headYaw, 0f)
        model.hat.copyFrom(model.head)
        align(model.body, pose.neckY, pose.neckZ, pose.lean, 0f, 0f)
        align(model.rightArm, pose.shoulderY, pose.shoulderZ, pose.arm, 0f, 0f)
        align(model.leftArm, pose.shoulderY, pose.shoulderZ, pose.arm, 0f, 0f)
        align(model.rightLeg, pose.hipY, pose.hipZ, pose.leg, 0f, pose.spread)
        align(model.leftLeg, pose.hipY, pose.hipZ, pose.leg, 0f, -pose.spread)
        return true
    }

    fun hudProgress(player: LocalPlayer, partialTick: Float): Float? {
        val hold = visible(player) ?: return null
        if (hold.launchTick != null || SlideClientSession.isSliding()) return null
        val progress = hold.latest.progress
        // A missed input update must never charge the bar on its own.
        if (progress <= 0f || hold.suppressed || !Minecraft.getInstance().options.keyUp.isDown)
            return progress
        val elapsed = (player.level().gameTime - hold.received).toFloat() + partialTick
        return (progress + elapsed.coerceIn(0f, 1f) / ModConfig.grabChargeTicks()).coerceAtMost(1f)
    }
}
