package net.omori_sunny.create_waterparked.game.cargo

import net.minecraft.world.entity.item.ItemEntity

/**
 * Offer the actual dropped entity to the world before releasing a stored stack.
 * NeoForge normally cancels an ItemEntity join and queues its custom replacement.
 * That cancellation looks like a veto to a retrying conveyor, duplicating the parcel.
 */
internal fun ItemEntity.spawnCargo(): Boolean {
    val level = level()
    val stack = item
    val type = stack.item
    if (type.hasCustomEntity(stack)) {
        val replacement = type.createEntity(level, this, stack)
        if (replacement != null && replacement !== this) {
            discard()
            return level.addFreshEntity(replacement)
        }
    }
    return level.addFreshEntity(this)
}
