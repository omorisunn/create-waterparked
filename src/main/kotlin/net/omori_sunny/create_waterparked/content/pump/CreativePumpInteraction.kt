package net.omori_sunny.create_waterparked.content.pump

import com.simibubi.create.content.fluids.transfer.GenericItemEmptying
import com.simibubi.create.content.fluids.transfer.GenericItemFilling
import com.simibubi.create.foundation.fluid.FluidHelper
import net.minecraft.core.BlockPos
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.*
import net.omori_sunny.create_waterparked.game.fluids.CreativePumpTransfer.DISPLAY_CAPACITY
import net.omori_sunny.create_waterparked.network.MicroStatePayload

object CreativePumpInteraction {
    interface Target {
        val pos: BlockPos
        fun sampleCopy(): FluidStack
        fun stillValid(): Boolean
        fun select(copy: FluidStack)
        fun clear() = select(FluidStack.EMPTY)
    }

    /** Null delegates to the normal block/item interaction (including wrenches and offhand). */
    fun use(level: Level, player: Player, hand: InteractionHand, target: Target): ItemInteractionResult? {
        val held = player.getItemInHand(hand)
        val clear = held.isEmpty && hand == InteractionHand.MAIN_HAND && player.isShiftKeyDown && player.offhandItem.isEmpty
        if (held.isEmpty && !clear) return null
        val one = held.copyWithCount(1)
        val handler = one.getCapability(Capabilities.FluidHandler.ITEM)
        val canEmpty = !clear && GenericItemEmptying.canItemBeEmptied(level,one)
        val canFill = !clear && GenericItemFilling.canItemBeFilled(level,one)
        if (!clear && handler == null && !canEmpty && !canFill) return null
        val pos = target.pos
        if (player.isSpectator || !player.mayBuild() || !level.isLoaded(pos) || !level.mayInteract(player,pos) ||
            !player.canInteractWithBlock(pos,1.0) || !target.stillValid()) return ItemInteractionResult.FAIL
        if (level.isClientSide) return ItemInteractionResult.SUCCESS
        val old = target.sampleCopy()
        var sample = if (canEmpty) GenericItemEmptying.emptyItem(level,one.copy(),true).first else FluidStack.EMPTY
        if (sample.isEmpty && handler != null) for (i in 0 until handler.tanks) {
            val candidate = handler.getFluidInTank(i).copy()
            if (candidate.isEmpty) continue
            sample = handler.drain(candidate,SIMULATE)
            if (sample.isEmpty) return ItemInteractionResult.CONSUME // a locked, non-empty tank
            break
        }
        var result = ItemStack.EMPTY
        if (sample.isEmpty) {
            if (old.isEmpty) return ItemInteractionResult.CONSUME
            if (!clear) {
                val supply = old.copyWithAmount(DISPLAY_CAPACITY)
                if (canFill) {
                    val n = GenericItemFilling.getRequiredAmountForItem(level,one.copy(),supply.copy())
                    if (n > 0) result = GenericItemFilling.fillItem(level,n,one.copy(),old.copyWithAmount(n))
                }
                if (result.isEmpty && handler != null) {
                    val n = handler.fill(supply.copy(),SIMULATE)
                    if (n > 0 && handler.fill(old.copyWithAmount(n),EXECUTE) == n) result = handler.container.copy()
                }
                if (result.isEmpty || ItemStack.isSameItemSameComponents(result,held)) return ItemInteractionResult.CONSUME
            }
        }
        if (!target.stillValid() || player.getItemInHand(hand) !== held) return ItemInteractionResult.FAIL
        val sound = if (!sample.isEmpty) {
            if (!MicroStatePayload.acceptsSample(level.registryAccess(),sample)) return ItemInteractionResult.CONSUME
            target.select(sample.copyWithAmount(1)); FluidHelper.getEmptySound(sample)
        } else {
            target.clear()
            if (!player.isCreative && !result.isEmpty) player.inventory.placeItemBackInInventory(result)
            FluidHelper.getFillSound(old)
        }
        level.playSound(null,pos,sound,SoundSource.BLOCKS,.5f,.95f+level.random.nextFloat()*.1f)
        return ItemInteractionResult.CONSUME
    }
}
