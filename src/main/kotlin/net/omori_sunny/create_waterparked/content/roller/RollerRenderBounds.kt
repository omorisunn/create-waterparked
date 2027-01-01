package net.omori_sunny.create_waterparked.content.roller

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.AABB

/** Local deck coordinates also work inside a rotated sub-level. Only the controller draws cargo. */
internal object RollerRenderBounds {
    private const val LARGE_RADIUS = 1.25 // A full-size 2×2 raft plus its shadow and render nudge.
    private const val SMALL_RADIUS = .875
    private const val END = 1.0 + LARGE_RADIUS // A full step beyond the end during a transfer.
    private const val SIDE = 1.5 // Side input at ±.675 plus radius, measured from a half-block edge.
    private const val VERTICAL = 2.0 // Includes the lower lane pivot at −9/16.

    fun deck(pos: BlockPos, facing: Direction, length: Int): AABB {
        val reach = length.coerceAtLeast(1) - 1.0
        val alongX = facing.axis == Direction.Axis.X
        return AABB(pos).expandTowards(facing.stepX * reach, 0.0, facing.stepZ * reach)
            .inflate(if (alongX) END else SIDE, VERTICAL, if (alongX) SIDE else END)
    }

    fun cargo(x: Double, y: Double, z: Double, large: Boolean): AABB {
        val r = if (large) LARGE_RADIUS else SMALL_RADIUS
        return AABB(x - r, y - r, z - r, x + r, y + r, z + r)
    }
}
