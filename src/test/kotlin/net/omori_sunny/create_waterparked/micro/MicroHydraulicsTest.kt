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
        pathChanges()
        pathRecycling()
        fountainMeters()
        emitterRotation()
        portRoutes()
        slideReturn()
        creative()
        arbitraryFluidFalls()
        stepLedgers()
        storage()
        pressure()
        branchAndBlockage()
        routingBudget()
        lastBucketPacket(350, -1)
        lastBucketPacket(250, 2) // A different slot sent an urgent update two ticks before emptying.
        bucketCycle(1)
        bucketCycle(25)
        bucketAtFloor()
        waterContacts()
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

    /** A warm tracer must perform exactly the same live probes as a fresh one. */
    private fun pathChanges() {
        val random = Random(2815)
        val origin = MicroCoord.of(-31,9,42)
        for (part in listOf(FOUNTAIN_NOZZLE,SHOWERHEAD,FLUME,FLUME_SPILLWAY,TIPPING_BUCKET,SPLASH_WHEEL)) {
            val source = MicroCell(part.word(E))
            val cells = mutableMapOf(origin to source)
            val probes = ArrayList<Pair<MicroPoint,MicroPoint>>()
            var blocked = 0
            var unloaded = false
            val probe = MicroFallTracer.Probe { a,b ->
                probes.add(a to b)
                if (probes.size != blocked) b else if (unloaded) null else a.lerp(b,.4)
            }
            val tracer = MicroFallTracer(cells,MicroFallTracer.CellProbe { a,b,cell ->
                check(cell == b.cell())
                probe.clip(a,b)
            })
            repeat(80) { step ->
                if (step%8 == 0) {
                    val direction = MicroFace.entries[random.nextInt(if (part == FOUNTAIN_NOZZLE) 5 else 4)]
                    source.word = part.word(direction) or if (part == SHOWERHEAD && step%16 == 0) MicroPartDef.SLANT else 0
                }
                val receiver = origin.next(source.face)
                if (step%3 == 0) cells[receiver] = MicroCell(RETURN_DRAIN.word(S)) else cells.remove(receiver)
                blocked = random.nextInt(0,40)
                unloaded = step%2 == 0
                val pressure = step/4
                probes.clear()
                val expected = MicroFallTracer(cells,probe).traceFall(origin,source,pressure)
                val visits = probes.toList()
                probes.clear()
                check(tracer.traceFall(origin,source,pressure) == expected && probes == visits)
            }
        }
    }

    /** A rotation can defer a paid fountain by one step. Keep its immutable path for
     * that turn, but release old paths after two missed turns or a dry step. */
    private fun pathRecycling() {
        val cells = buildMap {
            for (z in listOf(-12,12)) {
                put(MicroCoord.of(-1,0,z),MicroCell(CREATIVE_PUMP.word(U)).apply { selected = PlainWater })
                put(MicroCoord.of(-1,1,z),MicroCell(FOUNTAIN_NOZZLE.word(E)))
            }
        }
        val nozzles = cells.values.filter { it.part == FOUNTAIN_NOZZLE }
        val solver = MicroNetworkSolver(cells)
        var step = 0L
        fun advance(budget: Int): Int {
            val before = cells.values.sumOf { it.water }
            val result = solver.step(step++,budget)
            check(cells.values.sumOf { it.water } == before + result.generated - result.loss)
            return result.sprayed
        }
        fun rotate(): List<MicroPoint> {
            check(advance(1) == 10)
            return nozzles.single { it.flow > 0 }.path
        }
        check(advance(1) == 0)
        val first = rotate()
        val second = rotate()
        check(first != second && rotate() === first && rotate() === second)
        repeat(2) { check(advance(0) == 0) }
        val fresh = rotate()
        check(fresh == first && fresh !== first)
        for (c in nozzles) c.water = 0
        check(advance(4) == 0) // pumps refill their nozzles for the next step
        check(advance(4) == 20)
        val resumed = nozzles.single { it.path == first }.path
        check(resumed !== fresh)
    }

    /** Skipping pipes must preserve the cursor through a mode change, a missed
     * budget, an unloaded probe and the wrap from the last emitter to the first. */
    private fun emitterRotation() {
        val cells = linkedMapOf<MicroCoord,MicroCell>()
        fun add(x: Int,part: MicroPartDef,amount: Int) = MicroCell(part.word(E)).also {
            cells[MicroCoord.of(x,12,0)] = it
            it.water = amount
        }
        val right = add(54,SHOWERHEAD,60)
        val bucket = add(36,TIPPING_BUCKET,400).apply { phase = BucketPhase.DUMP; remaining = phase.duration }
        val wheel = add(18,SPLASH_WHEEL,400)
        val flume = add(0,FLUME,100)
        val left = add(-18,SHOWERHEAD,60)
        for (x in -24..60 step 3) cells[MicroCoord.of(x,2,22)] = MicroCell(GLASS_PIPE.word(E))
        var loaded = true
        val solver = MicroNetworkSolver(cells) { _,b -> if (loaded) b else null }
        var step = 0L
        fun advance(paid: MicroCell?, amount: Int, budget: Int = 1) {
            val before = cells.values.sumOf { it.water }
            val result = solver.step(step++,budget)
            check(result.deferred && result.loss == amount && result.sprayed == amount)
            check(cells.values.sumOf { it.water } + amount == before)
            check(cells.values.all { it.flow == if (it === paid) amount else 0 })
        }
        advance(left,10)
        flume.word = flume.word or MicroPartDef.MODE
        advance(wheel,100)
        advance(null,0,0)
        loaded = false
        advance(null,0)
        loaded = true
        advance(right,10)
        advance(left,10)
        advance(flume,50)
        advance(wheel,100)
        check(bucket.remaining == BucketPhase.DUMP.duration)
        advance(bucket,100)
        check(bucket.firstBucketDrain)

        val single = MicroCell(FLUME.word(E)).apply { water = 100 }
        val line = MicroNetworkSolver(mapOf(MicroCoord.of(0,4,0) to single))
        for (open in listOf(false,true,false,true)) {
            single.word = FLUME.word(E) or (if (open) MicroPartDef.MODE else 0)
            val result = line.step(step++)
            check(result.loss == (if (open) 50 else 0) && single.path.isNotEmpty() == open)
        }
    }

    private fun fountainMeters() {
        val origin = MicroCoord.of(1,0,1)
        val pump = MicroCell(CREATIVE_PUMP.word(U)).apply { selected = PlainWater }
        val nozzle = MicroCell(FOUNTAIN_NOZZLE.word(U))
        val cells = mapOf(origin to pump,origin.next(U) to nozzle)
        var blocked = false
        val solver = MicroNetworkSolver(cells) { a,b -> if (blocked && b.y >= 3) a else b }
        for (step in 0L..3L) {
            solver.step(step)
            check(cells.values.all { it.persistedChange })
            check(cells.values.all { it.meterOnly } == (step == 3L))
        }
        val volume = nozzle.water
        val sent = pump.throughput
        blocked = true
        solver.step(4)
        check(!nozzle.meterOnly && nozzle.urgentFlowChange)
        blocked = false
        solver.step(5)
        check(!nozzle.meterOnly && nozzle.urgentFlowChange)
        solver.step(6)
        check(cells.values.all { it.meterOnly } && nozzle.water == volume)
        check(pump.throughput == sent+30 && pump.throughput == nozzle.spilled+volume)
        check(solver.step(7,0).deferred && !nozzle.meterOnly)
    }

    /** The micro_port GameTest circuit, translated across signed chunk
     * boundaries and stepped on both sides of the pump's power transition. */
    private fun slideReturn() {
        for (ox in listOf(-29_999_968,-17,-16,-15,-1,0,15,16,17,8_983_766)) for (parity in 0..1) {
            val oz = if (ox == 8_983_766) -2_374_378 else -ox-9
            val cells = mutableMapOf<MicroCoord,MicroCell>()
            fun put(x: Int, y: Int, z: Int, word: Int) = MicroCell(word).also {
                cells[MicroCoord.of(3*ox+x,y-180,3*oz+z)] = it
            }
            val drain = put(28,3,28,RETURN_DRAIN.word(N)).also { it.water = 371 }
            val port = put(5,10,28,FLUID_PORT.word(E) or MicroPartDef.MODE)
            put(28,3,27,COPPER_PIPE.word(W))
            for (x in 28 downTo 4) put(x,3,26,(if (x == 15) BRASS_PUMP else COPPER_PIPE).word(W))
            for (y in 4..10) put(4,y,26,COPPER_PIPE.word(W))
            for (z in 27..28) put(4,10,z,COPPER_PIPE.word(W))
            val pump = cells.values.single { it.part == BRASS_PUMP }
            val solver = MicroNetworkSolver(cells)
            var tank = 0
            var returned = 0
            var start = 0
            var stopped = 0L
            for (tick in 1..280) {
                pump.power = if (tick in 128..<156) 0 else 15
                // Allow for a startup 6 ticks longer than a 10-tick grace
                // period. The slide uses 2.5 mB per tick while running.
                if (tank > 0 && start == 0) start = tick+17
                if (start in 1..tick) {
                    val n = minOf(tank,2+(tick-start)%2)
                    tank -= n
                    returned += n
                    drain.water += n
                }
                if (tick%2 == parity) {
                    val out = minOf(50,port.water)
                    port.water -= out
                    tank += out
                    val step = solver.step(tick/2L)
                    check(step.loss == 0 && step.generated == 0)
                }
                check(tank+cells.values.sumOf { it.water } == 371)
                if (tick == 128) stopped = pump.throughput
                if (tick in 129..<156) check(pump.throughput == stopped)
            }
            check(returned > 371 && pump.throughput > stopped && tank > 0)
        }
    }

    private fun portRoutes() {
        val pump = MicroCell(CREATIVE_PUMP.word(E)).apply { selected = PlainWater }
        val valve = MicroCell(COPPER_VALVE.word(E))
        val outlet = MicroCell(FLUID_PORT.word(E) or MicroPartDef.MODE)
        val cells = listOf(pump,valve,outlet).mapIndexed { i,c -> MicroCoord.of(i+1,0,0) to c }.toMap()
        val solver = MicroNetworkSolver(cells)
        val hosts = cells.keys.map { it.host }.toSet()
        check(hosts.size == 2)
        repeat(4) { solver.step(it.toLong()) }
        check(outlet.creativeFeed && outlet.feedHosts == hosts)
        valve.power = 1
        solver.step(4)
        check(!outlet.creativeFeed && outlet.feedHosts.isEmpty())
        valve.power = 0
        solver.step(5)
        check(outlet.creativeFeed && outlet.feedHosts == hosts)
        pump.selected = object : FluidKey {}
        solver.step(6)
        check(!outlet.creativeFeed && outlet.feedHosts.isEmpty())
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

    private fun stepLedgers() {
        data class Dye(val tint: Int) : FluidKey
        val order = listOf(Dye(2),Dye(2),Dye(1),Dye(2),Dye(3),Dye(1))
        for (size in listOf(2,4,6)) {
            val colors = order.take(size)
            val counts = colors.groupingBy { it }.eachCount()
            val cells = buildMap {
                for ((i,key) in colors.withIndex()) {
                    val p = MicroCoord.of(3*i,9,0)
                    put(p,MicroCell(CREATIVE_PUMP.word(U)).apply { selected = key })
                    put(p.next(U),MicroCell(FOUNTAIN_NOZZLE.word(U)))
                }
            }
            val solver = MicroNetworkSolver(cells)
            val first = solver.step(0)
            check(first.lostByFluid.isEmpty() && first.generated == 50*size)
            check(first.generatedByFluid.keys.toList() == colors.distinct())
            check(first.generatedByFluid.keys.first() === colors.first())
            val second = solver.step(1)
            check(second.lostByFluid == counts.mapValues { it.value*10 })
            for (c in cells.values) if (c.part == CREATIVE_PUMP) c.selected = null
            check(solver.step(2).generatedByFluid.isEmpty())
            // A result returned to a caller must not change as later steps run.
            check(first.generatedByFluid == counts.mapValues { it.value*50 })
            check(second.lostByFluid.values.sum() == second.loss)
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
        check(g.parts().isEmpty() && g.water().isEmpty() && g.aux().isEmpty())
        repeat(27) { check(g.put(it, COPPER_PIPE.word(N))) }
        check(g.parts().contentEquals(IntArray(27) { COPPER_PIPE.word(N) }))
        check(g.water().contentEquals(IntArray(27)) && g.aux().contentEquals(IntArray(108)))
        check(!g.put(26, FLUME.word(E)) && g.occupied.countOneBits() == 27)
        val random = Random(33)
        repeat(2000) {
            val i = random.nextInt(27)
            if (random.nextBoolean()) g.remove(i) else g.put(i, MicroPartDef.entries.random(random).word(N))
            val loaded = MicroGrid.restore(g.occupied, g.parts(), g.water(), g.aux())!!
            check(g.parts().contentEquals(loaded.parts()))
        }
        // The arrays describe occupied slots, regardless of insertion order.
        val mixed = MicroGrid()
        check(mixed.put(26,SPLASH_WHEEL.word(E)))
        check(mixed.put(5,TIPPING_BUCKET.word(S)))
        check(mixed.put(0,BRASS_PUMP.word(N)))
        mixed[26]!!.apply { water = 12; speed = -35672 }
        mixed[5]!!.apply { water = 357; phase = BucketPhase.DUMP; remaining = 8 }
        mixed[0]!!.apply { water = 90; manual = 173 }
        val parts = mixed.parts()
        val water = mixed.water()
        val aux = mixed.aux()
        check(parts.contentEquals(intArrayOf(BRASS_PUMP.word(N),TIPPING_BUCKET.word(S),SPLASH_WHEEL.word(E))))
        check(water.contentEquals(intArrayOf(90,357,12)))
        check(aux.contentEquals(intArrayOf(0,0,0,173, BucketPhase.DUMP.ordinal,8,0,0, 0,0,-35672,0)))
        val restored = checkNotNull(MicroGrid.restore(mixed.occupied,parts,water,aux))
        parts.fill(0); water.fill(0); aux.fill(0)
        check(restored[5]!!.water == 357 && restored[26]!!.speed == -35672)
        check(mixed[0]!!.manual == 173 && mixed[26]!!.word == SPLASH_WHEEL.word(E))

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

    private fun waterContacts() {
        val cell = MicroCoord.at(0,0,0,0)
        val b = MicroPoint(.01,2.5,.5)
        val side = MicroPoint(-.1,2.7,.5)
        val submerged = b.copy(y=2.4)
        // An earlier water surface in a neighbouring host is not a hit here.
        check(MicroFallTracer.stopAtWater(side,b,cell,2.6) === side)
        check(MicroFallTracer.stopAtWater(submerged,b,cell,2.6) === submerged)
        val edge = MicroFallTracer.stopAtWater(b.copy(y=2.7),b,cell,b.y)
        check(edge != b && edge.y-b.y in .0..1e-9)
        var count = 0
        for (site in listOf(-29999980,0,29999980)) for (y in listOf(-60,0,64,319)) {
            val level = (y-1+(8f/9f).toDouble())*3
            for (i in 0..26) for (face in listOf(N,E,S,W)) {
                val origin = MicroCoord.at(site,y,-site,i)
                val source = MicroCell(BALL_SPOUT.word(face))
                val tracer = MicroFallTracer(mapOf(origin to source)) { from,to ->
                    val at = to.cell()
                    if (at.by == y-1 && to.y <= level) MicroFallTracer.stopAtWater(from,to,at,level) else to
                }
                val hit = checkNotNull(tracer.traceFall(origin,source,0)).path.last()
                check(abs(hit.y-level) < 1e-9)
                check(hit.cell().bx == site+face.dx && hit.cell().bz == -site+face.dz)
                count++
            }
        }
        println("PASS: $count water surface contacts including negative heights and border coordinates")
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
        val amounts = intArrayOf(1,50,100,150,200,250,300,350,400,450,499,500)
        for (angle in -110..0) {
            val degrees = angle.toDouble()
            check(MicroBucketSurface.chord(degrees,0.0) == null)
            val rad = Math.toRadians(degrees)
            var previous = Double.NEGATIVE_INFINITY
            for (amount in amounts) {
                val (a,b) = MicroBucketSurface.chord(degrees,amount/500.0)!!
                check(a != b && listOf(a,b).all { it.y in 4.279..12.721 && it.z in 4.279..11.721 })
                val height = a.y*cos(rad)-a.z*sin(rad)
                check(abs(height-(b.y*cos(rad)-b.z*sin(rad))) < 1e-8)
                check(height > previous)
                previous = height
            }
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
