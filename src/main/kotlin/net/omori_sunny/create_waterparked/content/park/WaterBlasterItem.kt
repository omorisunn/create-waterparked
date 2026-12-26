package net.omori_sunny.create_waterparked.content.park

import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.*
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LiquidBlock
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.HitResult
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents

class WaterBlasterItem(props: Properties) : Item(props) {
    companion object {
        const val CAPACITY = 1000
        const val SHOT = 25
        const val FULL_PRESSURE = 20
        fun water(stack: ItemStack) = (stack.get(ModDataComponents.BLASTER_WATER) ?: 0).coerceIn(0, CAPACITY)
    }

    override fun getUseDuration(stack: ItemStack, entity: LivingEntity) = 72000
    override fun getUseAnimation(stack: ItemStack) = UseAnim.BOW
    override fun isBarVisible(stack: ItemStack) = true
    override fun getBarWidth(stack: ItemStack) = (water(stack) * 13 + 500) / CAPACITY
    override fun getBarColor(stack: ItemStack) = 0x35BCE8
    override fun appendHoverText(stack: ItemStack, context: TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
        tooltip.add(WaterGauges.blaster(water(stack), 0))
    }

    private fun refill(level: ServerLevel, player: Player, stack: ItemStack): Boolean {
        val room = CAPACITY - water(stack)
        if (room <= 0 || !player.mayBuild()) return false
        val hit = getPlayerPOVHitResult(level, player, ClipContext.Fluid.SOURCE_ONLY)
        val pos = hit.blockPos
        if (hit.type != HitResult.Type.BLOCK || !level.hasChunkAt(pos) || !level.worldBorder.isWithinBounds(pos) ||
            !level.mayInteract(player, pos) || !player.mayUseItemAt(pos, hit.direction, stack)) return false
        val state = level.getBlockState(pos)
        val amount = if (state.`is`(Blocks.WATER)) {
            if (room != CAPACITY || !state.fluidState.isSource || level.dimensionType().ultraWarm || !ParkSplash.canEdit(level, pos, player)) return false
            if (!(state.block as LiquidBlock).pickupBlock(player, level, pos, state).`is`(Items.WATER_BUCKET)) return false
            CAPACITY
        } else {
            val handler = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, hit.direction) ?: return false
            if (!ParkSplash.canEdit(level, pos, player)) return false
            val simulated = handler.drain(FluidStack(Fluids.WATER, room), FluidAction.SIMULATE)
            if (simulated.isEmpty || simulated.fluid !== Fluids.WATER) return false
            val actual = handler.drain(FluidStack(Fluids.WATER, minOf(room, simulated.amount)), FluidAction.EXECUTE)
            if (actual.isEmpty || actual.fluid !== Fluids.WATER) return false
            actual.amount.coerceIn(0, room)
        }
        stack.set(ModDataComponents.BLASTER_WATER, water(stack) + amount)
        level.playSound(null, pos, SoundEvents.BUCKET_FILL, SoundSource.PLAYERS, .7f, 1f)
        return true
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
        val stack = player.getItemInHand(hand)
        if (player.isShiftKeyDown) {
            if (level is ServerLevel) {
                val filled = refill(level, player, stack)
                player.displayClientMessage(WaterGauges.blaster(water(stack), 0), true)
                if (!filled) return InteractionResultHolder.fail(stack)
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide)
        }
        if (water(stack) < SHOT) {
            if (!level.isClientSide) player.displayClientMessage(WaterGauges.blaster(water(stack), 0), true)
            return InteractionResultHolder.fail(stack)
        }
        player.startUsingItem(hand)
        return InteractionResultHolder.consume(stack)
    }

    override fun onUseTick(level: Level, entity: LivingEntity, stack: ItemStack, remaining: Int) {
        if (!level.isClientSide || entity !is Player || !entity.isLocalPlayer) return
        val held = getUseDuration(stack, entity) - remaining
        if (held <= FULL_PRESSURE || held % 20 == 0)
            entity.displayClientMessage(WaterGauges.blaster(water(stack), held), true)
    }

    override fun releaseUsing(stack: ItemStack, level: Level, entity: LivingEntity, remaining: Int) {
        if (entity !is Player) return
        if (level.isClientSide && entity.isLocalPlayer) entity.displayClientMessage(WaterGauges.blaster(water(stack), 0), true)
        if (level !is ServerLevel || entity.isSpectator || entity.cooldowns.isOnCooldown(this)) return
        val held = getUseDuration(stack, entity) - remaining
        if (held < 3 || water(stack) < SHOT || entity.getItemInHand(entity.usedItemHand) !== stack) return
        stack.set(ModDataComponents.BLASTER_WATER, water(stack) - SHOT)
        entity.displayClientMessage(WaterGauges.blaster(water(stack), 0), true)
        entity.cooldowns.addCooldown(this, 6)
        ParkSplash.shoot(level, entity, minOf(held, FULL_PRESSURE) / FULL_PRESSURE.toDouble(), SHOT)
    }
}
