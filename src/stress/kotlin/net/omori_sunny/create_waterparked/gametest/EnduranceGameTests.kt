package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestAssertException
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.*
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.park.StopwatchTime
import net.omori_sunny.create_waterparked.content.pool.BrassLifeguardChairBlock
import net.omori_sunny.create_waterparked.content.pool.BrassRescueReelBlock
import net.omori_sunny.create_waterparked.content.pool.BrassScoreboardBlockEntity
import net.omori_sunny.create_waterparked.content.pool.ReelPhase
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.roller.*
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.flow.solver.FlowSource
import net.omori_sunny.create_waterparked.game.flow.solver.FrozenEdge
import net.omori_sunny.create_waterparked.game.flow.solver.SweptFlowSolver
import net.omori_sunny.create_waterparked.game.water.micro.MicroWaterWorld
import net.omori_sunny.create_waterparked.network.flow.FlowPages
import net.omori_sunny.create_waterparked.network.flow.FlowWire
import net.omori_sunny.create_waterparked.network.flow.ReplicatedEdge
import java.lang.management.ManagementFactory

/**
 * Opt-in, isolated server workload. Keep just one sequence per fixture even over
 * millions of ticks. GameTestHelper.onEachTick would enqueue all ticks at once.
 */
@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object EnduranceGameTests {
    private const val LIMIT = 2_000_000
    private const val BATCH = "waterpark_endurance"
    private val ticks = Integer.getInteger("waterparked.stressTicks", 2400).also { require(it in 120..LIMIT) }

    private fun repeatTest(test: GameTestHelper, name: String, action: (Int) -> Unit) {
        val started = System.nanoTime()
        var samples = 0
        test.startSequence().thenExecuteFor(ticks) {
            try {
                action(samples)
                samples++
            } catch (failure: Exception) {
                throw GameTestAssertException("$name failed at step $samples: $failure").also { it.initCause(failure) }
            }
            if (samples == ticks || samples % 12000 == 0) {
                val heap = ManagementFactory.getMemoryMXBean().heapMemoryUsage
                val gc = ManagementFactory.getGarbageCollectorMXBeans().sumOf { it.collectionTime }
                println("ENDURANCE $name ticks=$samples elapsed_ms=${(System.nanoTime() - started) / 1_000_000}" +
                    " heap_MiB=${heap.used shr 20} gc_ms=$gc")
            }
        }.thenExecute {
            test.assertTrue(samples == ticks, "$name ran $samples of $ticks steps")
        }.thenSucceed()
    }

    @JvmStatic
    @GameTest(template = "roller_span", batch = BATCH, timeoutTicks = LIMIT + 40)
    fun dispatchRafts(test: GameTestHelper) {
        val run = LaunchRun(test)
        repeatTest(test, "dispatch", run::step)
    }

    @JvmStatic
    @GameTest(template = "pool_test", batch = BATCH, timeoutTicks = LIMIT + 40)
    fun fountainChurn(test: GameTestHelper) {
        val bases = listOf(BlockPos(1, 1, 1), BlockPos(1, 1, 3), BlockPos(3, 1, 1), BlockPos(3, 1, 3))
        val hosts = arrayOfNulls<MicroWaterparkBlockEntity>(bases.size)
        val old = arrayOfNulls<MicroCell>(bases.size)
        val volumes = LongArray(bases.size)
        val initialDifference = MicroWaterWorld.stats(test.level).difference
        repeatTest(test, "fountains") { tick ->
            for ((i, pos) in bases.withIndex()) when (tick % 40) {
                0 -> {
                    test.setBlock(pos, MicroRegistry.block.get())
                    val host = test.getBlockEntity(pos) as MicroWaterparkBlockEntity
                    check(host.grid.put(4, MicroPartDef.CREATIVE_PUMP.word(MicroFace.U)))
                    check(host.grid.put(13, MicroPartDef.FOUNTAIN_NOZZLE.word(MicroFace.U)))
                    host.grid[4]!!.selected = PlainWater
                    host.structureChanged()
                    hosts[i] = host
                }
                8, 16, 24 -> {
                    val host = checkNotNull(hosts[i])
                    val pump = checkNotNull(host.grid[4])
                    val nozzle = checkNotNull(host.grid[13])
                    check(nozzle.flow == 10 && nozzle.pathFluid == PlainWater && nozzle.path.size >= 2)
                    check(nozzle.water + nozzle.spilled == pump.throughput)
                    val height = nozzle.path.last().y - nozzle.path.first().y
                    val closed = tick % 40 == 16
                    check(if (closed) height < 2.0 else height == 4.0) { "Unexpected jet height $height" }
                    if (tick % 40 != 24) test.setBlock(pos.above(), if (closed) Blocks.AIR else Blocks.STONE)
                }
                30 -> {
                    old[i] = hosts[i]!!.grid[13]!!
                    volumes[i] = old[i]!!.throughput
                    test.setBlock(pos, Blocks.AIR)
                }
                37 -> {
                    check(hosts[i]!!.isRemoved && old[i]!!.throughput == volumes[i])
                    check(MicroWaterWorld.loaded(test.level, test.absolutePos(pos)) == null)
                }
            }
            if (tick % 40 == 31) {
                test.level.getEntitiesOfClass(ItemEntity::class.java, test.bounds).forEach { it.discard() }
                check(MicroWaterWorld.stats(test.level).difference == initialDifference)
            }
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test", batch = BATCH, timeoutTicks = LIMIT + 40)
    fun repeatedLaps(test: GameTestHelper) {
        fun state(path: String) = BuiltInRegistries.BLOCK.getOptional(
            ResourceLocation.fromNamespaceAndPath("create_waterparked",path)).orElseThrow().defaultBlockState()
        val start = BlockPos(0, 1, 2)
        val finish = BlockPos(2, 2, 2)
        val feet = Vec3.atBottomCenterOf(test.absolutePos(start.above()))
        val hit = BlockHitResult(feet, Direction.UP, test.absolutePos(start), false)
        val pad = test.absolutePos(finish)
        val level = test.level
        test.setBlock(start, state("brass_starting_block").setValue(HORIZONTAL_FACING, Direction.EAST))
        test.setBlock(finish.east(), Blocks.STONE)
        test.setBlock(finish.east(2), state("brass_signal_lamp"))
        test.setBlock(finish, state("brass_finish_pad").setValue(HORIZONTAL_FACING, Direction.WEST))
        val player = test.makeMockPlayer(GameType.SURVIVAL)
        val watch = ItemStack(ModItems.BRASS_STOPWATCH)
        player.setItemInHand(InteractionHand.OFF_HAND, watch)
        val component = ModDataComponents.STOPWATCH_TIME
        var began = 0L
        var best = Long.MAX_VALUE
        repeatTest(test, "laps") { tick ->
            val phase = tick % 40
            when (phase) {
                0 -> {
                    player.cooldowns.removeCooldown(ModItems.BRASS_STOPWATCH)
                    player.setPos(feet)
                    player.setOnGround(true)
                    began = level.gameTime
                    test.getBlockState(start).useWithoutItem(level, player, hit)
                    check(watch.get(component)?.startedAt == began)
                }
                12 + (tick / 40) % 12 -> {
                    player.cooldowns.removeCooldown(ModItems.BRASS_STOPWATCH)
                    player.setPos(Vec3.atBottomCenterOf(pad).add(.33, .0, .0))
                    test.getBlockState(finish).entityInside(level, pad, player)
                    val lap = level.gameTime - began
                    best = minOf(best, lap)
                    check(lap == phase.toLong() && watch.get(component) == StopwatchTime(last = lap, best = best))
                    test.assertBlockProperty(finish.east(2), LIT, true)
                }
                38 -> {
                    test.assertBlockProperty(start, TRIGGERED, false)
                    test.assertBlockProperty(finish, TRIGGERED, false)
                    test.assertBlockProperty(finish.east(2), LIT, false)
                }
            }
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test", batch = BATCH, timeoutTicks = LIMIT + 40)
    fun stationChurn(test: GameTestHelper) {
        fun state(path: String) = BuiltInRegistries.BLOCK.getOptional(
            ResourceLocation.fromNamespaceAndPath("create_waterparked", path)).orElseThrow().defaultBlockState()
        val board = BlockPos(1, 2, 1)
        val chair = BlockPos(3, 2, 1)
        val reel = BlockPos(3, 2, 3)
        val supply = reel.west()
        val level = test.level
        val abs = test.absolutePos(board)
        for (pos in listOf(board, chair, reel)) test.setBlock(pos.below(), Blocks.STONE)
        val blank = state("brass_scoreboard")
        val occupied = state("brass_lifeguard_chair").setValue(BrassLifeguardChairBlock.ON_DUTY, true)
        val ready = state("brass_rescue_reel")
        val phase = BrassRescueReelBlock.PHASE
        var previous: BrassScoreboardBlockEntity? = null
        repeatTest(test, "station") { tick ->
            when (tick % 60) {
                0 -> {
                    test.setBlock(board, blank)
                    val be = level.getBlockEntity(abs) as BrassScoreboardBlockEntity
                    check(be !== previous && be.card == null)
                    previous = be
                    test.setBlock(chair, occupied)
                    test.setBlock(reel, ready)
                    test.setBlock(supply, Blocks.REDSTONE_BLOCK)
                    test.assertBlockProperty(reel, phase, ReelPhase.READY)
                    // Simulate a copied or reloaded station without its unsaved ring.
                    test.setBlock(reel, ready.setValue(phase, ReelPhase.OUT))
                }
                3 -> {
                    val be = checkNotNull(previous)
                    for (i in 1..4) {
                        val id = java.util.UUID(tick.toLong(), i.toLong())
                        check(be.record(25, id, "Lane share $i", 90L - i))
                        check(!be.record(25, id, "Lane share $i", 90L))
                    }
                    val card = checkNotNull(be.card)
                    check(card.rows.map { it.ticks } == listOf(86L, 87L, 88L))
                    check(test.getBlockState(board).getAnalogOutputSignal(level, abs) == 15)
                }
                8 -> {
                    test.assertBlockProperty(chair, BrassLifeguardChairBlock.ON_DUTY, false)
                    test.setBlock(supply, Blocks.AIR)
                }
                16 -> test.setBlock(supply, Blocks.REDSTONE_BLOCK)
                35 -> test.assertBlockProperty(reel, phase, ReelPhase.READY)
                47 -> {
                    test.assertBlockProperty(reel, phase, ReelPhase.READY)
                    test.setBlock(supply, Blocks.AIR)
                }
                50 -> {
                    test.setBlock(chair, Blocks.AIR)
                    test.setBlock(board, Blocks.AIR)
                    test.setBlock(reel, Blocks.AIR)
                    check(previous?.isRemoved == true && level.getBlockEntity(abs) == null)
                }
            }
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test", batch = BATCH, timeoutTicks = LIMIT + 40)
    fun rollerKeyframes(test: GameTestHelper) {
        val head = BlockPos(0, 1, 2)
        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        repeat(5) { test.setBlock(head.east(it), state) }
        val deck = test.getBlockEntity(head) as RollerConveyorBlockEntity
        val access = test.level.registryAccess()
        val replica = RollerDeckInventory(deck)
        val frames = List(11) { count ->
            val inventory = RollerDeckInventory(deck)
            repeat(count) { i ->
                val item = TransportedItemStack(ItemStack(Items.IRON_INGOT, 1 + i))
                val lane = i % 2
                (item as RollerMomentumAccess).`waterparked$setDeckLane`(lane)
                item.beltPosition = 4.5f - i / 2
                item.prevBeltPosition = item.beltPosition
                inventory.transportedItems.add(item)
            }
            inventory.write(access)
        }
        repeatTest(test, "cargo") { tick ->
            val count = tick % frames.size
            val snapshot = frames[count]
            replica.read(snapshot, access)
            check(replica.trackedLoadCount == count && replica.transportedItems.size == count)
            check(replica.transportedItems.sumOf { it.stack.count } == count * (count + 1) / 2)
            check(replica.transportedItems.count { replica.faceOf(it) == RollerDeckFace.LOWER } == count / 2)
            if (tick % 13 == 0) {
                val ids = replica.write(access).getIntArray("LoadIds")
                check(ids.contentEquals(snapshot.getIntArray("LoadIds")) && ids.distinct().size == count)
            }
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test", batch = BATCH, timeoutTicks = LIMIT + 40)
    fun fluidKeyframes(test: GameTestHelper) {
        val level = test.level
        val access = level.registryAccess()
        val space = FlowSpaceKey.Main(7L, level.dimension().location())
        val water = SlideFluidSpec(FluidStack(Fluids.WATER, 1), FluidCategory.WATER)
        val x = Vec3(1.0, .0, .0)
        val y = Vec3(.0, 1.0, .0)
        val z = Vec3(.0, .0, 1.0)
        val edges = List(8) { i ->
            val a = i.toLong() * 2 + 1
            val origin = x.scale(i * 3.0)
            val first = Frame(0f, origin, z, x, y, 1f)
            FrozenEdge(SlideEdgeKey(space, a, a + 1),
                listOf(first, first.copy(t = 1f, center = origin.add(z.scale(8.0)))),
                WaterslideSectorConfig.defaultConfig(), y.scale(-32.0), true, true)
        }
        val byKey = edges.associateBy { it.key }
        val solver = SweptFlowSolver(edges, 512.0, .0, .5, 30.0)
        val sources = edges.mapIndexed { i, edge ->
            FlowSource(edge.key.primaryStart, water, .125, i.toLong() + 1, 8.0)
        }
        // Periodically cross several packet boundaries in a single edge, then
        // immediately return to the ordinary short mixed snapshots.
        val dense = WetSpan(.0, 8.0, 1, water, 6.0, sections = List(2401) { i ->
            SurfaceCrossSection(i / 300.0, -Math.PI / 2, .9, .85, .02, 6.0, .0, .25)
        })
        val denseFrame = ReplicatedEdge(SlideSurfaceField(edges.first().key, 8.0, 1, listOf(dense)), edges.first())
        repeatTest(test, "wire") { tick ->
            if (tick % 10 != 0) return@repeatTest
            val active = tick / 10 % (sources.size + 1)
            val fields = solver.solve(sources.take(active), tick.toLong() + 1, 1, 1)
            check(fields.count { it.wetSpans.isNotEmpty() } == active)
            val large = tick % 600 == 0
            val encoded = if (large) listOf(denseFrame) else fields.map { ReplicatedEdge(it, byKey.getValue(it.edge)) }
            val pages = FlowWire.encodePages(access, encoded)
            if (large) check(pages.size >= 5)
            val assembly = FlowPages.Assembly(pages.size)
            for (index in pages.indices.reversed()) {
                check(assembly.offer(index, pages[index]) == (index == 0))
                check(!assembly.offer(index, pages[index], remaining = 0))
            }
            val decoded = FlowWire.decodePages(access, space, assembly)
            val result = FlowWire.encodePages(access, decoded)
            check(result.size == pages.size && result.indices.all { result[it].contentEquals(pages[it]) })
        }
    }
}
