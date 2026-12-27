package net.omori_sunny.create_waterparked.client.particle.slide

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.WaterSlideSoundManager
import net.omori_sunny.create_waterparked.client.water.WaterFlowSimulation
import net.omori_sunny.create_waterparked.client.water.render.JetProfile
import net.omori_sunny.create_waterparked.client.water.render.JetSample
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.flow.solver.FrozenEdge
import net.omori_sunny.create_waterparked.game.flow.solver.wall
import kotlin.math.*

/** Installed once by the client entry point. All callbacks are synchronous, on the game thread. */
interface SlideFxInputs {
    fun epoch(): Long
    fun edges(visit: (SlideEdgeKey) -> Unit)
    fun visual(spec: SlideFluidSpec): ClientFluidVisual
    fun cargo(visit: (Long, SlideEdgeKey, Double) -> Unit) {}
    fun position(space: FlowSpaceKey, point: Vec3): Vec3? = if (space is FlowSpaceKey.Main) point else null
    fun direction(space: FlowSpaceKey, vector: Vec3): Vec3? = if (space is FlowSpaceKey.Main) vector else null
    fun carrierVelocity(space: FlowSpaceKey, point: Vec3): Vec3? = if (space is FlowSpaceKey.Main) Vec3.ZERO else null
}

/** Reused sampler. A failed query is a miss, not permission to use the previous contact. */
internal class FxPoint : SplashCoordinates() {
    lateinit var fluid: SlideFluidSpec
    var width = .0
    var field: SlideSurfaceField? = null
    private var mouthEnd: JetPoint? = null
    // Detached droplets still need a stable identity even though they no longer follow the field.
    lateinit var domain: Any; private set
    var s = .0; var lateral = .5; var run = 0L
    fun set(source: SlideFxSource) {
        set(source.origin, source.velocity, source.fluid, source.normal, source.tangent)
        domain = source.space
    }

    private fun set(pos: Vec3, velocity: Vec3, spec: SlideFluidSpec, normal: Vec3?, tangent: Vec3?) {
        mouthEnd = null
        field = null; width = 0.0; speed = 0.0; run = 0; s = 0.0; lateral = .5
        fluid = spec; x = pos.x; y = pos.y; z = pos.z
        vx = velocity.x; vy = velocity.y; vz = velocity.z
        basis(normal, tangent ?: velocity)
    }

    private fun basis(n: Vec3?, t: Vec3) {
        basis(n?.x ?: .0, n?.y ?: 1.0, n?.z ?: .0, t.x, t.y, t.z)
    }

    fun sample(input: SlideFxInputs, f: SlideSurfaceField, arc: Double, side: Double, bottom: Boolean = false): Boolean {
        val a = ClientFlowViews.surface(f, arc, side) ?: return false
        val local = if (bottom) a.bottom else a.surface
        val p = input.position(f.edge.space, local) ?: return false
        x = p.x; y = p.y; z = p.z
        return fromSurface(input,f,arc,side,a,local)
    }

    /** The grid has already transformed the chosen edge into x/y/z. Evaluate carrier velocity
     * at that same local edge, not at the centre (rotating contraptions). */
    fun rim(input: SlideFxInputs, f: SlideSurfaceField, arc: Double, side: Int, a: SurfaceSample): Boolean =
        fromSurface(input,f,arc,side.toDouble(),a,if (side == 0) a.leftEdge else a.rightEdge)

    private fun fromSurface(input: SlideFxInputs, f: SlideSurfaceField, arc: Double, side: Double,
                            a: SurfaceSample, local: Vec3): Boolean {
        mouthEnd = null
        val space = f.edge.space
        val normal = input.direction(space, a.normal) ?: return false
        val tangent = input.direction(space, a.tangent) ?: return false
        val v = input.carrierVelocity(space, local) ?: return false
        if (!(x*x+y*y+z*z).isFinite() || !v.lengthSqr().isFinite() || normal.lengthSqr() < 1e-8 || tangent.lengthSqr() < 1e-8) return false
        basis(normal, tangent)
        field = f; domain = f.edge; fluid = a.fluid
        speed = a.signedV.coerceIn(-64.0, 64.0)
        vx = speed * tx + v.x; vy = speed * ty + v.y; vz = speed * tz + v.z
        width = a.leftEdge.distanceTo(a.rightEdge); s = arc; lateral = side; run = a.runId
        return width.isFinite() && width > .001
    }

    fun flight(jet: JetExitInfo, a: JetSample, side: Double, bottom: Boolean = false, impact: Boolean = false) {
        mouthEnd = null
        field = null; width = a.width; s = .0; lateral = side; fluid = jet.fluid; run = jet.runId
        domain = if (impact) jet.target ?: jet.edge else jet.edge
        if (bottom) sheet(a.bx,a.by,a.bz,a.vx,a.vy,a.vz,-a.nx,-a.ny,-a.nz)
        else sheet(a.x,a.y,a.z,a.vx,a.vy,a.vz,a.nx,a.ny,a.nz)
        if (impact) {
            val end = jet.flight.last()
            if (jet.impact == JetImpact.SLIDE && jet.target != null) mouthEnd = end
            basis(end.normal,end.velocity)
            // Non-pool end rows may be banked. Place each contact on the terminal plane, never
            // extend the centre trajectory through it. A block check must still confirm the face.
            val gap = (x-end.position.x)*nx+(y-end.position.y)*ny+(z-end.position.z)*nz
            x -= nx*gap; y -= ny*gap; z -= nz*gap
        }
    }

    fun insideMouth(input: SlideFxInputs): Boolean {
        val end = mouthEnd ?: return false
        val target = WaterFlowSimulation.record(domain as? SlideEdgeKey ?: return false) ?: return false
        if (target.data.config == null) return false // No evidence for a full-circle fallback.
        return FxMouth.contains(input, target.geometry, end, x, y, z)
    }
}

/** JetSweep sends a centre hit and outward normal, not an end index. Select the mouth from
 * that hit, never from the individual column. Client FrozenEdges have no open-end flags. */
internal object FxMouth {
    fun contains(input: SlideFxInputs, edge: FrozenEdge?, end: JetPoint, x: Double, y: Double, z: Double): Boolean {
        val normal = end.normal ?: return false
        val space = edge?.key?.space ?: return false
        if (edge.frames.size < 2) return false
        // Only a moving receiver needs the server's incoming-transfer allowance for pose lag.
        val planeTolerance = if (space is FlowSpaceKey.Main) 1e-5 else .1
        val start = input.position(space, edge.frames.first().center) ?: return false
        val finish = input.position(space, edge.frames.last().center) ?: return false
        val nearerStart = end.position.distanceToSqr(start) <= end.position.distanceToSqr(finish)
        for (i in 0..1) {
            val first = if (i == 0) nearerStart else !nearerStart
            val frame = if (first) edge.frames.first() else edge.frames.last()
            val center = if (first) start else finish
            val tangent = input.direction(space, frame.tangent) ?: return false
            val facing = normal.dot(tangent) * (if (first) -1 else 1)
            if (!(facing > .99 * sqrt(normal.lengthSqr() * tangent.lengthSqr()))) continue

            // Sublevel normals need not carry the scale of a position. Resolve the two world
            // offsets in the actual (possibly stretched or skewed) mouth basis.
            fun axis(v: Vec3) = if (space is FlowSpaceKey.SubLevel)
                input.position(space, frame.center.add(v))?.subtract(center) else input.direction(space, v)
            val l = axis(frame.lateral) ?: return false
            val u = axis(frame.up) ?: return false
            val ll = l.lengthSqr(); val uu = u.lengthSqr(); val lu = l.dot(u)
            val det = ll*uu-lu*lu
            if (!det.isFinite() || det <= 1e-12) return false
            fun inside(dx: Double, dy: Double, dz: Double): Boolean {
                val a = dx*l.x+dy*l.y+dz*l.z; val b = dx*u.x+dy*u.y+dz*u.z
                val lateral = (a*uu-b*lu)/det; val up = (b*ll-a*lu)/det
                val gapSq = dx*dx+dy*dy+dz*dz - a*lateral - b*up
                if (!gapSq.isFinite() || gapSq > planeTolerance*planeTolerance) return false
                val angle = atan2(up, lateral)
                val radius = frame.wall(angle)
                return lateral*lateral + up*up <= radius*radius && edge.interval(angle) != null
            }
            if (inside(end.position.x-center.x,end.position.y-center.y,end.position.z-center.z))
                return inside(x-center.x,y-center.y,z-center.z)
        }
        return false
    }
}

/** Two snapshots: build into the spare only when immutable fields or their world poses change.
 * Cell chains contain short wet cross-sections and actual truncated jet segments, never dry chords. */
internal class FxContactGrid {
    private companion object { const val SAMPLES = 8192 }
    val rims = RimBand(SAMPLES)
    val rimSamples = arrayOfNulls<SurfaceSample>(SAMPLES)
    val rimFields = arrayOfNulls<SlideSurfaceField>(SAMPLES)
    val rimArcs = DoubleArray(SAMPLES)
    val rimSpans = IntArray(SAMPLES)
    val rimGroups = IntArray(SAMPLES+1)
    val rimSections = IntArray(SAMPLES)
    var rimCount = 0; private set

    private fun clearRims() {
        rimSamples.fill(null,0,rims.size); rimFields.fill(null,0,rims.size)
        rims.clear(); rimCount = 0
    }

    private class Node {
        var field: SlideSurfaceField? = null
        var jet: JetExitInfo? = null
        var segment = -1; var next = -1; var s = 0.0
        var x = 0.0; var y = 0.0; var z = 0.0
        var dx = 0.0; var dy = 0.0; var dz = 0.0
        var start = 0.0; var end = 1.0; var radius = 0.0
    }
    private val nodes = Array(16384) { Node() }
    private val heads = IntArray(8192) { -1 }
    private val jetSample = JetSample()
    val fields = arrayOfNulls<SlideSurfaceField>(512)
    var size = 0; private set
    private var used = 0
    private var best = -1; private var fraction = 0.0; private var distanceSq = .0
    private val collector: (SlideEdgeKey) -> Unit = ::add
    private var epoch = 0L
    private var dimension: net.minecraft.resources.ResourceLocation? = null
    private var sampleBudget = 0
    private fun add(edge: SlideEdgeKey) {
        val space = edge.space as? FlowSpaceKey.World ?: return
        if (space.epoch != epoch || space.dimension != dimension || size >= fields.size) return
        val f = ClientFlowViews.field(edge) ?: return
        if (f.wetSpans.isEmpty() && f.exits.isEmpty()) return
        fields[size++] = f
    }
    fun clear() {
        clearRims()
        fields.fill(null); size = 0
        for (i in 0 until used) { nodes[i].field = null; nodes[i].jet = null }
        heads.fill(-1); used = 0
    }
    fun update(input: SlideFxInputs, dim: net.minecraft.resources.ResourceLocation, old: FxContactGrid): Boolean {
        fields.fill(null, 0, size); size = 0; epoch = input.epoch(); dimension = dim
        input.edges(collector)
        var same = size == old.size
        for (i in 0 until size) if (fields[i] !== old.fields[i] || fields[i]?.edge?.space !is FlowSpaceKey.Main) same = false
        if (same) return false
        clearRims()
        heads.fill(-1); val previous = used; used = 0; sampleBudget = SAMPLES
        // Share the construction cap across long edges rather than exhausting it on one tube.
        for (i in 0 until size) {
            val f = fields[i] ?: continue
            val quota = max(1, sampleBudget / (size - i))
            val stride = max(.42, f.length / quota)
            for (w in f.wetSpans.indices) {
                val span = f.wetSpans[w]
                val steps = ceil(span.arc.length / stride).toInt().coerceIn(1, quota)
                val length = span.arc.length / steps
                val groups = ceil(span.arc.length / 6).toInt().coerceIn(1,steps)
                var previousGroup = -1
                for (j in 0 until steps) {
                    if (used == nodes.size || sampleBudget <= 0) break
                    sampleBudget--
                    val s = span.s0 + span.arc.length * ((j + .5) / steps)
                    val a = ClientFlowViews.surface(f, s, .5) ?: continue
                    val l = input.position(f.edge.space, a.leftEdge) ?: continue
                    val r = input.position(f.edge.space, a.rightEdge) ?: continue
                    val mid = input.position(f.edge.space, a.surface) ?: continue
                    // Keep immutable samples from this pose only. No new surface queries per tick.
                    if (abs(a.signedV) > .35 && l.distanceToSqr(r) > 1e-6) {
                        val i = rims.size
                        val group = j*groups/steps
                        if (group != previousGroup) {
                            rimGroups[rimCount] = i; rimSections[rimCount++] = group
                            previousGroup = group
                        }
                        rimSamples[i] = a; rimFields[i] = f; rimArcs[i] = s; rimSpans[i] = w
                        rims.add(l.x,l.y,l.z,r.x,r.y,r.z,a.signedV,a.surface.distanceTo(a.bottom),length)
                    }
                    line(f, l, mid, s, 0.0, .5, null, -1, .0)
                    line(f, mid, r, s, .5, 1.0, null, -1, .0)
                }
                if (sampleBudget <= 0) break
            }
            for (j in f.exits.indices) {
                val jet = f.exits[j]
                val flight = jet.flight
                // Conservative search only. A successful mesh query below is required to emit.
                val reach = jet.frame.center.distanceTo(jet.origin)*2 + .25
                for (k in 1 until flight.size) {
                    if (used == nodes.size) break
                    val a = flight[k - 1]; val b = flight[k]
                    line(f, a.position, b.position, jet.s, 0.0, 1.0, jet, k, reach)
                }
            }
        }
        rimGroups[rimCount] = rims.size
        for (i in used until previous) { nodes[i].field = null; nodes[i].jet = null }
        return true
    }

    private fun hash(x: Int, y: Int, z: Int) = (x * 73856093 xor y * 19349663 xor z * 83492791) and heads.lastIndex
    private fun cell(x: Double) = floor(x / 4.0).toInt()

    fun sound(ear: Vec3) {
        val cx = cell(ear.x); val cy = cell(ear.y); val cz = cell(ear.z)
        for (a in cx-4..cx+4) for (b in cy-4..cy+4) for (c in cz-4..cz+4) {
            var i = heads[hash(a,b,c)]
            while (i >= 0) {
                val n = nodes[i]; i = n.next
                val x = n.x + n.dx*.5; val y = n.y + n.dy*.5; val z = n.z + n.dz*.5
                if (ear.distanceToSqr(x,y,z) >= 256) continue
                val jet = n.jet
                if (jet != null) WaterSlideSoundManager.flow(x,y,z,jet.flight[n.segment].velocity.length(),jet.fluid.category == FluidCategory.LAVA)
                else {
                    val span = n.field?.sample(n.s) ?: continue
                    WaterSlideSoundManager.flow(x,y,z,span.avgSpeed,span.fluid.category == FluidCategory.LAVA)
                }
            }
        }
    }
    private fun line(f: SlideSurfaceField, a: Vec3, b: Vec3, arc: Double, lo: Double, hi: Double,
                     jet: JetExitInfo?, segment: Int, radius: Double) {
        val len = a.distanceTo(b)
        if (len < 1e-7 || !len.isFinite()) return
        val parts = ceil(len / 2.5).toInt().coerceIn(1, 32)
        for (j in 0 until parts) {
            if (used == nodes.size) return
            val n = nodes[used]
            n.field = f; n.s = arc; n.jet = jet; n.segment = segment; n.radius = radius
            n.dx = (b.x - a.x) / parts; n.dy = (b.y - a.y) / parts; n.dz = (b.z - a.z) / parts
            n.x = a.x + n.dx * j; n.y = a.y + n.dy * j; n.z = a.z + n.dz * j
            n.start = lo + (hi - lo) * j / parts; n.end = lo + (hi - lo) * (j + 1) / parts
            val h = hash(cell(n.x + n.dx * .5), cell(n.y + n.dy * .5), cell(n.z + n.dz * .5))
            n.next = heads[h]; heads[h] = used++
        }
    }

    fun contact(input: SlideFxInputs, out: FxPoint, x: Double, y: Double, z: Double, radius: Double, jetsOnly: Boolean): Boolean {
        best = -1; distanceSq = Double.POSITIVE_INFINITY
        val cx = cell(x); val cy = cell(y); val cz = cell(z)
        for (a in cx-1..cx+1) for (b in cy-1..cy+1) for (c in cz-1..cz+1) {
            var i = heads[hash(a,b,c)]
            while (i >= 0) {
                val n = nodes[i]; val id = i; i = n.next
                if (jetsOnly && n.jet == null) continue
                val rx = x - n.x; val ry = y - n.y; val rz = z - n.z
                val t = ((rx*n.dx + ry*n.dy + rz*n.dz) / (n.dx*n.dx + n.dy*n.dy + n.dz*n.dz)).coerceIn(0.0, 1.0)
                val u = rx-t*n.dx; val v = ry-t*n.dy; val w = rz-t*n.dz
                val d = u*u + v*v + w*w
                if (d < distanceSq && d <= (radius + n.radius) * (radius + n.radius)) {
                    best = id; fraction = t; distanceSq = d
                }
            }
        }
        val n = nodes.getOrNull(best) ?: return false
        val f = n.field ?: return false
        val u = n.start + (n.end - n.start) * fraction
        val jet = n.jet
        if (jet != null) {
            val a = jet.flight[n.segment-1]; val b = jet.flight[n.segment]
            val along = (a.distance+(b.distance-a.distance)*u)/jet.flight.last().distance
            var bestD = radius*radius
            var found = false
            for (k in 0..8) {
                val side = k*.125
                if (!JetProfile.sample(jet,side,along,jetSample)) return false
                val dx = x-jetSample.x; val dy = y-jetSample.y; val dz = z-jetSample.z
                val d = dx*dx + dy*dy + dz*dz
                if (d <= bestD) {
                    out.flight(jet,jetSample,side)
                    bestD = d; found = true
                }
            }
            return found
        }
        val span = f.sample(n.s) ?: return false
        val side = u.coerceIn(.035, .965)
        if (!out.sample(input, f, n.s, side)) return false
        val ds = (x-out.x)*out.tx + (y-out.y)*out.ty + (z-out.z)*out.tz
        val arc = (n.s + ds).coerceIn(span.s0, Math.nextDown(span.s1))
        if (!out.sample(input, f, arc, side)) return false
        val dx = x-out.x; val dy = y-out.y; val dz = z-out.z
        return dx*dx + dy*dy + dz*dz <= radius*radius
    }
}
