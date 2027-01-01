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
object RollerSnapshotGameTests {
    private fun load(index: Int) = TransportedItemStack(ItemStack(Items.IRON_NUGGET, index + 1)).apply {
        beltPosition = index + .5f
        prevBeltPosition = beltPosition
        insertedAt = index
        sideOffset = .125f
        prevSideOffset = sideOffset
    }

    private fun inventory(test: GameTestHelper): RollerDeckInventory {
        val origin = BlockPos(1, 2, 2)
        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        repeat(5) { test.setBlock(origin.east(it), state) }
        val head = test.getBlockEntity<RollerConveyorBlockEntity>(origin)
        return RollerDeckInventory(head).also {
            for (index in 3 downTo 0) it.transportedItems.add(load(index))
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerRecoversInvalidOffsets(test: GameTestHelper) {
        val cargo = inventory(test)
        val registries = test.level.registryAccess()
        val snapshot = cargo.write(registries)
        val items = snapshot.getList("Items", Tag.TAG_COMPOUND.toInt())
        items.getCompound(0).apply {
            putFloat("Pos", Float.NaN)
            putFloat("PrevPos", 3.25f)
            putFloat("Offset", Float.NEGATIVE_INFINITY)
            putInt("RollerLane", 42)
        }
        items.getCompound(1).apply {
            putFloat("Pos", Float.NEGATIVE_INFINITY)
            putFloat("PrevPos", Float.NaN)
            putFloat("PrevOffset", Float.POSITIVE_INFINITY)
        }
        items.getCompound(2).apply {
            remove("PrevPos")
            remove("PrevOffset")
        }
        cargo.read(snapshot, registries)
        val restored = cargo.transportedItems
        check(restored.map { it.beltPosition } == listOf(3.25f, 2.5f, 1.5f, .5f)) {
            "Corrupt position poisoned a roller lane"
        }
        check(restored.map { it.stack.count } == listOf(4, 3, 2, 1))
        check(restored.all { it.prevBeltPosition == it.beltPosition && it.sideOffset == .125f && it.prevSideOffset == .125f })
        check((restored.first() as RollerMomentumAccess).`waterparked$deckLane`() == RollerDeckInventory.LOWER_LANE)
        cargo.read(cargo.write(registries), registries)
        check(cargo.transportedItems.map { it.stack.count } == listOf(4, 3, 2, 1))
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerRepairsDuplicateLoadIds(test: GameTestHelper) {
        val cargo = inventory(test)
        val registries = test.level.registryAccess()
        val snapshot = cargo.write(registries)
        snapshot.putIntArray("LoadIds", intArrayOf(7, 7, 0, 9))
        snapshot.remove("NextLoadId")
        cargo.read(snapshot, registries)
        cargo.addItem(load(4))
        val repaired = cargo.write(registries)
        val ids = repaired.getIntArray("LoadIds")
        check(ids.size == 5 && ids.all { it > 0 } && ids.distinct().size == 5) {
            "Expected unique cargo ids after reload, got ${ids.contentToString()}"
        }
        check(ids[1] == 7 && ids.last() == 9)
        cargo.read(repaired, registries)
        check(cargo.write(registries).getIntArray("LoadIds").contentEquals(ids))
        cargo.transportedItems[0] = load(4)
        val replaced = cargo.write(registries).getIntArray("LoadIds")
        check(replaced[0] != ids[0] && replaced.drop(1) == ids.drop(1))
        check(cargo.trackedLoadCount == 5)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerExhaustedLoadCounter(test: GameTestHelper) {
        val cargo = inventory(test)
        val registries = test.level.registryAccess()
        val snapshot = cargo.write(registries)
        snapshot.putInt("NextLoadId", Int.MAX_VALUE)
        cargo.read(snapshot, registries)
        repeat(3) {
            cargo.addItem(load(4))
            val ids = cargo.write(registries).getIntArray("LoadIds")
            check(ids.size == 5 && ids.all { it > 0 } && ids.distinct().size == 5)
            cargo.removeItem(cargo.transportedItems.first())
        }
        test.succeed()
    }
}
