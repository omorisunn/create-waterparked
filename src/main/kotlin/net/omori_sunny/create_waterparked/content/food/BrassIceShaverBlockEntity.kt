package net.omori_sunny.create_waterparked.content.food

import com.simibubi.create.content.kinetics.base.KineticBlockEntity
import net.createmod.catnip.nbt.NBTProcessors
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent
import net.neoforged.neoforge.items.IItemHandler
import net.omori_sunny.create_waterparked.content.food.BrassIceShaverBlock.Companion.TRAY
import net.omori_sunny.create_waterparked.content.food.ShaverSlot.*
import net.omori_sunny.create_waterparked.content.registry.ModBlockEntities
import net.omori_sunny.create_waterparked.content.kinetics.BrakedCrossShaftBlock

internal class BrassIceShaverBlockEntity(pos: BlockPos, state: BlockState) :
    KineticBlockEntity(ModBlockEntities.BRASS_ICE_SHAVER_BE, pos, state) {
    private val stock = ShaverStock()
    val signal get() = stock.signal
    val empty get() = stock.empty
    private val input = Port(true, false)
    private val output = Port(false, true)
    private val both = Port(true, true)
    private var retired = false

    private fun connected(): Boolean {
        val world = level as? ServerLevel ?: return false
        return !retired && !isRemoved && !isChunkUnloaded && world.isLoaded(blockPos) && world.getBlockEntity(blockPos) === this
    }

    private fun stack(slot: ShaverSlot, count: Int): ItemStack {
        if (count <= 0) return ItemStack.EMPTY
        val item = when (slot) {
            PAPER -> Items.PAPER
            SNOW -> Items.SNOWBALL
            FRUIT -> stock.fruit?.fruitItem()
            OUTPUT -> stock.cone?.coneItem()
        } ?: return ItemStack.EMPTY
        return ItemStack(item, count)
    }

    /** Only the underside dispenses cones. The unsided view exposes both operations to logistics. */
    private inner class Port(private val supply: Boolean, private val vend: Boolean) : IItemHandler {
        override fun getSlots() = ShaverSlot.entries.size
        override fun getSlotLimit(slot: Int) = if (slot in 0 until slots) ShaverStock.LIMIT else 0
        override fun getStackInSlot(slot: Int): ItemStack {
            val part = ShaverSlot.entries.getOrNull(slot) ?: return ItemStack.EMPTY
            if (!connected() || (if (part == OUTPUT) !vend else !supply)) return ItemStack.EMPTY
            return stack(part, stock[part])
        }
        override fun isItemValid(slot: Int, stack: ItemStack) =
            supply && ingredient(stack)?.ordinal == slot && connected()

        override fun insertItem(slot: Int, stack: ItemStack, simulate: Boolean): ItemStack {
            if (!isItemValid(slot, stack)) return stack
            val before = signal
            val moved = stock.insert(ShaverSlot.entries[slot], fruitOf(stack.item), stack.count, simulate)
            if (moved == 0) return stack
            if (!simulate) changed(before)
            return if (moved == stack.count) ItemStack.EMPTY else stack.copyWithCount(stack.count - moved)
        }

        override fun extractItem(slot: Int, amount: Int, simulate: Boolean): ItemStack {
            if (slot != OUTPUT.ordinal || !vend || amount <= 0 || !connected()) return ItemStack.EMPTY
            return take(OUTPUT, amount, simulate)
        }
    }

    private fun take(part: ShaverSlot, amount: Int, simulate: Boolean): ItemStack {
        val result = stack(part, minOf(amount, stock[part]))
        if (!result.isEmpty && !simulate) {
            val before = signal
            stock.remove(part, result.count, false)
            changed(before)
        }
        return result
    }

    fun supply(player: Player, hand: InteractionHand, held: ItemStack) {
        val slot = ingredient(held) ?: return
        if (!connected() || player.getItemInHand(hand) !== held || held.count !in 1..held.maxStackSize) return
        val before = signal
        val moved = stock.insert(slot, fruitOf(held.item), if (player.isShiftKeyDown) held.count else 1, false)
        if (moved != 0) {
            if (!player.hasInfiniteMaterials()) held.shrink(moved)
            changed(before)
        }
    }

    fun collect(player: Player) {
        if (!connected()) return
        val returnStock = player.isShiftKeyDown && player.mayBuild()
        if (returnStock) {
            for (part in ShaverSlot.entries) if (part != OUTPUT) {
                val removed = take(part, ShaverStock.LIMIT, false)
                if (!removed.isEmpty) player.inventory.placeItemBackInInventory(removed)
            }
        } else if (stock.ready != 0) {
            val cone = take(OUTPUT, 1, false)
            if (!cone.isEmpty) player.inventory.placeItemBackInInventory(cone)
        }
    }

    private fun tray() = when (stock.cone) {
        Flavour.BERRY -> ShaverTray.BERRY
        Flavour.GLOW -> ShaverTray.GLOW
        Flavour.MELON -> ShaverTray.MELON
        null -> if (stock.complete) ShaverTray.LOADED else ShaverTray.EMPTY
    }

    private fun refresh(world: ServerLevel) {
        val current = blockState
        val next = tray()
        if (current.getValue(TRAY) != next)
            world.setBlock(blockPos, current.setValue(TRAY, next), Block.UPDATE_CLIENTS)
    }

    private fun changed(before: Int) {
        val world = level as? ServerLevel ?: return
        world.blockEntityChanged(blockPos)
        refresh(world)
        if (signal != before) world.updateNeighbourForOutputSignal(blockPos, blockState.block)
        sendData()
    }

    override fun initialize() {
        super.initialize()
        if (!connected()) return
        val world = level as ServerLevel
        BrakedCrossShaftBlock.refreshBrake(world, blockPos)
        refresh(world)
    }

    override fun tick() {
        super.tick()
        val world = level as? ServerLevel ?: return
        if (retired || isRemoved || blockState.getValue(POWERED) || !stock.canWork) return
        val rpm = getSpeed()
        if (rpm == 0f || !rpm.isFinite()) return
        val before = signal
        if (stock.advance(rpm)) {
            changed(before)
            world.playSound(null, blockPos, SoundEvents.SNOW_BREAK, SoundSource.BLOCKS, .45f, 1.3f)
        } else {
            // Save partial turns without sending a packet or waking any comparator.
            world.blockEntityChanged(blockPos)
        }
    }

    private fun label(suffix: String, vararg args: Any) =
        Component.translatable("block.create_waterparked.brass_ice_shaver.$suffix", *args)

    private fun status(): Component {
        val kind = stock.fruit?.fruitItem()?.description ?: label("fruit")
        val cone = stock.cone?.coneItem()?.description ?: label("cone")
        return label("stock", stock[SNOW], stock[PAPER], kind, stock[FRUIT], cone, stock.ready)
    }

    override fun addToGoggleTooltip(tooltip: MutableList<Component>, isPlayerSneaking: Boolean): Boolean {
        super.addToGoggleTooltip(tooltip, isPlayerSneaking)
        tooltip.add(status())
        return true
    }

    override fun write(compound: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
        super.write(compound, registries, clientPacket)
        if (stock.empty) {
            if (!clientPacket) compound.put(STOCK, CompoundTag())
            return
        }
        compound.put(STOCK, CompoundTag().also {
            it.putInt("Snow", stock[SNOW])
            it.putInt("Paper", stock[PAPER])
            it.putInt("Fruit", stock[FRUIT])
            it.putInt("Cones", stock[OUTPUT])
            stock.fruit?.let { kind -> it.putString("Ingredient", kind.key) }
            stock.cone?.let { kind -> it.putString("Flavour", kind.key) }
            if (!clientPacket) it.putDouble("Work", stock.progress)
        })
    }

    override fun read(compound: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
        // A stockless schematic applied over a working machine must not erase inventory or shaft state.
        // Client updates of an emptied machine intentionally omit the stock compound.
        if (!clientPacket && !compound.contains(STOCK) && !stock.empty) return
        super.read(compound, registries, clientPacket)
        val saved = compound.getCompound(STOCK)
        fun kind(key: String) = Flavour.entries.firstOrNull { it.key == saved.getString(key) }
        stock.restore(saved.getInt("Snow"), saved.getInt("Paper"), saved.getInt("Fruit"),
            kind("Ingredient"), saved.getInt("Cones"), kind("Flavour"), saved.getDouble("Work"))
    }

    override fun onlyOpCanSetNbt() = true

    override fun saveToItem(stack: ItemStack, registries: HolderLookup.Provider) {
        val tag = CompoundTag()
        writeSafe(tag, registries)
        BlockItem.setBlockEntityData(stack, type, tag)
        stack.applyComponents(collectComponents())
    }

    override fun writeSafe(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.writeSafe(tag, registries)
        tag.remove(STOCK)
    }

    override fun destroy() {
        if (retired) return
        retired = true
        val world = level as? ServerLevel
        if (world != null) {
            for (slot in ShaverSlot.entries) {
                val remaining = stack(slot, stock[slot])
                stock.remove(slot, ShaverStock.LIMIT, false)
                if (!remaining.isEmpty) Block.popResource(world, blockPos, remaining)
            }
        }
        super.destroy()
    }

    companion object {
        private const val STOCK = "ShaverStock"

        fun registerSchematicProcessor() {
            NBTProcessors.addProcessor(ModBlockEntities.BRASS_ICE_SHAVER_BE) {
                it.copy().also { sanitized -> sanitized.remove(STOCK) }
            }
        }

        fun registerCapabilities(event: RegisterCapabilitiesEvent) {
            event.registerBlockEntity<IItemHandler, Direction?, BrassIceShaverBlockEntity>(
                Capabilities.ItemHandler.BLOCK, ModBlockEntities.BRASS_ICE_SHAVER_BE
            ) { machine, side ->
                when (side) {
                    Direction.DOWN -> machine.output
                    null -> machine.both
                    else -> machine.input
                }
            }
        }
    }
}
