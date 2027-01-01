package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.content.equipment.wrench.IWrenchable
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.SimpleWaterloggedBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.AttachFace
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.level.material.FluidState
import net.minecraft.world.level.material.Fluids

/** Common water, mounting and viewing rules for pool safety signs and park directories. */
internal abstract class MountedPoolSignBlock(properties: Properties) :
    FaceAttachedHorizontalDirectionalBlock(properties), SimpleWaterloggedBlock, IWrenchable {
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        val state = super.getStateForPlacement(context) ?: return null
        val facing = if (state.getValue(FACE) == AttachFace.WALL) state.getValue(FACING) else context.horizontalDirection.opposite
        val water = context.level.getFluidState(context.clickedPos).type == Fluids.WATER
        return state.setValue(FACING, facing).setValue(WATERLOGGED, water)
    }

    override fun canSurvive(state: BlockState, level: LevelReader, pos: BlockPos): Boolean {
        val mount = pos.relative(getConnectedDirection(state).opposite)
        val support = level.getBlockState(mount).block
        if (support is BrassDirectoryPostBlock) return true
        if (this is BrassDirectoryBoardBlock && state.getValue(FACE) == AttachFace.CEILING &&
            (support is BrassAwningPostBlock || support is BrassRidgeLightBlock)) return true
        return if (state.getValue(FACE) == AttachFace.FLOOR) canSupportCenter(level, pos.below(), Direction.UP)
        else super.canSurvive(state, level, pos)
    }

    override fun getFluidState(state: BlockState): FluidState =
        if (state.getValue(WATERLOGGED)) Fluids.WATER.getSource(false) else super.getFluidState(state)

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState {
        if (state.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level))
        return super.updateShape(state, side, neighbor, level, pos, neighborPos)
    }

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction): BlockState =
        rotate(state, Rotation.CLOCKWISE_90)

    protected fun seesBack(state: BlockState, pos: BlockPos, player: Player): Boolean {
        val facing = state.getValue(FACING)
        return state.getValue(FACE) != AttachFace.WALL &&
            facing.stepX * (player.x - pos.x - .5) + facing.stepZ * (player.z - pos.z - .5) < 0
    }
}
