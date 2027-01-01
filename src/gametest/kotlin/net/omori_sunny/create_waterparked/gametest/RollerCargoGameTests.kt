package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.AllItems
import com.simibubi.create.content.logistics.box.PackageEntity
import com.simibubi.create.content.logistics.box.PackageItem
import com.simibubi.create.content.logistics.box.PackageStyles
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelSerializer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.DyeItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.DyedItemColor
import net.minecraft.world.item.component.ItemContainerContents
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.neoforged.neoforge.items.IItemHandler
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity
import net.omori_sunny.create_waterparked.content.roller.RollerDeckFace
import net.omori_sunny.create_waterparked.content.roller.RollerHingeTilt
import net.omori_sunny.create_waterparked.content.roller.RollerWorldShaftBlockEntity

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerCargoGameTests {
    // Both copper stacks have identical types and counts. Only a component check distinguishes them.
    private fun cargo(): List<ItemStack> {
        fun named(stack: ItemStack, name: String) = stack.apply {
            set(DataComponents.CUSTOM_NAME, Component.literal(name))
        }
        val dyes = listOf(Items.CYAN_DYE as DyeItem, Items.LIME_DYE as DyeItem)
        val boots = DyedItemColor.applyDyes(ItemStack(Items.LEATHER_BOOTS), dyes)
        check(boots.has(DataComponents.DYED_COLOR))
        val tools = listOf(ItemStack(Items.PRISMARINE_SHARD, 11), ItemStack.EMPTY, ItemStack(Items.SPYGLASS),
            named(ItemStack(Items.IRON_SHOVEL).apply { damageValue = 14 }, "Sand Crew"))
        return listOf(
            ItemStack(Items.DIAMOND_PICKAXE).apply { damageValue = 73 },
            named(ItemStack(Items.COPPER_INGOT, 7), "Lane 3"),
            ItemStack(Items.BLUE_SHULKER_BOX).apply { set(DataComponents.CONTAINER, ItemContainerContents.fromItems(tools)) },
            named(ItemStack(Items.COPPER_INGOT, 7), "Lane 4"),
            boots
        )
    }

    private class Row(val test: GameTestHelper, val hinge: Boolean = false, val items: List<ItemStack> = cargo()) {
        val level = test.level
        val head = BlockPos(0, 2, 2)
        val middle = head.east(2)
        val pivot = test.absolutePos(middle)
        val player = test.makeMockPlayer(GameType.SURVIVAL).apply { setPos(Vec3.atCenterOf(pivot.north(2))) }
        val shaft = AllBlocks.SHAFT.get().asItem()
        val roller = ModBlocks.ROLLER_CONVEYOR.asItem()

        init {
            val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState().setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
            for (i in items.indices) test.setBlock(head.east(i), state)
            for ((i, stack) in items.withIndex()) {
                if (!lower(i)) check(port(i).insertItem(0, stack.copy(), false).isEmpty)
            }
        }

        fun lower(i: Int) = hinge && i % 2 == 1
        fun member(index: Int) = test.getBlockEntity<RollerConveyorBlockEntity>(head.east(index))
        fun port(index: Int) = checkNotNull(level.getCapability<IItemHandler, Direction?>(
            Capabilities.ItemHandler.BLOCK, test.absolutePos(head.east(index)), Direction.UP))
        fun drops() = level.getEntitiesOfClass(ItemEntity::class.java, test.bounds).map { it.item }

        fun checkRow(indices: List<Int> = items.indices.toList()) {
            val registries = level.registryAccess()
            val decks = indices.map { member(it).inventory!! }.distinct()
            for (deck in decks) deck.read(deck.write(registries), registries)
            check(decks.sumOf { it.transportedItems.size } == indices.size)
            for (i in indices) {
                val segment = member(i)
                val deck = checkNotNull(segment.inventory)
                val load = checkNotNull(deck.getStackAtOffset(segment.index)) { "Empty roller at index $i" }
                check(ItemStack.matches(items[i], load.stack)) { "Changed cargo at index $i" }
                check(deck.faceOf(load) == if (lower(i)) RollerDeckFace.LOWER else RollerDeckFace.UPPER)
            }
        }

        fun click(hit: BlockHitResult) {
            val stack = player.mainHandItem
            val block = level.getBlockState(hit.blockPos)
            check(!stack.isEmpty)
            check((!player.isShiftKeyDown && block.useItemOn(stack, level, player, MAIN_HAND, hit).consumesAction()) ||
                stack.item.useOn(UseOnContext(player, MAIN_HAND, hit)).consumesAction())
        }

        val side = BlockHitResult(Vec3.atCenterOf(pivot).relative(Direction.NORTH, .5), Direction.NORTH, pivot, false)

        fun assemble(): ServerSubLevel {
            player.setItemInHand(MAIN_HAND, ItemStack(shaft))
            click(side)
            check(player.mainHandItem.isEmpty)
            RollerHingeTilt.tryAssemble(level, member(0))
            val axis = test.getBlockEntity<RollerWorldShaftBlockEntity>(middle)
            val sub = checkNotNull(SubLevelContainer.getContainer(level)).getSubLevel(checkNotNull(axis.runId)) as ServerSubLevel
            val controller = level.getBlockEntity(sub.plot.centerBlock.west(2)) as RollerConveyorBlockEntity
            check(!controller.showRemovalWarning(true))
            // Only an assembled run can take a load from its underside.
            for (i in items.indices.filter(::lower)) {
                val segment = level.getBlockEntity(sub.plot.centerBlock.east(i - 2)) as RollerConveyorBlockEntity
                check(segment.absorb(items[i].copy(), RollerDeckFace.LOWER).isEmpty)
            }
            check(drops().isEmpty())
            return sub
        }

        fun dismantle(sub: ServerSubLevel) {
            player.isShiftKeyDown = true
            player.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack())
            click(side)
            check(sub.isRemoved && player.inventory.countItem(shaft) == 1)
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerCargoTurnAndCut(test: GameTestHelper) = with(Row(test)) {
        test.setBlock(middle.below(), Blocks.STONE)
        player.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack())
        val hit = BlockHitResult(Vec3.atBottomCenterOf(pivot).add(.0, 3.0 / 16, .0), Direction.UP, pivot, false)
        var facing = Direction.EAST
        repeat(4) {
            click(hit)
            facing = facing.clockWise
            check(member(2).deckFacing == facing)
            checkRow()
            check(drops().isEmpty())
        }
        check(member(0).deckLength == 5)
        player.isShiftKeyDown = true
        click(hit)
        check(player.inventory.countItem(roller) == 1 && level.getBlockState(pivot).isAir)
        check(member(0).deckLength == 2 && member(3).deckLength == 2)
        val kept = listOf(0, 1, 3, 4)
        checkRow(kept)
        check(ItemStack.matches(items[2], drops().single()))

        player.isShiftKeyDown = false
        player.inventory.selected = player.inventory.items.indexOfFirst { it.`is`(roller) }
        click(BlockHitResult(Vec3.atBottomCenterOf(pivot), Direction.UP, pivot.below(), false))
        check(player.mainHandItem.isEmpty && member(0).deckLength == 5)
        checkRow(kept)
        for (i in kept) check(ItemStack.matches(items[i], port(i).extractItem(0, 64, false)))
        check(items.indices.all { port(it).getStackInSlot(0).isEmpty })
        check(ItemStack.matches(items[2], drops().single()))
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerControllerRemovalWarning(test: GameTestHelper) {
        val head = BlockPos(1, 2, 2)
        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState().setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        test.setBlock(head.east(), state)
        val end = test.getBlockEntity<RollerConveyorBlockEntity>(head.east())
        val pick = ItemStack(Items.DIAMOND_PICKAXE).apply { damageValue = 73 }
        check(checkNotNull(end.handler()).insertItem(0, pick.copy(), false).isEmpty)
        check(!end.showRemovalWarning(true))

        // The new controller has nothing on top of it, but removing it would drop the pick on the next roller.
        test.setBlock(head, state)
        val controller = test.getBlockEntity<RollerConveyorBlockEntity>(head)
        val deck = checkNotNull(controller.inventory)
        deck.write(test.level.registryAccess())
        check(deck.getStackAtOffset(0) == null && ItemStack.matches(deck.getStackAtOffset(1)!!.stack, pick))
        check(!controller.showRemovalWarning(false) && !end.showRemovalWarning(true))
        check(controller.showRemovalWarning(true))

        val pos = test.absolutePos(head)
        val player = test.makeMockPlayer(GameType.SURVIVAL)
        player.setPos(Vec3.atCenterOf(pos.north()))
        player.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack())
        player.isShiftKeyDown = true
        val hit = BlockHitResult(Vec3.atBottomCenterOf(pos).add(.0, 3.0 / 16, .0), Direction.UP, pos, false)
        check(player.mainHandItem.item.useOn(UseOnContext(player, MAIN_HAND, hit)).consumesAction())
        check(ItemStack.matches(test.level.getEntitiesOfClass(ItemEntity::class.java, test.bounds).single().item, pick))
        check(!controller.showRemovalWarning(true))
        test.setBlock(head, state)
        val empty = test.getBlockEntity<RollerConveyorBlockEntity>(head)
        check(empty.deckLength == 2 && !empty.showRemovalWarning(true))
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test", batch = "roller_reload")
    fun rollerCargoHingeReload(test: GameTestHelper) = with(Row(test, hinge = true)) {
        val sub = assemble()
        val saved = SubLevelSerializer.toData(sub, emptyList())
        checkNotNull(SubLevelContainer.getContainer(level)).removeSubLevel(sub, SubLevelRemovalReason.UNLOADED)
        test.runAfterDelay(2) {
            dismantle(checkNotNull(SubLevelSerializer.fullyLoad(level, saved)))
            check(member(0).deckLength == 5 && drops().isEmpty())
            checkRow()
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerCargoHingeObstructed(test: GameTestHelper) = with(Row(test, hinge = true)) {
        val sub = assemble()
        test.setBlock(head, Blocks.STONE)
        dismantle(sub)
        check(test.getBlockState(head).`is`(Blocks.STONE) && member(1).deckLength == 4)
        val loose = drops()
        val expected = items + ItemStack(roller)
        check(loose.size == expected.size)
        for (stack in expected) check(loose.count { ItemStack.matches(stack, it) } == 1) { "Incorrect drops for $stack" }
        val remaining = checkNotNull(member(1).inventory)
        remaining.write(level.registryAccess())
        check(remaining.transportedItems.isEmpty())
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerHingeReturnsUnderBeam(test: GameTestHelper) = recoverParcel(test, covered = true)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerHingeReturnsInOpen(test: GameTestHelper) = recoverParcel(test, covered = false)

    private fun recoverParcel(test: GameTestHelper, covered: Boolean) {
        val style = PackageStyles.STANDARD_BOXES.first { it.style.width() == 12 && it.style.height() == 12 }
        val parcel = PackageItem.containing(mutableListOf(ItemStack(Items.COPPER_INGOT, 9))).transmuteCopy(style)
        PackageItem.addAddress(parcel, "Hinge at ${test.absolutePos(BlockPos.ZERO)}")
        val loads = cargo().toMutableList().apply { this[if (covered) 1 else 2] = parcel }
        with(Row(test, hinge = true, items = loads)) {
            val sub = assemble()
            // The old footprint cannot hold the complete row. Recover both faces
            // through the one world drop chosen by the hinge, including the parcel.
            test.setBlock(head, Blocks.STONE)
            if (covered) for (i in items.indices) test.setBlock(head.east(i).above(), Blocks.STONE)
            dismantle(sub)
            check(test.getBlockState(head).`is`(Blocks.STONE) && member(1).deckLength == 4)
            val loose = drops()
            val expected = items.filterNot { it.item is PackageItem } + ItemStack(roller)
            check(loose.size == expected.size)
            for (stack in expected) check(loose.count { ItemStack.matches(stack, it) } == 1)
            fun checkParcel() {
                val boxes = level.getEntitiesOfClass(PackageEntity::class.java, test.bounds)
                check(boxes.size == 1) { "Expected one parcel during hinge recovery, got ${boxes.size}" }
                val box = boxes.single()
                check(ItemStack.matches(parcel, box.box))
                check(level.noBlockCollision(box, box.boundingBox.deflate(1e-6))) { "Parcel intersects the roof" }
            }
            checkParcel()
            test.runAfterDelay(2) {
                checkParcel()
                test.succeed()
            }
        }
    }
}
