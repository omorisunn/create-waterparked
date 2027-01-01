package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.core.BlockPos
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.state.BlockState
import net.omori_sunny.create_waterparked.content.registry.ModBlockEntities
import net.omori_sunny.create_waterparked.content.registry.ModItems

/** Holds a single parasol. The stand owns its visible state and has no item handler. */
internal class BrassParasolStandBlockEntity(pos: BlockPos, state: BlockState) :
    ParkHolderBlockEntity(ModBlockEntities.BRASS_PARASOL_STAND_BE, pos, state, PARASOL) {
    override fun acceptsOne(stack: ItemStack) = accepts(stack)

    companion object {
        private const val PARASOL = "MountedParasol"
        fun accepts(stack: ItemStack) = stack.count == 1 && stack.`is`(ModItems.SUN_PARASOL)
        fun registerSchematicProcessor() =
            ParkHolderBlockEntity.stripFromSchematics(ModBlockEntities.BRASS_PARASOL_STAND_BE, PARASOL)
    }
}
