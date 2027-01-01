package net.omori_sunny.create_waterparked.content.pool

import net.createmod.catnip.math.VoxelShaper
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_AXIS
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/** A full-height top with a sturdy center for a lantern or potted plant. */
internal class BrassCafeTableBlock(properties: Properties) : TerraceFixtureBlock(properties) {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(HORIZONTAL_AXIS, Direction.Axis.X)
            .setValue(NEGATIVE, false).setValue(POSITIVE, false).setValue(WATERLOGGED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(HORIZONTAL_AXIS, NEGATIVE, POSITIVE, WATERLOGGED)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        val side = context.clickedFace
        val pos = context.clickedPos
        val level = context.level
        val against = level.getBlockState(pos.relative(side.opposite))
        val axis = if (joins(against, side.axis)) side.axis else context.horizontalDirection.clockWise.axis
        val along = positive(axis)
        return placementState(context).setValue(HORIZONTAL_AXIS, axis)
            .setValue(NEGATIVE, joins(level.getBlockState(pos.relative(along.opposite)), axis))
            .setValue(POSITIVE, joins(level.getBlockState(pos.relative(along)), axis))
            .takeIf { it.canSurvive(level, pos) }
    }

    override fun canSurvive(state: BlockState, level: LevelReader, pos: BlockPos) = hasFurnitureSupport(level, pos)

    private fun joins(neighbor: BlockState, axis: Direction.Axis) =
        neighbor.`is`(this) && neighbor.getValue(HORIZONTAL_AXIS) == axis

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState {
        if (side == Direction.DOWN && !hasFurnitureSupport(level, pos)) return Blocks.AIR.defaultBlockState()
        val result = super.updateShape(state, side, neighbor, level, pos, neighborPos)
        if (side.axis != state.getValue(HORIZONTAL_AXIS)) return result
        val end = if (side.axisDirection == Direction.AxisDirection.POSITIVE) POSITIVE else NEGATIVE
        return result.setValue(end, joins(neighbor, side.axis))
    }

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction): BlockState =
        rotate(state, Rotation.CLOCKWISE_90)

    // A 90-degree turn from Z to X reverses the order of the attached leaves.
    private fun reorient(state: BlockState, end: Direction): BlockState {
        val turned = state.setValue(HORIZONTAL_AXIS, end.axis)
        return if (end.axisDirection == Direction.AxisDirection.POSITIVE) turned else
            turned.setValue(NEGATIVE, state.getValue(POSITIVE)).setValue(POSITIVE, state.getValue(NEGATIVE))
    }

    override fun rotate(state: BlockState, rotation: Rotation) =
        reorient(state, rotation.rotate(positive(state.getValue(HORIZONTAL_AXIS))))

    override fun mirror(state: BlockState, mirror: Mirror) =
        reorient(state, mirror.mirror(positive(state.getValue(HORIZONTAL_AXIS))))

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape {
        val mask = (if (state.getValue(NEGATIVE)) 1 else 0) + (if (state.getValue(POSITIVE)) 2 else 0)
        return SHAPES[mask][positive(state.getValue(HORIZONTAL_AXIS))]
    }

    companion object {
        private val CODEC = simpleCodec(::BrassCafeTableBlock)
        val POSITIVE: BooleanProperty = BooleanProperty.create("positive")
        val NEGATIVE: BooleanProperty = BooleanProperty.create("negative")
        private fun positive(axis: Direction.Axis) = if (axis == Direction.Axis.X) Direction.EAST else Direction.SOUTH
        private val SHAPES = Array(4) { mask ->
            var shape = Shapes.or(
                box(2.0, .0, 2.0, 14.0, 2.0, 14.0),
                box(6.0, 2.0, 6.0, 10.0, 14.0, 10.0),
                box(1.0, 14.0, 1.0, 15.0, 16.0, 15.0))
            if (mask and 1 != 0) shape = Shapes.or(shape, box(.0, 14.0, 2.0, 1.0, 16.0, 14.0))
            if (mask and 2 != 0) shape = Shapes.or(shape, box(15.0, 14.0, 2.0, 16.0, 16.0, 14.0))
            VoxelShaper.forHorizontal(shape, Direction.EAST)
        }
    }
}
