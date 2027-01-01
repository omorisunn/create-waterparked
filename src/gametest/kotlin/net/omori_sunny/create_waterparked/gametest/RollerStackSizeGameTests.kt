package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.kinetics.belt.behaviour.DirectBeltInputBehaviour
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import com.simibubi.create.content.logistics.box.PackageEntity
import com.simibubi.create.content.logistics.box.PackageItem
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.*

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerStackSizeGameTests {
    private fun batch() = ItemStack(Items.PRISMARINE_SHARD, 7).apply {
        set(DataComponents.MAX_STACK_SIZE, 4)
        set(DataComponents.CUSTOM_NAME, Component.literal("Sea glass"))
    }

    private fun atRoller(test: GameTestHelper): RollerConveyorBlockEntity {
        val pos = BlockPos(2, 2, 2)
        test.setBlock(pos, ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST))
        return test.getBlockEntity(pos)
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerSplitSideDelivery(test: GameTestHelper) {
        val deck = atRoller(test)
        val inventory = checkNotNull(deck.inventory)
        val side = checkNotNull(deck.getBehaviour(DirectBeltInputBehaviour.TYPE))
        val load = TransportedItemStack(batch())
        (load as RollerMomentumAccess).`waterparked$setRollerSpeed`(-.125f)
        val original = load.stack.copy()
        val preview = side.handleInsertion(load, Direction.NORTH, true)
        check(ItemStack.matches(preview, original.copyWithCount(3))) { "Side simulation exceeded the item limit" }
        check(!inventory.hasCargo() && ItemStack.matches(load.stack, original))
        check(load.`waterparked$rollerSpeed`() == -.125f)
        preview.shrink(1)
        val remainder = side.handleInsertion(load, Direction.NORTH, false)
        check(ItemStack.matches(remainder, original.copyWithCount(3)))
        check(ItemStack.matches(load.stack, original))
        check(side.handleInsertion(remainder, Direction.NORTH, false) === remainder)
        val registries = test.level.registryAccess()
        inventory.read(inventory.write(registries), registries)
        val stored = inventory.transportedItems.single()
        check(ItemStack.matches(stored.stack, original.copyWithCount(4)))
        check(stored.angle == load.angle && stored.insertedFrom == Direction.NORTH)
        check(load.`waterparked$rollerSpeed`() == -.125f)
        check((stored as RollerMomentumAccess).`waterparked$rollerSpeed`() == .125f)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerSplitDroppedStack(test: GameTestHelper) {
        val deck = atRoller(test)
        val inventory = checkNotNull(deck.inventory)
        val cell = deck.blockPos
        val entity = ItemEntity(test.level, cell.x + .5, cell.y + 3.0 / 16, cell.z + .5, batch())
        entity.setDeltaMovement(.25, -.1, 0.0)
        fun land() = RollerConveyorBlock.takeIn(test.level, cell, entity, null)
        land()
        check(entity.isAlive && ItemStack.matches(entity.item, batch().copyWithCount(3))) {
            "A loose stack lost the remainder of its first delivery"
        }
        land()
        val registries = test.level.registryAccess()
        inventory.read(inventory.write(registries), registries)
        val first = inventory.transportedItems.single()
        check((first as RollerMomentumAccess).`waterparked$rollerSpeed`() == .25f)
        val port = checkNotNull(deck.handler())
        val taken = port.extractItem(0, 64, false)
        check(ItemStack.matches(taken, batch().copyWithCount(4)))
        entity.setDeltaMovement(-.35, -.2, .0)
        land()
        check(!entity.isAlive)
        inventory.read(inventory.write(registries), registries)
        val second = inventory.transportedItems.single()
        check(ItemStack.matches(second.stack, batch().copyWithCount(3)))
        check((second as RollerMomentumAccess).`waterparked$rollerSpeed`() == .25f)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerNeverSplitsParcelEntities(test: GameTestHelper) {
        val deck = atRoller(test)
        val inventory = checkNotNull(deck.inventory)
        val cell = deck.blockPos
        val box = PackageItem.containing(mutableListOf(ItemStack(Items.COPPER_INGOT, 3)))
        box.count = box.maxStackSize + 1
        val parcel = PackageEntity(test.level, cell.x + .5, cell.y + 3.0 / 16, cell.z + .5)
        parcel.setBox(box)
        parcel.insertionDelay = 0
        parcel.setDeltaMovement(.125, -.1, .0)
        RollerConveyorBlock.takeIn(test.level, cell, parcel, null)
        check(parcel.isAlive && ItemStack.matches(parcel.box, box) && !inventory.hasCargo())
        val invalidHull = batch()
        check(inventory.insertOn(RollerDeckFace.UPPER, 0, invalidHull, Direction.UP, .5f) === invalidHull)
        check(!inventory.hasCargo())
        test.succeed()
    }
}
