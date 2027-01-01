package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.kinetics.belt.behaviour.DirectBeltInputBehaviour
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.ChunkPos
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.neoforged.neoforge.items.IItemHandler
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.*
import java.util.UUID

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerPersistenceGameTests {
    @JvmStatic
    @GameTest(template = "roller_span")
    fun rollerChunkOwnershipAndMotion(test: GameTestHelper) {
        val head = BlockPos((15 - test.absolutePos(BlockPos.ZERO).x) and 15, 1, 2)
        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        repeat(3) { test.setBlock(head.east(it), state) }
        val level = test.level
        val owner = test.getBlockEntity(head) as RollerConveyorBlockEntity
        val segment = test.getBlockEntity(head.east()) as RollerConveyorBlockEntity
        val registry = level.registryAccess()
        val chunk = level.getChunkAt(owner.blockPos)
        check(ChunkPos(segment.blockPos) != ChunkPos(owner.blockPos))
        check(segment.inventory === owner.inventory && !segment.isController)
        val input = checkNotNull(segment.getBehaviour(DirectBeltInputBehaviour.TYPE))
        val handler = checkNotNull(level.getCapability<IItemHandler, Direction?>(
            Capabilities.ItemHandler.BLOCK, segment.blockPos, Direction.UP
        ))
        val load = TransportedItemStack(ItemStack(Items.COPPER_INGOT, 3))
        try {
            chunk.setUnsaved(false)
            check(input.handleInsertion(load, Direction.NORTH, true).isEmpty)
            check(!chunk.isUnsaved && !owner.inventory!!.hasCargo()) { "A simulated feed dirtied its owner" }
            check(input.handleInsertion(load, Direction.NORTH, false).isEmpty)
            check(chunk.isUnsaved) { "Only the input segment was dirtied" }
            val saved = owner.saveWithFullMetadata(registry)
            check(saved.getCompound("Inventory").getIntArray("LoadIds").size == 1)

            // Model an autosave between arrival and the first motion tick.
            val inventory = checkNotNull(owner.inventory)
            val before = inventory.transportedItems.single().beltPosition
            owner.syncRun(true)
            chunk.setUnsaved(false)
            inventory.tick()
            val after = inventory.transportedItems.single().beltPosition
            check(after > before && chunk.isUnsaved) { "Movement after autosave was not persisted" }
            val current = owner.saveWithFullMetadata(registry)
            val restored = RollerDeckInventory(owner)
            restored.read(current.getCompound("Inventory"), registry)
            check(restored.transportedItems.single().beltPosition == after)

            chunk.setUnsaved(false)
            check(handler.extractItem(0, 64, false).count == 3)
            check(chunk.isUnsaved)
            // A full removal can be saved before either the next tick or a client packet.
            val emptySave = owner.saveWithFullMetadata(registry)
            val emptyUpdate = owner.getUpdateTag(registry)
            for (snapshot in listOf(emptySave, emptyUpdate)) {
                check(snapshot.getCompound("Inventory").getIntArray("LoadIds").isEmpty())
            }
            check(!inventory.hasCargo() && inventory.trackedLoadCount == 0)

            owner.setHingeAssembly(UUID(0, 1).toString(), Direction.EAST, 0, owner.blockPos, RollerHinge.Side.LEFT, true)
            chunk.setUnsaved(false)
            restored.tick()
            check(restored.transportedItems.single().beltPosition == after && !chunk.isUnsaved) {
                "The parked run kept dirtying the chunk"
            }
        } finally {
            owner.setHinge(RollerHinge.Side.NONE, null, false)
            owner.clearHingeAssembly()
            chunk.setUnsaved(true)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerMotionBetweenSaves(test: GameTestHelper) {
        val head = BlockPos(1, 1, 2)
        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        repeat(3) { test.setBlock(head.east(it), state) }
        val owner = test.getBlockEntity(head) as RollerConveyorBlockEntity
        val registry = test.level.registryAccess()
        val chunk = test.level.getChunkAt(owner.blockPos)
        // Drive this inventory explicitly so the world's automatic controller tick cannot move it first.
        val run = RollerDeckInventory(owner)
        val cargo = TransportedItemStack(ItemStack(Items.COPPER_INGOT)).apply {
            beltPosition = .625f
            prevBeltPosition = beltPosition
        }
        run.transportedItems.add(cargo)
        fun step(mark: Boolean) {
            val before = cargo.beltPosition
            // Treat the flag as a probe only for this call. The live chunk remains dirty between steps.
            chunk.setUnsaved(false)
            try {
                run.tick()
                check(cargo.beltPosition > before)
                check(chunk.isUnsaved == mark) { "Wrong motion save state at " + cargo.beltPosition }
            } finally {
                chunk.setUnsaved(true)
            }
        }
        step(true)
        run.write(registry, clientPacket = true)
        test.runAfterDelay(1) {
            step(false)
            run.write(registry, clientPacket = false)
        }
        test.runAfterDelay(2) {
            step(true)
            test.succeed()
        }
    }
}
