package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

/** A single vanilla impulse. There is no flight session or landing immunity. */
internal object SpringboardFlight {
    const val FORWARD = .44
    const val LIFT = .72
    const val REACH = 6
    const val HEIGHT = 6
    const val DEPTH = 2

    fun impulse(facing: Direction, power: Double = 1.0): Vec3 {
        val t = power.coerceIn(.0,1.0)
        return Vec3.atLowerCornerOf(facing.normal).scale(.242 + (FORWARD-.242)*t).add(.0,.42+(LIFT-.42)*t,.0)
    }

    // Visual flex only. Use actual contact for the launch in DivingPlatform.
    fun standing(player: Player, pos: BlockPos): Boolean =
        player.onGround() && abs(player.y-pos.y-.5) <= .01 && player.boundingBox.intersects(AABB(pos))
}
