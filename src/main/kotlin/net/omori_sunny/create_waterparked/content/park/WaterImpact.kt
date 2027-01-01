package net.omori_sunny.create_waterparked.content.park

import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.BlockHitResult

/**
 * Direct hit from a player's water blaster or balloon. No area splashes or shots from inside.
 * Adventure visitors can trigger an installed attraction. This callback grants no fluid or
 * permission to edit blocks. Water delivery to compatible pipes is handled separately.
 */
fun interface WaterImpact {
    fun splash(level: ServerLevel, state: BlockState, hit: BlockHitResult, player: Player)
}
