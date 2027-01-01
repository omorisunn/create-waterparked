package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.kinetics.belt.behaviour.BeltProcessingBehaviour
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.*

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerSpeedGameTests {
    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerFullReverseSpeed(test: GameTestHelper) {
        val pos = BlockPos(2, 1, 2)
        test.setBlock(pos, ModBlocks.ROLLER_CONVEYOR)
        val head = test.getBlockEntity<RollerConveyorBlockEntity>(pos)
        val registry = test.level.registryAccess()
        val load = TransportedItemStack(ItemStack(Items.IRON_INGOT))
        val empty = load.serializeNBT(registry)
        check(!empty.contains("RollerSpeed"))
        check(head.itemTravelSpeed(RollerMomentum.NO_LANDING) == head.runDeckSpeed())
        for (velocity in listOf(-1f, 1f, -.25f, .25f, 0f)) {
            (load as RollerMomentumAccess).`waterparked$setRollerSpeed`(velocity)
            val tag = load.copy().serializeNBT(registry)
            check(tag.contains("RollerSpeed")) { "Lost $velocity during save" }
            val read = TransportedItemStack.read(tag, registry) as RollerMomentumAccess
            check(read.`waterparked$rollerSpeed`() == velocity)
            check((head.itemTravelSpeed(velocity) < 0f) == (velocity < 0f))
        }
        empty.putFloat("RollerSpeed", Float.NaN)
        val corrupt = TransportedItemStack.read(empty, registry) as RollerMomentumAccess
        check(corrupt.`waterparked$rollerSpeed`() == RollerMomentum.NO_LANDING)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerReversePress(test: GameTestHelper) {
        val origin = BlockPos(1, 1, 2)
        val press = origin.east().above(2)
        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        repeat(3) { test.setBlock(origin.east(it), state) }
        test.setBlock(press, AllBlocks.MECHANICAL_PRESS.get())
        val head = test.getBlockEntity<RollerConveyorBlockEntity>(origin)
        val machine = test.getBlockEntity<SmartBlockEntity>(press)
        val processing = checkNotNull(machine.getBehaviour(BeltProcessingBehaviour.TYPE))
        val load = TransportedItemStack(ItemStack(Items.IRON_INGOT))
        load.beltPosition = 1.625f
        (load as RollerMomentumAccess).`waterparked$setRollerSpeed`(-.25f)
        var hits = 0
        processing.whenItemEnters { item, _ ->
            check(item === load)
            hits++
            BeltProcessingBehaviour.ProcessingResult.HOLD
        }
        val inventory = checkNotNull(head.inventory)
        inventory.transportedItems.add(load)
        inventory.tick()
        check(hits == 1 && load.locked && load.beltPosition < 1.5f) { "Reverse load skipped the press" }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerPressBoundary(test: GameTestHelper) {
        val hits = IntArray(2)
        for (index in hits.indices) {
            val origin = BlockPos(1, 1, 1 + index * 2)
            val press = origin.east().above(2)
            val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
                .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
            repeat(3) { test.setBlock(origin.east(it), state) }
            test.setBlock(press, AllBlocks.MECHANICAL_PRESS.get())
            val head = test.getBlockEntity<RollerConveyorBlockEntity>(origin)
            val machine = test.getBlockEntity<SmartBlockEntity>(press)
            val processing = checkNotNull(machine.getBehaviour(BeltProcessingBehaviour.TYPE))
            processing.whenItemEnters { _, _ ->
                hits[index]++
                BeltProcessingBehaviour.ProcessingResult.PASS
            }
            val speed = if (index == 0) -.25f else .25f
            val load = TransportedItemStack(ItemStack(Items.IRON_INGOT))
            load.beltPosition = 1.5f - speed
            (load as RollerMomentumAccess).`waterparked$setRollerSpeed`(speed)
            val inventory = checkNotNull(head.inventory)
            inventory.transportedItems.add(load)
            inventory.tick()
            check(load.beltPosition == 1.5f && hits[index] == 1)
        }
        test.runAfterDelay(3) {
            check(hits.all { it == 1 }) { "A press accepted the same crossing twice" }
            test.succeed()
        }
    }
}
