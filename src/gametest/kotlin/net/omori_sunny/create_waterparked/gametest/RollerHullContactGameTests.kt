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
import net.omori_sunny.create_waterparked.content.raft.RaftClearance
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity
import net.omori_sunny.create_waterparked.content.roller.RollerDeckFace
import net.omori_sunny.create_waterparked.content.roller.RollerMotion

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerHullContactGameTests {
    @JvmStatic
    @GameTest(template = "current_basin")
    fun rollerHullOwnsOneContact(test: GameTestHelper) {
        val level = test.level
        val cell = BlockPos(9, 1, 9)
        for (z in -1..1) {
            val facing = if (z == 0) Direction.EAST else Direction.WEST
            val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
                .setValue(RollerConveyorBlock.HORIZONTAL_FACING, facing)
            for (x in -3..3) test.setBlock(cell.offset(x, 0, z), state)
        }
        test.getBlockEntity<RollerConveyorBlockEntity>(cell.west(3)).setSpeed(-64f)
        val middle = test.absolutePos(cell)
        val y = RollerDeckFace.UPPER.surface + RaftClearance.HALF_HEIGHT - InflatableBoat1x2Entity.CENTRE_OFFSET_Y
        val start = Vec3.atBottomCenterOf(middle).add(.0, y, .0)
        val rider = test.makeMockPlayer(GameType.SURVIVAL)
        for (item in listOf(ModItems.INFLATABLE_BOAT_1X2, ModItems.INFLATABLE_BOAT_2X2)) {
            val boat = checkNotNull(item.prepare(level, ItemStack(item), start, Direction.EAST.toYRot()))
            check(rider.startRiding(boat, true))
            val motion = (boat as RollerMotion.Access).`waterparked$rollerMotion`()
            for (advance in listOf(.0, .5 - 1e-6, .5, .5 + 1e-6, 3.75)) {
                boat.setPos(start.add(advance, .0, .0))
                val box = boat.boundingBox.deflate(1e-6)
                val cells = BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ),
                    BlockPos.containing(box.maxX, box.maxY, box.maxZ)).map { it.immutable() }
                // Once the centre clears the end, only the departing stern has support.
                val owner = if (advance > 3.5) middle.east(3) else boat.blockPosition()
                for (order in listOf(cells, cells.asReversed())) {
                    boat.tickCount++
                    for (pos in order) level.getBlockState(pos).entityInside(level, pos, boat)
                    check(RollerMotion.steeringDeck(boat)?.blockPos == owner) {
                        "Wrong roller owner at $advance blocks from the centre"
                    }
                    check(motion.claim(boat.tickCount + 1) == owner)
                    check(motion.claim(boat.tickCount + 1) == null)
                }
            }
            rider.stopRiding()
        }
        test.succeed()
    }
}
