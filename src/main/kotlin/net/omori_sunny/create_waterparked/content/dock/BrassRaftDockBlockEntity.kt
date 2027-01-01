package net.omori_sunny.create_waterparked.content.dock

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.GameRules
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.gameevent.GameEvent
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent
import net.neoforged.neoforge.items.IItemHandler
import net.omori_sunny.create_waterparked.content.dock.BrassRaftDockBlock.Companion.STOCK
import net.omori_sunny.create_waterparked.content.pool.ParkHolderBlockEntity
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Item
import net.omori_sunny.create_waterparked.content.raft.dropPackedBoat
import net.omori_sunny.create_waterparked.content.registry.ModBlockEntities
import net.omori_sunny.create_waterparked.content.registry.ModItems

/** No idle ticker. The rack holds one real stack, including the name and colour of the boat. */
internal class BrassRaftDockBlockEntity(pos: BlockPos, state: BlockState) :
    ParkHolderBlockEntity(ModBlockEntities.BRASS_RAFT_DOCK_BE, pos, state, RAFT) {
    private var launching = false
    private var unloaded = false
    private val input = Port(true, false)
    private val output = Port(false, true)
    private val both = Port(true, true)
    var signalKnown = false

    override fun acceptsOne(stack: ItemStack) = stack.count == 1 && accepts(stack)

    override fun onChunkUnloaded() {
        // A cached hopper handle can outlive the chunk's last save.
        unloaded = true
        signalKnown = false
        super.onChunkUnloaded()
    }

    override fun onLoad() {
        unloaded = false
        signalKnown = false
        super.onLoad()
    }

    private fun attached(world: ServerLevel) =
        !unloaded && !isRemoved && world.isLoaded(blockPos) && world.getBlockEntity(blockPos) === this

    private fun available(): Boolean {
        val world = level as? ServerLevel ?: return false
        return !launching && attached(world)
    }

    fun refresh() {
        val world = level as? ServerLevel ?: return
        if (!available()) return
        val state = world.getBlockState(blockPos)
        if (state.block !is BrassRaftDockBlock) return
        val label = when {
            !occupied -> DockStock.EMPTY
            stored.`is`(ModItems.INFLATABLE_BOAT_2X2) -> DockStock.CREW
            else -> DockStock.TANDEM
        }
        if (state.getValue(STOCK) == label) return
        world.setBlock(blockPos, state.setValue(STOCK, label), Block.UPDATE_CLIENTS)
        world.updateNeighbourForOutputSignal(blockPos, state.block)
    }

    fun stow(stack: ItemStack, player: Player): Boolean {
        if (occupied || !accepts(stack) || !available()) return false
        insertCopy(stack)
        stack.consume(1, player)
        refresh()
        return true
    }

    fun collect(player: Player): Boolean {
        if (!occupied || !player.mainHandItem.isEmpty || !available()) return false
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, take())
        refresh()
        return true
    }

    fun launch(player: Player? = null): Boolean = deploy(player) is LaunchLane.Clear

    fun deploy(player: Player?): LaunchLane.Result {
        val world = level as? ServerLevel ?: return LaunchLane.Blocked(LaunchLane.Issue.BLOCKED)
        if (!occupied || !available()) return LaunchLane.Blocked(LaunchLane.Issue.BLOCKED)
        val facing = world.getBlockState(blockPos).getValue(FACING)
        val lane = LaunchLane.inspect(world, blockPos, facing, player)
        if (lane !is LaunchLane.Clear) return lane
        if (!available() || !occupied || world.getBlockState(blockPos).getValue(FACING) != facing)
            return LaunchLane.Blocked(LaunchLane.Issue.BLOCKED)
        val at = lane.spawn

        // EntityJoinLevelEvent can veto deployment or remove this block. Reserve the only boat
        // before that callback and make stale or reentrant capabilities inert until it returns.
        launching = true
        val stack = take()
        var added = false
        try {
            added = (stack.item as InflatableBoat1x2Item).deploy(world, stack, at, facing.toYRot())
        } finally {
            launching = false
            if (!added) {
                if (attached(world)) insert(stack)
                else drop(world, stack)
            }
            refresh()
        }
        if (added) {
            world.playSound(null, blockPos, SoundEvents.PLAYER_SPLASH, SoundSource.BLOCKS, .7f, 1.0f)
            world.gameEvent(player, GameEvent.ENTITY_PLACE, at)
        }
        return if (added) lane else LaunchLane.Blocked(LaunchLane.Issue.BLOCKED)
    }

    fun spill(world: ServerLevel) {
        val stack = take()
        if (!stack.isEmpty) drop(world, stack)
    }

    private fun drop(world: ServerLevel, stack: ItemStack) {
        if (world.gameRules.getBoolean(GameRules.RULE_DOBLOCKDROPS))
            dropPackedBoat(world, Vec3.atCenterOf(blockPos), stack)
    }

    /** Top and sides load a boat. Only the bottom and unsided automation may remove one. */
    private inner class Port(private val load: Boolean, private val unload: Boolean) : IItemHandler {
        override fun getSlots() = 1
        override fun getSlotLimit(slot: Int) = if (slot == 0) 1 else 0
        override fun getStackInSlot(slot: Int) = if (slot == 0 && occupied && available()) stored.copy() else ItemStack.EMPTY
        override fun isItemValid(slot: Int, stack: ItemStack) = slot == 0 && load && accepts(stack) && available()

        override fun insertItem(slot: Int, stack: ItemStack, simulate: Boolean): ItemStack {
            if (occupied || !isItemValid(slot, stack)) return stack
            if (!simulate) {
                insertCopy(stack)
                refresh()
            }
            return if (stack.count == 1) ItemStack.EMPTY else stack.copyWithCount(stack.count - 1)
        }

        override fun extractItem(slot: Int, amount: Int, simulate: Boolean): ItemStack {
            if (slot != 0 || amount <= 0 || !unload || !occupied || !available()) return ItemStack.EMPTY
            return if (simulate) stored.copy() else take().also { refresh() }
        }
    }

    companion object {
        private const val RAFT = "ParkedRaft"
        fun accepts(stack: ItemStack) = stack.count in 1..stack.maxStackSize &&
            (stack.`is`(ModItems.INFLATABLE_BOAT_1X2) || stack.`is`(ModItems.INFLATABLE_BOAT_2X2))

        fun registerSchematicProcessor() =
            ParkHolderBlockEntity.stripFromSchematics(ModBlockEntities.BRASS_RAFT_DOCK_BE, RAFT)

        fun registerCapabilities(event: RegisterCapabilitiesEvent) {
            event.registerBlockEntity<IItemHandler, Direction?, BrassRaftDockBlockEntity>(
                Capabilities.ItemHandler.BLOCK, ModBlockEntities.BRASS_RAFT_DOCK_BE
            ) { dock, side ->
                when (side) {
                    Direction.DOWN -> dock.output
                    null -> dock.both
                    else -> dock.input
                }
            }
        }
    }
}
