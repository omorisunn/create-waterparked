package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.nbt.Tag
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.*

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerHandoffGameTests {
    private fun load(offset: Float) = TransportedItemStack(ItemStack(Items.COPPER_INGOT)).apply {
        prevBeltPosition = offset
        beltPosition = offset
        (this as RollerMomentumAccess).`waterparked$setRollerSpeed`(.125f)
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun joinAfterSourceTick(test: GameTestHelper) = join(test, false)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun joinAfterBothTicks(test: GameTestHelper) = join(test, true)

    private fun join(test: GameTestHelper, targetFirst: Boolean) {
        val origin = BlockPos(1, 2, 2)
        val east = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        test.setBlock(origin, east)
        test.setBlock(origin.east(2), east.setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.WEST))
        val left = test.getBlockEntity<RollerConveyorBlockEntity>(origin)
        val right = test.getBlockEntity<RollerConveyorBlockEntity>(origin.east(2))
        val resident = load(.25f)
        val incoming = load(.375f)
        val target = checkNotNull(left.inventory)
        val source = checkNotNull(right.inventory)
        target.transportedItems.add(resident)
        source.transportedItems.add(incoming)
        if (targetFirst) target.tick()
        source.tick()
        val expected = right.vectorForOffset(incoming.beltPosition)
        val previous = right.vectorForOffset(incoming.prevBeltPosition)
        test.setBlock(origin.east(), east)
        target.tick()
        check(target.transportedItems.size == 2 && resident.beltPosition == .375f)
        check(left.vectorForOffset(incoming.beltPosition) == expected) {
            "The two controllers moved one incoming stack twice"
        }
        check(left.vectorForOffset(incoming.prevBeltPosition) == previous) { "Joining lost the current frame's movement" }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun repeatedHandoffsCarryTheSameStep(test: GameTestHelper) {
        val origin = BlockPos(1, 2, 2)
        val east = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        repeat(3) { test.setBlock(origin.east(it), east) }
        val head = test.getBlockEntity<RollerConveyorBlockEntity>(origin)
        val source = RollerDeckInventory(head)
        val middle = RollerDeckInventory(head)
        val target = RollerDeckInventory(head)
        val upper = load(2.25f)
        val lower = load(2.25f)
        (lower as RollerMomentumAccess).`waterparked$setDeckLane`(RollerDeckInventory.LOWER_LANE)
        source.transportedItems.addAll(listOf(upper, lower))
        source.tick()
        source.cutAt(1, middle)
        middle.mergeInto(target)
        target.tick()
        check(source.transportedItems.isEmpty() && middle.transportedItems.isEmpty())
        check(target.transportedItems.size == 2)
        for (item in target.transportedItems) {
            check(item.beltPosition == .375f && item.prevBeltPosition == .25f)
            check(!item.lockedExternally)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun delayedReceiverAfterSplit(test: GameTestHelper) = delayed(test, true)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun delayedReceiverAfterJoin(test: GameTestHelper) = delayed(test, false)

    private fun delayed(test: GameTestHelper, split: Boolean) {
        val origin = BlockPos(1, 2, 2)
        val east = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        repeat(3) { test.setBlock(origin.east(it), east) }
        val head = test.getBlockEntity<RollerConveyorBlockEntity>(origin)
        // Keep the receiving inventory outside the level's automatic tick until the next world tick.
        val source = RollerDeckInventory(head)
        val target = RollerDeckInventory(head)
        val incoming = load(if (split) 2.25f else .25f)
        source.transportedItems.add(incoming)
        source.tick()
        if (split) source.cutAt(1, target) else source.mergeInto(target)
        check(target.transportedItems.single().beltPosition == .375f)
        val saved = target.write(test.level.registryAccess())
        check(!saved.getList("Items", Tag.TAG_COMPOUND.toInt()).getCompound(0).contains("LockedExternally"))
        val then = test.level.gameTime
        test.runAfterDelay(1) {
            check(test.level.gameTime != then)
            target.tick()
            check(incoming.beltPosition == .5f) { "The old controller's transfer lock survived into the next tick" }
            test.succeed()
        }
    }
}
