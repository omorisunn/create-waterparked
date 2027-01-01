package net.omori_sunny.create_waterparked.game.flow.solver

import net.omori_sunny.create_waterparked.game.flow.api.ArcSpan
import net.omori_sunny.create_waterparked.game.flow.api.FluidCategory
import kotlin.math.*

object FlowMath {
    // Water carries 10% less drag through a flume. The server setting still
    // controls the base loss, including on worlds with an existing config.
    internal const val WATER_DRAG = .90

    internal fun flowDrag(base: Double, fluid: FluidCategory) =
        if (fluid == FluidCategory.WATER) base * WATER_DRAG else base

    // Particle engines multiply by the retained velocity, not by the loss.
    internal fun sprayRetention(retention: Double) = 1.0 - (1.0-retention) * WATER_DRAG

    fun sweep(a: Double, b: Double, step: Double): List<ArcSpan> {
        val out = ArrayList<ArcSpan>()
        sweepWhile(a,b,step) { lo,hi -> out.add(ArcSpan(lo,hi)) }
        return out
    }

    /** Visit the same grid cuts in order and stop as soon as the flow ends.
     * A stalled stream does not need a list of all the remaining arc cells. */
    internal inline fun sweepWhile(a: Double, b: Double, step: Double,
                                   visit: (start: Double, end: Double) -> Boolean) {
        require(step > 0 && step.isFinite() && a.isFinite() && b.isFinite())
        var lo = min(a,b)
        val hi = max(a,b)
        var cell = floor(lo / step).toLong()
        while (lo < hi) {
            val end = min(hi, ++cell * step)
            if (end <= lo) continue
            if (!visit(lo,end)) return
            lo = end
        }
    }

    data class Cell(val distance: Double, val v1: Double, val dt: Double, val stopped: Boolean = false,
                    val capDistance: Double = 0.0, val capTime: Double = 0.0)

    private fun interface CellOutput<R> {
        fun write(distance: Double, velocity: Double, time: Double, stopped: Boolean,
                  capDistance: Double, capTime: Double): R
    }

    private val snapshot = CellOutput<Cell>(::Cell)

    /** Integrate dv/dt = g - k*v to a spatial boundary, including any exact cap or stop. */
    fun advanceCell(v0: Double, g: Double, k: Double, h: Double, limit: Double): Cell =
        integrate(v0,g,k,h,limit,snapshot)

    /** A trace consumes each result before advancing. Keep the scratch space local
     * to that one traversal, and overwrite every field even on an early stop. */
    internal class CellIntegrator(private val k: Double, private val limit: Double) {
        var distance = 0.0
            private set
        var v1 = 0.0
            private set
        var dt = 0.0
            private set
        var stopped = false
            private set
        var capDistance = 0.0
            private set
        var capTime = 0.0
            private set
        private val output = CellOutput<Unit> { d,v,t,stop,x,tc ->
            distance = d
            v1 = v
            dt = t
            stopped = stop
            capDistance = x
            capTime = tc
        }

        fun advance(v0: Double, g: Double, h: Double) = integrate(v0,g,k,h,limit,output)
    }

    private fun <R> integrate(v0: Double, g: Double, k: Double, h: Double, limit: Double, out: CellOutput<R>): R {
        fun result(d: Double, v: Double, t: Double, stopped: Boolean = false,
                   capDistance: Double = 0.0, capTime: Double = 0.0) =
            out.write(d,v,t,stopped,capDistance,capTime)
        require(v0 in 0.0..limit && h >= 0 && k >= 0)
        if (limit == 0.0 || v0 == 0.0 && g <= 0) return result(.0,.0,.0,true)
        if (h == 0.0) return result(.0,v0,.0)
        val a = g-k*v0
        if (v0 > 0 && (v0 == limit && a >= 0 || abs(a)*h < 1e-14*v0*v0)) return result(h,v0,h/v0)
        fun capped(x: Double,t: Double) = result(h,limit,t+(h-x)/limit,capDistance=x,capTime=t)
        if (k == 0.0) {
            if (g < 0 && v0*v0 <= -2*g*h) return result(-v0*v0/(2*g),.0,-v0/g,true)
            if (g > 0 && v0*v0+2*g*h >= limit*limit)
                return capped((limit-v0)*(limit+v0)/(2*g),(limit-v0)/g)
            val v = sqrt(max(.0,v0*v0+2*g*h))
            return result(h,v,2*h/(v0+v))
        }
        if (g == 0.0) {
            val v = max(.0,v0-k*h)
            // The mathematical stop is at infinite time. Keep its location but cap the clock.
            val dt = if (v0 <= 1e-4) .0 else if (v <= 1e-4) ln(v0/1e-4)/k else -ln1p(-k*h/v0)/k
            return result(min(h,v0/k),v,dt,v==.0)
        }
        // At a trial time the velocity and distance use the same expm1 term.
        // Keep exp(-z) in the long-step velocity branch to retain its precision.
        fun decay(z: Double) = if (z < 1e-4) .0 else expm1(-z)
        fun velocity(t: Double, z: Double, e: Double) = when {
            z < 1e-4 -> v0+a*t*(1-z*(.5-z*(1.0/6-z/24)))
            z > 1 -> (g-a*exp(-z))/k
            else -> v0-a*e/k
        }
        fun distance(t: Double, z: Double, e: Double): Double {
            if (z > 1) return (g*t+a*e/k)/k
            val e2 = if (z < 1e-4) .5-z*(1.0/6-z*(1.0/24-z/120)) else (1+e/z)/z
            return t*(v0+a*t*e2)
        }
        var event = Double.POSITIVE_INFINITY
        if (g < 0 || g > k*limit) {
            val bound = if (g < 0) .0 else limit
            val ratio = k*(bound-v0)/a
            event = if (ratio < 1) -ln1p(-ratio)/k else ln(abs(a/(g-k*bound)))/k
            val z = k*event
            val x = distance(event,z,decay(z))
            if (x <= h) return if (g < 0) result(x,.0,event,true) else capped(x,event)
        }
        var lo = .0
        var hi = min(event,h/max(v0,.1))
        var t = hi
        var iterations = 0
        while (iterations < 48) {
            val z = k*t
            val e = decay(z)
            val x = distance(t,z,e)
            // Establish the upper bracket without evaluating its last trial twice.
            if (iterations == 0 && hi < event && x < h) {
                hi = min(event,hi*2)
                t = hi
                continue
            }
            iterations++
            val residual = x-h
            val v = velocity(t,z,e)
            if (abs(residual) <= 1e-12) return result(h,v.coerceIn(.0,limit),t)
            if (residual > 0) hi = t else lo = t
            val next = if (v > 0) t-residual/v else lo
            t = if (next > lo && next < hi) next else (lo+hi)*.5
        }
        val z = k*t
        return result(h,velocity(t,z,decay(z)).coerceIn(.0,limit),t)
    }

    const val BANK_LIMIT = 65.0 * PI / 180.0
    fun bank(speed: Double, curvature: Double, down: Double) =
        atan2(-speed * speed * curvature, down).coerceIn(-BANK_LIMIT, BANK_LIMIT)

    // Reserve both chord sagitta (24-sided tube) and a linear clearance.
    fun bottom(inner: Double) = (inner * cos(PI / 24) - 1.0 / 512).coerceAtLeast(0.0)

    data class Film(val half: Double, val depth: Double, val area: Double, val excess: Double)
    fun film(r: Double, v: Double, flux: Double, slope: Double, viscosity: Double, maxHalf: Double): Film =
        FilmFactors(flux,viscosity).sample(r,v,slope,maxHalf)

    /** Flux and viscosity are constant throughout one trace or merged span.
     * Keep these factors separate so the product order stays unchanged. */
    internal class FilmFactors(private val flux: Double, viscosity: Double) {
        private val areaScale = (flux / 0.05).coerceAtLeast(0.0).pow(0.45)
        private val widthScale = 1.12 * (flux / 0.05).coerceAtLeast(0.0).pow(0.20)
        private val viscThick = viscosity.pow(0.08)
        private val viscWidth = viscosity.pow(-0.04)
        val sqrtViscosity = sqrt(viscosity)

        fun sample(r: Double, v: Double, slope: Double, maxHalf: Double) =
            Section(v,slope).sample(r,maxHalf)

        /** The center can move to a different wall radius. Speed and slope
         * remain the same for the preferred width and the final constrained film. */
        internal inner class Section(v: Double, slope: Double) {
            private val speedThin = (5.0 / max(v, 1.5)).pow(0.32)
            private val slopeThin = exp(-0.10 * max(slope, 0.0))
            private val targetHalf = (widthScale * (5.0 / max(v, 1.5)).pow(0.15) *
                exp(-0.06 * max(slope, 0.0)) * viscWidth).coerceIn(0.48, 1.32)

            private fun area(r: Double) = 0.28 * r * r * areaScale * speedThin * slopeThin * viscThick

            fun half(r: Double, maxHalf: Double): Double {
                if (r <= 0.0 || flux <= 0.0 || maxHalf <= 0.0) return 0.0
                val maxDepth = 0.44 * r
                return min(maxHalf, max(targetHalf, area(r) / ((2 * r - maxDepth) * maxDepth)))
            }

            fun depth(r: Double, half: Double) =
                min(0.44 * r, r - sqrt(max(0.0, r * r - area(r) / half)))

            fun sample(r: Double, maxHalf: Double): Film {
                if (r <= 0.0 || flux <= 0.0 || maxHalf <= 0.0) return Film(0.0, 0.0, 0.0, 0.0)
                val area = area(r)
                val half = half(r,maxHalf)
                if (half <= 0.0) return Film(0.0, 0.0, area, area)
                val depth = depth(r,half)
                return Film(half, depth, area, max(0.0, area - (2 * r - depth) * depth * half))
            }
        }
    }

    /** Exact solution of dv/dt = g + clamp(k*(u-v), -cap, cap), including both switch points. */
    fun advance(v: Double, u: Double, k: Double, g: Double, dt: Double, cap: Double): Double {
        if (k <= 0 || cap <= 0 || !u.isFinite() || !k.isFinite()) return v + g*dt
        val bound = cap/k
        var x = v-u
        var time = dt
        if (abs(x) > bound) {
            val a = g - sign(x)*cap
            if (a*x >= 0) return v + a*time
            val t = (sign(x)*bound-x)/a
            if (t >= time) return v + a*time
            time -= t
            x = sign(x)*bound
        }
        if (abs(g) > cap) {
            val limit = sign(g)*bound
            val t = ln((g-k*x)/(g-k*limit))/k
            if (t < time) return u + limit + (g-sign(g)*cap)*(time-t)
        }
        return u + x + (g-k*x)*(-expm1(-k*time)/k)
    }

    fun hermite(a: Double,b: Double,da: Double,db: Double,t: Double,length: Double): Double =
        a + (b-a)*t*t*(3-2*t) + length*t*(1-t)*((1-t)*da - t*db)

    inline fun classify(matches: (FluidCategory) -> Boolean): FluidCategory =
        FluidCategory.entries.firstOrNull { it != FluidCategory.GENERIC && matches(it) } ?: FluidCategory.GENERIC
}
