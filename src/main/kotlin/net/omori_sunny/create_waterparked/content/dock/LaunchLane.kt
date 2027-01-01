package net.omori_sunny.create_waterparked.content.dock

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.pool.PoolLane
import kotlin.math.abs

/**
 * Replace a pool coping tile with the dock, one layer above the top water sources.
 * The launch centre is three cells out. Both boat sizes have room to turn before boarding.
 */
internal object LaunchLane {
    const val DISTANCE = 3

    sealed interface Result
    class Clear(val spawn: Vec3) : Result
    enum class Issue { BOUNDS, PROTECTED, WATER, OBSTACLE, BUSY, BLOCKED }
    data class Blocked(val issue: Issue, val cell: BlockPos? = null) : Result

    // The boat hook and a real deployment use the same inspection. Never request a chunk.
    fun inspect(world: ServerLevel, dock: BlockPos, facing: Direction, player: Player?): Result {
        if (!facing.axis.isHorizontal) return Blocked(Issue.BOUNDS)
        val dx = facing.stepX
        val dz = facing.stepZ
        val nearX = dock.x + dx
        val nearZ = dock.z + dz
        val farX = nearX + dx * DISTANCE
        val farZ = nearZ + dz * DISTANCE
        val corner = BlockPos(minOf(nearX, farX) - abs(dz), dock.y - 1, minOf(nearZ, farZ) - abs(dx))
        val opposite = BlockPos(maxOf(nearX, farX) + abs(dz), dock.y + 1, maxOf(nearZ, farZ) + abs(dx))
        if (!world.isInWorldBounds(corner) || !world.isInWorldBounds(opposite) ||
            !world.worldBorder.isWithinBounds(corner) || !world.worldBorder.isWithinBounds(opposite))
            return Blocked(Issue.BOUNDS)

        // Almost every lane fits in one loaded chunk. Use that chunk for this inspection
        // only. At seams, check every touched chunk before reading the first cell.
        val x0 = corner.x shr 4
        val z0 = corner.z shr 4
        val x1 = opposite.x shr 4
        val z1 = opposite.z shr 4
        val states: BlockGetter = if (x0 == x1 && z0 == z1) {
            world.chunkSource.getChunkNow(x0, z0) ?: return Blocked(Issue.BOUNDS)
        } else {
            for (cx in x0..x1) for (cz in z0..z1)
                if (!world.chunkSource.hasChunk(cx, cz)) return Blocked(Issue.BOUNDS)
            world
        }

        // Keep BlockPos.betweenClosed order so the hook still points to the same first obstacle.
        val cursor = BlockPos.MutableBlockPos()
        val centreX = dock.x + dx * DISTANCE
        val centreZ = dock.z + dz * DISTANCE
        var surface = 0.0
        for (z in corner.z..opposite.z) for (y in corner.y..opposite.y) for (x in corner.x..opposite.x) {
            cursor.set(x, y, z)
            if (player != null && !world.mayInteract(player, cursor)) return Blocked(Issue.PROTECTED)
            val state = states.getBlockState(cursor)
            val fluid = state.fluidState
            if (y == corner.y) {
                if (!state.`is`(Blocks.WATER) || !fluid.isSource) return Blocked(Issue.WATER, cursor.immutable())
                if (x == centreX && z == centreZ) surface = y.toDouble() + fluid.ownHeight
            } else if (!fluid.isEmpty || !state.getCollisionShape(world, cursor).isEmpty) {
                return Blocked(Issue.OBSTACLE, cursor.immutable())
            }
        }
        val space = AABB.encapsulatingFullBlocks(corner, opposite).deflate(.001)
        if (PoolLane.occupied(world, space) { !it.isSpectator && (it.isPickable || it.isVehicle) })
            return Blocked(Issue.BUSY)
        return Clear(Vec3(centreX + .5, surface - .02, centreZ + .5))
    }
}
