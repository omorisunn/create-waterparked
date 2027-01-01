package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.schematics.requirement.ItemRequirement
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.food.*
import net.omori_sunny.create_waterparked.content.food.BrassIceShaverBlock.Companion.TRAY
import kotlin.math.abs

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object SnowdropGameTests {
    private fun materials(test: GameTestHelper) {
        var count = 0
        for (at in BlockPos.betweenClosed(0, 1, 0, 14, 13, 9)) {
            val state = test.getBlockState(at)
            if (state.isAir) continue
            check(state.canSurvive(test.level, test.absolutePos(at))) { "Unsupported $state at $at" }
            val entity = if (state.hasBlockEntity()) test.level.getBlockEntity(test.absolutePos(at)) else null
            val cost = ItemRequirement.of(state, entity)
            check(!cost.isInvalid && !cost.isEmpty && cost.requiredItems.size == 1) { "Unprintable $state at $at" }
            val entry = cost.requiredItems.single()
            check(entry.matches(ItemStack(state.block)) && entry.stack.count == 1) { "Wrong cost for $state" }
            count++
        }
        check(count == 370) { "Expected 370 materials at Snowdrop, found $count" }
    }

    private fun walk(test: GameTestHelper, x: Int, z: Int) {
        val foot = test.absolutePos(BlockPos(x, 2, z))
        val spot = Vec3.atBottomCenterOf(foot)
        check(test.level.getBlockState(foot.below()).isFaceSturdy(test.level, foot.below(), Direction.UP))
        check(test.level.noCollision(AABB(spot.x - .3, spot.y, spot.z - .3, spot.x + .3, spot.y + 1.8, spot.z + .3))) {
            "Blocked customer path at $x $z"
        }
    }

    @JvmStatic
    @GameTest(template = "snowdrop", batch = "snowdrop", timeoutTicks = 260)
    fun serveThreeFlavours(test: GameTestHelper) {
        val guests = Flavour.entries.map { test.makeMockPlayer(GameType.SURVIVAL) }
        fun counter(i: Int) = BlockPos(3 + 4 * i, 3, 3)
        test.runAfterDelay(12) {
            materials(test)
            for (z in 4..9) walk(test, 7, z)
            for (x in 1..13) for (z in 4..6) walk(test, x, z)
            for ((i, kind) in Flavour.entries.withIndex()) {
                val guest = guests[i]
                val machine = counter(i)
                val crank = machine.east()
                test.assertBlockProperty(machine, TRAY, ShaverTray.EMPTY)
                test.assertBlockProperty(machine, HORIZONTAL_FACING, Direction.SOUTH)
                test.assertBlockPresent(AllBlocks.HAND_CRANK.get(), crank)
                test.assertBlockProperty(crank, FACING, Direction.EAST)
                guest.setPos(Vec3.atBottomCenterOf(test.absolutePos(machine.south().below())))
                for (part in listOf(machine, crank))
                    check(guest.canInteractWithBlock(test.absolutePos(part), .0)) { "Unreachable $part" }
                for (item in listOf(Items.SNOWBALL, Items.PAPER, kind.fruitItem())) {
                    guest.setItemInHand(InteractionHand.MAIN_HAND, ItemStack(item))
                    test.useBlock(machine, guest)
                    check(guest.mainHandItem.isEmpty) { "Refused $item at $machine" }
                }
                test.assertBlockProperty(machine, TRAY, ShaverTray.LOADED)
            }
        }
        // Four ticks between interactions match a held right-click. Cranks coast for ten ticks.
        for (tick in 16L..182L step 4) test.runAfterDelay(tick) {
            for ((i, guest) in guests.withIndex()) {
                guest.isShiftKeyDown = i == 1
                test.useBlock(counter(i).east(), guest)
            }
        }
        test.runAfterDelay(60) {
            val speeds = guests.indices.map {
                (test.level.getBlockEntity(test.absolutePos(counter(it))) as BrassIceShaverBlockEntity).speed
            }
            check(speeds.all { abs(it) == 32f } && speeds[0] == -speeds[1]) { "Crank speeds $speeds" }
        }
        test.runAfterDelay(210) {
            materials(test)
            for ((i, kind) in Flavour.entries.withIndex()) {
                val machine = counter(i)
                val guest = guests[i]
                guest.isShiftKeyDown = false
                test.assertBlockProperty(machine, TRAY, ShaverTray.valueOf(kind.name))
                test.useBlock(machine, guest)
                check(guest.inventory.countItem(kind.coneItem()) == 1)
                val shaver = test.level.getBlockEntity(test.absolutePos(machine)) as BrassIceShaverBlockEntity
                check(shaver.empty && shaver.speed == 0f)
                test.assertBlockProperty(machine, TRAY, ShaverTray.EMPTY)
            }
            test.succeed()
        }
    }
}
