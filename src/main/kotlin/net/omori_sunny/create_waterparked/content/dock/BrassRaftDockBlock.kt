package net.omori_sunny.create_waterparked.content.dock

import com.simibubi.create.api.schematic.state.SchematicStateFilter
import com.simibubi.create.content.equipment.wrench.IWrenchable
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.RandomSource
import net.minecraft.util.StringRepresentable
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.gameevent.GameEvent
import net.minecraft.world.phys.BlockHitResult
import net.neoforged.neoforge.common.util.FakePlayer
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Item
import net.omori_sunny.create_waterparked.feedback.ParkFeedback
import net.omori_sunny.create_waterparked.game.loadedNeighborSignal

internal enum class DockStock(private val id: String) : StringRepresentable {
    EMPTY("empty"), TANDEM("tandem"), CREW("crew");
    override fun getSerializedName() = id
}

internal class BrassRaftDockBlock(properties: Properties) :
    HorizontalDirectionalBlock(properties), EntityBlock, IWrenchable, SchematicStateFilter {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH)
            .setValue(POWERED, false).setValue(STOCK, DockStock.EMPTY))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING, STOCK, POWERED)
    }

    override fun getStateForPlacement(context: BlockPlaceContext) =
        defaultBlockState().setValue(FACING, context.horizontalDirection)
            .setValue(POWERED, (context.level as? ServerLevel)?.loadedNeighborSignal(context.clickedPos) == true)

    override fun newBlockEntity(pos: BlockPos, state: BlockState) = BrassRaftDockBlockEntity(pos, state)

    override fun filterStates(existing: BlockEntity?, requested: BlockState) =
        if (existing is BrassRaftDockBlockEntity && existing.occupied) existing.blockState
        else requested.setValue(STOCK, DockStock.EMPTY).setValue(POWERED, false)

    private fun dock(level: Level, pos: BlockPos) = level.getBlockEntity(pos) as? BrassRaftDockBlockEntity

    private fun permitted(level: Level, pos: BlockPos, player: Player) =
        player.isAlive && !player.isSpectator && player !is FakePlayer && player.mayBuild() &&
            player.level() === level && level.isLoaded(pos) && player.canInteractWithBlock(pos, .0) &&
            level.mayInteract(player, pos)

    private fun changed(world: ServerLevel, pos: BlockPos, player: Player) {
        world.playSound(null, pos, SoundEvents.BARREL_CLOSE, SoundSource.BLOCKS, .65f, 1.3f)
        world.gameEvent(player, GameEvent.BLOCK_CHANGE, pos)
    }

    private fun report(player: Player, lane: LaunchLane.Result) {
        if (lane is LaunchLane.Blocked && lane.issue != LaunchLane.Issue.BUSY) ParkFeedback.error(player)
    }

    override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos,
                           player: Player, hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult {
        val item = stack.item
        if (item !is BoatHookItem && item !is InflatableBoat1x2Item)
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
        if (stack !== player.getItemInHand(hand) || !permitted(level, pos, player)) return ItemInteractionResult.FAIL
        if (level is ServerLevel) {
            if (item is BoatHookItem) {
                if (player.cooldowns.isOnCooldown(item)) return ItemInteractionResult.FAIL
                report(player, LaunchLane.inspect(level, pos, state.getValue(FACING), player))
            } else {
                val rack = dock(level, pos) ?: return ItemInteractionResult.FAIL
                if (rack.stow(stack, player)) changed(level, pos, player)
                else ParkFeedback.error(player)
            }
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player,
                                hit: BlockHitResult): InteractionResult {
        if (!player.mainHandItem.isEmpty || !player.offhandItem.isEmpty) return InteractionResult.PASS
        if (!permitted(level, pos, player)) return InteractionResult.FAIL
        if (level !is ServerLevel) return InteractionResult.SUCCESS
        val rack = dock(level, pos) ?: return InteractionResult.FAIL
        if (!rack.occupied) return InteractionResult.CONSUME
        if (player.isShiftKeyDown) {
            if (rack.collect(player)) changed(level, pos, player)
        } else report(player, rack.deploy(player))
        return InteractionResult.CONSUME
    }

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, moving: Boolean) {
        super.onPlace(state, level, pos, oldState, moving)
        if (level is ServerLevel && !oldState.`is`(this)) {
            // Avoid writing a different state recursively while the chunk creates its entity.
            level.scheduleTick(pos, this, 1)
        }
    }

    override fun neighborChanged(state: BlockState, level: Level, pos: BlockPos, block: Block, from: BlockPos,
                                 moving: Boolean) {
        if (level is ServerLevel) samplePower(level, pos, true)
    }

    override fun tick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        // Synchronise after loading or a chunk boundary. A restored high input is not an edge.
        samplePower(level, pos, false)
        dock(level, pos)?.refresh()
    }

    private fun samplePower(level: ServerLevel, pos: BlockPos, allowLaunch: Boolean) {
        val rack = dock(level, pos) ?: return
        val power = level.loadedNeighborSignal(pos)
        if (power == null) {
            rack.signalKnown = false
            level.scheduleTick(pos, this, 20)
            return
        }
        val fire = allowLaunch && rack.signalKnown && power
        rack.signalKnown = true
        // A nested onPlace can install the new casing before the cached block-entity
        // state catches up. Preserve the world's current facing and stock.
        val current = level.getBlockState(pos)
        if (!current.`is`(this)) return
        if (current.getValue(POWERED) == power) return
        level.setBlock(pos, current.setValue(POWERED, power), UPDATE_CLIENTS)
        if (fire && rack.occupied) rack.launch()
    }

    override fun hasAnalogOutputSignal(state: BlockState) = true

    override fun getAnalogOutputSignal(state: BlockState, level: Level, pos: BlockPos) =
        if (dock(level, pos)?.occupied == true) 15 else 0

    override fun onWrenched(state: BlockState, context: UseOnContext): InteractionResult {
        val player = context.player ?: return InteractionResult.PASS
        val level = context.level
        val pos = context.clickedPos
        if (!permitted(level, pos, player)) return InteractionResult.FAIL
        if (level is ServerLevel) {
            level.setBlock(pos, state.setValue(FACING, state.getValue(FACING).clockWise), UPDATE_CLIENTS)
            changed(level, pos, player)
        }
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun onSneakWrenched(state: BlockState, context: UseOnContext): InteractionResult {
        val player = context.player ?: return InteractionResult.PASS
        val level = context.level
        val pos = context.clickedPos
        if (!permitted(level, pos, player)) return InteractionResult.FAIL
        if (level is ServerLevel && dock(level, pos)?.occupied != false) {
            ParkFeedback.error(player)
            return InteractionResult.CONSUME
        }
        return super.onSneakWrenched(state, context)
    }

    override fun onRemove(state: BlockState, level: Level, pos: BlockPos, replacement: BlockState, moving: Boolean) {
        if (level is ServerLevel && !replacement.`is`(this)) {
            dock(level, pos)?.spill(level)
            level.updateNeighbourForOutputSignal(pos, this)
        }
        super.onRemove(state, level, pos, replacement, moving)
    }

    companion object {
        private val CODEC = simpleCodec(::BrassRaftDockBlock)
        val STOCK: EnumProperty<DockStock> = EnumProperty.create("stock", DockStock::class.java)
    }
}
