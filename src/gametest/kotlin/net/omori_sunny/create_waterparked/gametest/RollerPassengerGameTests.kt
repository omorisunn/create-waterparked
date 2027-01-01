package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.level.block.Blocks
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity
import net.omori_sunny.create_waterparked.content.roller.RollerHinge
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import java.util.UUID

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerPassengerGameTests {
    private fun stand(test: GameTestHelper, pos: BlockPos): ArmorStand =
        ArmorStand(test.level, pos.x + .5, pos.y + 3.0 / 16, pos.z + .5)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerPassengerOwnership(test: GameTestHelper) {
        val head = BlockPos(1, 1, 2)
        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        test.setBlock(head, state)
        test.setBlock(head.east(), state)
        val owner = test.getBlockEntity(head) as RollerConveyorBlockEntity
        val tail = test.getBlockEntity(head.east()) as RollerConveyorBlockEntity
        val contact = stand(test, tail.blockPos)
        tail.addPassenger(contact, tail.blockPos, state)
        check(owner.trackedPassengerCount == 1 && tail.trackedPassengerCount == 0)
        val start = contact.x
        owner.tick()
        check(contact.x > start) { "A valid contact was ignored" }
        owner.setDeck(tail.blockPos, 1, 2)
        check(owner.trackedPassengerCount == 0)
        // Both stale links point at the other segment. Never recurse through a cycle.
        tail.addPassenger(contact, tail.blockPos, state)
        check(owner.trackedPassengerCount == 0 && tail.trackedPassengerCount == 0)
        owner.setDeck(owner.blockPos, 0, 2)
        val departed = stand(test, owner.blockPos)
        owner.addPassenger(departed, owner.blockPos, state)
        departed.setPos(departed.x + 2.75, departed.y, departed.z)
        val away = departed.position()
        owner.tick()
        check(departed.position() == away) { "A stale contact pushed a mob beyond the deck" }
        test.setBlock(head, Blocks.AIR)
        owner.addPassenger(contact, owner.blockPos, state)
        check(owner.trackedPassengerCount == 0)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerPassengerWrenchTurn(test: GameTestHelper) {
        val head = BlockPos(2, 1, 2)
        val east = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        test.setBlock(head, east)
        val owner = test.getBlockEntity(head) as RollerConveyorBlockEntity
        val contact = stand(test, owner.blockPos)
        val start = contact.position()
        owner.addPassenger(contact, owner.blockPos, east)
        test.setBlock(head, east.setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.NORTH))
        check(test.getBlockEntity<RollerConveyorBlockEntity>(head) === owner)
        owner.tick()
        check(contact.z < start.z && contact.x == start.x) {
            "A wrench turn kept the previous contact heading: $start to ${contact.position()}"
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerPassengerPauseAndExpiry(test: GameTestHelper) {
        val head = BlockPos(2, 1, 2)
        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        test.setBlock(head, state)
        val owner = test.getBlockEntity(head) as RollerConveyorBlockEntity
        val cell = owner.blockPos
        val contact = stand(test, cell)
        owner.addPassenger(contact, cell, state)
        owner.setHingeAssembly(UUID(0, 2).toString(), Direction.EAST, 0, cell, RollerHinge.Side.LEFT, true)
        owner.tickPlotDeck(false)
        check(owner.trackedPassengerCount == 0)
        repeat(32) { owner.addPassenger(stand(test, cell), cell, state) }
        check(owner.trackedPassengerCount == 0) { "Parked plot accumulated stale passengers" }
        owner.setHingeLocked(false)
        owner.addPassenger(contact, cell, state)
        check(owner.trackedPassengerCount == 1)
        // No shaft tick for several game ticks. Keep the mob alive to check actual expiry.
        val atRest = contact.position()
        test.runAfterDelay(4) {
            owner.setHinge(RollerHinge.Side.NONE, null, false)
            owner.clearHingeAssembly()
            val fresh = stand(test, cell)
            owner.addPassenger(fresh, cell, state)
            check(owner.trackedPassengerCount == 1)
            owner.tick()
            check(contact.position() == atRest && fresh.x > atRest.x) { "Resumption carried the wrong contact" }
            test.succeed()
        }
    }
}
