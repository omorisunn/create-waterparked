package net.omori_sunny.create_waterparked.game.flow.solver

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.AABB
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.physics.MainSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.SlideSpaceAccess
import net.omori_sunny.create_waterparked.game.flow.api.*
import org.joml.Quaterniond
import org.joml.Vector3d
import kotlin.math.*

internal data class FilmContact(val point: Vec3,val tangent: Vec3,val speed: Double,val fluid: SlideFluidSpec,val depth: Double)

/** Transport the original offsets, never rescale an already contracted section. */
internal class JetTransport(velocity: Vec3) {
    private val initialSpeed = velocity.length().coerceAtLeast(1e-6)
    private var tangent = velocity.normalize()
    private val rotation = Quaterniond()
    var scale = 1.0
        private set

    fun advance(velocity: Vec3) {
        val speed = velocity.length()
        scale = sqrt(initialSpeed/max(speed,1e-6)).coerceIn(.45,1.0)
        if (speed < 1e-6) return // retain the frame at a vertical apex
        val next = velocity.scale(1/speed)
        if (tangent.lengthSqr() > .5) {
            val step = Quaterniond().rotationTo(tangent.x,tangent.y,tangent.z,next.x,next.y,next.z)
            rotation.premul(step).normalize()
        }
        tangent = next
    }

    fun direction(v: Vec3): Vec3 {
        val q = rotation.transform(Vector3d(v.x,v.y,v.z))
        return Vec3(q.x,q.y,q.z)
    }

    fun point(v: Vec3,lip: Vec3,center: Vec3): Vec3 = center.add(direction(v.subtract(lip)).scale(scale))
}

internal object FilmGeometry {
    fun fraction(edge: FrozenEdge,f: Frame,section: SurfaceCrossSection,v: Vec3,radius: Double): Double? {
        val angle = unwrap(atan2(v.dot(f.up),v.dot(f.lateral)),section.centerAngle)
        val length = v.length()
        val margin = asin((radius/max(length,1e-4)).coerceIn(.0,1.0))
        val delta = angle-section.centerAngle
        if (abs(delta) > section.halfAngle+margin) return null
        val outside = length-f.wall(angle)
        // Allow overlap through an open lip, but never extend a probe through a solid shell.
        if (outside > max(.08,radius*.35) || outside > 1e-6 && edge.interval(angle) != null) return null
        return (.5+.5*delta/max(section.halfAngle,1e-8)).coerceIn(.0,1.0)
    }

    fun depth(p: Vec3,radius: Double,top: Vec3,bottom: Vec3,normal: Vec3): Double? {
        val film = bottom.subtract(top)
        val offset = p.subtract(top)
        val gap = offset.dot(normal)
        if (gap < -(film.length()+min(.18,radius*.5))) return null
        val t = (offset.dot(film)/max(1e-12,film.lengthSqr())).coerceIn(.0,1.0)
        val distance = offset.subtract(film.scale(t)).length()
        return if (distance <= radius) radius-distance else null
    }
}

/** Cross sections in world space. Keep just two transported basis vectors per flight point;
 * do not retain a level/access or a full mesh in the published index. */
internal class JetRibbon(private val lip: Frame,private val section: SurfaceCrossSection,
                        origin: Vec3,velocity: Vec3,path: List<JetPoint>,world: (Vec3)->Vec3) {
    private class Slice(val center: Vec3,val left: Vec3,val up: Vec3)
    private val slices: List<Slice>
    val reach: Double
    init {
        val l = world(lip.lateral); val u = world(lip.up)
        val offset = world(lip.center.subtract(origin))
        reach = offset.length()+lip.radius*lip.maxMultiplier*max(l.length(),u.length())
        val frame = JetTransport(world(velocity))
        slices = path.mapIndexed { i,p ->
            if (i>0) frame.advance(p.velocity)
            fun rotate(v: Vec3) = frame.direction(v).scale(frame.scale)
            Slice(p.position.add(rotate(offset)),rotate(l),rotate(u))
        }
    }

    fun touches(i: Int,t: Double,p: Vec3,radius: Double): Boolean {
        val a = slices[i-1]; val b = slices[i]
        val offset = p.subtract(a.center.lerp(b.center,t))
        val l = a.left.lerp(b.left,t); val u = a.up.lerp(b.up,t)
        val angle = unwrap(atan2(offset.dot(u),offset.dot(l)),section.centerAngle)
        val x = (.5+.5*(angle-section.centerAngle)/max(1e-8,section.halfAngle)).coerceIn(.0,1.0)
        val v = SurfaceProfileBuilder.vertex(lip,section,x)
        val theta = section.centerAngle+(2*x-1)*section.halfAngle
        val radial = l.scale(cos(theta)).add(u.scale(sin(theta)))
        val outer = v.bottom.distanceTo(lip.center)
        val inner = min(outer,v.surface.distanceTo(lip.center))
        val r = (offset.dot(radial)/max(1e-12,radial.lengthSqr())).coerceIn(inner,outer)
        return offset.distanceToSqr(radial.scale(r)) <= radius*radius
    }
}

/** Jets end at the first impact. Keep a capsule fallback for fields without a usable lip. */
internal class JetIndex(fields: Collection<SlideSurfaceField>,geometry: Map<SlideEdgeKey,FrozenEdge>,access: SlideSpaceAccess) {
    private data class Jet(val box: AABB,val exit: JetExitInfo,val reach: Double,val ribbon: JetRibbon?)
    private val jets = fields.flatMap { field -> field.exits.filter { it.flight.size >= 2 }.map { exit ->
        val run = field.wetSpans.firstOrNull { it.runId==exit.runId && it.fluidKey==exit.fluid.key &&
            (if (it.flowSign<0) it.s0 else it.s1)==exit.s }
        val lip = geometry[field.edge]?.frame(exit.s)
        val section = run?.let { SurfaceProfileBuilder.interpolate(it,exit.s) }
        val ribbon = if (lip == null || section == null) null else
            JetRibbon(lip,section,exit.origin,exit.velocity,exit.flight) { access.worldVector(exit.origin,it) }
        val reach = ribbon?.reach ?: sqrt(exit.fluxQ/(PI*max(.5,exit.velocity.length()))).coerceIn(.035,.35)
        val p = exit.flight.first().position
        var box = AABB(p,p)
        for (v in exit.flight) box = box.minmax(AABB(v.position,v.position))
        Jet(box.inflate(reach+1),exit,reach,ribbon)
    } }
    val isEmpty get() = jets.isEmpty()
    fun nearby(consume: (AABB)->Unit) { for (jet in jets) consume(jet.box.inflate(5.0)) }
    fun at(p: Vec3,radius: Double): SlideFluidSpec? {
        for ((box,exit,r,ribbon) in jets) {
            if (!box.contains(p)) continue
            val points = exit.flight
            for (i in 1..points.lastIndex) {
                val a = points[i-1].position; val b = points[i].position
                val margin = r+radius
                if (p.y < min(a.y,b.y)-margin || p.y > max(a.y,b.y)+margin ||
                    p.x < min(a.x,b.x)-margin || p.x > max(a.x,b.x)+margin ||
                    p.z < min(a.z,b.z)-margin || p.z > max(a.z,b.z)+margin) continue
                val d = b.subtract(a)
                val t = (p.subtract(a).dot(d)/max(1e-10,d.lengthSqr())).coerceIn(.0,1.0)
                if (a.lerp(b,t).distanceToSqr(p) > margin*margin) continue
                if (ribbon == null || ribbon.touches(i,t,p,radius)) return exit.fluid
            }
        }
        return null
    }
}

/** One index per published space. A dry bend cannot hide a wet one at the same position. */
internal class ContactIndex(geometry: Map<SlideEdgeKey,FrozenEdge>,fields: Map<SlideEdgeKey,SlideSurfaceField>) {
    private companion object { const val PROJECTION_MARGIN = .025 }

    private class Segment(val edge: FrozenEdge, val field: SlideSurfaceField, val i: Int, val order: Int) {
        val start = edge.frames[i - 1].center
        val delta = edge.frames[i].center.subtract(start)
        val lengthSquared = delta.lengthSqr()
    }
    // Normal troughs stay in eight-block cells. Put an exceptionally broad or
    // long segment in just one coarser grid so no segment fills more than 4³ bins.
    private class Grid(private val width: Double) {
        private val cells = Long2ObjectOpenHashMap<MutableList<Segment>>()
        var larger: Grid? = null
            private set

        private fun cell(x: Double) = floor(x / width).toInt()

        fun add(box: AABB, segment: Segment) {
            if (maxOf(box.xsize, box.ysize, box.zsize) > 3 * width) {
                val next = larger ?: Grid(width * 4).also { larger = it }
                next.add(box, segment)
                return
            }
            val x0 = cell(box.minX); val x1 = cell(box.maxX)
            val y0 = cell(box.minY); val y1 = cell(box.maxY)
            val z0 = cell(box.minZ); val z1 = cell(box.maxZ)
            for (x in x0..x1) for (y in y0..y1) for (z in z0..z1) {
                val key = BlockPos.asLong(x,y,z)
                val bin = cells.get(key) ?: ArrayList<Segment>(4).also { cells.put(key, it) }
                bin.add(segment)
            }
        }

        /** Drop empty levels before publication, including an unused fine grid. */
        fun compact(): Grid? {
            larger = larger?.compact()
            return if (cells.isEmpty()) larger else this
        }

        fun candidates(p: Vec3): List<Segment>? = cells.get(BlockPos.asLong(cell(p.x), cell(p.y), cell(p.z)))
    }

    private val grid: Grid?
    private val bounds = HashMap<Long,AABB>()

    init {
        var first: Grid? = null
        var order = 0
        for ((key,field) in fields) {
            val spans = field.wetSpans
            if (spans.isEmpty()) continue
            val root = first ?: Grid(8.0).also { first = it }
            val edge = geometry.getValue(key)
            var run = 0
            var lastFrame = -1
            var lastMultiplier = 1f
            // The spans are non-overlapping and sorted, and arc distances strictly
            // increase. Skip past dry breaks without rescanning earlier runs.
            for (i in 1..edge.frames.lastIndex) {
                while (run < spans.size && spans[run].s1 <= edge.arc[i-1]) run++
                if (run == spans.size) break
                if (spans[run].s0 >= edge.arc[i]) continue
                val a = edge.frames[i-1]; val b = edge.frames[i]
                val ma = if (lastFrame == i - 1) lastMultiplier else a.maxMultiplier
                lastFrame = i
                lastMultiplier = b.maxMultiplier
                val r = sweptWallRadius(a,b,ma,lastMultiplier) + 1.5
                val c = a.center.lerp(b.center,.5)
                val group = BlockPos.asLong(floor(c.x/32).toInt(),floor(c.y/32).toInt(),floor(c.z/32).toInt())
                // Include both endpoints and the projection tolerance accepted by at().
                val seg = Segment(edge, field, i, order++)
                val delta = seg.delta
                val swept = AABB(a.center, b.center).inflate(r + abs(delta.x) * PROJECTION_MARGIN,
                    r + abs(delta.y) * PROJECTION_MARGIN, r + abs(delta.z) * PROJECTION_MARGIN)
                val box = swept.inflate(5.0)
                bounds[group] = bounds[group]?.minmax(box) ?: box
                root.add(swept, seg)
            }
        }
        grid = first?.compact()
    }
    val isEmpty get() = grid == null
    fun nearby(access: SlideSpaceAccess,consume: (AABB) -> Unit) {
        for (box in bounds.values) {
            if (access is MainSlideSpaceAccess) { consume(box); continue }
            val c = box.center
            val h = access.toWorld(c)
            val x = access.worldVector(c,Vec3(box.xsize*.5,.0,.0))
            val y = access.worldVector(c,Vec3(.0,box.ysize*.5,.0))
            val z = access.worldVector(c,Vec3(.0,.0,box.zsize*.5))
            consume(AABB(h,h).inflate(abs(x.x)+abs(y.x)+abs(z.x),abs(x.y)+abs(y.y)+abs(z.y),abs(x.z)+abs(y.z)+abs(z.z)))
        }
    }
    fun at(p: Vec3,radius: Double): FilmContact? {
        var nearest: FilmContact? = null
        var first = Int.MAX_VALUE
        var current: Grid? = grid
        while (current != null) {
            val candidates = current.candidates(p)
            current = current.larger
            if (candidates == null) continue
            for (n in candidates.indices) {
                val segment = candidates[n]
                val i = segment.i
                val edge = segment.edge
                val field = segment.field
                val a = segment.start
                val d = segment.delta
                val t = ((p.x-a.x)*d.x + (p.y-a.y)*d.y + (p.z-a.z)*d.z) / segment.lengthSquared
                if (t !in -PROJECTION_MARGIN..(1.0 + PROJECTION_MARGIN)) continue
                val s = edge.arc[i-1] + (edge.arc[i]-edge.arc[i-1])*t.coerceIn(.0,1.0)
                val span = field.sample(s) ?: continue
                val section = SurfaceProfileBuilder.interpolate(span,s) ?: continue
                // A body probe needs one point, not the left and right rim samples.
                // Retain the same junction blend and frame used by the renderer.
                val row = SurfaceProfileBuilder.SurfaceRow(edge, field, span, section)
                val f = row.frame
                val x = FilmGeometry.fraction(edge, f, section, p.subtract(f.center), radius) ?: continue
                if (x !in .0..1.0) continue
                val sample = row.at(x)
                val depth = FilmGeometry.depth(p, radius, sample.surface, sample.bottom, sample.normal) ?: continue
                // Grids can be visited in a different order from insertion. Retain
                // the original tie break for coincident films with different fluids.
                if (nearest == null || depth > nearest.depth || depth == nearest.depth && segment.order < first) {
                    nearest = FilmContact(sample.surface, f.tangent, section.speed * span.flowSign, span.fluid, depth)
                    first = segment.order
                }
            }
        }
        return nearest
    }
}
