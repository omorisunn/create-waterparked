package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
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
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.neoforged.neoforge.items.IItemHandler
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerDepotGameTests {
    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerDepotEast(test: GameTestHelper) = queue(test, Direction.EAST)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerDepotWest(test: GameTestHelper) = queue(test, Direction.WEST)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerDepotNorth(test: GameTestHelper) = queue(test, Direction.NORTH)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerDepotSouth(test: GameTestHelper) = queue(test, Direction.SOUTH)

    private fun queue(test: GameTestHelper, facing: Direction) {
        val cut = BlockPos(2, 2, 2)
        val station = cut.relative(facing)
        val depot = cut.relative(facing, 2)
        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState().setValue(RollerConveyorBlock.HORIZONTAL_FACING, facing)
        for (i in -2..1) test.setBlock(cut.relative(facing, i), state)
        test.setBlock(depot, AllBlocks.DEPOT.get())
        fun named(name: String) = ItemStack(Items.COPPER_INGOT, 7).apply {
            set(DataComponents.CUSTOM_NAME, Component.literal(name))
        }
        val reserved = named("Reserve")
        val first = named("Morning")
        val second = named("Afternoon")
        fun port(pos: BlockPos) = checkNotNull(test.level.getCapability<IItemHandler, Direction?>(
            Capabilities.ItemHandler.BLOCK, test.absolutePos(pos), Direction.UP))
        fun checkStation(index: Int, expected: ItemStack) {
            val end = test.getBlockEntity<RollerConveyorBlockEntity>(station)
            check(end.index == index)
            check(ItemStack.matches(port(station).getStackInSlot(0), expected)) { "Wrong queue at $station" }
            check(test.level.getEntitiesOfClass(ItemEntity::class.java, test.bounds).isEmpty())
        }
        val receiver = port(depot)
        check(receiver.insertItem(0, reserved.copy(), false).isEmpty)
        check(port(station).insertItem(0, first.copy(), false).isEmpty)

        test.runAfterDelay(16) {
            checkStation(3, first)
            test.setBlock(cut, Blocks.AIR)
        }
        test.runAfterDelay(20) {
            checkStation(0, first)
            test.setBlock(cut, state)
        }
        test.runAfterDelay(24) {
            checkStation(3, first)
            check(port(cut).insertItem(0, second.copy(), false).isEmpty)
            check(ItemStack.matches(receiver.extractItem(0, 64, false), reserved))
        }
        test.runAfterDelay(54) {
            checkStation(3, second)
            check(ItemStack.matches(receiver.extractItem(0, 64, false), first))
        }
        test.runAfterDelay(70) {
            checkStation(3, ItemStack.EMPTY)
            check(ItemStack.matches(receiver.extractItem(0, 64, false), second))
            check((0 until receiver.slots).all { receiver.getStackInSlot(it).isEmpty })
            check(test.getBlockEntity<RollerConveyorBlockEntity>(station).inventory!!.transportedItems.isEmpty())
            test.succeed()
        }
    }
}
