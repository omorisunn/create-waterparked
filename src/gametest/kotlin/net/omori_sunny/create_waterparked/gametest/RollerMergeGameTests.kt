package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.*

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerMergeGameTests {
    @JvmStatic
    @GameTest(template = "pool_test")
    fun joiningAnOpposingRow(test: GameTestHelper) = merge(test, false)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun reversingASingleHead(test: GameTestHelper) = merge(test, true)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun pendingLoadsFollowRebuiltRows(test: GameTestHelper) {
        val pos = BlockPos(2, 2, 2)
        test.setBlock(pos, ModBlocks.ROLLER_CONVEYOR)
        val inventory = checkNotNull(test.getBlockEntity<RollerConveyorBlockEntity>(pos).inventory)
        val waiting = TransportedItemStack(ItemStack(Items.COPPER_INGOT))
        val idle = TransportedItemStack(ItemStack(Items.IRON_INGOT))
        val preview = TransportedItemStack(ItemStack(Items.GOLD_INGOT))
        (waiting as RollerMomentumAccess).`waterparked$setRollerSpeed`(-1f)
        (preview as RollerMomentumAccess).`waterparked$setRollerSpeed`(.5f)
        inventory.addItem(waiting)
        inventory.addItem(idle)
        inventory.lazyClientItem = preview
        inventory.shiftBy(2)
        check(waiting.`waterparked$rollerSpeed`() == -1f && preview.`waterparked$rollerSpeed`() == .5f)
        inventory.mirrorAbout(3)
        check(waiting.`waterparked$rollerSpeed`() == 1f && preview.`waterparked$rollerSpeed`() == -.5f)
        check((idle as RollerMomentumAccess).`waterparked$rollerSpeed`() == RollerMomentum.NO_LANDING)
        test.succeed()
    }

    private fun merge(test: GameTestHelper, keepsHead: Boolean) {
        val start = BlockPos(1, 2, 2)
        val oldPos = if (keepsHead) start else start.east(2)
        val roller = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
        val east = roller.setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        if (!keepsHead) test.setBlock(start, east)
        test.setBlock(oldPos, roller.setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.WEST))
        val old = test.getBlockEntity<RollerConveyorBlockEntity>(oldPos)
        val released = checkNotNull(old.inventory)
        fun load(position: Float, speed: Float, face: RollerDeckFace): TransportedItemStack {
            val stack = TransportedItemStack(ItemStack(Items.ANDESITE))
            stack.beltPosition = position
            stack.prevBeltPosition = position - speed
            (stack as RollerMomentumAccess).`waterparked$setRollerSpeed`(speed)
            stack.`waterparked$setDeckLane`(face.lane)
            return stack
        }
        val upper = load(.375f, .125f, RollerDeckFace.UPPER)
        val lower = load(.75f, -.125f, RollerDeckFace.LOWER)
        released.transportedItems.add(upper)
        released.addItem(lower)
        val before = old.vectorForOffset(upper.beltPosition)
        val previous = old.vectorForOffset(lower.prevBeltPosition)

        // Placing the missing segment aligns both runs. World positions and velocity must survive.
        test.setBlock(start.east(), east)
        val head = test.getBlockEntity<RollerConveyorBlockEntity>(start)
        check(head.deckFacing == Direction.EAST && head.deckLength == if (keepsHead) 2 else 3)
        val joined = checkNotNull(head.inventory)
        joined.write(test.level.registryAccess())
        check(joined.transportedItems.size == 2)
        check(head.vectorForOffset(upper.beltPosition) == before && head.vectorForOffset(lower.prevBeltPosition) == previous) {
            "Joining rows moved cargo to ${upper.beltPosition} or ${lower.prevBeltPosition} in ${head.deckLength} cells"
        }
        check((upper as RollerMomentumAccess).`waterparked$rollerSpeed`() == -.125f &&
            (lower as RollerMomentumAccess).`waterparked$rollerSpeed`() == .125f) {
            "Joining rows reversed the world velocity of an incoming stack"
        }
        check(joined.faceOf(upper) == RollerDeckFace.UPPER && joined.faceOf(lower) == RollerDeckFace.LOWER)
        joined.tick()
        check(head.vectorForOffset(upper.beltPosition).x < before.x)
        test.succeed()
    }
}
