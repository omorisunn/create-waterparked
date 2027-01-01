package net.omori_sunny.create_waterparked.content.court

import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.park.canUseParkItem
import net.omori_sunny.create_waterparked.content.park.hasLoadedLineOfSight

/** A return sets the outgoing velocity, so even a fast incoming ball can change direction. */
class BeachPaddleItem(properties: Properties) : Item(properties) {
    internal fun volley(player: Player, ball: BeachBallEntity): Boolean {
        val level = player.level() as? ServerLevel ?: return false
        if (!canUseParkItem(level, player, player.mainHandItem) ||
            player.isPassenger || player.isVehicle || !ball.isAlive || ball.isPassenger || ball.isVehicle ||
            !player.canInteractWithEntity(ball, 0.0) || !player.hasLoadedLineOfSight(ball) ||
            !ball.allowHit(player)) return false
        val lob = player.isShiftKeyDown
        // Looking straight down at a ball on the sand must still give a horizontal return.
        val yaw = Math.toRadians(player.yRot.toDouble())
        val speed = if (lob) .55 else .88
        ball.setDeltaMovement(-kotlin.math.sin(yaw) * speed, if (lob) .49 else .235, kotlin.math.cos(yaw) * speed)
        ball.hurtMarked = true
        player.cooldowns.addCooldown(this, 5)
        level.playSound(null, ball.blockPosition(), SoundEvents.SLIME_BLOCK_HIT, SoundSource.PLAYERS,
            .65f, if (lob) 1.45f else .95f)
        return true
    }
}
