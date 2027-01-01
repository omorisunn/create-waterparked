package net.omori_sunny.create_waterparked.compat.ragdoll

import dev.ryanhcode.sable.api.block.BlockSubLevelCollisionShape
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB

/** One rigid part, retaining the local (often off-centre) boxes used by Sable itself. */
internal class RagdollBody private constructor(val body: ServerSubLevel, val block: BlockEntity,
                                               private val state: BlockState, val boxes: List<AABB>) {
    fun current(): Boolean {
        if (block.isRemoved || block.level !== body.level || body.isRemoved) return false
        val plot = body.plot ?: return false
        val chunk = plot.getChunk(plot.toLocal(plot.centerChunk)) ?: return false
        val pos = plot.centerBlock
        return pos == block.blockPos && chunk.blockEntities[pos] === block && chunk.getBlockState(pos) === state
    }

    companion object {
        fun capture(body: ServerSubLevel): RagdollBody? {
            val plot = body.plot ?: return null
            val chunk = plot.getChunk(plot.toLocal(plot.centerChunk)) ?: return null
            val pos = plot.centerBlock
            val part = chunk.blockEntities[pos] ?: return null
            if (part.isRemoved || part.level !== body.level || pos != part.blockPos) return null
            val state = chunk.getBlockState(pos)
            val collider = state.block as? BlockSubLevelCollisionShape ?: return null
            val boxes = collider.getSubLevelCollisionShape(body.level, state).toAabbs()
            if (boxes.isEmpty() || boxes.any { it.xsize <= 0 || it.ysize <= 0 || it.zsize <= 0 || !it.size.isFinite() })
                return null
            return RagdollBody(body, part, state, boxes)
        }
    }
}
