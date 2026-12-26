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
        fun at(s: Double): SurfaceCrossSection {
            val i = samples.binarySearchBy(s) { it.s }
            if (i >= 0) return samples[i]
            val a = samples[-i-2]; val b = samples[-i-1]
            val t = (s-a.s)/(b.s-a.s)
            return a.copy(s=s,speed=a.speed+(b.speed-a.speed)*t, travelTime=a.travelTime+(b.travelTime-a.travelTime)*t)
        }
    }

    private fun trace(edge: FrozenEdge,src: FlowSource): Path? {
        val sign = if (edge.key.primaryStart == src.node) 1 else -1
        val distance = min(edge.length,maxDistance-src.distance)
        if (distance <= 1e-7) return null
        var speed = src.initialSpeed.coerceIn(.0,maxSpeed)
        var elapsed = src.elapsed
        val mu = src.fluid.relativeViscosity
        val k = drag*sqrt(mu)
        val sections = ArrayList<SurfaceCrossSection>()
        fun arc(d: Double) = if (sign == 1) d else (edge.length-d).coerceAtLeast(0.0)
        fun push(d: Double): Boolean {
            val prev = sections.lastOrNull()
            val section = SurfaceProfileBuilder.section(
                edge, arc(d), speed, sign, src.q, mu, elapsed, prev,
                if (prev == null) src.initialRadial else null
            ) ?: return false
            sections.add(section)
            return true
        }
        if (!push(0.0)) return null
        var spill = false
        val cells = FlowMath.sweep(.0,distance,min(.5,segment*.5))
        // Integrate gravity and drag together, including the exact cap/stop event.
        for (cell in cells) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val a = edge.frame(arc(cell.s0)); val b = edge.frame(arc(cell.s1))
            val ds = cell.length
            val g = edge.gravity.dot(b.center.subtract(a.center))/ds
            val step = FlowMath.advanceCell(speed,g,k,ds,maxSpeed)
            val startTime = elapsed
            if (step.capDistance > 1e-9 && step.capDistance < ds-1e-9) {
                speed = maxSpeed
                elapsed = startTime + step.capTime
                if (!push(cell.s0+step.capDistance)) { spill = true; break }
            }
            val end = if (step.distance == ds) cell.s1 else cell.s0+step.distance
            if (arc(end)==sections.last().s) break
            elapsed = startTime + step.dt
            speed = step.v1
            if (!push(end)) { spill = true; break }
            if (step.stopped) break
        }
        if (sections.size < 2) return null
        if (sign < 0) sections.reverse()
        return Path(edge,src,sign,sections,spill)
    }

    private data class Step(val source: FlowSource,val from: FrozenEdge?)

    fun solve(sources: List<FlowSource>,generation: Long,geometryRev: Long,sourceRev: Long): List<SlideSurfaceField> {
        val paths = HashMap<FrozenEdge,MutableList<Path>>()
        for (source in sources.sortedBy { it.id }) {
            val queue = ArrayDeque<Step>()
            val visited = HashSet<FrozenEdge>()
            queue.add(Step(source,null))
            while (queue.isNotEmpty()) {
                val (src,from) = queue.removeFirst()
                val legs = nodes[src.node].orEmpty().filter { it !== from && it !in visited && (src.target == null || src.target == it.key) }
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
            val (a,b) = legs
            fun end(e: FrozenEdge) = if (e.key.primaryStart == node) 0.0 else e.length
            fun run(e: FrozenEdge) = wet[e]?.firstOrNull { it.arc.contains(end(e),true) }
            val left = run(a) ?: continue; val right = run(b) ?: continue
            if (left.fluidKey != right.fluidKey || left.runId != right.runId || left.flowSign == 0 || right.flowSign == 0) continue
            val fa = a.frame(end(a)); val fb = b.frame(end(b))
            val ta = fa.tangent.scale(left.flowSign.toDouble()); val tb = fb.tangent.scale(right.flowSign.toDouble())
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
                surfaceRadius=sa.surfaceRadius+sa.thickness-depth)
            val vertices = (0..24).map { j ->
                val angle = lo+(hi-lo)*j/24
                val radial = fa.radial(angle)
                val wallB = fb.wall(atan2(radial.dot(fb.up),radial.dot(fb.lateral)))
                val r = FlowMath.bottom(min(fa.wall(angle),wallB))
                val v = SurfaceProfileBuilder.vertex(fa,joint,j/24.0)
                val depth = min(r*.45,v.surface.distanceTo(v.bottom))
                RingVertex(fa.center.add(radial.scale(r-depth)),fa.center.add(radial.scale(r)),radial.scale(-1.0),downstream,downstream)
            }
            val ring = JunctionRing(a.key.space,node,left.runId,geometryRev,fa.basis(),joint,left.fluidKey,vertices,1/max(.05,sa.speed),sa.travelTime)
            for (edge in legs) rings.getOrPut(edge) { ArrayList() }.add(ring)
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

    private fun arbitrate(edge: FrozenEdge, paths: List<Path>): List<WetSpan> {
        if (paths.isEmpty()) return emptyList()
        val cuts = sortedSetOf<Double>()
        paths.forEach { cuts.add(it.lo); cuts.add(it.hi) }
        for (a in paths) for (b in paths) if (a.sign > 0 && b.sign < 0) {
            var lo = max(a.lo,b.lo); var hi = min(a.hi,b.hi)
            if (lo >= hi) continue
            repeat(24) {
                val mid = (lo+hi)*.5
                if (a.at(mid).travelTime < b.at(mid).travelTime) lo = mid else hi = mid
            }
            cuts.add((lo+hi)*.5)
        }
        val spans = ArrayList<WetSpan>()
        for ((lo,hi) in cuts.zipWithNext()) {
            val mid = (lo+hi)*.5
            val active = paths.filter { it.lo <= lo && it.hi >= hi }
            val owner = active.minWithOrNull(compareBy<Path> { it.at(mid).travelTime }.thenBy { it.source.id }) ?: continue
            val src = owner.source
            val group = active.filter { it.source.fluid.key == src.fluid.key && it.sign == owner.sign }
            val net = group.sumOf { it.sign*it.source.q }
            val sign = if (abs(net) < 1e-10) 0 else sign(net).toInt()
            val total = group.sumOf { it.source.q }
            val sections = if (group.size == 1 && lo == owner.lo && hi == owner.hi) owner.samples else {
                val points = sortedSetOf(lo,hi)
                for (p in group) for (s in p.samples) if (s.s in lo..hi) points.add(s.s)
                val out = ArrayList<SurfaceCrossSection>()
                for (s in if (sign < 0) points.descendingSet() else points) {
                    val v = if (sign == 0) 0.0 else group.sumOf { it.at(s).speed*it.source.q }*abs(net)/(total*total)
                    val radial = if (out.isNotEmpty()) null else if (s == (if (sign < 0) edge.length else 0.0))
                        src.initialRadial else edge.frame(s).radial(owner.at(s).centerAngle)
                    val section = SurfaceProfileBuilder.section(edge,s,v,sign,if (sign==0) total else abs(net),
                        src.fluid.relativeViscosity,owner.at(s).travelTime,out.lastOrNull(),radial) ?: break
                    out.add(section)
                }
                if (sign < 0) out.reverse()
                out
            }
            if (sections.size < 2) continue
            val min = sections.minOf { it.speed }; val max = sections.maxOf { it.speed }
            val avg = (sections.sumOf { it.speed } / sections.size).coerceIn(min,max)
            spans.add(WetSpan(sections.first().s,sections.last().s,sign,src.fluid,avg,min,max,abs(net),src.id,src.id,sections))
        }
        return spans
    }
}
