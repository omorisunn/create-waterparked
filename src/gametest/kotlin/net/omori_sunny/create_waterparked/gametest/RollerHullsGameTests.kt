package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.kinetics.belt.behaviour.DirectBeltInputBehaviour
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Item
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity
import net.omori_sunny.create_waterparked.content.roller.RollerDeckFace
import kotlin.math.abs

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerHullsGameTests {
    private val tandem get() = ModItems.INFLATABLE_BOAT_1X2
    private val family get() = ModItems.INFLATABLE_BOAT_2X2

    private class Row(val cap: Int, val cells: List<RollerConveyorBlockEntity>) {
        val owners = cells.filterIndexed { i, _ -> i % cap == 0 }
        fun handler(cell: Int) = checkNotNull(cells[cell].handler()) { "No handler on cell $cell of a $cap-cell controller" }
    }

    // All three rows share the same axle. Supply the four-cell controller
    // after partitioning so the motor cannot rebuild a synthetic short row.
    private fun drive(test: GameTestHelper, rows: List<Row>, reverse: Boolean) {
        val at = rows.last().cells[1].blockPos.south()
        check(test.level.setBlockAndUpdate(at, AllBlocks.CREATIVE_MOTOR.get().defaultBlockState()
            .setValue(BlockStateProperties.FACING, Direction.NORTH)))
        val motor = test.level.getBlockEntity(at) as CreativeMotorBlockEntity
        motor.generatedSpeed.setValue(if (reverse) -120 else 120)
        motor.updateGeneratedRotation()
        for (row in rows) for (cell in row.cells) {
            check(cell.hasNetwork() && cell.deckLength == row.cap && cell.runDeckSpeed() == if (reverse) -.25f else .25f) {
                "Incorrect drive at ${cell.blockPos}, cap ${row.cap}/${cell.deckLength}, speed ${cell.runDeckSpeed()}"
            }
        }
    }

    // Represent a continuous four-cell row and two partitions with identical geometry.
    private fun rows(
        test: GameTestHelper, reverse: Boolean = false, crossChunk: Boolean = false, stop: Boolean = true
    ): List<Row> {
        // Keep the stern clear of the structure barrier. The long template
        // can put cells 1 and 2 on opposite sides of a real chunk seam.
        val first = if (crossChunk) 1 + ((13 - test.absolutePos(BlockPos.ZERO).x) and 15) else 1
        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        val rows = listOf(1, 2, 4).mapIndexed { i, cap ->
            val start = BlockPos(first, 1, i + 1)
            if (stop) test.setBlock(if (reverse) start.west() else start.east(4), Blocks.SMOOTH_STONE)
            repeat(4) { test.setBlock(start.east(it), state) }
            Row(cap, List(4) { test.getBlockEntity<RollerConveyorBlockEntity>(start.east(it)) })
        }
        for (row in rows) {
            if (crossChunk) check(ChunkPos(row.cells[1].blockPos) != ChunkPos(row.cells[2].blockPos))
            for ((i, member) in row.cells.withIndex()) {
                val head = row.cells[i - i % row.cap]
                member.setDeck(head.blockPos, i % row.cap, row.cap)
            }
        }
        return rows
    }

    @JvmStatic
    @GameTest(template = "roller_span")
    fun rollerHullReservations(test: GameTestHelper) {
        for (row in rows(test, stop = false)) {
            val centre = row.handler(1)
            check(centre.insertItem(0, ItemStack(tandem), false).isEmpty)
            for (owner in row.owners) if (owner !== row.cells[1].deckController()) {
                check(owner.deckInventory == null) { "An empty neighbour allocated cargo during a clearance check" }
            }
            for (i in listOf(0, 2)) {
                val member = row.cells[i]
                val input = checkNotNull(BlockEntityBehaviour.get(member, DirectBeltInputBehaviour.TYPE))
                for (kind in listOf(family, Items.GOLD_INGOT)) {
                    for (simulate in listOf(true, false)) {
                        val stack = ItemStack(kind)
                        check(row.handler(i).insertItem(0, stack, simulate) === stack)
                        check(input.handleInsertion(stack, Direction.UP, simulate) === stack)
                        check(stack.count == 1)
                    }
                }
                check(!member.absorb(ItemStack(tandem), RollerDeckFace.UPPER).isEmpty)
            }
            check(row.handler(3).insertItem(0, ItemStack(family), true).isEmpty)
            // The underside runs independently even when a hull covers the upper face.
            val below = row.cells[2]
            check(below.absorb(ItemStack(family), RollerDeckFace.LOWER).isEmpty)
            check(!row.cells[3].absorb(ItemStack(tandem), RollerDeckFace.LOWER).isEmpty)
            row.owners.forEach { it.getUpdateTag(test.level.registryAccess()) }
            check(centre.extractItem(0, 1, false).`is`(tandem))
            // A removed load is no longer a reservation, even before the next inventory tick.
            check(row.handler(0).insertItem(0, ItemStack(Items.GOLD_INGOT), false).isEmpty)
            check(row.handler(1).insertItem(0, ItemStack(Items.IRON_INGOT), true).isEmpty)
            check(!row.handler(1).insertItem(0, ItemStack(tandem), true).isEmpty)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "roller_span")
    fun rollerHullAtStop(test: GameTestHelper) {
        val rows = rows(test)
        drive(test, rows, false)
        val row = rows.last()
        val end = row.handler(3)
        val hull = ItemStack(tandem)
        check(end.insertItem(0, hull, true) === hull && end.insertItem(0, hull, false) === hull)
        check(end.insertItem(0, ItemStack(Items.IRON_INGOT), true).isEmpty)
        val owner = row.owners.single()
        val inventory = checkNotNull(owner.inventory)
        // A pre-existing load may already be over the new stop line.
        val old = TransportedItemStack(hull).apply {
            beltPosition = 3.55f
            prevBeltPosition = beltPosition
        }
        inventory.addItem(old)
        inventory.tick()
        check(inventory.transportedItems.singleOrNull() === old && old.beltPosition == 3.55f) { "A loaded boat moved into the stop" }
        val stop = row.cells.last().blockPos.east()
        check(test.level.getBlockState(stop).`is`(Blocks.SMOOTH_STONE))
        check(test.level.setBlockAndUpdate(stop, Blocks.AIR.defaultBlockState()))
        test.runAfterDelay(1) {
            inventory.tick()
            check(old.beltPosition > 3.55f && inventory.transportedItems.singleOrNull() === old) { "A boat did not resume after removing the stop" }
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "roller_span")
    fun rollerHullSpacing(test: GameTestHelper) = queue(test, tandem, family, 2f, crossChunk = true)

    @JvmStatic
    @GameTest(template = "roller_span")
    fun rollerHullSpacingReverse(test: GameTestHelper) = queue(test, family, tandem, 2f, reverse = true, crossChunk = true)

    @JvmStatic
    @GameTest(template = "roller_span")
    fun rollerHullBehindItem(test: GameTestHelper) = queue(test, family, Items.COPPER_INGOT, 1.5f)

    @JvmStatic
    @GameTest(template = "roller_span")
    fun rollerItemBehindHull(test: GameTestHelper) = queue(test, Items.COPPER_INGOT, tandem, 1.5f)

    @JvmStatic
    @GameTest(template = "roller_span")
    fun rollerOrdinarySpacing(test: GameTestHelper) = queue(test, Items.GOLD_INGOT, Items.COPPER_INGOT, 1f)

    // The idle motor runs at 32 rpm, so an ordinary stack clears its
    // one-block slot every 15 ticks. Feed at the vanilla hopper's next cycle.
    @JvmStatic
    @GameTest(template = "roller_span", timeoutTicks = 210)
    fun rollerOrdinaryFlow(test: GameTestHelper) {
        val rows = rows(test)
        val received = IntArray(rows.size)
        fun step(tick: Int) {
            for ((index, row) in rows.withIndex()) {
                val stack = row.handler(3).extractItem(0, 64, false)
                if (!stack.isEmpty) {
                    received[index]++
                    check(stack.`is`(Items.COPPER_INGOT) && stack.count == received[index]) {
                        "Missing or reordered stack on ${row.cap}-cell controllers at tick $tick"
                    }
                }
                if (tick < 128 && tick % 16 == 0) {
                    val next = ItemStack(Items.COPPER_INGOT, 1 + tick / 16)
                    check(row.handler(0).insertItem(0, next, false).isEmpty) {
                        "Ordinary cargo backed up on ${row.cap}-cell controllers at tick $tick"
                    }
                }
            }
            if (tick < 176) test.runAfterDelay(1) { step(tick + 1) }
            else {
                check(received.all { it == 8 })
                test.succeed()
            }
        }
        step(0)
    }

    @JvmStatic
    @GameTest(template = "roller_span")
    fun rollerLegacyOverlappingHulls(test: GameTestHelper) = queue(test, family, tandem, 2f, legacy = true, crossChunk = true)

    @JvmStatic
    @GameTest(template = "roller_span")
    fun rollerHullEndChanges(test: GameTestHelper) {
        val start = BlockPos(3, 1, 2)
        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        fun offer(pos: BlockPos): Boolean {
            val member = test.getBlockEntity<RollerConveyorBlockEntity>(pos)
            return checkNotNull(member.handler()).insertItem(0, ItemStack(family), true).isEmpty
        }
        test.setBlock(start, state)
        test.setBlock(start.east(), state)
        val owner = test.getBlockEntity<RollerConveyorBlockEntity>(start)
        val inventory = checkNotNull(owner.inventory)
        // Change both stops in the same tick. A cached world lookup would miss one.
        check(offer(start) && offer(start.east()))
        test.setBlock(start.west(), Blocks.SMOOTH_STONE)
        test.setBlock(start.east(2), Blocks.SMOOTH_STONE)
        check(!offer(start) && !offer(start.east()))
        test.setBlock(start.west(), Blocks.AIR)
        test.setBlock(start.east(2), Blocks.AIR)
        check(offer(start) && offer(start.east()))

        // Growing and trimming the same live inventory changes its endpoint.
        test.setBlock(start.east(2), state)
        test.setBlock(start.east(3), Blocks.SMOOTH_STONE)
        check(owner.deckLength == 3 && owner.inventory === inventory)
        check(!offer(start.east(2)))
        test.setBlock(start.east(2), Blocks.AIR)
        check(owner.deckLength == 2 && owner.inventory === inventory)
        check(offer(start.east()))

        val turn = start.east(10)
        test.setBlock(turn, state)
        test.setBlock(turn.east(), Blocks.SMOOTH_STONE)
        check(!offer(turn))
        test.setBlock(turn, state.setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.NORTH))
        check(offer(turn))
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "roller_span")
    fun rollerHullsOutOfOrder(test: GameTestHelper) {
        val row = rows(test, stop = false).last()
        val inventory = checkNotNull(row.owners.single().inventory)
        val inputs = listOf(row.handler(0), row.handler(1))
        val stack = ItemStack(Items.COPPER_INGOT)
        val here = TransportedItemStack(ItemStack(tandem)).apply { beltPosition = 1.4375f }
        val far = TransportedItemStack(ItemStack(Items.GOLD_INGOT)).apply { beltPosition = 3.4375f }
        // External processing can reorder public loads before the next movement step.
        // Probe the endpoint hint as well as a middle cell with no hint.
        for (positive in listOf(true, false)) for (swapped in listOf(true, false)) {
            inventory.positiveOrder = positive
            inventory.transportedItems.clear()
            inventory.transportedItems.addAll(if (swapped) listOf(far, here) else listOf(here, far))
            for (input in inputs) {
                check(input.insertItem(0, stack, true) === stack)
                check(input.insertItem(0, stack, false) === stack)
            }
        }
        inventory.removeItem(here)
        check(inputs.all { it.insertItem(0, stack, true).isEmpty })
        inventory.addItem(TransportedItemStack(ItemStack(family)).apply { beltPosition = 1.4375f })
        check(inputs.all { it.insertItem(0, stack, true) === stack })
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "roller_span")
    fun rollerHullLiveSeam(test: GameTestHelper) {
        val row = rows(test, crossChunk = true, stop = false).first()
        val input = row.handler(1)
        val neighbour = row.cells[2]
        val registry = test.level.registryAccess()
        val empty = neighbour.saveWithFullMetadata(registry)
        val stack = ItemStack(Items.COPPER_INGOT)
        check(input.insertItem(0, stack, true).isEmpty)
        check(row.handler(2).insertItem(0, ItemStack(tandem), false).isEmpty)
        check(input.insertItem(0, stack, true) === stack)
        val occupied = neighbour.saveWithFullMetadata(registry)

        // Across the chunk boundary both the owner and its cargo can change
        // before the next tick. Keep the original input port throughout.
        val fresh = ModBlocks.ROLLER_CONVEYOR.newBlockEntity(neighbour.blockPos, neighbour.blockState)
            as RollerConveyorBlockEntity
        fresh.setLevel(test.level)
        fresh.loadWithComponents(empty, registry)
        test.level.setBlockEntity(fresh)
        check(neighbour.isRemoved && input.insertItem(0, stack, true).isEmpty)
        fresh.loadWithComponents(occupied, registry)
        check(input.insertItem(0, stack, true) === stack)

        // A loaded chunk can still have pending NBT in place of a live
        // block entity. The saved boat must reserve its space on first access.
        val saved = fresh.saveWithFullMetadata(registry)
        val ids = saved.getCompound("Inventory").getIntArray("LoadIds")
        check(ids.size == 1)
        val pos = fresh.blockPos
        val chunk = test.level.getChunkAt(pos)
        chunk.removeBlockEntity(pos)
        chunk.setBlockEntityNbt(saved)
        check(fresh.isRemoved && pos !in chunk.blockEntities && chunk.getBlockEntityNbt(pos) != null)
        check(input.insertItem(0, stack, true) === stack)
        val restored = chunk.blockEntities.getValue(pos) as RollerConveyorBlockEntity
        check(restored.getUpdateTag(registry).getCompound("Inventory").getIntArray("LoadIds").contentEquals(ids))
        check(checkNotNull(restored.handler()).extractItem(0, 1, false).`is`(tandem))
        check(input.insertItem(0, stack, true).isEmpty)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerHullUnloadedEnds(test: GameTestHelper) {
        // A detached owner can still receive a simulation during teardown.
        // Place it at a chunk boundary without adding it to the world.
        val origin = test.absolutePos(BlockPos(2, 1, 2))
        val remote = BlockPos((origin.x and -16) + 4096, origin.y, origin.z)
        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        val owner = ModBlocks.ROLLER_CONVEYOR.newBlockEntity(remote, state) as RollerConveyorBlockEntity
        owner.setLevel(test.level)
        owner.deckLength = 1
        val inventory = checkNotNull(owner.inventory)
        fun unloaded() = !test.level.isLoaded(remote.west()) && !test.level.isLoaded(remote.east())
        check(unloaded())
        for (kind in listOf(Items.IRON_INGOT, family)) {
            inventory.insertFromHandler(0, ItemStack(kind), true)
            check(unloaded() && !inventory.hasCargo())
        }
        test.succeed()
    }

    private fun queue(
        test: GameTestHelper, behind: Item, ahead: Item, spacing: Float,
        reverse: Boolean = false, legacy: Boolean = false, crossChunk: Boolean = false
    ) {
        val rows = rows(test, reverse, crossChunk)
        val registry = test.level.registryAccess()
        val rear = if (reverse) 3 else 0
        val lead = if (legacy || reverse) 1 else 2
        val expected = mapOf(
            behind to ItemStack(behind).apply { set(DataComponents.CUSTOM_NAME, Component.literal("Trailing")) },
            ahead to ItemStack(ahead).apply { set(DataComponents.CUSTOM_NAME, Component.literal("Leading")) }
        )
        fun ids(): Map<Item, Int> {
            val owner = rows.last().owners.single()
            val ids = owner.getUpdateTag(registry).getCompound("Inventory").getIntArray("LoadIds")
            val loads = checkNotNull(owner.inventory).transportedItems
            return loads.indices.associate { loads[it].stack.item to ids[it] }
        }
        for (row in rows) {
            fun add(i: Int, item: Item) {
                val cargo = expected.getValue(item).copy()
                if (!legacy) {
                    check(row.handler(i).insertItem(0, cargo, false).isEmpty) { "Could not load $item on cell $i, cap=${row.cap}" }
                    return
                }
                val member = row.cells[i]
                checkNotNull(member.inventory).addItem(TransportedItemStack(cargo).apply {
                    beltPosition = member.index + .4375f
                    prevBeltPosition = beltPosition
                })
            }
            add(rear, behind)
            add(lead, ahead)
            if (legacy) for (owner in row.owners) {
                val saved = owner.saveWithFullMetadata(registry)
                val tag = saved.getCompound("Inventory")
                // Non-consecutive IDs expose a reload that silently renumbers old cargo.
                val oldIDs = IntArray(tag.getIntArray("LoadIds").size) { 107 + it * 5 }
                if (oldIDs.isNotEmpty()) {
                    tag.putIntArray("LoadIds", oldIDs)
                    tag.putInt("NextLoadId", 130)
                }
                owner.loadWithComponents(saved, registry)
                val restored = owner.getUpdateTag(registry).getCompound("Inventory")
                check(restored.getIntArray("LoadIds").contentEquals(oldIDs))
                if (oldIDs.isNotEmpty()) check(restored.getInt("NextLoadId") == 130)
            }
        }
        drive(test, rows, reverse)
        val originalIDs = ids()
        check(originalIDs.size == 2)
        fun step(ticks: Int) {
            for (row in rows) {
                val actual = mutableMapOf<Item, Float>()
                for ((i, owner) in row.owners.withIndex()) {
                    check(owner.hasNetwork() && owner.isController && owner.deckLength == row.cap) {
                        "Controller changed while running, cap ${row.cap}, actual ${owner.deckLength}, network ${owner.hasNetwork()}"
                    }
                    val ids = owner.getUpdateTag(registry).getCompound("Inventory").getIntArray("LoadIds")
                    val loads = checkNotNull(owner.inventory).transportedItems
                    check(ids.size == loads.size && ids.all { it > 0 } && ids.distinct().size == loads.size)
                    for (load in loads) {
                        check(ItemStack.matches(load.stack, expected.getValue(load.stack.item))) { "Changed components on ${load.stack}" }
                        check(actual.put(load.stack.item, i * row.cap + load.beltPosition) == null)
                    }
                }
                val gap = (actual.getValue(ahead) - actual.getValue(behind)) * if (reverse) -1 else 1
                check(actual.size == 2 && gap > 0f) { "Cargo lost or reordered on ${row.cap}-cell controllers: $actual" }
                if (!legacy) check(gap >= spacing - .0001f) { "Overlapping cargo on ${row.cap}-cell controllers: $actual" }
                if (ticks == 0) {
                    check(abs(gap - spacing) < .0001f) { "Wrong final gap $gap on ${row.cap}-cell controllers: $actual" }
                    val margin = if (reverse) actual.getValue(ahead) else 4f - actual.getValue(ahead)
                    val stop = if (ahead is InflatableBoat1x2Item) .999f else .45f
                    check(abs(margin - stop) < .0001f) { "Wrong stop margin $margin on ${row.cap}-cell controllers" }
                    check(row.handler(if (reverse) 0 else 3).getStackInSlot(0).`is`(ahead)) { "Last slot lost its load at margin $margin" }
                }
            }
            check(ids() == originalIDs)
            if (ticks == 0) test.succeed() else test.runAfterDelay(1) { step(ticks - 1) }
        }
        step(28)
    }
}
