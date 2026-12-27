package net.omori_sunny.create_waterparked.client.particle

import net.omori_sunny.create_waterparked.client.particle.slide.*
import kotlin.math.*

/** Standalone JVM test. Does not load a client, a registry, JUnit or Minecraft. */
object SlideFxTest {
    @JvmStatic fun main(args: Array<String>) {
        val b = SlideSplashBudget()
        fun load(lanes: Int, limit: Int, frame: Int = 64, free: Int = 512, perSource: Int = 12) {
            b.begin(limit, frame, free, perSource)
            repeat(lanes) { i -> repeat(18) { j ->
                b.request(i.toLong(), i.toLong(), if (j == 0) 2 else if (i == 0) 0 else 1, if (i == 0) 4 else 1)
            } }
            b.resolve()
        }
        load(6, 48)
        check(b.granted == 48 && (0..5).all { b.served[it] in 4..12 })
        check(b.served[0] == 12 && (0 until b.granted).none { b.winner[it] % 18 == 0 })
        load(6, 48); check(b.granted == 16)
        load(6, 48); check(b.granted == 0)
        b.frame(320, 640)
        repeat(40) { check(b.draw(16)) }
        check(!b.draw(1) && !b.draw(0))
        b.frame(320, 640); repeat(320) { check(b.draw(1)) }; check(!b.draw(1))
        load(6, 48, free = 2); check(b.granted == 2)
        load(6, 0); check(b.granted == 0)
        load(6, 48, 0); check(b.granted == 0)
        load(6, 48, perSource = 0); check(b.granted == 0)
        b.begin(48, 64, 512, 3)
        repeat(20000) { b.request((it % 6).toLong(), 4L, 1, 1) }
        b.resolve(); check(b.granted == 3)
        val counts = IntArray(17)
        repeat(170) {
            b.frame(320, 640); load(17, 1)
            check(b.granted == 1); counts[b.winner[0] / 18]++
        }
        check(counts.all { it == 10 })
        val p = SlideFxPool(7)
        repeat(5000) {
            p.limit(it % 8)
            while (p.free > 0) {
                val i = p.take(); check(i in 0..6)
                p.life[i] = 6; p.vy[i] = .1; p.gravity[i] = .03
            }
            check(p.take() == -1)
            p.release(-1); p.release(7)
            p.advance(1)
            check(p.count + p.free == it % 8)
            check(p.active.take(p.count).distinct().size == p.count)
        }
        p.advance(Int.MAX_VALUE); check(p.count == 0)
        p.limit(7); val i = p.take(); p.x[i] = Double.NaN; p.advance(1); check(p.count == 0)
        p.release(i); p.release(i); check(p.free == 7)
        check(SlideFxPool(0).take() == -1)
        val recycled = p.take()
        p.kind[recycled] = SlideFxPool.WAKE; p.contracted[recycled] = true; p.width[recycled] = 12.0
        p.distantImpact[recycled] = true
        p.release(recycled)
        check(p.take() == recycled)
        check(!p.distantImpact[recycled])
        check(p.kind[recycled] == SlideFxPool.DROP && !p.contracted[recycled] && p.width[recycled] == .0) {
            "A recycled slot must not inherit its last wake's geometry or contraction"
        }
        check(SlideSplashBudget.tier(16.5, 0) == 0 && SlideSplashBudget.tier(16.5, 1) == 1)
        check(SlideSplashBudget.tier(65.0, 2) == 3 && SlideSplashBudget.tier(63.0, 3) == 3)
        check(SlideSplashBudget.tier(Double.NaN, 0) == 3)
        // Only one surface mark per confirmed distant spillway impact. All normal spray keeps its old range.
        check(!FxImpactGate.distantFoam(51.0*51) && !FxImpactGate.distantFoam(Double.NaN))
        for (d in listOf(52.0, 64.0, 96.0, 127.0)) check(FxImpactGate.distantFoam(d*d))
        check(!FxImpactGate.distantFoam(128.0*128))
        for (kind in SlideFxPool.DROP..SlideFxPool.SKIM) {
            val old = if (kind in listOf(SlideFxPool.MIST, SlideFxPool.WAKE, SlideFxPool.FIZZ)) 32.0 else 64.0
            check(SlideFxPool.range(kind, false) == old)
            val foam = kind == SlideFxPool.RING || kind == SlideFxPool.BOIL
            check(SlideFxPool.range(kind, true) == if (foam) 128.0 else old)
        }
        val phase = FxPhases()
        check(phase.emit(1, 1, 10.0, 0.0, 40.0) == 0)
        check(phase.emit(1, 2, 10.0, 2.0, 0.0) == 0)
        check(phase.emit(1, 3, Double.NaN, 2.0, 40.0) == 0)
        check(phase.emit(1, 4, 1e9, 2.0, 40.0) == 2)
        check(phase.emit(1, 5, 0.0, 2.0, 40.0) == 0)
        var n = 0
        repeat(200) { n += phase.emit(2, it.toLong(), .075, 2.0, 40.0) }
        check(n == 30)
        repeat(10) { phase.emit(903, it.toLong(), .6, 2.0, 40.0) }
        check(phase.emit(903, 9, 1e9, 2.0, 40.0) == 0)
        check(phase.emit(903, 3000, 0.0, 2.0, 40.0) == 0)
        // Material fallback must not turn white-tinted lava, honey or chocolate into water.
        check(FxPigment.tinted(-1, 0xff7421) == 0xff7421)
        check(FxPigment.tinted(0xffda41ac.toInt(), 0xffffff) == 0xda41ac)
        check(FxPigment.tinted(0, 0xffffff) == 0)
        val gate = FxImpactGate
        check(!gate.downward(1.0, .0, .0, .0, 1.0, .0))
        check(!gate.downward(.0, -1.0, .0, .0, .0, 1.0))
        check(gate.downward(.0, -3.0, .0, .0, 1.0, .0))
        check(!gate.downward(.0, Double.NaN, .0, .0, 1.0, .0))
        // A critical event submitted behind a busy route still gets its reserved share.
        repeat(12) {
            b.frame(320,640); b.begin(48,64,512,12)
            repeat(6) { l -> repeat(20) { b.request(l.toLong(), l.toLong(), 1, 1) } }
            repeat(12) { b.request(0,99,0,1) }
            b.resolve()
            check((0 until b.granted).count { b.winner[it] >= 120 } == 12)
            check((0 until 6).all { b.served[it] >= 4 })
        }
        // Repeated camera frame boundaries must never generate any additional requests.
        for (fps in intArrayOf(30, 60, 144)) {
            val clock = FxPhases(); var total = 0; var tick = 0
            repeat(fps*12) { frame ->
                b.frame(320,640)
                if (frame*20/fps != tick) {
                    tick++; total += clock.emit(52,tick.toLong(),.125,2.0,40.0)
                }
            }
            check(tick == 239 && total in 59..60)
        }
        sources(); rims(); geometry(); bounce(); SlideFlowFxTest.run()
        b.frame(2, 7)
        check(b.drawGroup(8, 4) == 7 && b.faces == 7 && b.drawn == 1)
        check(b.drawGroup(5, 4) == 0 && b.drawn == 1)
        b.frame(3, 3)
        check(b.drawGroup(8, 4) == 0 && b.draw(1) && b.faces == 1)
        println("Slide FX OK: six routes, 48 + 16 births, 320 objects, 640 quads, fair 17-way, 5000 pool cycles, intake/rim/jet, four geometries, bounce, atlas frames and LOD")
    }

    private fun close(a: Double, b: Double) = check(abs(a-b) < 1e-8) { "$a != $b" }

    private fun rims() = with(SplashMotion) {
        check(edgeRate(.0, 6.0) == .0 && edgeRate(.1, 6.0) == .0) { "Still water cannot spray" }
        fun count(speed: Double, depth: Double = .08): Int {
            val clock = FxPhases(); val band = RimBand(12); val p = SplashCoordinates()
            repeat(12) { i -> band.add(-1.0,.0,i*.5,1.0,.0,i*.5,speed,depth,.5) }
            val totals = IntArray(2)
            repeat(240) { t ->
                band.emit(0,12,18L,0,clock,t.toLong(),2.0,40.0,.0,.0,.0,p) { i,side,_,_,_ ->
                    close(p.x,side*2.0-1); close(p.y,.0); close(p.z,i*.5)
                    totals[side]++
                }
            }
            check(abs(totals[0]-totals[1]) <= 1)
            return totals[0]
        }
        val slow = count(2.0); val medium = count(8.0); val fast = count(20.0)
        check(slow in 1 until medium && medium < fast && fast == count(-20.0) && fast < count(30.0))
        check(count(.0) == 0 && count(20.0,.0) == 0 && count(20.0,.005) in 1 until fast)
        val band = RimBand(12); val p = SplashCoordinates()
        // An asymmetric bank whose two wet edges curve independently. Middle third is dry/still.
        repeat(12) { i ->
            val s = i*.5
            band.add(s*s*.1-2,1+s,.5*s, s*s*.1+1,3+s,.25*s,
                when (i) { in 0..3 -> -4.0; in 4..7 -> .0; else -> -18.0 }, .08, .5)
        }
        fun trace(eye: Double): Array<IntArray> {
            val clock = FxPhases(); val hits = Array(2) { IntArray(12) }
            repeat(720) { t ->
                band.emit(0,12,18L,0,clock,t.toLong(),2.0,40.0,eye,.0,.0,p) { i,side,_,_,_ ->
                    hits[side][i]++
                    val s = i*.5
                    close(p.x,s*s*.1+if (side == 0) -2.0 else 1.0)
                    close(p.y,1+s+2*side); close(p.z,s*if (side == 0) .5 else .25)
                    close(p.speed,if (i < 4) -4.0 else -18.0)
                }
            }
            return hits
        }
        val near = trace(.0); val far = trace(25.0); val hidden = trace(80.0)
        for (side in 0..1) {
            val hits = near[side]
            check((0..3).all { hits[it] > 0 && hits[it+8] > hits[it] && hits[it+4] == 0 })
            check(far[side].sum() in 1 until hits.sum() && hidden[side].sum() == 0)
        }
        val b = SlideSplashBudget(); val pool = SlideFxPool(96)
        repeat(400) { t ->
            pool.advance(1); b.frame(320,640); b.begin(48,64,pool.free,12)
            // Entry, outlet and landing keep every available request, even on the same route.
            val core = if (t % 8 == 0) 30 else 3
            repeat(core) { b.request(1L,(it%3).toLong(),it%3,1) }
            repeat(3000) { b.requestRim(100L+it) }
            b.resolve()
            check(b.overflow == 0 && b.granted <= minOf(48,pool.free) && b.frameBirths == b.granted)
            check((0 until minOf(core,b.granted)).all { b.winner[it] < core })
            check(b.granted in core..core+16)
            repeat(b.granted) { pool.life[pool.take()] = if (it < core) 2 else 7 }
            check(pool.free >= 0 && pool.count + pool.free == 96)
        }
        b.frame(320,640); b.begin(48,64,512,1)
        repeat(100) { b.requestRim(12L) }; b.resolve(); check(b.granted == 1)
        println("Rim births per side in 240 ticks: slow=$slow medium=$medium fast=$fast")
    }

    private fun sources() = with(SplashMotion) {
        close(intake(5.0, 8.0, 1), 5.04); close(intake(5.0, 8.0, -1), 7.96)
        check(intake(2.0, 2.001, -1) in 2.0..<2.001)
        check(energy(-14.0) == energy(14.0) && energy(14.0) > energy(4.0) && energy(.7) == .0)
        check(edgeRate(10.0, 16.0) > edgeRate(1.0, 16.0))
        check(outerSide(.6, -1.0) == 1.0 && outerSide(-.6, 1.0) == .0)
        check(outerSide(.0, .8) == .0 && outerSide(.0, -.8) == 1.0)
        repeat(500) { check(edgeArc(3.0,4.0,it.toLong()) in 3.0..<4.0) }
        val jet = SplashCoordinates()
        jet.sheet(4.5,7.5,3.15, 12.0,-10.0,.0, 10.0,12.0,.0)
        close(jet.vx,12.0); close(jet.vy,-10.0); close(jet.speed,sqrt(244.0))
        close(jet.nx*jet.tx + jet.ny*jet.ty + jet.nz*jet.tz,.0)
        close(jet.nx*jet.nx + jet.ny*jet.ny + jet.nz*jet.nz,1.0)
        close(jet.x,4.5); close(jet.y,7.5); close(jet.z,3.15)
        jet.sheet(.0,.5,.0, .0,-22.0,.0, .0,.0,1.0)
        close(jet.y,.5); close(jet.ty,-1.0); close(jet.nz,1.0)
        check(breakupRate(24.0, -21.0) > breakupRate(8.0, -.1))
        check(impactPower(12.0, 0.0) > impactPower(2.0, 0.0))
        val p = SlideFxPool(1); val i = p.take()
        p.x[i] = 3.0; p.y[i] = 5.0; p.z[i] = -1.0
        p.offset(i, .25, -.1); close(p.x[i],3.25); close(p.y[i],4.9); close(p.z[i],-1.0)
        p.launch(i, .0, .0, -12.0, .75, .0, 2.0, 3.0)
        close(p.vx[i], .1); close(p.vy[i], .15); close(p.vz[i], -.45)
        p.launch(i, .0, -24.0, 4.0, 1.0, .0, .0, .0)
        close(p.vy[i], -1.2); close(p.vz[i], .2)
        check((0..4).map { SplashFrames.frame(it*.25) } == listOf(0,1,2,3,3))
        check(SplashFrames.frame(-.1) == 0 && SplashFrames.frame(1.2) == 3)
        check(SplashFrames.frameCount(0) == 12 && SplashFrames.frameCount(2) == 12)
        check(SplashFrames.offset(SlideFxPool.CROWN) == 8 && SplashFrames.offset(SlideFxPool.SHEET) == 4)
        val recycle = SlideFxPool(4); var freed = 0
        recycle.onRelease = SlideFxPool.Release { freed++ }
        repeat(4) { recycle.life[recycle.take()] = it + 1 }
        recycle.limit(3); recycle.advance(1); recycle.limit(0); recycle.release(0)
        check(freed == 4 && recycle.count == 0)
        check(SlideFxPool(9999).free == 4096)
    }

    private fun bounce() {
        val p = SlideFxPool(1); val i = p.take()
        p.life[i] = 32; p.y[i] = 12.0; p.vy[i] = .18; p.gravity[i] = .03; p.vx[i] = .05
        p.armBounce(i)
        var hits = 0; var old = 0
        repeat(32) {
            p.advance(1)
            if (p.count == 0) return@repeat
            check(p.y[i] >= 12.0 - 1e-9)
            if (p.bounce[i] == 2 && old != 2) { hits++; check(p.vy[i] in .01.. .09) }
            old = p.bounce[i]
            if (p.kind[i] == SlideFxPool.FIZZ) { close(p.vy[i], .0); check(p.life[i] <= 5) }
        }
        check(hits == 1 && p.count == 0 && p.kind[i] == SlideFxPool.FIZZ)
        check(p.take() == i && p.bounce[i] == 0 && p.kind[i] == SlideFxPool.DROP)
        p.nx[i] = .6; p.ny[i] = .8; p.vx[i] = -.12; p.vy[i] = -.16; p.life[i] = 6
        p.armBounce(i); p.advance(1)
        close(.6*p.x[i]+.8*p.y[i], .0); check(.6*p.vx[i]+.8*p.vy[i] > .0)
        p.advance(Int.MAX_VALUE); check(p.free == 1)
    }

    private fun geometry() = with(SplashSpecialGeometry()) {
        fun length(a: Int, b: Int) = sqrt((x[b]-x[a]).pow(2)+(y[b]-y[a]).pow(2)+(z[b]-z[a]).pow(2))
        billboard(1.0,.0,.0, .0,1.0,.0, .2, .4)
        close(length(0,1), .4); close(length(1,2), .8); check(z.all { it == .0 })
        check(reverse(.0,.0,1.0) && !reverse(.0,.0,-1.0))
        check(ribbon(.3,-.4,.0, .0,.0,1.0, .1, .3))
        close(length(0,1), .2); close(length(1,2), .6)
        close((x[2]-x[1])*.8 + (y[2]-y[1])*.6, .0)
        check(!ribbon(.0,.0,.0, .0,.0,1.0, .1, .3))
        check(!ribbon(.0,.0,1.0, .0,.0,1.0, .1, .3))
        check(SplashMotion.stretch(.06, 1.5) > SplashMotion.stretch(.06, .1))
        surface(.6,.8,.0, .0,.0,1.0, .5, .5)
        for (j in 0..3) close(x[j]*.6 + y[j]*.8, .0)
        close(length(0,1), 1.0); close(length(1,2), 1.0)
        var cx = .0; var cz = .0
        repeat(8) { j ->
            fin(.0,1.0,.0, .0,.0,1.0, j*PI/4, 8, .75, .32, .7)
            val ax = (x[0]+x[1])*.5; val az = (z[0]+z[1])*.5
            val bx = (x[2]+x[3])*.5; val bz = (z[2]+z[3])*.5
            cx += ax; cz += az; close(y[0], .0); close(y[1], .0)
            check(hypot(bx,bz) > hypot(ax,az))
            check(Math.toDegrees(atan2(y[2], hypot(bx-ax,bz-az))) in 30.0..55.0)
        }
        close(cx, .0); close(cz, .0)
        check(SplashMotion.burst(.28) > SplashMotion.burst(.0) && SplashMotion.burst(.28) > SplashMotion.burst(.9))
    }
}
