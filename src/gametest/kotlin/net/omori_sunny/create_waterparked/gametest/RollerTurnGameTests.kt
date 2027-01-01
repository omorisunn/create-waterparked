package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllItems
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.GameType
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerTurnGameTests {
    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerTurnHead(test: GameTestHelper) = turn(test, Direction.EAST, 0)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerTurnMiddle(test: GameTestHelper) = turn(test, Direction.WEST, 1)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerTurnEnd(test: GameTestHelper) = turn(test, Direction.NORTH, 2)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerTurnIntoJunction(test: GameTestHelper) = turn(test, Direction.SOUTH, 1, true)

    private fun turn(test: GameTestHelper, facing: Direction, index: Int, junction: Boolean = false) {
        val level = test.level
        val middle = BlockPos(2, 2, 2)
        val across = facing.clockWise
        val cells = (-1..1).map { middle.relative(facing, it) }.toMutableList()
        if (junction) {
            cells.add(middle.relative(across.opposite))
            cells.add(middle.relative(across))
        }
        val stock = listOf(Items.IRON_INGOT, Items.COPPER_INGOT, Items.GOLD_INGOT, Items.DIAMOND, Items.EMERALD)
        val roller = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
        for ((i, pos) in cells.withIndex()) {
            test.setBlock(pos, roller.setValue(RollerConveyorBlock.HORIZONTAL_FACING, if (i < 3) facing else across))
        }
        fun segment(pos: BlockPos) = test.getBlockEntity<RollerConveyorBlockEntity>(pos)
        for ((i, pos) in cells.withIndex()) {
            val port = checkNotNull(segment(pos).handler())
            check(port.insertItem(0, ItemStack(stock[i]), false).isEmpty)
        }

        // Each original cell must still hold its own load, even when two new neighbours join.
        fun positions(): List<Float> {
            val inventories = cells.map { checkNotNull(segment(it).inventory) }.distinct()
            inventories.forEach { it.write(level.registryAccess()) }
            check(inventories.sumOf { it.transportedItems.size } == cells.size)
            check(level.getEntitiesOfClass(ItemEntity::class.java, test.bounds).isEmpty())
            return cells.mapIndexed { i, pos ->
                val member = segment(pos)
                val cargo = checkNotNull(member.inventory?.getStackAtOffset(member.index)) { "Empty roller at $pos" }
                check(cargo.stack.`is`(stock[i]) && cargo.stack.count == 1) { "Wrong cargo at $pos" }
                cargo.beltPosition - member.index
            }
        }
        val before = positions()
        val player = test.makeMockPlayer(GameType.SURVIVAL)
        player.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack())
        val pos = test.absolutePos(cells[index])
        player.setPos(Vec3.atCenterOf(pos.above()))
        val hit = BlockHitResult(Vec3.atBottomCenterOf(pos).add(.0, 3.0 / 16, .0), Direction.UP, pos, false)
        val result = level.getBlockState(pos).useItemOn(player.mainHandItem, level, player, MAIN_HAND, hit)
        check(result.consumesAction() || player.mainHandItem.item.useOn(UseOnContext(player, MAIN_HAND, hit)).consumesAction())
        val changed = segment(cells[index])
        check(changed.deckFacing == across && changed.deckLength == (if (junction) 3 else 1))
        check(positions() == before)
        test.runAfterDelay(2) {
            positions()
            test.succeed()
        }
    }
}
