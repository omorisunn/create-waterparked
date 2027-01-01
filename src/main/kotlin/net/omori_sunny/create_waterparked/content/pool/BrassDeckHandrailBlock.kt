package net.omori_sunny.create_waterparked.content.pool

import net.createmod.catnip.math.VoxelShaper
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.InteractionResult
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes

/** A single grab bar on the far edge of a deck cell. The open side faces the builder. */
internal class BrassDeckHandrailBlock(properties: Properties) : TerraceFixtureBlock(properties) {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(WATERLOGGED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING, WATERLOGGED)
    }

    override fun getStateForPlacement(context: BlockPlaceContext) =
        placementState(context).setValue(FACING, context.horizontalDirection.opposite)
            .takeIf { it.canSurvive(context.level, context.clickedPos) }

    override fun canSurvive(state: BlockState, level: LevelReader, pos: BlockPos): Boolean {
        val deck = pos.below()
        return level.getBlockState(deck).isFaceSturdy(level, deck, Direction.UP)
    }

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState =
        if (side == Direction.DOWN && !state.canSurvive(level, pos)) Blocks.AIR.defaultBlockState()
        else super.updateShape(state, side, neighbor, level, pos, neighborPos)

    override fun rotate(state: BlockState, rotation: Rotation) =
        state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

    override fun mirror(state: BlockState, mirror: Mirror) =
        state.setValue(FACING, mirror.mirror(state.getValue(FACING)))

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction) =
        rotate(state, Rotation.CLOCKWISE_90)

    override fun onWrenched(state: BlockState, context: UseOnContext): InteractionResult {
        val next = getRotatedBlockState(state, context.clickedFace)
        val player = context.player ?: return InteractionResult.PASS
        if (!player.mayBuild() || !context.level.mayInteract(player, context.clickedPos) ||
            !context.level.isUnobstructed(next, context.clickedPos, CollisionContext.empty())) return InteractionResult.FAIL
        return super.onWrenched(state, context)
    }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) =
        SHAPE[state.getValue(FACING)]

    companion object {
        private val CODEC = simpleCodec(::BrassDeckHandrailBlock)
        private val SHAPE = VoxelShaper.forHorizontal(Shapes.or(
            box(1.0, .0, 11.0, 5.0, 3.0, 15.0), box(11.0, .0, 11.0, 15.0, 3.0, 15.0),
            box(2.0, 3.0, 12.0, 4.0, 12.0, 14.0), box(12.0, 3.0, 12.0, 14.0, 12.0, 14.0),
            box(2.0, 12.0, 11.5, 14.0, 15.0, 14.5)
        ), Direction.NORTH)
    }
}
