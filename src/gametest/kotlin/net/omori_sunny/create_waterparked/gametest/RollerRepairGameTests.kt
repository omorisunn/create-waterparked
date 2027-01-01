package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.nbt.NbtUtils
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerRepairGameTests {
    @JvmStatic
    @GameTest(template = "pool_test")
    fun loadedTailRepairsMissingController(test: GameTestHelper) = reloadedTail(test, false)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun loadedTailIgnoresAnotherRun(test: GameTestHelper) = reloadedTail(test, true)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun deferredOwnerCheckDoesNotLoadChunks(test: GameTestHelper) {
        val pos = BlockPos(2, 2, 2)
        test.setBlock(pos, ModBlocks.ROLLER_CONVEYOR)
        val cell = test.getBlockEntity<RollerConveyorBlockEntity>(pos)
        val remote = cell.blockPos.west(4096)
        check(!test.level.isLoaded(remote))
        restoreMember(test, cell, remote, 2)
        test.runAfterDelay(24) {
            check(!test.level.isLoaded(remote))
            check(cell.controllerPosition() == remote && cell.handler() == null)
            test.succeed()
        }
    }

    private fun restoreMember(test: GameTestHelper, cell: RollerConveyorBlockEntity, old: BlockPos, index: Int) {
        val registry = test.level.registryAccess()
        val saved = cell.saveWithFullMetadata(registry)
        saved.putBoolean("IsController", false)
        saved.put("Controller", NbtUtils.writeBlockPos(old))
        saved.putInt("Index", index)
        saved.putInt("Length", 4)
        saved.remove("Inventory")
        cell.loadWithComponents(saved, registry)
    }

    private fun reloadedTail(test: GameTestHelper, otherRow: Boolean) {
        val roller = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        val start = BlockPos(2, 2, 2)
        val old = start.west(2)
        if (otherRow) test.setBlock(old, roller)
        test.setBlock(start, roller)
        test.setBlock(start.east(), roller)
        val cells = List(2) { test.getBlockEntity<RollerConveyorBlockEntity>(start.east(it)) }
        val registry = test.level.registryAccess()
        val oldPort = checkNotNull(cells.first().handler())
        // The first two cells were removed while this chunk was unloaded.
        for ((i, cell) in cells.withIndex()) restoreMember(test, cell, test.absolutePos(old), i + 2)
        check(cells.none { it.isController || it.handler() != null || it.inventory != null }) {
            "Automation reached an unrelated row before ownership was checked"
        }
        test.runAfterDelay(24) {
            val first = cells.first()
            check(first.isController && first.deckLength == 2) { "A loaded tail kept its stale controller" }
            check(cells.last().controllerPosition() == first.blockPos && cells.last().index == 1)
            val cargo = ItemStack(Items.IRON_INGOT, 5)
            check(oldPort.insertItem(0, cargo, false) === cargo)
            val port = checkNotNull(cells.last().handler())
            check(port.insertItem(0, cargo, false).isEmpty)
            first.saveWithFullMetadata(registry)
            check(ItemStack.matches(port.extractItem(0, 64, false), cargo))
            if (otherRow) {
                val separate = test.getBlockEntity<RollerConveyorBlockEntity>(old)
                check(separate.isController && separate.deckLength == 1 && separate.inventory !== first.inventory)
            }
            test.succeed()
        }
    }
}
