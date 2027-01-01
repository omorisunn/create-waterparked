package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.InteractionResult
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.DOWN
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_AXIS
import net.minecraft.world.level.block.state.properties.BlockStateProperties.UP
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.phys.shapes.CollisionContext

/** A freestanding screen. Aligned sections share their horizontal rails and climb like ladders. */
internal class BrassVineTrellisBlock(properties: Properties) : GlasshouseFixtureBlock(properties) {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(HORIZONTAL_AXIS, Direction.Axis.X)
            .setValue(UP, false).setValue(DOWN, false).setValue(WATERLOGGED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(HORIZONTAL_AXIS, UP, DOWN, WATERLOGGED)
    }

    private fun links(state: BlockState, other: BlockState) =
        other.`is`(this) && state.getValue(HORIZONTAL_AXIS) == other.getValue(HORIZONTAL_AXIS)

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState {
        val pos = context.clickedPos
        val level = context.level
        val base = level.getBlockState(pos.relative(context.clickedFace.opposite))
        val axis = if (base.`is`(this) && !context.isSecondaryUseActive) base.getValue(HORIZONTAL_AXIS)
            else context.horizontalDirection.clockWise.axis
        val state = placementState(context).setValue(HORIZONTAL_AXIS, axis)
        return state.setValue(UP, links(state, level.getBlockState(pos.above())))
            .setValue(DOWN, links(state, level.getBlockState(pos.below())))
    }

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState {
        super.updateShape(state, side, neighbor, level, pos, neighborPos)
        return when (side) {
            Direction.UP -> state.setValue(UP, links(state, neighbor))
            Direction.DOWN -> state.setValue(DOWN, links(state, neighbor))
            else -> state
        }
    }

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction) = state.cycle(HORIZONTAL_AXIS)

    override fun onWrenched(state: BlockState, context: UseOnContext): InteractionResult {
        if (!context.level.isUnobstructed(state.cycle(HORIZONTAL_AXIS), context.clickedPos, CollisionContext.empty()))
            return InteractionResult.FAIL
        return super.onWrenched(state, context)
    }

    override fun rotate(state: BlockState, rotation: Rotation) = when (rotation) {
        Rotation.CLOCKWISE_90, Rotation.COUNTERCLOCKWISE_90 -> state.cycle(HORIZONTAL_AXIS)
        else -> state
    }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) =
        if (state.getValue(HORIZONTAL_AXIS) == Direction.Axis.X) ALONG_X else ALONG_Z

    private companion object {
        val CODEC = simpleCodec(::BrassVineTrellisBlock)
        val ALONG_X = box(.0, .0, 7.0, 16.0, 16.0, 9.0)
        val ALONG_Z = box(7.0, .0, .0, 9.0, 16.0, 16.0)
    }
}
