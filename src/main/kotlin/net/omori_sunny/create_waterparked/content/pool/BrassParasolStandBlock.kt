package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.api.schematic.state.SchematicStateFilter
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.RandomSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.DyeItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.level.gameevent.GameEvent
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.neoforged.neoforge.common.util.FakePlayer
import net.omori_sunny.create_waterparked.content.pool.ParasolLayout.MODE
import net.omori_sunny.create_waterparked.content.pool.ParasolLayout.TRIM
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.feedback.ParkFeedback
import net.omori_sunny.create_waterparked.game.loadedNeighborSignal

internal class BrassParasolStandBlock(properties: Properties) :
    TerraceFixtureBlock(properties), EntityBlock, SchematicStateFilter {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(MODE, ParasolMode.EMPTY)
            .setValue(TRIM, ParasolTrim.CYAN).setValue(WATERLOGGED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(MODE, TRIM, WATERLOGGED)
    }

    override fun newBlockEntity(pos: BlockPos, state: BlockState) = BrassParasolStandBlockEntity(pos, state)

    override fun filterStates(existing: BlockEntity?, requested: BlockState): BlockState =
        if (existing is BrassParasolStandBlockEntity && existing.occupied) existing.blockState
        else requested.setValue(MODE, ParasolMode.EMPTY)

    override fun getStateForPlacement(context: BlockPlaceContext) =
        placementState(context).takeIf { it.canSurvive(context.level, context.clickedPos) }

    override fun canSurvive(state: BlockState, level: LevelReader, pos: BlockPos): Boolean {
        val deck = pos.below()
        return level.getBlockState(deck).isFaceSturdy(level, deck, Direction.UP)
    }

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState =
        if (side == Direction.DOWN && !state.canSurvive(level, pos)) Blocks.AIR.defaultBlockState()
        else super.updateShape(state, side, neighbor, level, pos, neighborPos)

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) = FOOT

    private fun holder(level: Level, pos: BlockPos) = level.getBlockEntity(pos) as? BrassParasolStandBlockEntity

    private fun permitted(level: Level, pos: BlockPos, player: Player) =
        player.isAlive && !player.isSpectator && player !is FakePlayer && player.mayBuild() &&
            player.level() === level && level.mayInteract(player, pos)

    private fun feedback(level: ServerLevel, pos: BlockPos, player: Player?, reason: String?) {
        if (reason != null) {
            if (player != null && (reason == "blocked" || reason == "bounds" || reason == "occupied"))
                ParkFeedback.error(player)
            return
        }
        level.playSound(null, pos, SoundEvents.WOOL_PLACE, SoundSource.BLOCKS, .75f, 1.15f)
        level.gameEvent(player, GameEvent.BLOCK_CHANGE, pos)
    }

    override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player,
                           hand: InteractionHand, hit: BlockHitResult) = applyHeld(stack, state, level, pos, player, hand)

    fun applyHeld(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player,
                  hand: InteractionHand): ItemInteractionResult {
        val dye = (stack.item as? DyeItem)?.dyeColor
        val mounting = stack.`is`(ModItems.SUN_PARASOL)
        if (!mounting && dye == null) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
        if (player.getItemInHand(hand) !== stack || !permitted(level, pos, player)) return ItemInteractionResult.FAIL
        if (level is ServerLevel) {
            val be = holder(level, pos) ?: return ItemInteractionResult.FAIL
            val trim = ParasolTrim.entries.firstOrNull { it.dye == dye }
            val reason = when {
                mounting && (be.occupied || state.getValue(MODE) != ParasolMode.EMPTY) -> "occupied"
                mounting && !BrassParasolStandBlockEntity.accepts(stack) -> "single"
                mounting -> ParasolLayout.change(level, pos, state, state.setValue(MODE, ParasolMode.FOLDED), player)
                    .also { if (it == null) be.insert(stack) }
                trim == null -> "dyes"
                trim == state.getValue(TRIM) -> return ItemInteractionResult.CONSUME
                else -> ParasolLayout.change(level, pos, state, state.setValue(TRIM, trim), player)
                    .also { if (it == null) stack.consume(1, player) }
            }
            feedback(level, pos, player, reason)
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult) =
        control(state, level, pos, player)

    fun control(state: BlockState, level: Level, pos: BlockPos, player: Player): InteractionResult {
        if (!player.mainHandItem.isEmpty || !player.offhandItem.isEmpty) return InteractionResult.PASS
        if (!permitted(level, pos, player)) return InteractionResult.FAIL
        if (level !is ServerLevel) return InteractionResult.SUCCESS
        val be = holder(level, pos) ?: return InteractionResult.FAIL
        val mode = state.getValue(MODE)
        val reason = when {
            !be.occupied -> "mount"
            player.isShiftKeyDown -> ParasolLayout.change(level, pos, state, state.setValue(MODE, ParasolMode.EMPTY), player)
                .also { if (it == null) player.setItemInHand(InteractionHand.MAIN_HAND, be.take()) }
            mode == ParasolMode.OPEN -> fold(level, pos, state, ParasolMode.FOLDED, player)
            else -> when (level.loadedNeighborSignal(pos)) {
                true -> "powered"
                null -> "bounds"
                false -> fold(level, pos, state, ParasolMode.OPEN, player)
            }
        }
        feedback(level, pos, player, reason)
        return InteractionResult.CONSUME
    }

    private fun fold(level: ServerLevel, pos: BlockPos, state: BlockState, mode: ParasolMode, player: Player?) =
        ParasolLayout.change(level, pos, state, state.setValue(MODE, mode), player)

    override fun neighborChanged(state: BlockState, level: Level, pos: BlockPos, block: Block, from: BlockPos,
                                 moving: Boolean) {
        val mode = state.getValue(MODE)
        if (level is ServerLevel && (mode == ParasolMode.OPEN || mode == ParasolMode.PAUSED))
            level.scheduleTick(pos, this, 1)
    }

    override fun tick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        val be = holder(level, pos) ?: return
        val mode = state.getValue(MODE)
        if (mode == ParasolMode.EMPTY && !be.occupied) return
        if (!be.occupied || mode == ParasolMode.EMPTY || !ParasolLayout.centerIntact(level, pos, mode)) {
            // Losing the mast releases the real item once. A copied state has nothing to release.
            ParasolLayout.clear(level, pos)
            level.setBlock(pos, state.setValue(MODE, ParasolMode.EMPTY), ParasolLayout.FLAGS)
            if (be.occupied) popResource(level, pos, be.take())
            return
        }
        val next = when {
            mode == ParasolMode.OPEN && !ParasolLayout.complete(level, pos, mode) -> ParasolMode.FOLDED
            mode == ParasolMode.OPEN && level.loadedNeighborSignal(pos) == true -> ParasolMode.PAUSED
            mode == ParasolMode.PAUSED && level.loadedNeighborSignal(pos) == false -> ParasolMode.OPEN
            else -> return
        }
        // If a lamp or visitor now occupies the opening, stay folded until the next manual attempt.
        if (fold(level, pos, state, next, null) == null) feedback(level, pos, null, null)
        else if (next == ParasolMode.OPEN) fold(level, pos, state, ParasolMode.FOLDED, null)
    }

    override fun onWrenched(state: BlockState, context: UseOnContext) = InteractionResult.PASS

    override fun onSneakWrenched(state: BlockState, context: UseOnContext): InteractionResult {
        val player = context.player ?: return InteractionResult.PASS
        val level = context.level
        if (!permitted(level, context.clickedPos, player)) return InteractionResult.FAIL
        if (level is ServerLevel && holder(level, context.clickedPos)?.occupied != false) {
            feedback(level, context.clickedPos, player, "occupied")
            return InteractionResult.CONSUME
        }
        return super.onSneakWrenched(state, context)
    }

    override fun onRemove(state: BlockState, level: Level, pos: BlockPos, replacement: BlockState, moving: Boolean) {
        if (level is ServerLevel && !replacement.`is`(this)) {
            val item = holder(level, pos)?.take() ?: ItemStack.EMPTY
            ParasolLayout.clear(level, pos)
            if (!item.isEmpty) popResource(level, pos, item)
        }
        super.onRemove(state, level, pos, replacement, moving)
    }

    companion object {
        private val CODEC = simpleCodec(::BrassParasolStandBlock)
        private val FOOT = Shapes.or(box(1.0, .0, 1.0, 15.0, 3.0, 15.0),
            box(5.0, 3.0, 5.0, 11.0, 6.0, 11.0), box(6.5, 6.0, 6.5, 9.5, 16.0, 9.5))
    }
}
