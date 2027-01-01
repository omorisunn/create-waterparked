package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.content.equipment.wrench.IWrenchable
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.InteractionResult
import net.minecraft.world.item.PlaceOnWaterBlockItem
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_AXIS
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.VoxelShape

/** Float in the air cell directly above the water. A rope never stores or creates a source. */
internal class FloatingLaneRopeBlock(properties: Properties) : Block(properties), IWrenchable {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(HORIZONTAL_AXIS, Direction.Axis.X))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(HORIZONTAL_AXIS)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        if (!context.level.getBlockState(context.clickedPos).isAir) return null
        return defaultBlockState().setValue(HORIZONTAL_AXIS, context.horizontalDirection.axis)
    }

    override fun canSurvive(state: BlockState, level: LevelReader, pos: BlockPos): Boolean {
        val below = level.getBlockState(pos.below())
        return below.`is`(Blocks.WATER) && below.fluidState.isSource
    }

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState =
        if (side == Direction.DOWN && !state.canSurvive(level, pos)) Blocks.AIR.defaultBlockState() else state

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction): BlockState =
        rotate(state, Rotation.CLOCKWISE_90)

    override fun rotate(state: BlockState, rotation: Rotation): BlockState = when (rotation) {
        Rotation.CLOCKWISE_90, Rotation.COUNTERCLOCKWISE_90 -> state.cycle(HORIZONTAL_AXIS)
        else -> state
    }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
        if (state.getValue(HORIZONTAL_AXIS) == Direction.Axis.X) X_SHAPE else Z_SHAPE

    companion object {
        const val ID = "floating_lane_rope"
        private val CODEC = simpleCodec(::FloatingLaneRopeBlock)
        private val X_SHAPE = box(.0, -4.0, 5.0, 16.0, 1.0, 11.0)
        private val Z_SHAPE = box(5.0, -4.0, .0, 11.0, 1.0, 16.0)
    }
}

/** Shared permission checks for fixtures placed by tracing a source at the water surface. */
internal class WaterSurfaceItem(block: Block) : PlaceOnWaterBlockItem(block, Properties()) {
    override fun place(context: BlockPlaceContext): InteractionResult {
        val pos = context.clickedPos
        val level = context.level
        val player = context.player ?: return InteractionResult.PASS
        if (!level.isLoaded(pos) || !level.worldBorder.isWithinBounds(pos) || player.isSpectator ||
            !level.mayInteract(player, pos) || !player.mayUseItemAt(pos, context.clickedFace, context.itemInHand))
            return InteractionResult.FAIL
        return super.place(context)
    }
}
