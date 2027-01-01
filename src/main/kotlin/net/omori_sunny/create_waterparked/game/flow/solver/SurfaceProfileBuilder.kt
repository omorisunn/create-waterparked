package net.omori_sunny.create_waterparked.game.flow.solver

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.flow.api.*
import kotlin.math.*

/** Captured on the game thread. Profiles and sector lists are private copies. */
internal class FrozenEdge(val key: SlideEdgeKey, source: List<Frame>, config: WaterslideSectorConfig,
                          val gravity: Vec3, val openStart: Boolean, val openEnd: Boolean) {
    val frames = source.map { it.copy(profile = it.profile?.copyOf()) }
    val sectors = config.copyOf()
    val placed = WaterslideSectorLayout.place(sectors)
    val down = gravity.normalize()
    val arc = DoubleArray(frames.size)
    init {
        for (i in 1..frames.lastIndex) {
            val ds = frames[i-1].center.distanceTo(frames[i].center)
            require(ds.isFinite() && ds > 0.0)
            arc[i] = arc[i-1] + ds
        }
    }
    val length = arc.last()
    fun arcAt(t: Float): Double? {
        if (t !in 0f..1f) return null
        for (i in 1..frames.lastIndex) {
            val a = frames[i-1].t; val b = frames[i].t
            if (b > a && t in a..b) return arc[i-1] + (arc[i]-arc[i-1])*((t-a)/(b-a))
        }
        return null
    }

    /** Curvature and gravity need only one vector. Share the same arc lookup as a
     * full frame without blending a 64-sample profile for those probes. */
    private inline fun <T> along(s: Double, exact: (Frame) -> T, blend: (Frame,Frame,Double) -> T): T {
        if (s <= 0.0) return exact(frames.first())
        if (s >= length) return exact(frames.last())
        val k = arc.binarySearch(s)
        if (k >= 0) return exact(frames[k])
        val i = -k-1
        val f = (s-arc[i-1])/(arc[i]-arc[i-1])
        return blend(frames[i-1],frames[i],f)
    }

    fun center(s: Double) = along(s,{ it.center }) { a,b,f -> a.center.lerp(b.center,f) }
    fun tangent(s: Double) = along(s,{ it.tangent }) { a,b,f -> a.tangent.lerp(b.tangent,f).normalize() }
    private inline fun <T> oriented(s: Double, exact: (Frame) -> T,
                                    blend: (Frame,Frame,Double,Vec3,Vec3,Vec3,Float) -> T): T =
        along(s,exact) { a,b,f ->
            val t = a.tangent.lerp(b.tangent,f).normalize()
            val l = a.up.lerp(b.up,f).cross(t).normalize()
            blend(a,b,f,t,l,t.cross(l),a.radius+(b.radius-a.radius)*f.toFloat())
        }

    fun frame(s: Double): Frame = oriented(s,{ it }) { a,b,f,t,l,u,r ->
        Frame(a.t+(b.t-a.t)*f.toFloat(),a.center.lerp(b.center,f),t,l,u,r,
            SlideProfile.blendShared(a.profile,b.profile,f.toFloat()))
    }

    /** Solver-local scratch. Read the floor and bank angles without building a
     * blended array. The next call to moveTo replaces all of the previous state. */
    internal inner class SectionAxes {
        var tangent = Vec3.ZERO
            private set
        var lateral = Vec3.ZERO
            private set
        var up = Vec3.ZERO
            private set
        private var radius = 0f
        private var a: FloatArray? = null
        private var b: FloatArray? = null
        private var mix = 0f
        val circular get() = a == null && b == null

        fun moveTo(s: Double) = oriented(s,{
            set(it.tangent,it.lateral,it.up,it.radius,it.profile,null,0f)
        }) { left,right,f,t,l,u,r -> set(t,l,u,r,left.profile,right.profile,f.toFloat()) }

        private fun set(t: Vec3, l: Vec3, u: Vec3, r: Float, left: FloatArray?, right: FloatArray?, f: Float) {
            tangent = t
            lateral = l
            up = u
            radius = r
            a = left
            b = right
            mix = f
        }

        fun wall(angle: Double): Double {
            val factor = if (circular) 1f else SlideProfile.blendedMultiplierAt(a,b,mix,Math.toDegrees(angle).toFloat())
            return SlideAnchorLiftContract.innerRadius(radius.toDouble(),factor.toDouble())
        }
    }

    /** The connected sector containing the down vector, unwrapped through the 0° seam. */
    fun interval(angle: Double): ClosedFloatingPointRange<Double>? {
        val deg = Math.toDegrees(angle)
        var lo = Double.NaN; var hi = Double.NaN
        val start = placed.firstOrNull()?.startAngle?.toDouble() ?: return null
        val turns = floor((deg-start)/360.0)
        for (shift in -1..1) for (p in placed) {
            if (p.sector.material == SectorMaterial.OPEN) continue
            val a = p.startAngle+(turns+shift)*360.0
            val b = p.endAngle+(turns+shift)*360.0
            if (b <= a) continue
            if (a > hi+1e-5 || hi.isNaN()) {
                if (deg >= lo && deg < hi) return Math.toRadians(lo)..Math.toRadians(hi)
                lo = a
            }
            hi = b
        }
        if (deg !in lo..<hi) return null
        return Math.toRadians(lo)..Math.toRadians(hi)
    }
}

internal fun Frame.basis() = FlowFrame(center,tangent,lateral,up)
internal fun Frame.radial(angle: Double) = lateral.scale(cos(angle)).add(up.scale(sin(angle)))
internal fun Frame.wall(angle: Double): Double = SlideAnchorLiftContract.innerRadius(radius.toDouble(),
    wallMultiplier(Math.toDegrees(angle).toFloat()).toDouble())
internal fun unwrap(a: Double, ref: Double) = ref + atan2(sin(a-ref),cos(a-ref))

object SurfaceProfileBuilder {
    internal fun section(edge: FrozenEdge, s: Double, speed: Double, sign: Int, q: Double,
                         mu: Double, time: Double, previous: SurfaceCrossSection?,
                         initialRadial: Vec3? = null): SurfaceCrossSection? =
        SectionSampler(edge,sign,q,mu).sample(s,speed,time,previous,initialRadial)

    /** Owned by one trace. Never attach a mutable sampler to the published edge. */
    internal class SectionSampler(private val edge: FrozenEdge, private val sign: Int, q: Double, mu: Double) {
        private val filmFactors = FlowMath.FilmFactors(q,mu)
        private val f = edge.SectionAxes()

        fun sample(s: Double, speed: Double, time: Double, previous: SurfaceCrossSection?,
                   initialRadial: Vec3? = null): SurfaceCrossSection? {
            f.moveTo(s)
            val t = f.tangent
            val g = edge.gravity
            val d = g.subtract(t.scale(g.dot(t)))
            val down = edge.down
            val ref = previous?.centerAngle ?: -PI/2
            val vertical = d.lengthSqr() < 1e-8
            val base = if (vertical) ref else unwrap(atan2(d.dot(f.up),d.dot(f.lateral)),ref)
            val bank = if (vertical) 0.0 else {
                val lo = max(0.0,s-.4); val hi = min(edge.length,s+.4)
                val k = edge.tangent(hi).subtract(edge.tangent(lo)).scale(1.0/(hi-lo))
                val kh = k.subtract(down.scale(k.dot(down)))
                val radial = d.normalize()
                FlowMath.bank(speed,kh.dot(t.cross(radial)),d.length()-speed*speed*kh.dot(radial))
            }
            val interval = edge.interval(base) ?: return null
            val baseWall = f.wall(base)
            val clearance = (1.0/512)/baseWall
            val left = interval.start + clearance; val right = interval.endInclusive - clearance
            if (right-left < 2e-4) return null
            val target = when {
                previous != null -> {
                    val tau = 0.65 + 0.18 * speed / filmFactors.sqrtViscosity
                    val response = -expm1(-abs(s - previous.s) / tau)
                    ref + response * (base + bank - ref)
                }
                initialRadial != null -> {
                    val u = initialRadial.dot(f.up)
                    val l = initialRadial.dot(f.lateral)
                    if (u * u + l * l > 1e-8) unwrap(atan2(u, l), base) else base + bank
                }
                else -> base + bank
            }
            val slope = (sign*down.dot(t)).coerceIn(-1.0,1.0)
            val available = min(PI/2,(right-left)*.5)
            val film = filmFactors.Section(speed,slope)
            val baseBottom = FlowMath.bottom(baseWall)
            val preferred = film.half(baseBottom,available)
            val inset = min(available*.999999,max(.0001,preferred))
            val center = target.coerceIn(left+inset,right-inset)
            val wall = if (f.circular || center == base) baseWall else f.wall(center)
            val bottom = if (wall == baseWall) baseBottom else FlowMath.bottom(wall)
            if (bottom <= 1e-5) return null
            val halfLimit = min(PI/2,min(center-left,right-center))
            val half = film.half(bottom,halfLimit)
            if (half <= 0) return null
            val depth = film.depth(bottom,half)
            val actualBank = ((center - base) / FlowMath.BANK_LIMIT).coerceIn(-1.0, 1.0)
            return SurfaceCrossSection(s,center,half,bottom-depth,wall-bottom,speed,slope,
                actualBank,center-half <= left+1e-6,
                center+half >= right-1e-6,depth,time)
        }
    }

    fun interpolate(run: WetSpan,s: Double): SurfaceCrossSection? {
        if (!run.arc.contains(s,true)) return null
        val samples = run.sections
        val k = samples.sectionIndex(s)
        if (k >= 0) return samples[k]
        val i = -k-1
        val a = samples.getOrNull(i-1) ?: return null
        val b = samples.getOrNull(i) ?: return null
        val t = (s-a.s)/(b.s-a.s)
        fun mix(x: Double,y: Double) = x+(y-x)*t
        return SurfaceCrossSection(s,mix(a.centerAngle,b.centerAngle),mix(a.halfAngle,b.halfAngle),
            mix(a.surfaceRadius,b.surfaceRadius),mix(a.wallClearance,b.wallClearance),mix(a.speed,b.speed),
            mix(a.slope,b.slope),mix(a.bankIntensity,b.bankIntensity),a.clippedLeft||b.clippedLeft,
            a.clippedRight||b.clippedRight,mix(a.thickness,b.thickness),mix(a.travelTime,b.travelTime))
    }

    /** Shared by the mesh and torso contact. x is the signed fraction of the half-angle. */
    internal fun surfaceRadiusAt(section: SurfaceCrossSection, r: Double, x: Double): Double {
        // Redistribute annular *area*, not depth. The quadratic has mean .8; its odd bank term integrates to zero.
        val weight = (1-.6*x*x)*(1+.3*x*section.bankIntensity)/.8
        val square = section.thickness*(2*section.surfaceRadius+section.thickness)*weight
        return sqrt(max(.01*r*r,r*r-square))
    }

    internal fun vertex(f: Frame, section: SurfaceCrossSection, fraction: Double): RingVertex {
        val x = 2*fraction-1
        val angle = section.centerAngle + x*section.halfAngle
        val radial = f.radial(angle)
        val r = FlowMath.bottom(f.wall(angle))
        val surface = surfaceRadiusAt(section, r, x)
        return RingVertex(f.center.add(radial.scale(surface)),f.center.add(radial.scale(r)),radial.scale(-1.0),f.tangent,f.tangent)
    }

    /** A row shares one frame, radial profile and junction lookup across all its columns.
     * Mesh generation needs only the requested vertex, while contact queries also use both rims. */
    internal class SurfaceRow(edge: FrozenEdge, field: SlideSurfaceField, span: WetSpan,
                              private val section: SurfaceCrossSection) {
        val frame = edge.frame(section.s)
        private val ring: JunctionRing?
        private val offset: Double
        private val weight: Double
        private val reverse: Boolean

        init {
            val s = section.s
            val length = minOf(1.0,edge.length*.45,span.arc.length*.5)
            ring = field.junctions.firstOrNull { it.runId == span.runId && it.fluidKey == span.fluidKey &&
                (if (it.anchor == edge.key.primaryStart) span.s0 == .0 && s <= length
                    else span.s1 == edge.length && edge.length-s <= length) }
            if (ring == null) {
                offset = 0.0
                weight = 0.0
                reverse = false
            } else {
                val start = ring.anchor == edge.key.primaryStart
                val distance = if (start) s else edge.length-s
                // The two legs can flow away from the same supply. Extrude the
                // shared row into this leg, even if it opposes the common axis.
                val along = ring.vertices.first().dSurfaceDs.dot(frame.tangent) >= .0
                offset = if (start == along) distance else -distance
                weight = (distance/length).let { it*it*(3-2*it) }
                reverse = ring.frame.tangent.dot(frame.tangent) < 0
            }
        }

        fun at(x: Double): RingVertex {
            val local = vertex(frame,section,x)
            val vertices = ring?.vertices ?: return local
            val u = (if (reverse) 1-x else x)*vertices.lastIndex
            val i = u.toInt().coerceAtMost(vertices.lastIndex-1)
            val a = vertices[i]; val b = vertices[i+1]
            fun blend(p: Vec3, q: Vec3, derivative: Vec3, point: Vec3) =
                p.lerp(q,u-i).add(derivative.scale(offset)).lerp(point,weight)
            return RingVertex(blend(a.surface,b.surface,a.dSurfaceDs,local.surface),
                blend(a.bottom,b.bottom,a.dBottomDs,local.bottom),a.normal.lerp(b.normal,u-i).lerp(local.normal,weight).normalize(),
                a.dSurfaceDs,a.dBottomDs)
        }
    }

    internal fun surface(edge: FrozenEdge, field: SlideSurfaceField, s: Double, lateral: Double, run: WetSpan? = null): SurfaceSample? {
        if (lateral !in .0..1.0) return null
        val span = run ?: field.sample(s) ?: return null
        val section = interpolate(span,s) ?: return null
        val row = SurfaceRow(edge,field,span,section)
        val v = row.at(lateral)
        val left = if (lateral == 0.0) v else row.at(0.0)
        val right = if (lateral == 1.0) v else row.at(1.0)
        return SurfaceSample(v.surface,v.bottom,v.normal,left.surface,right.surface,row.frame.tangent,
            section.speed*span.flowSign,span.fluid,span.runId)
    }
}
