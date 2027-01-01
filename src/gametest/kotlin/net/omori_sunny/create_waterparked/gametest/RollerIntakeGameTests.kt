package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.AllItems
import com.simibubi.create.content.kinetics.belt.behaviour.DirectBeltInputBehaviour
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.crafting.CraftingInput
import net.minecraft.world.item.crafting.RecipeType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.HopperBlockEntity
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.*

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerIntakeGameTests {
    private fun roller(facing: Direction) = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
        .setValue(RollerConveyorBlock.HORIZONTAL_FACING, facing)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerCrafting(test: GameTestHelper) {
        val level = test.level
        val id = ResourceLocation.parse("create_waterparked:roller_conveyor")
        val grid = CraftingInput.of(3, 3, listOf(
            AllItems.IRON_SHEET.asStack(), ItemStack.EMPTY, AllItems.IRON_SHEET.asStack(),
            AllBlocks.SHAFT.asStack(), AllBlocks.SHAFT.asStack(), AllBlocks.SHAFT.asStack(),
            AllItems.ANDESITE_ALLOY.asStack(), ItemStack.EMPTY, AllItems.ANDESITE_ALLOY.asStack()
        ))
        val recipe = level.recipeManager.getRecipesFor(RecipeType.CRAFTING, grid, level).single()
        check(recipe.id() == id)
        val result = recipe.value().assemble(grid, level.registryAccess())
        check(result.`is`(ModBlocks.ROLLER_CONVEYOR.asItem()) && result.count == 6)
        val unlock = ResourceLocation.parse("create_waterparked:recipes/redstone/roller_conveyor")
        val advancement = checkNotNull(level.server.advancements.get(unlock)).value()
        check(advancement.rewards().recipes() == listOf(id))
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerSideAndHopperCompete(test: GameTestHelper) {
        val pos = BlockPos(2, 2, 2)
        repeat(3) { test.setBlock(pos.east(it - 1), roller(Direction.EAST)) }
        val segment = test.getBlockEntity<RollerConveyorBlockEntity>(pos)
        val inventory = checkNotNull(segment.inventory)
        val side = checkNotNull(segment.getBehaviour(DirectBeltInputBehaviour.TYPE))
        val hopper = checkNotNull(segment.handler())
        val delivery = ItemStack(Items.EMERALD, 3)
        val top = ItemStack(Items.GOLD_INGOT, 8)
        val bottom = ItemStack(Items.COPPER_INGOT, 4)
        check(side.handleInsertion(delivery, Direction.NORTH, false).isEmpty)
        fun reserved() {
            check(hopper.insertItem(0, top, true) === top) { "Hopper accepted a side reservation" }
            check(hopper.insertItem(0, top, false) === top)
            check(side.isOccupied(Direction.SOUTH)) { "A second side overlapped the first" }
            check(side.handleInsertion(top, Direction.SOUTH, false) === top)
            check(side.handleInsertion(top, Direction.EAST, true) === top)
        }
        reserved()
        val registry = test.level.registryAccess()
        inventory.read(inventory.write(registry), registry)
        reserved()
        check(ItemStack.matches(hopper.extractItem(0, 64, false), delivery))
        check(hopper.insertItem(0, top, false).isEmpty)
        check(side.isOccupied(Direction.NORTH))
        check(inventory.insertOn(RollerDeckFace.LOWER, 1, bottom, Direction.DOWN).isEmpty)
        inventory.read(inventory.write(registry), registry)
        check(inventory.transportedItems.size == 2)
        for (load in inventory.transportedItems) {
            val expected = if (inventory.faceOf(load) == RollerDeckFace.UPPER) top else bottom
            check(ItemStack.matches(load.stack, expected))
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerPhysicalSpacing(test: GameTestHelper) {
        val pos = BlockPos(0, 1, 2)
        repeat(5) { test.setBlock(pos.east(it), roller(Direction.EAST)) }
        val head = test.getBlockEntity<RollerConveyorBlockEntity>(pos)
        val inventory = checkNotNull(head.inventory)
        val load = TransportedItemStack(ItemStack(Items.IRON_INGOT)).apply {
            insertedAt = 2
            insertedFrom = Direction.UP
        }
        inventory.transportedItems.add(load)
        load.beltPosition = .375f
        check(inventory.canInsertAt(2)) { "A load travelling backwards retained its old inlet" }
        load.beltPosition = 2.4375f
        check(!inventory.canInsertAt(2))
        check(inventory.canInsertAt(1) && inventory.canInsertAt(3))
        load.beltPosition += .125f
        check(inventory.canInsertAt(1) && !inventory.canInsertAt(3)) { "A neighbouring inlet ignored the gap" }
        head.setSpeed(64f)
        check(head.runDeckSpeed() < 0f)
        check(inventory.canInsertAt(1) && inventory.canInsertAt(3))
        check(!inventory.canInsertAtFromSide(2, Direction.EAST))
        check(!inventory.canInsertAtFromSide(2, Direction.WEST))
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test", timeoutTicks = 150)
    fun rollerSideQueueUnblocks(test: GameTestHelper) {
        val end = BlockPos(3, 2, 2)
        val branch = end.north()
        repeat(3) { test.setBlock(end.west(it), roller(Direction.EAST)) }
        repeat(2) { test.setBlock(branch.north(it), roller(Direction.SOUTH)) }
        test.setBlock(end.east(), Blocks.STONE)
        test.setBlock(end.above(), Blocks.HOPPER)
        val top = test.getBlockEntity<HopperBlockEntity>(end.above())
        val mainInventory = checkNotNull(test.getBlockEntity<RollerConveyorBlockEntity>(end).inventory)
        val sideInventory = checkNotNull(test.getBlockEntity<RollerConveyorBlockEntity>(branch).inventory)
        top.setItem(0, ItemStack(Items.IRON_INGOT, 4))
        val side = checkNotNull(test.getBlockEntity<RollerConveyorBlockEntity>(branch).handler())
        check(side.insertItem(0, ItemStack(Items.COPPER_INGOT, 3), false).isEmpty)
        test.runAfterDelay(28) {
            check(mainInventory.transportedItems.size == 1) { "Two feeds occupied the blocked output" }
            check(sideInventory.transportedItems.single().stack.count == 3)
            check(top.getItem(0).count == 3)
            test.setBlock(end.below(), Blocks.HOPPER)
        }
        test.runAfterDelay(112) {
            val receiver = test.getBlockEntity<HopperBlockEntity>(end.below())
            check(top.isEmpty && mainInventory.transportedItems.isEmpty() && sideInventory.transportedItems.isEmpty())
            check(receiver.countItem(Items.IRON_INGOT) == 4 && receiver.countItem(Items.COPPER_INGOT) == 3)
            check(test.level.getEntitiesOfClass(ItemEntity::class.java, test.bounds).isEmpty())
            test.succeed()
        }
    }
}
