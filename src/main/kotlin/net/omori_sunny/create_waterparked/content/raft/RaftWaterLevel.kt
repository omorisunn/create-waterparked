package net.omori_sunny.create_waterparked.content.raft

import net.minecraft.core.BlockPos
import net.minecraft.tags.FluidTags
import net.minecraft.util.Mth
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB

/**
 * Highest water touching a hull, with the same 0.025-block tolerance as a newly placed raft.
 * Check loaded chunks once each. A higher layer can rule out lower layers but not a
 * neighbouring column, where the same water source may be covered or exposed.
 */
internal fun raftWaterLevel(level: Level, box: AABB): Double {
    val minX = Mth.floor(box.minX + 1e-6)
    val minZ = Mth.floor(box.minZ + 1e-6)
    val maxX = Mth.floor(box.maxX - 1e-6)
    val maxZ = Mth.floor(box.maxZ - 1e-6)
    val waterline = box.minY + 1e-6 - .025
    val bottom = Mth.floor(waterline)
    val top = Mth.floor(box.maxY - 1e-6)
    var surface = Double.NEGATIVE_INFINITY
    val pos = BlockPos.MutableBlockPos()
    for (cx in (minX shr 4)..(maxX shr 4)) for (cz in (minZ shr 4)..(maxZ shr 4)) {
        if (!level.hasChunk(cx, cz)) continue
        val x0 = maxOf(minX, cx shl 4)
        val x1 = minOf(maxX, (cx shl 4) + 15)
        val z0 = maxOf(minZ, cz shl 4)
        val z1 = minOf(maxZ, (cz shl 4) + 15)
        for (y in top downTo bottom) {
            if (surface >= y + 1.0) break
            for (z in z0..z1) for (x in x0..x1) {
                pos.set(x, y, z)
                val fluid = level.getFluidState(pos)
                if (!fluid.`is`(FluidTags.WATER)) continue
                val height = y + fluid.getHeight(level, pos).toDouble()
                if (height >= waterline) surface = maxOf(surface, height)
            }
        }
    }
    return surface
}
