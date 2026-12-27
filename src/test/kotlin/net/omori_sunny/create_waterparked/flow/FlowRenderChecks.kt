package net.omori_sunny.create_waterparked.flow

import net.minecraft.world.phys.Vec3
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
        val launch=Flow.connect(listOf(b,c.copy(jet=true)))
        val lip=launch.getValue(c.edge)[0]!!
        near(lip.lip(.0),1.0); near(lip.lip(.35),.0); near(lip.fade(.0),.0)
        val jetChange=Flow.connect(listOf(b,c.copy(jet=true)),launch)
        check(jetChange.getValue(c.edge)[0]===lip)
        check(Flow.connect(listOf(b,c),launch).getValue(c.edge)[0]!==lip)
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
                for (side in listOf(.0,.8,-.9,1.0)) {
                    row.set(.0,3.0,a,t,1.0)
                    val foam=row.foam(.33,side,.2,.8,.0,.0,true,false)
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
            moved.add(4.0,.25,fall,Array(world.size) { i ->
                val v=world[i]
                Vertex(frame.point(v.p,pivot,center),frame.point(v.bottom,pivot,center),frame.direction(v.n))
            })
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
        check(runCatching { FlowPages.Assembly(Int.MAX_VALUE) }.isFailure)
        check(runCatching { FlowPages.Assembly(1).accept(0, ByteArray(FlowPages.MAX_BYTES + 1)) }.isFailure)
        println("PASS wet coverage, wall clearance, 6 layouts x 256 masks x 4 quadrants, ${pages.size} pages")
    }
}
