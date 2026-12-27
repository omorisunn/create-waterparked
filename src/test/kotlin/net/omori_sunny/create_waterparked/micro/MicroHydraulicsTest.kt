package net.omori_sunny.create_waterparked.micro

import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroFace.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.game.water.micro.*
import net.omori_sunny.create_waterparked.client.micro.MicroBucketSurface
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.cos
import kotlin.random.Random

/** Standalone JVM suite; no mod bootstrap, game jars or test framework needed. */
object MicroHydraulicsTest {
    @JvmStatic fun main(args: Array<String>) {
        coordinates()
        fountain()
        creative()
        arbitraryFluidFalls()
        storage()
        pressure()
        branchAndBlockage()
        routingBudget()
        lastBucketPacket(350, -1)
        lastBucketPacket(250, 2) // A different slot sent an urgent update two ticks before emptying.
        bucketCycle(1)
        bucketCycle(25)
        bucketAtFloor()
        gravity()
        bucketSurface()
        bench()
        circuit(false)
        circuit(true)
        println("PASS: 27 cells, 162 neighbours per origin, storage, pressure and 10000 closed steps")
    }

    private fun fountain() {
        val up = FOUNTAIN_NOZZLE.id or (U.ordinal shl 8)
        val cell = checkNotNull(MicroGrid.restore(1,intArrayOf(up),intArrayOf(25),IntArray(4))?.get(0)) {
            "A straight-up micro nozzle must survive save/load"
        }
        val origin = MicroCoord.of(-3,2,11)
        val start = origin.center().move(U,.25)
        val pump = MicroCell(CREATIVE_PUMP.word(U)).apply { selected = PlainWater }
        val drain = MicroCell(RETURN_DRAIN.word(E))
        val nodes = mapOf(origin to cell,origin.next(D) to pump,origin.next(D).next(D) to drain)
        val clear = MicroFallTracer(nodes) { _,b -> b }
        check(FOUNTAIN_NOZZLE.word(U) == up && cell.face == U && cell.water == 25)
        check(MicroPartDef.fromWord(FOUNTAIN_NOZZLE.id or (D.ordinal shl 8)) == null)
        check(MicroPartDef.fromWord(SHOWERHEAD.id or (U.ordinal shl 8)) == null)
        for (f in listOf(N,E,S,W,U)) {
            cell.word = cell.facing(cell.face.nextNozzleFace())
            check(cell.face == f && pump.feeds(U,cell))
            check(cell.word == (FOUNTAIN_NOZZLE.id or (f.ordinal shl 8)))
            if (f != U) check(clear.traceFall(origin,cell,24)!!.path.last() == start.move(f,2.0).move(D,12.0))
        }
        for (head in listOf(1,6,12,18,24,96)) {
            val trace = clear.traceFall(origin,cell,head)!!
            val height = minOf(4,1+head/6).toDouble()
            check(trace.receiver == null && trace.path == listOf(start,start.move(U,height)))
        }
        val blocked = MicroFallTracer(nodes + (origin.next(U) to MicroCell(COPPER_PIPE.word(N)))) { _,b -> b }
        check(blocked.traceFall(origin,cell,24)!!.path == listOf(start,start.move(U,.25)))
        check(MicroFallTracer(nodes) { _,_ -> null }.traceFall(origin,cell,24) == null)
        var ceiling = 0.625
        val solver = MicroNetworkSolver(nodes) { _,b -> b.copy(y=minOf(b.y,start.y+ceiling)) }
        var volume = cell.water
        repeat(20) {
            ceiling = if (it%2 == 0) .625 else 9.0
            val step = solver.step(it.toLong())
            volume += step.generated-step.loss
            check(step.sprayed == 10 && step.loss == 10 && cell.water == volume && drain.water == 0)
            check(cell.path == listOf(start,start.move(U,minOf(ceiling,4.0))))
            check((cell.flowMask and U.bit != 0) == (ceiling < 4.0)) { "Only actual ceiling hits should splash" }
            check(cell.urgentFlowChange) { "A moving ceiling must update the visible jet this step" }
        }
        solver.step(20)
        check(!cell.urgentFlowChange)
        val receiver = MicroCell(RETURN_DRAIN.word(E))
        val caught = MicroNetworkSolver(nodes + (origin.next(U) to receiver)).step(21)
        check(caught.sprayed == 10 && caught.loss == 0 && receiver.water == 10 && drain.water == 0)
        check(cell.flowMask and U.bit != 0) { "A jet reaching a micro receiver should splash" }
    }

    private fun creative() {
        data class Potion(val component: Int): FluidKey
        val red = Potion(1); val blue = Potion(2)
        val pump = MicroCell(CREATIVE_PUMP.word(E)).apply { selected = red }
        val valve = MicroCell(COPPER_VALVE.word(E))
        val out = MicroCell(FLUID_PORT.word(E) or MicroPartDef.MODE)
        val cells = listOf(pump,valve,out)
        val solver = MicroNetworkSolver(cells.indices.associate { MicroCoord.of(it,0,0) to cells[it] })
        check(pump.head == 96 && pump.rate == 50 && pump.water == 0)
        valve.power = 1
        check(solver.step(0).generated == 0)
        valve.power = 0
        check(solver.step(1).generated == 50 && valve.content == red && out.water == 0)
        pump.selected = blue
        check(solver.step(2).generated == 0 && out.content == red && valve.content == null)
        check(solver.step(3).generated == 50 && valve.content == blue)
        check(solver.step(4).generated == 0 && out.water == 50 && out.content == red)
        check(out.export(blue,50,true) == 0 && out.export(red,100,false) == 50 && out.water == 50)
        check(out.export(red,100,true) == 50 && out.content == null && out.water == 0)
        pump.selected = null
        check(solver.step(5).generated == 0 && out.content == blue && out.water == 50 && !out.creativeFeed)
        check(pump.water == 0 && pump.rate == 0)
        val second = MicroCell(CREATIVE_PUMP.word(W)).apply { selected = blue }
        pump.selected = red
        val pipe = MicroCell(COPPER_PIPE.word(N))
        val sink = MicroCell(FLUID_PORT.word(S) or MicroPartDef.MODE)
        val graph = mapOf(MicroCoord.of(-1,0,0) to pump,MicroCoord.of(1,0,0) to second,
            MicroCoord.of(0,0,0) to pipe,MicroCoord.of(0,0,1) to sink)
        val race = MicroNetworkSolver(graph)
        val ledger = mutableMapOf<FluidKey,Int>()
        repeat(200) { step ->
            val r = race.step(step.toLong())
            check(r.generated <= 50 && r.loss == 0)
            for ((key,q) in r.generatedByFluid) ledger.merge(key,q,Int::plus)
            sink.content?.let { ledger.merge(it,-sink.export(it,25,true),Int::plus) }
            for ((key,q) in ledger) check(graph.values.filter { it.content == key }.sumOf { it.water } == q)
        }
    }

    private fun arbitraryFluidFalls() {
        val honey = object: FluidKey {}
        val pump = MicroCell(CREATIVE_PUMP.word(E)).apply { selected = honey; power = 15; shaft = 16 }
        val spillway = MicroCell(FLUME_SPILLWAY.word(N))
        val wheel = MicroCell(SPLASH_WHEEL.word(N))
        val cells = mapOf(MicroCoord.of(-1,3,0) to pump,MicroCoord.of(0,3,0) to spillway,MicroCoord.of(0,1,-1) to wheel)
        check(MicroNetworkSolver(cells,0).step(0).let { it.deferred && it.generated == 0 })
        val solver = MicroNetworkSolver(cells)
        var made = 0; var lost = 0
        repeat(50) {
            val r = solver.step(it.toLong())
            made += r.generatedByFluid[honey] ?: 0; lost += r.lostByFluid[honey] ?: 0
            check(made-lost == cells.values.filter { c -> c.content == honey }.sumOf { c -> c.water })
            check(r.generated == 50 && pump.water == 0)
            if (it > 0) check(spillway.pathFluid == honey && wheel.speed < 0)
        }
        check(lost > 0 && wheel.pathFluid == honey)
        val flume = MicroCell(FLUME.word(N))
        check(pump.feeds(E,flume) && !flume.feeds(W,pump))
        check(MicroGrid.restore(1,intArrayOf(CREATIVE_PUMP.word(N)),intArrayOf(1),IntArray(4)) == null)
    }

    private fun coordinates() {
        for (base in listOf(-29_999_990, -17, -16, -1, 0, 16, 29_999_990)) {
            for (i in 0..26) {
                val c = MicroCoord.at(base, -32, base, i)
                check(c.index == i && c.bx == base && c.by == -32 && c.bz == base)
                check(MicroCoord.of(c.x, c.y, c.z) == c)
                for (d in MicroFace.entries) {
                    val n = c.next(d)
                    check(n.next(d.back) == c)
                    check(n.x == c.x + d.dx && n.y == c.y + d.dy && n.z == c.z + d.dz)
                    check(c.aligned(d) == (i == d.centerIndex))
                }
            }
        }
        check(MicroCoord.of(-1, 0, 0).next(E).bx == 0)
        val ray = MicroRay.pick(3, MicroPoint(-1.0, 0.1, 0.1), MicroPoint(2.0, 0.1, 0.1))!!
        check(ray.index == 0 && ray.face == W)
        check(MicroRay.pick(3, MicroPoint(.2,.2,.2), MicroPoint(1.0,1.0,1.0))!!.face == E)
    }

    private fun storage() {
        val g = MicroGrid()
        repeat(27) { check(g.put(it, COPPER_PIPE.word(N))) }
        check(!g.put(26, FLUME.word(E)) && g.occupied.countOneBits() == 27)
        val random = Random(33)
        repeat(2000) {
            val i = random.nextInt(27)
            if (random.nextBoolean()) g.remove(i) else g.put(i, MicroPartDef.entries.random(random).word(N))
            val loaded = MicroGrid.restore(g.occupied, g.parts(), g.water(), g.aux())!!
            check(g.parts().contentEquals(loaded.parts()))
        }
        check(MicroGrid.restore(1, intArrayOf(255), intArrayOf(5), IntArray(4)) == null)
        check(MicroGrid.restore(1, intArrayOf(1), intArrayOf(51), IntArray(4)) == null)
        check(MicroGrid.restore(-1, IntArray(0), IntArray(0), IntArray(0)) == null)
        check(MicroGrid.restore(1,intArrayOf(FLUME.id or (5 shl 8)),intArrayOf(0),IntArray(4)) == null)
        val pipe = MicroCell(COPPER_PIPE.word(N))
        val glass = MicroCell(GLASS_PIPE.word(E))
        check(pipe.connects(E,glass) && !pipe.connects(S,glass))
        pipe.word = pipe.word or (E.bit shl 11)
        check(!pipe.connects(E,glass) && !glass.connects(W,pipe))
        val port = MicroCell(FLUID_PORT.word(W))
        check(port.feeds(E,glass) && !glass.feeds(W,port))
        port.word = port.word or MicroPartDef.MODE
        check(!port.feeds(E,glass) && glass.feeds(W,port))
    }

    private fun pressure() {
        val parts = listOf(FLUID_PORT, BRASS_PUMP, COPPER_VALVE, GLASS_PIPE, TIPPING_BUCKET)
        val nodes = parts.indices.associate { x ->
            MicroCoord.of(x,0,0) to MicroCell(parts[x].word(if (x == 0) W else E))
        }
        val (port,pump,valve,glass,bucket) = nodes.values.toList()
        val solver = MicroNetworkSolver(nodes)
        port.water = 300
        solver.step(0)
        check(port.water == 300 && pump.water == 0)
        pump.manual = 200
        solver.step(1)
        check(pump.water == 10 && valve.water == 0 && glass.water == 0)
        valve.power = 15
        repeat(8) { solver.step(2L + it) }
        check(bucket.water == 0 && valve.water == 0)
        valve.power = 0
        repeat(8) { solver.step(10L + it) }
        check(bucket.water > 0 && nodes.values.sumOf { it.water } == 300)
    }

    private fun branchAndBlockage() {
        val a = MicroCell(BRASS_PUMP.word(E)).apply { water = 100; power = 15 }
        val b = MicroCell(COPPER_PIPE.word(E))
        val out1 = MicroCell(FLUID_PORT.word(E) or MicroPartDef.MODE)
        val out2 = MicroCell(FLUID_PORT.word(S) or MicroPartDef.MODE)
        val solver = MicroNetworkSolver(mapOf(MicroCoord.of(0,0,0) to a,MicroCoord.of(1,0,0) to b,
            MicroCoord.of(2,0,0) to out1,MicroCoord.of(1,0,1) to out2))
        repeat(10) { solver.step(it.toLong()) }
        check(out1.water == 50 && out2.water == 50)
        val left = MicroCell(FLUME.word(N)).apply { water = 150 }
        val right = MicroCell(FLUME.word(N))
        val flumes = MicroNetworkSolver(mapOf(MicroCoord.of(0,0,0) to left,MicroCoord.of(1,0,0) to right))
        repeat(3) { flumes.step(it.toLong()) }
        check(left.water == 75 && right.water == 75)
        val one = MicroCell(BRASS_PUMP.word(E)).apply { power = 8; water = 50 }
        val two = MicroCell(BRASS_PUMP.word(W)).apply { power = 8 }
        val loop = MicroNetworkSolver(mapOf(MicroCoord.of(0,0,0) to one,MicroCoord.of(1,0,0) to two))
        repeat(10) { loop.step(it.toLong()) }
        check(one.water == 50 && two.water == 0)
    }

    private fun lastBucketPacket(amount: Int, otherSlot: Int) {
        val drum = MicroCell(TIPPING_BUCKET.word(S)).apply { water = amount }
        val solver = MicroNetworkSolver(mapOf(MicroCoord.of(0,3,0) to drum))
        repeat(4) { solver.step(it.toLong()) }
        check(drum.phase == BucketPhase.DUMP)
        var lastPacket = -4
        var sawLast = false
        for (t in 0..8 step MICRO_STEP_TICKS) {
            solver.step(4L+t/MICRO_STEP_TICKS)
            if (t == otherSlot || drum.phaseChanged || drum.urgentFlowChange || t-lastPacket >= 4) {
                lastPacket = t
                if (drum.water == 0 && drum.flow > 0 && drum.path.isNotEmpty()) sawLast = true
            }
        }
        check(sawLast) { "No final paid sheet for $amount mB (other slot at $otherSlot)" }
        check(drum.flow == 0 && drum.path.isEmpty() && drum.spilled == amount.toLong())
    }

    private fun bucketCycle(input: Int) {
        val bucket = MicroCell(TIPPING_BUCKET.word(S)).apply { water = 249 }
        val pump = MicroCell(BRASS_PUMP.word(S)).apply { power = 15 }
        val drain = MicroCell(RETURN_DRAIN.word(E))
        val nodes = mapOf(MicroCoord.of(0,3,-1) to pump,MicroCoord.of(0,3,0) to bucket,MicroCoord.of(0,0,1) to drain)
        val solver = MicroNetworkSolver(nodes)
        solver.step(0)
        check(bucket.part.capacity == 500 && bucket.phase == BucketPhase.FILL && bucket.acceptsFall)
        pump.water = input
        val amount = 249+input
        solver.step(1)
        check(bucket.water == amount && pump.water == 0)
        check(bucket.phase == BucketPhase.TIP && bucket.remaining == 6) { "Did not tip at $amount mB" }
        pump.water = 25
        repeat(3) { solver.step(2L+it) }
        check(bucket.phase == BucketPhase.DUMP && bucket.remaining == 10 && bucket.water == amount)
        check(!bucket.firstBucketDrain)
        var step = 5L
        repeat(5) { i ->
            // Budget exhaustion before and after the first debit must not consume or replay the splash.
            if (i < 2) {
                check(solver.step(step++,0).deferred && bucket.remaining == 10-2*i)
                check(bucket.flow == 0 && !bucket.firstBucketDrain)
                check(bucket.urgentFlowChange == (i == 1))
            }
            val result = solver.step(step++)
            check(bucket.firstBucketDrain == (i == 0)) { "Incorrect first drain at $amount mB, step $i" }
            check(bucket.urgentFlowChange == (i in 0..3)) { "Missed start, resumption, final debit or stop at $i" }
            check(bucket.flow == (amount-100*i).coerceIn(0,100))
            check(result.loss == 0 && bucket.water+drain.water == amount && pump.water == 25)
            check(!bucket.acceptsFall)
        }
        check(bucket.phase == BucketPhase.RETURN && bucket.remaining == 14 && bucket.water == 0)
        check(bucket.throughput == amount.toLong() && drain.water == amount)
        repeat(7) { solver.step(step++) }
        check(bucket.phase == BucketPhase.FILL && bucket.remaining == 0 && bucket.acceptsFall && bucket.water == 0)
        solver.step(step)
        check(bucket.water == 25 && pump.water == 0)
    }

    private fun bucketAtFloor() {
        for (floor in listOf(-2048, -64, 0)) {
            val bucket = MicroCell(TIPPING_BUCKET.word(S)).apply { water = 250 }
            val nodes = mapOf(MicroCoord.of(0,3*floor,0) to bucket)
            val solver = MicroNetworkSolver(nodes) { a,b ->
                MicroFallTracer.clipAtFloor(a,b,floor) ?: b.takeIf { it.y >= 3*floor }
            }
            repeat(4) { solver.step(it.toLong()) }
            repeat(3) { i ->
                val result = solver.step(4L+i)
                check(!result.deferred && result.loss == (if (i == 2) 50 else 100))
                check(bucket.path.last().y == 3.0*floor)
            }
            check(bucket.water == 0 && bucket.spilled == 250L)
            repeat(9) { solver.step(7L+it) }
            check(bucket.phase == BucketPhase.FILL && bucket.remaining == 0)
        }
    }

    private fun gravity() {
        val bucket = MicroGrid.restore(1,intArrayOf(TIPPING_BUCKET.word(S)),intArrayOf(500),IntArray(4))!![0]!!
        val wheel = MicroCell(SPLASH_WHEEL.word(E))
        val drain = MicroCell(RETURN_DRAIN.word(E)).apply { water = 500 }
        val nodes = mapOf(MicroCoord.of(0,3,0) to bucket,MicroCoord.of(0,1,1) to wheel,MicroCoord.of(0,0,1) to drain)
        var loaded = false
        val solver = MicroNetworkSolver(nodes) { _,b -> if (loaded) b else null }
        repeat(10) { solver.step(it.toLong()) }
        check(bucket.phase == BucketPhase.DUMP && bucket.remaining == 10 && bucket.water == 500)
        loaded = true
        solver.step(10,0)
        check(bucket.water == 500)
        repeat(5) { i ->
            check(solver.step(11L+i).loss == 0 && bucket.water == 400-100*i)
            check(bucket.firstBucketDrain == (i == 0))
            val restored = MicroGrid.restore(1,intArrayOf(bucket.word),intArrayOf(bucket.water),
                intArrayOf(bucket.phase.ordinal,bucket.remaining,0,0))!![0]!!
            check(restored.phase == bucket.phase && restored.remaining == bucket.remaining && restored.water == bucket.water)
            check(!restored.firstBucketDrain)
        }
        check(wheel.water == 500 && bucket.phase == BucketPhase.RETURN)
        repeat(7) { solver.step(16L+it) }
        check(bucket.phase == BucketPhase.FILL && wheel.water == 500)
        val shower = MicroCell(SHOWERHEAD.word(E)).apply { water = 40 }
        val wall = MicroNetworkSolver(mapOf(MicroCoord.of(0,4,0) to shower,MicroCoord.of(0,0,0) to bucket)) { a,_ -> a }
        check(wall.step(0).loss == 10 && bucket.water == 0 && shower.water == 30)
    }

    private fun routingBudget() {
        val nodes = mutableMapOf<MicroCoord,MicroCell>()
        repeat(2) { row ->
            nodes[MicroCoord.of(0,0,row*4)] = MicroCell(BRASS_PUMP.word(E)).apply { water = 80; power = 15 }
            nodes[MicroCoord.of(1,0,row*4)] = MicroCell(FLUID_PORT.word(E) or MicroPartDef.MODE)
        }
        val solver = MicroNetworkSolver(nodes, routeBudget = 256)
        check(solver.intakeRequests(0).isEmpty())
        check(solver.step(0).deferred && nodes.values.all { it.water == 80 || it.water == 0 })
        check(!solver.step(1).deferred && nodes.values.sumOf { it.flow } == 50)
    }

    private fun bucketSurface() {
        for (angle in -110..0) for (amount in 1..10) {
            val (a,b) = MicroBucketSurface.chord(angle.toDouble(),amount*.1)!!
            val rad = Math.toRadians(angle.toDouble())
            check(abs((a.y-b.y)*cos(rad)-(a.z-b.z)*sin(rad)) < 1e-8)
            check(listOf(a,b).all { it.y in 4.279..12.721 && it.z in 4.279..11.721 })
        }
    }

    private fun bench() {
        val nodes = ShowcaseCircuit.bench.mapIndexed { i,w -> MicroCoord.of(i,1,1) to MicroCell(w) }.toMap()
        val inlet = nodes.values.first(); val outlet = nodes.values.last()
        nodes.values.single { it.part == BRASS_PUMP }.power = 15
        check(nodes.keys.first().aligned(inlet.face) && nodes.keys.last().aligned(outlet.face))
        val solver = MicroNetworkSolver(nodes)
        var supply = 2000; var collector = 0
        repeat(200) { step ->
            val push = minOf(50,supply,1000-inlet.water)
            inlet.water += push; supply -= push
            if (step > 60) { collector += outlet.water; outlet.water = 0 }
            check(solver.step(step.toLong()).loss == 0)
            check(collector+supply+nodes.values.sumOf { it.water } == 2000)
        }
        check(collector == 2000)
    }

    private fun circuit(tank: Boolean) {
        val nodes = ShowcaseCircuit.layout.mapValues { MicroCell(it.value) }
        check(nodes.values.map { it.part }.toSet() == setOf(COPPER_PIPE,GLASS_PIPE,BRASS_PUMP,COPPER_VALVE,
            FLUID_PORT,FLUME,FLUME_SPILLWAY,TIPPING_BUCKET,SHOWERHEAD,FOUNTAIN_NOZZLE,SPLASH_WHEEL,RETURN_DRAIN))
        fun single(part: MicroPartDef) = nodes.values.single { it.part == part }
        val port = single(FLUID_PORT)
        val pump = single(BRASS_PUMP).apply { power = 15 }
        val bucket = single(TIPPING_BUCKET)
        val wheel = single(SPLASH_WHEEL)
        val solver = MicroNetworkSolver(nodes)
        port.water = if (tank) 0 else 1000
        var reserve = if (tank) 2000 else 0
        val initial = reserve + port.water
        var dumped = 0
        var spun = false
        repeat(if (tank) 1000 else 10_000) { step ->
            if (step < 350 && tank) {
                val demand = solver.intakeRequests(step.toLong()).values.sum()
                val simulated = minOf(demand,reserve)
                val actual = maxOf(0,simulated - step%3)
                port.water += actual; reserve -= actual
            }
            val result = solver.step(step.toLong())
            check(result.loss == 0 && nodes.values.sumOf { it.water }+reserve == initial) { "lost water on step $step: $result" }
            check(nodes.values.all { it.water in 0..it.part.capacity })
            check(pump.flow <= 25)
            if (bucket.flow > 0) dumped += bucket.flow
            if (wheel.speed < 0) spun = true
        }
        check(dumped >= 1500 && spun && bucket.throughput == dumped.toLong()) { "dumped=$dumped, spun=$spun" }
        check(single(RETURN_DRAIN).throughput > 1500 && nodes.values.sumOf { it.spilled } == 0L)
        check(single(SHOWERHEAD).throughput > 0 && single(FOUNTAIN_NOZZLE).throughput > 0)
        println("Circuit: dumped=$dumped mB; total=$initial mB, tank=$reserve mB, difference=0")
    }
}
