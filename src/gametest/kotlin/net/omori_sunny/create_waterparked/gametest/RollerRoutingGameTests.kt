package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import com.simibubi.create.content.logistics.box.PackageEntity
import com.simibubi.create.content.logistics.box.PackageItem
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.neoforged.neoforge.items.IItemHandler
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.*

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerRoutingGameTests {
    private fun load(offset: Float, lower: Boolean, hold: Boolean = false) =
        TransportedItemStack(ItemStack(Items.IRON_INGOT)).apply {
            beltPosition = offset
            prevBeltPosition = offset
            lockedExternally = hold
            (this as RollerMomentumAccess).`waterparked$setDeckLane`(if (lower) 1 else 0)
        }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerLaneQueueWithDepartures(test: GameTestHelper) {
        val head = BlockPos(0, 1, 2)
        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        repeat(4) { test.setBlock(head.east(it), state) }
        val inventory = checkNotNull(test.getBlockEntity<RollerConveyorBlockEntity>(head).inventory)
        val exit = load(3.99f, false)
        val empty = load(3.25f, true).apply { stack = ItemStack.EMPTY }
        val upper = load(2.99f, false)
        val lower = load(1.95f, true)
        val free = load(.25f, true)
        inventory.transportedItems.addAll(listOf(
            exit, empty, load(2.95f, true, true), upper, lower, free
        ))
        inventory.tick()
        check(inventory.transportedItems.size == 4 && exit !in inventory.transportedItems) {
            "A departing load remained on the row at ${exit.beltPosition}"
        }
        check(upper.beltPosition == 3f && lower.beltPosition == 1.95f) {
            "Held, deleted or departing loads shifted following lane links"
        }
        check(free.beltPosition > .25f)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerLaneSpacingAndSnapshots(test: GameTestHelper) {
        val head = BlockPos(0, 1, 2)
        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        repeat(5) { test.setBlock(head.east(it), state) }
        val deck = test.getBlockEntity(head) as RollerConveyorBlockEntity
        check(deck.deckLength == 5)
        val contact = ItemEntity(test.level, .0, .0, .0, ItemStack(Items.IRON_INGOT))
        var measurements = 0
        fun landing(tick: Long, speed: Float) = RollerEntry.speedFor(contact, tick) { measurements++; speed }
        check(landing(1L, .3f) == .3f)
        repeat(20) { check(landing(2L, -.4f) == .3f) }
        check(measurements == 1) { "Landing velocity was remeasured while centring" }
        check(landing(23L, -.2f) == -.2f) { "Landing retained an expired contact" }
        RollerEntry.forget(contact)
        check(landing(23L, .25f) == .25f)
        RollerEntry.forget(contact)
        val inventory = RollerDeckInventory(deck)
        val upper = load(2.5f, false)
        val lower = load(2f, true)
        val free = load(.375f, true)
        inventory.transportedItems.addAll(listOf(load(3.5f, false, true), load(3f, true, true), upper, lower, free))
        inventory.tick()
        check(upper.beltPosition == 2.5f && lower.beltPosition == 2f) { "An intervening load on the other face broke spacing" }
        val moved = free.beltPosition
        check(moved > .375f)
        inventory.tick()
        check(free.beltPosition == moved) { "Second tick moved the load twice" }

        val registries = test.level.registryAccess()
        val snapshot = inventory.write(registries)
        val ids = snapshot.getIntArray("LoadIds")
        check(ids.size == 5 && ids.distinct().size == 5)
        inventory.lazyClientItem = load(1f, true)
        inventory.addItem(load(1.25f, false))
        repeat(128) {
            inventory.read(snapshot, registries)
            check(inventory.trackedLoadCount == 5 && inventory.lazyClientItem == null) { "Old stack references survived a keyframe" }
        }
        check(inventory.transportedItems.count { inventory.faceOf(it) == RollerDeckFace.LOWER } == 3)
        check(inventory.write(registries).getIntArray("LoadIds").contentEquals(ids))
        inventory.read(RollerDeckInventory(deck).write(registries), registries)
        check(inventory.trackedLoadCount == 0 && inventory.transportedItems.isEmpty())

        // Simulate breaking a run before accepted insertions and removals have ticked.
        val removed = load(1f, false)
        inventory.transportedItems.add(removed)
        inventory.removeItem(removed)
        inventory.addItem(load(2f, false).apply { stack = ItemStack(Items.GOLD_INGOT, 3) })
        inventory.ejectAll()
        val drops = test.level.getEntitiesOfClass(ItemEntity::class.java, test.bounds)
        check(drops.size == 1 && drops.single().item.`is`(Items.GOLD_INGOT) && drops.single().item.count == 3) {
            "Teardown lost an accepted insertion or re-ejected a consumed load"
        }
        check(inventory.write(registries).getIntArray("LoadIds").isEmpty())
        test.succeed()
    }

    private fun cappedDeck(test: GameTestHelper, z: Int, reversed: Boolean): List<RollerConveyorBlockEntity> {
        val start = BlockPos(0, 1, z)
        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        repeat(5) { test.setBlock(start.east(it), state) }
        val cells = List(5) { test.getBlockEntity(start.east(it)) as RollerConveyorBlockEntity }
        // Emulate the final placements around an existing full three-cell controller,
        // without changing the server config or requiring a 65-cell GameTest structure.
        for ((i, cell) in cells.withIndex()) {
            val first = if (reversed) 2 else 0
            if (i in first..first + 2) cell.setDeck(cells[first].blockPos, i - first, 3)
            else cell.setDeck(cell.blockPos, 0, 1)
        }
        val split = if (reversed) 2 else 3
        for (cell in if (reversed) cells else cells.reversed()) {
            RollerDeck.refresh(test.level, cell.blockPos, Direction.EAST, alignRun = false, limit = 3)
        }
        for ((i, cell) in cells.withIndex()) {
            val first = if (i < split) 0 else split
            check(cell.controllerPosition() == cells[first].blockPos)
            check(cell.index == i - first && cell.deckLength == if (i < split) split else 5 - split)
        }
        val a = cells[split - 1]
        val b = cells[split]
        check(a.propagateRotationTo(b, state, state, b.blockPos.subtract(a.blockPos), false, false) == 1f)
        check(b.propagateRotationTo(a, state, state, a.blockPos.subtract(b.blockPos), false, false) == 1f)
        check(a.propagateRotationTo(b, state, state, b.blockPos.subtract(a.blockPos), true, false) == 0f)
        val handler = test.level.getCapability<IItemHandler, Direction?>(Capabilities.ItemHandler.BLOCK, b.blockPos, Direction.UP)
        check(checkNotNull(handler) === b.handler())
        return cells
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerControllerHandoffs(test: GameTestHelper) {
        for (forward in listOf(false, true)) {
            val cells = cappedDeck(test, if (forward) 1 else 3, !forward)
            val from = cells[if (forward) 0 else 2].inventory!!
            val to = cells[if (forward) 3 else 0].inventory!!
            val item = load(if (forward) 2.98f else .02f, !forward)
            val name = Component.literal("A ticket for three")
            item.stack.set(DataComponents.CUSTOM_NAME, name)
            item.stack.count = 3
            (item as RollerMomentumAccess).`waterparked$setRollerSpeed`(if (forward) .1f else -.1f)
            from.transportedItems.add(item)
            // The same crossing must advance exactly once, independently of block tick order.
            if (!forward) to.tick()
            from.tick()
            if (forward) to.tick()
            to.write(test.level.registryAccess())
            check(from.transportedItems.isEmpty()) { "Sender retained a duplicate load" }
            val received = to.transportedItems.single()
            check(received.stack.count == 3 && received.stack.get(DataComponents.CUSTOM_NAME) == name)
            check(to.faceOf(received) == if (forward) RollerDeckFace.UPPER else RollerDeckFace.LOWER)
            val previous = if (forward) -.02f else 2.02f
            check(kotlin.math.abs(received.prevBeltPosition - previous) < .0001f && !received.lockedExternally) {
                "Crossing lost its previous offset or carried a stale external lock"
            }
            val expected = if (forward) .08f else 1.92f
            check(kotlin.math.abs(received.beltPosition - expected) < .0001f) {
                "Wrong crossing distance ${received.beltPosition} instead of $expected"
            }
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerPickupReleasesSeamImmediately(test: GameTestHelper) {
        for (forward in listOf(false, true)) {
            val cells = cappedDeck(test, if (forward) 1 else 3, !forward)
            val from = checkNotNull(cells[if (forward) 0 else 2].inventory)
            val inlet = cells[if (forward) 3 else 1]
            val to = checkNotNull(inlet.inventory)
            val port = checkNotNull(inlet.handler())
            val near = if (forward) .45f else 1.55f
            val pickup = load(near, false)
            val far = load(if (forward) 1.48f else .52f, false)
            to.transportedItems.addAll(listOf(far, pickup))
            check(port.extractItem(0, 1, false).`is`(Items.IRON_INGOT))
            check(port.extractItem(0, 1, true).isEmpty)
            to.applyToEachWithin(near, .4f) { error("A processor saw a collected stack") }

            // The receiver has not ticked. Neither the pending extraction nor
            // an occupied slot on the opposite face should hold back this load.
            val lower = load(near, true)
            to.addItem(lower)
            val next = load(if (forward) 2.98f else .02f, false)
            (next as RollerMomentumAccess).`waterparked$setRollerSpeed`(if (forward) .1f else -.1f)
            from.transportedItems.add(next)
            from.tick()
            to.write(test.level.registryAccess())
            check(!from.hasCargo() && pickup !in to.transportedItems)
            val received = to.transportedItems.single { it !== lower && it !== far }
            val expected = if (forward) .08f else 1.92f
            check(kotlin.math.abs(received.beltPosition - expected) < .0001f)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerControllerBoundarySpacingAndDrag(test: GameTestHelper) {
        val cells = cappedDeck(test, 2, false)
        val start = cells.first()
        val end = cells[3]
        val follower = load(2.39f, false)
        val otherLane = load(2.98f, true)
        start.inventory!!.transportedItems.addAll(listOf(follower, otherLane))
        end.inventory!!.addItem(load(.4f, false, hold = true))

        val edge = end.blockPos
        val x = edge.x - .01
        val passenger = ArmorStand(test.level, x, edge.y + 3.0 / 16, edge.z + .5)
        cells[2].addPassenger(passenger, cells[2].blockPos, cells[2].blockState)
        end.addPassenger(passenger, edge, end.blockState)
        start.tick()
        end.tick()
        check(kotlin.math.abs(passenger.x - x - start.runDeckSpeed()) < .0001) {
            "Two overlapping controllers moved a passenger more than once"
        }
        check(start.inventory!!.transportedItems.single() === follower)
        check(kotlin.math.abs(follower.beltPosition - 2.4f) < .0001f)
        check(end.inventory!!.transportedItems.size == 2) { "One lane blocked a crossing on the other face" }

        // Raising the cap joins whole decks, leaving every load at its previous world coordinate.
        val old = end.inventory!!
        val positions = old.transportedItems.map { end.vectorForOffset(it.beltPosition) }
        RollerDeck.refresh(test.level, edge, Direction.EAST, alignRun = false, limit = 5)
        check(old.transportedItems.isEmpty() && old.trackedLoadCount == 0)
        val joined = start.inventory!!
        check(joined.transportedItems.size == 3 && end.inventory === joined)
        for (pos in positions) check(joined.transportedItems.any {
            pos.distanceToSqr(start.vectorForOffset(it.beltPosition)) < 1e-8
        })
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerHingeLimits(test: GameTestHelper) {
        val level = test.level
        val player = test.makeMockPlayer(GameType.SURVIVAL)
        val fee = ItemStack(AllBlocks.SHAFT.get().asItem(), 2)
        val cells = cappedDeck(test, 1, false)
        val shaft = AllBlocks.SHAFT.get().defaultBlockState()
            .setValue(BlockStateProperties.AXIS, Direction.Axis.Z)
        for (cell in listOf(cells.first(), cells.last())) {
            check(!RollerHinge.install(level, cell.blockPos, cell.blockState, player, fee, Direction.NORTH))
            check(fee.count == 2) { "A rejected hinge consumed a shaft" }
        }
        test.setBlock(BlockPos(4, 1, 0), shaft)
        check(!RollerHinge.adoptShaft(level, cells.last().blockPos, cells.last().blockState))
        check(cells.all { it.hingeSide == RollerHinge.Side.NONE })

        // A parallel, unrelated row on the side must not count toward hinge length.
        val state = cells.first().blockState
        val start = BlockPos(1, 1, 3)
        for (pos in listOf(start, start.east(), start.south(), start.east().south())) test.setBlock(pos, state)
        val head = test.getBlockEntity(start) as RollerConveyorBlockEntity
        check(head.deckLength == 2)
        check(!RollerHinge.canHinge(level, head, limit = 1))
        check(RollerHinge.canHinge(level, head, limit = 2))
        check(RollerHinge.install(level, head.blockPos, state, player, fee, Direction.NORTH))
        check(head.hingeSide == RollerHinge.Side.LEFT && head.hingeOwned && fee.count == 1)
        check(RollerDeck.isHinged(level, head.blockPos.east()))
        check(!RollerDeck.isHinged(level, head.blockPos.south()))
        check(RollerHinge.uninstall(level, head.blockPos, player))
        check(head.hingeSide == RollerHinge.Side.NONE)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerHingeRetryLifetime(test: GameTestHelper) {
        val level = test.level
        val now = level.gameTime
        val pos = BlockPos(2, 1, 2)
        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
        test.setBlock(pos, state)
        val old = test.getBlockEntity(pos) as RollerConveyorBlockEntity
        // A missing pivot fails before Sable tries to create a plot.
        old.setHinge(RollerHinge.Side.LEFT, old.blockPos.above(), false)
        RollerHingeTilt.tryAssemble(level, old)
        check(old.hingeRetryAt == now + 20)
        old.hingeRetryAt = now + 1
        RollerHingeTilt.tryAssemble(level, old)
        check(old.hingeRetryAt == now + 1) { "A blocked attempt extended its own cooldown" }
        old.hingeRetryAt = now
        RollerHingeTilt.tryAssemble(level, old)
        check(old.hingeRetryAt == now + 20)

        // A restored controller owns its own next attempt, even at the old cell.
        val saved = old.saveWithFullMetadata(level.registryAccess())
        test.setBlock(pos, Blocks.AIR)
        test.setBlock(pos, state)
        val restored = test.getBlockEntity(pos) as RollerConveyorBlockEntity
        restored.loadWithComponents(saved, level.registryAccess())
        check(old !== restored && restored.hingeRetryAt == 0L)
        RollerHingeTilt.tryAssemble(level, restored)
        check(restored.hingeRetryAt == now + 20)
        restored.setHinge(RollerHinge.Side.NONE, null, false)
        check(restored.hingeRetryAt == 0L)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerLoadedExtensionAndMergeSave(test: GameTestHelper) {
        val start = BlockPos(0, 1, 2)
        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        val registries = test.level.registryAccess()
        fun deck(i: Int) = test.getBlockEntity(start.east(i)) as RollerConveyorBlockEntity
        fun cargo(i: Int, offset: Float, lower: Boolean, count: Int) = load(offset, lower).apply {
            stack = ItemStack(if (lower) Items.GOLD_INGOT else Items.IRON_INGOT, count)
            insertedAt = i
            insertedFrom = if (lower) Direction.DOWN else Direction.UP
        }
        fun reload(upper: Map<Float, Int>, lower: Map<Float, Int>) {
            // Chunk saving catches exceptions and can silently omit a broken block entity.
            // Serialize it directly so a missing insertion direction fails the test.
            val controller = deck(0)
            val snapshot = controller.saveWithFullMetadata(registries)
            controller.loadWithComponents(snapshot, registries)
            val inventory = controller.inventory!!
            val loads = inventory.transportedItems
            check(loads.size == upper.size + lower.size && inventory.trackedLoadCount == loads.size)
            check(loads.sumOf { it.stack.count } == upper.values.sum() + lower.values.sum())
            fun verify(face: RollerDeckFace, expected: Map<Float, Int>) {
                val lane = loads.filter { inventory.faceOf(it) == face }
                check(lane.associate { it.beltPosition to it.stack.count } == expected)
                for (item in lane) {
                    check(item.stack.`is`(if (face == RollerDeckFace.LOWER) Items.GOLD_INGOT else Items.IRON_INGOT))
                    check(item.insertedFrom == face.side)
                    check(item.insertedAt == -1) { "A moved load retained a stale insertion segment" }
                }
            }
            verify(RollerDeckFace.UPPER, upper)
            verify(RollerDeckFace.LOWER, lower)
        }

        // Add a new head while both committed and pending cargo are in flight.
        test.setBlock(start.east(), state)
        test.setBlock(start.east(2), state)
        val first = deck(1).inventory!!
        first.transportedItems.add(cargo(0, .75f, false, 3))
        first.addItem(cargo(1, 1.25f, true, 5))
        test.setBlock(start, state)
        check(deck(0).deckLength == 3 && first.transportedItems.isEmpty())
        reload(mapOf(1.75f to 3), mapOf(2.25f to 5))

        // Connect a second loaded deck, then serialize and reload the merged controller.
        test.setBlock(start.east(4), state)
        val second = deck(4).inventory!!
        second.transportedItems.add(cargo(0, .25f, false, 7))
        second.addItem(cargo(0, .75f, true, 11))
        test.setBlock(start.east(3), state)
        check(deck(0).deckLength == 5 && second.transportedItems.isEmpty())
        reload(mapOf(1.75f to 3, 4.25f to 7), mapOf(2.25f to 5, 4.75f to 11))

        val unsided = RollerDeckInventory(deck(0))
        check(unsided.insertOn(RollerDeckFace.LOWER, 0, ItemStack(Items.GOLD_INGOT), null).isEmpty)
        unsided.read(unsided.write(registries), registries)
        val loose = unsided.transportedItems.single()
        check(loose.insertedAt == -1 && loose.insertedFrom == Direction.DOWN)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerJunctionIsolation(test: GameTestHelper) {
        fun state(facing: Direction) = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, facing)
        fun deck(pos: BlockPos) = test.getBlockEntity(pos) as RollerConveyorBlockEntity
        val main = BlockPos(3, 1, 1)
        val branch = BlockPos(0, 1, 2)
        val tip = branch.east(2)
        repeat(3) { test.setBlock(main.south(it), state(Direction.SOUTH)) }
        val head = deck(main)
        val inventory = head.inventory!!
        val resident = load(.25f, true).apply { stack = ItemStack(Items.GOLD_INGOT, 4) }
        inventory.transportedItems.add(resident)
        fun checkMain(expected: Int) {
            repeat(3) { i ->
                val cell = deck(main.south(i))
                check(cell.deckFacing == Direction.SOUTH && cell.index == i && cell.deckLength == 3)
                check(cell.controllerPosition() == head.blockPos && cell.inventory === inventory)
            }
            inventory.write(test.level.registryAccess())
            check(inventory.transportedItems.size == expected && resident in inventory.transportedItems)
            check(resident.stack.count == 4 && resident.beltPosition == .25f)
            check(inventory.faceOf(resident) == RollerDeckFace.LOWER)
        }

        repeat(3) { test.setBlock(branch.east(it), state(Direction.EAST)) }
        checkMain(1)
        check(deck(branch).deckLength == 3)
        val from = deck(tip)
        val to = deck(main.south())
        check(RollerDeck.isEnd(test.level, from.blockPos, Direction.EAST))
        check(!RollerDeck.isEnd(test.level, to.blockPos, Direction.SOUTH))
        check(from.propagateRotationTo(to, from.blockState, to.blockState,
            to.blockPos.subtract(from.blockPos), false, false) == 0f)

        // A normal side feed still uses Create's direct input, independently of ownership.
        val sender = deck(branch).inventory!!
        sender.transportedItems.add(load(2.74f, false).apply { stack.count = 6 })
        sender.tick()
        check(sender.transportedItems.isEmpty()) { "Perpendicular side feed was blocked" }
        checkMain(2)
        val arrived = inventory.transportedItems.single { it !== resident }
        check(arrived.stack.`is`(Items.IRON_INGOT) && arrived.stack.count == 6)
        check(inventory.faceOf(arrived) == RollerDeckFace.UPPER)
        check(arrived.insertedAt == 1 && arrived.insertedFrom == Direction.EAST)
        val savedOffset = arrived.beltPosition

        test.setBlock(tip, Blocks.AIR)
        check(deck(branch).deckLength == 2)
        checkMain(2)
        test.setBlock(tip, state(Direction.EAST))
        check(deck(branch).deckLength == 3)
        checkMain(2)
        for (i in 2 downTo 0) test.setBlock(branch.east(i), Blocks.AIR)
        checkMain(2)
        check(arrived in inventory.transportedItems && arrived.beltPosition == savedOffset)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerInteriorCutAndReattachment(test: GameTestHelper) {
        val registries = test.level.registryAccess()
        fun cargo(offset: Float, count: Int, lower: Boolean = false) = load(offset, lower).apply { stack.count = count }
        for (facing in listOf(Direction.EAST, Direction.WEST)) {
            val start = if (facing == Direction.EAST) BlockPos(0, 2, 1) else BlockPos(4, 2, 3)
            val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
                .setValue(RollerConveyorBlock.HORIZONTAL_FACING, facing)
            fun cell(i: Int) = start.relative(facing, i)
            fun head(i: Int) = test.getBlockEntity(cell(i)) as RollerConveyorBlockEntity
            fun drops() = test.level.getEntitiesOfClass(ItemEntity::class.java, test.bounds)
                .filter { it.blockPosition().z == test.absolutePos(start).z }
            fun positions(inventory: RollerDeckInventory): Map<Int, Float> {
                val saved = inventory.write(registries)
                inventory.read(saved, registries)
                check(inventory.trackedLoadCount == inventory.transportedItems.size)
                for (load in inventory.transportedItems) {
                    val lower = load.stack.count == 3 || load.stack.count == 13
                    check(inventory.faceOf(load) == if (lower) RollerDeckFace.LOWER else RollerDeckFace.UPPER)
                }
                return inventory.transportedItems.associate { it.stack.count to it.beltPosition }
            }

            repeat(5) { test.setBlock(cell(it), state) }
            val original = head(0).inventory!!
            val extracted = cargo(2.5f, 17)
            original.transportedItems.addAll(listOf(cargo(.5f, 2), cargo(1.75f, 3, true),
                cargo(2f, 4), cargo(2.75f, 7, true), cargo(3f, 11), extracted))
            original.write(registries)
            original.removeItem(extracted)
            original.addItem(cargo(2.5f, 5))
            original.addItem(cargo(4.5f, 13, true))
            test.setBlock(cell(2), Blocks.AIR)
            check(head(0).deckLength == 2 && head(3).deckLength == 2)
            check(positions(original) == mapOf(2 to .5f, 3 to 1.75f, 4 to 2f))
            check(positions(head(3).inventory!!) == mapOf(11 to 0f, 13 to 1.5f))
            check(drops().map { it.item.count }.sorted() == listOf(5, 7)) { "Incorrect cut drops for $facing" }
            check(drops().all { it.blockPosition().x == test.absolutePos(cell(2)).x })

            test.setBlock(cell(2), state)
            check(head(0).deckLength == 5)
            check(positions(original) == mapOf(2 to .5f, 3 to 1.75f, 4 to 2f, 11 to 3f, 13 to 4.5f))
            // Breaking the real controller still ejects all surviving cargo exactly once.
            test.setBlock(cell(0), Blocks.AIR)
            check(drops().map { it.item.count }.sorted() == listOf(2, 3, 4, 5, 7, 11, 13))
            check(head(1).inventory!!.transportedItems.isEmpty())
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerCutBesideCappedController(test: GameTestHelper) {
        // A short side may merge with a previously independent controller at either end.
        for (earlier in listOf(false, true)) {
            val row = if (earlier) 1 else 3
            val cells = cappedDeck(test, row, earlier)
            val cut = if (earlier) 3 else 1
            fun add(index: Int, count: Int) {
                val segment = cells[index]
                val cargo = load(segment.index + .5f, index % 2 == 0).apply { stack.count = count }
                segment.inventory!!.addItem(cargo)
            }
            for (i in cells.indices) if (i != cut) add(i, i + 1)
            test.setBlock(BlockPos(cut, 1, row), Blocks.AIR)
            val controllers = listOf(cells[0], cells[cut + 1])
            val found = mutableListOf<Int>()
            for (controller in controllers) {
                check(controller.isController)
                val inventory = controller.inventory!!
                inventory.write(test.level.registryAccess())
                for (cargo in inventory.transportedItems) {
                    val i = cargo.stack.count - 1
                    found.add(i)
                    check(cells[i].inventory === inventory)
                    check(cargo.beltPosition == cells[i].index + .5f)
                    check(inventory.faceOf(cargo) == if (i % 2 == 0) RollerDeckFace.LOWER else RollerDeckFace.UPPER)
                }
            }
            check(found.sorted() == cells.indices.filter { it != cut })
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerAutomationRespectsStackBounds(test: GameTestHelper) {
        val pos = BlockPos(2, 2, 2)
        test.setBlock(pos, ModBlocks.ROLLER_CONVEYOR)
        val deck = test.getBlockEntity(pos) as RollerConveyorBlockEntity
        val handler = checkNotNull(test.level.getCapability<IItemHandler, Direction?>(
            Capabilities.ItemHandler.BLOCK, deck.blockPos, Direction.UP
        ))
        val inventory = deck.inventory!!
        val registries = test.level.registryAccess()
        val input = ItemStack(Items.PRISMARINE_SHARD, 7).apply {
            set(DataComponents.MAX_STACK_SIZE, 4)
            set(DataComponents.CUSTOM_NAME, Component.literal("Lane four"))
        }
        check(!handler.isItemValid(1, input) && handler.insertItem(1, input, false) === input)
        check(handler.insertItem(0, input, true).count == 3)
        inventory.write(registries)
        check(handler.getStackInSlot(0).isEmpty)
        check(handler.insertItem(0, input, false).count == 3 && input.count == 7)
        inventory.write(registries)
        check(handler.getSlotLimit(0) == 4)
        check(handler.getStackInSlot(1).isEmpty && handler.getSlotLimit(1) == 0)
        for (amount in listOf(Int.MIN_VALUE, -1, 0)) {
            check(handler.extractItem(0, amount, false).isEmpty)
        }
        check(handler.extractItem(1, 1, false).isEmpty)
        val simulated = handler.extractItem(0, 2, true)
        check(simulated.count == 2)
        simulated.shrink(1)
        check(handler.getStackInSlot(0).count == 4)
        check(handler.extractItem(0, Int.MAX_VALUE, false).count == 4)
        check(handler.extractItem(0, 1, false).isEmpty)
        inventory.write(registries)

        // Imported cargo can exceed its current component limit. Extract only one legal stack.
        inventory.transportedItems.add(load(.5f, false).apply { stack = input.copy() })
        check(handler.extractItem(0, Int.MAX_VALUE, true).count == 4)
        val taken = handler.extractItem(0, Int.MAX_VALUE, false)
        check(taken.count == 4 && ItemStack.isSameItemSameComponents(taken, input))
        check(handler.getStackInSlot(0).count == 3)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerLandingVelocityAndPassengers(test: GameTestHelper) {
        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        val local = BlockPos(1, 2, 2)
        test.setBlock(local, state)
        val level = test.level
        val cell = test.absolutePos(local)
        val deck = test.getBlockEntity(local) as RollerConveyorBlockEntity
        val inventory = deck.inventory!!
        val passenger = ArmorStand(level, cell.x + .5, cell.y + 3.0 / 16, cell.z + .5)
        passenger.setDeltaMovement(.05, -.1, .0)
        state.entityInside(level, cell, passenger)
        check(passenger.deltaMovement.y == .0)
        check(RollerEntry.speedFor(passenger, level.gameTime) { .35f } == .35f) {
            "A passenger was tracked as an item landing"
        }
        RollerEntry.forget(passenger)
        val item = ItemEntity(level, passenger.x, passenger.y, passenger.z, ItemStack(Items.IRON_INGOT))
        item.setDeltaMovement(.2, .1, .0)
        state.entityInside(level, cell, item)
        inventory.write(level.registryAccess())
        check(item.isAlive && inventory.transportedItems.isEmpty())
        item.setDeltaMovement(-.3, -.1, .4)
        state.entityInside(level, cell, item)
        check(!item.isAlive)
        inventory.write(level.registryAccess())
        val landed = inventory.transportedItems.single() as RollerMomentumAccess
        check(landed.`waterparked$rollerSpeed`() == -.3f) { "The rising item poisoned its later landing" }
        check((load(.5f, false) as RollerMomentumAccess).`waterparked$rollerSpeed`() == RollerMomentum.NO_LANDING)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerPackageCentering(test: GameTestHelper) {
        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        val local = BlockPos(2, 2, 2)
        test.setBlock(local, state)
        val level = test.level
        val cell = test.absolutePos(local)
        val inventory = (test.getBlockEntity(local) as RollerConveyorBlockEntity).inventory!!
        val box = PackageItem.containing(mutableListOf(ItemStack(Items.COPPER_INGOT, 3)))
        val parcel = PackageEntity(level, cell.x + .25, cell.y + 3.0 / 16, cell.z + .5)
        parcel.setBox(box)
        parcel.insertionDelay = 6
        parcel.setDeltaMovement(.32, -.1, .0)
        state.entityInside(level, cell, parcel)
        inventory.write(level.registryAccess())
        check(parcel.isAlive && inventory.transportedItems.isEmpty())
        check(parcel.insertionDelay in 1..5 && parcel.x > cell.x + .25 && parcel.deltaMovement.x < .32)
        check((load(.5f, false) as RollerMomentumAccess).`waterparked$rollerSpeed`() == RollerMomentum.NO_LANDING)
        state.entityInside(level, cell, parcel)
        inventory.write(level.registryAccess())
        check(!parcel.isAlive)
        val landed = inventory.transportedItems.single()
        check(ItemStack.matches(landed.stack, box))
        check((landed as RollerMomentumAccess).`waterparked$rollerSpeed`() == .32f) {
            "Package centering erased its original landing speed"
        }

        // A lower sweep already knows the face and gets its drive from the slope.
        val lower = ItemEntity(level, parcel.x, parcel.y, parcel.z, ItemStack(Items.GOLD_INGOT))
        lower.setDeltaMovement(.4, -.05, .0)
        RollerConveyorBlock.takeIn(level, cell, lower, RollerDeckFace.LOWER)
        inventory.write(level.registryAccess())
        val underside = inventory.transportedItems.single { inventory.faceOf(it) == RollerDeckFace.LOWER }
        check((underside as RollerMomentumAccess).`waterparked$rollerSpeed`() == RollerMomentum.NO_LANDING)
        test.succeed()
    }
}
