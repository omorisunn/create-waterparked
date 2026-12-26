package net.omori_sunny.create_waterparked.ponder

import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.core.BlockPos
import net.minecraft.world.item.ItemStack
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity
import net.omori_sunny.create_waterparked.content.roller.RollerDeckInventory
import net.omori_sunny.create_waterparked.content.roller.RollerMomentumAccess

/** The template owns controller positions, run length and indices; only the load is transient. */
internal object PonderRollerHelper {
    fun seedSpeed(level: PonderLevel, controller: BlockPos, rpm: Float) {
        (level.getBlockEntity(controller) as? RollerConveyorBlockEntity)?.setSpeed(rpm)
    }

    fun dropLoad(level: PonderLevel, controller: BlockPos, stack: ItemStack, position: Float) {
        val be = level.getBlockEntity(controller) as? RollerConveyorBlockEntity ?: return
        val transported = TransportedItemStack(stack.copy())
        (transported as RollerMomentumAccess).`waterparked$setDeckLane`(RollerDeckInventory.UPPER_LANE)
        transported.beltPosition = position
        transported.prevBeltPosition = position
        be.inventory?.transportedItems?.add(transported)
    }
}
