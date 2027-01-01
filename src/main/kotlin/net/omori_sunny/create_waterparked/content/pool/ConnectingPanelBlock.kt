package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.content.equipment.wrench.IWrenchable
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.CrossCollisionBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.material.Fluids

/** A thin, waterloggable panel which follows its supports on all four sides. */
internal abstract class ConnectingPanelBlock(properties: Properties, post: Float = 2f) :
    CrossCollisionBlock(post, 1f, 16f, 16f, 16f, properties), IWrenchable {
    init {
        registerDefaultState(defaultBlockState().setValue(NORTH, false).setValue(EAST, false)
            .setValue(SOUTH, false).setValue(WEST, false).setValue(WATERLOGGED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(NORTH, EAST, SOUTH, WEST, WATERLOGGED)
    }

    protected open fun links(level: BlockGetter, side: Direction, pos: BlockPos, state: BlockState): Boolean =
        state.`is`(this) || (!isExceptionForConnection(state) && state.isFaceSturdy(level, pos, side.opposite))

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState {
        val level = context.level
        val pos = context.clickedPos
        var result = defaultBlockState().setValue(WATERLOGGED, level.getFluidState(pos).type == Fluids.WATER)
        for ((side, flag) in PROPERTY_BY_DIRECTION) {
            val neighbor = pos.relative(side)
            result = result.setValue(flag, links(level, side, neighbor, level.getBlockState(neighbor)))
        }
        return result
    }

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState {
        if (state.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level))
        val flag = PROPERTY_BY_DIRECTION[side] ?: return state
        return state.setValue(flag, links(level, side, neighborPos, neighbor))
    }

    override fun skipRendering(state: BlockState, neighbor: BlockState, side: Direction): Boolean =
        neighbor.`is`(this) && (side.axis.isHorizontal || PROPERTY_BY_DIRECTION.values.all {
            !state.getValue(it) || neighbor.getValue(it)
        })

    // The shape follows its neighbours. A manual turn would detach the panels.
    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction) = state
}
