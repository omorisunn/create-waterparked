package net.omori_sunny.create_waterparked.content.park

import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.stats.Stats
import net.minecraft.tags.FluidTags
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.CustomModelData
import net.minecraft.world.level.Level
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.neoforged.neoforge.common.NeoForgeMod
import net.omori_sunny.create_waterparked.game.isRayLoaded
import net.omori_sunny.create_waterparked.game.physics.PoolSurfaceClip

class BrassDepthGaugeItem(props: Properties) : Item(props) {
    // Vanilla's model predicate reads this same value in hand, on the ground and in frames.
    // Fresh gauges have no reading. Missing water never erases a previous measurement.
    private companion object {
        const val OVER_RANGE = PoolDepth.LIMIT + 1
    }

    override fun appendHoverText(stack: ItemStack, context: TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
        val blocks = stack.get(DataComponents.CUSTOM_MODEL_DATA)?.value ?: return
        when (blocks) {
            in 1..PoolDepth.LIMIT -> tooltip.add(Component.translatable("$descriptionId.last", blocks).withStyle(ChatFormatting.AQUA))
            OVER_RANGE -> tooltip.add(Component.translatable("$descriptionId.last_deep", PoolDepth.LIMIT).withStyle(ChatFormatting.GOLD))
        }
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
        val stack = player.getItemInHand(hand)
        if (!canUseParkItem(level, player, stack)) return InteractionResultHolder.fail(stack)
        if (level is ServerLevel) {
            val depth = read(level, player)
            val message = when (depth) {
                PoolDepth.Dry -> null
                PoolDepth.OverLimit -> Component.translatable("$descriptionId.deep", PoolDepth.LIMIT).withStyle(ChatFormatting.GOLD)
                is PoolDepth.Reading -> Component.translatable("$descriptionId.reading", depth.blocks, depth.bottomY)
                    .withStyle(ChatFormatting.AQUA)
            }
            player.cooldowns.addCooldown(this, 6)
            if (message != null) {
                player.displayClientMessage(message, true)
                val blocks = (depth as? PoolDepth.Reading)?.blocks ?: OVER_RANGE
                stack.set(DataComponents.CUSTOM_MODEL_DATA, CustomModelData(blocks))
                player.awardStat(Stats.ITEM_USED.get(this))
                player.playNotifySound(SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.PLAYERS, .45f, 1.5f)
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide)
    }

    private fun read(level: ServerLevel, player: Player): PoolDepth {
        val eye = player.eyePosition
        val start = if (player.isEyeInFluidType(NeoForgeMod.WATER_TYPE.value())) {
            BlockPos.containing(eye)
        } else {
            val end = eye.add(player.lookAngle.scale(minOf(player.blockInteractionRange(), 8.0)))
            if (!level.isRayLoaded(eye, end)) return PoolDepth.Dry
            val hit = level.clip(PoolSurfaceClip(eye, end, CollisionContext.of(player)))
            if (hit.type != HitResult.Type.BLOCK) return PoolDepth.Dry
            hit.blockPos
        }
        if (!level.isLoaded(start) || !level.worldBorder.isWithinBounds(start)) return PoolDepth.Dry
        val cursor = start.mutable()
        return PoolDepth.measure(start.y) { y ->
            cursor.setY(y)
            if (level.isOutsideBuildHeight(cursor)) return@measure false
            val state = level.getBlockState(cursor)
            state.fluidState.`is`(FluidTags.WATER) && state.getCollisionShape(level, cursor).isEmpty
        }
    }
}
