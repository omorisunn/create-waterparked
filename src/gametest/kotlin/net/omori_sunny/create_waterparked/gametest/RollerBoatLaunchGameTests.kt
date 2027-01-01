package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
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

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerBoatLaunchGameTests {
    @JvmStatic
    @GameTest(template = "current_basin")
    fun rollerSingleLaneLaunch(test: GameTestHelper) = launch(test, Direction.EAST)

    @JvmStatic
    @GameTest(template = "current_basin")
    fun rollerReverseLaneLaunch(test: GameTestHelper) = launch(test, Direction.NORTH)

    @JvmStatic
    @GameTest(template = "current_basin")
    fun rollerFamilyPoolLaunch(test: GameTestHelper) = launch(test, Direction.WEST, family = true)

    @JvmStatic
    @GameTest(template = "current_basin")
    fun rollerLaunchUnderBeam(test: GameTestHelper) = launch(test, Direction.SOUTH, low = true)

    @JvmStatic
    @GameTest(template = "current_basin")
    fun rollerLaunchBehindHull(test: GameTestHelper) = launch(test, Direction.EAST, occupied = true)

    private fun launch(test: GameTestHelper, direction: Direction, family: Boolean = false,
                       low: Boolean = false, occupied: Boolean = false) {
        val start = BlockPos(9, 3, 9)
        val forward = direction.axisDirection == Direction.AxisDirection.POSITIVE
        val facing = if (forward) direction else direction.opposite
        val width = if (family) 2 else 1
        val level = test.level
        test.rollerPool(start.below(), direction, 1, 8)
        for (i in 0..7) {
            val cell = start.relative(direction, i)
            for (side in listOf(direction.clockWise, direction.counterClockWise)) {
                val wall = cell.relative(side, width)
                for (y in -1..1) test.setBlock(wall.above(y), Blocks.STONE)
            }
            if (low && i <= 3) test.setBlock(cell.above(), Blocks.STONE)
        }
        test.setBlock(start, ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, facing))
        val deck = test.getBlockEntity<RollerConveyorBlockEntity>(start)
        val inventory = checkNotNull(deck.inventory)
        val origin = Vec3.atBottomCenterOf(deck.blockPos)
        val along = Vec3.atLowerCornerOf(direction.normal)
        val item = if (family) ModItems.INFLATABLE_BOAT_2X2 else ModItems.INFLATABLE_BOAT_1X2
        val expected = ItemStack(item).apply {
            set(DataComponents.CUSTOM_NAME, Component.literal("Outlet at ${deck.blockPos}"))
        }
        val parked = if (occupied) {
            val at = origin.add(along.scale(1.0)).add(.0, .25, .0)
            checkNotNull(item.prepare(level, ItemStack(item), at, direction.toYRot())).also {
                it.setNoGravity(true)
                check(level.addFreshEntity(it))
            }
        } else null
        val load = TransportedItemStack(expected.copy())
        load.beltPosition = if (forward) .995f else .005f
        val rpm = (direction.stepZ - direction.stepX) * 120f
        deck.setSpeed(rpm)
        inventory.addItem(load)
        inventory.tick()
        fun hull(): InflatableBoat1x2Entity {
            val entities = level.getEntities(null, test.bounds) { it is ItemEntity || it is InflatableBoat1x2Entity }
            val boat = entities.singleOrNull() as? InflatableBoat1x2Entity
            check(boat != null) { "Expected an inflated $width-wide hull in the lane, got $entities" }
            check(ItemStack.matches(expected, boat.createItemStack()))
            check(RaftPose.flat(boat.yRot).forward.dot(along) > .999) { "Wrong launch yaw ${boat.yRot}" }
            check(level.noBlockCollision(boat, boat.boundingBox.deflate(1e-6)))
            return boat
        }
        fun verify() {
            check(!inventory.hasCargo()) { "A free outlet held ${inventory.transportedItems.size} boats" }
            val boat = hull()
            check(boat.deltaMovement.dot(along) > .1) { "A deployed hull lost its launch speed: ${boat.deltaMovement}" }
            // Hold the drive just as a connected shaft would. Create disconnects
            // this isolated test roller when validating its network after tick one.
            fun advance(remaining: Int) {
                if (remaining > 0) {
                    deck.setSpeed(rpm)
                    test.runAfterDelay(1) { advance(remaining - 1) }
                    return
                }
                check(hull() === boat && boat.isInWater) { "Launch missed the pool at ${boat.position()}" }
                check(boat.position().subtract(origin).dot(along) > 2.5) { "Stalled at ${boat.position()}" }
                test.succeed()
            }
            advance(15)
        }
        if (parked == null) verify()
        else {
            check(inventory.transportedItems.single() === load)
            test.runAfterDelay(3) {
                check(inventory.transportedItems.single() === load)
                check(level.getEntitiesOfClass(ItemEntity::class.java, test.bounds).isEmpty())
                parked.discard()
                deck.setSpeed(rpm)
                test.runAfterDelay(3) { verify() }
            }
        }
    }
}
