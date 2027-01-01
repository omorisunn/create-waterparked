package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import com.simibubi.create.content.logistics.box.PackageEntity
import com.simibubi.create.content.logistics.box.PackageItem
import com.simibubi.create.content.logistics.box.PackageStyles
import com.simibubi.create.foundation.utility.BlockHelper
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.Half
import net.minecraft.world.level.block.state.properties.SlabType
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity
import net.omori_sunny.create_waterparked.content.roller.RollerOutlet

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerReplacementGameTests {
    private val cell = BlockPos(2, 2, 2)

    private fun parcel(short: Boolean): ItemStack {
        val height = if (short) 8 else 12
        val style = PackageStyles.STANDARD_BOXES.first { it.style.height() == height }
        return PackageItem.containing(mutableListOf(ItemStack(Items.COPPER_INGOT, 9))).transmuteCopy(style).also {
            PackageItem.addAddress(it, "Diving pool")
        }
    }

    private enum class Opening(val side: Direction?, val short: Boolean = false) {
        PIT(Direction.DOWN), SHELF(Direction.DOWN, true), POOL(Direction.NORTH),
        DOOR(Direction.NORTH, true), HATCH(Direction.NORTH, true), RECESS(null, true), COVER(null)
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerParcelBelowCut(test: GameTestHelper) = replace(test, Opening.PIT)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerParcelOnLowerSlab(test: GameTestHelper) = replace(test, Opening.SHELF)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerParcelAvoidsWater(test: GameTestHelper) = replace(test, Opening.POOL)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerParcelRespectsPanel(test: GameTestHelper) = replace(test, Opening.DOOR)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerParcelRespectsHatch(test: GameTestHelper) = replace(test, Opening.HATCH)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerParcelUnderReplacement(test: GameTestHelper) = replace(test, Opening.RECESS)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerParcelUnderThinCover(test: GameTestHelper) = replace(test, Opening.COVER)

    private fun replace(test: GameTestHelper, opening: Opening) {
        val level = test.level
        val cut = test.absolutePos(cell)
        val stack = parcel(opening.short)
        for (side in Direction.values()) test.setBlock(cell.relative(side), Blocks.STONE)
        test.setBlock(cell.below(2), Blocks.STONE)
        test.setBlock(cell.north().below(), Blocks.STONE)
        test.setBlock(cell.south().below(), Blocks.STONE)
        val trap = Blocks.OAK_TRAPDOOR.defaultBlockState()
        val destination = opening.side?.let { cell.relative(it) } ?: cell
        if (destination != cell) test.setBlock(destination, Blocks.AIR)
        when (opening) {
            Opening.SHELF -> test.setBlock(destination, Blocks.STONE_SLAB)
            Opening.POOL -> test.setBlock(cell.south(), Blocks.WATER)
            Opening.HATCH -> test.setBlock(cell.above(), trap.setValue(BlockStateProperties.HALF, Half.BOTTOM))
            Opening.DOOR -> test.setBlock(cell.south(), trap.setValue(BlockStateProperties.OPEN, true)
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH))
            else -> Unit
        }
        test.setBlock(cell, ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST))
        val inventory = checkNotNull(test.getBlockEntity<RollerConveyorBlockEntity>(cell).inventory)
        inventory.addItem(TransportedItemStack(stack.copy()).apply { beltPosition = .5f })
        val state = when (opening) {
            Opening.RECESS -> Blocks.STONE_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, SlabType.TOP)
            Opening.COVER -> trap.setValue(BlockStateProperties.HALF, Half.TOP)
            else -> Blocks.STONE.defaultBlockState()
        }
        // Actual impact path when a schematicannon is allowed to replace block entities.
        BlockHelper.placeSchematicBlock(level, state, cut, ItemStack(state.block), null)
        check(test.getBlockState(cell).block == state.block)
        fun verify() {
            val box = level.getEntitiesOfClass(PackageEntity::class.java, test.bounds).single()
            check(box.blockPosition() == test.absolutePos(destination)) { "$opening led to ${box.position()}" }
            check(ItemStack.matches(stack, box.box))
            check(level.noBlockCollision(box, box.boundingBox.deflate(1e-6)))
            check(level.getEntitiesOfClass(ItemEntity::class.java, test.bounds).isEmpty())
        }
        verify()
        test.runAfterDelay(4) {
            verify()
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerParcelClearsReplacedLip(test: GameTestHelper) {
        val level = test.level
        val cut = test.absolutePos(cell)
        val stack = parcel(false)
        test.setBlock(cell, ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST))
        val inventory = checkNotNull(test.getBlockEntity<RollerConveyorBlockEntity>(cell).inventory)
        inventory.addItem(TransportedItemStack(stack.copy()).apply { beltPosition = .995f })
        BlockHelper.placeSchematicBlock(level, Blocks.STONE.defaultBlockState(), cut, ItemStack(Blocks.STONE), null)
        val box = level.getEntitiesOfClass(PackageEntity::class.java, test.bounds).single()
        check(ItemStack.matches(stack, box.box))
        check(level.noBlockCollision(box, box.boundingBox.deflate(1e-6))) { "The replacement clips the back of the parcel" }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerCannotReachThroughFloor(test: GameTestHelper) {
        val cut = test.absolutePos(cell)
        test.setBlock(cell, Blocks.STONE)
        for (side in Direction.values()) test.setBlock(cell.relative(side), Blocks.STONE)
        val hatch = Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(BlockStateProperties.HALF, Half.TOP)
        for (floor in listOf(Blocks.STONE.defaultBlockState(), hatch, Blocks.WATER.defaultBlockState())) {
            test.setBlock(cell.below(), floor)
            val at = RollerOutlet.brokenSpawn(test.level, cut, Direction.EAST, parcel(true))
            check(BlockPos.containing(at) == cut) { "Reached through $floor to $at" }
        }
        test.succeed()
    }
}
