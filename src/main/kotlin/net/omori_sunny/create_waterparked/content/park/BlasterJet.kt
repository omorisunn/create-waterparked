package net.omori_sunny.create_waterparked.content.park

import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.HumanoidArm
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.registry.ModParticles
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Vanilla count-zero particles deliver one signed displacement vector, with no random spread.
 * Only the visual origin is offset. The server has already resolved the ray and its interaction. */
internal object BlasterJet {
    fun muzzle(eye: Vec3, aim: Vec3, yaw: Float, rightHand: Boolean, distance: Double): Vec3 {
        // Use the yaw even for a vertical shot. The right vector stays defined at both poles.
        val angle = Math.toRadians(yaw.toDouble())
        val right = Vec3(-cos(angle), .0, -sin(angle))
        val scale = min(1.0, distance * .75)
        return eye.add(aim.scale(.48 * scale))
            .add(right.scale((if (rightHand) .21 else -.21) * scale))
            .add(aim.cross(right).scale(.20 * scale))
    }

    fun send(level: ServerLevel, player: Player, eye: Vec3, aim: Vec3, end: Vec3, contact: Boolean) {
        val length = eye.distanceTo(end)
        if (length !in .05..10.001) return
        val right = (player.mainArm == HumanoidArm.RIGHT) == (player.usedItemHand == InteractionHand.MAIN_HAND)
        val start = muzzle(eye, aim, player.yRot, right, length)
        val effect = if (contact) ModParticles.BLASTER_HIT else ModParticles.BLASTER_JET
        level.sendParticles(effect, start.x, start.y, start.z, 0,
            end.x - start.x, end.y - start.y, end.z - start.z, 1.0)
    }
}
