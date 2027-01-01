package net.omori_sunny.create_waterparked.client

import net.minecraft.client.player.LocalPlayer
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.ViewportEvent
import net.omori_sunny.create_waterparked.content.parkwork.DivingPlatform
import kotlin.math.abs
import kotlin.math.ceil

/** A single short approach, not a continuing camera lock. Server play still
 * receives ordinary movement and rotation packets. No step-up or teleport. */
internal class SpringboardApproach(player: LocalPlayer, target: DivingPlatform.Target) {
    private val from = player.position()
    private val offset = target.feet.subtract(from).multiply(1.0, .0, 1.0)
    private val yaw = player.yRot
    private val pitch = player.xRot
    private val turn = Mth.wrapDegrees(target.yaw - yaw)
    private val duration = duration(offset.horizontalDistance(), turn)
    private var age = 0
    private var yawStep = 0f
    private var pitchStep = 0f

    fun advance(player: LocalPlayer): Boolean {
        if (++age > duration || !player.onGround()) return false
        val t = smooth(age.toDouble() / duration)
        val path = from.add(offset.scale(t)).subtract(player.position()).multiply(1.0, .0, 1.0)
        // A wall, another player's collision box or a shove can interrupt
        // the approach. Never accumulate a burst of missed movement.
        val step = if (path.lengthSqr() <= SPEED * SPEED) path else path.normalize().scale(SPEED)
        if (step.lengthSqr() > 1e-12) {
            val level = player.level()
            val box = player.boundingBox
            val others = level.getEntityCollisions(player, box.expandTowards(step))
            val safe = Entity.collideBoundingBox(player, step, box, level, others)
            player.setPos(player.x + safe.x, player.y, player.z + safe.z)
        }
        player.isSprinting = false
        player.deltaMovement = player.deltaMovement.multiply(.0, 1.0, .0)
        yawStep = Mth.wrapDegrees(yaw + turn * t.toFloat() - player.yRot)
        pitchStep = pitch * (1f - t.toFloat()) - player.xRot
        player.yRot += yawStep
        player.xRot += pitchStep
        player.yHeadRot = player.yRot
        player.yBodyRot = player.yRot
        return true
    }

    /** LocalPlayer returns raw tick angles. Reinsert just the missing part
     * of our step, preserving sub-tick mouse movement and mirrored views. */
    fun interpolate(event: ViewportEvent.ComputeCameraAngles, mirrored: Boolean) {
        val remaining = 1f - event.partialTick.toFloat().coerceIn(0f, 1f)
        event.yaw -= yawStep * remaining
        event.pitch -= pitchStep * remaining * (if (mirrored) -1f else 1f)
    }

    companion object {
        const val SPEED = .28
        fun duration(distance: Double, turn: Float) =
            maxOf(7, ceil(distance * 1.5 / SPEED).toInt(), ceil(abs(turn) / 15f).toInt()).coerceAtMost(20)

        fun smooth(t: Double) = t * t * (3.0 - 2.0 * t)
    }
}
