package net.omori_sunny.create_waterparked.client.water.render

import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.flow.solver.FrozenEdge
import net.omori_sunny.create_waterparked.game.flow.solver.unwrap
import net.omori_sunny.create_waterparked.game.flow.solver.wall
import net.omori_sunny.create_waterparked.network.flow.ReplicatedEdge
import kotlin.math.*

/** V is only the static atlas baseline. T integrates the published speed, not the arbitration clock. */
internal object LiquidFlowCoordinates {
    private const val EPS = 1e-6
    private const val RING_COLUMNS = 24
    enum class Style(val foam: Double) {
        WATER(1.0), LAVA(.0), HONEY(.18), CHOCOLATE(.28), POTION(.60), GENERIC(.35);
        companion object {
            fun of(category: FluidCategory) = when (category) {
                FluidCategory.WATER -> WATER
                FluidCategory.LAVA -> LAVA
                FluidCategory.HONEY -> HONEY
                FluidCategory.CHOCOLATE -> CHOCOLATE
                FluidCategory.POTION -> POTION
                else -> GENERIC
            }
        }
    }

    fun wavelength(speed: Double) = (max(speed,2.0)/2).pow(.34).coerceIn(1.0,2.2)
    fun jetTime(t: Double,elapsed: Double,start: Double) = t+(elapsed-start)
    fun smooth(x: Double) = x.coerceIn(0.0,1.0).let { it*it*(3-2*it) }
    fun mirror(x: Double) = 1-abs(x-2*floor(x*.5)-1)

    /** Split [A,B,B,A] only at strict interior integers, in original winding order. */
    inline fun split(a: Double,b: Double, emit: (Double,Double,Double,Double)->Unit) {
        val delta = b-a
        if (!delta.isFinite() || abs(delta)>65536.0 || abs(a)>1e14) return
        val step = if (delta>0) 1.0 else -1.0
        var cut = if (delta>0) floor(a)+1 else ceil(a)-1
        var t = 0.0
        var uv = mirror(a)
        while ((b-cut)*step>0) {
            val next = (cut-a)/delta
            val edge = mirror(cut)
            if (next>t && next<1.0) {
                emit(t,next,uv,edge)
                uv = edge
                t = next
            }
            cut += step
        }
        emit(t,1.0,uv,mirror(b))
    }
    inline fun splitQuad(a: Double,b: Double,emit: (Int,Int,Double,Double)->Unit) {
        split(a,b) { ta,tb,va,vb ->
            emit(0,1,ta,va); emit(0,1,tb,vb); emit(3,2,tb,vb); emit(3,2,ta,va)
        }
    }

    /** Store both walls in the seam, not references back into an old snapshot. The polygon count
     * is intentionally late-bound: changing polygonScale invalidates meshes, not flow snapshots. */
    class Wall(val frame: Frame, val interval: ClosedFloatingPointRange<Double>) {
        override fun equals(other: Any?) = other is Wall && interval == other.interval &&
            frame.profile.contentEquals(other.frame.profile) && frame.copy(profile=null) == other.frame.copy(profile=null)
        override fun hashCode() = 31*frame.center.hashCode()+interval.hashCode()
        fun angle(v: RingVertex): Double {
            val radial = v.bottom.subtract(frame.center)
            return unwrap(atan2(radial.dot(frame.up),radial.dot(frame.lateral)),(interval.start+interval.endInclusive)*.5)
        }
        fun limit(angle: Double,bottom: Double,sides: Int): Double {
            val step = 2*PI/sides
            val start = PI/2+floor((angle-PI/2)/step)*step
            val a = max(interval.start,start); val b = min(interval.endInclusive,start+step)
            val ray = WetCoverage.wallRay(frame.wall(a),frame.wall(b),angle-a,b-angle)
            return min(WetCoverage.bottom(frame.wall(angle),bottom,.002,sides),max(0.0,ray-.002))
        }
        fun inset(v: RingVertex,sides: Int): Double {
            val r = v.bottom.distanceTo(frame.center)
            return r-limit(angle(v),r,sides)
        }
    }
    data class Port(val anchor: Long,val revision: Long,val frame: FlowFrame,val section: SurfaceCrossSection,
                    val time: Double,val vertices: List<RingVertex>,val wall: Wall,val dTimeDs: Double=1/max(.05,section.speed)) {
        val reversed = frame.left.dot(wall.frame.lateral)<0
    }
    data class Joint(val section: SurfaceCrossSection,val reversed: Boolean=false,
                     val vertices: List<RingVertex> = emptyList(),val walls: List<Wall> = emptyList()) {
        val ring get() = vertices.isNotEmpty()
        fun vertex(i: Int,sides: Int): RingVertex? {
            if (!ring) return null
            val v = vertices[if (reversed) vertices.lastIndex-i else i]
            val delta = v.normal.scale(max(walls[0].inset(v,sides),walls[1].inset(v,sides)))
            return v.copy(surface=v.surface.add(delta),bottom=v.bottom.add(delta))
        }
    }

    /** The fluid token is compared for equality only; no registry or client is needed to join runs. */
    data class Span(val edge: SlideEdgeKey,val index: Int,val sign: Int,val run: Long,val source: Long,
                    val fluid: Any,val samples: List<SurfaceCrossSection>,val low: Port?=null,val high: Port?=null,
                    val length: Double=samples.last().s,val jet: Boolean=false) {
        val entry get() = if (sign<0) samples.last() else samples.first()
        val exit get() = if (sign<0) samples.first() else samples.last()
    }
    fun spans(data: ReplicatedEdge,geometry: FrozenEdge?): List<Span> {
        val field = data.field
        if (geometry == null) return emptyList()
        return field.wetSpans.mapIndexedNotNull { index,run ->
            if (run.sections.size<2 || run.sections.first().s!=run.s0 || run.sections.last().s!=run.s1) return@mapIndexedNotNull null
            fun port(section: SurfaceCrossSection,anchor: Long): Port? {
                val ring = field.junctions.singleOrNull { it.runId==run.runId && it.fluidKey==run.fluidKey && it.anchor==anchor } ?: return null
                val interval = geometry.interval(section.centerAngle) ?: return null
                return Port(anchor,ring.geometryRev,ring.frame,ring.section,ring.phase,ring.vertices,Wall(geometry.frame(section.s),interval),ring.dTimeDs)
            }
            Span(field.edge,index,run.flowSign,run.runId,run.sourceId,run.fluidKey,run.sections,
                if (run.s0==0.0) port(run.sections.first(),field.edge.primaryStart) else null,
                if (run.s1==field.length) port(run.sections.last(),field.edge.primaryEnd) else null,field.length,
                field.exits.any { it.flight.size>=2 && it.runId==run.runId && it.fluid.key==run.fluidKey &&
                    it.s==(if (run.flowSign<0) run.s0 else run.s1) })
        }
    }

    class Shape(val coordinates: List<Track?>)
    fun shape(coordinates: List<Track?>,prior: Shape?) = prior?.takeIf { it.coordinates==coordinates } ?: Shape(coordinates)

    data class Basis(val base: Double,val flip: Boolean,val width: Double,val columns: Int,val lowGuard: Double,val highGuard: Double,
                     val low: Joint?,val high: Joint?,val sign: Int,val length: Double,val samples: List<SurfaceCrossSection>,
                     val timeBase: Double,val lipDistance: Double) {
        val lowSpeed = low?.section?.speed ?: samples.first().speed
        val highSpeed = high?.section?.speed ?: samples.last().speed
        val transition = min(.25,(samples.last().s-samples.first().s)*.5)
    }
    class Track(val basis: Basis) {
        private val samples = basis.samples
        private val density = DoubleArray(samples.size) { 1/wavelength((joint(samples[it].s)?.section ?: samples[it]).speed) }
        private val prefix = DoubleArray(samples.size)
        val knots: DoubleArray
        private val speeds: DoubleArray
        private val times: DoubleArray
        init {
            val step = if (basis.sign<0) -1 else 1
            val start = if (step<0) samples.lastIndex else 0
            prefix[start] = basis.base
            for (i in 1..samples.lastIndex) {
                val j = start+i*step; val k = j-step
                prefix[j] = prefix[k]+abs(samples[j].s-samples[k].s)*(density[k]+density[j])*.5
            }
            val lo=samples.first().s; val hi=samples.last().s
            val positions=samples.mapTo(sortedSetOf()) { it.s }
            if (basis.lowSpeed!=samples.first().speed) positions.add(lo+basis.transition)
            if (basis.highSpeed!=samples.last().speed) positions.add(hi-basis.transition)
            if (basis.lipDistance<.35) {
                for (d in listOf(.175,.35)) {
                    val pos=(if (basis.sign<0) lo else hi)-basis.sign*(d-basis.lipDistance)
                    if (pos>lo && pos<hi) positions.add(pos)
                }
            }
            fun raw(s: Double): Double {
                val i=samples.binarySearchBy(s) { it.s }
                val v=if (i>=0) samples[i].speed else {
                    val a=samples[-i-2]; val b=samples[-i-1]
                    LiquidAdvection.mix(a.speed,b.speed,(s-a.s)/(b.s-a.s))
                }
                return when {
                    basis.lowSpeed!=samples.first().speed && s-lo<basis.transition -> LiquidAdvection.mix(basis.lowSpeed,v,smooth((s-lo)/basis.transition))
                    basis.highSpeed!=samples.last().speed && hi-s<basis.transition -> LiquidAdvection.mix(basis.highSpeed,v,smooth((hi-s)/basis.transition))
                    else -> v
                }
            }
            val points=ArrayList<Double>(); val rates=ArrayList<Double>()
            fun add(s: Double,v: Double) {
                if (points.isNotEmpty()) {
                    val a=points.last(); val u=rates.last()
                    if ((u<.1 && v>.1 || u>.1 && v<.1)) {
                        val c=a+(s-a)*(.1-u)/(v-u)
                        if (c>a && c<s) add(c,.1)
                    }
                }
                points.add(s); rates.add(v)
            }
            for (s in positions) add(s,raw(s))
            knots=points.toDoubleArray(); speeds=DoubleArray(rates.size) { max(.1,rates[it]) }; times=DoubleArray(knots.size)
            if (basis.sign!=0) {
                val origin=if (step<0) knots.lastIndex else 0
                times[origin]=basis.timeBase
                for (n in 1..knots.lastIndex) {
                    val j=origin+n*step; val k=j-step
                    times[j]=times[k]+LiquidAdvection.integral(abs(knots[j]-knots[k]),speeds[k],speeds[j])
                }
            }
        }
        fun speed(s: Double): Double {
            if (basis.sign==0) return .0
            val i=knots.binarySearch(s)
            if (i>=0) return speeds[i]
            val a=-i-2
            return LiquidAdvection.mix(speeds[a],speeds[a+1],(s-knots[a])/(knots[a+1]-knots[a]))
        }
        fun transportTime(s: Double): Double {
            if (basis.sign==0) return .0
            val i=knots.binarySearch(s)
            if (i>=0) return times[i]
            val a=if (basis.sign<0) -i-1 else -i-2; val b=a+basis.sign
            val h=abs(knots[b]-knots[a])
            return times[a]+LiquidAdvection.integral(h,speeds[a],speeds[b],abs(s-knots[a])/h)
        }
        fun lip(s: Double) = 1-smooth((basis.lipDistance+abs(s-(if (basis.sign<0) knots.first() else knots.last())))/.35)
        fun joint(s: Double) = when(s) {
            samples.first().s -> basis.low
            samples.last().s -> basis.high
            else -> null
        }
        fun v(s: Double): Double {
            if (basis.sign==0) return s
            val k = samples.binarySearchBy(s) { it.s }
            if (k>=0) return prefix[k]
            val i = if (basis.sign<0) -k-1 else -k-2
            val j = i+basis.sign
            val h = abs(samples[j].s-samples[i].s); val x = abs(s-samples[i].s)/h
            return prefix[i]+h*(density[i]*x+(density[j]-density[i])*x*x*.5)
        }
        fun time(s: SurfaceCrossSection) = transportTime(s.s)
        fun fade(s: Double) = smooth(5*min(basis.lowGuard+(s-samples.first().s),basis.highGuard+(samples.last().s-s)))
        fun xi(i: Int,n: Int) = (if (basis.flip) n-i else i).toDouble()/n
        fun repeats(columns: Int) = (1..columns).filter { columns%it==0 }.minBy { abs(it-basis.width) }
        private inline fun blend(s: SurfaceCrossSection,value: (SurfaceCrossSection,Boolean)->Double): Double {
            val local = value(s,false)
            val dist = min(s.s-samples.first().s,samples.last().s-s.s)
            val j = (if (s.s-samples.first().s <= samples.last().s-s.s) basis.low else basis.high) ?: return local
            val len = min(1.0,min(basis.length*.45,(samples.last().s-samples.first().s)*.5))
            if (dist>=len) return local
            val common = value(j.section,j.reversed)
            return common+(local-common)*smooth(dist/len)
        }
        fun bank(s: SurfaceCrossSection) = blend(s) { section,rev ->
            if (basis.flip xor rev) -section.bankIntensity else section.bankIntensity
        }
        fun slope(s: SurfaceCrossSection) = blend(s) { section,_ -> section.slope }
    }

    private class Node(val span: Span) {
        var previous: Node? = null
        var next: Node? = null
        var start: Joint? = null
        var end: Joint? = null
        var endGuard = 0.0
        var lipDistance = .35
        var visited = false
        fun link(to: Node,a: Joint,b: Joint=a) {
            if (next!=null || to.previous!=null) return
            next=to; to.previous=this; end=a; to.start=b
        }
    }
    private data class RingKey(val space: FlowSpaceKey,val revision: Long,val anchor: Long,val run: Long,val fluid: Any)
    private class Ports {
        val entries = ArrayList<Node>()
        val exits = ArrayList<Node>()
        fun link() {
            val from = exits.singleOrNull() ?: return
            val to = entries.singleOrNull() ?: return
            val a = from.span; val b = to.span
            val p = (if (a.sign<0) a.low else a.high) ?: return
            val q = (if (b.sign<0) b.high else b.low) ?: return
            if (a.edge==b.edge || a.source!=b.source || a.jet || p.vertices.lastIndex!=RING_COLUMNS || p.vertices!=q.vertices || p.frame!=q.frame || abs(p.time-q.time)>EPS ||
                abs(p.dTimeDs-q.dTimeDs)>EPS ||
                abs(a.exit.travelTime-p.time)>EPS || abs(b.entry.travelTime-p.time)>EPS ||
                p.wall.frame.tangent.dot(q.wall.frame.tangent)*a.sign*b.sign<.97) return
            val walls = listOf(p.wall,q.wall)
            if (walls.any { wall -> p.vertices.any { wall.angle(it) !in wall.interval } }) {
                System.getLogger("create_waterparked").log(System.Logger.Level.DEBUG,"Keeping liquid caps at incompatible walls: ${p.anchor}")
                return
            }
            val shared = Joint(p.section.copy(travelTime=p.time),p.reversed,p.vertices,walls)
            from.link(to,shared,shared.copy(reversed=q.reversed))
        }
    }

    /** O(spans + samples), independent of the packet's map order. Only exact descriptions reuse a
     * prefix: a flight-only update therefore keeps the old Track, an upstream speed edit cannot. */
    fun connect(spans: List<Span>,old: Map<SlideEdgeKey,List<Track?>> = emptyMap()): Map<SlideEdgeKey,List<Track?>> {
        val nodes = spans.map(::Node)
        val edges = nodes.groupBy { it.span.edge }
        val output = edges.mapValues { (_,list) -> MutableList<Track?>(list.maxOf { it.span.index }+1) { null } }
        val ports = HashMap<RingKey,Ports>()
        for (list in edges.values) {
            val indexed = list.associateBy { it.span.index }
            for (n in list) {
                val a = n.span
                if (a.sign==0) continue
                fun register(p: Port?,entry: Boolean) {
                    if (p==null) return
                    val group = ports.getOrPut(RingKey(a.edge.space,p.revision,p.anchor,a.run,a.fluid)) { Ports() }
                    (if (entry) group.entries else group.exits).add(n)
                }
                register(a.low,a.sign>0); register(a.high,a.sign<0)
                val next = indexed[a.index+a.sign] ?: continue
                val b = next.span
                if (a.jet || a.sign!=b.sign || a.run!=b.run || a.source!=b.source || a.fluid!=b.fluid ||
                    abs(a.exit.s-b.entry.s)>EPS || abs(a.exit.travelTime-b.entry.travelTime)>EPS) continue
                n.link(next,Joint(a.exit.copy(speed=(a.exit.speed+b.entry.speed)*.5)))
            }
        }
        ports.values.forEach { it.link() }
        fun walk(root: Node) {
            val first = root.span.entry
            val width = 2*first.surfaceRadius*first.halfAngle
            var columns = 0
            var tail = root
            while (tail.next!=null) {
                if (tail.end?.ring==true) columns = RING_COLUMNS
                tail = tail.next!!
            }
            // Short spans may lie inside the lip's 0.2-block fade. Carry that distance across
            // internal joins so both copies of the row displace by exactly the same amount.
            var cursor: Node? = tail
            var guard = 0.0
            var lip = if (tail.span.jet) .0 else .35
            while (cursor!=null) {
                val n = cursor
                n.lipDistance=lip
                lip=min(.35,lip+abs(n.span.exit.s-n.span.entry.s))
                n.endGuard = if (n.end?.ring==true) 0.0 else guard
                guard = min(.2,n.endGuard+abs(n.span.exit.s-n.span.entry.s))
                cursor = n.previous
            }
            var base = 0.0; var flip = root.span.sign<0; var timeBase=first.travelTime
            guard = 0.0
            cursor = root
            while (cursor!=null) {
                val n = cursor; val s = n.span
                if (n.start?.ring==true) guard=0.0
                val basis = Basis(base,flip,width,columns,if (s.sign<0) n.endGuard else guard,
                    if (s.sign<0) guard else n.endGuard,if (s.sign<0) n.end else n.start,
                    if (s.sign<0) n.start else n.end,s.sign,s.length,s.samples,timeBase,n.lipDistance)
                guard = min(.2,guard+abs(s.exit.s-s.entry.s))
                val track = old[s.edge]?.getOrNull(s.index)?.takeIf { it.basis==basis } ?: Track(basis)
                output.getValue(s.edge)[s.index] = track
                n.visited = true
                base = track.v(s.exit.s)
                timeBase = track.transportTime(s.exit.s)
                cursor = n.next
                flip = flip xor (n.end?.reversed==true) xor (cursor?.start?.reversed==true)
            }
        }
        for (n in nodes) if (n.previous==null) walk(n)
        for (n in nodes.filterNot { it.visited }.sortedWith(compareBy({ it.span.edge.minPacked },{ it.span.edge.maxPacked },{ it.span.edge.branch },{ it.span.index }))) {
            if (n.visited) continue
            val prev = n.previous!!
            prev.next=null; prev.end=null; n.previous=null; n.start=null
            System.getLogger("create_waterparked").log(System.Logger.Level.WARNING,"Breaking cyclic liquid texture path at ${n.span.edge}")
            walk(n)
        }
        return output
    }
}
