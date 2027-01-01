package net.omori_sunny.create_waterparked.client.particle

import net.omori_sunny.create_waterparked.client.particle.slide.*
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/** Deterministic tick traces. Count occupied ticks, not just the number of requests. */
internal object SlideFlowFxTest {
    fun run() {
        val rim = trace { c, t -> c.emit(817L, t, SplashMotion.edgeRate(14.0, 6.0), 2.0, 40.0) }
        check(rim.occupied >= 60 && rim.gap <= 1) { "Fast open rim, 120 ticks: $rim" }
        val intake = stream(17, SplashMotion.intakeRate(.75, 1.5))
        val bend = stream(32, SplashMotion.bendRate(.8, .55))
        val lip = stream(41, SplashMotion.lipRate(.85))
        val pool = stream(63, SplashMotion.landingRate(1.25))
        for (s in listOf(intake, bend, lip, pool)) check(s.gap <= 1 && s.peak <= 2) { "$s" }
        check(pool.occupied == 120 && pool.total in 121..240)
        check(stream(63, SplashMotion.landingRate(.55)).total < pool.total)
        check(stream(63, SplashMotion.landingRate(1.25), 20.0).total in pool.total/2-1..pool.total/2+1)
        check(stream(63, 1.0, 64.0).total == 0 && stream(63, 100.0, rate = 5.0).total == 30)
        check(stream(63, 1.0, density = 0.0).total == 0)
        val clock = FxPhases()
        val batches = IntArray(60)
        repeat(60) { t -> repeat(16) { id -> batches[t] += clock.emit(id.toLong(), t.toLong(), .125, 2.0, 40.0) } }
        check(batches.sum() == 240 && batches.max() < 9 && batches.min() > 0)
        check(SplashMotion.landingLayer(0) == SlideFxPool.RING && SplashMotion.landingLayer(1) == SlideFxPool.CROWN)
        check((0..15).map { SplashMotion.landingLayer(it) }.toSet().size == 5)
        println("120 ticks: rim=$rim intake=$intake bend=$bend lip=$lip landing=$pool")
        pulses(); fusion(); geometry(); flight()
        redirected(); collidingEdges(); airCoverage(); clockCorrections(); scatter()
    }

    private fun scatter() = with(SplashMotion) {
        val samples = 0 until 128
        val id = 41L
        val lip = samples.map { strandSide(it,id,lip=true) }
        val air = samples.map { strandAlong(it,.79664,id) }
        val pool = samples.map { landingSide(it,id) }
        println("128 births: distinct lip=${lip.toSet().size} air=${air.toSet().size} pool=${pool.toSet().size}")
        check(lip.toSet().size == 128 && air.toSet().size == 128)
        check(pool.toSet().size == 120) // eight crowns intentionally share a ring's contact
        check(lip.zipWithNext().all { (a,b) -> abs(a-b) >= .08 })
        check(air.zipWithNext().all { (a,b) -> abs(a-b) > .20 })
        check(air.zip(air.drop(13)).all { (a,b) -> abs(a-b)*13 > .04 })
        check(pool.all { it in .05.. .95 } && pool.max()-pool.min() > .84)
        for (i in 1 until pool.size) {
            if (i and 15 == 1) check(pool[i] == pool[i-1]) else check(abs(pool[i]-pool[i-1]) > .06)
        }
        for (length in listOf(.001,.03,2.0,12.0)) {
            val end = 4+length
            val rim = samples.map { edgeArc(4.0,end,id,it) }
            check(rim.all { it in 4.0..<end } && rim.toSet().size == samples.count())
            check(rim.zipWithNext().all { (a,b) -> abs(a-b) > .35*length })
            for (peak in listOf(4.0,(4+end)*.5,end)) {
                val bend = samples.map { bendArc(4.0,end,peak,id,it) }
                check(bend.all { it in 4.0..<end && abs(it-peak) <= .82 } && bend.toSet().size == 128)
                check(bend.zipWithNext().all { (a,b) -> abs(a-b) > .35*minOf(.82,length*.25) })
            }
            for (i in samples) {
                val a = intakeArc(4.0,end,1,id,i); val b = intakeArc(4.0,end,-1,id,i)
                check(a in 4.0..<end && b in 4.0..<end && a < b && abs((a-4)-(end-b)) < 1e-12)
                check(abs(a-intakeArc(4.0,end,1,id,i+1)) > .34*minOf(.36,length*.45))
            }
        }
        val p = SplashCoordinates()
        for (i in samples) {
            check(across(id,i) != across(id+1,i) && along(id,i) != along(id+1,i))
            check(rimSide(.0,id,i) in .0.. .045 && rimSide(1.0,id,i) in .955..1.0)
            check(rimScale(id,i,false) in .34.. .55 && rimScale(id,i,true) in .43.. .64)
            check(rimLayer(i/127.0) == if (i/127.0 < .18) SlideFxPool.FIZZ else SlideFxPool.SKIM)
            if (strandSide(i,id) == .0 || strandSide(i,id) == 1.0) {
                check(strandLayer(i,true) != SlideFxPool.SHEET && strandLayer(i,false) != SlideFxPool.SHEET)
                check(strandScale(1.0,i) == .72)
            }
            // Vertical fall and wall hit: stay in the face, including the degenerate tangent case.
            for (wall in listOf(true,false)) {
                val nx = if (wall) 1.0 else .0
                p.sheet(1.0,2.0,3.0,.0,-14.0,.0,nx,1-nx,.0)
                p.scatter(1.0,2.0,3.0,id,i,1.0) { true }
                val x = p.x; val y = p.y; val z = p.z
                check(if (wall) x == 1.0 else y == 2.0)
                check(hypot(hypot(x-1,y-2),z-3) < .213)
                p.scatter(1.0,2.0,3.0,id,i+1,1.0) { true }
                check(hypot(hypot(p.x-x,p.y-y),p.z-z) > .16)
                p.scatter(1.0,2.0,3.0,id,i,1.0) { true }
                check(p.x == x && p.y == y && p.z == z)
                p.scatter(1.0,2.0,3.0,id,i,1.0) { false }
                check(p.x == 1.0 && p.y == 2.0 && p.z == 3.0)
            }
        }
    }

    private fun clockCorrections() {
        val clock = FxClock()
        val lane = FxStreams<Int>({ a,b -> a==b }) { _,_ -> true }
        val phases = FxPhases()
        for (i in 0L until 120L) {
            val now = 1206+i - if (i==26L || i==58L || i==90L) 2L else 0L
            check(!clock.discontinuity(now) && clock.advance(now))
            check(!clock.advance(now) && clock.tick==1206+i)
            if (i%6==0L) check(lane.offer(1,clock.tick,1206+i,1)==(i!=0L))
            if (i>=6) check(lane.lanes.sumOf { it.gain(clock.tick) }==1.0)
            check(phases.emit(1,clock.tick,1.0,1.0,40.0)==1 && phases.first==(i==0L))
        }
        check(clock.discontinuity(1300) && clock.discontinuity(1400))
        // Packets and the post-tick callback all observe the same correction.
        // Only the first callback should drain old requests. The new impact
        // must survive until that tick and the existing batch must stay live.
        var serverTime = clock.tick
        for (jump in longArrayOf(9, 20, -4, 80, -240, 1000)) {
            val before = clock.tick
            val now = serverTime + jump
            check(clock.resync(now))
            lane.clear()
            check(!lane.offer(1, before, now, 1))
            check(!clock.resync(now) && !clock.resync(now+1))
            check(lane.lanes.single { it.sample != null }.stamp == now)
            check(clock.advance(now) && clock.tick == before+1)
            check(!clock.advance(now))
            check(!clock.resync(now-3) && !clock.resync(now+8))
            serverTime = now
        }
        clock.clear(); check(!clock.discontinuity(4) && clock.advance(4) && clock.tick==4L)
        println("Clock: 3 rewinds and recoveries, duplicate calls, discontinuities and clear OK")
    }

    private data class Trace(val occupied: Int, val gap: Int, val peak: Int, val total: Int)

    private fun stream(id: Long, amount: Double, distance: Double = 4.0, density: Double = 2.0, rate: Double = 40.0) =
        trace { c, t -> c.emit(id, t, amount, density, rate, distance) }

    private fun trace(emit: (FxPhases, Long) -> Int): Trace {
        val clock = FxPhases()
        var occupied = 0; var gap = 0; var longest = 0; var peak = 0; var total = 0
        repeat(120) {
            val n = emit(clock, it.toLong())
            if (n == 0) gap++ else { occupied++; gap = 0 }
            longest = maxOf(longest, gap); peak = maxOf(peak, n); total += n
        }
        return Trace(occupied, longest, peak, total)
    }

    private fun pulses() {
        val events = FxStreams<Double>({ _, _ -> true }) { a, b -> abs(a - b) < .18 }
        fun strength(t: Long) = events.lanes.sumOf { it.gain(t) }
        check(!events.offer(10, 0, 0, .25))
        // A moved contact is not corroboration, even with the same strip ID.
        check(!events.offer(10, 1, 1, .75))
        for (t in 1L..16L) check(strength(t) == .0)
        check(!events.offer(10, 20, 20, .25))
        check(events.offer(10, 26, 26, .26) && strength(26) == 1.0)
        check(events.offer(10, 27, 25, .25) && events.offer(10, 27, 26, .25))
        check(strength(32) == 1.0 && strength(33) in .01.. .99)
        check(strength(36) == .0 && strength(42) == .0 && events.lanes.all { it.sample == null })
        check(!events.offer(10, 50, 50, .25) && events.offer(10, 62, 62, .25))
        check(strength(73) == 1.0 && strength(78) == .0)
        events.clear()
        val packets = intArrayOf(0, 2, 1, 0, 1)
        var first = 0
        val waterfall = trace { c, t ->
            val stamp = t / 6 * 6
            if (t == stamp + packets[(stamp / 6).toInt() % packets.size] && !events.offer(99, t, stamp, .5)) first++
            c.emit(12, t, strength(t) * SplashMotion.landingRate(1.2), 2.0, 40.0)
        }
        check(first == 1 && waterfall.occupied >= 105 && waterfall.peak <= 2) { "$first, $waterfall" }
        events.clear(); check(strength(120) == .0 && events.lanes.all { it.sample == null })
        println("6-tick waterfall with jitter: $waterfall; first contacts=$first")
    }

    private fun redirected() {
        data class Hit(val space: String, val source: Long, val kind: String = "pool", val x: Double = .25,
                       val normal: Int = 1, val fluid: String = "water")
        val events = FxStreams<Hit>({ a,b -> a.space == b.space && a.source == b.source }) { a,b ->
            a.kind == b.kind && abs(a.x-b.x) < .18 && a.normal == b.normal && a.fluid == b.fluid
        }
        fun gain(hit: Hit, tick: Long) = events.lanes.sumOf { if (it.sample == hit) it.gain(tick) else .0 }
        val pool = Hit("Aa",7); val other = pool.copy(space="BB"); val third = pool.copy(source=8)
        check(pool.hashCode() == other.hashCode())
        for (next in listOf(pool.copy(kind="wall"),pool.copy(x=.75),pool.copy(normal=2),pool.copy(fluid="dyed"))) {
            for (emit in listOf(true,false)) {
                events.clear()
                val sources = listOf(pool,other,third)
                for (src in sources) check(!events.offer(10,0,0,src))
                for (src in sources) check(events.offer(10,6,6,src) && gain(src,6) == 1.0)
                check(events.offer(10,12,12,next,emit=emit) == !emit)
                check(gain(pool,12) == .0 && gain(next,12) == .0)
                check(gain(other,12) == 1.0 && gain(third,12) == 1.0)
                check(events.offer(10,13,11,pool) && events.offer(10,14,12,next))
                check(gain(pool,14) == .0 && gain(next,14) == .0)
                check(events.offer(10,18,18,next,emit=false) && gain(next,19) == 1.0)
                check(events.offer(10,20,15,pool) && gain(next,20) == 1.0)
                // A distinct simultaneous one-shot can appear, but cannot change a lease.
                check(!events.offer(10,20,18,pool) && gain(next,20) == 1.0)
                check(!events.offer(10,21,21,pool,continuous=false) && gain(next,21) == .0)
                check(!events.offer(10,22,22,pool) && gain(pool,22) == .0)
            }
        }
        events.clear()
        check(events.offer(10,0,0,pool,emit=false) && events.lanes.all { it.sample == null })
        repeat(9) { check(!events.offer(10,1,1,pool.copy(source=it.toLong()))) }
        check(events.lanes.count { it.sample != null } == 8)
        println("redirect: 4 contact changes, normal + skipped ticks, late samples and colliding sources OK")
    }

    private fun collidingEdges() {
        fun pos(x: Int, z: Int) = (x.toLong() shl 38) or (z.toLong() shl 12) or 128L
        fun old(a: Long, b: Long) = ((93*31 + a.hashCode())*31 + b.hashCode())*31 + 4
        val a = pos(0,0); val b = pos(32,10); val c = pos(1,0); val d = pos(1,10)
        check(old(a,b) == old(c,d))
        val space = FxKeys.world(7,"mod","an")
        check("an".hashCode() == "c0".hashCode() && space != FxKeys.world(7,"mod","c0"))
        val e = FxKeys.edge(space,a,b,4)
        check(e == FxKeys.edge(space,b,a,4) && e != FxKeys.edge(space,a,b,5))
        check(e != FxKeys.edge(FxKeys.world(8,"mod","an"),a,b,4))
        check(FxKeys.channel(e,17,0) != FxKeys.channel(e,17,0.inv()))
        for (index in listOf(0,0.inv())) {
            val first = FxKeys.channel(e,17,index); val second = FxKeys.channel(FxKeys.edge(space,c,d,4),17,index)
            val phases = FxPhases()
            var left = 0; var right = 0
            for (t in 0L..119L) {
                left += phases.emit(first,t,1.0,1.0,40.0)
                right += phases.emit(second,t,1.0,1.0,40.0)
            }
            check(left == 120 && right == 120) { "colliding edges=$left/$right" }
            println("collision fixture index=$index: $left/$right")
        }
    }

    private data class AirTrace(val live: Int, val born: Int, val gap: Int, val particles: Int)

    private fun airCoverage() {
        val bands = Array(3) { IntArray(3) }
        repeat(78) { ordinal ->
            val u = SplashMotion.strandAlong(ordinal,1.0)
            val side = SplashMotion.strandSide(ordinal)
            val skin = when { side == .0 -> 0; side == 1.0 -> 1; SplashMotion.strandBottom(ordinal) -> 2; else -> return@repeat }
            bands[skin][(u*3).toInt()]++
        }
        for (skin in bands) check(skin.min() >= 3 && skin.max() <= 2*skin.min())
        for (id in listOf(41L,197L,818L)) {
            val air = airTrace(id)
            println("middle $id=$air")
            check(air.live == 120 && air.born >= 50 && air.gap <= 2 && air.particles in 180..192) { "$air" }
            for (u in listOf(.35,.45,.65,.75)) check(airTrace(id,u).live >= 116)
        }
        val short = SplashMotion.breakupRate(22.0,-9.0)*sqrt(1.76)
        check(SplashMotion.strandRate(22.0,-9.0,1.76,6.0,4.0) == short)
        check(SplashMotion.strandRate(22.0,-9.0,1.76,13.0,24.0) == short)
        check(SplashMotion.strandLimit(listOf(.0,.09),{ it },{ it*20 }) == .0)
    }

    /** Scene 13: 13.005 blocks of flight, 1.65-block probe at swept row 8. Include both the
     * lateral edge offset and actual peel motion; the lip and the impact cannot mask a hole. */
    private fun airTrace(id: Long, probe: Double? = null): AirTrace {
        val vx = 20.7875; val end = .56191; val width = 1.76
        val rows = mutableListOf(.0 to .0)
        while (rows.last().first < end) {
            val (a,d) = rows.last()
            val b = minOf(end,a+.9/hypot(vx,32*a))
            rows += b to d+hypot((b-a)*vx,16*(b*b-a*a))
        }
        val length = rows.last().second
        fun time(along: Double): Double {
            val d = along*length
            val k = rows.indexOfFirst { it.second >= d }.coerceAtLeast(1)
            val (a,lo) = rows[k-1]; val (b,hi) = rows[k]
            return a+(b-a)*(d-lo)/(hi-lo)
        }
        val mid = if (probe == null) rows[rows.size/2].first else time(probe)
        val limit = SplashMotion.strandLimit(rows,{ it.first },{ it.second })
        check(limit in .79.. .80 && abs(end-time(limit)-.1) < 1e-8)
        val pool = SlideFxPool(32); val phases = FxPhases()
        val vy = -32*time(.5)
        val amount = SplashMotion.strandRate(hypot(vx,vy),vy,width,length,11.0)
        var live = 0; var born = 0; var gap = 0; var worst = 0; var total = 0
        for (tick in 0L..127L) {
            pool.advance(1)
            val count = phases.emit(id,tick,amount,2.0,40.0,11.0,smooth=true)
            check(count <= 2)
            repeat(count) { k ->
                val seq = phases.ordinal+k
                val along = SplashMotion.strandAlong(seq,limit,id)
                val t = time(along); val left = SplashMotion.remaining(end,t)
                check(left >= 2)
                val side = SplashMotion.strandSide(seq,id)
                val edge = side == .0 || side == 1.0
                val bottom = SplashMotion.strandBottom(seq)
                val i = pool.take()
                pool.life[i] = minOf(left,if (SplashMotion.strandLayer(seq,false) == SlideFxPool.SKIM) 5 else 4)
                pool.x[i] = (t-mid)*vx; pool.y[i] = 16*(mid*mid-t*t) + if (edge) .36 else if (bottom) -.08 else .1
                pool.z[i] = (.5-side)*width
                pool.tx[i] = 1.0; pool.tz[i] = .0; pool.ny[i] = if (bottom) -1.0 else 1.0
                pool.peel(i,vx,-32*t,.0,if (edge) .9*(side*2-1) else .0,.8)
                if (tick >= 8) total++
            }
            if (tick < 8) continue
            var occupied = false; var fresh = false
            for (j in 0 until pool.count) {
                val i = pool.active[j]
                if (pool.x[i]*pool.x[i]+pool.y[i]*pool.y[i]+pool.z[i]*pool.z[i] > 1.65*1.65) continue
                occupied = true; if (pool.age[i] == 0) fresh = true
            }
            if (occupied) live++
            if (fresh) { born++; gap = 0 } else { gap++; worst = maxOf(gap,worst) }
        }
        return AirTrace(live,born,worst,total)
    }

    private fun fusion() {
        val p = SlideFxPool(4)
        val f = SplashFusion(p)
        p.onRelease = SlideFxPool.Release { f.free(it) }
        val a = p.take(); val b = p.take()
        for (i in intArrayOf(a, b)) {
            p.life[i] = 30; p.size[i] = .09; p.y[i] = 2.0; p.z[i] = -.01
            f.tag(i, "Aa", "water", 7)
        }
        fun update(range: Double = 24.0) = f.update(.0, .0, .0, range)
        p.x[a] = -.04; p.x[b] = .04
        update()
        check(f.pairs == 1 && f.mate[a] == b && f.mate[b] == a)
        check(f.blend(a, .0) == .0 && f.blend(a, .5) in .01..<f.blend(a, 1.0))
        val early = f.blend(a, 1.0); update(); val together = f.blend(a, 1.0)
        check(together > early && f.blend(b, .0) == early && p.x[a] == -.04)
        p.x[b] = .21; update(); check(f.blend(a, 1.0) < together)
        p.x[b] = .8; update(); update(); check(f.pairs == 0)
        p.x[b] = .04; p.vx[b] = -.4; p.vx[a] = .4; update(); check(f.pairs == 0)
        p.vx[a] = .0; p.vx[b] = .0
        // Equal hash codes are not equal spaces. Neither runs nor fluid components may leak.
        f.tag(b, "BB", "water", 7); update(); check(f.pairs == 0)
        f.tag(b, "Aa", "dyed", 7); update(); check(f.pairs == 0)
        f.tag(b, "Aa", "water", 8); update(); check(f.pairs == 0)
        f.tag(b, "Aa", "water", 7)
        for (k in intArrayOf(SlideFxPool.RING, SlideFxPool.CROWN, SlideFxPool.MIST)) {
            p.kind[a] = k; p.kind[b] = k; update(); check(f.pairs == 0)
        }
        p.kind[a] = SlideFxPool.BOIL; p.kind[b] = SlideFxPool.SHEET; update(); check(f.pairs == 0)
        p.size[a] = .5; p.size[b] = .5 // actual boil radius, rather than the preceding .09 bead
        p.kind[b] = SlideFxPool.BOIL; p.ny[b] = -1.0; update(); check(f.pairs == 0)
        p.ny[b] = 1.0; p.y[b] += .08; update(); check(f.pairs == 0)
        p.y[b] = p.y[a]; update(); check(f.pairs == 1)
        update(.0); check(f.pairs == 0 && f.mate[a] < 0)
        p.kind[a] = SlideFxPool.SHEET; p.kind[b] = SlideFxPool.SHEET; update(); check(f.pairs == 1)
        p.release(b); check(f.mate[a] < 0 && f.pairs == 0)
        check(p.take() == b); p.kind[b] = SlideFxPool.SHEET; p.size[b] = .09; p.y[b] = 2.0
        update(); check(f.pairs == 0)
        val dense = SlideFxPool(4096); val hash = SplashFusion(dense)
        repeat(4096) {
            val i = dense.take(); dense.size[i] = .12
            hash.tag(i, "same", "water", it.toLong())
        }
        hash.update(.0, .0, .0, 24.0)
        check(hash.pairs == 0 && hash.probes < 4096 * 64) { "Unbounded bucket: ${hash.probes}" }
    }

    private fun geometry() {
        val g = SplashSpecialGeometry()
        check(g.neck(.2, .0, .0, .0, 1.0, .0, .04, .02, false))
        check(g.y.all { it == .0 } && g.x[0] < g.x[2] && abs(g.z[0]) > abs(g.z[2]))
        val x = g.x[2]; val z = g.z[2]
        check(g.neck(.2, .0, .0, .0, 1.0, .0, .04, .02, true))
        check(x == g.x[1] && z == g.z[1] && abs(g.z[0]) < abs(g.z[2]))
        check(!g.neck(.2, .0, .0, 1.0, .0, .0, .04, .02, false))
        val b = SlideSplashBudget()
        b.frame(2, 3); check(b.draw(1) && b.draw(1) && !b.fuse() && b.fused == 0 && b.faces == 2)
        b.frame(2, 4); check(b.draw(1) && b.draw(1) && b.fuse() && !b.fuse() && b.fused == 1 && b.faces == 4)
        b.frame(0, 4); check(!b.fuse() && b.fused == 0)
    }

    private fun flight() {
        val p = SlideFxPool(1); val i = p.take()
        p.life[i] = 10
        p.peel(i,.0,.0,20.0,.0,.0)
        p.advance(1); p.advance(1); p.advance(1); p.advance(1)
        // 0.2 s at 20 blocks/s, g = -32. A strand with zero peel impulse hugs the mesh.
        check(abs(p.z[i]-4.0) < 1e-8 && abs(p.y[i]+.64) < 1e-8) { "Strand drift: y=${p.y[i]}, z=${p.z[i]}" }
        val air = (0..23).map { SplashMotion.strandSide(it) }
        check(air.count { it == .0 } >= 6 && air.count { it == 1.0 } >= 6 && air.toSet().size > 6)
        val line = (0..63).map { SplashMotion.landingSide(it) }
        check(line.min() in .01.. .12 && line.max() in .88.. .99)
        for (k in 0..3) check(line[k*16] == line[k*16+1]) { "A crown must share its parent ring's contact" }
        val churn = line.filterIndexed { index, _ -> SplashMotion.landingLayer(index) == SlideFxPool.BOIL }
        check(churn.max()-churn.min() > .7)
        check(SplashMotion.remaining(.4, .4) == 0 && SplashMotion.remaining(.4, .33) == 1)
        check(SplashMotion.remaining(.9, .33) <= 6)
        val impact = SplashCoordinates()
        impact.sheet(6.0,3.0,-4.0, 6.0,-16.0,3.0, .0,1.0,.0)
        impact.deflect(16.0)
        check(impact.vy == .0 && impact.vx > .0 && impact.vx < 6.0)
        impact.sheet(6.0,3.0,-4.0, 6.0,-16.0,3.0, -1.0,.0,.0)
        impact.deflect(6.0); check(impact.vx == .0)
        // A sideways brush on an inclined wall takes precedence over the
        // longitudinal water direction. The velocity into the film is gone.
        impact.sheet(1.0,2.0,3.0, 3.0,-10.4,-7.2, .0,.6,.8)
        impact.tx = .0; impact.ty = .8; impact.tz = -.6
        impact.skim(12.0)
        check(abs(impact.tx-.6) < 1e-9 && abs(impact.ty+.64) < 1e-9 && abs(impact.tz-.48) < 1e-9)
        check(abs(impact.vy*impact.ny + impact.vz*impact.nz) < 1e-9)
        check(impact.x == 1.0 && impact.y == 2.0 && impact.z == 3.0)
        impact.sheet(.0,.0,.0, .0,4.0,.0, .0,1.0,.0)
        val fallback = impact.tz
        impact.skim(-4.0)
        check(abs(impact.tz) == 1.0 && impact.tz == fallback && impact.vy == .0)
    }
}
