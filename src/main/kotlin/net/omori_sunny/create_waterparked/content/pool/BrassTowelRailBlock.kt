package net.omori_sunny.create_waterparked.content.pool

import net.createmod.catnip.math.VoxelShaper
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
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
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.gameevent.GameEvent
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.VoxelShape

/** A foldable towel and a central bracket. No inventory is stored in the rail. */
internal class BrassTowelRailBlock(properties: Properties) : TerraceFixtureBlock(properties) {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(FOLDED, false)
            .setValue(WATERLOGGED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING, FOLDED, WATERLOGGED)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        val state = placementState(context)
        for (toward in context.nearestLookingDirections) {
            if (!toward.axis.isHorizontal) continue
            val mounted = state.setValue(FACING, toward.opposite)
            if (mounted.canSurvive(context.level, context.clickedPos)) return mounted
        }
        return null
    }

    override fun canSurvive(state: BlockState, level: LevelReader, pos: BlockPos): Boolean {
        val front = state.getValue(FACING)
        val wall = pos.relative(front.opposite)
        val support = level.getBlockState(wall)
        return support.block is ChangingPartitionBlock || support.isFaceSturdy(level, wall, front)
    }

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState =
        if (side == state.getValue(FACING).opposite && !canSurvive(state, level, pos)) Blocks.AIR.defaultBlockState()
        else super.updateShape(state, side, neighbor, level, pos, neighborPos)

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player,
                                hit: BlockHitResult): InteractionResult {
        if (!player.mainHandItem.isEmpty || player.isSpectator || !player.mayBuild() || !level.mayInteract(player, pos))
            return InteractionResult.PASS
        if (level is ServerLevel && level.getBlockState(pos) === state && level.setBlockAndUpdate(pos, state.cycle(FOLDED))) {
            level.playSound(null, pos, SoundEvents.WOOL_PLACE, SoundSource.BLOCKS, .65f, 1.1f)
            level.gameEvent(player, GameEvent.BLOCK_CHANGE, pos)
        }
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction) = state.cycle(FOLDED)
    override fun rotate(state: BlockState, rotation: Rotation): BlockState =
        state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

    override fun mirror(state: BlockState, mirror: Mirror): BlockState =
        state.setValue(FACING, mirror.mirror(state.getValue(FACING)))

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
        (if (state.getValue(FOLDED)) SHORT else LONG)[state.getValue(FACING)]

    companion object {
        private val CODEC = simpleCodec(::BrassTowelRailBlock)
        val FOLDED: BooleanProperty = BooleanProperty.create("folded")
        private val LONG = VoxelShaper.forHorizontal(box(1.0, 1.0, 11.0, 15.0, 14.0, 16.0), Direction.NORTH)
        private val SHORT = VoxelShaper.forHorizontal(box(1.0, 7.0, 10.0, 15.0, 14.0, 16.0), Direction.NORTH)
    }
}
