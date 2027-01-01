package net.omori_sunny.create_waterparked.content.kinetics

import com.simibubi.create.api.schematic.state.SchematicStateFilter
import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock
import com.simibubi.create.content.kinetics.base.KineticBlockEntity
import com.simibubi.create.foundation.block.IBE
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.RandomSource
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.omori_sunny.create_waterparked.game.loadedNeighborSignal

/** The shaft runs across the machine. Power pauses the work without breaking the shaft network. */
internal abstract class BrakedCrossShaftBlock<T : KineticBlockEntity>(properties: Properties) :
    HorizontalKineticBlock(properties), IBE<T>, SchematicStateFilter {
    init {
        registerDefaultState(defaultBlockState().setValue(HORIZONTAL_FACING, Direction.NORTH).setValue(POWERED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        super.createBlockStateDefinition(builder)
        builder.add(POWERED)
    }

    override fun getRenderShape(state: BlockState) = RenderShape.MODEL
    override fun getRotationAxis(state: BlockState) = state.getValue(HORIZONTAL_FACING).clockWise.axis
    override fun hasShaftTowards(level: LevelReader, pos: BlockPos, state: BlockState, face: Direction) =
        face.axis == getRotationAxis(state)

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState {
        val look = context.horizontalDirection
        val face = if (context.player?.isShiftKeyDown == true) look else look.opposite
        val level = context.level
        val brake = if (level is ServerLevel) level.loadedNeighborSignal(context.clickedPos) ?: true
            else level.hasNeighborSignal(context.clickedPos)
        return defaultBlockState().setValue(HORIZONTAL_FACING, face).setValue(POWERED, brake)
    }

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction) = rotate(state, Rotation.CLOCKWISE_90)
    override fun filterStates(existing: BlockEntity?, requested: BlockState) = requested.setValue(POWERED, false)

    override fun neighborChanged(state: BlockState, level: Level, pos: BlockPos, block: Block, from: BlockPos,
                                 moving: Boolean) {
        super.neighborChanged(state, level, pos, block, from, moving)
        if (level is ServerLevel) refreshBrake(level, pos)
    }

    override fun tick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        super.tick(state, level, pos, random)
        refreshBrake(level, pos)
    }

    companion object {
        /** A cold chunk is not a falling edge. Recheck on the next loaded tick without a chunk ticket. */
        fun refreshBrake(level: ServerLevel, pos: BlockPos) {
            if (!level.isLoaded(pos)) return
            val state = level.getBlockState(pos)
            val block = state.block as? BrakedCrossShaftBlock<*> ?: return
            val powered = level.loadedNeighborSignal(pos)
            if (powered == null) level.scheduleTick(pos, block, 20)
            else if (state.getValue(POWERED) != powered)
                level.setBlock(pos, state.setValue(POWERED, powered), UPDATE_CLIENTS)
        }
    }
}
