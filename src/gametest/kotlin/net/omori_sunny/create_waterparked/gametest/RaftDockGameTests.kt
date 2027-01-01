package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllItems
import com.simibubi.create.content.schematics.SchematicProcessor
import com.simibubi.create.foundation.utility.BlockHelper
import net.minecraft.commands.arguments.EntityAnchorArgument
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.InteractionHand.OFF_HAND
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.DyedItemColor
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.HopperBlockEntity
import net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.dock.BrassRaftDockBlock.Companion.STOCK
import net.omori_sunny.create_waterparked.content.dock.BrassRaftDockBlockEntity
import net.omori_sunny.create_waterparked.content.dock.DockStock
import net.omori_sunny.create_waterparked.content.dock.LaunchLane
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat2x2Entity
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.game.loadedNeighborSignal
import java.util.function.Consumer

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RaftDockGameTests {
    private val dock = BlockPos(3, 2, 2)
    private val block get() = ModBlocks.BRASS_RAFT_DOCK.get()
    private val facingEast get() = block.defaultBlockState().setValue(HORIZONTAL_FACING, Direction.EAST)
    private fun boat(large: Boolean = false, count: Int = 1) =
        ItemStack(if (large) ModItems.INFLATABLE_BOAT_2X2 else ModItems.INFLATABLE_BOAT_1X2, count).apply {
            set(DataComponents.DYED_COLOR, DyedItemColor(0x1eaca0, true))
            set(DataComponents.CUSTOM_NAME, Component.literal("Sea Glass"))
        }

    private class Pier(val test: GameTestHelper, private val dock: BlockPos = RaftDockGameTests.dock) {
        val world = test.level
        val pos = test.absolutePos(dock)
        val state get() = world.getBlockState(pos)
        val rack get() = world.getBlockEntity(pos) as BrassRaftDockBlockEntity
        val signal get() = state.getAnalogOutputSignal(world, pos)
        val hit = BlockHitResult(Vec3.atCenterOf(pos).add(.0, .5, .0), Direction.UP, pos, false)
        val afloat get() = world.getEntitiesOfClass(InflatableBoat1x2Entity::class.java, AABB(pos.east(3)).inflate(2.0))
            .filter { it.isAlive }

        init {
            for (x in 1..5) for (z in -2..2) {
                val p = pos.offset(x, -1, z)
                world.setBlock(p.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS)
                world.setBlock(p, (if (x == 5 || z == -2 || z == 2) Blocks.STONE else Blocks.WATER)
                    .defaultBlockState(), Block.UPDATE_CLIENTS)
            }
            world.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS)
            test.setBlock(dock, facingEast)
        }

        fun guest(mode: GameType = GameType.SURVIVAL) = test.makeMockPlayer(mode).also {
            it.setPos(Vec3.atBottomCenterOf(pos.west()))
        }

        fun port(face: Direction? = null) =
            checkNotNull(world.getCapability(Capabilities.ItemHandler.BLOCK, pos, face))

        fun load(stack: ItemStack = boat()) {
            check(port(Direction.UP).insertItem(0, stack, false).isEmpty && rack.occupied)
        }

        fun toggle(on: Boolean) = test.setBlock(dock.west(), if (on) Blocks.REDSTONE_BLOCK else Blocks.AIR)

        fun use(player: Player) = state.useWithoutItem(world, player, hit)

        fun hook(player: Player, target: InflatableBoat1x2Entity): InteractionResult {
            val item = ModItems.BRASS_BOAT_HOOK
            if (!player.mainHandItem.`is`(item)) player.setItemInHand(MAIN_HAND, ItemStack(item))
            player.lookAt(EntityAnchorArgument.Anchor.EYES, target.boundingBox.center)
            return item.use(world, player, MAIN_HAND).result
        }
    }

    @JvmStatic
    @GameTest(template = "roller_span")
    fun hookInspectsWithoutLaunching(test: GameTestHelper) = with(Pier(test)) {
        val player = guest()
        val hook = ItemStack(ModItems.BRASS_BOAT_HOOK)
        fun inspect() = LaunchLane.inspect(world, pos, Direction.EAST, player)
        check(inspect() is LaunchLane.Clear)
        player.setItemInHand(OFF_HAND, hook)
        check(state.useItemOn(hook, world, player, OFF_HAND, hit).consumesAction())
        check(!rack.occupied && signal == 0 && afloat.isEmpty())
        load(boat())
        val source = pos.east(4).south().below()
        val ceiling = pos.east(2).north().above()
        for ((cell, problem) in listOf(source to LaunchLane.Issue.WATER, ceiling to LaunchLane.Issue.OBSTACLE)) {
            val previous = world.getBlockState(cell)
            world.setBlock(cell, Blocks.GLASS.defaultBlockState(), Block.UPDATE_CLIENTS)
            check(inspect() == LaunchLane.Blocked(problem, cell))
            check(state.useItemOn(hook, world, player, OFF_HAND, hit).consumesAction())
            check(rack.deploy(player) == LaunchLane.Blocked(problem, cell))
            check(signal == 15 && ItemStack.matches(boat(), port().getStackInSlot(0)) && afloat.isEmpty())
            world.setBlock(cell, previous, Block.UPDATE_CLIENTS)
        }
        player.setItemInHand(OFF_HAND, ItemStack.EMPTY)
        player.setItemInHand(MAIN_HAND, hook)
        check(state.useItemOn(hook, world, player, MAIN_HAND, hit).consumesAction())
        check(signal == 15 && afloat.isEmpty() && player.mainHandItem === hook)
        player.abilities.mayBuild = false
        check(!state.useItemOn(hook, world, player, MAIN_HAND, hit).consumesAction())
        check(rack.launch() && inspect() == LaunchLane.Blocked(LaunchLane.Issue.BUSY))
        check(afloat.size == 1 && signal == 0)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "roller_span")
    fun storeCollectLaunch(test: GameTestHelper) = with(Pier(test)) {
        val player = guest()
        val stack = boat(true, 2)
        player.setItemInHand(MAIN_HAND, stack)
        player.setPos(Vec3.atCenterOf(pos.east(11)))
        check(!state.useItemOn(stack, world, player, MAIN_HAND, hit).consumesAction())
        check(!rack.occupied && stack.count == 2 && signal == 0)
        player.setPos(Vec3.atBottomCenterOf(pos.west()))
        repeat(2) { check(state.useItemOn(stack, world, player, MAIN_HAND, hit).consumesAction()) }
        check(stack.count == 1 && signal == 15 && state.getValue(STOCK) == DockStock.CREW)
        player.setItemInHand(MAIN_HAND, ItemStack.EMPTY)
        player.isShiftKeyDown = true
        check(use(player).consumesAction())
        check(signal == 0 && state.getValue(STOCK) == DockStock.EMPTY && afloat.isEmpty())
        check(ItemStack.matches(player.mainHandItem, boat(true)))
        player.isShiftKeyDown = false
        check(state.useItemOn(player.mainHandItem, world, player, MAIN_HAND, hit).consumesAction())
        check(player.mainHandItem.isEmpty && use(player).consumesAction())
        val hull = afloat.single()
        check(hull is InflatableBoat2x2Entity && ItemStack.matches(hull.createItemStack(), boat(true)))
        check(hull.blockPosition() == pos.east(3).below() && !rack.occupied && signal == 0)
        check(use(player).consumesAction() && afloat.size == 1)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "roller_span")
    fun dockRejectsObstructions(test: GameTestHelper) = with(Pier(test)) {
        load()
        for (cell in listOf(pos.east().north().below(), pos.east(4).south().above(), pos.east(2))) {
            val previous = world.getBlockState(cell)
            world.setBlock(cell, Blocks.GLASS.defaultBlockState(), Block.UPDATE_CLIENTS)
            check(!rack.launch() && signal == 15 && ItemStack.matches(boat(), port().getStackInSlot(0)))
            world.setBlock(cell, previous, Block.UPDATE_CLIENTS)
        }
        check(rack.launch() && signal == 0)
        load(boat(true))
        check(!rack.launch() && signal == 15 && afloat.size == 1)
        afloat.single().discard()
        check(rack.launch() && afloat.single() is InflatableBoat2x2Entity)
        check(!rack.launch())
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "roller_span")
    fun pulseOnceAfterLoading(test: GameTestHelper) = with(Pier(test)) {
        test.runAfterDelay(3) {
            load()
            toggle(true)
            check(state.getValue(POWERED) && signal == 0 && afloat.size == 1)
            afloat.single().discard()
            load(boat(true))
            test.setBlock(dock.north(), Blocks.STONE)
            check(state.getValue(POWERED) && rack.occupied && afloat.isEmpty())
            toggle(false)
            test.setBlock(dock.east(2), Blocks.GLASS)
            toggle(true)
            check(state.getValue(POWERED) && signal == 15 && afloat.isEmpty())
            test.setBlock(dock.east(2), Blocks.AIR)
            check(signal == 15 && afloat.isEmpty())
            toggle(false)
            toggle(true)
            check(signal == 0 && afloat.single() is InflatableBoat2x2Entity)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "dock_compass")
    fun hookInspectsTheSameFootprintOnEveryBank(test: GameTestHelper) {
        val world = test.level
        val berth = test.absolutePos(BlockPos(9, 3, 9))
        fun put(cell: BlockPos, tile: Block) {
            world.setBlock(cell, tile.defaultBlockState(), Block.UPDATE_CLIENTS)
        }
        for (x in -5..5) for (z in -5..5) {
            put(berth.offset(x, -2, z), Blocks.STONE)
            put(berth.offset(x, -1, z), Blocks.WATER)
        }
        put(berth.below(), Blocks.STONE)
        test.setBlock(BlockPos(9, 3, 9), facingEast)
        for (face in Direction.Plane.HORIZONTAL) {
            val side = face.clockWise
            fun inspect() = LaunchLane.inspect(world, berth, face, null)
            val centre = berth.relative(face, 3).below()
            val launch = Vec3.atBottomCenterOf(centre).add(.0, world.getFluidState(centre).ownHeight - .02, .0)
            // An obstacle one cell off the lane should not exclude the next berth.
            val outside = berth.relative(face, 2).relative(side, 2)
            put(outside, Blocks.GLASS)
            check((inspect() as LaunchLane.Clear).spawn.distanceToSqr(launch) < 1e-12)
            put(outside, Blocks.AIR)
            for (step in 1..4) for (lateral in -1..1) for (height in -1..1) {
                val cell = berth.relative(face, step).relative(side, lateral).above(height)
                put(cell, Blocks.GLASS)
                val issue = if (height < 0) LaunchLane.Issue.WATER else LaunchLane.Issue.OBSTACLE
                check(inspect() == LaunchLane.Blocked(issue, cell)) { "Missed $cell facing $face" }
                put(cell, if (height < 0) Blocks.WATER else Blocks.AIR)
            }
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "roller_span")
    fun dockAcrossAChunkBoundaryInspectsTheFarBank(test: GameTestHelper) {
        val x = ((14 - test.absolutePos(BlockPos.ZERO).x - 1) and 15) + 1
        val berth = BlockPos(x, 2, 2)
        with(Pier(test, berth)) {
            check((pos.x and 15) == 14)
            load()
            val far = berth.east(4).south().above()
            test.setBlock(far, Blocks.GLASS)
            check(rack.deploy(guest()) == LaunchLane.Blocked(LaunchLane.Issue.OBSTACLE, test.absolutePos(far)))
            check(signal == 15 && afloat.isEmpty())
            test.setBlock(far, Blocks.AIR)
            check(rack.launch() && afloat.single().blockPosition() == pos.east(3).below())
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "roller_span")
    fun suspendCachedPortsAndResamplePowerAfterReload(test: GameTestHelper) = with(Pier(test)) {
        test.runAfterDelay(3) {
            val cached = port()
            val berth = rack
            val spare = boat()
            load(boat(true))
            berth.onChunkUnloaded()
            check(cached.getStackInSlot(0).isEmpty)
            check(cached.extractItem(0, 1, true).isEmpty && cached.extractItem(0, 1, false).isEmpty)
            check(!berth.collect(guest()) && !berth.launch())
            berth.onLoad()
            toggle(true) // neighbouring high signal restored before the first scheduled tick
            check(afloat.isEmpty() && ItemStack.matches(cached.getStackInSlot(0), boat(true)))
            test.runAfterDelay(3) {
                check(state.getValue(POWERED) && signal == 15 && afloat.isEmpty())
                toggle(false)
                toggle(true)
                check(signal == 0 && afloat.single() is InflatableBoat2x2Entity)
                berth.onChunkUnloaded()
                check(cached.insertItem(0, spare, false) === spare && !berth.occupied)
                berth.onLoad()
                test.succeed()
            }
        }
    }

    @JvmStatic
    @GameTest(template = "roller_span")
    fun launchVetoReturnsExactlyOnePackedRaft(test: GameTestHelper) = with(Pier(test)) {
        val cached = port()
        val spare = boat()
        val launch = AABB(pos.east(3)).inflate(2.0)
        var attempts = 0
        val veto = Consumer<EntityJoinLevelEvent> { event ->
            if (event.level !== world || event.entity !is InflatableBoat1x2Entity ||
                !launch.contains(event.entity.position())) return@Consumer
            attempts++
            check(cached.extractItem(0, 1, false).isEmpty)
            check(cached.insertItem(0, spare, false) === spare && !rack.launch())
            if (attempts == 2) test.setBlock(dock, Blocks.AIR)
            event.isCanceled = true
        }
        load(boat(true))
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent::class.java, veto)
        try {
            check(!rack.launch() && attempts == 1 && afloat.isEmpty())
            check(ItemStack.matches(cached.getStackInSlot(0), boat(true)) && signal == 15)
            check(!rack.launch() && attempts == 2 && afloat.isEmpty())
        } finally {
            NeoForge.EVENT_BUS.unregister(veto)
        }
        check(cached.getStackInSlot(0).isEmpty && cached.insertItem(0, spare, false) === spare)
        val drops = world.getEntitiesOfClass(ItemEntity::class.java, AABB(pos).inflate(1.0))
        check(ItemStack.matches(drops.single().item, boat(true)) && spare.count == 1)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "roller_span")
    fun dockSidedPortsAndBreak(test: GameTestHelper) = with(Pier(test)) {
        val input = port(Direction.WEST)
        val output = port(Direction.DOWN)
        val stack = boat(count = 2)
        check(!input.isItemValid(1, stack) && !input.isItemValid(0, ItemStack(Items.OAK_BOAT)))
        check(!output.isItemValid(0, stack) && output.insertItem(0, stack, false) === stack)
        check(input.insertItem(0, stack, true).count == 1 && !rack.occupied)
        check(input.insertItem(0, stack, false).count == 1 && stack.count == 2)
        check(input.insertItem(0, stack, false) === stack && input.extractItem(0, 1, false).isEmpty)
        check(output.extractItem(0, 0, false).isEmpty && output.extractItem(0, -1, false).isEmpty)
        output.getStackInSlot(0).shrink(1)
        check(ItemStack.matches(output.extractItem(0, 10, true), boat()) && signal == 15)
        check(ItemStack.matches(output.extractItem(0, 10, false), boat()) && signal == 0)
        load()
        test.setBlock(dock, Blocks.AIR)
        check(input.insertItem(0, stack, false) === stack && output.extractItem(0, 1, false).isEmpty)
        val drops = world.getEntitiesOfClass(ItemEntity::class.java, AABB(pos).inflate(1.0))
        check(afloat.isEmpty() && ItemStack.matches(drops.single().item, boat()))
        check(drops.single().persistentData.getBoolean("WaterparkedPacked"))
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "roller_span")
    fun copyEmptyAndRestoreOccupied(test: GameTestHelper) = with(Pier(test)) {
        load(boat(true))
        val access = world.registryAccess()
        val saved = rack.saveWithFullMetadata(access)
        check(saved.contains("ParkedRaft")) { "No inventory tag" }
        val picked = ItemStack(block)
        rack.saveToItem(picked, access)
        check(picked.get(DataComponents.BLOCK_ENTITY_DATA)?.copyTag()?.contains("ParkedRaft") != true) { "Pick-block copied the boat" }
        check(BlockHelper.prepareBlockEntityData(world, state, rack)?.contains("ParkedRaft") != true) { "Prepared schematic copied the boat" }
        val info = StructureTemplate.StructureBlockInfo(pos, state, saved.copy())
        val result = SchematicProcessor.INSTANCE.process(world, BlockPos.ZERO, BlockPos.ZERO, info, info,
            StructurePlaceSettings(), StructureTemplate())
        check(result != null && result.nbt()?.contains("ParkedRaft") != true) { "Printed schematic copied the boat" }
        val clean = block.filterStates(null, state.setValue(POWERED, true))
        check(clean == facingEast && block.filterStates(rack, clean) == state) { "Dock schematic state changed stock" }
        rack.loadWithComponents(result.nbt()?.copy() ?: CompoundTag(), access)
        check(ItemStack.matches(port().getStackInSlot(0), boat(true))) { "Printing on an occupied dock replaced its boat" }
        val replacement = BrassRaftDockBlockEntity(pos, clean)
        result.nbt()?.let { replacement.loadWithComponents(it, access) }
        check(!replacement.occupied) { "Copy gained a boat" }
        replacement.loadWithComponents(saved, access)
        check(replacement.occupied) { "Saved boat missing on reload" }
        check(replacement.saveWithFullMetadata(access).getCompound("ParkedRaft") == saved.getCompound("ParkedRaft")) { "Boat data changed on reload" }
        // Replace the original world block, restore its saved inventory under a high signal,
        // then verify the first tick only repairs the indicator.
        check(!port().extractItem(0, 1, false).isEmpty) { "Could not extract before reload" }
        test.setBlock(dock, Blocks.AIR)
        toggle(true)
        test.setBlock(dock, clean)
        rack.loadWithComponents(saved, access)
        test.runAfterDelay(4) {
            check(afloat.isEmpty()) { "Reload launched a raft" }
            check(state.getValue(STOCK) == DockStock.CREW && signal == 15) { "Missing stock after reload $state" }
            check(world.loadedNeighborSignal(pos) == true) { "No test power from ${world.getBlockState(pos.west())}" }
            check(state.getValue(POWERED)) { "Restored indicator $state, entity ${rack.blockState}" }
            check(ItemStack.matches(port().getStackInSlot(0), boat(true))) { "Missing or altered boat in live rack after reload" }
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "roller_span")
    fun hoppersAndWrench(test: GameTestHelper) = with(Pier(test)) {
        test.setBlock(dock.above(), Blocks.HOPPER)
        val top = test.getBlockEntity<HopperBlockEntity>(dock.above())
        top.setItem(0, boat())
        test.runAfterDelay(16) {
            check(top.isEmpty && signal == 15)
            val player = guest()
            player.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack())
            val context = UseOnContext(player, MAIN_HAND, hit)
            check(block.onWrenched(state, context).consumesAction())
            check(state.getValue(HORIZONTAL_FACING) == Direction.SOUTH && signal == 15)
            check(block.onSneakWrenched(state, context).consumesAction() && state.`is`(block))
            test.setBlock(dock.below(), Blocks.HOPPER)
            test.runAfterDelay(16) {
                val bottom = test.getBlockEntity<HopperBlockEntity>(dock.below())
                check(ItemStack.matches(bottom.getItem(0), boat()) && signal == 0)
                test.succeed()
            }
        }
    }

    @JvmStatic
    @GameTest(template = "roller_span")
    fun hookHonoursWallsAndPassengers(test: GameTestHelper) = with(Pier(test)) {
        load(boat(true))
        check(rack.launch())
        val hull = afloat.single()
        val player = guest()
        player.setPos(Vec3.atBottomCenterOf(pos.east(15)))
        check(!hook(player, hull).consumesAction() && hull.isAlive)
        player.setPos(Vec3.atBottomCenterOf(pos.east(10)))
        val obstacle = dock.east(6)
        test.setBlock(obstacle, Blocks.GLASS)
        test.setBlock(obstacle.above(), Blocks.GLASS)
        check(!hook(player, hull).consumesAction() && hull.isAlive)
        test.setBlock(obstacle, Blocks.AIR)
        test.setBlock(obstacle.above(), Blocks.AIR)
        val passenger = guest()
        check(passenger.startRiding(hull))
        check(!hook(player, hull).consumesAction() && passenger.vehicle === hull && hull.isAlive)
        passenger.stopRiding()
        check(hook(player, hull).consumesAction() && !hull.isAlive)
        check(player.inventory.items.count { ItemStack.matches(it, boat(true)) } == 1)
        check(player.cooldowns.isOnCooldown(ModItems.BRASS_BOAT_HOOK))
        val other = guest()
        other.setPos(player.position())
        check(!hook(other, hull).consumesAction())
        check(other.inventory.items.none { ItemStack.matches(it, boat(true)) })
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "roller_span")
    fun hookPreservesHullWithNoSpace(test: GameTestHelper) = with(Pier(test)) {
        load()
        check(rack.launch())
        val hull = afloat.single()
        val player = guest()
        player.setPos(Vec3.atBottomCenterOf(pos.east(5)))
        for (slot in player.inventory.items.indices) player.inventory.items[slot] = ItemStack(Items.STONE, 64)
        player.setItemInHand(MAIN_HAND, ItemStack(ModItems.BRASS_BOAT_HOOK))
        player.lookAt(EntityAnchorArgument.Anchor.EYES, hull.boundingBox.center)
        check(hull.interact(player, MAIN_HAND) == InteractionResult.FAIL && hull.isAlive && !player.isPassenger)
        player.inventory.items[8] = boat()
        check(hull.interact(player, MAIN_HAND).consumesAction() && !hull.isAlive)
        check(ItemStack.matches(player.inventory.items[8], boat(count = 2)))
        test.succeed()
    }
}
