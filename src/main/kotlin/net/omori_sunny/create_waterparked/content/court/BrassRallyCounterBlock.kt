package net.omori_sunny.create_waterparked.content.court

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED

/** One point per rising edge. A held input never scores again, even after a manual reset. */
internal class BrassRallyCounterBlock(properties: Properties) : ScoreCabinetBlock(properties) {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(POWERED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        super.createBlockStateDefinition(builder)
        builder.add(POWERED)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
        super.getStateForPlacement(context).setValue(POWERED, context.level.hasNeighborSignal(context.clickedPos))

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, old: BlockState, moving: Boolean) {
        if (level !is ServerLevel || old.`is`(this)) return
        // A pasted or moved counter starts on the current signal without a free point.
        val high = level.hasNeighborSignal(pos)
        if (high != state.getValue(POWERED)) level.setBlock(pos, state.setValue(POWERED, high), UPDATE_CLIENTS)
    }

    override fun neighborChanged(state: BlockState, level: Level, pos: BlockPos, block: Block, from: BlockPos,
                                 moving: Boolean) {
        if (level !is ServerLevel || level.getBlockState(pos) !== state) return
        val high = level.hasNeighborSignal(pos)
        if (high == state.getValue(POWERED)) return
        val next = state.setValue(POWERED, high)
        if (high && state.getValue(POINTS) < LIMIT) award(level, pos, next, 1)
        else level.setBlock(pos, next, UPDATE_CLIENTS)
    }

    companion object {
        private val CODEC = simpleCodec(::BrassRallyCounterBlock)
        val POINTS = ScoreCabinetBlock.POINTS
    }
}
