package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LiquidBlock
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.parkwork.WorkKind
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.flow.solver.FrozenEdge
import net.omori_sunny.create_waterparked.game.flow.solver.JetSweep
import net.omori_sunny.create_waterparked.game.physics.MainSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation as Water
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation.Supply
import net.omori_sunny.create_waterparked.game.water.SlideRunoff
import net.omori_sunny.create_waterparked.game.water.SlideWaterManager
import net.omori_sunny.create_waterparked.game.water.WaterRay
import net.omori_sunny.create_waterparked.game.water.micro.StackKey
import net.omori_sunny.create_waterparked.gametest.FixtureGameTests.place
import java.util.UUID

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object SlideRunoffGameTests {
    private val forward = Vec3(0.0, 0.0, 1.0)
    private val left = Vec3(1.0, 0.0, 0.0)
    private val up = Vec3(0.0, 1.0, 0.0)
    private fun marked(amount: Int) = FluidStack(Fluids.WATER, amount).apply {
        set(DataComponents.CUSTOM_NAME, Component.literal("Tagged water"))
    }

    private fun GameTestHelper.host(at: BlockPos, parts: Map<Int, Int>): MicroWaterparkBlockEntity {
        if (level.getBlockEntity(absolutePos(at)) !is MicroWaterparkBlockEntity)
            setBlock(at, MicroRegistry.block.get())
        val be = level.getBlockEntity(absolutePos(at)) as MicroWaterparkBlockEntity
        check(be.install(parts)) { "Could not install micro cells ${parts.keys} at $at" }
        return be
    }

    /** A real outgoing port, anchor tank, wet slide and micro grid. Account for
     * every mB from startup through the last partial payment. */
    @JvmStatic
    @GameTest(template = "current_basin", batch = "micro_slide_return", timeoutTicks = 650)
    fun microPortFeedsSlideAndCatchesReturn(test: GameTestHelper) =
        with(SlideLifecycleGameTests.Fixture(test, BlockPos(2, 3, 9), BlockPos(6, 2, 9))) {
            build()
            val tank = anchor(a)
            val port = MicroFace.E.centerIndex
            val feeder = test.host(left.west(), mapOf(port to
                (MicroPartDef.FLUID_PORT.word(MicroFace.E) or MicroPartDef.MODE))).grid[port]!!
            val drains = (7..14).flatMap { x ->
                val host = test.host(BlockPos(x, 1, 9), (3..5).associateWith { MicroPartDef.RETURN_DRAIN.word(MicroFace.N) })
                (3..5).map { host.grid[it]!! }
            }
            val initial = 371
            feeder.water = initial
            fun caught() = drains.sumOf { it.water }
            fun stored() = tank.waterAmount() + feeder.water
            fun observe() {
                val received = caught()
                val total = stored() + received
                check(total == initial) {
                    val jet = Water.field(key)?.exits?.singleOrNull()
                    "Expected $initial mB at tick ${level.gameTime}, got $total: tank=${tank.waterAmount()}, " +
                        "port=${feeder.water}, drains=$received, supply=${Water.supply(space, a, level.gameTime)}, " +
                        "impact=${jet?.impact} at ${jet?.flight?.lastOrNull()}"
                }
                if (stored() > 0) {
                    test.runAfterDelay(1, ::observe)
                    return
                }
                val jet = Water.field(key)?.exits?.singleOrNull()
                check(received == initial && drains.count { it.water > 0 } == 1) {
                    "Expected one micro catch, got $received mB at ${jet?.flight?.lastOrNull()}"
                }
                check(drains.sumOf { it.splashedIn } == received.toLong()) { "Meter disagrees with $received mB" }
                fun awaitDry() {
                    check(caught() == received) { "Empty tank is still feeding the slide" }
                    if (Water.field(key)?.wetSpans?.isEmpty() != true) {
                        test.runAfterDelay(1, ::awaitDry)
                        return
                    }
                    // Wait for the async solver instead of assuming one specific
                    // tick has wet spans. Tagged water must never become plain.
                    val sample = 250
                    check(tank.fluidView(false).fill(marked(sample), FluidAction.EXECUTE) == sample) {
                        "Anchor refused the tagged sample"
                    }
                    var wet = false
                    fun observeTagged() {
                        check(caught() == received) { "Tagged water reached a micro drain" }
                        if (tank.hasWater()) {
                            if (tank.waterAmount() < sample && Water.field(key)?.wetSpans?.isNotEmpty() == true) wet = true
                            test.runAfterDelay(1, ::observeTagged)
                        } else {
                            check(wet) { "Slide never became wet while draining the tagged sample" }
                            val index = drains.indexOfFirst { it.water > 0 }
                            closeReturn(test, 21 + index, drains, drains[index], feeder, this@with)
                        }
                    }
                    test.runAfterDelay(1, ::observeTagged)
                }
                test.runAfterDelay(8, ::awaitDry)
            }
            test.runAfterDelay(3, ::observe)
        }

    /** Route the caught water north under the deck, then west and up
     * to the original port. No refill, creative pump or source blocks. */
    private fun closeReturn(test: GameTestHelper, drainX: Int, drains: List<MicroCell>, drain: MicroCell,
                            port: MicroCell, slide: SlideLifecycleGameTests.Fixture) {
        val tank = slide.anchor(slide.a)
        val rows = mutableMapOf<BlockPos, MutableMap<Int, Int>>()
        fun pipe(x: Int, y: Int, z: Int, pump: Boolean = false) {
            val pos = MicroCoord.of(x, y, z)
            val part = if (pump) MicroPartDef.BRASS_PUMP else MicroPartDef.COPPER_PIPE
            rows.getOrPut(BlockPos.of(pos.host)) { mutableMapOf() }[pos.index] = part.word(MicroFace.W)
        }
        pipe(drainX, 3, 27)
        for (x in drainX downTo 4) pipe(x, 3, 26, pump = x == 15)
        for (y in 4..10) pipe(4, y, 26)
        for (z in 27..28) pipe(4, 10, z)
        val line = rows.flatMap { (pos, parts) ->
            val host = test.host(pos, parts)
            parts.keys.map { host.grid[it]!! }
        }
        val pump = line.single { it.part == MicroPartDef.BRASS_PUMP }
        fun volume() = tank.waterAmount() + port.water + drain.water + line.sumOf { it.water }
        val initial = volume()
        val first = drain.splashedIn
        val drive = BlockPos(5, 2, 8)
        test.setBlock(drive, Blocks.REDSTONE_BLOCK)
        var stopped = 0L
        fun observe(t: Int) {
            // Count the entire line on the very tick we switch off the pump.
            // Water between the pump and the anchor may still leave the port.
            val held = volume()
            fun detail(): String {
                val field = Water.field(slide.key)
                val jet = field?.exits?.singleOrNull()
                val status = Water.supply(slide.space, slide.a, test.level.gameTime)
                return "Return x=$drainX t=$t held=$held/$initial, tank=${tank.waterAmount()}, " +
                    "drain=${drain.water}, line=${line.sumOf { it.water }}, port=${port.water}, " +
                    "others=${drains.sumOf { it.water }-drain.water}, power=${pump.power}, " +
                    "flow=${pump.throughput}, caught=${drain.splashedIn}, supply=$status, " +
                    "field=${field?.generation}, hit=${jet?.impact} at ${jet?.flight?.lastOrNull()}"
            }
            check(held == initial) { detail() }
            when (t) {
                128 -> {
                    check(pump.power == 15 && tank.hasWater() && drain.splashedIn > first) { detail() }
                    test.setBlock(drive, Blocks.AIR)
                }
                136 -> {
                    check(pump.power == 0) { detail() }
                    stopped = pump.throughput
                }
                156 -> {
                    check(pump.power == 0 && pump.throughput == stopped) { detail() }
                    test.setBlock(drive, Blocks.REDSTONE_BLOCK)
                }
                280 -> {
                    check(pump.power == 15 && pump.throughput > maxOf(stopped, initial.toLong()) &&
                        drain.splashedIn > first + initial && tank.hasWater()) { detail() }
                    slide.remove()
                    test.succeed()
                    return
                }
            }
            test.runAfterDelay(1) { observe(t+1) }
        }
        test.runAfterDelay(1) { observe(1) }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "slide_billing", timeoutTicks = 240)
    fun pauseSlideBillingForPendingWater(test: GameTestHelper) =
        with(SlideLifecycleGameTests.Fixture(test, BlockPos(2, 3, 3), BlockPos(6, 2, 3))) {
            build()
            val other = SlideLifecycleGameTests.Fixture(test, BlockPos(2, 3, 13), BlockPos(6, 2, 13))
            other.build()
            val tank = anchor(a)
            fun pending() {
                val now = level.gameTime
                Water.refresh(level)
                fun supply(delay: Int) = Water.supply(space, a, now+delay)
                check(Water.field(key) == null && supply(0) == Supply.STARTING) { "No pending solve after refreshing $key" }
                check(supply(-1) == Supply.OFFLINE && supply(10) == Supply.STARTING) { "Bad waiting window" }
                check(supply(11) == Supply.OFFLINE) { "Held payment past the tenth tick" }
                val before = tank.waterAmount()
                val fraction = tank.waterDrainAccum()
                for (delay in 0..10) {
                    SlideWaterManager.tickServer(level, tank, space, now+delay)
                    check(tank.waterAmount() == before && tank.waterDrainAccum() == fraction) { "Billed a pending solve" }
                }
                // Reproduce a worker finishing six ticks late, without sleeping
                // or changing the shared world clock. No future or stale outlet
                // may be charged while this field is absent.
                for (delay in 11..16) {
                    SlideWaterManager.tickServer(level, tank, space, now+delay)
                    check(tank.waterAmount() == before && tank.waterDrainAccum() == 0.0) { "Billed an offline slide" }
                }
            }
            fun resume() {
                if (Water.field(key)?.wetSpans.isNullOrEmpty()) {
                    test.runAfterDelay(1, ::resume)
                    return
                }
                check(Water.supply(space, a, level.gameTime) == Supply.RUNNING) { "Live water is still marked pending" }
                val before = tank.waterAmount()
                val due = tank.waterDrainAccum() + 2.5
                SlideWaterManager.tickServer(level, tank, space)
                check(tank.waterAmount() == before - due.toInt() && tank.waterDrainAccum() == due % 1.0) {
                    "Resuming a slide charged for the paused ticks"
                }
                // Removing another slide withdraws this one's field too.
                other.remove()
                pending()
                tank.drainWater(tank.waterAmount())
                SlideWaterManager.tickServer(level, tank, space)
                check(!tank.hasWater() && tank.waterDrainAccum() == 0.0) { "Drained tank retained a debt" }
                remove()
                Water.refresh(level)
                test.runAfterDelay(3) {
                    absent()
                    other.absent()
                    test.succeed()
                }
            }
            test.runAfterDelay(4) {
                registered()
                other.registered()
                tank.refillWater()
                tank.addDrainAccum(.5)
                val before = tank.waterAmount()
                SlideWaterManager.tickServer(level, tank, space)
                check(tank.waterAmount() == before && tank.waterDrainAccum() == .5) { "Billed before first capture" }
                pending()
                test.runAfterDelay(1, ::resume)
            }
        }

    private fun jet(key: SlideEdgeKey, at: Vec3, velocity: Vec3) =
        JetExitInfo(key, 0.0, at, velocity, FlowFrame(at, forward, left, up),
            SlideFluidSpec(FluidStack(Fluids.WATER, 1), FluidCategory.WATER), .05)

    @JvmStatic
    @GameTest(template = "current_basin")
    fun jetMeetsChangingPoolSurface(test: GameTestHelper) {
        val level = test.level
        val access = MainSlideSpaceAccess(level)
        val key = SlideEdgeKey(Water.spaceKey(access), 1, 2)
        val cell = BlockPos(8, 2, 9)
        val pos = test.absolutePos(cell)
        val origin = Vec3.atCenterOf(pos.above(3))
        val ray = WaterRay(origin, Vec3.atCenterOf(pos.below()))
        val drop = jet(key, origin, up.reverse())
        test.setBlock(cell.below(), Blocks.STONE)
        fun checkImpact(expected: JetImpact, y: Double) {
            val hit = JetSweep.flight(level, access, drop, emptyList())
            check(hit.impact == expected) { "Expected $expected, got ${hit.impact} at ${hit.flight.last()}" }
            check(kotlin.math.abs(hit.flight.last().position.y - y) < 1e-6)
            check(ray.loaded(level) && kotlin.math.abs(level.clip(ray).location.y - y) < 1e-6)
        }
        for (depth in listOf(0, 4, 7, 8)) {
            test.setBlock(cell, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, depth))
            for (above in listOf(Blocks.WATER, Blocks.AIR, Blocks.WATER, Blocks.AIR)) {
                test.setBlock(cell.above(), above)
                // Vanilla may already have cached a shape for the submerged state.
                level.getFluidState(pos).getShape(level, pos)
                val top = if (above == Blocks.AIR) pos else pos.above()
                checkImpact(JetImpact.POOL, top.y + level.getFluidState(top).getHeight(level, top).toDouble())
            }
        }
        test.setBlock(cell, Blocks.AIR)
        checkImpact(JetImpact.WALL, pos.y.toDouble())
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun sharedMicroReturns(test: GameTestHelper) {
        val access = MainSlideSpaceAccess(test.level)
        val space = Water.spaceKey(access)
        val key = SlideEdgeKey(space, 1, 2)
        val at = BlockPos(8, 1, 9)
        val be = test.host(at, listOf(0, 8).associateWith { MicroPartDef.RETURN_DRAIN.word(MicroFace.N) })
        val a = be.grid[0]!!
        val b = be.grid[8]!!
        fun drop(slot: Int): JetExitInfo {
            val pos = Vec3.atLowerCornerOf(be.blockPos).add((slot % 3 + .5) / 3, 3.5, (slot / 3 + .5) / 3)
            return JetSweep.flight(test.level, access, jet(key, pos, up.reverse()), emptyList())
        }
        val first = drop(0)
        val second = drop(8)
        val pair = SlideRunoff().apply { source(space); exit(first); exit(second) }
        fun pay(n: Int) = pair.deliver(test.level, space, n)
        repeat(6) { check(pay(1) == 1) }
        check(a.water == 3 && b.water == 3)
        a.water = a.part.capacity - 1
        check(pay(9) == 5 && a.water == a.part.capacity && b.water == 7)
        // A rejected share is lost, even if the next cell could accept it.
        a.content = StackKey.of(marked(1))
        a.water = 1
        check(pay(8) == 4 && a.water == 1 && b.water == 11)
        test.setBlock(at.above(2), Blocks.STONE)
        check(pay(8) == 0 && b.water == 11)
        test.setBlock(at.above(2), Blocks.AIR)
        check(pay(8) == 4 && b.water == 15)
        // A formerly loaded landing and an unresolved branch keep their own
        // shares. Paying an active neighbour must not bring the chunk back.
        val distant = be.blockPos.offset(1_000_000, 0, 0)
        check(!test.level.isLoaded(distant))
        val away = Vec3.atCenterOf(distant.above(2))
        val remote = jet(key, away, up.reverse())
        val unknown = JetSweep.flight(test.level, access, remote, emptyList())
        check(unknown.impact == JetImpact.UNKNOWN)
        val old = JetExitInfo(key, 0.0, away, remote.velocity, remote.frame, remote.fluid, .05,
            flight = listOf(JetPoint(.0, .0, away, remote.velocity),
                JetPoint(.3, 1.5, away.subtract(up.scale(1.5)), remote.velocity, up)), impact = JetImpact.WALL)
        val split = SlideRunoff().apply { source(space); exit(second); exit(old); exit(unknown) }
        check(split.deliver(test.level, space, 15) == 5 && b.water == 20)
        check(!test.level.isLoaded(distant))
        val stale = SlideRunoff().apply { source(space); exit(second) }
        test.setBlock(at, Blocks.AIR)
        check(stale.deliver(test.level, space, 20) == 0 && b.water == 20)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun slideRelaySingleDebit(test: GameTestHelper) {
        val level = test.level
        val access = MainSlideSpaceAccess(level)
        val main = Water.spaceKey(access)
        val other = FlowSpaceKey.SubLevel(main.epoch, main.dimension, UUID(2L, 9L))
        val source = SlideEdgeKey(main, 10, 11)
        val target = SlideEdgeKey(other, 15, 16)
        val start = Vec3.atCenterOf(test.absolutePos(BlockPos(6, 4, 4)))
        val mouth = start.add(forward.scale(2.0))
        val rim = Frame(0f, mouth, forward, left, up, 1.25f)
        val arc = FrozenEdge(target, listOf(rim, rim.copy(t = 1f, center = mouth.add(forward))),
            WaterslideSectorConfig.defaultConfig(), up.scale(-32.0), true, false)
        val handoff = JetSweep.flight(level, access, jet(source, start, forward.scale(12.0)),
            listOf(JetSweep.Receiver(JetSweep.MouthIndex(listOf(arc)), access)))
        check(handoff.target == target && handoff.impact == JetImpact.SLIDE)
        val grate = BlockPos(6, 1, 9)
        val basin = test.place(grate, WorkKind.RETURN_DRAIN)
        val nozzle = test.place(grate.east(3), WorkKind.BRIDGE_SPOUT)
        fun drop(at: BlockPos) = JetSweep.flight(level, access,
            jet(target, Vec3.atCenterOf(test.absolutePos(at.above(3))), up.reverse()), emptyList())
        val a = drop(grate)
        val b = drop(grate.east(3))
        val run = SlideRunoff().apply { source(main); arrival(target); exit(a); exit(b) }
        check(run.deliver(level, main, 13) == 0) // An orphaned arrival.
        run.exit(handoff)
        check(run.deliver(level, other, 13) == 0)
        check(run.deliver(level, main, 13) == 13)
        check(basin.cycle.water == 7 && nozzle.cycle.water == 6)
        test.setBlock(BlockPos(6, 4, 5), Blocks.STONE)
        check(run.deliver(level, main, 13) == 0)
        test.setBlock(BlockPos(6, 4, 5), Blocks.AIR)
        check(run.deliver(level, main, 13) == 13)
        check(basin.cycle.water == 13 && nozzle.cycle.water == 13)
        // A second source with an ambiguous run id disables the route.
        run.source(other)
        check(run.deliver(level, main, 13) == 0)
        test.succeed()
    }
}
