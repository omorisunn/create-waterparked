package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.InteractionResult
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.RotatedPillarBlock
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes

/** A waterproof linear light. Only exposed ends need a brass cap. */
internal class BrassRidgeLightBlock(properties: Properties) : GlasshouseFixtureBlock(properties) {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(AXIS, Direction.Axis.Y).setValue(WATERLOGGED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(AXIS, WATERLOGGED)
    }

    override fun getStateForPlacement(context: BlockPlaceContext) =
        placementState(context).setValue(AXIS, context.clickedFace.axis)

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction) = state.cycle(AXIS)

    override fun onWrenched(state: BlockState, context: UseOnContext): InteractionResult {
        if (!context.level.isUnobstructed(state.cycle(AXIS), context.clickedPos, CollisionContext.empty()))
            return InteractionResult.FAIL
        return super.onWrenched(state, context)
    }

    override fun rotate(state: BlockState, rotation: Rotation) = RotatedPillarBlock.rotatePillar(state, rotation)

    override fun skipRendering(state: BlockState, neighbor: BlockState, side: Direction) =
        side.axis == state.getValue(AXIS) && neighbor.`is`(this) && side.axis == neighbor.getValue(AXIS)

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) =
        when (state.getValue(AXIS)) {
            Direction.Axis.X -> BEAM_X
            Direction.Axis.Z -> BEAM_Z
            Direction.Axis.Y -> UPRIGHT
        }

    private companion object {
        val CODEC = simpleCodec(::BrassRidgeLightBlock)
        val CAP = box(.0, 14.0, .0, 16.0, 16.0, 16.0)
        val BEAM_X = Shapes.or(CAP, box(.0, .0, 4.0, 16.0, 14.0, 12.0))
        val BEAM_Z = Shapes.or(CAP, box(4.0, .0, .0, 12.0, 14.0, 16.0))
        val UPRIGHT = box(4.0, .0, 4.0, 12.0, 16.0, 12.0)
    }
}
