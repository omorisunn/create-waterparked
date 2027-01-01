package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.api.schematic.nbt.PartialSafeNBT
import net.createmod.catnip.nbt.NBTProcessors
import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState

/** A single piece of park equipment, saved to the world and excluded from schematics and pick-block stacks. */
internal abstract class ParkHolderBlockEntity(
    type: BlockEntityType<*>, pos: BlockPos, state: BlockState, private val inventoryKey: String
) : BlockEntity(type, pos, state), PartialSafeNBT {
    protected var stored = ItemStack.EMPTY
        private set
    protected abstract fun acceptsOne(stack: ItemStack): Boolean
    val occupied get() = !stored.isEmpty

    private fun store(stack: ItemStack) {
        stored = stack
        level?.blockEntityChanged(blockPos)
    }

    fun insert(stack: ItemStack) {
        check(!occupied && acceptsOne(stack))
        store(stack.split(1))
    }

    /** Automation owns its input stack. Copy once and keep the copy private. */
    protected fun insertCopy(stack: ItemStack) {
        val owned = stack.copyWithCount(1)
        check(!occupied && acceptsOne(owned))
        store(owned)
    }

    fun take(): ItemStack {
        if (!occupied) return ItemStack.EMPTY
        val held = stored
        store(ItemStack.EMPTY)
        return held
    }

    override fun onLoad() {
        super.onLoad()
        val world = level as? ServerLevel ?: return
        world.scheduleTick(blockPos, blockState.block, 1)
    }

    override fun saveAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.saveAdditional(tag, registries)
        tag.put(inventoryKey, stored.saveOptional(registries))
    }

    override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.loadAdditional(tag, registries)
        // A stripped schematic can target an existing holder. Leave its owner's gear alone.
        if (!tag.contains(inventoryKey)) return
        val encoded = tag.getCompound(inventoryKey)
        val saved = if (encoded.isEmpty) ItemStack.EMPTY else ItemStack.parse(registries, encoded).orElse(ItemStack.EMPTY)
        stored = if (acceptsOne(saved)) saved else ItemStack.EMPTY
    }

    override fun onlyOpCanSetNbt() = true
    override fun saveToItem(stack: ItemStack, registries: HolderLookup.Provider) {}
    override fun writeSafe(tag: CompoundTag, registries: HolderLookup.Provider) = tag.remove(inventoryKey)

    companion object {
        fun stripFromSchematics(type: BlockEntityType<*>, key: String) {
            NBTProcessors.addProcessor(type) { it.copy().apply { remove(key) } }
        }
    }
}
