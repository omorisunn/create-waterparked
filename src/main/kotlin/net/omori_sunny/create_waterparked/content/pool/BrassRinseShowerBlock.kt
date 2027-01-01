package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.api.schematic.state.SchematicStateFilter
import net.createmod.catnip.math.VoxelShaper
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.RandomSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityTicker
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.block.state.properties.IntegerProperty
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.BooleanOp
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.neoforged.neoforge.common.util.FakePlayer
import net.omori_sunny.create_waterparked.content.registry.ModBlockEntities
import net.omori_sunny.create_waterparked.feedback.ParkFeedback
import net.omori_sunny.create_waterparked.game.loadedNeighborSignal

/** Overhead, wall-mounted fixture. The pipe sits above the head, never in the walking space. */
internal class BrassRinseShowerBlock(properties: Properties) : TerraceFixtureBlock(properties), EntityBlock, SchematicStateFilter {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(POWERED, false)
            .setValue(WATERLOGGED, false).setValue(SPRAYING, false).setValue(RINSES, 0))
    }

    override fun filterStates(existing: BlockEntity?, requested: BlockState): BlockState =
        if (existing is BrassRinseShowerBlockEntity && !existing.dry) existing.blockState
        else requested.setValue(RINSES, 0).setValue(SPRAYING, false).setValue(POWERED, false)

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING, POWERED, WATERLOGGED, SPRAYING, RINSES)
    }

    override fun newBlockEntity(pos: BlockPos, state: BlockState) = BrassRinseShowerBlockEntity(pos, state)

    private fun tank(level: Level, pos: BlockPos) = level.getBlockEntity(pos) as? BrassRinseShowerBlockEntity

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        val world = context.level
        val powered = if (world is ServerLevel) world.loadedNeighborSignal(context.clickedPos) == true
            else world.hasNeighborSignal(context.clickedPos)
        val state = placementState(context).setValue(POWERED, powered)
        for (toward in context.nearestLookingDirections) {
            if (!toward.axis.isHorizontal) continue
            val mounted = state.setValue(FACING, toward.opposite)
            if (mounted.canSurvive(context.level, context.clickedPos)) return mounted
        }
        return null
    }

    override fun canSurvive(state: BlockState, level: LevelReader, pos: BlockPos): Boolean {
        val face = state.getValue(FACING)
        val wall = pos.relative(face.opposite)
        val support = level.getBlockState(wall)
        return support.block is ChangingPartitionBlock || support.isFaceSturdy(level, wall, face)
    }

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState =
        if (side == state.getValue(FACING).opposite && !canSurvive(state, level, pos)) Blocks.AIR.defaultBlockState()
        else super.updateShape(state, side, neighbor, level, pos, neighborPos)

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) =
        HEAD[state.getValue(FACING)]

    override fun rotate(state: BlockState, rotation: Rotation): BlockState =
        state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

    override fun mirror(state: BlockState, mirror: Mirror): BlockState =
        state.setValue(FACING, mirror.mirror(state.getValue(FACING)))

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction) =
        rotate(state, Rotation.CLOCKWISE_90)

    private fun permitted(player: Player?, level: Level, pos: BlockPos) = player != null && player.isAlive &&
        !player.isSpectator && player !is FakePlayer && level.mayInteract(player, pos)

    override fun onWrenched(state: BlockState, context: UseOnContext): InteractionResult {
        if (!permitted(context.player, context.level, context.clickedPos) || context.player?.mayBuild() != true ||
            !getRotatedBlockState(state, context.clickedFace).canSurvive(context.level, context.clickedPos))
            return InteractionResult.FAIL
        return super.onWrenched(state, context)
    }

    override fun onSneakWrenched(state: BlockState, context: UseOnContext): InteractionResult {
        val player = context.player ?: return InteractionResult.PASS
        if (!permitted(player, context.level, context.clickedPos) || !player.mayBuild()) return InteractionResult.FAIL
        if (context.level.isClientSide) return InteractionResult.SUCCESS
        if (tank(context.level, context.clickedPos)?.dry != true) {
            ParkFeedback.error(player)
            return InteractionResult.CONSUME
        }
        return super.onSneakWrenched(state, context)
    }

    private fun bucket(stack: ItemStack) = stack.`is`(Items.BUCKET) || stack.`is`(Items.WATER_BUCKET)

    override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player,
                           hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult {
        if (!bucket(stack)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
        if (!permitted(player, level, pos) || !player.mayBuild()) return ItemInteractionResult.FAIL
        if (level is ServerLevel) {
            val shower = tank(level, pos) ?: return ItemInteractionResult.FAIL
            val failure = shower.exchange(level, player, hand, stack)
            if (failure != null && failure != "plain_bucket") ParkFeedback.error(player)
        }
        // Consume unsuccessful exchanges too, or the bucket may place a source beside the fixture.
        return ItemInteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player,
                                hit: BlockHitResult): InteractionResult {
        if (!player.mainHandItem.isEmpty || bucket(player.offhandItem)) return InteractionResult.PASS
        if (!permitted(player, level, pos)) return InteractionResult.FAIL
        if (level is ServerLevel && tank(level, pos)?.start(level) != null) ParkFeedback.error(player)
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun hasAnalogOutputSignal(state: BlockState) = true
    override fun getAnalogOutputSignal(state: BlockState, level: Level, pos: BlockPos) = tank(level, pos)?.signal ?: 0

    override fun neighborChanged(state: BlockState, level: Level, pos: BlockPos, block: Block, from: BlockPos,
                                 moving: Boolean) {
        if (level is ServerLevel) tank(level, pos)?.samplePower(level, level.loadedNeighborSignal(pos))
    }

    override fun tick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        tank(level, pos)?.tick(level)
    }

    /** Only a clear, dry column is usable. A wall or trapdoor cannot transmit a rinse. */
    fun clearBelow(level: ServerLevel, pos: BlockPos, state: BlockState): Boolean {
        if (state.getValue(WATERLOGGED) || pos.y - 2 < level.minBuildHeight) return false
        for (distance in 1..2) {
            val at = pos.below(distance)
            val below = level.getBlockState(at)
            if (!below.fluidState.isEmpty || Shapes.joinIsNotEmpty(
                    below.getCollisionShape(level, at), COLUMN, BooleanOp.AND)) return false
        }
        return true
    }

    override fun <T : BlockEntity> getTicker(
        level: Level, state: BlockState, type: BlockEntityType<T>
    ): BlockEntityTicker<T>? {
        if (!level.isClientSide || !state.getValue(SPRAYING) || type !== ModBlockEntities.BRASS_RINSE_SHOWER_BE)
            return null
        return BlockEntityTicker { world, at, current, _ ->
            if (current.getValue(SPRAYING)) RinseSpray.droplets(world, at)
        }
    }

    companion object {
        private val CODEC = simpleCodec(::BrassRinseShowerBlock)
        val SPRAYING: BooleanProperty = BooleanProperty.create("spraying")
        val RINSES: IntegerProperty = IntegerProperty.create("rinses", 0, RinseMeter.CAPACITY / RinseMeter.DOSE)
        private val HEAD = VoxelShaper.forHorizontal(Shapes.or(
            box(2.0, 6.0, 2.0, 14.0, 13.0, 14.0),
            box(3.0, 5.0, 3.0, 13.0, 6.0, 13.0),
            box(4.0, 13.0, 4.0, 12.0, 16.0, 12.0),
            box(4.0, 2.0, 14.0, 12.0, 15.0, 16.0)
        ), Direction.NORTH)
        private val COLUMN = box(4.0, .0, 4.0, 12.0, 16.0, 12.0)
    }
}
