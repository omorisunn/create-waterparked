package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.RandomSource
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.TRIGGERED

/** Both ends of a lane use a half-second pulse. Idle races need no ticker or block entity. */
internal abstract class RaceSignalBlock(properties: Properties) : HorizontalDirectionalBlock(properties) {
    init {
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(TRIGGERED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING, TRIGGERED)
    }

    override fun isSignalSource(state: BlockState) = true

    override fun getSignal(state: BlockState, level: BlockGetter, pos: BlockPos, direction: Direction) =
        if (state.getValue(TRIGGERED)) 15 else 0

    protected fun pulse(level: ServerLevel, pos: BlockPos, state: BlockState): Boolean {
        if (state.getValue(TRIGGERED) || !level.setBlockAndUpdate(pos, state.setValue(TRIGGERED, true))) return false
        level.scheduleTick(pos, this, PULSE_TICKS)
        return true
    }

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, moving: Boolean) {
        // A schematic or piston can move a signal mid-pulse without its scheduled tick.
        if (level is ServerLevel && !oldState.`is`(this) && state.getValue(TRIGGERED))
            level.scheduleTick(pos, this, PULSE_TICKS)
    }

    override fun tick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        if (state.getValue(TRIGGERED)) level.setBlockAndUpdate(pos, state.setValue(TRIGGERED, false))
    }

    private companion object {
        const val PULSE_TICKS = 10
    }
}
