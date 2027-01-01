package net.omori_sunny.create_waterparked.client

import net.minecraft.client.Minecraft
import net.minecraft.client.model.HumanoidModel
import net.minecraft.client.model.geom.ModelPart
import net.minecraft.core.BlockPos
import net.minecraft.util.Mth
import net.minecraft.world.level.Level
import net.omori_sunny.create_waterparked.content.parkwork.DivingPlatform
import net.minecraft.world.entity.player.Player
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.omori_sunny.create_waterparked.content.parkwork.DivingPlatform.Action
import net.omori_sunny.create_waterparked.network.SpringboardPosePayload
import java.util.WeakHashMap
import kotlin.math.cos
import kotlin.math.sin

/** Local preparation is predicted. The impulse and the takeoff pose both
 * require a real release on the server, including on shared hydraulic decks. */
internal object SpringboardPoses {
    private val motions = WeakHashMap<Player, SpringboardMotion>()

    fun clear() = motions.clear()

    fun local(player: Player, id: Int, action: Action) {
        val now = player.tickCount
        if (action == Action.ENTER) {
            motions[player] = SpringboardMotion(id, now)
            return
        }
        val motion = motions[player]?.takeIf { it.id == id } ?: return
        when (action) {
            Action.CHARGE -> {
                motion.charge = now
                motion.tip = DivingPlatform.brassTip(player)
            }
            Action.CANCEL -> motion.finish(now, false)
            Action.RELEASE -> motion.waiting = now
            else -> Unit
        }
    }

    fun receive(packet: SpringboardPosePayload) {
        val player = Minecraft.getInstance().level?.getEntity(packet.rider) as? Player ?: return
        val now = player.tickCount
        val current = motions[player]?.takeIf { it.id == packet.session }
        if (player.isLocalPlayer && current == null) return
        when (packet.action) {
            Action.ENTER -> motions[player] = SpringboardMotion(packet.session, now)
            Action.CHARGE -> {
                val motion = current ?: SpringboardMotion(packet.session, now - packet.held)
                motion.charge = now - packet.held
                motion.tip = DivingPlatform.brassTip(player)
                motions[player] = motion
            }
            Action.RELEASE -> {
                val motion = current ?: SpringboardMotion(packet.session, now - packet.held)
                if (!player.isLocalPlayer) motion.charge = now - packet.held
                motion.finish(now, true, packet.held)
                motions[player] = motion
            }
            Action.CANCEL -> current?.finish(now, false)
        }
    }

    fun tick(event: ClientTickEvent.Post) {
        if (motions.isEmpty()) return
        motions.entries.removeIf { (player, motion) ->
            player.isRemoved || !player.isAlive || player.isPassenger || player.isSwimming ||
                player.isFallFlying || motion.expired(player.tickCount)
        }
    }

    fun pressure(level: Level, tip: BlockPos, partial: Float): Float {
        var load = 0f
        for ((rider, motion) in motions) {
            if (motion.tip == tip && rider.level() === level) load = maxOf(load, motion.load(rider.tickCount,partial))
        }
        return load
    }

    fun eyeDrop(player: Player, partial: Float): Float =
        motions[player]?.sample(player.tickCount, partial)?.eyeDrop ?: 0f

    /** Render only. Never rotate the camera, hitbox or a passenger. */
    @JvmStatic
    fun forwardTurn(player: Player, partial: Float): Float {
        val motion = motions[player] ?: return 0f
        if (player.isPassenger || player.isSwimming || player.isFallFlying || !player.isAlive) return 0f
        return motion.forwardTurn(player.tickCount,partial)
    }

    @JvmStatic
    fun apply(player: Player, model: HumanoidModel<*>, partial: Float): Boolean {
        val pose = motions[player]?.sample(player.tickCount, partial) ?: return false
        val w = pose.weight
        if (w <= 0f) return false
        val y = pose.shoulderY
        val z = pose.shoulderZ
        model.body.y = Mth.lerp(w, model.body.y, y)
        model.body.z = Mth.lerp(w, model.body.z, z)
        model.body.xRot = Mth.lerp(w, model.body.xRot, pose.lean)
        model.head.y = Mth.lerp(w, model.head.y, y)
        model.head.z = Mth.lerp(w, model.head.z, z)
        model.head.xRot += w * pose.lean * .18f
        model.hat.copyFrom(model.head)
        val armY = y + 2f * cos(pose.lean)
        val armZ = z + 2f * sin(pose.lean)
        fun limb(part: ModelPart, height: Float, depth: Float, angle: Float, spread: Float) {
            part.y = Mth.lerp(w, part.y, height)
            part.z = Mth.lerp(w, part.z, depth)
            part.xRot = Mth.lerp(w, part.xRot, angle)
            part.yRot = Mth.lerp(w, part.yRot, 0f)
            part.zRot = Mth.lerp(w, part.zRot, spread)
        }
        limb(model.leftArm, armY, armZ, pose.arm, -pose.spread)
        limb(model.rightArm, armY, armZ, pose.arm, pose.spread)
        limb(model.leftLeg, pose.hipY, pose.hipZ, pose.leg, -.035f)
        limb(model.rightLeg, pose.hipY, pose.hipZ, pose.leg, .035f)
        return true
    }
}
