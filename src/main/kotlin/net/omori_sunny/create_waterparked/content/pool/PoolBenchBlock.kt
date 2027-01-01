package net.omori_sunny.create_waterparked.content.pool

import net.createmod.catnip.math.VoxelShaper
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/** Matching neighbors share the slats and keep an armrest only at each exposed end. */
internal class PoolBenchBlock(properties: Properties) : PoolSeatBlock(properties, DyeColor.BROWN) {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(LEFT, false).setValue(RIGHT, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        super.createBlockStateDefinition(builder)
        builder.add(LEFT, RIGHT)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        val face = context.clickedFace
        val pos = context.clickedPos
        val level = context.level
        val against = level.getBlockState(pos.relative(face.opposite))
        val base = super.getStateForPlacement(context) ?: return null
        val facing = if (against.`is`(this) && face.axis.isHorizontal && against.getValue(FACING).axis != face.axis)
            against.getValue(FACING) else base.getValue(FACING)
        return base.setValue(FACING, facing)
            .setValue(LEFT, joins(level.getBlockState(pos.relative(facing.counterClockWise)), facing))
            .setValue(RIGHT, joins(level.getBlockState(pos.relative(facing.clockWise)), facing))
    }

    private fun joins(state: BlockState, facing: Direction): Boolean =
        state.`is`(this) && state.getValue(FACING) == facing

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState {
        val result = super.updateShape(state, side, neighbor, level, pos, neighborPos)
        val facing = state.getValue(FACING)
        return when (side) {
            facing.counterClockWise -> result.setValue(LEFT, joins(neighbor, facing))
            facing.clockWise -> result.setValue(RIGHT, joins(neighbor, facing))
            else -> result
        }
    }

    override fun skipRendering(state: BlockState, neighbor: BlockState, side: Direction): Boolean {
        val facing = state.getValue(FACING)
        return side.axis.isHorizontal && side.axis != facing.axis && joins(neighbor, facing)
    }

    override fun mirror(state: BlockState, mirror: Mirror): BlockState =
        if (mirror == Mirror.NONE) state else super.mirror(state, mirror)
            .setValue(LEFT, state.getValue(RIGHT)).setValue(RIGHT, state.getValue(LEFT))

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape {
        val mask = (if (state.getValue(LEFT)) 1 else 0) + (if (state.getValue(RIGHT)) 2 else 0)
        return SHAPES[mask][state.getValue(FACING)]
    }

    companion object {
        private val CODEC = simpleCodec(::PoolBenchBlock)
        val LEFT: BooleanProperty = BooleanProperty.create("left")
        val RIGHT: BooleanProperty = BooleanProperty.create("right")
        private val SHAPES = Array(4) { mask ->
            var shape = Shapes.or(box(.0, .0, 1.0, 16.0, 8.0, 15.0), box(.0, 8.0, 13.0, 16.0, 16.0, 16.0))
            if (mask and 1 == 0) shape = Shapes.or(shape, box(.0, 8.0, 2.0, 2.0, 11.0, 13.0))
            if (mask and 2 == 0) shape = Shapes.or(shape, box(14.0, 8.0, 2.0, 16.0, 11.0, 13.0))
            VoxelShaper.forHorizontal(shape, Direction.NORTH)
        }
    }
}
