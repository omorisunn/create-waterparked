package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.kinetics.belt.BeltBlock
import com.simibubi.create.content.kinetics.belt.BeltBlockEntity
import com.simibubi.create.content.kinetics.belt.BeltPart
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.*

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerLandingGameTests {
    private fun GameTestHelper.roller(cell: BlockPos, direction: Direction): RollerConveyorBlockEntity {
        setBlock(cell, ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, direction))
        return getBlockEntity<RollerConveyorBlockEntity>(cell)
    }

    private val TransportedItemStack.speed get() = (this as RollerMomentumAccess).`waterparked$rollerSpeed`()

    private fun land(deck: RollerConveyorBlockEntity, vx: Double): ItemEntity {
        val cell = deck.blockPos
        val level = checkNotNull(deck.level)
        val drop = ItemEntity(level, cell.x + .5, cell.y + RollerDeckFace.UPPER.surface, cell.z + .5,
            ItemStack(Items.COPPER_INGOT, 3))
        drop.setDeltaMovement(vx, -.12, .0)
        deck.blockState.entityInside(level, cell, drop)
        return drop
    }

    // Simulate another mod constructing a transported stack from a callback during can-insert.
    private class Probe(private val callback: () -> Unit) :
        TransportedItemStack(ItemStack(Items.GOLD_INGOT)), RollerMomentumAccess {
        var first = true
        init { beltPosition = .5f }

        override fun `waterparked$deckLane`(): Int {
            if (first) {
                first = false
                callback()
            }
            return RollerDeckFace.LOWER.lane
        }

        override fun `waterparked$setDeckLane`(lane: Int) = Unit
        override fun `waterparked$rollerSpeed`() = RollerMomentum.NO_LANDING
        override fun `waterparked$setRollerSpeed`(speed: Float) = Unit
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerNestedLanding(test: GameTestHelper) {
        val outer = test.roller(BlockPos(1, 1, 1), Direction.EAST)
        val inner = test.roller(BlockPos(1, 1, 3), Direction.WEST)
        val inventory = checkNotNull(outer.inventory)
        val peer = checkNotNull(inner.inventory)
        var native: TransportedItemStack? = null
        val hook = Probe {
            native = TransportedItemStack(ItemStack(Items.IRON_INGOT))
            check(!land(inner, .23).isAlive)
        }
        inventory.transportedItems.add(hook)
        check(!land(outer, .31).isAlive)
        val registry = test.level.registryAccess()
        inventory.transportedItems.remove(hook)
        inventory.write(registry)
        peer.write(registry)
        check(native?.speed == RollerMomentum.NO_LANDING) { "A native Create item received the outer speed ${native?.speed}" }
        check(inventory.transportedItems.single().speed == .31f)
        check(peer.transportedItems.single().speed == -.23f)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun rollerNativeBeltReturn(test: GameTestHelper) {
        val origin = BlockPos(3, 2, 8)
        val entry = test.roller(origin, Direction.WEST)
        repeat(4) { test.roller(origin.east(it + 3), Direction.EAST) }
        val receiver = test.getBlockEntity<RollerConveyorBlockEntity>(origin.east(3))
        check(receiver.deckLength == 4 && receiver.isController)
        val belt = AllBlocks.BELT.get().defaultBlockState().setValue(BeltBlock.HORIZONTAL_FACING, Direction.EAST)
        test.setBlock(origin.east(), belt.setValue(BeltBlock.PART, BeltPart.START))
        test.setBlock(origin.east(2), belt.setValue(BeltBlock.PART, BeltPart.END))
        BeltBlock.initBelt(test.level, test.absolutePos(origin.east()))
        val native = test.getBlockEntity<BeltBlockEntity>(origin.east())
        check(native.isController && native.beltLength == 2)
        val motor = origin.east().south()
        test.setBlock(motor, AllBlocks.CREATIVE_MOTOR.get().defaultBlockState()
            .setValue(BlockStateProperties.FACING, Direction.NORTH))
        val drive = test.getBlockEntity<CreativeMotorBlockEntity>(motor)
        drive.generatedSpeed.setValue(120)
        drive.updateGeneratedRotation()
        check(native.hasNetwork() && native.speed == -120f && native.movementFacing == Direction.EAST)
        val input = checkNotNull(entry.inventory)
        val output = checkNotNull(receiver.inventory)
        val registry = test.level.registryAccess()
        check(!land(entry, .25).isAlive)
        input.write(registry)
        check(input.transportedItems.single().speed == -.25f)
        var crossed = false
        fun watch() {
            val travel = checkNotNull(native.inventory)
            travel.transportedItems.singleOrNull()?.let { load ->
                check(load.speed == -.25f)
                crossed = true
            }
            val load = output.transportedItems.singleOrNull()
            if (load != null) {
                check(crossed && !input.hasCargo() && travel.transportedItems.isEmpty())
                check(load.speed == .25f) { "Receiver used ${load.speed} along the previous roller's reversed local axis" }
                if (load.beltPosition > 1f) {
                    output.read(output.write(registry), registry)
                    val saved = output.transportedItems.single()
                    check(saved.stack.count == 3 && saved.stack.`is`(Items.COPPER_INGOT) && saved.speed == .25f)
                    test.succeed()
                    return
                }
            }
            test.runAfterDelay(1) { watch() }
        }
        watch()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerReverseCornerFeed(test: GameTestHelper) {
        val source = test.roller(BlockPos(1, 1, 2), Direction.WEST)
        val corner = test.roller(BlockPos(2, 1, 2), Direction.SOUTH)
        val input = checkNotNull(source.inventory)
        val output = checkNotNull(corner.inventory)
        val registry = test.level.registryAccess()
        check(source.deckFacing == Direction.WEST && corner.deckFacing == Direction.SOUTH)
        check(!land(source, .25).isAlive)
        input.write(registry)
        val approaching = input.transportedItems.single()
        check(approaching.speed == -.25f)
        approaching.beltPosition = .005f
        input.tick()
        check(input.transportedItems.isEmpty())
        output.write(registry)
        val turning = output.transportedItems.single()
        check(turning.insertedFrom == Direction.EAST)
        check(turning.speed == .25f) { "The receiving roller kept a sideways sign of ${turning.speed}" }
        val before = turning.beltPosition
        output.tick()
        check(turning.beltPosition > before)
        test.succeed()
    }
}
