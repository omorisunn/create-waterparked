package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerPlacementGameTests {
    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerBelowAnotherRun(test: GameTestHelper) = place(test, Direction.UP, false)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerBelowAnotherRunInWater(test: GameTestHelper) = place(test, Direction.UP, true)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerAgainstWall(test: GameTestHelper) = place(test, Direction.SOUTH, false)

    private fun place(test: GameTestHelper, face: Direction, wet: Boolean) {
        val target = BlockPos(2, 2, 2)
        val head = target.west()
        val support = target.relative(face.opposite)
        // A second row points at the cell beyond the placement, one storey up or across a gap.
        val other = if (face == Direction.UP) target.above().north() else target.south(2)
        val heading = if (face == Direction.UP) Direction.SOUTH else Direction.NORTH
        val roller = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
        test.setBlock(support, Blocks.STONE)
        test.setBlock(head, roller.setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST))
        test.setBlock(other, roller.setValue(RollerConveyorBlock.HORIZONTAL_FACING, heading))
        if (wet) test.setBlock(target, Blocks.WATER)
        fun segment(pos: BlockPos) = test.getBlockEntity<RollerConveyorBlockEntity>(pos)
        val first = segment(head)
        val copper = ItemStack(Items.COPPER_INGOT)
        check(checkNotNull(first.handler()).insertItem(0, copper, false).isEmpty)

        val player = test.makeMockPlayer(GameType.SURVIVAL)
        player.setPos(Vec3.atCenterOf(test.absolutePos(target.east(2))))
        val held = ItemStack(ModItems.ROLLER_CONVEYOR)
        player.setItemInHand(MAIN_HAND, held)
        val pos = test.absolutePos(support)
        val hit = BlockHitResult(Vec3.atCenterOf(pos).relative(face, .5), face, pos, false)
        check(held.item.useOn(UseOnContext(player, MAIN_HAND, hit)).consumesAction() && held.isEmpty)

        val end = segment(target)
        check(first.deckLength == 2 && end.deckFacing == Direction.EAST && end.index == 1)
        check(segment(other).deckLength == 1 && segment(other).deckFacing == heading)
        check(test.getBlockState(target).fluidState.isSource == wet)
        val inventory = checkNotNull(first.inventory)
        check(end.inventory === inventory)
        inventory.write(test.level.registryAccess())
        val load = inventory.transportedItems.single()
        check(load.stack.`is`(Items.COPPER_INGOT) && load.stack.count == 1 && load.beltPosition < 1f)
        test.succeed()
    }
}
