package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.kinetics.belt.behaviour.DirectBeltInputBehaviour
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.neoforged.neoforge.items.IItemHandler
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.*

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerLifetimeGameTests {
    private val head = BlockPos(1, 1, 2)
    private val state get() = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
        .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)

    private fun row(test: GameTestHelper): RollerConveyorBlockEntity {
        test.setBlock(head, state)
        test.setBlock(head.east(), state)
        return test.getBlockEntity(head) as RollerConveyorBlockEntity
    }

    private fun mount(test: GameTestHelper, owner: RollerConveyorBlockEntity): ServerSubLevel {
        val level = test.level
        val fee = ItemStack(AllBlocks.SHAFT.get().asItem())
        check(RollerHinge.install(level, owner.blockPos, state, test.makeMockPlayer(GameType.SURVIVAL), fee, Direction.NORTH))
        RollerHingeTilt.tryAssemble(level, owner)
        val shaft = test.getBlockEntity(head) as RollerWorldShaftBlockEntity
        val container = checkNotNull(SubLevelContainer.getContainer(level))
        return container.getSubLevel(checkNotNull(shaft.runId)) as ServerSubLevel
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerRemovedHandler(test: GameTestHelper) {
        val owner = row(test)
        val level = test.level
        val registry = level.registryAccess()
        val oldInput = checkNotNull(owner.getBehaviour(DirectBeltInputBehaviour.TYPE))
        val oldHandler = checkNotNull(owner.handler())
        check(oldHandler.insertItem(0, ItemStack(Items.GOLD_INGOT, 3), false).isEmpty)
        owner.saveWithFullMetadata(registry)
        check(oldHandler.getStackInSlot(0).count == 3)
        val sub = mount(test, owner)
        val plot = level.getBlockEntity(sub.plot.centerBlock) as RollerConveyorBlockEntity
        val plotHandler = checkNotNull(plot.handler())
        check(plotHandler.getStackInSlot(0).count == 3)
        val first = oldHandler.extractItem(0, 64, false)
        val delivery = TransportedItemStack(ItemStack(Items.DIAMOND, 2))
        val returned = oldInput.handleInsertion(delivery, Direction.NORTH, false)
        test.setBlock(head, Blocks.AIR)
        val second = plotHandler.extractItem(0, 64, false)
        val restored = test.getBlockEntity(head) as RollerConveyorBlockEntity
        val actual = checkNotNull(restored.handler()).extractItem(0, 64, false)
        check(first.isEmpty && second.isEmpty && actual.count == 3) { "A discarded controller duplicated mounted cargo" }
        check(returned.count == 2) { "A removed direct input accepted cargo" }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerRetiredPort(test: GameTestHelper) {
        val owner = row(test)
        val old = checkNotNull(owner.handler())
        test.setBlock(head.west(), state)
        check(!owner.isController)
        val held = ItemStack(Items.IRON_INGOT, 4)
        val returned = old.insertItem(0, held, false)
        val fresh = checkNotNull(owner.handler())
        check(fresh !== old && fresh.insertItem(0, held, false).isEmpty)
        val live = test.getBlockEntity(head.west()) as RollerConveyorBlockEntity
        live.saveWithFullMetadata(test.level.registryAccess())
        check(returned.count == 4 && fresh.getStackInSlot(0).count == 4) { "A retired input accepted cargo into detached storage" }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "roller_span")
    fun rollerReplacedHead(test: GameTestHelper) {
        val start = BlockPos((15 - test.absolutePos(BlockPos.ZERO).x) and 15, 1, 2)
        test.setBlock(start, state)
        test.setBlock(start.east(), state)
        val old = test.getBlockEntity(start) as RollerConveyorBlockEntity
        val member = test.getBlockEntity(start.east()) as RollerConveyorBlockEntity
        check(ChunkPos(member.blockPos) != ChunkPos(old.blockPos))
        val tailPort = checkNotNull(test.level.getCapability<IItemHandler, Direction?>(
            Capabilities.ItemHandler.BLOCK, member.blockPos, Direction.UP
        ))
        val iron = ItemStack(Items.IRON_INGOT, 3)
        check(tailPort.insertItem(0, iron, false).isEmpty)
        val registry = test.level.registryAccess()
        val saved = old.saveWithFullMetadata(registry)
        check(tailPort.getStackInSlot(0).count == 3)

        // A controller can be replaced when its chunk reloads while the member stays live.
        val replacement = ModBlocks.ROLLER_CONVEYOR.newBlockEntity(old.blockPos, state) as RollerConveyorBlockEntity
        replacement.setLevel(test.level)
        replacement.loadWithComponents(saved, registry)
        test.level.setBlockEntity(replacement)
        check(old.isRemoved && member.handler() === tailPort)
        check(tailPort.extractItem(0, 3, false).count == 3)
        replacement.saveWithFullMetadata(registry)
        check(!checkNotNull(replacement.inventory).hasCargo() && tailPort.getStackInSlot(0).isEmpty)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerFormerClientHead(test: GameTestHelper) {
        val owner = row(test)
        val registry = test.level.registryAccess()
        val member = test.getBlockEntity(head.east()) as RollerConveyorBlockEntity
        check(checkNotNull(owner.handler()).insertItem(0, ItemStack(Items.IRON_INGOT, 4), false).isEmpty)
        val first = owner.getUpdateTag(registry).apply {
            putString("HingeSub", "previous")
            putFloat("HingeAngle", 45f)
            putBoolean("HingeLocked", false)
        }
        val replica = ModBlocks.ROLLER_CONVEYOR.newBlockEntity(member.blockPos, state) as RollerConveyorBlockEntity
        replica.setLevel(test.level)
        replica.readClient(first, registry)
        check(replica.inventory!!.transportedItems.single().stack.count == 4)
        replica.readClient(member.getUpdateTag(registry), registry)
        check(!replica.isController && replica.inventory === owner.inventory)
        val retained = replica.releaseInventory()
        check(retained == null && replica.hingeSub.isEmpty() && replica.hingeAngle == 0f && replica.hingeLocked)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerExternalRemoval(test: GameTestHelper) {
        val sub = mount(test, row(test))
        val level = test.level
        val plot = level.getBlockEntity(sub.plot.centerBlock) as RollerConveyorBlockEntity
        plot.setHingeLocked(false)
        RollerHingeTilt.driveFromShaft(level, sub, 0f)
        val latch = RollerHingeTilt.latchOf(sub)
        check(!latch.first)
        checkNotNull(SubLevelContainer.getContainer(level)).removeSubLevel(sub, SubLevelRemovalReason.REMOVED)
        check(RollerHingeTilt.latchOf(sub) == (true to false))
        RollerHingeTilt.forgetRun(sub.uniqueId)
        test.setBlock(head, Blocks.AIR)
        test.succeed()
    }
}
