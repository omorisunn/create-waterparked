package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.content.equipment.wrench.IWrenchable
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.InteractionResult
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.PipeBlock
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.TransparentBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition

/**
 * Each pane is a watertight cube. Each pair of opposite faces shares the same
 * four in-plane neighbours, so three baked parts cover a window of any size.
 */
internal class BrassPoolWindowBlock(properties: Properties) : TransparentBlock(properties), IWrenchable {
    override fun codec() = CODEC

    init {
        registerDefaultState(PipeBlock.PROPERTY_BY_DIRECTION.values.fold(defaultBlockState()) { state, side ->
            state.setValue(side, false)
        })
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(PipeBlock.NORTH, PipeBlock.SOUTH, PipeBlock.WEST, PipeBlock.EAST, PipeBlock.UP, PipeBlock.DOWN)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState {
        var state = defaultBlockState()
        for ((side, connected) in PipeBlock.PROPERTY_BY_DIRECTION) {
            val neighbor = context.level.getBlockState(context.clickedPos.relative(side))
            state = state.setValue(connected, neighbor.`is`(this))
        }
        return state
    }

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState =
        state.setValue(PipeBlock.PROPERTY_BY_DIRECTION.getValue(side), neighbor.`is`(this))

    override fun rotate(state: BlockState, rotation: Rotation) = state.remapHorizontalLinks(rotation::rotate)
    override fun mirror(state: BlockState, mirror: Mirror) = state.remapHorizontalLinks(mirror::mirror)

    // Keep Create's sneak-wrench pickup, but never rotate links away from their actual neighbours.
    override fun onWrenched(state: BlockState, context: UseOnContext) = InteractionResult.PASS

    companion object {
        private val CODEC = simpleCodec(::BrassPoolWindowBlock)
    }
}

/** Move horizontal connections as a group. Vertical links and the water level are unchanged. */
internal inline fun BlockState.remapHorizontalLinks(transform: (Direction) -> Direction): BlockState {
    val sides = PipeBlock.PROPERTY_BY_DIRECTION
    var changed = this
    for (side in Direction.Plane.HORIZONTAL)
        changed = changed.setValue(sides.getValue(transform(side)), getValue(sides.getValue(side)))
    return changed
}
