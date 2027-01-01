package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.entity.Pose
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.raft.RaftPose
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity
import net.omori_sunny.create_waterparked.content.roller.RollerDeckFace
import kotlin.math.abs

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerPassengerClearanceGameTests {
    @JvmStatic
    @GameTest(template = "current_basin", timeoutTicks = 160)
    fun rollerFrontSeatBeam(test: GameTestHelper) = bridge(test, family = false, riders = 1, post = true)

    @JvmStatic
    @GameTest(template = "current_basin", timeoutTicks = 160)
    fun rollerOccupiedSideSeat(test: GameTestHelper) = bridge(test, family = true, riders = 4, post = false)

    @JvmStatic
    @GameTest(template = "current_basin", timeoutTicks = 160)
    fun rollerEmptySideSeat(test: GameTestHelper) = bridge(test, family = true, riders = 1, post = false)

    @JvmStatic
    @GameTest(template = "current_basin", timeoutTicks = 160)
    fun rollerPostBetweenSeats(test: GameTestHelper) = bridge(test, family = true, riders = 4, post = true)

    @JvmStatic
    @GameTest(template = "current_basin")
    fun rollerCornerBeam(test: GameTestHelper) {
        val corner = BlockPos(9, 2, 9)
        fun row(start: BlockPos, facing: Direction): RollerConveyorBlockEntity {
            val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
                .setValue(RollerConveyorBlock.HORIZONTAL_FACING, facing)
            repeat(5) { test.setBlock(start.relative(facing, it), state) }
            return test.getBlockEntity(start)
        }
        val incoming = row(corner.south(5), Direction.NORTH)
        val outgoing = row(corner, Direction.EAST)
        val beam = corner.east().above()
        test.setBlock(beam, Blocks.STONE)
        val driver = test.rollerDriver()
        val item = ModItems.INFLATABLE_BOAT_1X2
        val center = Vec3.atBottomCenterOf(outgoing.blockPos).add(.0, RollerDeckFace.UPPER.surface - .02, .0)
        val start = center.add(.0, .0, 2.5)
        var stopped = 0
        fun watch(boat: InflatableBoat1x2Entity) {
            incoming.setSpeed(-240f)
            outgoing.setSpeed(-240f)
            check(driver.vehicle === boat)
            checkSeats(boat)
            val here = boat.position().subtract(center)
            val forward = RaftPose.flat(boat.yRot).forward
            if (stopped < 5 && here.z < .25) {
                check(abs(here.x) < 1e-5 && forward.z < -.999) { "Turned the rider into a low beam at $here" }
                if (++stopped == 5) test.setBlock(beam, Blocks.AIR)
            } else if (here.x > 2) {
                check(stopped == 5 && forward.x > .999 && abs(here.z) < 1e-5)
                driver.stopRiding()
                test.succeed()
                return
            }
            test.runAfterDelay(1) { watch(boat) }
        }
        test.runAfterDelay(5) {
            check(item.deploy(test.level, ItemStack(item), start, Direction.NORTH.toYRot(), driver))
            watch(checkNotNull(driver.vehicle as? InflatableBoat1x2Entity))
        }
    }

    internal fun checkSeats(boat: InflatableBoat1x2Entity) {
        for (rider in boat.passengers) {
            val seat = boat.position().add(boat.seatOffset(rider))
            val occupied = rider.getDimensions(Pose.STANDING)
                .makeBoundingBox(seat.subtract(rider.getVehicleAttachmentPoint(boat))).setMinY(seat.y)
            check(boat.level().noBlockCollision(rider, occupied.deflate(1e-6))) {
                "A roller moved a passenger into the beam at $seat"
            }
        }
    }

    private fun bridge(test: GameTestHelper, family: Boolean, riders: Int, post: Boolean) {
        val level = test.level
        val head = BlockPos(8, 2, 9)
        test.rollerPool(head.below(), Direction.WEST, 1, 7)
        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        repeat(8) { test.setBlock(head.east(it), state) }
        val beam = head.east(3).above().let { if (post) it else it.south() }
        test.setBlock(beam, if (post) Blocks.IRON_BARS else Blocks.STONE)
        val deck = test.getBlockEntity<RollerConveyorBlockEntity>(head)
        val stop = if (post) !family else riders > 1
        val driver = test.rollerDriver()
        val base = Vec3.atBottomCenterOf(deck.blockPos)
        val origin = base.add(-4.0, -1 + 8.0 / 9 - .0625 - .02, .0)
        val item = if (family) ModItems.INFLATABLE_BOAT_2X2 else ModItems.INFLATABLE_BOAT_1X2
        var still = 0
        var cleared = false

        fun watch(boat: InflatableBoat1x2Entity, previous: Double) {
            driver.zza = 1f
            deck.setSpeed(-240f)
            check(boat.isAlive && driver.vehicle === boat && boat.passengers.size == riders)
            val along = boat.x - base.x
            checkSeats(boat)
            if (stop && !cleared) {
                check(along < 2.9) { "The roller skipped the beam" }
                still = if (along > 1.0 && abs(along - previous) < 1e-7) still + 1 else 0
                if (still >= 4) {
                    check(abs(boat.deltaMovement.x) < 1e-6)
                    test.setBlock(beam, Blocks.AIR)
                    cleared = true
                }
            } else if (along > 5.0) {
                check(boat.onGround())
                for (rider in boat.passengers.toList()) rider.stopRiding()
                test.succeed()
                return
            }
            test.runAfterDelay(1) { watch(boat, along) }
        }

        test.runAfterDelay(5) {
            check(item.deploy(level, ItemStack(item), origin, Direction.EAST.toYRot(), driver))
            val boat = checkNotNull(driver.vehicle as? InflatableBoat1x2Entity)
            repeat(riders - 1) { check(test.makeMockPlayer(GameType.SURVIVAL).startRiding(boat, true)) }
            watch(boat, -4.0)
        }
    }
}
