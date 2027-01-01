package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_AXIS
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.VoxelShape

/** Clip a strip under a ceiling or run it along a horizontal awning post. */
internal class PoolPennantsBlock(properties: Properties) : TerraceFixtureBlock(properties) {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(HORIZONTAL_AXIS, Direction.Axis.X).setValue(WATERLOGGED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(HORIZONTAL_AXIS, WATERLOGGED)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        val support = context.level.getBlockState(context.clickedPos.above())
        val axis = if (support.block is BrassAwningPostBlock) support.getValue(AXIS)
                   else context.horizontalDirection.clockWise.axis
        if (axis.isVertical) return null
        return placementState(context).setValue(HORIZONTAL_AXIS, axis)
            .takeIf { it.canSurvive(context.level, context.clickedPos) }
    }

    override fun canSurvive(state: BlockState, level: LevelReader, pos: BlockPos): Boolean {
        val ceiling = pos.above()
        val support = level.getBlockState(ceiling)
        return if (support.block is BrassAwningPostBlock) support.getValue(AXIS) == state.getValue(HORIZONTAL_AXIS)
               else support.isFaceSturdy(level, ceiling, Direction.DOWN)
    }

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState =
        if (side == Direction.UP && !state.canSurvive(level, pos)) Blocks.AIR.defaultBlockState()
        else super.updateShape(state, side, neighbor, level, pos, neighborPos)

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction): BlockState =
        state.cycle(HORIZONTAL_AXIS)

    override fun rotate(state: BlockState, rotation: Rotation): BlockState = when (rotation) {
        Rotation.CLOCKWISE_90, Rotation.COUNTERCLOCKWISE_90 -> state.cycle(HORIZONTAL_AXIS)
        else -> state
    }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
        if (state.getValue(HORIZONTAL_AXIS) == Direction.Axis.X) X_STRIP else Z_STRIP

    companion object {
        private val CODEC = simpleCodec(::PoolPennantsBlock)
        private val X_STRIP = box(.0, 5.0, 7.0, 16.0, 16.0, 9.0)
        private val Z_STRIP = box(7.0, 5.0, .0, 9.0, 16.0, 16.0)
    }
}
