package net.omori_sunny.create_waterparked.content.waterslide

import com.simibubi.create.content.fluids.potion.PotionFluidHandler as Potions
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionResult
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.alchemy.PotionContents
import net.minecraft.world.level.material.Fluids
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.FluidUtil
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction

object WaterslideAnchorInteraction {
    @JvmStatic fun onRightClickBlock(event: PlayerInteractEvent.RightClickBlock) {
        if (event.isCanceled) return
        val level = event.level as? ServerLevel ?: return
        val player = event.entity
        if (player.isSpectator || !player.mayBuild()) return
        val held = player.getItemInHand(event.hand)
        if (held.isEmpty) return
        val capable = FluidUtil.getFluidHandler(held.copyWithCount(1)).isPresent
        if (!capable && !Potions.isPotionItem(held) && !held.`is`(Items.GLASS_BOTTLE)) return
        // Use the validated block event's position. A relative offset must not select a different plot's tank.
        val pos = event.pos
        if (!level.hasChunkAt(pos) || !level.mayInteract(player,pos) || !player.mayUseItemAt(pos,event.hitVec.direction,held)) return
        val be = level.getBlockEntity(pos) as? WaterslideAnchorBlockEntity ?: return
        val extract = player.isShiftKeyDown
        val handler = be.fluidView(extract)
        if (capable) {
            if (held.`is`(Items.BUCKET) && (!extract || be.waterAmount() < 1000)) return
            if (!FluidUtil.interactWithFluidHandler(player,event.hand,handler)) return
        } else {
            val one = held.copyWithCount(1)
            val bottle = ItemStack(Items.GLASS_BOTTLE)
            val stack = if (extract) be.slideFluid() else {
                if (!Potions.isPotionItem(one)) return
                Potions.getFluidFromPotionItem(one.copy())
            }
            if (stack.isEmpty) return
            if (extract && !held.`is`(Items.GLASS_BOTTLE)) return
            if (extract && net.omori_sunny.create_waterparked.game.fluids.FluidTraits.resolve(stack).category !in
                setOf(net.omori_sunny.create_waterparked.game.flow.api.FluidCategory.POTION, net.omori_sunny.create_waterparked.game.flow.api.FluidCategory.WATER)) return
            val water = stack.fluid.isSame(Fluids.WATER)
            val needed = if (water) 250 else Potions.getRequiredAmountForFilledBottle(bottle.copy(),stack.copy())
            if (needed <= 0 || stack.amount < needed) return
            val potion = if (water) PotionContents.createItemStack(Items.POTION,net.minecraft.world.item.alchemy.Potions.WATER)
                else Potions.fillBottle(bottle.copy(),stack.copy())
            // Reject lossy custom components, both on input and on output.
            val roundTrip = Potions.getFluidFromPotionItem(potion.copy())
            if (roundTrip.amount != needed || !FluidStack.isSameFluidSameComponents(stack,roundTrip) ||
                !ItemStack.isSameItemSameComponents(one,if (extract) bottle else potion)) return
            val result = if (extract) potion else bottle
            if (held.count > 1 && !player.isCreative && player.inventory.freeSlot < 0) return
            if (extract) {
                if (handler.drain(needed,FluidAction.SIMULATE).amount != needed) return
                handler.drain(needed,FluidAction.EXECUTE)
            } else {
                if (handler.fill(stack,FluidAction.SIMULATE) != stack.amount) return
                handler.fill(stack,FluidAction.EXECUTE)
            }
            if (!player.isCreative) {
                if (held.count == 1) player.setItemInHand(event.hand,result)
                else { held.shrink(1); player.inventory.placeItemBackInInventory(result) }
            }
        }
        player.swing(event.hand)
        event.isCanceled = true
        event.cancellationResult = InteractionResult.SUCCESS
    }
}
