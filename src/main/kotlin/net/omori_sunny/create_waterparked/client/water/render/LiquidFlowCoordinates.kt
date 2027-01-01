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
    private val EMPTY_VALUES = DoubleArray(0)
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
        val reversed = frame.tangent.dot(wall.frame.tangent)<0
    }
    data class Joint(val section: SurfaceCrossSection,val reversed: Boolean=false,
                     val vertices: List<RingVertex> = emptyList(),val walls: List<Wall> = emptyList()) {
        val ring get() = vertices.isNotEmpty()
        fun vertex(i: Int,sides: Int,columns: Int=RING_COLUMNS): RingVertex? {
            if (!ring) return null
            val at = i*(RING_COLUMNS/columns)
            val v = vertices[if (reversed) vertices.lastIndex-at else at]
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
    fun appendSpans(data: ReplicatedEdge,geometry: FrozenEdge?,out: MutableList<Span>) {
        val field = data.field
        if (geometry == null) return
        field.wetSpans.mapIndexedNotNullTo(out) { index,run ->
            if (run.sections.size<2 || run.sections.first().s!=run.s0 || run.sections.last().s!=run.s1) return@mapIndexedNotNullTo null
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
        private val density = if (basis.sign==0) EMPTY_VALUES else
            DoubleArray(samples.size) { 1/wavelength((joint(samples[it].s)?.section ?: samples[it]).speed) }
        private val prefix = if (basis.sign==0) EMPTY_VALUES else DoubleArray(samples.size)
        val knots: DoubleArray
        private val speeds: DoubleArray
        private val times: DoubleArray
        private fun crossesFloor(a: Double,b: Double) = a<.1 && b>.1 || a>.1 && b<.1
        init {
            val moving = basis.sign!=0
            val step = if (basis.sign<0) -1 else 1
            val start = if (step<0) samples.lastIndex else 0
            if (moving) prefix[start] = basis.base
            var crossings = 0
            for (i in 1..samples.lastIndex) {
                val j = start+i*step; val k = j-step
                val a = samples[k]; val b = samples[j]
                if (moving) prefix[j] = prefix[k]+abs(b.s-a.s)*(density[k]+density[j])*.5
                if (crossesFloor(a.speed,b.speed)) crossings++
            }
            val lo=samples.first().s; val hi=samples.last().s
            // WetSpan guarantees strictly increasing samples. Merge at most four extra
            // transition positions, then insert each .1 speed crossing as we pass it.
            val blendLow = basis.lowSpeed!=samples.first().speed
            val blendHigh = basis.highSpeed!=samples.last().speed
            val cuts=if (blendLow || blendHigh || basis.lipDistance<.35) DoubleArray(4) else EMPTY_VALUES
            var cutCount=0
            if (blendLow) cuts[cutCount++]=lo+basis.transition
            if (blendHigh) cuts[cutCount++]=hi-basis.transition
            if (basis.lipDistance<.35) for (i in 1..2) {
                val pos=(if (basis.sign<0) lo else hi)-basis.sign*(.175*i-basis.lipDistance)
                if (pos>lo && pos<hi) cuts[cutCount++]=pos
            }
            if (cutCount>1) cuts.sort(0,cutCount)
            // With no joint or lip cuts, only the crossings counted above can add
            // knots. A transition can change rates, so keep the full bound there.
            val capacity=if (cutCount==0) samples.size+crossings else 2*(samples.size+cutCount)-1
            val points=DoubleArray(capacity)
            val rates=DoubleArray(points.size)
            var count=0
            fun add(s: Double,raw: Double) {
                if (count>0 && points[count-1]==s) return
                val v=when {
                    blendLow && s-lo<basis.transition -> LiquidAdvection.mix(basis.lowSpeed,raw,smooth((s-lo)/basis.transition))
                    blendHigh && hi-s<basis.transition -> LiquidAdvection.mix(basis.highSpeed,raw,smooth((hi-s)/basis.transition))
                    else -> raw
                }
                if (count>0) {
                    val a=points[count-1]; val u=rates[count-1]
                    if (crossesFloor(u,v)) {
                        val c=a+(s-a)*(.1-u)/(v-u)
                        if (c>a && c<s) {
                            points[count]=c; rates[count]=.1; count++
                        }
                    }
                }
                points[count]=s; rates[count]=v; count++
            }
            var cut=0
            for (i in samples.indices) {
                val b=samples[i]
                while (cut<cutCount && cuts[cut]<b.s) {
                    val s=cuts[cut++]
                    val a=samples[i-1]
                    add(s,LiquidAdvection.mix(a.speed,b.speed,(s-a.s)/(b.s-a.s)))
                }
                add(b.s,b.speed)
            }
            knots=if (count==points.size) points else points.copyOf(count)
            speeds=when {
                !moving -> EMPTY_VALUES
                count==rates.size -> rates
                else -> rates.copyOf(count)
            }
            times=if (moving) DoubleArray(count) else EMPTY_VALUES
            if (moving) {
                for (i in speeds.indices) speeds[i]=max(.1,speeds[i])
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
            val k = samples.sectionIndex(s)
            if (k>=0) return prefix[k]
            val i = if (basis.sign<0) -k-1 else -k-2
            val j = i+basis.sign
            val h = abs(samples[j].s-samples[i].s); val x = abs(s-samples[i].s)/h
            return partialV(i,j,h,x)
        }

        private fun partialV(i: Int, j: Int, h: Double, x: Double) =
            prefix[i]+h*(density[i]*x+(density[j]-density[i])*x*x*.5)

        /** Locate an atlas fold using the same 42 bisections as the renderer.
         * A mesh strip normally lies between two neighboring samples. Find them
         * once, falling back to v() for other spans or exact endpoint rounding. */
        fun atlasCut(start: Double, end: Double, target: Double, increasing: Boolean): Double {
            if (basis.sign == 0) return bisect(start,end,target,increasing) { it }
            val k = samples.sectionIndex(start)
            val left = if (k >= 0) k else -k-2
            if (left < 0 || left >= samples.lastIndex || end > samples[left+1].s)
                return bisect(start,end,target,increasing) { v(it) }
            val lo = samples[left].s
            val hi = samples[left+1].s
            val h = hi-lo
            val i = if (basis.sign < 0) left+1 else left
            val j = i+basis.sign
            val origin = samples[i].s
            return bisect(start,end,target,increasing) { s ->
                if (s > lo && s < hi) partialV(i,j,h,abs(s-origin)/h) else v(s)
            }
        }

        private inline fun bisect(start: Double, end: Double, target: Double, increasing: Boolean,
                                  value: (Double) -> Double): Double {
            var l = start
            var r = end
            repeat(42) {
                val m = (l+r)*.5
                if ((value(m)<target)==increasing) l=m else r=m
            }
            return (l+r)*.5
        }
        fun time(s: SurfaceCrossSection) = transportTime(s.s)
        fun fade(s: Double) = smooth(5*min(basis.lowGuard+(s-samples.first().s),basis.highGuard+(samples.last().s-s)))
        fun xi(i: Int,n: Int) = (if (basis.flip) n-i else i).toDouble()/n
        /** A shared 24-interval cross section supports exact strides of 1, 2
         * and 3. Use the same stride along the whole connected run, including
         * reversed curves, without forcing high-detail meshes at every setting. */
        fun columns(sides: Int) = when {
            basis.columns==0 -> (sides/2).coerceIn(8,48)
            sides<=8 -> RING_COLUMNS/3
            sides<=16 -> RING_COLUMNS/2
            else -> RING_COLUMNS
        }
        fun repeats(columns: Int): Int {
            var best = 1
            for (i in 2..columns) if (columns%i==0 && abs(i-basis.width)<abs(best-basis.width)) best = i
            return best
        }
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
    private data class RingKey(val space: FlowSpaceKey,val revision: Long,val anchor: Long,val fluid: Any)
    private class Endpoint(val node: Node, val port: Port, val entry: Boolean) {
        val sample get() = if (entry) node.span.entry else node.span.exit
        val intoNode get() = if (entry) -node.span.sign else node.span.sign
        fun pin(joint: Joint) {
            if (entry) node.start = joint else node.end = joint
        }
    }
    private class Ports {
        val ends = ArrayList<Endpoint>(2)
        fun link() {
            if (ends.size!=2) return
            val from = if (ends[0].entry) ends[1] else ends[0]
            val to = if (ends[0].entry) ends[0] else ends[1]
            val a = from.node.span; val b = to.node.span
            val p = from.port; val q = to.port
            if (a.edge==b.edge || !from.entry && a.jet || !to.entry && b.jet ||
                (a.run==b.run)!=(a.source==b.source) ||
                p.vertices.lastIndex!=RING_COLUMNS || p.vertices!=q.vertices || p.frame!=q.frame ||
                p.section!=q.section || abs(p.dTimeDs-q.dTimeDs)>EPS ||
                abs(from.sample.travelTime-p.time)>EPS || abs(to.sample.travelTime-q.time)>EPS ||
                a.run==b.run && abs(p.time-q.time)>EPS ||
                p.wall.frame.tangent.dot(q.wall.frame.tangent)*from.intoNode*to.intoNode > -.97) return
            val walls = listOf(p.wall,q.wall)
            if (walls.any { wall -> p.vertices.any { wall.angle(it) !in wall.interval } }) {
                System.getLogger("create_waterparked").log(System.Logger.Level.DEBUG,"Keeping liquid caps at incompatible walls: ${p.anchor}")
                return
            }
            val shared = Joint(p.section.copy(travelTime=p.time),p.reversed,p.vertices,walls)
            val other = shared.copy(reversed=q.reversed)
            if (from.entry != to.entry) from.node.link(to.node,shared,other)
            else {
                // A dividing or colliding stream shares a physical cross section,
                // but the two transport clocks must still run independently.
                from.pin(shared)
                to.pin(other)
            }
        }
    }

    /** Join only actual contact. A dry interval, a free jet or different materials
     * retain their end caps. A change of source also changes the published run id. */
    private fun joinIntervals(from: Node, to: Node) {
        val a = from.span; val b = to.span
        if (a.jet || a.fluid!=b.fluid || b.sign==0 || (a.run==b.run)!=(a.source==b.source)) return
        val meeting = a.sign!=b.sign
        if (meeting && (a.run==b.run || b.jet || a.sign<0)) return
        val left = a.exit; val right = if (meeting) b.exit else b.entry
        if (left.s!=right.s || a.run==b.run && abs(left.travelTime-right.travelTime)>EPS) return
        val angle = unwrap(right.centerAngle,left.centerAngle)
        val lo = max(left.centerAngle-left.halfAngle,angle-right.halfAngle)
        val hi = min(left.centerAngle+left.halfAngle,angle+right.halfAngle)
        if (hi-lo<1e-4) return
        val thickness = min(left.thickness,right.thickness)
        val joint = Joint(left.copy(centerAngle=(lo+hi)*.5,halfAngle=(hi-lo)*.5,
            surfaceRadius=left.surfaceRadius+left.thickness-thickness,thickness=thickness,
            speed=(left.speed+right.speed)*.5))
        if (!meeting) from.link(to,joint)
        else {
            from.end = joint
            to.end = joint
        }
    }

    /** O(spans + samples), independent of the packet's map order. Only exact descriptions reuse a
     * prefix: a flight-only update therefore keeps the old Track, an upstream speed edit cannot. */
    fun connect(spans: List<Span>,old: Map<SlideEdgeKey,List<Track?>> = emptyMap()) =
        connect(spans) { old[it] }

    fun connect(spans: List<Span>,lookup: (SlideEdgeKey) -> List<Track?>?): Map<SlideEdgeKey,List<Track?>> {
        val nodes = spans.map(::Node)
        val edges = nodes.groupBy { it.span.edge }
        val output = edges.mapValues { (_,list) -> MutableList<Track?>(list.maxOf { it.span.index }+1) { null } }
        val ports = HashMap<RingKey,Ports>()
        for (list in edges.values) {
            val indexed = if (list.size == 1) emptyMap() else list.associateBy { it.span.index }
            for (n in list) {
                val a = n.span
                if (a.sign==0) continue
                fun register(p: Port?,entry: Boolean) {
                    if (p==null) return
                    val group = ports.getOrPut(RingKey(a.edge.space,p.revision,p.anchor,a.fluid)) { Ports() }
                    group.ends.add(Endpoint(n,p,entry))
                }
                register(a.low,a.sign>0); register(a.high,a.sign<0)
                val next = indexed[a.index+a.sign] ?: continue
                joinIntervals(n,next)
            }
        }
        ports.values.forEach { it.link() }
        fun walk(root: Node) {
            val first = root.span.entry
            val width = 2*first.surfaceRadius*first.halfAngle
            var columns = if (root.start?.ring==true) RING_COLUMNS else 0
            var tail = root
            while (tail.next!=null) {
                if (tail.end?.ring==true) columns = RING_COLUMNS
                tail = tail.next!!
            }
            if (tail.end!=null) columns = RING_COLUMNS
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
                val track = lookup(s.edge)?.getOrNull(s.index)?.takeIf { it.basis==basis } ?: Track(basis)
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
            // A closed loop needs a texture origin, but cutting the graph must
            // not add a pair of end caps to its physically continuous ring.
            prev.next=null; n.previous=null
            walk(n)
        }
        return output
    }
}
