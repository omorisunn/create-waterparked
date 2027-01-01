package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.tags.BlockTags
import net.minecraft.world.InteractionResult
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.PipeBlock
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.neoforged.neoforge.common.util.TriState

/**
 * A solid planting bed. Flowers remain real, independently breakable blocks. The contained source
 * can irrigate nearby farmland. Each cell reads its own fill level, even along a joined border.
 */
internal class GlazedPoolPlanterBlock(properties: Properties) : GlasshouseFixtureBlock(properties) {
    override fun codec() = CODEC

    init {
        registerDefaultState(Direction.Plane.HORIZONTAL.fold(defaultBlockState().setValue(WATERLOGGED, false)) { state, side ->
            state.setValue(PipeBlock.PROPERTY_BY_DIRECTION.getValue(side), false)
        })
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(PipeBlock.NORTH, PipeBlock.SOUTH, PipeBlock.WEST, PipeBlock.EAST, WATERLOGGED)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState {
        var state = placementState(context)
        for (side in Direction.Plane.HORIZONTAL) {
            val pos = context.clickedPos.relative(side)
            val joined = context.level.isLoaded(pos) && context.level.getBlockState(pos).`is`(this)
            state = state.setValue(PipeBlock.PROPERTY_BY_DIRECTION.getValue(side), joined)
        }
        return state
    }

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState {
        super.updateShape(state, side, neighbor, level, pos, neighborPos)
        return if (side.axis.isHorizontal)
            state.setValue(PipeBlock.PROPERTY_BY_DIRECTION.getValue(side), neighbor.`is`(this))
        else state
    }

    override fun canSustainPlant(state: BlockState, level: BlockGetter, soilPosition: BlockPos,
                                 facing: Direction, plant: BlockState): TriState {
        if (facing == Direction.UP &&
            (plant.`is`(BlockTags.SMALL_FLOWERS) || plant.`is`(Blocks.FERN) || plant.`is`(Blocks.SHORT_GRASS)))
            return TriState.TRUE
        return TriState.DEFAULT
    }

    override fun hasAnalogOutputSignal(state: BlockState) = true

    override fun getAnalogOutputSignal(state: BlockState, level: Level, pos: BlockPos) =
        if (state.getValue(WATERLOGGED)) 15 else 0

    override fun rotate(state: BlockState, rotation: Rotation) = state.remapHorizontalLinks(rotation::rotate)
    override fun mirror(state: BlockState, mirror: Mirror) = state.remapHorizontalLinks(mirror::mirror)
    override fun onWrenched(state: BlockState, context: UseOnContext) = InteractionResult.PASS

    private companion object {
        val CODEC = simpleCodec(::GlazedPoolPlanterBlock)
    }
}
