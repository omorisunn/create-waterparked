package net.omori_sunny.create_waterparked.content.gallery

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWER
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.phys.shapes.CollisionContext
import net.omori_sunny.create_waterparked.content.court.ScoreCabinetBlock
import net.omori_sunny.create_waterparked.content.pool.GlasshouseFixtureBlock

/** The first three points light this segment. Only the excess passes to the next lamp above it. */
internal class BrassTideLampBlock(properties: Properties) : GlasshouseFixtureBlock(properties) {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(POWER, 0).setValue(WATERLOGGED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(POWER, WATERLOGGED)
    }

    private fun reading(level: BlockGetter, below: BlockPos, base: BlockState): Int = when {
        base.`is`(this) -> (base.getValue(POWER) - BANDS).coerceAtLeast(0)
        base.block is ScoreCabinetBlock -> base.getValue(ScoreCabinetBlock.POINTS)
        base.isSignalSource -> base.getSignal(level, below, Direction.DOWN).coerceIn(0, 15)
        else -> 0
    }

    private fun measured(state: BlockState, level: BlockGetter, pos: BlockPos): BlockState {
        val below = pos.below()
        return state.setValue(POWER, reading(level, below, level.getBlockState(below)))
    }

    override fun getStateForPlacement(context: BlockPlaceContext) =
        measured(placementState(context), context.level, context.clickedPos)

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState {
        val next = super.updateShape(state, side, neighbor, level, pos, neighborPos)
        return if (side == Direction.DOWN) next.setValue(POWER, reading(level, neighborPos, neighbor)) else next
    }

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, old: BlockState, moving: Boolean) {
        super.onPlace(state, level, pos, old, moving)
        if (!old.`is`(this)) refresh(level, pos)
    }

    override fun neighborChanged(state: BlockState, level: Level, pos: BlockPos, block: Block, from: BlockPos, moving: Boolean) {
        if (from == pos.below()) refresh(level, pos)
    }

    // Pasted columns can arrive in either order. Re-read the real state after the waterlogging hook.
    private fun refresh(level: Level, pos: BlockPos) {
        if (level.isClientSide) return
        val current = level.getBlockState(pos)
        if (!current.`is`(this)) return
        val next = measured(current, level, pos)
        if (next !== current) level.setBlockAndUpdate(pos, next)
    }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) = SHAPE

    companion object {
        private val CODEC = simpleCodec(::BrassTideLampBlock)
        private val SHAPE = box(2.0, .0, 2.0, 14.0, 16.0, 14.0)
        const val BANDS = 3
        fun light(state: BlockState) = minOf(BANDS, state.getValue(POWER)) * 5
    }
}
