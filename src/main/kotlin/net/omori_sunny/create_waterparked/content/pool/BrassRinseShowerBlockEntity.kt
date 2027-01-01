package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation
import com.simibubi.create.api.schematic.nbt.PartialSafeNBT
import net.createmod.catnip.nbt.NBTProcessors
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.level.material.Fluids
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction
import net.omori_sunny.create_waterparked.content.pool.RinseMeter.Companion.BUCKET
import net.omori_sunny.create_waterparked.content.pool.RinseMeter.Companion.CAPACITY
import net.omori_sunny.create_waterparked.content.pool.RinseMeter.Companion.INTERVAL
import net.omori_sunny.create_waterparked.content.registry.ModBlockEntities
import net.omori_sunny.create_waterparked.game.loadedNeighborSignal

/** One water balance shared by the top pipe, buckets, comparator and prepaid timer. No idle ticker. */
internal class BrassRinseShowerBlockEntity(pos: BlockPos, state: BlockState) :
    BlockEntity(ModBlockEntities.BRASS_RINSE_SHOWER_BE, pos, state), PartialSafeNBT, IHaveGoggleInformation {
    private val meter = RinseMeter()
    private var sent = -1
    private var checkPower = true
    private var signalKnown = true
    private var unloaded = false
    val signal get() = meter.signal
    val dry get() = meter.water == 0 && meter.stopTick == 0L

    // A pipe may retain its old capability until its next network update.
    private fun connected(): Boolean {
        val world = level ?: return false
        return !unloaded && !isRemoved && world.isLoaded(blockPos) && world.getBlockEntity(blockPos) === this
    }

    private val pipe = object : IFluidHandler {
        override fun getTanks() = 1
        override fun getTankCapacity(tank: Int) = if (tank == 0) CAPACITY else 0
        override fun getFluidInTank(tank: Int) =
            if (tank == 0 && meter.water > 0 && connected()) FluidStack(Fluids.WATER, meter.water) else FluidStack.EMPTY

        override fun isFluidValid(tank: Int, stack: FluidStack) = tank == 0 && !stack.isEmpty &&
            FluidStack.isSameFluidSameComponents(stack, PLAIN_WATER)

        override fun fill(resource: FluidStack, action: FluidAction): Int {
            if (meter.water == CAPACITY || level !is ServerLevel || !isFluidValid(0, resource) || !connected()) return 0
            val before = signal
            val moved = meter.fill(resource.amount, action.execute())
            if (moved > 0 && action.execute()) changed(before)
            return moved
        }

        override fun drain(resource: FluidStack, action: FluidAction) =
            if (isFluidValid(0, resource)) drain(resource.amount, action) else FluidStack.EMPTY

        override fun drain(maxDrain: Int, action: FluidAction): FluidStack {
            if (maxDrain <= 0 || meter.water == 0 || level !is ServerLevel || !connected()) return FluidStack.EMPTY
            val before = signal
            val moved = meter.drain(maxDrain, action.execute())
            if (moved == 0) return FluidStack.EMPTY
            if (action.execute()) changed(before)
            return FluidStack(Fluids.WATER, moved)
        }
    }

    private fun changed(previousSignal: Int) {
        val world = level as? ServerLevel ?: return
        world.blockEntityChanged(blockPos)
        if (previousSignal != signal) world.updateNeighbourForOutputSignal(blockPos, blockState.block)
        // Coalesce frequent pipe writes into a single gauge update.
        world.scheduleTick(blockPos, blockState.block, INTERVAL)
    }

    /** No mutations until the full transfer and the result's inventory slot are known to fit. */
    fun exchange(world: ServerLevel, player: Player, hand: InteractionHand, stack: ItemStack): String? {
        if (!connected() || player.getItemInHand(hand) !== stack || stack.count !in 1..stack.maxStackSize ||
            !stack.componentsPatch.isEmpty) return "plain_bucket"
        val adding = stack.`is`(Items.WATER_BUCKET)
        if (adding && meter.fill(BUCKET, false) != BUCKET) return "full"
        if (!adding && (!stack.`is`(Items.BUCKET) || meter.drain(BUCKET, false) != BUCKET)) return "low"

        val before = signal
        if (!adding || !player.hasInfiniteMaterials()) {
            val result = ItemStack(if (adding) Items.BUCKET else Items.WATER_BUCKET)
            if (stack.count == 1) {
                player.setItemInHand(hand, result)
            } else {
                val slot = player.inventory.freeSlot
                if (slot < 0) return "inventory"
                player.inventory.setItem(slot, result)
                stack.shrink(1)
            }
        }
        if (adding) meter.fill(BUCKET, true) else meter.drain(BUCKET, true)
        changed(before)
        publish(world, meter.remaining(world.gameTime) > 0)
        world.playSound(null, blockPos, if (adding) SoundEvents.BUCKET_EMPTY else SoundEvents.BUCKET_FILL,
            SoundSource.BLOCKS, .8f, 1f)
        return null
    }

    fun start(world: ServerLevel): String? {
        if (world !== level || !connected()) return "blocked"
        if (meter.remaining(world.gameTime) > 0) return null
        val shower = blockState.block as BrassRinseShowerBlock
        if (!shower.clearBelow(world, blockPos, blockState)) return "blocked"
        val before = signal
        if (!meter.start(world.gameTime)) return "dry"
        changed(before)
        world.playSound(null, blockPos, SoundEvents.BUBBLE_COLUMN_UPWARDS_INSIDE, SoundSource.BLOCKS, .5f, 1.3f)
        tick(world)
        return null
    }

    /** Missing chunks and restored high signals must never consume a dose. */
    fun samplePower(world: ServerLevel, powered: Boolean?, allowStart: Boolean = true) {
        if (world !== level || !connected()) return
        val rising = allowStart && signalKnown && powered == true
        signalKnown = powered != null
        checkPower = false
        if (powered == null || blockState.getValue(POWERED) == powered) return
        if (world.setBlock(blockPos, blockState.setValue(POWERED, powered), Block.UPDATE_CLIENTS) && rising)
            start(world)
    }

    fun tick(world: ServerLevel) {
        if (world !== level || !connected()) return
        val shower = blockState.block as BrassRinseShowerBlock
        if (checkPower) samplePower(world, world.loadedNeighborSignal(blockPos), allowStart = false)
        val left = meter.remaining(world.gameTime)
        if (left == 0 || !shower.clearBelow(world, blockPos, blockState)) {
            if (meter.stopTick != 0L) {
                meter.stop()
                world.blockEntityChanged(blockPos)
            }
            publish(world, false)
            return
        }
        publish(world, true)
        val phase = left % INTERVAL
        if (phase == 0) RinseSpray.apply(world, blockPos, meter)
        world.scheduleTick(blockPos, shower, if (phase == 0) INTERVAL else phase)
    }

    private fun publish(world: ServerLevel, running: Boolean) {
        val state = blockState
        val display = state.setValue(BrassRinseShowerBlock.RINSES, meter.rinses)
            .setValue(BrassRinseShowerBlock.SPRAYING, running)
        if (display != state) world.setBlock(blockPos, display, Block.UPDATE_CLIENTS)
        else if (sent != meter.water) world.sendBlockUpdated(blockPos, state, state, Block.UPDATE_CLIENTS)
        sent = meter.water
    }

    override fun onChunkUnloaded() {
        unloaded = true
        signalKnown = false
        super.onChunkUnloaded()
    }

    override fun onLoad() {
        unloaded = false
        super.onLoad()
        val world = level as? ServerLevel ?: return
        checkPower = true
        // Imported active/gauge states are visual hints only. Always reconcile against saved water.
        world.scheduleTick(blockPos, blockState.block, 1)
    }

    override fun addToGoggleTooltip(tooltip: MutableList<Component>, isPlayerSneaking: Boolean): Boolean {
        containedFluidTooltip(tooltip, isPlayerSneaking, pipe)
        tooltip.add(Component.translatable("${blockState.block.descriptionId}.remaining", meter.rinses))
        return true
    }

    override fun saveAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.saveAdditional(tag, registries)
        tag.putInt(WATER, meter.water)
        if (meter.stopTick > 0) {
            tag.putLong(END, meter.stopTick)
            if (meter.caughtThrough != 0) tag.putInt(CAUGHT, meter.caughtThrough)
        }
    }

    override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.loadAdditional(tag, registries)
        // Empty saves and packets record zero. A stripped schematic carries neither value.
        // Retain an existing tank and rinse timer when the printer reuses the block entity.
        if (tag.contains(WATER) || tag.contains(END)) {
            meter.restore(tag.getInt(WATER), tag.getLong(END), tag.getInt(CAUGHT))
            signalKnown = false
            checkPower = true
        }
    }

    override fun onlyOpCanSetNbt() = true
    override fun saveToItem(stack: ItemStack, registries: HolderLookup.Provider) {
        BlockItem.setBlockEntityData(stack, type, saveCustomOnly(registries).also(::stripContents))
        stack.applyComponents(collectComponents())
    }

    override fun writeSafe(tag: CompoundTag, registries: HolderLookup.Provider) = stripContents(tag)
    override fun getUpdatePacket() = ClientboundBlockEntityDataPacket.create(this)
    override fun getUpdateTag(registries: HolderLookup.Provider) = CompoundTag().also { it.putInt(WATER, meter.water) }

    companion object {
        private const val WATER = "WaterMb"
        private const val END = "RinseUntil"
        private const val CAUGHT = "CaughtSpray"
        private val PLAIN_WATER = FluidStack(Fluids.WATER, 1)

        private fun stripContents(tag: CompoundTag) {
            tag.remove(WATER)
            tag.remove(END)
            tag.remove(CAUGHT)
        }

        // PartialSafeNBT handles the cannon. Direct placement imports run Catnip's processor instead.
        fun registerSchematicProcessor() {
            NBTProcessors.addProcessor(ModBlockEntities.BRASS_RINSE_SHOWER_BE) { it.copy().also(::stripContents) }
        }

        fun registerCapabilities(event: RegisterCapabilitiesEvent) {
            event.registerBlockEntity<IFluidHandler, Direction?, BrassRinseShowerBlockEntity>(
                Capabilities.FluidHandler.BLOCK, ModBlockEntities.BRASS_RINSE_SHOWER_BE
            ) { tank, side -> if (side == Direction.UP) tank.pipe else null }
        }
    }
}
