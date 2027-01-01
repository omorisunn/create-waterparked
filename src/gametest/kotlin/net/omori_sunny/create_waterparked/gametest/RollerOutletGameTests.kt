package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity
import com.simibubi.create.content.logistics.box.PackageEntity
import com.simibubi.create.content.logistics.box.PackageItem
import com.simibubi.create.content.logistics.box.PackageStyles
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity
import net.omori_sunny.create_waterparked.content.roller.RollerMomentumAccess

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerOutletGameTests {
    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerParcelUnderCeiling(test: GameTestHelper) = launch(test, Direction.EAST, parcel = true)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerDropThroughGap(test: GameTestHelper) = launch(test, Direction.WEST, parcel = false, slab = true)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerWaitForParcelClearance(test: GameTestHelper) = launch(test, Direction.NORTH, parcel = true, slab = true)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerParcelBeyondLintel(test: GameTestHelper) = launch(test, Direction.SOUTH, parcel = true, lintelOnly = true)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerBreakBlockedParcel(test: GameTestHelper) = breakBlocked(test, 1)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerBreakBlockedRun(test: GameTestHelper) = breakBlocked(test, 3)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerReplaceBlockedController(test: GameTestHelper) = breakBlocked(test, 3, replace = true)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerReplaceBlockedTail(test: GameTestHelper) = breakBlocked(test, 3, replace = true, cut = 2)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerCollectBlockedStart(test: GameTestHelper) = collectAtLip(test, atStart = true)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerCollectBlockedEnd(test: GameTestHelper) = collectAtLip(test, atStart = false)

    private fun collectAtLip(test: GameTestHelper, atStart: Boolean) {
        val head = BlockPos(2, 1, 2)
        val exit = if (atStart) head.west() else head.east(2)
        val roller = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        repeat(2) { test.setBlock(head.east(it), roller) }
        test.setBlock(exit, Blocks.OAK_SLAB)
        test.setBlock(exit.above(), Blocks.STONE)
        val deck = test.getBlockEntity<RollerConveyorBlockEntity>(head)
        deck.setSpeed(if (atStart) 60f else -60f)
        val inventory = checkNotNull(deck.inventory)
        val expected = parcel("Waiting at ${deck.blockPos}")
        val load = TransportedItemStack(expected.copy())
        load.beltPosition = if (atStart) .005f else 1.995f
        inventory.addItem(load)
        inventory.tick()
        val at = if (atStart) 0f else 2f
        check(inventory.transportedItems.single().beltPosition == at)
        val registries = test.level.registryAccess()
        inventory.read(inventory.write(registries), registries)
        fun endpoint(i: Int) = checkNotNull(test.getBlockEntity<RollerConveyorBlockEntity>(head.east(i)).handler())
        val slot = if (atStart) 0 else 1
        val port = endpoint(slot)
        check(ItemStack.matches(expected, port.getStackInSlot(0))) { "Load at $at is beyond the last hopper" }
        check(ItemStack.matches(expected, port.extractItem(0, 1, true)))
        check(endpoint(1 - slot).getStackInSlot(0).isEmpty)
        check(ItemStack.matches(expected, port.extractItem(0, 1, false)))
        check(port.extractItem(0, 1, false).isEmpty)
        test.setBlock(exit.above(), Blocks.AIR)
        test.runAfterDelay(2) {
            check(!inventory.hasCargo())
            check(test.level.getEntitiesOfClass(PackageEntity::class.java, test.bounds).isEmpty())
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerInternalSeamHasOneOwner(test: GameTestHelper) {
        val head = BlockPos(2, 1, 2)
        val roller = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        repeat(2) { test.setBlock(head.east(it), roller) }
        val deck = test.getBlockEntity<RollerConveyorBlockEntity>(head)
        val inventory = checkNotNull(deck.inventory)
        val expected = parcel("Seam at ${deck.blockPos}")
        val load = TransportedItemStack(expected.copy())
        load.beltPosition = 1f
        inventory.addItem(load)
        inventory.write(test.level.registryAccess())
        val earlier = checkNotNull(deck.handler())
        val later = checkNotNull(test.getBlockEntity<RollerConveyorBlockEntity>(head.east()).handler())
        check(later.extractItem(0, 1, false).isEmpty)
        check(ItemStack.matches(expected, earlier.extractItem(0, 1, false)))
        test.succeed()
    }

    private fun parcel(name: String): ItemStack {
        val style = PackageStyles.STANDARD_BOXES.first { it.style.width() == 12 && it.style.height() == 12 }
        return PackageItem.containing(mutableListOf(ItemStack(Items.COPPER_INGOT, 9))).transmuteCopy(style).also {
            PackageItem.addAddress(it, name)
        }
    }

    private fun breakBlocked(test: GameTestHelper, length: Int, replace: Boolean = false, cut: Int = 0) {
        val head = BlockPos(3 - length, 1, 2)
        val roller = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        repeat(length + 1) { i ->
            val p = head.east(i)
            test.setBlock(p.below(), Blocks.STONE)
            test.setBlock(p.above(), Blocks.STONE)
            test.setBlock(p, if (i < length) roller else Blocks.OAK_SLAB.defaultBlockState())
        }
        val deck = test.getBlockEntity<RollerConveyorBlockEntity>(head)
        if (length == 1) deck.setSpeed(-60f)
        else {
            // A live network must survive when a non-controller segment is cut.
            val motor = head.east().south()
            test.setBlock(motor, AllBlocks.CREATIVE_MOTOR.get().defaultBlockState()
                .setValue(BlockStateProperties.FACING, Direction.NORTH))
            val drive = test.getBlockEntity<CreativeMotorBlockEntity>(motor)
            drive.generatedSpeed.setValue(60)
            drive.updateGeneratedRotation()
            check(deck.hasNetwork() && deck.speed == -60f)
        }
        check(deck.deckLength == length && deck.movementFacing == Direction.EAST)
        val inventory = checkNotNull(deck.inventory)
        val expected = parcel("Break at ${deck.blockPos}")
        val load = TransportedItemStack(expected.copy())
        load.beltPosition = length - .005f
        inventory.addItem(load)
        inventory.tick()
        check(inventory.transportedItems.single() === load) { "The blocked exit should hold the parcel" }
        val cell = head.east(cut)
        if (replace) {
            test.setBlock(cell.south(), Blocks.STONE)
            test.setBlock(cell.north().below(), Blocks.STONE)
            test.setBlock(cell.north().above(), Blocks.STONE)
        }
        test.setBlock(cell, if (replace) Blocks.STONE else Blocks.AIR)
        val drops = test.level.getEntities(null, test.bounds) { it is PackageEntity || it is ItemEntity }
        check(drops.size == 1) { "Removing the controller released ${drops.size} drops for one waiting parcel" }
        val box = drops.single()
        check(box is PackageEntity && ItemStack.matches(expected, box.box))
        check(test.level.noBlockCollision(box, box.boundingBox.deflate(1e-6))) { "Parcel left inside a block" }
        if (replace) check(box.blockPosition() == test.absolutePos(cell.north()))
        if (cut > 0) check(deck.deckLength == cut && !deck.isRemoved)
        check(!inventory.hasCargo())
        test.succeed()
    }

    private fun launch(test: GameTestHelper, direction: Direction, parcel: Boolean,
                       slab: Boolean = false, lintelOnly: Boolean = false) {
        val level = test.level
        val start = BlockPos(2, 1, 2)
        val forward = direction.axisDirection == Direction.AxisDirection.POSITIVE
        val facing = if (forward) direction else direction.opposite
        test.setBlock(start, ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, facing))
        test.setBlock(start.above(), Blocks.STONE)
        for (i in 1..2) {
            val cell = start.relative(direction, i)
            test.setBlock(cell.below(), Blocks.STONE)
            if (!lintelOnly) test.setBlock(cell.above(), Blocks.STONE)
            if (slab) test.setBlock(cell, Blocks.OAK_SLAB)
        }

        val deck = test.getBlockEntity<RollerConveyorBlockEntity>(start)
        val inventory = checkNotNull(deck.inventory)
        val expected = if (parcel) parcel("Outlet at ${deck.blockPos}") else ItemStack(Items.BRICK, 4)
        val load = TransportedItemStack(expected.copy())
        load.beltPosition = if (forward) .995f else .005f
        (load as RollerMomentumAccess).`waterparked$setRollerSpeed`(if (forward) .125f else -.125f)
        inventory.addItem(load)
        inventory.tick()

        fun drops() = level.getEntities(null, test.bounds) { it is PackageEntity || it is ItemEntity }
        fun verify() {
            check(inventory.transportedItems.isEmpty())
            val drop = drops().single()
            val stack = when (drop) {
                is PackageEntity -> drop.box
                is ItemEntity -> drop.item
                else -> error("Unexpected drop")
            }
            check((drop is PackageEntity) == parcel && ItemStack.matches(expected, stack))
            check(level.noBlockCollision(drop, drop.boundingBox.deflate(1e-6))) { "Drop intersects the outlet" }
            check(drop.deltaMovement.x * direction.stepX + drop.deltaMovement.z * direction.stepZ > .0)
        }

        if (slab && parcel) {
            // Half a block of clearance fits a loose item but not a 12-pixel parcel.
            check(inventory.transportedItems.single() === load && drops().isEmpty())
            test.runAfterDelay(2) {
                check(inventory.transportedItems.single() === load && drops().isEmpty())
                for (i in 1..2) test.setBlock(start.relative(direction, i).above(), Blocks.AIR)
                test.runAfterDelay(2) {
                    verify()
                    test.succeed()
                }
            }
        } else {
            verify()
            if (lintelOnly) check(drops().single().y - deck.blockPos.y == .875)
            test.runAfterDelay(2) {
                verify()
                test.succeed()
            }
        }
    }
}
