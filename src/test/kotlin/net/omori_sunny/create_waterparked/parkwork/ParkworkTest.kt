package net.omori_sunny.create_waterparked.parkwork

import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.content.parkwork.WorkKind.*

/** No world bootstrap. Run on a JVM with just the Kotlin standard library. */
object ParkworkTest {
    private fun fountains() {
        for (size in WorkSize.entries) {
            val spec = WorkSpec(FOUNTAIN_NOZZLE,size)
            check(spec.jets.first().dz == -1.25*size.span)
            check(spec.verticalJets.size == spec.jets.size)
            for ((i,arc) in spec.jets.withIndex()) {
                val jet = spec.verticalJets[i]
                check(jet == arc.copy(dx=0.0,dz=0.0) && jet.straightUp && !arc.vertical)
                check(jet.end == jet.dy*.5) { "${spec.id}: straight jet continued through the nozzle" }
                check(jet.height(jet.end) == jet.y+jet.dy*jet.dy*.25)
                // Repeatedly lower and raise a ceiling: choose the rising root even at the apex.
                for (k in 0..100) {
                    val t = jet.end*k/100.0
                    val hit = jet.verticalHitTime(jet.height(t))
                    check(hit.isFinite() && kotlin.math.abs(hit-t) < 1e-9)
                    check(jet.x + jet.dx*hit == arc.x && jet.z + jet.dz*hit == arc.z)
                }
            }
            val tank = WorkCycle(spec)
            tank.fill(spec.capacity,true)
            var fired = 0
            while (tank.water > 0) {
                val amount = tank.tick()
                check(amount in 1..spec.rate)
                fired += spec.verticalJets.indices.sumOf { portion(amount,it,spec.verticalJets.size) }
                check(tank.water + fired == spec.capacity)
            }
            check(fired == spec.capacity && tank.tick() == 0)
        }
    }

    private fun bucketMotion() {
        for (capacity in listOf(500,2000,8000,18000)) {
            val half = capacity/2
            check(BucketMotion.threshold(capacity) == half)
            check(BucketMotion.percent(0,capacity) == 0 && BucketMotion.percent(half/2,capacity) == 50)
            check(BucketMotion.percent(half-1,capacity) == 99)
            check(BucketMotion.percent(half,capacity) == 100 && BucketMotion.percent(capacity,capacity) == 100)
            check(BucketMotion.percent(half,capacity,Phase.TIP) == 100)
            check(BucketMotion.percent(1,capacity,Phase.DUMP) == 100)
            check(BucketMotion.percent(0,capacity,Phase.RETURN) == null)
        }
        val samples = (0..1000).map { BucketMotion.bounce(it/1000.0) }
        check(samples.first() == 0.0 && samples.last() == 1.0 && samples.all { it in 0.0..1.0 })
        check(BucketMotion.bounce(-1.0) == 0.0 && BucketMotion.bounce(1.5) == 1.0)
        val firstStop = samples.indexOf(1.0)
        check(firstStop in 600..800 && samples.drop(firstStop).min() in .92.. .98)
        check(samples.zipWithNext().count { (a,b) -> a == 1.0 && b < a } == 1)
        check(samples.zipWithNext().all { (a,b) -> kotlin.math.abs(a-b) < .003 })
        for (n in listOf(6,8,10,12,14,15,18,21)) {
            val steps=(0..n*16).map { BucketMotion.bounce(it/(n*16.0)) }
            val slopes=steps.zipWithNext().map { (a,b) -> b.compareTo(a) }.filter { it!=0 }
            check(slopes.zipWithNext().count { (a,b) -> a!=b } == 2) { "expected one rebound in $n ticks" }
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        fountains()
        bucketMotion()
        val total = (7 + WaterFixture.entries.size)*3
        check(WorkSpec.all.size == total && WorkSpec.all.map { it.id }.distinct().size == total)
        FixtureHydraulicsTest.run()
        for (spec in WorkSpec.all) {
            val n = spec.size.span
            val layout = spec.cells
            check(layout.first() == Cell(0,0,0))
            check(layout.all { Cell.decode(it.index) == it })
            check(layout.map { it.index }.distinct().size == layout.size)
            check(layout.count { it.y == 0 } == if (spec.kind == FLUME) n*n else if (n == 1) 1 else 9)
            val pixels = mutableSetOf<Pair<Int,Int>>()
            for (cell in layout) {
                check(cell + cell.back == Cell(0,0,0))
                val box = spec.bounds(cell)
                check(box.all { it in 0..16 })
                if (cell.y == 0) for (x in box[0] until box[3]) for (z in box[2] until box[5]) {
                    check(pixels.add(x + 16*cell.x to z + 16*cell.z))
                }
                val anchor = Cell(123,80,-49)
                val structure = layout.map { anchor+it }.toMutableSet()
                val adjacent = anchor+Cell(3,0,0)
                structure.add(adjacent)
                val recovered = anchor + cell + Cell.decode(cell.index).back
                check(recovered == anchor)
                check(spec.partsAt(recovered).all { structure.remove(it) })
                check(structure == setOf(adjacent))
            }
            check(pixels.size == 256*n*n)
            val start = if (spec.kind == FLUME && n == 2) 0 else 8-8*n
            check(pixels.all { (x,z) -> x in start until start+16*n && z in start until start+16*n })
            check(layout.filter { spec.hasConnection(it) } == if (spec.kind==FLUME_SPILLWAY || spec.kind==FLUME) layout else listOf(Cell.ORIGIN))
            val tank = WorkCycle(spec)
            check(tank.fill(Int.MAX_VALUE,false) == spec.capacity && tank.water == 0)
            check(tank.fill(Int.MAX_VALUE,true) == spec.capacity && tank.fill(1,true) == 0)
            check(tank.take(-1,true) == 0 && tank.take(Int.MAX_VALUE,false) == spec.capacity)
            check(tank.take(Int.MAX_VALUE,true) == spec.capacity && tank.water == 0)
            if (spec.kind == TIPPING_BUCKET) {
                val threshold = listOf(1000,4000,9000)[n-1]
                tank.fill(threshold-1,true)
                repeat(12) { check(tank.tick() == 0 && tank.phase == Phase.FILL) }
                for (initial in listOf(threshold,threshold+93,spec.capacity)) {
                    if (initial == spec.capacity) tank.restore(initial,Phase.FILL.ordinal,0,0)
                    else check(tank.fill(initial-tank.water,true) > 0)
                    var sum = 0
                    repeat(spec.duration(Phase.TIP)+spec.duration(Phase.DUMP)+spec.duration(Phase.RETURN)) {
                        val copy = WorkCycle(spec)
                        copy.restore(tank.water,tank.phase.ordinal,tank.elapsed,tank.rpm)
                        val out = tank.tick()
                        if (it == 0) check(tank.phase == Phase.TIP) { "${spec.id} did not tip at $initial mB" }
                        check(copy.tick() == out && copy.phase == tank.phase && copy.elapsed == tank.elapsed)
                        if (it < spec.duration(Phase.TIP)) check(out == 0)
                        sum += out
                        if (tank.phase != Phase.FILL) check(tank.fill(500,true) == 0)
                        check(tank.water + sum == initial)
                    }
                    check(sum == initial && tank.phase == Phase.FILL && tank.water == 0)
                }
            }
            val paths = spec.jets
            check(paths.size == when (spec.kind) {
                SHOWERHEAD -> listOf(5,9,25)[n-1]
                FOUNTAIN_NOZZLE -> 1 + 4*(n-1)
                RETURN_DRAIN, FLUME -> 0
                BRIDGE_SPOUT, PULSE_GEYSER, BALL_SPOUT, LIFT_PLATFORM, WAVE_MAKER, POLO_GOAL, SWEEPER_JET -> 1
                SWITCH_SPOUT, ROCKING_TROUGH, DIVING_PLATFORM, WHIRLPOOL_JET, WATER_CANNON, BUBBLE_LIFT -> 2
                MOORING_JET -> if (n == 3) 2 else 1
                INDEX_SPRINKLER -> 4
                SPRAY_RING -> 8
                RAFT_ARCH -> n+1
                SURF_PAD -> n
                DRENCH_TANK, TIMED_CURTAIN -> 2*n+1
                TIPPING_BUCKET, SPLASH_WHEEL, FLUME_SPILLWAY -> n*2+1
            })
            if (paths.isNotEmpty()) for (amount in 0..1500) {
                val shares = paths.indices.map { portion(amount,it,paths.size) }
                check(shares.sum() == amount && shares.all { it >= 0 })
            }
            for (jet in paths) {
                if (jet.straightUp) {
                    check((spec.kind == PULSE_GEYSER || spec.kind == BUBBLE_LIFT) && jet.height(jet.end) > jet.y)
                } else {
                    val fall = when (spec.kind) {
                        SWEEPER_JET, WATER_CANNON, MOORING_JET -> 16
                        WHIRLPOOL_JET, POLO_GOAL -> 32
                        else -> 192
                    }
                    check(kotlin.math.abs(jet.height(jet.end)+fall) < 1e-8)
                }
                check(jet.width > 0.0 && jet.end < 32)
                if (spec.kind == SHOWERHEAD) {
                    check(jet.dx == 0.0 && jet.dz == 0.0)
                    for (drop in 0..192) check(kotlin.math.abs(jet.height(jet.fallingTime(-drop.toDouble())) + drop) < 1e-8)
                }
                if (spec.kind == TIPPING_BUCKET) {
                    check(jet.z == -(3*n+1.0) && jet.y in (spec.pivot-3*n-2.0)..(spec.pivot-3*n-1.0))
                }
            }
            if (spec.kind == SPLASH_WHEEL) {
                tank.fill(spec.capacity,true)
                repeat(10) { tank.tick() }
                check(tank.rpm > 0)
                repeat(400) { tank.tick() }
                check(tank.rpm == 0)
            }
            if (spec.kind == RETURN_DRAIN) {
                tank.fill(999,true)
                repeat(100) { check(tank.tick() == 0) }
                check(tank.water == 999)
            }
        }
        for (kind in WorkKind.entries) check(WorkSpec.all.filter { it.kind == kind }
            .zipWithNext().all { (a,b) -> b.capacity > a.capacity })
        for (size in WorkSize.entries) {
            val bucket = WorkCycle(WorkSpec(TIPPING_BUCKET,size))
            val wheel = WorkCycle(WorkSpec(SPLASH_WHEEL,size))
            val drain = WorkCycle(WorkSpec(RETURN_DRAIN,size))
            val initial = bucket.spec.capacity
            bucket.fill(initial,true)
            var loss = 0
            var captured = 0
            repeat(2000) {
                val dump = bucket.tick()
                val jets = bucket.spec.jets
                for (i in jets.indices) {
                    val volume = portion(dump,i,jets.size)
                    loss += volume-wheel.fill(volume,true)
                }
                val out = wheel.tick()
                val returned = drain.fill(out,true)
                captured += returned
                loss += out-returned
                check(drain.tick() == 0)
                val demand = bucket.fill(97,false)
                val pumped = drain.take(demand,true)
                check(bucket.fill(pumped,true) == pumped)
                check(bucket.water+wheel.water+drain.water+loss == initial)
            }
            check(captured > 0)
        }
        println("PASS: $total specs, clipped footprints, proxy teardown, central and distributed ports, save/reload, rotation, 6000 closed-loop ticks")
    }
}
