package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.HopperBlockEntity
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerHopperGameTests {
    @JvmStatic
    @GameTest(template = "pool_test", timeoutTicks = 140)
    fun rollerHoppersAfterCut(test: GameTestHelper) {
        val middle = BlockPos(2, 2, 2)
        val end = middle.east()
        val lock = end.below().south()
        val roller = ModBlocks.ROLLER_CONVEYOR.defaultBlockState().setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        for (i in -2..1) test.setBlock(middle.east(i), roller)
        test.setBlock(end.east(), Blocks.STONE)
        test.setBlock(end.above(), Blocks.HOPPER)
        test.setBlock(end.below(), Blocks.HOPPER)
        val top = test.getBlockEntity<HopperBlockEntity>(end.above())
        val bottom = test.getBlockEntity<HopperBlockEntity>(end.below())
        val station = test.getBlockEntity<RollerConveyorBlockEntity>(end)
        val items = listOf(
            ItemStack(Items.DIAMOND_PICKAXE).apply { damageValue = 73 },
            ItemStack(Items.COPPER_INGOT).apply { set(DataComponents.CUSTOM_NAME, Component.literal("Off duty")) },
            ItemStack(Items.COPPER_INGOT).apply { set(DataComponents.CUSTOM_NAME, Component.literal("On watch")) }
        )
        fun checkDelivery(step: Int) {
            check(top.isEmpty && ItemStack.matches(bottom.removeItemNoUpdate(0), items[step]) && bottom.isEmpty) {
                "Incorrect hopper delivery, step $step"
            }
            check(test.level.getEntitiesOfClass(ItemEntity::class.java, test.bounds).isEmpty())
            check(station.inventory!!.getStackAtOffset(station.index) == null)
        }

        // Both hoppers remain in place. Pause extraction, rebuild the controller while loaded, then unlock.
        fun transfer(step: Int) {
            test.setBlock(lock, Blocks.REDSTONE_BLOCK)
            top.setItem(0, items[step].copy())
            test.runAfterDelay(16) {
                check(top.isEmpty && bottom.isEmpty)
                check(ItemStack.matches(items[step], station.inventory!!.getStackAtOffset(station.index)!!.stack))
                test.setBlock(middle, if (step == 1) Blocks.AIR.defaultBlockState() else roller)
                check(station.index == if (step == 1) 0 else 3)
                test.setBlock(lock, Blocks.AIR)
                test.runAfterDelay(16) {
                    checkDelivery(step)
                    if (step == 1) transfer(2) else test.succeed()
                }
            }
        }

        top.setItem(0, items.first().copy())
        test.runAfterDelay(16) {
            checkDelivery(0)
            transfer(1)
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerHopperLoadedExtension(test: GameTestHelper) = blockedOutput(test, false)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerHopperLoadedRejoin(test: GameTestHelper) = blockedOutput(test, true)

    private fun blockedOutput(test: GameTestHelper, split: Boolean) {
        val head = BlockPos(1, 2, 2)
        val end = head.east(2)
        val roller = ModBlocks.ROLLER_CONVEYOR.defaultBlockState().setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        repeat(3) { test.setBlock(head.east(it), roller) }
        test.setBlock(end.east(), Blocks.STONE)
        test.setBlock(end.above(), Blocks.HOPPER)
        val top = test.getBlockEntity<HopperBlockEntity>(end.above())
        val station = test.getBlockEntity<RollerConveyorBlockEntity>(end)
        top.setItem(0, ItemStack(Items.COPPER_INGOT, 3))

        // The hopper stays over the same physical roller, even when its controller and index change.
        fun checkQueue(index: Int) {
            check(station.index == index)
            val inventory = checkNotNull(station.inventory)
            val registries = test.level.registryAccess()
            inventory.read(inventory.write(registries), registries)
            check(inventory.transportedItems.size == 1) { "Hopper fed an occupied roller after rebuilding" }
            check(ItemStack.matches(inventory.getStackAtOffset(index)!!.stack, ItemStack(Items.COPPER_INGOT)))
            check(ItemStack.matches(top.getItem(0), ItemStack(Items.COPPER_INGOT, 2)))
        }
        test.runAfterDelay(16) {
            checkQueue(2)
            if (split) test.setBlock(head.east(), Blocks.AIR) else test.setBlock(head.west(), roller)
        }
        test.runAfterDelay(32) {
            checkQueue(if (split) 0 else 3)
            if (split) test.setBlock(head.east(), roller)
        }
        test.runAfterDelay(48) {
            checkQueue(if (split) 2 else 3)
            test.setBlock(end.below(), Blocks.HOPPER)
        }
        test.runAfterDelay(88) {
            val bottom = test.getBlockEntity<HopperBlockEntity>(end.below())
            check(top.isEmpty && station.inventory!!.transportedItems.isEmpty())
            check(ItemStack.matches(bottom.getItem(0), ItemStack(Items.COPPER_INGOT, 3)))
            check(test.level.getEntitiesOfClass(ItemEntity::class.java, test.bounds).isEmpty())
            test.succeed()
        }
    }
}
