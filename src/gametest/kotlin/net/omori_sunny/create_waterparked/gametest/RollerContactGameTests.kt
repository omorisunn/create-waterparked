package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.logistics.box.PackageEntity
import com.simibubi.create.content.logistics.box.PackageItem
import com.simibubi.create.content.logistics.box.PackageStyles
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.CollisionContext
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity
import net.omori_sunny.create_waterparked.content.roller.RollerDeckFace
import net.omori_sunny.create_waterparked.content.roller.RollerHinge
import net.omori_sunny.create_waterparked.content.roller.RollerMomentumAccess

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerContactGameTests {
    private val cell = BlockPos(2, 1, 2)
    private fun GameTestHelper.roller(pos: BlockPos, facing: Direction = Direction.NORTH): RollerConveyorBlockEntity {
        setBlock(pos, ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, facing))
        return getBlockEntity(pos)
    }

    private fun parcel(test: GameTestHelper, pos: BlockPos, x: Double): PackageEntity {
        val style = PackageStyles.STANDARD_BOXES.first { it.style.width() == 12 && it.style.height() == 12 }
        val box = ItemStack(style)
        PackageItem.addAddress(box, "Boat hire")
        val y = pos.y + RollerDeckFace.UPPER.surface
        return PackageEntity(test.level, pos.x + x, y, pos.z + .5).apply {
            setBox(box)
            setPos(pos.x + x, y, pos.z + .5)
            setDeltaMovement(.0, -.05, .0)
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test", timeoutTicks = 60)
    fun rollerParcelLowRoof(test: GameTestHelper) {
        val run = test.roller(cell)
        test.setBlock(cell.above(), Blocks.STONE)
        val parcel = parcel(test, run.blockPos, .42)
        val box = parcel.box.copy()
        check(test.level.noBlockCollision(parcel, parcel.boundingBox))
        check(test.level.addFreshEntity(parcel))
        run.blockState.entityInside(test.level, run.blockPos, parcel)
        fun verify() {
            if (!parcel.isAlive) {
                val inventory = checkNotNull(run.inventory)
                inventory.write(test.level.registryAccess())
                check(ItemStack.matches(inventory.transportedItems.single().stack, box))
                test.succeed()
                return
            }
            val top = parcel.boundingBox.maxY - run.blockPos.y
            check(top <= 1.0) { "The roller pulled the parcel into a solid roof at $top" }
            test.runAfterDelay(1) { verify() }
        }
        verify()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerParallelParcel(test: GameTestHelper) {
        val side = test.roller(cell.west(), Direction.SOUTH)
        val run = test.roller(cell)
        val parcel = parcel(test, run.blockPos, .25)
        val box = parcel.box.copy()
        parcel.insertionDelay = 3
        val before = parcel.position()
        check(parcel.boundingBox.minX < run.blockPos.x)
        side.blockState.entityInside(test.level, side.blockPos, parcel)
        check(parcel.isAlive && parcel.position() == before && parcel.insertionDelay == 3) {
            "An adjacent run captured or pulled a parcel across the seam"
        }
        run.blockState.entityInside(test.level, run.blockPos, parcel)
        val inventory = checkNotNull(run.inventory)
        inventory.write(test.level.registryAccess())
        check(!parcel.isAlive && ItemStack.matches(inventory.transportedItems.single().stack, box))
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerParallelDrop(test: GameTestHelper) {
        val side = test.roller(cell.west(), Direction.SOUTH)
        val run = test.roller(cell)
        val pos = run.blockPos
        val stack = ItemStack(Items.COPPER_INGOT, 3)
        val item = ItemEntity(test.level, pos.x + .05, pos.y + RollerDeckFace.UPPER.surface, pos.z + .5, stack.copy())
        item.setDeltaMovement(.0, -.1, -.1)
        check(item.boundingBox.minX < pos.x)
        side.blockState.entityInside(test.level, side.blockPos, item)
        check(item.isAlive && ItemStack.matches(item.item, stack)) { "An adjacent run took the loose stack" }
        run.blockState.entityInside(test.level, pos, item)
        val inventory = checkNotNull(run.inventory)
        inventory.write(test.level.registryAccess())
        check(!item.isAlive && ItemStack.matches(inventory.transportedItems.single().stack, stack))
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerAirbornePassenger(test: GameTestHelper) {
        val run = test.roller(cell)
        val pos = run.blockPos
        val passenger = ArmorStand(test.level, pos.x + .5, pos.y + .875, pos.z + .5)
        val falling = Vec3(.05, -.35, .0)
        passenger.deltaMovement = falling
        run.blockState.entityInside(test.level, pos, passenger)
        check(passenger.deltaMovement == falling && !passenger.onGround() && run.trackedPassengerCount == 0) {
            "A roller stopped a falling entity before its feet reached the plate"
        }
        passenger.setPos(passenger.x, pos.y + RollerDeckFace.UPPER.surface, passenger.z)
        run.blockState.entityInside(test.level, pos, passenger)
        check(passenger.deltaMovement.y == .0 && passenger.onGround() && run.trackedPassengerCount == 1)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerHingePinClearance(test: GameTestHelper) {
        val pos = test.absolutePos(cell)
        val context = CollisionContext.of(ArmorStand(test.level, pos.x + .5, pos.y + .5, pos.z + .5))
        val plate = AABB(.0, .0, .0, 1.0, 3.0 / 16, 1.0)
        for (direction in Direction.Plane.HORIZONTAL) for (side in RollerHinge.Side.entries) {
            val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
                .setValue(RollerConveyorBlock.HORIZONTAL_FACING, direction)
                .setValue(RollerConveyorBlock.HINGE, side)
            val shape = state.getCollisionShape(test.level, pos, context)
            val expected = mutableSetOf(plate)
            if (side != RollerHinge.Side.NONE) {
                for (pin in listOf(.0, .875)) {
                    expected.add(if (direction.axis == Direction.Axis.Z)
                        AABB(pin, .375, .375, pin + .125, .625, .625) else
                        AABB(.375, .375, pin, .625, .625, pin + .125))
                }
            }
            check(shape.toAabbs().toSet() == expected)
            check(state.getCollisionShape(test.level, pos, context) === shape)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerSwitchAfterBlockedIntake(test: GameTestHelper) {
        val level = test.level
        val first = test.roller(cell, Direction.EAST)
        val inventory = checkNotNull(first.inventory)
        check(inventory.insertOn(RollerDeckFace.UPPER, 0, ItemStack(Items.COAL), Direction.UP).isEmpty)
        val pos = first.blockPos
        for (side in listOf(Direction.NORTH, Direction.SOUTH)) {
            val facing = if (side == Direction.NORTH) Direction.EAST else Direction.WEST
            val second = test.roller(cell.relative(side), facing)
            val z = pos.z + .5 + side.stepZ * .45
            val drop = ItemEntity(level, pos.x + .5, pos.y + RollerDeckFace.UPPER.surface, z, ItemStack(Items.BRICK))
            drop.setDeltaMovement(.25, -.01, side.stepZ * .1)
            first.blockState.entityInside(level, pos, drop)
            check(drop.isAlive)

            drop.setPos(drop.x + .1, drop.y, drop.z + side.stepZ * .1)
            drop.setDeltaMovement(.125, -.01, side.stepZ * .1)
            second.blockState.entityInside(level, second.blockPos, drop)
            check(!drop.isAlive)
            val receiving = checkNotNull(second.inventory)
            receiving.write(level.registryAccess())
            val load = receiving.transportedItems.single() as RollerMomentumAccess
            check(load.`waterparked$rollerSpeed`() == facing.stepX * .125f) {
                "A rejected inlet supplied a different run's landing speed"
            }
        }
        test.succeed()
    }
}
