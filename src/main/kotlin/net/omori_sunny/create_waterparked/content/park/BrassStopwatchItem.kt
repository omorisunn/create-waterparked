package net.omori_sunny.create_waterparked.content.park

import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.stats.Stats
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.level.Level
import net.omori_sunny.create_waterparked.content.park.StopwatchTime.Companion.format
import net.omori_sunny.create_waterparked.content.pool.BrassScoreboardBlock
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents

class BrassStopwatchItem(props: Properties) : Item(props) {
    private fun time(stack: ItemStack) = stack.get(ModDataComponents.STOPWATCH_TIME) ?: StopwatchTime.EMPTY

    private fun runningWatch(player: Player): ItemStack? {
        val offhand = player.offhandItem
        if (offhand.`is`(this) && time(offhand).running) return offhand
        val main = player.mainHandItem
        return main.takeIf { it.`is`(this) && time(it).running }
    }

    fun startFromBlock(level: ServerLevel, player: Player) = start(level, player, null)

    internal fun startFromBlock(level: ServerLevel, player: Player, pos: BlockPos, facing: Direction) =
        start(level, player, RaceStart(level.dimension().location(), pos.immutable(), facing, player.uuid, level.gameTime))

    private fun start(level: ServerLevel, player: Player, launch: RaceStart?) {
        val watch = player.offhandItem
        if (!canUseParkItem(level, player, watch) || time(watch).running) return
        update(level, player, watch, reset = false)
        if (launch != null) watch.set(ModDataComponents.RACE_START, launch)
    }

    fun finishFromPad(level: ServerLevel, player: Player) = finish(level, player, null, null)

    internal fun finishFromPad(level: ServerLevel, player: Player, pos: BlockPos, facing: Direction) =
        finish(level, player, pos, facing)

    private fun finish(level: ServerLevel, player: Player, pos: BlockPos?, facing: Direction?): Boolean {
        val watch = runningWatch(player) ?: return false
        if (!canUseParkItem(level, player, watch)) return false
        val old = time(watch)
        val start = watch.get(ModDataComponents.RACE_START)
        val elapsed = old.elapsed(level.gameTime)
        update(level, player, watch, reset = false)
        if (pos != null && facing != null && start != null && elapsed > 0) {
            val length = start.distanceTo(level.dimension().location(), pos, facing, player.uuid, old)
            if (length != null) BrassScoreboardBlock.finish(level, pos, facing, player, length, elapsed)
        }
        return true
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
        val stack = player.getItemInHand(hand)
        if (!canUseParkItem(level, player, stack)) return InteractionResultHolder.fail(stack)
        if (level is ServerLevel) update(level, player, stack, player.isShiftKeyDown)
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide)
    }

    private fun update(level: ServerLevel, player: Player, stack: ItemStack, reset: Boolean) {
        // Manual starts, stopping and resets always invalidate a previous lane stamp.
        stack.remove(ModDataComponents.RACE_START)
        val old = time(stack)
        val now = level.gameTime
        when {
            reset -> stack.remove(ModDataComponents.STOPWATCH_TIME)
            old.running -> {
                val result = old.stop(now)
                stack.set(ModDataComponents.STOPWATCH_TIME, result)
                if (old.elapsed(now) > 0L) {
                    player.displayClientMessage(Component.translatable("$descriptionId.finish",
                        format(result.last), format(result.best)), true)
                }
            }
            else -> stack.set(ModDataComponents.STOPWATCH_TIME, old.start(now))
        }
        val start = !reset && !old.running
        player.cooldowns.addCooldown(this, 8)
        player.awardStat(Stats.ITEM_USED.get(this))
        player.playNotifySound(if (start) SoundEvents.STONE_BUTTON_CLICK_ON else SoundEvents.STONE_BUTTON_CLICK_OFF,
            SoundSource.PLAYERS, .6f, if (start) 1.35f else 1f)
    }

    private fun live(time: StopwatchTime, level: Level) =
        Component.translatable("$descriptionId.live", format(time.elapsed(level.gameTime))).withStyle(ChatFormatting.AQUA)

    override fun inventoryTick(stack: ItemStack, level: Level, entity: Entity, slotId: Int, selected: Boolean) {
        if (!level.isClientSide || entity !is Player || !entity.isLocalPlayer || entity.tickCount % 5 != 0) return
        if (entity.mainHandItem !== stack && entity.offhandItem !== stack) return
        if (runningWatch(entity) === stack) entity.displayClientMessage(live(time(stack), level), true)
    }

    override fun appendHoverText(stack: ItemStack, context: TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
        val time = time(stack)
        if (time.running) tooltip.add(context.level()?.let { live(time, it) } ?: Component.translatable("$descriptionId.started"))
        if (time.last > 0) tooltip.add(Component.translatable("$descriptionId.last", format(time.last)).withStyle(ChatFormatting.GRAY))
        if (time.best > 0) tooltip.add(Component.translatable("$descriptionId.best", format(time.best)).withStyle(ChatFormatting.GOLD))
    }
}
