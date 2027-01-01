package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.gameevent.GameEvent
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/** Manual settings survive a redstone pulse. Power retracts the fabric until the signal ends. */
internal class PoolAwningBlock(properties: Properties) : TerraceFixtureBlock(properties) {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(ROLLED, false)
            .setValue(POWERED, false).setValue(WATERLOGGED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING, ROLLED, POWERED, WATERLOGGED)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        val face = context.clickedFace
        val facing = if (face.axis.isHorizontal) face else context.horizontalDirection.opposite
        val state = placementState(context).setValue(FACING, facing)
            .setValue(POWERED, context.level.hasNeighborSignal(context.clickedPos))
        return state.takeIf { it.canSurvive(context.level, context.clickedPos) }
    }

    override fun canSurvive(state: BlockState, level: LevelReader, pos: BlockPos): Boolean {
        val facing = state.getValue(FACING)
        val anchor = pos.relative(facing.opposite)
        val support = level.getBlockState(anchor)
        if (support.block is BrassAwningPostBlock) {
            val axis = support.getValue(AXIS)
            return axis.isHorizontal && axis != facing.axis
        }
        return support.isFaceSturdy(level, anchor, facing)
    }

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState =
        if (side == state.getValue(FACING).opposite && !state.canSurvive(level, pos)) Blocks.AIR.defaultBlockState()
        else super.updateShape(state, side, neighbor, level, pos, neighborPos)

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction): BlockState =
        rotate(state, Rotation.CLOCKWISE_90)

    override fun rotate(state: BlockState, rotation: Rotation): BlockState =
        state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

    override fun mirror(state: BlockState, mirror: Mirror): BlockState =
        state.setValue(FACING, mirror.mirror(state.getValue(FACING)))

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player,
                                hit: BlockHitResult): InteractionResult {
        if (state.getValue(POWERED) || !player.mainHandItem.isEmpty || player.isSpectator || !player.isAlive ||
            !player.mayBuild() || !level.mayInteract(player, pos)) return InteractionResult.PASS
        if (!level.isClientSide) setShade(level, pos, state, state.cycle(ROLLED), player)
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun neighborChanged(state: BlockState, level: Level, pos: BlockPos, neighbor: Block,
                                 neighborPos: BlockPos, movedByPiston: Boolean) {
        if (level.isClientSide) return
        val powered = level.hasNeighborSignal(pos)
        if (powered != state.getValue(POWERED)) setShade(level, pos, state, state.setValue(POWERED, powered), null)
    }

    private fun setShade(level: Level, pos: BlockPos, state: BlockState, next: BlockState, player: Player?) {
        if (!level.setBlock(pos, next, UPDATE_CLIENTS) || retracted(state) == retracted(next)) return
        if (next.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level))
        level.playSound(null, pos, SoundEvents.WOOL_PLACE, SoundSource.BLOCKS, .65f, if (retracted(next)) 1.35f else .85f)
        level.gameEvent(player, GameEvent.BLOCK_CHANGE, pos)
    }

    private fun retracted(state: BlockState) = state.getValue(ROLLED) || state.getValue(POWERED)

    override fun skipRendering(state: BlockState, neighbor: BlockState, side: Direction): Boolean {
        val facing = state.getValue(FACING)
        return side.axis.isHorizontal && side.axis != facing.axis && neighbor.block is PoolAwningBlock &&
            neighbor.getValue(FACING) == facing && retracted(state) == retracted(neighbor)
    }

    override fun propagatesSkylightDown(state: BlockState, level: BlockGetter, pos: BlockPos): Boolean =
        retracted(state) && !state.getValue(WATERLOGGED)

    override fun getLightBlock(state: BlockState, level: BlockGetter, pos: BlockPos): Int =
        if (retracted(state)) super.getLightBlock(state, level, pos) else 5

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
        (if (retracted(state)) ROLL else SHADE).getValue(state.getValue(FACING))

    companion object {
        private val CODEC = simpleCodec(::PoolAwningBlock)
        val ROLLED: BooleanProperty = BooleanProperty.create("rolled")
        private val ROLL = Direction.Plane.HORIZONTAL.associateWith { section(it, 11.0, 16.0, 5.0, 11.0) }
        private val SHADE = Direction.Plane.HORIZONTAL.associateWith {
            Shapes.or(section(it, .0, 3.0, 1.0, 7.0), section(it, 3.0, 8.0, 4.0, 9.0),
                section(it, 8.0, 13.0, 6.0, 10.0), section(it, 13.0, 16.0, 7.0, 11.0))
        }

        /** Full-width strip at the given distances from the valance. */
        private fun section(facing: Direction, front: Double, back: Double, bottom: Double, top: Double) = when (facing) {
            Direction.NORTH -> box(.0, bottom, front, 16.0, top, back)
            Direction.SOUTH -> box(.0, bottom, 16.0 - back, 16.0, top, 16.0 - front)
            Direction.WEST -> box(front, bottom, .0, back, top, 16.0)
            Direction.EAST -> box(16.0 - back, bottom, .0, 16.0 - front, top, 16.0)
            else -> error("Awning faces must be horizontal")
        }
    }
}
