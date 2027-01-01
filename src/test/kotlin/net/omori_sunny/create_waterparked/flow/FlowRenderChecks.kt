package net.omori_sunny.create_waterparked.flow

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.water.WaterBounds
import net.omori_sunny.create_waterparked.client.water.render.LiquidFlowCoordinates as Flow
import net.omori_sunny.create_waterparked.client.water.render.LiquidAdvection as Adv
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.client.fusion.FusionLayout
import net.omori_sunny.create_waterparked.client.water.render.WetCoverage
import net.omori_sunny.create_waterparked.client.water.render.WaterFlecks
import net.omori_sunny.create_waterparked.client.water.render.JetSample
import net.omori_sunny.create_waterparked.client.water.render.JetSheet
import net.omori_sunny.create_waterparked.client.water.render.JetVertex
import net.omori_sunny.create_waterparked.game.flow.solver.JetTransport
import net.omori_sunny.create_waterparked.network.flow.FlowPages
import kotlin.math.*
import kotlin.random.Random

object FlowRenderChecks {
    private fun near(a: Double, b: Double) = check(abs(a-b) < 1e-9) { "$a != $b" }

    private fun coordinates() {
        val space = FlowSpaceKey.Ponder.fresh()
        fun key(a: Long,b: Long) = SlideEdgeKey(space,a,b)
        fun sample(s: Double,t: Double,v: Double = 5.0) =
            SurfaceCrossSection(s,-PI/2,.91,1.7,.02,v,.3,.6,thickness=.04,travelTime=t)
        val x = Vec3(1.0,0.0,0.0); val y = Vec3(0.0,1.0,0.0); val z = Vec3(0.0,0.0,1.0)
        fun port(id: Long,rev: Boolean,t: Double): Flow.Port {
            val center = z.scale(id.toDouble())
            val dir = if (rev) -1.0 else 1.0
            val f = Frame(1f,center,z.scale(dir),x.scale(dir),y,2f)
            val vertices = List(25) { i ->
                val a = (i-12)*.05
                val n = y.scale(cos(a)).subtract(x.scale(sin(a)))
                RingVertex(center.subtract(n.scale(1.84)),center.subtract(n.scale(1.89)),n,z,z)
            }
            return Flow.Port(id,7L,FlowFrame(center,z,x,y),sample(0.0,t,8.0),t,vertices,Flow.Wall(f,-PI..0.0))
        }
        val a = Flow.Span(key(1,2),0,1,42,4,"water",listOf(sample(.2,0.0,2.0),sample(1.5,.3,10.0)))
        val b = a.copy(index=1, samples=listOf(sample(1.5,.3+1e-8),sample(2.7,.5)), high=port(2,false,.5))
        val c = a.copy(edge=key(3,2),sign=-1,samples=listOf(sample(0.0,.9),sample(2.1,.5)),
            low=port(3,true,.9),high=port(2,true,.5))
        val d = a.copy(edge=key(3,4),samples=listOf(sample(0.0,.9),sample(3.7,1.5)),low=port(3,false,.9))
        val input = listOf(a,b,c,d)
        val table = Flow.connect(input.reversed())
        fun track(s: Flow.Span) = table.getValue(s.edge)[s.index]!!
        val first = track(a); val reverse = track(c)
        near(first.v(.2),0.0)
        near(first.v(1.5),1.3*(1+1/Flow.wavelength(7.5))/2)
        near(first.v(.85),1.3*(.5+(1/Flow.wavelength(7.5)-1)*.125))
        near(Flow.wavelength(0.0),1.0); near(Flow.wavelength(64.0),2.2)
        check(reverse.v(0.0) > reverse.v(1.0) && reverse.v(1.0) > reverse.v(2.1))
        for ((p,q) in input.zipWithNext()) {
            val l = track(p); val r = track(q)
            val end = if (p.sign < 0) p.samples.first() else p.samples.last()
            val start = if (q.sign < 0) q.samples.last() else q.samples.first()
            near(l.v(end.s),r.v(start.s)); near(l.time(end),r.time(start))
            near(l.slope(end),r.slope(start)); near(l.bank(end),r.bank(start))
            near(l.speed(end.s),r.speed(start.s)); near(l.fade(end.s),r.fade(start.s))
            val h = 1e-5
            val expected = 1/l.speed(end.s)
            check(abs((l.transportTime(end.s)-l.transportTime(end.s-p.sign*h))/h-expected)<1e-4)
            check(abs((r.transportTime(start.s+q.sign*h)-r.transportTime(start.s))/h-expected)<1e-4)
            for (i in 0..24) {
                val j = if (p.sign == q.sign) i else 24-i
                val xi = l.xi(i,24); near(xi,r.xi(j,24))
                near(xi*l.repeats(24),r.xi(j,24)*r.repeats(24))
                near(WaterFlecks.mask(xi*l.repeats(24),l.time(end)-79.98),
                     WaterFlecks.mask(r.xi(j,24)*r.repeats(24),r.time(start)+.02))
                near(max(0.0,(2*xi-1)*l.bank(end)),max(0.0,(2*r.xi(j,24)-1)*r.bank(start)))
                if (p.edge != q.edge) {
                    val left = l.joint(end.s)!!.vertex(i,12)!!; val right = r.joint(start.s)!!.vertex(j,12)!!
                    check(left == right && left.bottom.distanceTo(left.surface) > 0.0)
                }
            }
        }
        val still = a.copy(sign=0,samples=a.samples.map { it.copy(speed=0.0) })
        val stillTrack = Flow.connect(listOf(still)).getValue(a.edge).first()!!
        near(stillTrack.v(.85),.85); near(stillTrack.time(still.samples.last()),0.0)
        near(stillTrack.speed(.85),.0)
        check(stillTrack.knots.contentEquals(doubleArrayOf(.2,1.5)))
        for (sign in listOf(-1,1)) {
            val rates = List(17) { i -> sample(i*.25,i*.01,if (i%2==0) .0 else .2) }
            val track = Flow.Track(Flow.Basis(.0,false,1.0,24,.0,.0,null,null,sign,4.0,rates,.0,.35))
            check(track.knots.contentEquals(DoubleArray(33) { it*.125 }))
            for (s in track.knots) near(track.speed(s),if (s%.5==.25) .2 else .1)
            check(track.transportTime(.0).isFinite() && track.transportTime(4.0).isFinite())
        }
        val old = reverse.v(0.0)
        val updated = Flow.connect(listOf(a.copy(samples=a.samples.map { it.copy(speed=20.0) }),b,c,d),table)
        check(updated.getValue(c.edge)[0] !== reverse && updated.getValue(c.edge)[0]!!.v(0.0) != old)
        near(reverse.v(0.0),old)
        val shape = Flow.shape(table.getValue(c.edge),null)
        check(Flow.shape(updated.getValue(c.edge),shape)!==shape)
        check(Flow.shape(Flow.connect(input,table).getValue(c.edge),shape)===shape) // flight isn't part of a track
        val tiny = a.copy(samples=listOf(sample(1.4,.2),sample(1.5,.3)))
        val pieces = Flow.connect(listOf(tiny,b)).getValue(a.edge)
        near(pieces[0]!!.fade(1.5),.5); near(pieces[1]!!.fade(1.5),.5)
        near(pieces[0]!!.fade(1.4),0.0); near(pieces[1]!!.fade(2.7),0.0)
        val common=c.high!!
        near(Flow.connect(listOf(b,c.copy(high=common.copy(vertices=common.vertices.take(17))))).getValue(c.edge)[0]!!.v(2.1),0.0)
        for (bad in listOf(c.copy(fluid="lava"),c.copy(sign=1),c.copy(high=null),c.copy(run=99),c.copy(source=11),
            c.copy(high=common.copy(revision=8)),c.copy(high=common.copy(dTimeDs=.25)),c.copy(high=common.copy(wall=port(2,false,.5).wall)))) {
            val broken = Flow.connect(listOf(a,b,bad)).getValue(c.edge)[0]!!
            near(broken.v(if (bad.sign < 0) 2.1 else 0.0),0.0)
        }
        near(Flow.connect(listOf(b,c,c.copy(edge=key(5,2)))).getValue(c.edge)[0]!!.v(2.1),0.0)
        for (bad in listOf(b.copy(source=11),b.copy(sign=-1),b.copy(samples=listOf(sample(1.6,.3),sample(2.7,.5))))) {
            check(Flow.connect(listOf(a,bad)).getValue(a.edge)[0]!!.joint(1.5) == null)
        }
        // A second tank is at a reversed anchor. Its local arrival clock starts
        // at zero, but the same moving liquid must keep the upstream UV phase.
        val refill = c.copy(run=70,source=70,high=common.copy(time=.0),
            samples=listOf(sample(.0,.4),sample(2.1,.0)))
        for (pair in listOf(listOf(b,refill),listOf(refill,b))) {
            val joined = Flow.connect(pair)
            val l = joined.getValue(b.edge)[1]!!
            val r = joined.getValue(c.edge)[0]!!
            near(l.v(2.7),r.v(2.1))
            near(l.transportTime(2.7),r.transportTime(2.1))
            for (sides in 3..32) {
                val n = l.columns(sides)
                check(n==r.columns(sides) && n in 8..24 && 24%n==0)
                for (i in 0..n) {
                    val v = l.joint(2.7)!!.vertex(i,sides,n)
                    check(v==r.joint(2.1)!!.vertex(n-i,sides,n))
                    check(v==l.joint(2.7)!!.vertex(i*24/n,sides))
                }
            }
        }
        // Both outgoing fronts get the same pinned mouth, without an advection
        // link (a link here would reverse one film's transport).
        val outward = b.copy(sign=-1,samples=listOf(sample(1.5,.8),sample(2.7,.5)))
        val split = Flow.connect(listOf(outward,c))
        for (span in listOf(outward,c)) {
            val leg = split.getValue(span.edge)[span.index]!!
            check(leg.basis.columns==24 && leg.joint(span.entry.s)?.ring==true)
            near(leg.v(span.entry.s),.0)
            check(leg.v(span.exit.s)>.0)
        }
        // A valley on one edge has two owners and exactly one physical row.
        val opposing = b.copy(sign=-1,run=71,source=71,high=null,
            samples=listOf(sample(1.5,.3,6.0),sample(2.7,.0)))
        val collided = Flow.connect(listOf(opposing,a)).getValue(a.edge)
        val seam = checkNotNull(collided[0]!!.joint(1.5))
        check(seam===collided[1]!!.joint(1.5))
        for (side in collided) {
            check(side!!.basis.columns==24)
            near(side.fade(1.5),.0)
            near(side.speed(1.5),8.0)
        }
        for (bad in listOf(opposing.copy(fluid="lava"),opposing.copy(jet=true),
            opposing.copy(samples=listOf(sample(1.5000001,.3),sample(2.7,.0))))) {
            val separated = Flow.connect(listOf(a,bad)).getValue(a.edge)
            check(separated[0]!!.joint(1.5)==null)
        }
        val loop = (1L..3L).map { id ->
            val next = id%3+1
            a.copy(edge=key(id,next),source=id,run=id,samples=listOf(sample(.0,.0),sample(2.0,.4)),
                low=port(id,false,.0),high=port(next,false,.0).copy(time=.4))
        }
        val cycle = Flow.connect(loop)
        for (leg in loop) {
            val track = cycle.getValue(leg.edge).single()!!
            check(track.joint(.0)?.ring==true && track.joint(2.0)?.ring==true)
        }
        val launch=Flow.connect(listOf(b,c.copy(jet=true)))
        val lip=launch.getValue(c.edge)[0]!!
        near(lip.lip(.0),1.0); near(lip.lip(.35),.0); near(lip.fade(.0),.0)
        val jetChange=Flow.connect(listOf(b,c.copy(jet=true)),launch)
        check(jetChange.getValue(c.edge)[0]===lip)
        check(Flow.connect(listOf(b,c),launch).getValue(c.edge)[0]!==lip)
        // Both seam transitions and the lip ramp coincide with a real sample here.
        for (sign in listOf(-1,1)) {
            val samples = listOf(sample(.0,.0),sample(.175,.04),sample(.35,.08))
            val basis = Flow.Basis(.0,false,.8,24,.0,.0,Flow.Joint(sample(.0,.0,7.0)),
                Flow.Joint(sample(.35,.08,9.0)),sign,.35,samples,.0,.0)
            val track = Flow.Track(basis)
            check(track.knots.contentEquals(doubleArrayOf(.0,.175,.35)))
            near(track.speed(.0),7.0); near(track.speed(.175),5.0); near(track.speed(.35),9.0)
        }
        for (sign in listOf(-1,0,1)) {
            val samples = listOf(sample(.0,.0,3.0),sample(3.0,.4,18.0),sample(5.0,.8,2.0))
            val track = Flow.Track(Flow.Basis(.3,false,1.0,24,.0,.0,null,null,sign,5.0,samples,.0,.35))
            fun checkCut(lo: Double, hi: Double, position: Double) {
                val target = track.v(position)
                val rising = track.v(lo) < track.v(hi)
                var l = lo; var r = hi
                repeat(42) {
                    val m = (l+r)*.5
                    if ((track.v(m)<target)==rising) l=m else r=m
                }
                check(track.atlasCut(lo,hi,target,rising).toBits() == ((l+r)*.5).toBits())
            }
            checkCut(.0,3.0,1.25)
            checkCut(1.25,3.0,2.95)
            checkCut(3.0,5.0,4.125)
            checkCut(.5,4.5,3.0)
        }
        val extreme=a.copy(samples=listOf(sample(.0,79.999,.0),sample(.5,82.0,.2),sample(1.0,88.0,28.0)))
        val crossing=Flow.connect(listOf(extreme)).getValue(a.edge)[0]!!
        near(crossing.transportTime(.25),82.499); near(crossing.speed(.25),.1)
        check(crossing.transportTime(1.0)>crossing.transportTime(.5))
        for (v in listOf(3.0,4.0,8.0,15.0,28.0,30.0,48.0,128.0)) {
            for (sign in listOf(-1,1)) {
                val span=a.copy(sign=sign,samples=listOf(sample(.0,.0,v),sample(16.0,0.0,v)))
                val stream=Flow.connect(listOf(span)).getValue(a.edge)[0]!!
                val t0=stream.transportTime(8.0); val t1=stream.transportTime(8.0+sign*.05*v)
                near(t1-t0,.05); near(Adv.y(t0,v,79.98),Adv.y(t1,v,.03))
            }
        }
        for (k in 0..10) for (offset in listOf(.25,.5,.75)) {
            val v=.1*2.0.pow(k+offset)
            val t=13.123
            val ref=Adv.y(t,v,44.1)
            check(abs(Adv.y(t,v*1.000001,44.1)-ref)<1e-7 && abs(Adv.y(t,v*.999999,44.1)-ref)<1e-7)
        }
        val random = Random(17)
        repeat(10000) {
            val s = .2+1.3*random.nextDouble()
            val cuts = doubleArrayOf(.2,random.nextDouble(.2,1.5),s,1.5).sortedArray()
            WetCoverage.clip(cuts,listOf(a),{.2},{1.5}) { _,_,lo,hi ->
                if (lo==s || hi==s) near(first.v(s), (s-.2)*(1+(1/Flow.wavelength(7.5)-1)*(s-.2)/2.6))
            }
        }
    }

    private fun stripPacking() {
        // The two endpoints are encoded once and reused by the walls and caps.
        for (maxCode in listOf(255,32767)) for (code in 0..maxCode) {
            val speed = Adv.decodeSpeed(code,maxCode)
            check(Adv.speedCode(speed,maxCode) == code)
        }
        // Both layouts reserve the same five overlay bits for material and face.
        for (style in Flow.Style.entries) for (face in 0..3) for (water in listOf(false,true)) {
            val code = style.ordinal+8*face
            check(code in 0..31)
            for (t in doubleArrayOf(-.1,.0,.125,79.99999,80.0,162.45)) {
                val base = Adv.atlasOverlay(0,water,t)
                check(Adv.withSurfaceCode(base,code) == Adv.atlasOverlay(code,water,t))
            }
            for (end in 0..1) for (speed in listOf(0,1,32767)) {
                fun overlay(c: Int) = speed or (Adv.surface(c,water,-.3,.72,end) shl 16)
                check(Adv.withSurfaceCode(overlay(0),code) == overlay(code))
            }
        }
        for (first in listOf(false,true)) for (cap in listOf(false,true)) {
            for (dt in listOf(.0,1e-8,.2,30.0)) {
                val a = if (first) .2 else 17.5
                val b = if (first) 17.5 else .2
                val duration = if (cap) .0 else dt
                val light = Adv.transportLight(Adv.speedCode(a),Adv.speedCode(b),Adv.dtCode(dt),cap)
                check(light == (Adv.speedCode(if (duration==.0) a else b) or (Adv.dtCode(duration) shl 16)))
                check((light ushr 16 == 0) == (cap || dt==.0))
                val v = Adv.decodeSpeed(light and 65535)
                check(abs(v/(if (duration==.0) a else b)-1) < .0002)
            }
        }
    }

    private fun flightCuts() {
        val random = Random(145)
        val cuts = Adv.FlightCuts()
        repeat(500) { i ->
            val vy = random.nextDouble(-4.0,4.0)
            val flight = Adv.Flight(.04+vy*vy,-2*vy,4.0)
            val from = if (i%2==0) .0 else random.nextDouble()
            val to = from + if (i%4==0) .56 else random.nextDouble(.01,8.0)
            val end = if (i%3==0) to else to+.5
            val n = ceil((to-from)/.2).toInt()
            val expected = sortedSetOf<Double>()
            for (j in 1..n) expected.add(flight.time(j.toDouble()/n))
            if (flight.apex>.0 && flight.apex<1.0) expected.add(flight.apex)
            for (d in listOf(.28,.35,end-.28)) if (d>from && d<to) expected.add(flight.time((d-from)/(to-from)))
            cuts.set(flight,from,to,.0,end)
            check(expected.toList() == List(cuts.size) { cuts[it] })
        }
    }

    private fun atlasTiles() {
        fun span(a: Double, b: Double) {
            val tile = Adv.atlasOrigin(a,b)
            val u = Adv.atlasLocal(a,tile)
            val v = Adv.atlasLocal(b,tile)
            check(u in .0..1.0 && v in .0..1.0)
            near(v-u,b-a)
        }
        // Adjacent, repeated and reversed columns must keep the same tangent.
        for (columns in 1..48) for (repeats in 1..columns) if (columns % repeats == 0) {
            for (i in 0 until columns) {
                val a = i.toDouble()*repeats/columns
                val b = (i+1.0)*repeats/columns
                span(a,b); span(b,a)
            }
        }
        val cuts = Adv.FlightCuts()
        for (size in listOf(1024,2048,8192)) for (pixels in listOf(16,32,128)) {
            val lo = .3125f
            val hi = lo + pixels.toFloat()/size
            for (i in 0..48) {
                val u = lo + (hi-lo)*i/48f
                val mid = Adv.spriteMidU(u,lo,hi)
                check(mid in lo..hi)
                check(abs(2*abs(u-mid)*size-pixels)<.002)
            }
        }
        val random = Random(962)
        repeat(512) {
            val first = random.nextDouble(-16.0,16.0)
            val last = first + random.nextDouble(-8.0,8.0)
            Flow.split(first,last) { a,b,_,_ -> span(first+(last-first)*a,first+(last-first)*b) }
            val length = random.nextDouble(.01,5.0)
            val flight = Adv.Flight(4.0,1.0,3.0)
            cuts.set(flight,.0,length,.0,length,first)
            var v = first
            for (k in 0 until cuts.size) {
                val next = first + length*flight.fraction(cuts[k])
                check(next > v)
                span(v,next)
                v = next
            }
            near(v,first+length)
        }
    }

    private fun folding() {
        fun split(a: Double,b: Double) {
            var last = 0.0; var uv = Flow.mirror(a); var count = 0
            Flow.split(a,b) { ta,tb,ua,ub ->
                near(last,ta); near(uv,ua); check(tb>ta && tb<=1.0)
                check(ua in 0.0..1.0 && ub in 0.0..1.0)
                near((ua+ub)/2,Flow.mirror(a+(b-a)*(ta+tb)/2))
                last=tb; uv=ub; count++
            }
            near(last,1.0); near(uv,Flow.mirror(b))
            check(count == max(1,(ceil(max(a,b))-floor(min(a,b))).toInt()))
            var vertices = 0
            Flow.splitQuad(a,b) { from,to,t,v ->
                val left = vertices%4==0 || vertices%4==1
                check(from==if (left) 0 else 3); check(to==if (left) 1 else 2)
                check(t.isFinite() && v.isFinite()); near(v,Flow.mirror(a+(b-a)*t))
                if (vertices==0) near(t,0.0)
                if (vertices==4*count-2) near(t,1.0)
                vertices++
            }
            check(vertices==4*count)
        }
        split(-4.0,2.0); split(1.0,-2.5); split(-1.0,-1.0); split(-.75,-1.0); split(.0,.0)
        Flow.split(Double.NaN,1.0) { _,_,_,_ -> error("invalid phase") }
        Flow.split(1.0,1e19) { _,_,_,_ -> error("unbounded phase") }
        val random = Random(31)
        val cuts = Adv.Cuts()
        for (i in 0..11) near((80*.1*(1 shl i))%8,0.0)
        repeat(10000) {
            val v = random.nextDouble(-100.0,100.0); val t = random.nextDouble()*80
            split(v,v+random.nextDouble(-5.0,5.0))
            val a = random.nextDouble(.12,128.0); val b = a*random.nextDouble(.84,1.19)
            val h = random.nextDouble(.01,1.0); val x = random.nextDouble()
            val dt = Adv.integral(h,a,b,x)
            val numerical = (0..64).sumOf { i -> (if (i==0 || i==64) 1.0 else if (i%2==0) 2.0 else 4.0)/(a+(b-a)*x*i/64) }*h*x/192
            check(abs(dt-numerical)<1e-8 && abs(Adv.inverse(h,a,b,dt)-x)*h<1e-7)
            val local = a+(b-a)*x
            val rate = 2e-5*h/(Adv.integral(h,a,b,x+1e-5)-Adv.integral(h,a,b,x-1e-5))
            check(abs(rate/local-1)<.0001)
            val y = Adv.y(v,a,t)
            check(y in .0..1.0); near(y,Adv.y(v,a,t+80)); near(Adv.y(v,a,.001),Adv.y(v,a,80.001))
            near(Adv.y(v+80,a,t),y)
            val f = Adv.high(a); val w = Adv.weight(a)
            check(a/(if (w>=.5) f else f*.5) in .97..2.06)
            if (w>0) check(a/f in .81..2.46)
            if (w<1) check(2*a/f in .81..2.46)
            val total = Adv.integral(h,a,b)
            val sign = if (it%2==0) 1 else -1
            cuts.endpoints()
            check(cuts.size == 2 && cuts[0] == .0 && cuts[1] == 1.0)
            cuts.set(v,v+sign*total,a,b,h,t,false)
            near(cuts[0],.0); near(cuts[cuts.size-1],1.0)
            for (j in 1 until cuts.size) {
                val l = cuts[j-1]; val r = cuts[j]; check(l < r)
                val speed = a+(b-a)*Flow.smooth((l+r)*.5)
                for (freq in listOf(Adv.high(speed),Adv.high(speed)*.5)) {
                    val p = freq*(v-t+sign*Adv.integral(h,a,b,l)); val q = freq*(v-t+sign*Adv.integral(h,a,b,r))
                    check(ceil(min(p,q)+1e-8)>=max(p,q)-1e-8)
                }
            }
        }
        for (a in listOf(2.0,4.0,8.0,12.0,15.0,20.0,25.0,28.0,30.0,48.0,128.0)) {
            near(Adv.inverse(8.0,a,a,.05)*8,a*.05)
            for (t in listOf(.0,39.75,79.999)) {
                val f = Adv.high(a); near(f*(Adv.integral(1.0,a,a)-t)-f*(-t),f/a)
                near(Adv.crest(f*(3-t),.3,.4),Adv.crest(f*(3-t-80),.3,.4))
                val row = Adv.Row()
                for (side in listOf(.0,.66,-.67,.8,-.9,1.0)) {
                    // A shared top row is the last cut of one strip and the first of the next.
                    row.set(1.0,3.0,a,t,1.0)
                    val wave=row.wave(side,.2)
                    near(wave,row.motion*Adv.mix(Adv.crest(row.za,side,.2),Adv.crest(row.zb,side,.2),row.weight))
                    val foam=row.foam(.33,side,.2,.8,.0,.0,true,false)
                    row.set(.0,3.0,a,t,1.0)
                    near(row.wave(side,.2),wave)
                    near(row.foam(.33,side,.2,.8,.0,.0,true,false),foam)
                    if (abs(side)<=.67) {
                        near(row.foam(.33,side,.8,.8,1.0,.0,false,true),.0)
                        near(row.foam(.33,side,.8,.8,1.0,1.0,true,false),.0)
                    }
                    if (side==.0 && a<=4) near(foam,.0)
                    row.set(.0,3.0,a,t+80,1.0)
                    near(foam,row.foam(.33,side,.2,.8,.0,.0,true,false))
                }
            }
        }
        near(Adv.blur(4.0,1.0),.0); near(Adv.blur(30.0,1.0),.14)
        check(listOf(4.0,12.0,20.0,30.0).map { Adv.blur(it,1.0) }.zipWithNext().all { it.first < it.second })
        check(Adv.blur(30.0,16.0)<.14 && Flow.Style.LAVA.foam==.0)
        var time = .0; var prev = Double.POSITIVE_INFINITY; var air = .0
        for (s in 4..12 step 4) {
            val speed = sqrt(16.0+64*s); val elapsed = (speed-4)/32
            val next = Adv.jetAir(s.toDouble(),elapsed,speed,1.0)
            check(elapsed-time < prev && next>air); prev=elapsed-time; time=elapsed; air=next
            near(4*elapsed+16*elapsed*elapsed,s.toDouble())
        }
        near(Flow.jetTime(2.5,1.2,.2),3.5)
        val vertical=Adv.Flight(16.0,96.0,576.0)
        near(vertical.speed(1.0),28.0); near(vertical.fraction(.5)*12,3.75)
        val reversal=Adv.Flight(16.0,-32.0,64.0)
        near(reversal.apex,.5); near(reversal.speed(.5),.0); near(reversal.fraction(.5),.5)
        val carrier=Adv.Flight(25.0,-32.0,64.0)
        near(carrier.speed(.5),3.0)
        for (flight in listOf(vertical,reversal,carrier,Adv.Flight(.0,.0,.0))) {
            var last=-1.0
            for (i in 0..100) {
                val u=i*.01; val fraction=flight.fraction(u)
                check(fraction>last && fraction<=1.0); last=fraction
                near(flight.fraction(flight.time(u)),u)
            }
        }
        near(vertical.time(1.01),1.0); near(vertical.time(-.01),.0)
        println("PASS transport integration, inverse, octaves, reverse/rings, immutable prefix reuse, 10000 cuts and folds")
    }

    private fun surfaceFlecks() {
        val row = Adv.Row()
        fun water(u: Double, time: Double, speed: Double, clock: Double): Double {
            row.set(.0,time,speed,clock,1.0)
            return row.foam(u,.0,.0,.0,.0,.0,true,true)
        }
        var peaks=0; var clear=0; var moved=0
        for (x in 0..47) for (y in 0..127) {
            val u=x/24.0; val t=y/101.0
            val a=water(u,t,1.8,6.0)
            if (a>.08) peaks++ else if (a==.0) clear++
            if (abs(a-water(u,t,1.8,6.03))>.06) moved++
            near(a,water(u,t+.04,1.8,6.04))
            near(a,water(u,t+80,1.8,6.0))
            near(a,water(u,t,1.8,86.0))
            near(.0,water(u,t,.0,6.0))
        }
        check(peaks in 180..1560 && clear>3460 && moved>200) { "No sparse moving foam on slow water: $peaks/$clear/$moved" }
        for (k in -10..10) {
            near(WaterFlecks.perlin(k.toDouble(),-640.0),.0)
            val u=k*.13
            near(WaterFlecks.perlin(u,-1e-7),WaterFlecks.perlin(u,640.0-1e-7))
            for (dt in listOf(-.18,-.03,.015,.14)) {
                // The same features cover ten times the distance at ten times the speed.
                val slow=WaterFlecks.mask(u, Adv.integral(2*abs(dt),2.0,2.0)*sign(dt)-1.0)
                near(slow,WaterFlecks.mask(u, Adv.integral(20*abs(dt),20.0,20.0)*sign(dt)-1.0))
            }
            row.set(.0,.15,2.0,1.0,1.0)
            near(row.foam(u,.0,.0,.0,.0,.0,false,true),.0)
            near(row.foam(u,.0,.0,.0,.0,.0,true,false),.0)
        }
        println("Surface flecks: peaks=$peaks clear=$clear moving=$moved / 6144")
        for (x in listOf(-62,0,53,29999000)) {
            val left=WaterFlecks.Curtain(x,1599.75)
            val right=WaterFlecks.Curtain(x+1,1599.75)
            for (i in -40..40) {
                val t=i*.025
                near(left.sample(1.0,t),right.sample(.0,t))
                near(left.sample(.5,t),WaterFlecks.Curtain(x,3199.75).sample(.5,t))
                near(left.sample(.5,t),WaterFlecks.Curtain(x,.25).sample(.5,t+.025))
                check(left.tint(0xb644c8f6.toInt(),1.0,t,12.0)==right.tint(0xb644c8f6.toInt(),.0,t,12.0))
            }
        }
    }

    private fun waterfallFlecks() {
        val curtain=WaterFlecks.Curtain(-3,0.0)
        val peak=(0..1024).maxBy { curtain.sample(.25,it/128.0) }/128.0
        check(curtain.sample(.25,peak)>.5)
        for (launch in listOf(.0,1.25,3.0)) {
            var previous=.0
            for (i in 0..320) {
                val t=i/160.0
                val speed=WaterFlecks.fallSpeed(launch,t)
                near(speed,hypot(launch,32*t))
                val gain=WaterFlecks.gain(speed)
                check(gain in .48.. .64 && gain>=previous && (i==0 || gain-previous<.004))
                previous=gain
            }
        }
        near(WaterFlecks.gain(.0),.48); near(WaterFlecks.gain(12.0),.48+.16*.42)
        near(WaterFlecks.gain(30.0),.64)
        for (strength in 0..255) {
            val alpha=WaterFlecks.spillwayAlpha(strength)
            val base=(alpha shl 24) or 0x44c8f6
            var last=base
            for (v in listOf(.0,12.0,30.0)) {
                val tint=curtain.tint(base,.25,peak,v)
                val foam=curtain.sample(.25,peak)*WaterFlecks.gain(v)
                check(tint ushr 24 == alpha+(.17*255*foam).roundToInt())
                check((tint ushr 16 and 255)>(last ushr 16 and 255))
                for (shift in listOf(0,8,16,24)) check((tint ushr shift and 255) in (base ushr shift and 255)..255)
                last=tint
            }
        }
        check(curtain.tint(-1,.25,peak,100.0) ushr 24==255)
        for (i in 0..120) {
            val distance=i*.1
            val t=WaterFlecks.microTime(distance)
            near(distance,t/.6*(1+t/.6))
            near(WaterFlecks.microSpeed(t),(1+2*t/.6)/.6)
        }
        println("PASS: waterfall flecks, 256 flow strengths, launch/acceleration, joins, 80 s wrap and saturated alpha")
    }

    private fun jetProfile() {
        val out = JetSample()
        val up = Vec3(0.0,1.0,0.0)
        val origin = Vec3(12000000.0,51.0,-24.0)
        for (forward in listOf(true,false)) {
            val sign = if (forward) 1.0 else -1.0
            val sheet = JetSheet(origin)
            val lip = arrayOf(-1.0,.0,1.0)
            val launch = WetCoverage.launchRow(lip,forward) { it }!!
            for (d in listOf(.0,.5,2.0)) {
                val row = Array(3) { i -> object : JetVertex {
                    override val p = Vec3(launch[i]*(1-.25*d),.4*launch[i]*launch[i]-.2*d,sign*d)
                    override val bottom = p.subtract(up.scale(.08))
                    override val n = Vec3(-launch[i],1.0,.0).normalize()
                } }
                sheet.add(d,d/10,Vec3(.0,-d,10*sign),row)
            }
            check(!sheet.sample(Double.NaN,.0,out))
            for (d in listOf(.0,.5,1.0,2.0)) for (i in 0..4) {
                val side = i*.25
                check(sheet.sample(side,d*.5,out))
                near(out.x-origin.x,sign*(2*side-1)*(1-.25*d))
                near(out.y-origin.y,.4*abs(2*side-1)-.2*d); near(out.by,out.y-.08)
                near(out.z-origin.z,sign*d); near(out.width,2-.5*d)
                near(out.time,d/10); near(out.vy,-d); near(out.vz,10*sign)
                near(out.nx*out.nx+out.ny*out.ny+out.nz*out.nz,1.0)
            }
            // Turn the carrier 90 degrees about Y, then transport the reversed or forward
            // mouth down a vertical fall. Both skins must contract around the moving pivot.
            class Vertex(override val p: Vec3, override val bottom: Vec3, override val n: Vec3) : JetVertex
            val pivot = Vec3(1.5,.4,-2.0)
            val local = Array(3) { i -> Vertex(Vec3(i-1.0,.0,.0),Vec3(i-1.0,-.08,.0),up) }
            fun turn(v: Vec3) = Vec3(v.z,v.y,-v.x)
            val world = WetCoverage.launchRow(local,forward) {
                Vertex(turn(it.p).add(pivot),turn(it.bottom).add(pivot),turn(it.n))
            }!!
            val moved = JetSheet(origin)
            val velocity = Vec3(8*sign,.0,.0)
            val frame = JetTransport(velocity)
            moved.add(.0,.0,velocity,world)
            val fall = Vec3(.0,-32.0,.0)
            frame.advance(fall)
            val center = pivot.add(sign,-3.0,.0)
            val lower = Array(world.size) { i ->
                val v=world[i]
                Vertex(frame.point(v.p,pivot,center),frame.point(v.bottom,pivot,center),frame.direction(v.n))
            }
            moved.add(4.0,.25,fall,lower)
            val skins = (world + lower).flatMap { listOf(it,Vertex(it.bottom,it.bottom,it.n.scale(-1.0))) }
            val bounds = checkNotNull(WaterBounds.strip(origin,skins,0,skins.size))
            for (i in 0..16) {
                check(moved.sample(i/16.0,1-i/16.0,out))
                check(bounds.contains(out.x,out.y,out.z) && bounds.contains(out.bx,out.by,out.bz))
            }
            for (side in listOf(.0,1.0)) {
                check(moved.sample(side,1.0,out))
                near(out.z-origin.z,center.z+(.5-side)*sign); near(out.width,1.0)
                near(out.x-origin.x,center.x); near(out.y-origin.y,center.y)
                near(out.nx,sign); near(out.x-out.bx,.04*sign)
            }
        }
        val p = Vec3(1.0,.7,2.0)
        val halfway = JetSheet.poolShift(p,.0,.5,1.0)
        near(halfway,-.35); near(JetSheet.poolShift(p,.0,1.0,1.0),.0)
        near(JetSheet.poolShift(p,.0,.0,1.0),-.7)
        println("PASS jet sheet: curved lips, reversed rows, world offsets, nonuniform flight and pool transition")
    }

    @JvmStatic fun main(args: Array<String>) {
        WaterBoundsTest.run()
        WaterAnchorVersionsTest.run()
        stripPacking()
        flightCuts()
        atlasTiles()
        coordinates(); folding(); surfaceFlecks(); waterfallFlecks(); jetProfile()
        val frames = DoubleArray(6) { it * .5 }
        val parts = mutableListOf<Triple<Int, Double, Double>>()
        fun collect(vararg ranges: Pair<Double, Double>) {
            parts.clear()
            WetCoverage.clip(frames, ranges.asList(), { it.first }, { it.second }) { i, _, lo, hi ->
                parts += Triple(i, lo, hi)
            }
        }
        collect(.25 to 2.25)
        check(parts.map { it.first } == (0..4).toList() && parts.sumOf { it.third - it.second } == 2.0)
        collect(.25 to .375, .4 to .5, 2.0 to 2.25)
        check(parts.map { it.first } == listOf(0, 0, 4) && parts[1].second == .4)
        for (r in listOf(.35, .5, .6, 1.0, 20.0)) {
            val b = WetCoverage.bottom(r - .1, r * .85, .002, 16)
            check(b > 0 && b < r - .1 - .002)
        }
        val half = Math.PI/16
        check(kotlin.math.abs(WetCoverage.wallRay(.5,.5,half,half)-.5*kotlin.math.cos(half)) < 1e-9)
        check(kotlin.math.abs(WetCoverage.wallRay(.2,2.0,0.0,half)-.2) < 1e-9)
        check(WetCoverage.wallRay(.2,2.0,half,half) < .4)
        // All four swept faces must interpolate the same two row samples in the
        // same order, even on the underside where the column order reverses.
        val firstRow = setOf(0,3,4,7)
        WetCoverage.faces(true,true,false,false) { a,b,c,d ->
            check(a in firstRow && d in firstRow && b !in firstRow && c !in firstRow)
        }
        // Closed slices have each directed edge exactly once and its reverse once.
        val edges = hashSetOf<Pair<Int,Int>>()
        WetCoverage.faces(true,true,true,true) { a,b,c,d ->
            for (e in listOf(a to b,b to c,c to d,d to a)) check(edges.add(e))
        }
        check(edges.size == 24 && edges.all { (a,b) -> b to a in edges })
        var interior = 0
        WetCoverage.faces(false,false,false,false) { _,_,_,_ -> interior++ }
        check(interior == 2)
        val golden = listOf(14,45,44,24,54,4,34,75,55,25,5,74,35,64,65,22)
        for ((d,xy) in golden.withIndex()) {
            val bits = (0..3).sumOf { ((d shr it) and 1) shl (2*it+1) }
            check(FusionLayout.FULL.tile(85 or bits) == xy/10+(xy%10)*8)
        }
        val masks = (0..255).map { FusionLayout.FULL.tile(it) }.toSet()
        check(masks.size == 47 && 41 !in masks && 40 in masks)
        for (layout in FusionLayout.entries) for (m in 0..255) for (q in 0..3) {
            val t = layout.tile(m, q)
            check(t in 0 until layout.cols * layout.rows)
            check(t == layout.tile(FusionLayout.normalize(m), q))
        }
        check(FusionLayout.HORIZONTAL.tile(64) == 3 && FusionLayout.VERTICAL.tile(16) == 1)
        check(FusionLayout.COMPACT.tile(85) == 4 && FusionLayout.FULL.tile(255) == 18)
        check((0..3).map { FusionLayout.PIECED.tile(7, it) } == listOf(2, 1, 0, 3))
        val bytes = ByteArray(257 * 4097) { it.toByte() }
        val pages = FlowPages.split(bytes)
        val merge = FlowPages.Assembly(pages.size)
        for (i in pages.lastIndex downTo 1) check(merge.accept(i, pages[i]) == null)
        check(merge.accept(1, pages[1]) == null)
        check(runCatching { merge.accept(1, pages[1].clone().also { it[0]++ }) }.isFailure)
        check(merge.accept(0, pages[0])!!.contentEquals(bytes))
        for (length in listOf(1, FlowPages.MAX_BYTES - 1, FlowPages.MAX_BYTES,
            FlowPages.MAX_BYTES + 1, 2 * FlowPages.MAX_BYTES, bytes.size)) {
            val original = bytes.copyOf(length)
            var cursor = 0
            val chunks = FlowPages.read(length) {
                original.copyInto(it, 0, cursor, cursor + it.size)
                cursor += it.size
            }
            val other = FlowPages.split(original)
            check(cursor == length && chunks.size == other.size)
            val assembly = FlowPages.Assembly(chunks.size)
            for (index in chunks.indices.reversed()) {
                val chunk = chunks[index]
                check(chunk.contentEquals(other[index]))
                check(runCatching { assembly.offer(index, chunk, chunk.size - 1) }.isFailure)
                check(assembly.offer(index, chunk, chunk.size) == (index == 0))
                check(!assembly.offer(index, chunk.copyOf(), 0))
            }
            check(assembly.complete && assembly.bytes == length)
            val owned = assembly.pages()
            check(chunks.indices.all { owned[it] === chunks[it] })
        }
        check(runCatching { FlowPages.Assembly(2).pages() }.isFailure)
        // Streaming writes must charge all previous pages before requesting another byte.
        val page = ByteArray(FlowPages.MAX_BYTES)
        val full = MutableList(FlowPages.MAX_PAGES - 1) { page }
        var copied = 0
        check(runCatching { FlowPages.read(FlowPages.MAX_BYTES + 1, full) { copied++ } }.isFailure)
        check(copied == 0 && full.size == FlowPages.MAX_PAGES - 1)
        FlowPages.read(FlowPages.MAX_BYTES, full) { copied++ }
        check(copied == 1 && full.size == FlowPages.MAX_PAGES)
        check(runCatching { FlowPages.read(1, full) { copied++ } }.isFailure && copied == 1)
        val short = arrayListOf(ByteArray(1))
        check(runCatching { FlowPages.read(1, short) {} }.isFailure)
        check(runCatching { FlowPages.read(0) {} }.isFailure)
        check(runCatching { FlowPages.read(FlowPages.MAX_TOTAL + 1) {} }.isFailure)
        check(runCatching { FlowPages.Assembly(Int.MAX_VALUE) }.isFailure)
        check(runCatching { FlowPages.Assembly(1).accept(0, ByteArray(FlowPages.MAX_BYTES + 1)) }.isFailure)
        println("PASS wet coverage, wall clearance, 6 layouts x 256 masks x 4 quadrants, ${pages.size} pages")
    }
}
