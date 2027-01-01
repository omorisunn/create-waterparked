package net.omori_sunny.create_waterparked.content.roller

import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.ItemStack
import net.neoforged.neoforge.items.IItemHandler

// one slot per deck segment, filled at the place the segment's index sits
class ItemHandlerRollerSegment(
    inventory: RollerDeckInventory,
    private val offset: Int
) : IItemHandler {
    private var cached: RollerDeckInventory? = inventory
    private var member: RollerConveyorBlockEntity? = null

    internal constructor(member: RollerConveyorBlockEntity, inventory: RollerDeckInventory) : this(inventory, member.index) {
        this.member = member
    }

    // Invalidating a capability cache does not revoke a reference already held by a neighbour.
    internal fun revoke() {
        member = null
        cached = null
    }

    private fun active(): RollerDeckInventory? {
        if (member?.isRemoved == true) return null
        val previous = cached
        if (previous != null && previous.deck.owns(previous, offset)) return previous
        // The head's chunk can unload while this segment is still live. Follow its replacement only.
        val segment = member ?: return null
        cached = if (segment.isRemoved || segment.index != offset) null else
            segment.inventory?.takeIf { it.deck.owns(it, offset) }
        return cached
    }

    override fun getSlots(): Int = 1

    override fun getStackInSlot(slot: Int): ItemStack =
        if (slot == 0) active()?.getStackAtOffset(offset)?.stack ?: ItemStack.EMPTY else ItemStack.EMPTY

    // a taken in stack leaves the caller an empty remainder, so the entity that carried it is discarded
    override fun insertItem(slot: Int, stack: ItemStack, simulate: Boolean): ItemStack {
        if (stack.isEmpty) return ItemStack.EMPTY
        if (slot != 0) return stack
        return active()?.insertFromHandler(offset, stack, simulate) ?: stack
    }

    override fun extractItem(slot: Int, amount: Int, simulate: Boolean): ItemStack {
        if (slot != 0 || amount <= 0) return ItemStack.EMPTY
        val inventory = active() ?: return ItemStack.EMPTY
        val transported = inventory.getStackAtOffset(offset) ?: return ItemStack.EMPTY
        val taken = minOf(amount, transported.stack.count, transported.stack.maxStackSize)
        if (simulate) return transported.stack.copyWithCount(taken)
        val extracted = transported.stack.split(taken)
        if (transported.stack.isEmpty) inventory.removeItem(transported)
        // A save can drain the removal queue before tick(). An empty run has no periodic keyframe.
        inventory.deck.notifyUpdate()
        return extracted
    }

    override fun getSlotLimit(slot: Int): Int {
        if (slot != 0) return 0
        val inventory = active() ?: return 0
        return inventory.getStackAtOffset(offset)?.stack?.getOrDefault(DataComponents.MAX_STACK_SIZE, 64) ?: 64
    }

    override fun isItemValid(slot: Int, stack: ItemStack): Boolean = slot == 0 && active() != null
}
