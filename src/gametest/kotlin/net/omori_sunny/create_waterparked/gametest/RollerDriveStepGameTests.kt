package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.kinetics.belt.behaviour.BeltProcessingBehaviour
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity
import com.simibubi.create.foundation.utility.BlockHelper
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.StairBlock
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.*

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerDriveStepGameTests {
    private fun load(offset: Float) = TransportedItemStack(ItemStack(Items.IRON_INGOT)).apply {
        beltPosition = offset
        prevBeltPosition = offset
        (this as RollerMomentumAccess).`waterparked$setRollerSpeed`(.125f)
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun processingChangesDriveOnNextStep(test: GameTestHelper) {
        val origin = BlockPos(1, 1, 2)
        val press = origin.east(2).above(2)
        val roller = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        repeat(3) { test.setBlock(origin.east(it), roller) }
        test.setBlock(press, AllBlocks.MECHANICAL_PRESS.get())
        val head = test.getBlockEntity<RollerConveyorBlockEntity>(origin)
        val machine = test.getBlockEntity<SmartBlockEntity>(press)
        val processing = checkNotNull(machine.getBehaviour(BeltProcessingBehaviour.TYPE))
        val inventory = RollerDeckInventory(head)
        val front = load(2.4375f)
        val rear = load(.25f)
        inventory.transportedItems.addAll(listOf(front, rear))
        var hits = 0
        processing.whenItemEnters { item, _ ->
            check(item === front)
            hits++
            head.setSpeed(60f)
            BeltProcessingBehaviour.ProcessingResult.PASS
        }
        head.setSpeed(-60f)
        check(head.directionAwareTravelSpeed == .125f)
        inventory.tick()
        check(hits == 1 && head.directionAwareTravelSpeed == -.125f)
        check(front.beltPosition == 2.5625f && rear.beltPosition == .375f) {
            "The rear of a single run changed direction before its front"
        }
        test.runAfterDelay(1) {
            head.setSpeed(60f)
            inventory.tick()
            check(front.beltPosition == 2.4375f && rear.beltPosition == .25f)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerExitFacesMatchCreate(test: GameTestHelper) {
        val origin = BlockPos(2, 2, 2)
        val exit = origin.east()
        test.setBlock(origin, ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST))
        val head = test.getBlockEntity<RollerConveyorBlockEntity>(origin)
        val stairs = Blocks.OAK_STAIRS.defaultBlockState()
        val cases = listOf(
            Blocks.ANDESITE.defaultBlockState(), Blocks.OAK_LEAVES.defaultBlockState(),
            stairs.setValue(StairBlock.FACING, Direction.WEST), stairs.setValue(StairBlock.FACING, Direction.EAST),
            Blocks.STONE_SLAB.defaultBlockState(), Blocks.AIR.defaultBlockState()
        )
        val outcomes = mutableListOf<Boolean>()
        for (state in cases) {
            test.setBlock(exit, state)
            val blocked = BlockHelper.hasBlockSolidSide(test.getBlockState(exit), test.level, test.absolutePos(exit), Direction.WEST)
            outcomes.add(blocked)
            val inventory = RollerDeckInventory(head)
            val item = load(.5f)
            inventory.transportedItems.add(item)
            inventory.tick()
            check(item.beltPosition == if (blocked) .55f else .625f) { "Unexpected exit at $state" }
        }
        check(outcomes[0] && !outcomes[1] && outcomes[2] != outcomes[3] && !outcomes[4] && !outcomes[5])
        test.succeed()
    }
}
