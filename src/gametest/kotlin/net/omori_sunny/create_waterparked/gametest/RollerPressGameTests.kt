package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.AllItems
import com.simibubi.create.content.kinetics.belt.behaviour.BeltProcessingBehaviour
import com.simibubi.create.content.kinetics.belt.behaviour.TransportedItemStackHandlerBehaviour
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity
import com.simibubi.create.content.kinetics.press.MechanicalPressBlockEntity
import com.simibubi.create.content.kinetics.press.PressingBehaviour
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.*

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerPressGameTests {
    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerPressForwards(test: GameTestHelper) = press(test, 1, false)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerPressBackwards(test: GameTestHelper) = press(test, -1, false)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerPressReversedDuringCycle(test: GameTestHelper) = press(test, 1, true)

    private fun press(test: GameTestHelper, entry: Int, reverse: Boolean) {
        val origin = BlockPos(1, 1, 2)
        val middle = origin.east(2)
        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        repeat(5) { test.setBlock(origin.east(it), state) }
        test.setBlock(middle.above(2), AllBlocks.MECHANICAL_PRESS.get())
        val head = test.getBlockEntity<RollerConveyorBlockEntity>(origin)
        val segment = test.getBlockEntity<RollerConveyorBlockEntity>(middle)
        val machine = test.getBlockEntity<MechanicalPressBlockEntity>(middle.above(2))
        val processing = checkNotNull(machine.getBehaviour(BeltProcessingBehaviour.TYPE))
        val output = checkNotNull(segment.getBehaviour(TransportedItemStackHandlerBehaviour.TYPE))
        val inventory = checkNotNull(head.inventory)
        val ingots = TransportedItemStack(ItemStack(Items.IRON_INGOT, 2))
        ingots.beltPosition = 2.5f - entry * .125f
        (ingots as RollerMomentumAccess).`waterparked$setRollerSpeed`(entry * .25f)
        inventory.transportedItems.add(ingots)
        machine.setSpeed(64f)
        inventory.tick()
        check(machine.pressingBehaviour.running && ingots.locked) { "The press did not start" }
        if (reverse) {
            val motor = origin.north()
            test.setBlock(motor, AllBlocks.CREATIVE_MOTOR.get().defaultBlockState().setValue(FACING, Direction.SOUTH))
            test.getBlockEntity<CreativeMotorBlockEntity>(motor).generatedSpeed.setValue(120)
            check(head.directionAwareTravelSpeed == -.25f) { "Motor speed is ${head.directionAwareTravelSpeed}" }
        }

        // Use Create's real pressing callback and recipe at the midpoint of its stroke.
        machine.pressingBehaviour.runningTicks = PressingBehaviour.CYCLE / 2
        check(processing.handleHeldItem(ingots, output) == BeltProcessingBehaviour.ProcessingResult.HOLD)
        val registries = test.level.registryAccess()
        inventory.read(inventory.write(registries), registries)
        val sheet = inventory.transportedItems.single { it.stack.`is`(AllItems.IRON_SHEET.get()) }
        if (machine.canProcessInBulk()) {
            check(sheet.stack.count == 2 && inventory.transportedItems.size == 1)
            test.succeed()
            return
        }
        val raw = inventory.transportedItems.single { it.stack.`is`(Items.IRON_INGOT) }
        check(sheet.stack.count == 1 && raw.stack.count == 1 && inventory.transportedItems.size == 2)
        val outgoing = if (reverse) -entry else entry
        check((raw.beltPosition - 2.5f) * outgoing < 0 && (sheet.beltPosition - 2.5f) * outgoing > 0) {
            "Unprocessed ingot at ${raw.beltPosition} cannot re-enter the press behind the sheet at ${sheet.beltPosition}"
        }

        // Simulate collection of the finished sheet and let the remaining ingot
        // cross the centre on its own. Create must start and finish another cycle.
        inventory.removeItem(sheet)
        machine.pressingBehaviour.running = false
        machine.pressingBehaviour.runningTicks = 0
        test.runAfterDelay(1) {
            machine.setSpeed(64f)
            inventory.tick()
            check(raw.locked && machine.pressingBehaviour.running) {
                "Remaining ingot moved from ${raw.prevBeltPosition} to ${raw.beltPosition}, " +
                    "roller speed ${head.directionAwareTravelSpeed}, press speed ${machine.speed}"
            }
            machine.pressingBehaviour.runningTicks = PressingBehaviour.CYCLE / 2
            processing.handleHeldItem(raw, output)
            inventory.read(inventory.write(registries), registries)
            val second = inventory.transportedItems.single().stack
            check(second.`is`(AllItems.IRON_SHEET.get()) && second.count == 1)
            test.succeed()
        }
    }
}
