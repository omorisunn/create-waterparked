package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.InteractionResult
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.PipeBlock
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.AttachFace
import net.minecraft.world.level.block.state.properties.BlockStateProperties.ATTACH_FACE
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes

/** Vertical lamp post. Short brackets extend only to the backs of neighboring wall-mounted signs. */
internal class BrassDirectoryPostBlock(properties: Properties) : GlasshouseFixtureBlock(properties) {
    override fun codec() = CODEC

    init {
        registerDefaultState(Direction.entries.fold(defaultBlockState().setValue(WATERLOGGED, false)) { state, side ->
            state.setValue(PipeBlock.PROPERTY_BY_DIRECTION.getValue(side), false)
        })
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(PipeBlock.NORTH, PipeBlock.SOUTH, PipeBlock.WEST, PipeBlock.EAST, PipeBlock.UP, PipeBlock.DOWN,
            WATERLOGGED)
    }

    private fun link(state: BlockState, side: Direction, neighbor: BlockState): BlockState {
        val joined = if (side.axis.isVertical) neighbor.`is`(this)
        else neighbor.block is MountedPoolSignBlock && neighbor.getValue(ATTACH_FACE) == AttachFace.WALL &&
            neighbor.getValue(HORIZONTAL_FACING) == side
        return state.setValue(PipeBlock.PROPERTY_BY_DIRECTION.getValue(side), joined)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState {
        var state = placementState(context)
        for (side in Direction.entries) {
            val at = context.clickedPos.relative(side)
            if (context.level.isLoaded(at)) state = link(state, side, context.level.getBlockState(at))
        }
        return state
    }

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState {
        super.updateShape(state, side, neighbor, level, pos, neighborPos)
        return link(state, side, neighbor)
    }

    override fun rotate(state: BlockState, rotation: Rotation) = state.remapHorizontalLinks(rotation::rotate)
    override fun mirror(state: BlockState, mirror: Mirror) = state.remapHorizontalLinks(mirror::mirror)
    override fun onWrenched(state: BlockState, context: UseOnContext) = InteractionResult.PASS

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) =
        SHAPES[(if (state.getValue(PipeBlock.NORTH)) 1 else 0) +
            (if (state.getValue(PipeBlock.EAST)) 2 else 0) +
            (if (state.getValue(PipeBlock.SOUTH)) 4 else 0) +
            (if (state.getValue(PipeBlock.WEST)) 8 else 0)]

    private companion object {
        val CODEC = simpleCodec(::BrassDirectoryPostBlock)
        val SHAPES = Array(16) { mask ->
            var shape = box(5.0, .0, 5.0, 11.0, 16.0, 11.0)
            if ((mask and 1) != 0) shape = Shapes.or(shape, box(6.0, 6.0, .0, 10.0, 10.0, 5.0))
            if ((mask and 2) != 0) shape = Shapes.or(shape, box(11.0, 6.0, 6.0, 16.0, 10.0, 10.0))
            if ((mask and 4) != 0) shape = Shapes.or(shape, box(6.0, 6.0, 11.0, 10.0, 10.0, 16.0))
            if ((mask and 8) != 0) shape = Shapes.or(shape, box(.0, 6.0, 6.0, 5.0, 10.0, 10.0))
            shape
        }
    }
}
