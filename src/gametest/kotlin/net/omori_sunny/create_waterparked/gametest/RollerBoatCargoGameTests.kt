package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.crafting.CraftingBookCategory
import net.minecraft.world.item.crafting.CraftingInput
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2DyeRecipe
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat2x2Entity
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerBoatCargoGameTests {
    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerTandemStack(test: GameTestHelper) = launch(test, false)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerFamilyStack(test: GameTestHelper) = launch(test, true)

    private fun launch(test: GameTestHelper, large: Boolean) {
        val world = test.level
        val station = BlockPos(2, 2, 2)
        val pos = test.absolutePos(station)
        val item = if (large) ModItems.INFLATABLE_BOAT_2X2 else ModItems.INFLATABLE_BOAT_1X2
        val named = ItemStack(item).apply { set(DataComponents.CUSTOM_NAME, Component.literal("Summer Run")) }
        val grid = CraftingInput.of(2, 1, listOf(named, ItemStack(Items.CYAN_DYE)))
        val recipe = InflatableBoat1x2DyeRecipe(CraftingBookCategory.MISC)
        check(recipe.matches(grid, world))
        val boat = recipe.assemble(grid, world.registryAccess())
        check(boat.has(DataComponents.DYED_COLOR) && boat.has(DataComponents.CUSTOM_NAME))
        val pair = boat.copyWithCount(2)
        test.setBlock(station, ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST))
        val deck = test.getBlockEntity<RollerConveyorBlockEntity>(station)
        val port = checkNotNull(deck.handler())
        check(port.insertItem(0, pair.copy(), false).isEmpty)
        val player = test.makeMockPlayer(GameType.SURVIVAL)
        player.setPos(Vec3.atBottomCenterOf(pos.north(2)))
        val hit = BlockHitResult(Vec3.atBottomCenterOf(pos).add(.0, 3.0 / 16, .0), Direction.UP, pos, false)
        fun stock(): ItemStack {
            deck.inventory!!.write(world.registryAccess())
            return port.getStackInSlot(0)
        }
        fun hulls() = world.getEntitiesOfClass(InflatableBoat1x2Entity::class.java, test.bounds).filter { it.isAlive }
        fun click() {
            check(player.mainHandItem.isEmpty)
            check(deck.blockState.useItemOn(ItemStack.EMPTY, world, player, MAIN_HAND, hit).consumesAction())
        }

        test.setBlock(station.east(), Blocks.STONE)
        check(ItemStack.matches(stock(), pair))
        click()
        check(ItemStack.matches(stock(), pair) && !player.isPassenger && hulls().isEmpty())
        test.setBlock(station.east(), Blocks.AIR)
        click()
        val launched = hulls().single()
        check(player.vehicle === launched && (launched is InflatableBoat2x2Entity) == large)
        check(ItemStack.matches(launched.createItemStack(), boat) && ItemStack.matches(stock(), boat))

        player.stopRiding()
        player.isShiftKeyDown = true
        check(launched.interact(player, MAIN_HAND).consumesAction())
        check(ItemStack.matches(player.mainHandItem, boat) && hulls().isEmpty())
        player.inventory.selected = 1
        click()
        check(player.inventory.countItem(item) == 2 && stock().isEmpty && hulls().isEmpty())
        check(player.inventory.items.filter { it.`is`(item) }.all { ItemStack.isSameItemSameComponents(it, boat) })
        check(world.getEntitiesOfClass(ItemEntity::class.java, test.bounds).isEmpty())
        test.succeed()
    }
}
