package net.omori_sunny.create_waterparked.game.flow.solver

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.game.flow.api.*
import kotlin.math.*

internal data class FlowSource(val node: Long, val fluid: SlideFluidSpec, val q: Double,
                               val id: Long = node, val initialSpeed: Double = 4.0,
                               val target: SlideEdgeKey? = null, val distance: Double = 0.0,
                               val elapsed: Double = 0.0, val visited: Set<SlideEdgeKey> = emptySet(),
                               val initialRadial: Vec3? = null)

/** Steady directed paths. A traversal owns a continuous interval, not a set of bucket hits. */
internal class SweptFlowSolver(private val edges: List<FrozenEdge>,private val maxDistance: Double,
                               friction: Double,private val segment: Double,private val maxSpeed: Double) {
    private val drag = -ln(max(1e-6,1-friction))/.03
    private val nodes = HashMap<Long,MutableList<FrozenEdge>>()
    init {
        for (edge in edges) {
            nodes.getOrPut(edge.key.primaryStart) { ArrayList() }.add(edge)
            nodes.getOrPut(edge.key.primaryEnd) { ArrayList() }.add(edge)
        }
    }
    private data class Path(val edge: FrozenEdge,val source: FlowSource,val sign: Int,val samples: List<SurfaceCrossSection>,val spill: Boolean) {
        val lo = samples.first().s
        val hi = samples.last().s
        private inline fun sample(s: Double, value: (SurfaceCrossSection) -> Double): Double {
            val i = samples.sectionIndex(s)
            if (i >= 0) return value(samples[i])
            val a = samples[-i-2]; val b = samples[-i-1]
            val t = (s-a.s)/(b.s-a.s)
            val x = value(a)
            return x+(value(b)-x)*t
        }
        fun speed(s: Double) = sample(s) { it.speed }
        fun arrival(s: Double) = sample(s) { it.travelTime }

        /** At a split, inherit the lower sample's angle as in the uncut path. */
        fun angle(s: Double): Double {
            val i = samples.sectionIndex(s)
            return samples[if (i >= 0) i else -i-2].centerAngle
        }
    }

    private fun trace(edge: FrozenEdge,src: FlowSource): Path? {
        val sign = if (edge.key.primaryStart == src.node) 1 else -1
        val distance = min(edge.length,maxDistance-src.distance)
        if (distance <= 1e-7) return null
        var speed = src.initialSpeed.coerceIn(.0,maxSpeed)
        var elapsed = src.elapsed
        val mu = src.fluid.relativeViscosity
        val k = FlowMath.flowDrag(drag,src.fluid.category)*sqrt(mu)
        val sampler = SurfaceProfileBuilder.SectionSampler(edge,sign,src.q,mu)
        val sections = ArrayList<SurfaceCrossSection>()
        fun arc(d: Double) = if (sign == 1) d else (edge.length-d).coerceAtLeast(0.0)
        fun push(d: Double): Boolean {
            val prev = sections.lastOrNull()
            val section = sampler.sample(
                arc(d), speed, elapsed, prev,
                if (prev == null) src.initialRadial else null
            ) ?: return false
            sections.add(section)
            return true
        }
        if (!push(0.0)) return null
        var spill = false
        // Integrate gravity and drag together, including the exact cap/stop event.
        val step = FlowMath.CellIntegrator(k,maxSpeed)
        var center = edge.center(arc(.0))
        FlowMath.sweepWhile(.0,distance,min(.5,segment*.5)) { lo,hi ->
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val previous = center
            center = edge.center(arc(hi))
            val ds = hi-lo
            val g = edge.gravity.dot(center.subtract(previous))/ds
            step.advance(speed,g,ds)
            val startTime = elapsed
            if (step.capDistance > 1e-9 && step.capDistance < ds-1e-9) {
                speed = maxSpeed
                elapsed = startTime + step.capTime
                if (!push(lo+step.capDistance)) {
                    spill = true
                    return@sweepWhile false
                }
            }
            val end = if (step.distance == ds) hi else lo+step.distance
            if (arc(end)==sections.last().s) return@sweepWhile false
            elapsed = startTime + step.dt
            speed = step.v1
            if (!push(end)) spill = true
            !spill && !step.stopped
        }
        if (sections.size < 2) return null
        if (sign < 0) sections.reverse()
        return Path(edge,src,sign,sections,spill)
    }

    private data class Step(val source: FlowSource,val from: FrozenEdge?)

    private fun elevation(source: FlowSource): Double {
        val edge = nodes[source.node]?.firstOrNull() ?: return .0
        val at = if (source.node == edge.key.primaryStart) edge.frames.first() else edge.frames.last()
        return -edge.down.dot(at.center)
    }

    /** A refill on a running slope feeds the outgoing leg. Launching a second film
     * upstream into the arriving stream would give the refill a short reverse patch
     * just because its local travel clock starts at zero. Level and dry legs still
     * accept competing fronts, as do directed airborne arrivals. */
    private fun suppliedFromAbove(edge: FrozenEdge, source: FlowSource, paths: List<Path>): Boolean {
        if (paths.isEmpty()) return false
        val atStart = source.node == edge.key.primaryStart
        val drop = edge.down.dot(edge.frames.last().center.subtract(edge.frames.first().center))
        if ((if (atStart) -drop else drop) <= 1e-5) return false
        return paths.any { path ->
            path.sign == (if (atStart) -1 else 1) && path.source.fluid.key == source.fluid.key &&
                !path.spill && path.lo == .0 && path.hi == edge.length && path.source.q >= 1e-10 &&
                (if (atStart) path.samples.first() else path.samples.last()).speed > 1e-6
        }
    }

    fun solve(sources: List<FlowSource>,generation: Long,geometryRev: Long,sourceRev: Long): List<SlideSurfaceField> {
        val paths = HashMap<FrozenEdge,MutableList<Path>>()
        // Trace higher inlets first even in a rotated moving slide space.
        for (source in sources.sortedWith(compareByDescending<FlowSource>(::elevation).thenBy { it.id })) {
            val queue = ArrayDeque<Step>()
            val visited = HashSet<FrozenEdge>()
            queue.add(Step(source,null))
            while (queue.isNotEmpty()) {
                val (src,from) = queue.removeFirst()
                val refill = from == null && src.target == null && src.distance == .0 && src.elapsed == .0
                val legs = nodes[src.node].orEmpty().filter { edge ->
                    edge !== from && edge !in visited && (src.target == null || src.target == edge.key) &&
                        !(refill && suppliedFromAbove(edge,src,paths[edge].orEmpty()))
                }
                for (edge in legs) {
                    if (!visited.add(edge)) continue
                    val path = trace(edge,src.copy(q=src.q/legs.size)) ?: continue
                    paths.getOrPut(edge) { ArrayList() }.add(path)
                    val forward = path.sign == 1
                    val end = if (forward) path.samples.last() else path.samples.first()
                    if (path.spill || end.speed <= 1e-6 || path.hi-path.lo < edge.length-1e-7) continue
                    val peer = if (forward) edge.key.primaryEnd else edge.key.primaryStart
                    val exitRadial = edge.frame(end.s).radial(end.centerAngle)
                    queue.add(Step(path.source.copy(node=peer,initialSpeed=end.speed,target=null,
                        distance=src.distance+edge.length,elapsed=end.travelTime,initialRadial=exitRadial),edge))
                }
            }
        }
        val wet = edges.associateWith { edge -> arbitrate(edge,paths[edge].orEmpty()) }
        val rings = HashMap<FrozenEdge,MutableList<JunctionRing>>()
        for ((node,legs) in nodes) {
            if (legs.size != 2) continue
            // A reload may enumerate the same two anchors in the opposite order.
            // Keep the reference frame, bank and phase stable across snapshots.
            fun peer(e: FrozenEdge) = if (e.key.primaryStart==node) e.key.primaryEnd else e.key.primaryStart
            val first = if (peer(legs[0])<peer(legs[1])) 0 else 1
            val a = legs[first]; val b = legs[1-first]
            fun end(e: FrozenEdge) = if (e.key.primaryStart == node) 0.0 else e.length
            fun run(e: FrozenEdge) = wet[e]?.firstOrNull { it.arc.contains(end(e),true) }
            val left = run(a) ?: continue; val right = run(b) ?: continue
            if (left.fluidKey != right.fluidKey || left.flowSign == 0 || right.flowSign == 0) continue
            val fa = a.frame(end(a)); val fb = b.frame(end(b))
            val ta = fa.tangent.scale(left.flowSign.toDouble())
            // The common axis follows A's flow. B may be a second outlet of the
            // same tank, so orient its tangent geometrically instead of by speed.
            val mirrored = (a.key.primaryStart == node) == (b.key.primaryStart == node)
            val tb = fb.tangent.scale(if (mirrored) -left.flowSign.toDouble() else left.flowSign.toDouble())
            if (ta.dot(tb) < .97 || fa.center.distanceToSqr(fb.center) > 1e-6) continue
            val sa = SurfaceProfileBuilder.interpolate(left,end(a)) ?: continue
            val sb = SurfaceProfileBuilder.interpolate(right,end(b)) ?: continue
            val downstream = ta.add(tb).normalize()
            val centerB = fb.radial(sb.centerAngle)
            val angleB = unwrap(atan2(centerB.dot(fa.up),centerB.dot(fa.lateral)),sa.centerAngle)
            val lo = max(sa.centerAngle-sa.halfAngle,angleB-sb.halfAngle)
            val hi = min(sa.centerAngle+sa.halfAngle,angleB+sb.halfAngle)
            if (hi-lo < 1e-4) continue
            val depth = min(sa.thickness,sb.thickness)
            val joint = sa.copy(centerAngle=(lo+hi)/2,halfAngle=(hi-lo)/2,thickness=depth,
                surfaceRadius=sa.surfaceRadius+sa.thickness-depth,speed=(sa.speed+sb.speed)*.5)
            val vertices = (0..24).map { j ->
                val angle = lo+(hi-lo)*j/24
                val radial = fa.radial(angle)
                val wallB = fb.wall(atan2(radial.dot(fb.up),radial.dot(fb.lateral)))
                val r = FlowMath.bottom(min(fa.wall(angle),wallB))
                val v = SurfaceProfileBuilder.vertex(fa,joint,j/24.0)
                val depth = min(r*.45,v.surface.distanceTo(v.bottom))
                RingVertex(fa.center.add(radial.scale(r-depth)),fa.center.add(radial.scale(r)),radial.scale(-1.0),downstream,downstream)
            }
            // Store the very same shape at both ports, but retain each run's
            // identity and local clock for contacts, source removal and jets.
            fun ring(run: WetSpan, time: Double) = JunctionRing(a.key.space,node,run.runId,geometryRev,
                fa.basis(),joint,left.fluidKey,vertices,1/max(.05,joint.speed),time)
            val shared = ring(left,sa.travelTime)
            rings.getOrPut(a) { ArrayList() }.add(shared)
            rings.getOrPut(b) { ArrayList() }.add(
                if (left.runId == right.runId && sa.travelTime == sb.travelTime) shared else ring(right,sb.travelTime))
        }
        return edges.map { edge ->
            val spans = wet.getValue(edge)
            val exits = spans.mapNotNull { span ->
                val forward = span.flowSign > 0
                val end = if (forward) span.sections.last() else span.sections.first()
                val free = if (forward) edge.openEnd && end.s == edge.length else edge.openStart && end.s == 0.0
                val spill = paths[edge].orEmpty().any { it.spill && it.source.id == span.sourceId && end.s == (if (forward) it.hi else it.lo) }
                if ((!free && !spill) || end.speed <= 1e-6 || span.flowSign == 0) return@mapNotNull null
                val f = edge.frame(end.s)
                val point = SurfaceProfileBuilder.vertex(f,end,.5)
                JetExitInfo(edge.key,end.s,point.surface,f.tangent.scale(end.speed*span.flowSign),f.basis(),span.fluid,span.fluxQ,span.runId)
            }
            SlideSurfaceField(edge.key,edge.length,generation,spans,geometryRev,sourceRev,rings[edge].orEmpty(),exits)
        }
    }

    private fun span(sections: List<SurfaceCrossSection>, sign: Int, flux: Double, source: FlowSource): WetSpan {
        var low = sections.first().speed
        var high = low
        var sum = 0.0
        for (section in sections) {
            low = min(low,section.speed)
            high = max(high,section.speed)
            sum += section.speed
        }
        val avg = (sum / sections.size).coerceIn(low,high)
        return WetSpan(sections.first().s,sections.last().s,sign,source.fluid,avg,low,high,flux,source.id,source.id,sections)
    }

    private fun arbitrate(edge: FrozenEdge, paths: List<Path>): List<WetSpan> {
        if (paths.isEmpty()) return emptyList()
        // Most edges have one source. There is no competition or split to resolve.
        val only = paths.singleOrNull()
        if (only != null && only.source.q >= 1e-10)
            return listOf(span(only.samples,only.sign,only.source.q,only.source))
        val cuts = sortedSetOf<Double>()
        paths.forEach { cuts.add(it.lo); cuts.add(it.hi) }
        for (a in paths) for (b in paths) if (a.sign > 0 && b.sign < 0) {
            var lo = max(a.lo,b.lo); var hi = min(a.hi,b.hi)
            // A stopped front can be the earlier arrival over its entire overlap.
            // Bisection without a bracket produces a spurious, almost zero-length run.
            if (lo >= hi || a.arrival(lo) >= b.arrival(lo) || a.arrival(hi) <= b.arrival(hi)) continue
            repeat(24) {
                val mid = (lo+hi)*.5
                if (a.arrival(mid) < b.arrival(mid)) lo = mid else hi = mid
            }
            cuts.add((lo+hi)*.5)
        }
        val spans = ArrayList<WetSpan>()
        for ((lo,hi) in cuts.zipWithNext()) {
            val mid = (lo+hi)*.5
            val active = paths.filter { it.lo <= lo && it.hi >= hi }
            val owner = active.minWithOrNull(compareBy<Path> { it.arrival(mid) }.thenBy { it.source.id }) ?: continue
            val src = owner.source
            val group = active.filter { it.source.fluid.key == src.fluid.key && it.sign == owner.sign }
            val net = group.sumOf { it.sign*it.source.q }
            val sign = if (abs(net) < 1e-10) 0 else sign(net).toInt()
            val total = group.sumOf { it.source.q }
            // A resting span needs zero-speed samples even when it covers the whole path.
            val sections = if (group.size == 1 && sign != 0 && lo == owner.lo && hi == owner.hi) owner.samples else {
                val out = ArrayList<SurfaceCrossSection>()
                val sampler = SurfaceProfileBuilder.SectionSampler(edge,sign,if (sign==0) total else abs(net),
                    src.fluid.relativeViscosity)
                fun append(s: Double, index: Int = -1): Boolean {
                    val v = if (sign == 0) 0.0 else group.sumOf {
                        (if (index >= 0) it.samples[index].speed else it.speed(s))*it.source.q
                    }*abs(net)/(total*total)
                    val radial = if (out.isNotEmpty()) null else if (s == (if (sign < 0) edge.length else 0.0))
                        src.initialRadial else edge.frame(s).radial(owner.angle(s))
                    val arrival = if (index >= 0) owner.samples[index].travelTime else owner.arrival(s)
                    val section = sampler.sample(s,v,arrival,out.lastOrNull(),radial) ?: return false
                    out.add(section)
                    return true
                }
                // A single path or several with identical sample positions already
                // define the sorted union. Only the clipped ends need interpolation.
                fun aligned(path: Path) = path === owner || path.samples.size == owner.samples.size &&
                    path.samples.indices.all { path.samples[it].s.toRawBits() == owner.samples[it].s.toRawBits() }
                if (group.size == 1 || group.all { aligned(it) }) {
                    val reverse = sign < 0
                    var flowing = append(if (reverse) hi else lo)
                    for (i in owner.samples.indices) {
                        if (!flowing) break
                        val index = if (reverse) owner.samples.lastIndex-i else i
                        val s = owner.samples[index].s
                        if (s > lo && s < hi) flowing = append(s,index)
                    }
                    if (flowing) append(if (reverse) lo else hi)
                } else {
                    val points = sortedSetOf(lo,hi)
                    for (p in group) for (sample in p.samples) if (sample.s in lo..hi) points.add(sample.s)
                    for (s in if (sign < 0) points.descendingSet() else points) if (!append(s)) break
                }
                if (sign < 0) out.reverse()
                out
            }
            if (sections.size < 2) continue
            spans.add(span(sections,sign,abs(net),src))
        }
        return spans
    }
}
