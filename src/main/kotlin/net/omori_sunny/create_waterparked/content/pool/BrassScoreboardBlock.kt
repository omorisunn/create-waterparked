package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.content.equipment.wrench.IWrenchable
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.SimpleWaterloggedBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.omori_sunny.create_waterparked.content.park.describe
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.feedback.ParkFeedback

/** A short vertical search on a valid finish keeps the lane usable with or without a board. */
internal class BrassScoreboardBlock(properties: Properties) :
    HorizontalDirectionalBlock(properties), EntityBlock, SimpleWaterloggedBlock, IWrenchable {

    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(WATERLOGGED, false))
    }

    override fun newBlockEntity(pos: BlockPos, state: BlockState) = BrassScoreboardBlockEntity(pos, state)

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING, WATERLOGGED)
    }

    override fun getStateForPlacement(context: BlockPlaceContext) =
        defaultBlockState().setValue(FACING, context.horizontalDirection.opposite)
            .setValue(WATERLOGGED, context.level.getFluidState(context.clickedPos).type == Fluids.WATER)
            .takeIf { it.canSurvive(context.level, context.clickedPos) }

    override fun canSurvive(state: BlockState, level: LevelReader, pos: BlockPos) =
        canSupportCenter(level, pos.below(), Direction.UP)

    override fun mirror(state: BlockState, mirror: Mirror) = state.setValue(FACING, mirror.mirror(state.getValue(FACING)))

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState {
        if (state.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level))
        if (side == Direction.DOWN && !state.canSurvive(level, pos)) return Blocks.AIR.defaultBlockState()
        return state
    }

    override fun getFluidState(state: BlockState) =
        if (state.getValue(WATERLOGGED)) Fluids.WATER.getSource(false) else super.getFluidState(state)

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) =
        if (state.getValue(FACING).axis == Direction.Axis.Z) ALONG_X else ALONG_Z

    override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
        if (level is ServerLevel && placer is Player) board(level, pos)?.claim(placer)
    }

    override fun hasAnalogOutputSignal(state: BlockState) = true

    override fun getAnalogOutputSignal(state: BlockState, level: Level, pos: BlockPos) =
        (board(level, pos)?.card?.rows?.size ?: 0) * 5

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player,
                                hit: BlockHitResult): InteractionResult {
        if (!player.mainHandItem.isEmpty || !player.offhandItem.isEmpty) return InteractionResult.PASS
        if (level is ServerLevel) board(level, pos)?.card?.let { card ->
            val standings = Component.empty()
            card.describe().forEachIndexed { index, line ->
                if (index > 0) standings.append("\n")
                standings.append(line)
            }
            player.sendSystemMessage(standings)
        }
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player,
                           hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult {
        val brush = stack.`is`(Items.BRUSH)
        val blank = stack.`is`(ModItems.RACE_CARD) && !stack.has(ModDataComponents.RACE_CARD)
        if (!brush && !stack.`is`(Items.PAPER) && !blank) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
        if (player.isSpectator || !player.isAlive || !level.mayInteract(player, pos)) return ItemInteractionResult.FAIL
        if (level !is ServerLevel) return ItemInteractionResult.sidedSuccess(true)
        val board = board(level, pos) ?: return ItemInteractionResult.FAIL
        val card = board.card
        when {
            brush -> if (!board.clear(player)) ParkFeedback.error(player)
            card != null -> {
                val copy = ItemStack(ModItems.RACE_CARD)
                copy.set(ModDataComponents.RACE_CARD, card)
                if (!player.isCreative) stack.shrink(1)
                if (stack.isEmpty) player.setItemInHand(hand, copy)
                else player.inventory.placeItemBackInInventory(copy)
                level.playSound(null, pos, SoundEvents.BOOK_PAGE_TURN, SoundSource.BLOCKS, .6f, 1.2f)
            }
        }
        return ItemInteractionResult.sidedSuccess(false)
    }

    companion object {
        private val CODEC = simpleCodec(::BrassScoreboardBlock)
        private val ALONG_X = Shapes.or(
            box(.0, 2.0, 5.0, 16.0, 16.0, 11.0),
            box(1.0, .0, 4.0, 5.0, 2.0, 12.0), box(11.0, .0, 4.0, 15.0, 2.0, 12.0)
        )
        private val ALONG_Z = Shapes.or(
            box(5.0, 2.0, .0, 11.0, 16.0, 16.0),
            box(4.0, .0, 1.0, 12.0, 2.0, 5.0), box(4.0, .0, 11.0, 12.0, 2.0, 15.0)
        )

        private fun board(level: Level, pos: BlockPos) = level.getBlockEntity(pos) as? BrassScoreboardBlockEntity

        fun finish(level: ServerLevel, pad: BlockPos, facing: Direction, player: Player, length: Int, elapsed: Long) {
            val wall = pad.relative(facing.opposite)
            if (!level.isLoaded(wall)) return
            for (height in 1..4) {
                val pos = wall.above(height)
                if (level.isOutsideBuildHeight(pos)) break
                val state = level.getBlockState(pos)
                if (state.block !is BrassScoreboardBlock || state.getValue(FACING) != facing) continue
                board(level, pos)?.record(length, player.uuid, player.gameProfile.name, elapsed)
                return
            }
        }
    }
}
