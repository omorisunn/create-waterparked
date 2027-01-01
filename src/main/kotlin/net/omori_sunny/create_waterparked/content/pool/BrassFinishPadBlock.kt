package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.SimpleWaterloggedBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.TRIGGERED
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.shapes.CollisionContext
import net.omori_sunny.create_waterparked.content.registry.ModItems

/** A wall-mounted touchpad. Only a swimmer carrying a running watch can finish a lap. */
internal class BrassFinishPadBlock(properties: Properties) : RaceSignalBlock(properties), SimpleWaterloggedBlock {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(WATERLOGGED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        super.createBlockStateDefinition(builder)
        builder.add(WATERLOGGED)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        val facing = context.clickedFace
        if (!facing.axis.isHorizontal) return null
        val level = context.level
        val pos = context.clickedPos
        return defaultBlockState().setValue(FACING, facing)
            .setValue(WATERLOGGED, level.getFluidState(pos).type == Fluids.WATER)
            .takeIf { it.canSurvive(level, pos) }
    }

    override fun canSurvive(state: BlockState, level: LevelReader, pos: BlockPos): Boolean {
        val face = state.getValue(FACING)
        val support = pos.relative(face.opposite)
        return level.getBlockState(support).isFaceSturdy(level, support, face)
    }

    override fun updateShape(state: BlockState, direction: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState {
        if (state.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level))
        if (direction == state.getValue(FACING).opposite && !state.canSurvive(level, pos)) return Blocks.AIR.defaultBlockState()
        return state
    }

    override fun getFluidState(state: BlockState) =
        if (state.getValue(WATERLOGGED)) Fluids.WATER.getSource(false) else super.getFluidState(state)

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) =
        when (state.getValue(FACING)) {
            Direction.NORTH -> NORTH
            Direction.SOUTH -> SOUTH
            Direction.WEST -> WEST
            else -> EAST
        }

    override fun entityInside(state: BlockState, level: Level, pos: BlockPos, entity: Entity) {
        if (level !is ServerLevel || entity !is Player || !entity.isAlive || entity.isSpectator || entity.isPassenger) return
        // entityInside covers the entire water cell. Require contact with the actual plate.
        val plate = getShape(state, level, pos, CollisionContext.empty()).bounds().move(pos)
        if (!entity.boundingBox.intersects(plate)) return
        // Process every finisher, even if another swimmer started a pulse on the same tick.
        if (ModItems.BRASS_STOPWATCH.finishFromPad(level, entity, pos, state.getValue(FACING))) pulse(level, pos, state)
    }

    override fun getDirectSignal(state: BlockState, level: BlockGetter, pos: BlockPos, direction: Direction) =
        if (direction == state.getValue(FACING)) getSignal(state, level, pos, direction) else 0

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, moving: Boolean) {
        super.onPlace(state, level, pos, oldState, moving)
        if (state.getValue(TRIGGERED)) level.updateNeighborsAt(pos.relative(state.getValue(FACING).opposite), this)
    }

    override fun onRemove(state: BlockState, level: Level, pos: BlockPos, newState: BlockState, moving: Boolean) {
        if (state.getValue(TRIGGERED)) level.updateNeighborsAt(pos.relative(state.getValue(FACING).opposite), this)
        super.onRemove(state, level, pos, newState, moving)
    }

    private companion object {
        val CODEC = simpleCodec(::BrassFinishPadBlock)
        val NORTH = box(.0, .0, 14.0, 16.0, 16.0, 16.0)
        val SOUTH = box(.0, .0, .0, 16.0, 16.0, 2.0)
        val EAST = box(.0, .0, .0, 2.0, 16.0, 16.0)
        val WEST = box(14.0, .0, .0, 16.0, 16.0, 16.0)
    }
}
