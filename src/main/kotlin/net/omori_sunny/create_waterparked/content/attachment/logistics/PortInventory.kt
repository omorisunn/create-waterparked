package net.omori_sunny.create_waterparked.content.attachment.logistics

import com.simibubi.create.content.kinetics.belt.behaviour.DirectBeltInputBehaviour
import com.simibubi.create.foundation.blockEntity.behaviour.*
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour
import net.minecraft.core.*
import net.minecraft.nbt.CompoundTag
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.Block
import net.minecraft.world.phys.AABB
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.items.*
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.attachment.*
import net.omori_sunny.create_waterparked.game.flow.api.*

/** The one persistent owner while goods are not in transit. Never expose the mutable handler. */
class PortInventory(private val host: SlideAttachmentBlockEntity, val input: Boolean) : BlockEntityBehaviour(host) {
    companion object { val TYPE = BehaviourType<PortInventory>() }
    override fun getType() = TYPE
    private var busy = false
    private var fault = false
    private var next = 0L
    private var closed = false
    private var registered: CargoPort? = null
    private var registration: AutoCloseable? = null
    private var service: SlideCargoApi? = null
    private var countChanged = false
    private var output = 0 // DOWN, UP, NORTH, SOUTH, WEST, EAST, passive
    var total = 0; private set
    var status = "idle"; private set
    private val buffer = object : ItemStackHandler(4) {
        override fun onContentsChanged(slot: Int) {
            countChanged = true
            host.setChanged()
        }
    }

    private fun active() = host.level is ServerLevel && !closed && !busy && !fault && !host.isRemoved &&
        (host.level as ServerLevel).server.isSameThread && host.level!!.isLoaded(pos) && host.level!!.getBlockEntity(pos) === host
    private fun matches(stack: ItemStack) = !stack.isEmpty && host.getBehaviour(FilteringBehaviour.TYPE)?.test(stack.copy()) == true
    private inline fun <T> locked(action: () -> T): T {
        check(!busy)
        busy = true
        return try { action() } finally { busy = false }
    }

    val external: IItemHandler = object : IItemHandler {
        override fun getSlots() = buffer.slots
        override fun getSlotLimit(slot: Int) = buffer.getSlotLimit(slot)
        override fun getStackInSlot(slot: Int) = buffer.getStackInSlot(slot).copy()
        override fun isItemValid(slot: Int, stack: ItemStack) = input && active() && matches(stack)
        override fun insertItem(slot: Int, stack: ItemStack, simulate: Boolean): ItemStack =
            if (!isItemValid(slot, stack)) stack.copy() else locked { buffer.insertItem(slot, stack.copy(), simulate) }
        override fun extractItem(slot: Int, amount: Int, simulate: Boolean) =
            if (input || amount <= 0 || !active()) ItemStack.EMPTY else locked { buffer.extractItem(slot, amount, simulate).copy() }
    }

    fun receive(stack: ItemStack, simulate: Boolean): ItemStack? {
        if (!active()) return stack.copy()
        if (!matches(stack)) return null
        return locked { ItemHandlerHelper.insertItemStacked(buffer, stack.copy(), simulate) }
    }

    fun take(player: Player) {
        if (!active()) return
        for (slot in 0 until buffer.slots) {
            val stack = buffer.getStackInSlot(slot)
            if (stack.isEmpty) continue
            locked {
                val offered = stack.copy()
                // Inventory.add may void overflow for creative players. Debit only real slots.
                val items = player.inventory.items
                for (target in items) {
                    if (offered.isEmpty) break
                    if (target.isEmpty || !ItemStack.isSameItemSameComponents(target, offered)) continue
                    val space = minOf(target.maxStackSize, player.inventory.maxStackSize) - target.count
                    if (space > 0) target.grow(offered.split(space).count)
                }
                for (i in items.indices) {
                    if (offered.isEmpty) break
                    if (items[i].isEmpty) items[i] = offered.split(minOf(offered.maxStackSize, player.inventory.maxStackSize))
                }
                if (offered.count != stack.count) {
                    player.inventory.setChanged()
                    buffer.setStackInSlot(slot, offered)
                }
            }
            break
        }
    }

    fun outputName() = Direction.entries.getOrNull(output)?.serializedName ?: "passive"
    fun cycle() {
        if (input || !active()) return
        output = (output + 1) % 7
        host.invalidateCapabilities(); wake(); host.notifyBlockUpdated()
    }
    fun wake() { next = 0 }
    override fun onNeighborChanged(neighborPos: BlockPos) = wake()
    fun detach() {
        registration?.close(); registration = null; registered = null; service = null
    }
    override fun unload() = detach()
    override fun destroy() {
        detach()
        val level = host.level as? ServerLevel ?: return
        if (closed) return
        closed = true
        for (i in 0 until buffer.slots) {
            val old = buffer.getStackInSlot(i)
            buffer.setStackInSlot(i, ItemStack.EMPTY)
            if (!old.isEmpty) Block.popResource(level, pos, old)
        }
    }

    override fun write(tag: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
        tag.putInt("PortOutput", output)
        if (clientPacket) {
            tag.putInt("PortTotal", total); tag.putString("PortStatus", status)
        } else {
            tag.put("PortBuffer", buffer.serializeNBT(registries)); tag.putBoolean("PortFault", fault)
        }
    }

    override fun read(tag: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
        output = tag.getInt("PortOutput").coerceIn(0, 6)
        if (clientPacket) {
            total = tag.getInt("PortTotal"); status = tag.getString("PortStatus").take(24)
        } else {
            if (tag.contains("PortBuffer")) buffer.deserializeNBT(registries, tag.getCompound("PortBuffer").copy().apply { putInt("Size", 4) })
            fault = tag.getBoolean("PortFault"); countChanged = true
        }
    }

    /** Called by the sole post-tick owner, before parcels move. */
    fun update(level: ServerLevel, port: CargoPort?) {
        val api = SlideCargoApi.current
        if (registered != port || service !== api) {
            detach()
            if (!input && port != null && api != null) {
                registration = api.registerExtractor(ExtractorTap(port, bypassWhenFull = true), ::receive)
            }
            registered = port; service = api; wake()
        }
        val previous = status
        if (fault) status = "fault"
        else if (active() && level.gameTime >= next) {
            if (input && port != null && ModConfig.slideCargo()) pickUp(level)
            status = if (api == null || port == null || !ModConfig.slideCargo()) "offline" else transfer(level, api, port)
            next = level.gameTime + if (status == "blocked") 20L else ModConfig.cargoTransferIntervalTicks().toLong()
        }
        if (countChanged || previous != status) {
            total = (0 until buffer.slots).sumOf { buffer.getStackInSlot(it).count }
            countChanged = false
            host.notifyBlockUpdated()
        }
    }

    private fun pickUp(level: ServerLevel) {
        val mouth = AABB(pos.x + .2, pos.y + .75, pos.z + .2, pos.x + .8, pos.y + 1.2, pos.z + .8)
        for (item in level.getEntitiesOfClass(ItemEntity::class.java, mouth)) {
            if (item.hasPickUpDelay() || !item.isAlive || item.isPassenger || item.owner != null) continue
            val original = item.item
            val rest = receive(original, false) ?: continue
            if (rest.count == original.count) continue
            if (rest.isEmpty) item.discard() else item.item = rest
            break
        }
    }

    private fun transfer(level: ServerLevel, api: SlideCargoApi?, port: CargoPort?): String {
        if (!input && output == 6) return "passive"
        for (slot in 0 until buffer.slots) {
            val original = buffer.getStackInSlot(slot)
            if (original.isEmpty || (input && !matches(original))) continue
            return locked {
                try {
                    fun send(simulate: Boolean): ItemStack {
                        val offered = original.copy()
                        val rest = if (input) api!!.inject(port!!, offered, simulate) else push(level, offered, simulate)
                        require(rest.isEmpty || (rest.count in 1..original.count && ItemStack.isSameItemSameComponents(original, rest)))
                        return rest
                    }
                    if (send(true).count == original.count) return@locked "blocked"
                    val rest = send(false)
                    if (rest.count == original.count) return@locked "blocked"
                    buffer.setStackInSlot(slot, rest.copy())
                    "moving"
                } catch (e: Exception) {
                    fault = true; host.setChanged()
                    CreateWaterparked.LOGGER.error("Isolated port after uncertain transfer at {}", pos, e)
                    "fault"
                }
            }
        }
        return "idle"
    }

    private fun push(level: ServerLevel, stack: ItemStack, simulate: Boolean): ItemStack {
        val direction = Direction.entries[output]
        val target = pos.relative(direction)
        if (!level.isLoaded(target)) return stack
        val belt = get(level, target, DirectBeltInputBehaviour.TYPE)
        if (belt != null) return if (!belt.canInsertFromSide(direction) || belt.isOccupied(direction)) stack
            else belt.handleInsertion(stack, direction, simulate)
        val handler = level.getCapability(Capabilities.ItemHandler.BLOCK, target, direction.opposite) ?: return stack
        return if (handler === external) stack else ItemHandlerHelper.insertItemStacked(handler, stack, simulate)
    }
}
