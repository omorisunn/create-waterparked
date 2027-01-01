package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.AllItems
import com.simibubi.create.api.stress.BlockStressValues
import com.simibubi.create.content.schematics.SchematicProcessor
import com.simibubi.create.foundation.utility.BlockHelper
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.crafting.CraftingInput
import net.minecraft.world.item.crafting.RecipeType
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.entity.HopperBlockEntity
import net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.common.util.FakePlayerFactory
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.neoforged.neoforge.items.IItemHandler
import net.omori_sunny.create_waterparked.content.food.*
import net.omori_sunny.create_waterparked.content.food.BrassIceShaverBlock.Companion.TRAY
import net.omori_sunny.create_waterparked.content.food.ShaverSlot.*
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import kotlin.math.abs

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object IceShaverGameTests {
    private val machine = BlockPos(2, 2, 2)
    private val block get() = ModBlocks.BRASS_ICE_SHAVER.get()
    private fun shaver(test: GameTestHelper) =
        test.level.getBlockEntity(test.absolutePos(machine)) as BrassIceShaverBlockEntity

    private fun port(test: GameTestHelper, face: Direction?): IItemHandler = checkNotNull(
        test.level.getCapability(Capabilities.ItemHandler.BLOCK, test.absolutePos(machine), face))

    private fun fill(port: IItemHandler, kind: Flavour, count: Int) {
        val ingredients = listOf(Items.SNOWBALL, Items.PAPER, kind.fruitItem())
        for ((i, item) in ingredients.withIndex()) {
            val stack = ItemStack(item, count)
            check(port.isItemValid(i, stack))
            check(port.insertItem(i, stack, true).isEmpty && port.getStackInSlot(i).isEmpty)
            check(port.insertItem(i, stack, false).isEmpty && stack.count == count)
            check(port.getStackInSlot(i).count == count)
            port.getStackInSlot(i).shrink(1)
            check(port.getStackInSlot(i).count == count && port.extractItem(i, count, false).isEmpty)
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun shaverCrafting(test: GameTestHelper) {
        val level = test.level
        val tile = ModBlocks.poolArchitecture.single { it.id.path == "cyan_pool_tiles" }.get()
        val grid = CraftingInput.of(3, 3, listOf(
            ItemStack.EMPTY, ItemStack(Blocks.GLASS), ItemStack.EMPTY,
            AllItems.BRASS_SHEET.asStack(), AllBlocks.MECHANICAL_SAW.asStack(), AllItems.BRASS_SHEET.asStack(),
            ItemStack(tile), AllBlocks.SHAFT.asStack(), ItemStack(tile)
        ))
        val recipe = level.recipeManager.getRecipeFor(RecipeType.CRAFTING, grid, level).orElseThrow()
        val result = recipe.value().assemble(grid, level.registryAccess())
        check(result.`is`(block.asItem()) && result.count == 1)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun shaverInputGuards(test: GameTestHelper) {
        val level = test.level
        test.setBlock(machine, block)
        val held = ItemStack(Items.PAPER, 6)
        val guest = test.makeMockPlayer(GameType.SURVIVAL)
        val machinePos = test.absolutePos(machine)
        guest.setItemInHand(InteractionHand.MAIN_HAND, held)
        guest.setPos(Vec3.atBottomCenterOf(machinePos.north(11)))
        test.useBlock(machine, guest)
        check(shaver(test).empty && held.count == 6)
        guest.setPos(Vec3.atBottomCenterOf(machinePos.north()))
        shaver(test).supply(guest, InteractionHand.MAIN_HAND, held.copy())
        check(shaver(test).empty && held.count == 6)
        val fake = FakePlayerFactory.getMinecraft(level)
        val previous = fake.mainHandItem
        val previousPos = fake.position()
        try {
            fake.setItemInHand(InteractionHand.MAIN_HAND, held.copy())
            fake.setPos(guest.position())
            test.useBlock(machine, fake)
            check(shaver(test).empty && fake.mainHandItem.count == 6)
        } finally {
            fake.setPos(previousPos)
            fake.setItemInHand(InteractionHand.MAIN_HAND, previous)
        }
        test.useBlock(machine, guest)
        check(held.count == 5 && port(test, null).getStackInSlot(PAPER.ordinal).count == 1)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun shaverPorts(test: GameTestHelper) {
        test.setBlock(machine, block)
        check(BlockStressValues.getImpact(block) == 2.0)
        val input = port(test, Direction.UP)
        val outlet = port(test, Direction.DOWN)
        check(input.slots == 4 && input.getSlotLimit(-1) == 0 && outlet.getStackInSlot(4).isEmpty)
        val paper = ItemStack(Items.PAPER, 3)
        paper.set(DataComponents.CUSTOM_NAME, Component.literal("Race number"))
        check(input.insertItem(PAPER.ordinal, paper, false) === paper)
        check(!outlet.isItemValid(PAPER.ordinal, ItemStack(Items.PAPER)))
        fill(input, Flavour.BERRY, 14)
        test.assertBlockProperty(machine, TRAY, ShaverTray.LOADED)
        val other = ItemStack(Items.GLOW_BERRIES)
        check(input.insertItem(FRUIT.ordinal, other, false) === other)
        check(input.insertItem(SNOW.ordinal, ItemStack(Items.SNOWBALL, 5), false).count == 3)
        check(port(test, null).getStackInSlot(SNOW.ordinal).count == 16)
        check(outlet.getStackInSlot(SNOW.ordinal).isEmpty)
        test.setBlock(machine, Blocks.AIR)
        test.setBlock(machine, block)
        check(input.getStackInSlot(SNOW.ordinal).isEmpty)
        check(input.insertItem(SNOW.ordinal, ItemStack(Items.SNOWBALL), false).count == 1)
        check(shaver(test).empty)
        val drops = test.level.getEntitiesOfClass(ItemEntity::class.java, AABB(test.absolutePos(machine)).inflate(1.0))
        check(drops.sumOf { it.item.count } == 44) { "Ingredient drops $drops" }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test", timeoutTicks = 400)
    fun shaverPoweredHoppers(test: GameTestHelper) {
        val below = machine.below()
        val upper = machine.above()
        test.setBlock(machine, block)
        test.setBlock(upper, Blocks.HOPPER)
        test.setBlock(below, Blocks.HOPPER)
        val inHopper = test.level.getBlockEntity(test.absolutePos(upper)) as HopperBlockEntity
        val outHopper = test.level.getBlockEntity(test.absolutePos(below)) as HopperBlockEntity
        test.setBlock(machine.east(), AllBlocks.CREATIVE_MOTOR.get().defaultBlockState().setValue(FACING, Direction.WEST))
        val food = Flavour.GLOW
        for ((index, item) in listOf(Items.SNOWBALL, Items.PAPER, food.fruitItem()).withIndex())
            inHopper.setItem(index, ItemStack(item))
        test.runAfterDelay(32) {
            check(inHopper.isEmpty && abs(shaver(test).speed) >= 16f) { "Input hopper or shaft is idle" }
            test.assertBlockProperty(machine, TRAY, ShaverTray.LOADED)
        }
        test.runAfterDelay(368) {
            check(outHopper.getItem(0).`is`(food.coneItem()) && outHopper.getItem(0).count == 1) {
                "No finished cone in the lower hopper at ${shaver(test).speed} RPM"
            }
            check(shaver(test).empty)
            test.assertBlockProperty(machine, TRAY, ShaverTray.EMPTY)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test", timeoutTicks = 760)
    fun shaverBrakeAndDelivery(test: GameTestHelper) {
        test.setBlock(machine, block)
        val at = test.absolutePos(machine)
        test.setBlock(machine.west(), AllBlocks.CREATIVE_MOTOR.get().defaultBlockState().setValue(FACING, Direction.EAST))
        test.setBlock(machine.south(), Blocks.REDSTONE_BLOCK)
        val supply = port(test, Direction.NORTH)
        val output = port(test, Direction.DOWN)
        val kind = Flavour.MELON
        fill(supply, kind, 2)
        test.runAfterDelay(55) {
            test.assertBlockProperty(machine, POWERED, true)
            check(abs(shaver(test).speed) > 0 && output.getStackInSlot(OUTPUT.ordinal).isEmpty)
            check(shaver(test).saveWithFullMetadata(test.level.registryAccess()).getCompound("ShaverStock").getDouble("Work") == .0)
            test.setBlock(machine.south(), Blocks.AIR)
        }
        test.runAfterDelay(700) {
            test.assertBlockProperty(machine, TRAY, ShaverTray.MELON)
            check(test.getBlockState(machine).getAnalogOutputSignal(test.level, at) == 2)
            check(output.extractItem(OUTPUT.ordinal, 2, true).count == 2 && output.getStackInSlot(OUTPUT.ordinal).count == 2)
            check(supply.extractItem(OUTPUT.ordinal, 1, false).isEmpty)
            check(output.extractItem(OUTPUT.ordinal, 1, false).`is`(kind.coneItem()))
            check(shaver(test).signal == 1)
            val guest = test.makeMockPlayer(GameType.SURVIVAL)
            guest.setPos(Vec3.atBottomCenterOf(at.north()))
            test.useBlock(machine, guest)
            check(guest.inventory.countItem(kind.coneItem()) == 1 && shaver(test).empty)
            test.assertBlockProperty(machine, TRAY, ShaverTray.EMPTY)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test", timeoutTicks = 150)
    fun shaverSaveAndCopy(test: GameTestHelper) {
        test.setBlock(machine, block)
        val world = test.level
        val pos = test.absolutePos(machine)
        val access = world.registryAccess()
        fill(port(test, Direction.UP), Flavour.GLOW, 4)
        test.setBlock(machine.west(), AllBlocks.CREATIVE_MOTOR.get().defaultBlockState().setValue(FACING, Direction.EAST))
        test.runAfterDelay(51) {
            val current = shaver(test)
            val state = test.getBlockState(machine)
            val saved = current.saveWithFullMetadata(access)
            val data = saved.getCompound("ShaverStock")
            check(data.getDouble("Work") in 400.0..1250.0 && data.getInt("Fruit") == 4)
            val proposed = BlockHelper.prepareBlockEntityData(world, state, current)
            val picked = ItemStack(block)
            current.saveToItem(picked, access)
            check(picked.get(DataComponents.BLOCK_ENTITY_DATA)?.copyTag()?.contains("ShaverStock") != true)
            check(proposed == null || !proposed.contains("ShaverStock"))
            val info = StructureTemplate.StructureBlockInfo(pos, state, saved.copy())
            val result = SchematicProcessor.INSTANCE.process(world, BlockPos.ZERO, BlockPos.ZERO, info, info,
                StructurePlaceSettings(), StructureTemplate())
            check(result != null && result.nbt()?.contains("ShaverStock") != true)
            val cold = block.filterStates(null, state.setValue(POWERED, true))
            check(!cold.getValue(POWERED) && cold.getValue(TRAY) == ShaverTray.EMPTY)
            check(block.filterStates(current, cold) == state)
            val previousSpeed = current.speed
            current.loadWithComponents(result.nbt()?.copy() ?: CompoundTag(), access)
            check(current.speed == previousSpeed && current.saveWithFullMetadata(access).getCompound("ShaverStock") == data)
            val extra = machine.north()
            test.setBlock(extra, state.setValue(POWERED, true))
            val copy = world.getBlockEntity(test.absolutePos(extra)) as BrassIceShaverBlockEntity
            result.nbt()?.let { copy.loadWithComponents(it, access) }
            check(copy.empty)
            // Round-trip a working shaver and compare the exact fractional turns.
            val replacement = BrassIceShaverBlockEntity(pos, state)
            replacement.loadWithComponents(saved, access)
            val restored = replacement.saveWithFullMetadata(access)
            check(restored.getCompound("ShaverStock") == data)
            test.runAfterDelay(6) {
                test.assertBlockProperty(extra, TRAY, ShaverTray.EMPTY)
                test.assertBlockProperty(extra, POWERED, false)
                check(shaver(test).saveWithFullMetadata(access).getCompound("ShaverStock").getDouble("Work") >
                    data.getDouble("Work"))
                test.succeed()
            }
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun shaverManual(test: GameTestHelper) {
        val guest = test.makeMockPlayer(GameType.SURVIVAL)
        guest.setPos(Vec3.atBottomCenterOf(test.absolutePos(machine.north())))
        test.setBlock(machine, block)
        for (item in listOf(Items.MELON_SLICE, Items.PAPER, Items.SNOWBALL)) {
            val stack = ItemStack(item, 2)
            guest.setItemInHand(InteractionHand.MAIN_HAND, stack)
            test.useBlock(machine, guest)
            check(stack.count == 1)
        }
        val state = test.getBlockState(machine)
        val facing = state.getValue(HORIZONTAL_FACING)
        check(state.getValue(TRAY) == ShaverTray.LOADED)
        val rotated = state.rotate(Rotation.CLOCKWISE_90)
        check(rotated.getValue(HORIZONTAL_FACING) == facing.clockWise && rotated.getValue(TRAY) == ShaverTray.LOADED)
        test.setBlock(machine, rotated)
        check(!shaver(test).empty)
        guest.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY)
        guest.isShiftKeyDown = true
        test.useBlock(machine, guest)
        for (item in listOf(Items.MELON_SLICE, Items.PAPER, Items.SNOWBALL)) check(guest.inventory.countItem(item) == 1)
        check(shaver(test).empty)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun shaverTreats(test: GameTestHelper) {
        for (kind in Flavour.entries) {
            val guest = test.makeMockPlayer(GameType.SURVIVAL)
            val stack = ItemStack(kind.coneItem(), 2)
            val result = stack.finishUsingItem(test.level, guest)
            check(result.count == 1 && result.`is`(kind.coneItem()))
            val effect = when (kind) {
                Flavour.BERRY -> MobEffects.MOVEMENT_SPEED
                Flavour.GLOW -> MobEffects.NIGHT_VISION
                Flavour.MELON -> MobEffects.WATER_BREATHING
            }
            check(guest.getEffect(effect)?.duration == if (kind == Flavour.GLOW) 600 else 300)
        }
        test.succeed()
    }
}
