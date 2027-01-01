package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.content.equipment.wrench.IWrenchable
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.RotatedPillarBlock
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.SimpleWaterloggedBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HALF
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_AXIS
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.level.block.state.properties.Half
import net.minecraft.world.level.material.FluidState
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

internal abstract class TerraceFixtureBlock(properties: Properties) : Block(properties), SimpleWaterloggedBlock, IWrenchable {
    protected fun placementState(context: BlockPlaceContext): BlockState =
        defaultBlockState().setValue(WATERLOGGED, context.level.getFluidState(context.clickedPos).type == Fluids.WATER)

    override fun getFluidState(state: BlockState): FluidState =
        if (state.getValue(WATERLOGGED)) Fluids.WATER.getSource(false) else super.getFluidState(state)

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState {
        if (state.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level))
        return state
    }
}

/** A thin deck over a channel. Real slots in the model, one continuous walking surface for physics. */
internal class BrassWalkwayGrateBlock(properties: Properties) : TerraceFixtureBlock(properties) {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(HALF, Half.BOTTOM)
            .setValue(HORIZONTAL_AXIS, Direction.Axis.X).setValue(WATERLOGGED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(HALF, HORIZONTAL_AXIS, WATERLOGGED)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState {
        val face = context.clickedFace
        val top = face == Direction.DOWN || face.axis.isHorizontal && context.clickLocation.y - context.clickedPos.y > .5
        return placementState(context).setValue(HALF, if (top) Half.TOP else Half.BOTTOM)
            .setValue(HORIZONTAL_AXIS, context.horizontalDirection.axis)
    }

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction): BlockState = state.cycle(HORIZONTAL_AXIS)

    override fun rotate(state: BlockState, rotation: Rotation): BlockState = when (rotation) {
        Rotation.CLOCKWISE_90, Rotation.COUNTERCLOCKWISE_90 -> state.cycle(HORIZONTAL_AXIS)
        else -> state
    }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
        if (state.getValue(HALF) == Half.TOP) TOP else BOTTOM

    override fun skipRendering(state: BlockState, neighbor: BlockState, side: Direction): Boolean =
        side.axis.isHorizontal && neighbor.`is`(this) && state.getValue(HALF) == neighbor.getValue(HALF)

    companion object {
        private val CODEC = simpleCodec(::BrassWalkwayGrateBlock)
        private val BOTTOM = box(.0, .0, .0, 16.0, 3.0, 16.0)
        private val TOP = box(.0, 13.0, .0, 16.0, 16.0, 16.0)
    }
}

/** The same piece stands upright as a post or spans between posts as a capped ridge beam. */
internal class BrassAwningPostBlock(properties: Properties) : TerraceFixtureBlock(properties) {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(AXIS, Direction.Axis.Y).setValue(WATERLOGGED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(AXIS, WATERLOGGED)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
        placementState(context).setValue(AXIS, context.clickedFace.axis)

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction): BlockState = state.cycle(AXIS)

    override fun rotate(state: BlockState, rotation: Rotation): BlockState =
        RotatedPillarBlock.rotatePillar(state, rotation)

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
        when (state.getValue(AXIS)) {
            Direction.Axis.X -> RIDGE_X
            Direction.Axis.Z -> RIDGE_Z
            Direction.Axis.Y -> POST
        }

    override fun skipRendering(state: BlockState, neighbor: BlockState, side: Direction): Boolean =
        side.axis == state.getValue(AXIS) && neighbor.`is`(this) && side.axis == neighbor.getValue(AXIS)

    companion object {
        private val CODEC = simpleCodec(::BrassAwningPostBlock)
        private val POST = Shapes.or(box(6.0, .0, 6.0, 10.0, 16.0, 10.0),
            box(5.0, .0, 5.0, 11.0, 2.0, 11.0), box(5.0, 14.0, 5.0, 11.0, 16.0, 11.0))
        private val CAP = box(.0, 7.0, .0, 16.0, 10.0, 16.0)
        private val RIDGE_X = Shapes.or(CAP, box(.0, .0, 5.0, 16.0, 7.0, 11.0))
        private val RIDGE_Z = Shapes.or(CAP, box(5.0, .0, .0, 11.0, 7.0, 16.0))
    }
}
