package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.kinetics.belt.BeltBlock
import com.simibubi.create.content.kinetics.belt.BeltBlockEntity
import com.simibubi.create.content.kinetics.belt.BeltPart
import com.simibubi.create.content.kinetics.belt.BeltSlope
import com.simibubi.create.content.kinetics.belt.transport.BeltMovementHandler
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.raft.RaftPose
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.roller.BoatDeckInteraction
import kotlin.math.abs

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerBeltRiderGameTests {
    @JvmStatic @GameTest(template = "current_basin")
    fun rollerBeltFrontSeat(test: GameTestHelper) = bridge(test, family = false, riders = 1)

    @JvmStatic @GameTest(template = "current_basin")
    fun rollerBeltFullFamily(test: GameTestHelper) = bridge(test, family = true, riders = 4, rpm = 256)

    @JvmStatic @GameTest(template = "current_basin")
    fun rollerBeltEmptySide(test: GameTestHelper) = bridge(test, family = true, riders = 1)

    @JvmStatic @GameTest(template = "current_basin")
    fun rollerBeltCorner(test: GameTestHelper) = bridge(test, family = true, riders = 4, corner = true)

    @JvmStatic @GameTest(template = "current_basin")
    fun rollerBeltAscent(test: GameTestHelper) = incline(test, 1)

    @JvmStatic @GameTest(template = "current_basin")
    fun rollerBeltDescent(test: GameTestHelper) = incline(test, -1)

    private fun row(test: GameTestHelper, head: BlockPos, length: Int, direction: Direction = Direction.EAST,
                    rpm: Int = 120, grade: Int = 0): BeltBlockEntity {
        val slope = when (grade) {
            1 -> BeltSlope.UPWARD
            -1 -> BeltSlope.DOWNWARD
            else -> BeltSlope.HORIZONTAL
        }
        val belt = AllBlocks.BELT.get().defaultBlockState().setValue(BeltBlock.HORIZONTAL_FACING, direction)
            .setValue(BeltBlock.SLOPE, slope)
        for (i in 0 until length) {
            val part = when (i) {
                0 -> BeltPart.START
                length - 1 -> BeltPart.END
                else -> BeltPart.MIDDLE
            }
            test.setBlock(head.relative(direction, i).above(grade * i), belt.setValue(BeltBlock.PART, part))
        }
        BeltBlock.initBelt(test.level, test.absolutePos(head))
        val motor = if (direction == Direction.EAST) head.south() else head.south(length - 1).west()
        test.setBlock(motor, AllBlocks.CREATIVE_MOTOR.get().defaultBlockState()
            .setValue(BlockStateProperties.FACING, direction.counterClockWise))
        val drive = test.getBlockEntity<CreativeMotorBlockEntity>(motor)
        drive.generatedSpeed.setValue(rpm)
        drive.updateGeneratedRotation()
        val controller = test.getBlockEntity<BeltBlockEntity>(head)
        check(controller.hasNetwork() && controller.beltLength == length && controller.movementFacing == direction)
        return controller
    }

    private fun board(test: GameTestHelper, belt: BeltBlockEntity, family: Boolean, riders: Int): InflatableBoat1x2Entity {
        val driver = test.rollerDriver()
        val item = if (family) ModItems.INFLATABLE_BOAT_2X2 else ModItems.INFLATABLE_BOAT_1X2
        val load = TransportedItemStack(ItemStack(item))
        load.beltPosition = 2.5f
        belt.inventory.transportedItems.add(load)
        check(BoatDeckInteraction.takeBelt(test.level, belt.blockPos.east(2), driver))
        val boat = checkNotNull(driver.vehicle as? InflatableBoat1x2Entity)
        repeat(riders - 1) { check(test.makeMockPlayer(GameType.SURVIVAL).startRiding(boat, true)) }
        return boat
    }

    private fun bridge(test: GameTestHelper, family: Boolean, riders: Int, corner: Boolean = false, rpm: Int = 120) {
        val head = BlockPos(3, 2, 5)
        val belt = row(test, head, if (corner) 6 else 11, rpm = rpm)
        if (corner) row(test, head.east(6), 9, Direction.SOUTH)
        val beam = head.east(if (corner) 6 else 5).above(2).south(if (family) 1 else 0)
        test.setBlock(beam, Blocks.STONE)
        val start = Vec3.atBottomCenterOf(belt.blockPos.east(2))
        var cleared = family && riders == 1
        var still = 0
        var previous = -1.0
        var nudged = false
        test.runAfterDelay(5) {
            val boat = board(test, belt, family, riders)
            // Create saves and restores the step height as a float.
            val height = boat.getAttributeBaseValue(Attributes.STEP_HEIGHT).toFloat()
            val driver = boat.firstPassenger
            fun watch() {
                check(boat.isAlive && boat.firstPassenger === driver && boat.passengers.size == riders) {
                    "Belt separated a rider from the raft"
                }
                val restored = boat.getAttributeBaseValue(Attributes.STEP_HEIGHT).toFloat()
                check(restored == height) { "Belt changed the raft's step height from $height to $restored" }
                RollerPassengerClearanceGameTests.checkSeats(boat)
                val x = boat.x - start.x
                val z = boat.z - start.z
                if (!corner) check(abs(z) < 1e-6) { "Raft drifted $z blocks off its centre line" }
                if (!cleared) {
                    // Also exercise residual speed arriving from a ramp.
                    if (!family && x >= 1.5 && !nudged) {
                        boat.setDeltaMovement(.48, .0, .0)
                        nudged = true
                    }
                    check(x < if (corner) 4.0 else 2.0) { "Belt passed through a beam at x=$x" }
                    still = if (x > 1.0 && abs(x - previous) < 1e-7) still + 1 else 0
                    if (still >= 4) {
                        check(boat.deltaMovement.horizontalDistanceSqr() < 1e-12) { "Stopped raft retained forward speed" }
                        if (!family) check(nudged)
                        test.setBlock(beam, Blocks.AIR)
                        cleared = true
                    }
                } else if ((if (corner) z else x) > 5.0) {
                    if (corner) check(abs(x - 4) < .01 && RaftPose.flat(boat.yRot).forward.z > .99)
                    check(belt.inventory.transportedItems.isEmpty()) { "Boarding left the raft item on the belt" }
                    boat.ejectPassengers()
                    test.succeed()
                    return
                }
                previous = x
                test.runAfterDelay(1) { watch() }
            }
            watch()
        }
    }

    private fun incline(test: GameTestHelper, grade: Int) {
        val head = BlockPos(2, 2 - grade, 9)
        val belt = row(test, head, 5)
        row(test, head.east(5), 3, grade = grade)
        row(test, head.east(8).above(2 * grade), 6)
        test.runAfterDelay(5) {
            val boat = board(test, belt, family = false, riders = 1)
            val start = boat.position()
            fun watch() {
                check(boat.isAlive && boat.isVehicle)
                if (boat.x - start.x > 7.0) {
                    check(abs(boat.y - start.y - 2 * grade) < .05)
                    boat.ejectPassengers()
                    test.succeed()
                    return
                }
                test.runAfterDelay(1) { watch() }
            }
            watch()
        }
    }

    @JvmStatic @GameTest(template = "current_basin")
    fun rollerBeltNarrowExit(test: GameTestHelper) {
        val head = BlockPos(2, 2, 9)
        val belt = row(test, head, 13)
        for (i in 8..12) {
            test.setBlock(head.east(i).north(), Blocks.STONE)
            test.setBlock(head.east(i).south(), Blocks.STONE)
        }
        val start = Vec3.atBottomCenterOf(belt.blockPos.east(2)).add(.0, 13.0 / 16 - .02, .0)
        val driver = test.rollerDriver()
        val item = ModItems.INFLATABLE_BOAT_1X2
        test.runAfterDelay(5) {
            check(item.deploy(test.level, ItemStack(item), start.add(.0, .0, .27), .0f, driver))
            val boat = checkNotNull(driver.vehicle as? InflatableBoat1x2Entity)
            fun watch() {
                check(boat.isAlive && driver.vehicle === boat)
                if (boat.x - start.x > 7.0) {
                    check(abs(boat.z - start.z) < 1e-6 && abs(boat.boundingBox.zsize - 1) < 1e-6)
                    boat.ejectPassengers()
                    test.succeed()
                    return
                }
                test.runAfterDelay(1) { watch() }
            }
            watch()
        }
    }

    @JvmStatic @GameTest(template = "current_basin")
    fun rollerBeltOtherLoads(test: GameTestHelper) {
        val belt = row(test, BlockPos(3, 2, 9), 12)
        test.runAfterDelay(5) {
            val level = test.level
            val cell = belt.blockPos.east(2)
            val at = Vec3.atBottomCenterOf(cell).add(.0, 13.0 / 16, .0)
            val player = test.makeMockPlayer(GameType.SURVIVAL)
            player.setPos(at)
            val info = BeltMovementHandler.TransportedEntityInfo(cell, level.getBlockState(cell))
            BeltMovementHandler.transportEntity(belt, player, info)
            check(abs(player.x - at.x - .25) < 1e-6)

            val item = ModItems.INFLATABLE_BOAT_1X2
            check(item.deploy(level, ItemStack(item), at.add(.0, -.02, .0), Direction.EAST.toYRot()))
            val drop = ItemEntity(level, at.x + 3, at.y, at.z, ItemStack(Items.COPPER_INGOT, 5))
            drop.deltaMovement = Vec3.ZERO
            check(level.addFreshEntity(drop))
            test.runAfterDelay(10) {
                val loads = belt.inventory.transportedItems
                check(loads.single { it.stack.item == item }.beltPosition > 3f)
                check(loads.single { it.stack.item == Items.COPPER_INGOT }.stack.count == 5 && !drop.isAlive)
                test.succeed()
            }
        }
    }
}
