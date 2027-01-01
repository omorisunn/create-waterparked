package net.omori_sunny.create_waterparked.parkwork

import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroFace.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.game.water.micro.MicroFallTracer
import net.omori_sunny.create_waterparked.game.water.micro.MicroNetworkSolver
import kotlin.math.abs

internal object FixtureHydraulicsTest {
    fun run() {
        check(MicroPartDef.entries.withIndex().all { (i,v) -> i+1 == v.id })
        check(MicroPartDef.entries.take(13).all { it.fixture == null })
        for (fixture in WaterFixture.entries) {
            val p = MicroPartDef.entries.single { it.fixture == fixture }
            val k = WorkKind.entries.single { it.fixture == fixture }
            check(p.itemId == "micro_${fixture.model}" && p.name == k.name)
            val cell = MicroCell(p.word(N))
            check(cell.acceptsFall == fixture.catches)
            check(MicroPartDef.fromWord(p.id or (U.ordinal shl 8)) == null)
            for (d in MicroFace.entries) {
                val pump = MicroCell(CREATIVE_PUMP.word(d.back))
                val inlet = if (fixture.topInlet) U else D
                check(pump.feeds(d.back,cell) == (d == inlet))
                check(!cell.feeds(d,pump))
            }
            for (size in WorkSize.entries) {
                val spec = WorkSpec(k,size)
                check(spec.jets.size <= 25) // ParkworkPayloads has five header fields.
                if (k == WorkKind.SPRAY_RING) {
                    SprayRingTest.geometry(spec)
                    continue
                }
                if (k == WorkKind.MOORING_JET) {
                    MooringJetTest.supply(spec)
                    continue
                }
                if (k == WorkKind.BUBBLE_LIFT) {
                    BubbleLiftTest.supply(spec)
                    continue
                }
                if (k == WorkKind.WATER_CANNON) {
                    WaterCannonTest.supply(spec)
                    continue
                }
                if (k == WorkKind.SWEEPER_JET) {
                    SweeperJetTest.supply(spec)
                    continue
                }
                if (k == WorkKind.POLO_GOAL) {
                    PoloGoalTest.supply(spec)
                    continue
                }
                if (k == WorkKind.WAVE_MAKER) {
                    WaveMakerTest.supply(spec)
                    continue
                }
                if (k == WorkKind.WHIRLPOOL_JET) {
                    WhirlpoolTest.supply(spec)
                    continue
                }
                if (k == WorkKind.LIFT_PLATFORM) {
                    LiftPlatformTest.full(spec)
                    continue
                }
                if (k == WorkKind.BALL_SPOUT) {
                    BallSpoutTest.supply(spec)
                    continue
                }
                if (k == WorkKind.DIVING_PLATFORM) {
                    DivingPlatformTest.supply(spec)
                    continue
                }
                if (k == WorkKind.SURF_PAD) {
                    val tank = WorkCycle(spec)
                    check(tank.fill(spec.capacity-1,true) == spec.capacity-1 && !tank.stepOnPad())
                    check(tank.fill(1,true) == 1 && tank.tick() == 0)
                    check(!tank.openHatch() && tank.stepOnPad())
                    repeat(10) {
                        check(!tank.stepOnPad() && tank.fill(1,true) == 0)
                        check(tank.tick() == spec.capacity/10)
                    }
                    check(tank.water == 0 && tank.phase == Phase.FILL)
                    for (jet in spec.jets) {
                        val time = jet.fallingTime(16.0)
                        check(abs(jet.z + time*jet.dz + 16*(size.span+2)) < 1e-8)
                    }
                    continue
                }
                if (k == WorkKind.ROCKING_TROUGH) {
                    tipping(spec,fixture)
                    continue
                }
                if (fixture.overhead) {
                    val half = (if (k == WorkKind.TIMED_CURTAIN) 7.75 else 6.0)*size.span
                    val strips = spec.jets
                    check(strips.all { it.vertical && it.y == 4.0 && it.sheet })
                    check(abs(strips.first().x-strips.first().width/2+half) < 1e-8)
                    check(abs(strips.last().x+strips.last().width/2-half) < 1e-8)
                    check(strips.zipWithNext().all { (a,b) -> abs(a.x+a.width-b.x)<1e-8 })
                    continue
                }
                if (k == WorkKind.RAFT_ARCH) {
                    check(spec.jets.size == size.span+1)
                    for ((i,jet) in spec.jets.withIndex()) {
                        val t = jet.fallingTime(16.0)
                        check(jet.x == 8.0*(i-size.span*.5) && jet.dx == 0.0)
                        check(abs(jet.z+t*jet.dz+16*(2*size.span+3)) < 1e-8)
                    }
                    continue
                }
                for (power in 0..15) for (ticks in -40L..80L) {
                    val jet = spec.jets[fixture.outlet(power,ticks)]
                    if (k == WorkKind.PULSE_GEYSER) check(jet.y == 16.0) else {
                        val t = jet.fallingTime(16.0)
                        check(t > jet.dy*.5 && abs(jet.height(t)-16) < 1e-8)
                        val face = MicroFace.entries[fixture.turn(power,ticks)]
                        val distance = size.span+if (k == WorkKind.BRIDGE_SPOUT) 2 else 1
                        check(abs(jet.x+t*jet.dx-16*face.dx*distance) < 1e-8)
                        check(abs(jet.z+t*jet.dz-16*face.dz*distance) < 1e-8)
                    }
                }
            }
        }
        supplyRates()
        geyser()
        valves()
        arches()
        drench()
        TimedCurtainTest.run()
        SprayRingTest.run()
        DivingPlatformTest.run()
        BallSpoutTest.run()
        LiftPlatformTest.run()
        WhirlpoolTest.run()
        WaveMakerTest.run()
        PoloGoalTest.run()
        SweeperJetTest.run()
        WaterCannonTest.run()
        BubbleLiftTest.run()
        MooringJetTest.run()
        surf()
        cascades()
        relay()
        motion()
        println("PASS: four-size water fixtures, all turns, metered bursts, suspended discharges and closed-loop relays")
    }

    /** Audit the guide against paid outflow over one second. A falling
     * arc or a row of jets shares the fixture's single supply. */
    private fun supplyRates() {
        val perSecond = mapOf(BRIDGE_SPOUT to 600,SWITCH_SPOUT to 600,INDEX_SPRINKLER to 500,RAFT_ARCH to 800)
        for ((part,medium) in perSecond) {
            val pos = MicroCoord.of(0,40,0)
            val cell = MicroCell(part.word(N)).apply { power = 15 }
            val solver = MicroNetworkSolver(mapOf(pos to cell))
            check((0L..9L).sumOf { step ->
                cell.water = part.capacity
                solver.step(step).sprayed
            } == 200)
            for (size in WorkSize.entries) {
                val cycle = WorkCycle(WorkSpec(WorkKind.valueOf(part.name),size))
                check((0..19).sumOf {
                    cycle.fill(cycle.capacity,true)
                    cycle.tick()
                } == medium*size.span)
            }
        }
        for (power in 0..15) {
            val count = SprayRing.open(power)
            val dry = (0L..95L).count { time ->
                val first = SprayRing.first(time)
                (0 until count).none { i -> SprayRing.port(first,i) == 0 }
            }
            check(dry == 12*(8-count))
            check(SprayRing.PER_MICRO_STEP*count*10 == 30*count)
            for (size in WorkSize.entries) {
                val amount = SprayRing.amount(count,size.span,Int.MAX_VALUE)*20
                check(amount == 80*count*size.span)
                if (power == 11 && size == WorkSize.MEDIUM) check(amount == 480 && dry == 24)
            }
        }
    }

    private fun surf() {
        for (f in listOf(N,E,S,W)) {
            val pos = MicroCoord.of(-2,180,7)
            val end = pos.next(f).next(f).next(f)
            val pad = MicroCell(SURF_PAD.word(f))
            val drain = MicroCell(RETURN_DRAIN.word(N))
            val solver = MicroNetworkSolver(mapOf(pos to pad,end to drain))
            check(!pad.accepts(object : FluidKey {}))
            pad.water = 124
            check(!pad.stepOnPad())
            pad.water = 125
            check(solver.step(0).sprayed == 0 && !pad.openHatch())
            check(pad.stepOnPad() && solver.step(1,0).deferred && pad.remaining == 10)
            repeat(5) {
                check(!pad.stepOnPad())
                val result = solver.step(2L+it)
                check(result.sprayed == 25 && result.loss == 0 && pad.water+drain.water == 125)
                check(pad.path.last().cell() == end)
            }
            check(pad.water == 0 && drain.water == 125)
        }
    }

    private fun motion() {
        val selector = FixtureMotion(WaterFixture.SWITCH_SPOUT)
        selector.update(0,0,0.0)
        selector.update(2,1,0.0)
        check(selector.position(2.0) == 0.0 && selector.position(3.5) == -66.0)
        selector.update(4,1,.5)
        check(selector.position(5.0) == -132.0)
        selector.update(10,0,.1)
        val angle = selector.position(11.0)
        selector.update(11,1,.1)
        check(selector.position(11.0) == angle && selector.position(14.0) == -132.0)
        val wheel = FixtureMotion(WaterFixture.INDEX_SPRINKLER)
        wheel.update(0,3,.2)
        wheel.update(10,0,0.0)
        check(wheel.position(11.5) == 45.0 && wheel.position(13.0) == 0.0)
        val intake = FixtureMotion(WaterFixture.BRIDGE_SPOUT)
        intake.update(0,0,.1)
        intake.update(4,0,0.0)
        check(intake.position(8.0) == -128.0)
        intake.update(8,-1,0.0)
        check(intake.position(8.0) == -128.0 && intake.position(11.0) == -152.0)
        check(intake.position(11.0) == intake.position(90.0))
        val plunger = FixtureMotion(WaterFixture.PULSE_GEYSER)
        plunger.update(0,-1,0.0)
        plunger.update(4,-1,.5)
        check(!plunger.takePulse(4) && plunger.position(6.0) == .36)
        plunger.update(7,0,.8)
        check(plunger.takePulse(7) && !plunger.takePulse(7) && plunger.position(9.0) == 1.0)
        plunger.update(10,0,.4)
        check(!plunger.takePulse(10))
        plunger.update(12,-1,0.0)
        plunger.update(13,0,.81)
        check(!plunger.takePulse(19))
    }

    private fun geyser() {
        for (size in WorkSize.entries) {
            val spec = WorkSpec(WorkKind.PULSE_GEYSER,size)
            val cycle = WorkCycle(spec)
            cycle.fill(spec.capacity-1,true)
            repeat(100) { check(cycle.tick() == 0 && cycle.waitingForCharge) }
            check(cycle.fill(100,true) == 1)
            var paid = 0
            repeat(6) {
                val loaded = WorkCycle(spec)
                loaded.restore(cycle.water,cycle.phase.ordinal,cycle.elapsed,0)
                val q = cycle.tick()
                check(q > 0 && loaded.tick() == q && loaded.water == cycle.water)
                if (it < 5) check(cycle.phase == Phase.DUMP && cycle.fill(100,true) == 0)
                paid += q
                check(paid+cycle.water == spec.capacity)
            }
            check(cycle.tick() == 0 && cycle.phase == Phase.FILL && cycle.water == 0)
        }

        val grid = MicroGrid()
        check(grid.put(13,PULSE_GEYSER.word(E)))
        val geyser = grid[13]!!
        geyser.water = geyser.part.capacity
        val pos = MicroCoord.of(1,1,1)
        var loaded = false
        val solver = MicroNetworkSolver(mapOf(pos to geyser)) { _,b -> b.takeIf { loaded } }
        check(solver.step(0).sprayed == 0 && geyser.phase == BucketPhase.DUMP)
        var balance = geyser.water
        for (i in 1..5) {
            val time = i*3L
            val saved = grid.aux()
            val restored = MicroGrid.restore(grid.occupied,grid.parts(),grid.water(),saved)!!
            val other = MicroNetworkSolver(mapOf(pos to restored[13]!!))
            check(solver.step(time).deferred && grid.aux().contentEquals(saved))
            loaded = true
            check(solver.step(time+1,0).deferred && grid.aux().contentEquals(saved))
            val step = solver.step(time+2)
            check(step.loss == 40 && step == other.step(time+2))
            check(geyser.path.last() == pos.center().move(U,5.5))
            balance -= step.loss
            check(geyser.water == balance && grid.aux().contentEquals(restored.aux()))
            loaded = false
        }
        check(balance == 0 && geyser.phase == BucketPhase.FILL)
        check(geyser.remaining == 0 && solver.step(20).sprayed == 0 && geyser.path.isEmpty())
    }

    private fun valves() {
        val pos = MicroCoord.of(-51,29,-46)
        val destinations = Array(4) { i -> pos.next(MicroFace.entries[i]).next(MicroFace.entries[i]) }
        for (face in listOf(N,E,S,W)) for (kind in listOf(SWITCH_SPOUT,INDEX_SPRINKLER)) {
            val c = MicroCell(kind.word(face))
            val nodes = destinations.associateWith { MicroCell(RETURN_DRAIN.word(N)) } + (pos to c)
            val solver = MicroNetworkSolver(nodes)
            c.water = 50
            if (kind == SWITCH_SPOUT) {
                c.power = -1
                check(solver.step(0).sprayed == 0 && c.water == 50)
            }
            val blocked = object : FluidKey {}
            for (step in 0L..79) {
                c.water = 17
                c.power = if (step%2 == 1L) 15 else 0
                val turn = if (kind == INDEX_SPRINKLER) (step/5).mod(4) else if (c.power == 0) 3 else 1
                val target = destinations[(face.ordinal+turn)%4]
                val receiver = nodes.getValue(target)
                if (step == 20L) {
                    receiver.content = blocked; receiver.water = 20
                    check(solver.step(step).sprayed == 0 && c.water == 17 && c.path.isEmpty())
                    receiver.water = 0
                }
                val result = solver.step(step)
                check(result.sprayed == 17 && result.loss == 0 && receiver.water == 17)
                check(c.path.last().cell() == target && c.path.size <= 80)
                val fixture = requireNotNull(kind.fixture)
                check(fixture.microOutlet(pos.index,face,null) == -1)
                val start = c.path.first()
                val local = MicroPoint(start.x-pos.bx*3,start.y-pos.by*3,start.z-pos.bz*3)
                check(fixture.microOutlet(pos.index,face,local) == fixture.outlet(c.power,step*2))
                check(nodes.values.sumOf { it.water } == 17)
                receiver.water = 0
            }
        }
    }

    private fun tipping(spec: WorkSpec, fixture: WaterFixture) {
        val trough = WorkCycle(spec)
        repeat(4) { turn ->
            val right = turn%2 == 1
            val n = spec.size.span
            check(trough.capacity == 500*n*n && trough.tipRight == right)
            check(trough.fill(trough.capacity-1,true) == trough.capacity-1)
            check(trough.tick() == 0 && trough.phase == Phase.FILL && !trough.openHatch())
            check(trough.fill(1000,true) == 1)
            val slot = fixture.outlet(15,21L,right)
            val jet = spec.jets[slot]
            check(slot == turn%2 && jet.dy == 0.0 && jet.dz == 0.0)
            check(abs(jet.x + jet.fallingTime(-16.0)*jet.dx - (if (right) 16 else -16)*n) < 1e-8)
            var total = 0
            repeat(10) {
                val copy = WorkCycle(spec)
                copy.restore(trough.water,trough.phase.ordinal,trough.elapsed,trough.driveCode)
                check(copy.tipRight == right && trough.tipRight == right && copy.rpm == 0)
                val amount = trough.tick()
                check(amount == copy.tick() && amount == 50*n*n)
                check(copy.tipRight == trough.tipRight && copy.phase == trough.phase)
                if (it < 9) check(trough.fill(1000,true) == 0)
                total += amount
            }
            check(total == spec.capacity && trough.tick() == 0 && trough.tipRight != right)
        }
    }

    private fun cascades() {
        val motion = FixtureMotion(WaterFixture.ROCKING_TROUGH)
        motion.update(1,-1,0.0)
        for (i in 0..1) {
            val start = 5L+10*i
            motion.update(start,i,.9)
            check(motion.position(start+3.0) == if (i == 0) 1.0 else -1.0)
            motion.update(start+5,-1,0.0)
            check(motion.position(start+8.0) == 0.0)
        }
        for (face in listOf(N,E,S,W)) {
            val source = MicroCoord.of(-6,17,-13)
            val part = ROCKING_TROUGH.word(face)
            val grid = MicroGrid()
            check(grid.put(source.index,part))
            val top = checkNotNull(grid[source.index])
            val cells = mutableMapOf(source to top,source.next(D) to MicroCell(COPPER_PIPE.word(U)))
            val mid = source.next(D).next(D)
            val foot = mid.next(D).next(D)
            val sides = listOf(3,1).map { MicroFace.entries[(it+face.ordinal) and 3] }
            val lower = sides.map { mid.next(it) }
            val drains = sides.map { foot.next(it).next(it) } + foot
            lower.forEach { cells[it] = MicroCell(part) }
            drains.forEach { cells[it] = MicroCell(RETURN_DRAIN.word(face)) }
            var loaded = false
            val solver = MicroNetworkSolver(cells) { _,b -> b.takeIf { loaded } }
            var clock = 0L
            repeat(4) { cycle ->
                top.water = 124
                check(solver.step(clock++).sprayed == 0 && top.phase == BucketPhase.FILL)
                top.water = 125
                check(solver.step(clock++).sprayed == 0 && top.phase == BucketPhase.DUMP)
                loaded = false
                check(solver.step(clock++).deferred && top.remaining == 10)
                loaded = true
                check(solver.step(clock++,0).deferred && top.remaining == 10)
                for (step in 0..4) {
                    val right = cycle%2 == 1
                    val restored = checkNotNull(MicroGrid.restore(grid.occupied,grid.parts(),grid.water(),grid.aux()))
                    val copy = checkNotNull(restored[source.index])
                    check(copy.tipRight == right && copy.manual == 0 && copy.phase == BucketPhase.DUMP)
                    check(copy.remaining == 10-2*step && copy.water == 125-25*step)
                    val result = solver.step(clock++)
                    check(!result.deferred && result.loss == 0 && result.sprayed == 25)
                    check(top.path.last().cell() == lower[cycle%2])
                    val start = top.path.first()
                    val p = MicroPoint(start.x-3*source.bx,start.y-3*source.by,start.z-3*source.bz)
                    check(WaterFixture.ROCKING_TROUGH.microOutlet(source.index,face,p) == cycle%2)
                    check(top.tipRight == if (step == 4) !right else right)
                }
                repeat(5) {
                    val result = solver.step(clock++)
                    check(result.loss == 0 && result.sprayed == 25)
                }
                check(solver.step(clock++).sprayed == 0 && top.water == 0)
                check(cells.values.sumOf { it.water } == (cycle+1)*125)
            }
            check(drains.map { cells.getValue(it).water } == listOf(125,125,250))
            val corrupt = grid.aux().apply { this[3] = 2 }
            check(MicroGrid.restore(grid.occupied,grid.parts(),grid.water(),corrupt) == null)
        }
    }

    private fun drench() {
        for (size in WorkSize.entries) {
            val spec = WorkSpec(WorkKind.DRENCH_TANK,size)
            val tank = WorkCycle(spec)
            repeat(3) {
                check(tank.fill(spec.capacity-1,true) == spec.capacity-1)
                check(!tank.openHatch() && tank.fixtureAmount() == 0)
                tank.fill(1,true)
                repeat(100) { check(tank.tick() == 0 && tank.water == spec.capacity) }
                check(tank.openHatch())
                var paid = 0
                repeat(12) {
                    check(!tank.openHatch() && tank.fill(1000,true) == 0)
                    val resumed = WorkCycle(spec)
                    resumed.restore(tank.water,tank.phase.ordinal,tank.elapsed,0)
                    val due = tank.fixtureAmount()
                    check(due > 0 && due == resumed.tick() && due == tank.tick())
                    paid += due
                    check(paid+tank.water == spec.capacity)
                }
                check(paid == spec.capacity && tank.water == 0 && tank.phase == Phase.FILL)
            }
        }
        val coord = MicroCoord.of(1,31,1)
        val grid = MicroGrid()
        check(grid.put(coord.index,DRENCH_TANK.word(S)))
        val tank = grid[coord.index]!!
        check(tank.accepts(PlainWater) && !tank.accepts(object : FluidKey {}))
        val receiver = MicroCell(RETURN_DRAIN.word(N))
        receiver.water = 490
        val nodes = mapOf(coord to tank,coord.next(D).next(D) to receiver)
        var active = false
        val solver = MicroNetworkSolver(nodes) { _,b -> b.takeIf { active } }
        tank.water = 249
        check(!tank.openHatch())
        tank.water = 250
        check(solver.step(0).sprayed == 0 && tank.openHatch())
        check(solver.step(1).deferred && tank.remaining == 10)
        active = true
        var wasted = 0
        for (step in 2L..6) {
            val restored = MicroGrid.restore(grid.occupied,grid.parts(),grid.water(),grid.aux())!![coord.index]!!
            check(restored.phase == BucketPhase.DUMP && restored.remaining == tank.remaining)
            check(!tank.openHatch() && !restored.openHatch())
            val r = solver.step(step)
            wasted += r.loss
            check(r.sprayed == 50 && tank.water+receiver.water+wasted == 740)
            check(tank.path.first() == coord.center().move(D,.25))
        }
        check(tank.water == 0 && receiver.water == 500 && wasted == 240)
        check(tank.phase == BucketPhase.FILL && !tank.openHatch())
    }

    private fun arches() {
        val latch = RaftGate()
        var calls = 0
        for (now in 0L..33L) {
            check(latch.open(now,0) { ++calls; now == 4L } == (now in 4L..23L))
        }
        check(calls == 7)
        check(latch.open(34,0) { true })
        check(!latch.open(35,1) { false })
        latch.reset()
        check(latch.open(35,1) { true })
        val valve = FixtureMotion(WaterFixture.RAFT_ARCH)
        valve.update(0,-1,.2)
        valve.update(4,0,.9)
        check(valve.position(5.5) == .5 && valve.position(7.0) == 1.0)
        valve.update(8,-1,.7)
        check(valve.position(11.0) == 0.0)

        for (f in listOf(N,E,S,W)) {
            val source = MicroCoord.of(-2,180,7)
            var receiver = source
            repeat(5) { receiver = receiver.next(f) }
            val cell = MicroCell(RAFT_ARCH.word(f))
            val catch = MicroCell(RETURN_DRAIN.word(N))
            cell.water = 89
            var loaded = false
            val solver = MicroNetworkSolver(mapOf(source to cell,receiver to catch)) { _,b -> b.takeIf { loaded } }
            for (power in -1..1) {
                cell.power = power
                val result = solver.step(2L+power)
                check(result.sprayed == 0 && cell.water == 89 && cell.path.isEmpty())
                check(result.deferred == (power == 1))
            }
            loaded = true
            for (i in 1L..5L) {
                cell.power = 15
                check(solver.step(2*i+4).sprayed == if (i == 5L) 9 else 20)
                check(cell.path.last().cell() == receiver && cell.path.size <= 80)
                check(catch.water+cell.water == 89)
                cell.power = 0
                check(solver.step(2*i+5).sprayed == 0 && cell.path.isEmpty())
            }
            check(catch.water == 89)
        }
    }

    private fun relay() {
        val square = buildList {
            var p = MicroCoord.of(0,0,0)
            for (f in listOf(E,S,W,N)) {
                add(p to MicroCell(BRIDGE_SPOUT.word(f)))
                repeat(3) { p=p.next(f) }
            }
        }.toMap()
        val sender = square.values.first()
        sender.water = 69
        val probe = MicroFallTracer(square) { _,b -> b }
        for ((source,c) in square) {
            val trace = probe.traceFall(source,c,0)!!
            check(trace.receiver != source && trace.receiver in square && trace.path.size <= 80)
        }
        val solver = MicroNetworkSolver(square)
        repeat(4096) {
            val result = solver.step(it.toLong(),1+it%5)
            check(result.loss == 0 && result.generated == 0 && square.values.sumOf { it.water } == 69)
        }
        check(square.values.all { it.throughput > 10_000L })
    }
}
