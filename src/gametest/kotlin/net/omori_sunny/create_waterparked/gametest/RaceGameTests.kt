package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.*
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.park.StopwatchTime
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.registry.ModItems

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RaceGameTests {
    private fun state(name: String) = BuiltInRegistries.BLOCK.getOptional(
        ResourceLocation.fromNamespaceAndPath("create_waterparked", name)).orElseThrow().defaultBlockState()

    @JvmStatic
    @GameTest(template = "pool_test")
    fun timedSwim(test: GameTestHelper) {
        val level = test.level
        val start = BlockPos(1, 1, 2)
        val feet = Vec3.atBottomCenterOf(test.absolutePos(start.above()))
        val platform = state("brass_starting_block").setValue(HORIZONTAL_FACING, Direction.EAST)
        test.setBlock(start, platform)
        val hit = BlockHitResult(feet, Direction.UP, test.absolutePos(start), false)
        val player = test.makeMockPlayer(GameType.SURVIVAL)
        val watch = ItemStack(ModItems.BRASS_STOPWATCH)
        val time = ModDataComponents.STOPWATCH_TIME
        player.setItemInHand(InteractionHand.OFF_HAND, watch)
        player.setPos(feet)
        player.setOnGround(true)
        test.setBlock(start.above(3), Blocks.STONE)
        platform.useWithoutItem(level, player, hit)
        check(!watch.has(time)) { "A blocked launch started the watch" }
        test.setBlock(start.above(3), Blocks.AIR)
        val began = level.gameTime
        platform.useWithoutItem(level, player, hit)
        check(watch.get(time) == StopwatchTime(began)) { "Launch did not start the offhand watch" }

        val finish = BlockPos(2, 2, 2)
        val padPos = test.absolutePos(finish)
        val pad = state("brass_finish_pad").setValue(HORIZONTAL_FACING, Direction.WEST).setValue(WATERLOGGED, true)
        test.setBlock(finish.east(), Blocks.STONE)
        test.setBlock(finish.east(2), state("brass_signal_lamp"))
        test.setBlock(finish, pad)
        val center = Vec3.atBottomCenterOf(padPos)
        check(test.getBlockState(finish).fluidState.`is`(Fluids.WATER))
        val other = test.makeMockPlayer(GameType.SURVIVAL)
        other.setPos(center.add(.33, .0, .0))
        pad.entityInside(level, padPos, other)
        test.assertBlockProperty(finish, TRIGGERED, false)
        test.runAfterDelay(12) {
            // Mock players don't tick their cooldowns.
            player.cooldowns.removeCooldown(ModItems.BRASS_STOPWATCH)
            player.setPos(center)
            pad.entityInside(level, padPos, player)
            check(watch.get(time)?.running == true) { "Entering the cell finished the lap before touching the wall" }
            player.setPos(other.position())
            pad.entityInside(level, padPos, player)
            val ticks = level.gameTime - began
            val expected = StopwatchTime(last = ticks, best = ticks)
            check(ticks > 0 && watch.get(time) == expected) { "Incorrect lap time" }
            test.assertBlockProperty(finish, TRIGGERED, true)
            test.assertBlockProperty(finish.east(2), LIT, true)
            val otherWatch = ItemStack(ModItems.BRASS_STOPWATCH)
            otherWatch.set(time, StopwatchTime(began))
            other.setItemInHand(InteractionHand.MAIN_HAND, otherWatch)
            test.getBlockState(finish).entityInside(level, padPos, other)
            check(otherWatch.get(time) == expected) { "Second swimmer could not finish during the first pulse" }
        }
        test.runAfterDelay(29) {
            test.assertBlockProperty(finish, TRIGGERED, false)
            test.assertBlockProperty(finish.east(2), LIT, false)
            test.setBlock(finish.east(), Blocks.AIR)
            check(test.getBlockState(finish).block == Blocks.WATER) { "Removing the pad drained its water" }
            test.succeed()
        }
    }
}
