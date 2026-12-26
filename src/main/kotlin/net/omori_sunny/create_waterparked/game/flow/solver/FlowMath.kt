package net.omori_sunny.create_waterparked.game.flow.solver

import net.omori_sunny.create_waterparked.game.flow.api.ArcSpan
import net.omori_sunny.create_waterparked.game.flow.api.FluidCategory
import kotlin.math.*

object FlowMath {
    fun sweep(a: Double, b: Double, step: Double): List<ArcSpan> {
        require(step > 0 && step.isFinite() && a.isFinite() && b.isFinite())
        var lo = min(a,b)
        val hi = max(a,b)
        val out = ArrayList<ArcSpan>()
        var cell = floor(lo / step).toLong()
        while (lo < hi) {
            val end = min(hi, ++cell * step)
            if (end <= lo) continue
            out += ArcSpan(lo, end)
            lo = end
        }
        return out
    }

    data class Cell(val distance: Double, val v1: Double, val dt: Double, val stopped: Boolean = false,
                    val capDistance: Double = 0.0, val capTime: Double = 0.0)

    /** Integrate dv/dt = g - k*v to a spatial boundary, not a free fall followed by a drag kick. */
    fun advanceCell(v0: Double, g: Double, k: Double, h: Double, limit: Double): Cell {
        require(v0 in 0.0..limit && h >= 0 && k >= 0)
        if (limit == 0.0 || v0 == 0.0 && g <= 0) return Cell(.0,.0,.0,true)
        if (h == 0.0) return Cell(.0,v0,.0)
        val a = g-k*v0
        if (v0 > 0 && (v0 == limit && a >= 0 || abs(a)*h < 1e-14*v0*v0)) return Cell(h,v0,h/v0)
        fun capped(x: Double,t: Double) = Cell(h,limit,t+(h-x)/limit,capDistance=x,capTime=t)
        if (k == 0.0) {
            if (g < 0 && v0*v0 <= -2*g*h) return Cell(-v0*v0/(2*g),.0,-v0/g,true)
            if (g > 0 && v0*v0+2*g*h >= limit*limit)
                return capped((limit-v0)*(limit+v0)/(2*g),(limit-v0)/g)
            val v = sqrt(max(.0,v0*v0+2*g*h))
            return Cell(h,v,2*h/(v0+v))
        }
        if (g == 0.0) {
            val v = max(.0,v0-k*h)
            // The mathematical stop is at infinite time. Keep its location but cap the clock.
            val dt = if (v0 <= 1e-4) .0 else if (v <= 1e-4) ln(v0/1e-4)/k else -ln1p(-k*h/v0)/k
            return Cell(min(h,v0/k),v,dt,v==.0)
        }
        fun velocity(t: Double): Double {
            val z = k*t
            return when {
                z < 1e-4 -> v0+a*t*(1-z*(.5-z*(1.0/6-z/24)))
                z > 1 -> (g-a*exp(-z))/k
                else -> v0-a*expm1(-z)/k
            }
        }
        fun distance(t: Double): Double {
            val z = k*t
            if (z > 1) return (g*t+a*expm1(-z)/k)/k
            val e2 = if (z < 1e-4) .5-z*(1.0/6-z*(1.0/24-z/120)) else (1+expm1(-z)/z)/z
            return t*(v0+a*t*e2)
        }
        var event = Double.POSITIVE_INFINITY
        if (g < 0 || g > k*limit) {
            val bound = if (g < 0) .0 else limit
            val ratio = k*(bound-v0)/a
            event = if (ratio < 1) -ln1p(-ratio)/k else ln(abs(a/(g-k*bound)))/k
            val x = distance(event)
            if (x <= h) return if (g < 0) Cell(x,.0,event,true) else capped(x,event)
        }
        var lo = .0
        var hi = min(event,h/max(v0,.1))
        while (hi < event && distance(hi) < h) hi = min(event,hi*2)
        var t = hi
        repeat(48) {
            val residual = distance(t)-h
            val v = velocity(t)
            if (abs(residual) <= 1e-12) return Cell(h,v.coerceIn(.0,limit),t)
            if (residual > 0) hi = t else lo = t
            val next = if (v > 0) t-residual/v else lo
            t = if (next > lo && next < hi) next else (lo+hi)*.5
        }
        return Cell(h,velocity(t).coerceIn(.0,limit),t)
    }

    const val BANK_LIMIT = 65.0 * PI / 180.0
    fun bank(speed: Double, curvature: Double, down: Double) =
        atan2(-speed * speed * curvature, down).coerceIn(-BANK_LIMIT, BANK_LIMIT)

    // Reserve both chord sagitta (24-sided tube) and a linear clearance.
    fun bottom(inner: Double) = (inner * cos(PI / 24) - 1.0 / 512).coerceAtLeast(0.0)

    data class Film(val half: Double, val depth: Double, val area: Double, val excess: Double)
    fun film(r: Double, v: Double, flux: Double, slope: Double, viscosity: Double, maxHalf: Double): Film {
        if (r <= 0.0 || flux <= 0.0 || maxHalf <= 0.0) return Film(0.0, 0.0, 0.0, 0.0)
        // Visual water volume scales generously with slide radius while preserving speed/slope thinning and viscosity thickening.
        val qScale = (flux / 0.05).coerceAtLeast(0.0)
        val speedThin = (5.0 / max(v, 1.5)).pow(0.32)
        val slopeThin = exp(-0.10 * max(slope, 0.0))
        val viscThick = viscosity.pow(0.08)
        val area = 0.28 * r * r * qScale.pow(0.45) * speedThin * slopeThin * viscThick
        // Lush trough coverage (~58°-70° half-angle at nominal flow, tightening gracefully to ~46°-56° on fast chutes).
        val targetHalf = (1.12 * qScale.pow(0.20) * (5.0 / max(v, 1.5)).pow(0.15) * exp(-0.06 * max(slope, 0.0)) * viscosity.pow(-0.04))
            .coerceIn(0.48, 1.32)
        val maxDepth = 0.44 * r
        val half = min(maxHalf, max(targetHalf, area / ((2 * r - maxDepth) * maxDepth)))
        if (half <= 0.0) return Film(0.0, 0.0, area, area)
        val depth = min(maxDepth, r - sqrt(max(0.0, r * r - area / half)))
        return Film(half, depth, area, max(0.0, area - (2 * r - depth) * depth * half))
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
