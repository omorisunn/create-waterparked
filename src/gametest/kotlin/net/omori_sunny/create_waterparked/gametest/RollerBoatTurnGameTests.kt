package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.GameType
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
object RollerBoatTurnGameTests {
    @JvmStatic
    @GameTest(template = "current_basin")
    fun rollerRaftTurnsRight(test: GameTestHelper) =
        turn(test, Direction.NORTH, Direction.EAST, 176f, large = false)

    @JvmStatic
    @GameTest(template = "current_basin")
    fun rollerFamilyTurnsLeft(test: GameTestHelper) =
        turn(test, Direction.WEST, Direction.SOUTH, 240f, large = true)

    private fun turn(test: GameTestHelper, incoming: Direction, outgoing: Direction, rpm: Float, large: Boolean) {
        val corner = BlockPos(9, 2, 9)
        fun row(start: BlockPos, facing: Direction, length: Int): RollerConveyorBlockEntity {
            val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState().setValue(RollerConveyorBlock.HORIZONTAL_FACING, facing)
            repeat(length) { test.setBlock(start.relative(facing, it), state) }
            return test.getBlockEntity(start)
        }
        val first = row(corner.relative(incoming.opposite, 4), incoming, 4)
        val second = row(corner, outgoing, 6)
        val rider = test.makeMockPlayer(GameType.SURVIVAL)
        val item = if (large) ModItems.INFLATABLE_BOAT_2X2 else ModItems.INFLATABLE_BOAT_1X2
        val axis = Vec3.atLowerCornerOf(incoming.normal)
        val exit = Vec3.atLowerCornerOf(outgoing.normal)
        val centre = Vec3.atBottomCenterOf(second.blockPos).add(.0, RollerDeckFace.UPPER.surface - .02, .0)
        val start = centre.subtract(axis.scale(2.5))

        fun watch(previous: Vec3) {
            first.setSpeed((incoming.stepZ - incoming.stepX) * rpm)
            second.setSpeed((outgoing.stepZ - outgoing.stepX) * rpm)
            val boat = checkNotNull(rider.vehicle as? InflatableBoat1x2Entity)
            val step = boat.position().subtract(previous)
            check(abs(step.x) + abs(step.z) <= rpm / 480.0 + 1e-5)
            val rel = boat.position().subtract(centre)
            check(abs(rel.y) < 1e-5) { "Raft fell off a corner at $rel" }
            if (rel.dot(exit) > 3) {
                check(abs(rel.dot(axis)) < 1e-5)
                check(RaftPose.flat(boat.yRot).forward.dot(exit) > .999)
                check(boat.boundingBox == boat.placementBox(boat.yRot))
                test.succeed()
            } else {
                val now = boat.position()
                test.runAfterDelay(1) { watch(now) }
            }
        }

        test.runAfterDelay(5) {
            check(item.deploy(test.level, ItemStack(item), start, incoming.toYRot(), rider))
            watch(start)
        }
    }
}
