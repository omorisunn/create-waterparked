package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.util.StringRepresentable
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.TRIGGERED
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.phys.shapes.CollisionContext

/** Horizontal offsets are relative to the swimmer looking along the placement direction. */
internal enum class HoopPiece(val side: Int, val height: Int) : StringRepresentable {
    LOWER_LEFT(-1, 0), LOWER_RIGHT(1, 0), LEFT(-1, 1), RIGHT(1, 1), UPPER_LEFT(-1, 2), UPPER_RIGHT(1, 2),
    CROWN(0, 2), CENTER(0, 1), BASE(0, 0);

    fun at(base: BlockPos, facing: Direction): BlockPos = base.above(height).relative(facing.clockWise, side)
    fun base(pos: BlockPos, facing: Direction): BlockPos = pos.below(height).relative(facing.clockWise, -side)
    fun reflected() = entries.first { it.side == -side && it.height == height }
    override fun getSerializedName() = name.lowercase()
}

internal object HoopFrame {
    val PIECE = EnumProperty.create("piece", HoopPiece::class.java)
    const val FLAGS = Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE

    private fun matches(state: BlockState, part: HoopPiece, dir: Direction): Boolean =
        state.block is BrassSwimHoopBlock && state.getValue(PIECE) == part && state.getValue(FACING) == dir

    fun baseState(level: Level, base: BlockPos, dir: Direction): BlockState? =
        if (level.isLoaded(base)) level.getBlockState(base).takeIf { matches(it, HoopPiece.BASE, dir) } else null

    fun complete(level: Level, base: BlockPos, dir: Direction, wet: Boolean = false, allowUnloaded: Boolean = false) =
        HoopPiece.entries.all { part ->
            val pos = part.at(base, dir)
            if (!level.isLoaded(pos)) return@all allowUnloaded
            val state = level.getBlockState(pos)
            matches(state, part, dir) && (!wet || state.getValue(WATERLOGGED))
        }

    fun permitted(level: Level, base: BlockPos, dir: Direction, player: Player) =
        player.isAlive && player.level() === level && !player.isSpectator && player.mayBuild() &&
            HoopPiece.entries.all { part ->
                val pos = part.at(base, dir)
                level.isLoaded(pos) && level.worldBorder.isWithinBounds(pos) && level.mayInteract(player, pos)
            }

    private data class Edit(val pos: BlockPos, val before: BlockState, val after: BlockState)

    /**
     * Place or turn the complete ring. Plan every cell first. On a turn the new rim goes in,
     * then the shared spine changes direction, then the old rim returns to its original fluid.
     */
    fun build(level: Level, base: BlockPos, frame: BlockState, player: Player?,
              oldDir: Direction? = null, printed: Boolean = false): Boolean {
        val dir = frame.getValue(FACING)
        if (!level.isLoaded(base) || !frame.canSurvive(level, base) ||
            player != null && !permitted(level, base, dir, player)) return false
        val edits = ArrayList<Edit>(9)
        for (part in HoopPiece.entries) {
            val pos = part.at(base, dir)
            if (!level.isLoaded(pos) || !level.worldBorder.isWithinBounds(pos)) return false
            val before = level.getBlockState(pos)
            if (printed && matches(before, part, dir)) continue
            val shared = oldDir != null && part.side == 0 && matches(before, part, oldDir)
            if (!shared && !before.isAir && !(before.`is`(Blocks.WATER) && before.fluidState.isSource)) return false
            val after = frame.setValue(PIECE, part).setValue(TRIGGERED, false)
                .setValue(WATERLOGGED, before.fluidState.isSource)
            if (!level.isUnobstructed(after, pos, CollisionContext.empty())) return false
            edits.add(Edit(pos, before, after))
        }
        // The last write replaces the anchor. Its removal hook retires only the old direction's cells.
        if (oldDir != null && !complete(level, base, oldDir)) return false
        for ((index, edit) in edits.withIndex()) {
            if (level.getBlockState(edit.pos) === edit.before && level.setBlock(edit.pos, edit.after, FLAGS)) continue
            for (i in index - 1 downTo 0) {
                val rollback = edits[i]
                if (level.getBlockState(rollback.pos) === rollback.after)
                    level.setBlock(rollback.pos, rollback.before, FLAGS)
            }
            return false
        }
        return true
    }

    fun clear(level: Level, base: BlockPos, dir: Direction) {
        for (part in HoopPiece.entries) {
            if (part == HoopPiece.BASE) continue
            val pos = part.at(base, dir)
            if (!level.isLoaded(pos)) continue
            val state = level.getBlockState(pos)
            if (matches(state, part, dir)) level.setBlock(pos, state.fluidState.createLegacyBlock(), FLAGS)
        }
    }

    fun seam(base: BlockPos, pos: BlockPos) = base.x shr 4 != pos.x shr 4 || base.z shr 4 != pos.z shr 4

    fun spansChunks(base: BlockPos, dir: Direction) =
        seam(base, base.relative(dir.clockWise)) || seam(base, base.relative(dir.counterClockWise))
}
