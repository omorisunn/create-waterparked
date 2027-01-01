package net.omori_sunny.create_waterparked.game

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Block
import net.minecraft.world.ticks.LevelChunkTicks

/** Vanilla deduplicates ticks by position and block. Never clear other entries at this position or load a chunk. */
internal fun ServerLevel.cancelBlockTicksAfter(pos: BlockPos, block: Block, keepThrough: Long = Long.MIN_VALUE) {
    if (!blockTicks.hasScheduledTick(pos, block)) return
    val ticks = chunkSource.getChunkNow(pos.x shr 4, pos.z shr 4)?.blockTicks
    if (ticks is LevelChunkTicks<*>) ticks.removeIf {
        it.type() === block && it.pos() == pos && it.triggerTick() > keepThrough
    }
}
