package net.omori_sunny.create_waterparked.client.particle.slide

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sqrt

/** Tick-only, disjoint pairs. No particle is consumed or steered. Retaining a partner while its
 * neck thins avoids nearest-neighbour flicker; interpolation is left to the batch. */
internal class SplashFusion(private val p: SlideFxPool) {
    private val n = p.active.size
    private val head = IntArray(8192)
    private val next = IntArray(n)
    private val family = IntArray(n)
    private val radius = DoubleArray(n)
    private val previous = DoubleArray(n)
    private val current = DoubleArray(n)
    // Exact immutable keys, not their hashes: a slide edge (with its space) or an event world,
    // and a component-aware fluid key. A null tag excludes legacy particles and non-water fluids.
    private val domain = arrayOfNulls<Any>(n)
    private val liquid = arrayOfNulls<Any>(n)
    private val run = LongArray(n)
    val mate = IntArray(n) { -1 }
    var pairs = 0; private set
    var probes = 0; private set

    fun tag(i: Int, scope: Any, fluid: Any, runId: Long) {
        domain[i] = scope; liquid[i] = fluid; run[i] = runId
    }

    fun free(i: Int) {
        domain[i] = null; liquid[i] = null
        if (mate[i] >= 0) split(i, mate[i])
    }

    private fun split(i: Int, j: Int) {
        mate[i] = -1; mate[j] = -1; pairs--
    }

    fun blend(i: Int, t: Double): Double {
        val j = mate[i]
        if (j < 0) return .0
        val k = minOf(i, j)
        return previous[k] + (current[k] - previous[k])*t
    }

    private fun family(i: Int, x: Double, y: Double, z: Double, range2: Double): Int {
        if (domain[i] == null || p.size[i] <= .0 || p.contracted[i]) return 0
        val dx = p.x[i]-x; val dy = p.y[i]-y; val dz = p.z[i]-z
        if (dx*dx + dy*dy + dz*dz >= range2) return 0
        val group = when (p.kind[i]) {
            SlideFxPool.DROP, SlideFxPool.ARC, SlideFxPool.SKIM -> 1
            SlideFxPool.SHEET, SlideFxPool.THREAD -> 2
            SlideFxPool.BOIL -> 3
            SlideFxPool.FIZZ -> 4
            else -> return 0 // radial silhouettes, constrained wakes and mist stand alone
        }
        val age = (p.age[i] + .5) / p.life[i]
        val reach = when (group) {
            1 -> 1.75
            2 -> 1.95
            3 -> .46 + .44*age
            else -> 1.4
        }
        radius[i] = minOf(.30, p.size[i]*reach)
        return group
    }

    // Negative means incompatible (release immediately); zero allows one final taper to nothing.
    private fun weight(i: Int, j: Int): Double {
        if (family[i] == 0 || family[i] != family[j] || run[i] != run[j] ||
            p.palette[i] != p.palette[j] || p.color[i] != p.color[j]) return -1.0
        val dx = p.x[j]-p.x[i]; val dy = p.y[j]-p.y[i]; val dz = p.z[j]-p.z[i]
        val distance2 = dx*dx + dy*dy + dz*dz
        val reach = radius[i] + radius[j]
        if (distance2 >= reach*reach) return .0
        if (domain[i] != domain[j] || liquid[i] != liquid[j]) return -1.0
        if (p.nx[i]*p.nx[j] + p.ny[i]*p.ny[j] + p.nz[i]*p.nz[j] < .90) return -1.0
        if (family[i] >= 3 && (abs(dx*p.nx[i]+dy*p.ny[i]+dz*p.nz[i]) > .045 ||
                abs(dx*p.nx[j]+dy*p.ny[j]+dz*p.nz[j]) > .045 || abs(p.s[i]-p.s[j]) > .7)) return -1.0
        val u = p.vx[i]-p.vx[j]; val v = p.vy[i]-p.vy[j]; val w = p.vz[i]-p.vz[j]
        val slip = ((sqrt(u*u + v*v + w*w)-.055)/.19).coerceIn(.0, 1.0)
        val q = ((1 - sqrt(distance2)/reach)*1.55).coerceIn(.0, 1.0)
        return q*q*(3-2*q)*(1-slip*slip)
    }

    // A cell is wider than two maximum radii. Bound both individual chains and total visits so
    // even thousands of incompatible particles occupying one point cannot cause quadratic work.
    private fun cell(value: Double) = floor(value*1.6).toInt()
    private fun hash(x: Int, y: Int, z: Int) = (x*73856093 xor y*19349663 xor z*83492791) and head.lastIndex

    fun update(x: Double, y: Double, z: Double, range: Double) {
        probes = 0
        if (range <= .0 || p.count < 2) {
            if (pairs > 0) { mate.fill(-1); pairs = 0 }
            return
        }
        for (k in 0 until p.count) {
            val i = p.active[k]
            family[i] = family(i, x, y, z, range*range)
        }
        for (k in 0 until p.count) {
            val i = p.active[k]; val j = mate[i]
            if (i >= j) continue
            val target = weight(i,j)
            if (target < .0 || target <= .01 && current[i] <= .01) split(i,j)
            else {
                previous[i] = current[i]
                current[i] = if (target <= .01) .0 else current[i] + (target-current[i])*.65
            }
        }
        head.fill(-1)
        for (k in 0 until p.count) {
            val i = p.active[k]
            if (family[i] == 0 || mate[i] >= 0) continue
            val cx = cell(p.x[i]); val cy = cell(p.y[i]); val cz = cell(p.z[i])
            var best = -1; var score = .04
            val stop = probes + 32
            search@ for (a in cx-1..cx+1) for (b in cy-1..cy+1) for (c in cz-1..cz+1) {
                var j = head[hash(a,b,c)]
                var left = 6
                while (j >= 0 && left-- > 0) {
                    if (probes >= stop) break@search
                    probes++
                    if (mate[j] < 0) {
                        val candidate = weight(i,j)
                        if (candidate > score) { score = candidate; best = j }
                    }
                    j = next[j]
                }
            }
            if (best >= 0) {
                mate[i] = best; mate[best] = i; pairs++
                val index = minOf(i,best)
                previous[index] = .0; current[index] = score*.65
            } else {
                val h = hash(cx,cy,cz); next[i] = head[h]; head[h] = i
            }
        }
    }
}
