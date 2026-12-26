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
    fun frame(s: Double): Frame {
        val k = arc.binarySearch(s.coerceIn(0.0,length))
        if (k >= 0) return frames[k]
        val i = -k-1
        val a = frames[i-1]; val b = frames[i]
        val f = (s-arc[i-1])/(arc[i]-arc[i-1])
        val t = a.tangent.lerp(b.tangent,f).normalize()
        val l = a.up.lerp(b.up,f).cross(t).normalize()
        return Frame(a.t+(b.t-a.t)*f.toFloat(),a.center.lerp(b.center,f),t,l,t.cross(l),
            a.radius+(b.radius-a.radius)*f.toFloat(), SlideProfile.blendShared(a.profile,b.profile,f.toFloat()))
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
                         initialRadial: Vec3? = null): SurfaceCrossSection? {
        val f = edge.frame(s)
        val t = f.tangent
        val g = edge.gravity
        val d = g.subtract(t.scale(g.dot(t)))
        val lo = max(0.0,s-.4); val hi = min(edge.length,s+.4)
        val k = edge.frame(hi).tangent.subtract(edge.frame(lo).tangent).scale(1.0/(hi-lo))
        val down = g.normalize()
        val kh = k.subtract(down.scale(k.dot(down)))
        val ref = previous?.centerAngle ?: -PI/2
        val base = if (d.lengthSqr() < 1e-8) ref else unwrap(atan2(d.dot(f.up),d.dot(f.lateral)),ref)
        val side = t.cross(d.normalize())
        val bank = if (d.lengthSqr() < 1e-8) 0.0 else FlowMath.bank(speed,kh.dot(side),d.length()-speed*speed*kh.dot(d.normalize()))
        val interval = edge.interval(base) ?: return null
        val clearance = (1.0/512)/f.wall(base)
        val left = interval.start + clearance; val right = interval.endInclusive - clearance
        if (right-left < 2e-4) return null
        val target = when {
            previous != null -> {
                val tau = 0.65 + 0.18 * speed / sqrt(mu)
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
        val preferred = FlowMath.film(FlowMath.bottom(f.wall(base)),speed,q,slope,mu,available)
        val inset = min(available*.999999,max(.0001,preferred.half))
        val center = target.coerceIn(left+inset,right-inset)
        val wall = f.wall(center)
        val bottom = FlowMath.bottom(wall)
        if (bottom <= 1e-5) return null
        val halfLimit = min(PI/2,min(center-left,right-center))
        val film = FlowMath.film(bottom,speed,q,slope,mu,halfLimit)
        if (film.half <= 0) return null
        val actualBank = ((center - base) / FlowMath.BANK_LIMIT).coerceIn(-1.0, 1.0)
        return SurfaceCrossSection(s,center,film.half,bottom-film.depth,wall-bottom,speed,slope,
            actualBank,center-film.half <= left+1e-6,
            center+film.half >= right-1e-6,film.depth,time)
    }

    fun interpolate(run: WetSpan,s: Double): SurfaceCrossSection? {
        if (!run.arc.contains(s,true)) return null
        val samples = run.sections
        val k = samples.binarySearchBy(s) { it.s }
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

    internal fun surface(edge: FrozenEdge, field: SlideSurfaceField, s: Double, lateral: Double, run: WetSpan? = null): SurfaceSample? {
        if (lateral !in .0..1.0) return null
        val span = run ?: field.sample(s) ?: return null
        val section = interpolate(span,s) ?: return null
        val f = edge.frame(s)
        val ring = field.junctions.firstOrNull { it.runId == span.runId && it.fluidKey == span.fluidKey &&
            (if (it.anchor == edge.key.primaryStart) s else edge.length-s) <= min(1.0,edge.length*.45) }
        fun at(x: Double): RingVertex {
            val local = vertex(f,section,x)
            if (ring == null) return local
            val start = ring.anchor == edge.key.primaryStart
            val dist = if (start) s else edge.length-s
            val len = min(1.0,edge.length*.45)
            val mix = dist/len
            val u = (if (ring.frame.left.dot(f.lateral) < 0) 1-x else x)*ring.vertices.lastIndex
            val i = u.toInt().coerceAtMost(ring.vertices.lastIndex-1)
            val a = ring.vertices[i]; val b = ring.vertices[i+1]
            val dir = if (start) span.flowSign else -span.flowSign
            val t = mix*mix*(3-2*mix)
            fun blend(p: Vec3, q: Vec3, derivative: Vec3, point: Vec3) =
                p.lerp(q,u-i).add(derivative.scale(dir*dist)).lerp(point,t)
            return RingVertex(blend(a.surface,b.surface,a.dSurfaceDs,local.surface),
                blend(a.bottom,b.bottom,a.dBottomDs,local.bottom),a.normal.lerp(b.normal,u-i).lerp(local.normal,t).normalize(),
                a.dSurfaceDs,a.dBottomDs)
        }
        val v = at(lateral)
        return SurfaceSample(v.surface,v.bottom,v.normal,at(0.0).surface,at(1.0).surface,f.tangent,
            section.speed*span.flowSign,span.fluid,span.runId)
    }
}
