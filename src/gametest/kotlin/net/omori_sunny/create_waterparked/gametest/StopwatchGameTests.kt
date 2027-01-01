package net.omori_sunny.create_waterparked.gametest

import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.GameType
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.park.StopwatchTime
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.registry.ModItems

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object StopwatchGameTests {
    @JvmStatic
    @GameTest(template = "pool_test")
    fun stopwatchHands(test: GameTestHelper) {
        val level = test.level
        val player = test.makeMockPlayer(GameType.SURVIVAL)
        val item = ModItems.BRASS_STOPWATCH
        val key = ModDataComponents.STOPWATCH_TIME
        val main = ItemStack(item)
        val off = ItemStack(item)
        off.set(key, StopwatchTime(level.gameTime))
        player.inventory.setItem(8, off)
        check(!item.finishFromPad(level, player) && off.get(key)?.running == true) { "Pad searched a stowed watch" }
        player.inventory.setItem(8, ItemStack.EMPTY)
        off.remove(key)
        player.setItemInHand(InteractionHand.MAIN_HAND, main)
        item.startFromBlock(level, player)
        check(!main.has(key) && !item.finishFromPad(level, player))

        player.setItemInHand(InteractionHand.OFF_HAND, off)
        val start = level.gameTime
        item.startFromBlock(level, player)
        check(off.get(key) == StopwatchTime(start) && !main.has(key))
        check(!item.finishFromPad(level, player)) { "Finish ignored the cooldown" }
        // Mock players aren't ticked by the server. Clear cooldowns explicitly.
        player.cooldowns.removeCooldown(item)
        item.use(level, player, InteractionHand.MAIN_HAND)
        check(main.get(key) == StopwatchTime(start))
        test.runAfterDelay(10) {
            player.cooldowns.removeCooldown(item)
            item.startFromBlock(level, player)
            check(off.get(key) == StopwatchTime(start)) { "Start overwrote a running watch" }
            val lap = level.gameTime - start
            check(lap > 0 && item.finishFromPad(level, player))
            val stopped = StopwatchTime(last = lap, best = lap)
            check(off.get(key) == stopped && main.get(key)?.running == true) { "Finish did not prefer offhand" }
            player.cooldowns.removeCooldown(item)
            check(item.finishFromPad(level, player) && main.get(key) == stopped) { "Missing main-hand fallback" }
            val registries = level.registryAccess()
            check(ItemStack.parse(registries, main.save(registries)).orElseThrow().get(key) == stopped)

            player.cooldowns.removeCooldown(item)
            check(!item.finishFromPad(level, player))
            player.isShiftKeyDown = true
            item.use(level, player, InteractionHand.MAIN_HAND)
            check(!main.has(key) && off.get(key) == stopped) { "Reset affected the wrong watch" }
            player.cooldowns.removeCooldown(item)
            player.isShiftKeyDown = false
            off.set(key, stopped.start(level.gameTime - 3))
            item.use(level, player, InteractionHand.OFF_HAND)
            check(off.get(key) == StopwatchTime(last = 3, best = minOf(3L, lap))) { "Incorrect manual finish" }
            check(!item.defaultInstance.has(key))
            test.succeed()
        }
    }
}
