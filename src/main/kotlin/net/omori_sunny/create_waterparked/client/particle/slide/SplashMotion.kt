package net.omori_sunny.create_waterparked.client.particle.slide

import kotlin.math.*

/** Origin and energy rules shared by tick emitters. Speeds and flux use the solver's units. */
object SplashMotion {
    fun intake(start: Double, end: Double, sign: Int): Double {
        val inset = min(.04, (end-start)*.45)
        return if (sign > 0) start+inset else end-inset
    }

    // Two independent rotations (golden ratio and sqrt(2) modulo one) in unsigned 32-bit turns.
    // Wrap is intentional. Source phase is stable and adjacent credits never bunch up like RNG.
    internal fun along(id: Long, ordinal: Int) =
        ((FxKeys.fold(id,0x7431).toInt() - ordinal*1640531527).toLong() and 0xffffffffL) / 4294967296.0
    internal fun across(id: Long, ordinal: Int) =
        ((FxKeys.fold(id,0x318a).toInt() + ordinal*1779033705).toLong() and 0xffffffffL) / 4294967296.0

    internal fun intakeArc(start: Double, end: Double, sign: Int, id: Long, ordinal: Int): Double {
        val inset = min(.36,(end-start)*.45)*(.06+.94*along(id,ordinal))
        return min(Math.nextDown(end),if (sign > 0) start+inset else end-inset)
    }

    fun edgeArc(start: Double, end: Double, key: Long, ordinal: Int = 0) =
        min(Math.nextDown(end),start + (end-start)*(.02 + .96*along(key,ordinal)))

    internal fun bendArc(start: Double, end: Double, peak: Double, id: Long, ordinal: Int): Double {
        val radius = min(.82,(end-start)*.25)
        // Trim the sampling window, not the samples, or a bend near the lip piles up at the end.
        return edgeArc(max(start,peak-radius),min(end,peak+radius),id,ordinal)
    }

    internal fun rimSide(edge: Double, id: Long, ordinal: Int): Double {
        val inset = .003 + .042*across(id,ordinal)
        return if (edge == .0) inset else 1-inset
    }

    internal fun rimScale(id: Long, ordinal: Int, bend: Boolean) =
        (if (bend) .43 else .34) + .21*((FxKeys.fold(id,ordinal.toLong()) ushr 40)/16777216.0)

    internal fun rimLayer(energy: Double) = if (energy < .18) SlideFxPool.FIZZ else SlideFxPool.SKIM

    fun energy(v: Double) = ((abs(v)-2.0)/12.0).coerceIn(.0,1.0)
    // Credits are individual particles, not batches. At default density a fast near stream spans
    // consecutive ticks; distant or slow rates keep their fraction rather than forcing a minimum.
    fun intakeRate(energy: Double, flux: Double) = .16 + .29*energy + min(.11, flux*.06)
    /** Credits per side per tick. Integrate over wet arc length, not the number of mesh rows. */
    fun edgeRate(v: Double, length: Double): Double {
        val u = max(.0, abs(v)-.35)
        return .8 * u*u / (144 + u*u) * (length/6)
    }
    fun bendRate(energy: Double, power: Double) = .12 + .18*energy + .25*power
    fun lipRate(energy: Double) = .14 + .38*energy
    fun landingRate(power: Double) = .31 + .32*power
    fun landingLayer(ordinal: Int) = when (ordinal and 15) {
        0 -> SlideFxPool.RING
        1 -> SlideFxPool.CROWN
        2, 6, 10, 14 -> SlideFxPool.BOIL
        7, 15 -> SlideFxPool.MIST
        else -> SlideFxPool.ARC
    }
    fun outerSide(bank: Double, curvature: Double): Double {
        val outside = if (abs(bank) > .04) bank else -curvature
        return if (outside > .0) 1.0 else .0
    }

    // At the lip along is fixed, so sweep narrow outer bands. In flight keep the exact free edges.
    fun strandSide(ordinal: Int, id: Long = 0L, lip: Boolean = false): Double = when (ordinal.mod(3)) {
        0 -> if (lip) .16*across(id,ordinal) else .0
        1 -> if (lip) 1-.16*across(id,ordinal) else 1.0
        else -> if (lip) .24 + .52*across(id,ordinal) else .1 + .8*along(id,ordinal)
    }

    fun strandBottom(ordinal: Int) = ordinal.mod(6) == 2

    internal fun strandLayer(ordinal: Int, lip: Boolean) = when {
        lip && ordinal.mod(6) == 5 -> SlideFxPool.SHEET // broad crest only on the inner top surface
        ordinal and 3 == 1 -> SlideFxPool.SKIM
        else -> SlideFxPool.THREAD
    }

    internal fun strandScale(width: Double, ordinal: Int) =
        sqrt(width).coerceIn(.42,1.32) * if (ordinal.mod(3) == 2) 1.0 else .72

    /** Last usable point in the same cumulative distance coordinates as the mesh. The solver's
     * adaptive time steps make a fixed percentage of flight length an unreliable lifetime guard. */
    internal inline fun <T> strandLimit(rows: List<T>, time: (T) -> Double, distance: (T) -> Double): Double {
        if (rows.size < 2) return .0
        val end = rows.last(); val length = distance(end); val cut = time(end) - .1
        if (length <= .0 || cut <= time(rows.first())) return .0
        var lo = 0; var hi = rows.lastIndex
        while (hi-lo > 1) {
            val mid = (lo+hi) ushr 1
            if (time(rows[mid]) < cut) lo = mid else hi = mid
        }
        val a = rows[lo]; val b = rows[hi]
        val t = (cut-time(a))/(time(b)-time(a))
        return ((distance(a)+(distance(b)-distance(a))*t)/length).coerceIn(.0,1.0)
    }

    // Step four cells upstream, against advection. Thirteen is coprime to the six skin phases:
    // neither edge nor the underside stays attached to a particular part of the arc.
    fun strandAlong(ordinal: Int, limit: Double, id: Long = 0L): Double {
        val cell = (ordinal.mod(13)*9)%13
        return limit*(.08 + .92*(cell + .4 + .2*across(id,ordinal))/13)
    }

    fun strandRate(speed: Double, vy: Double, width: Double, length: Double, distance: Double): Double {
        val reach = ((length-6)/7).coerceIn(.0,1.0)
        val near = ((20-distance)/4).coerceIn(.0,1.0)
        return breakupRate(speed,vy)*sqrt(width).coerceIn(.7,1.5)*(1 + .35*reach*near)
    }

    // Fifteen independent contacts per sixteen credits. Only the crown reuses its parent ring.
    internal fun contactIndex(ordinal: Int) = ordinal - (ordinal shr 4) - if (ordinal and 15 == 0) 0 else 1

    fun landingSide(ordinal: Int, id: Long = 0L): Double {
        val u = across(id,contactIndex(ordinal)) - .5
        return when (landingLayer(ordinal)) {
            SlideFxPool.RING, SlideFxPool.CROWN -> .5 + .30*u
            SlideFxPool.BOIL -> .5 + .82*u
            else -> .5 + .89*u
        }
    }

    fun remaining(end: Double, time: Double) = floor((end-time)*20 + 1e-8).toInt().coerceIn(0,6)
    fun breakupRate(speed: Double, vy: Double) = .16 + .20*energy(speed) + .18*(-vy/24).coerceIn(.0,1.0)
    fun impactPower(normalSpeed: Double, flux: Double) =
        (.48 + abs(normalSpeed)*.046 + min(.26, sqrt(max(.0,flux))*.12)).coerceAtMost(1.6)

    fun stretch(size: Double, speed: Double) = size + min(.53, speed*.49)
    fun burst(t: Double): Double {
        val rise = min(1.0, t*4)
        val fall = max(.0, (t-.25)/.75)
        return (.16 + .84*rise*(2-rise))*(1-.94*fall*fall)
    }
}

/** Snapshot of the two transformed edges already sampled by the contact grid. Pick directly from
 * the local rate distribution: a fast row can never pay for a droplet on a stationary one. */
internal class RimBand(capacity: Int) {
    private val x = DoubleArray(2*capacity); private val y = DoubleArray(x.size); private val z = DoubleArray(x.size)
    private val velocity = DoubleArray(capacity); private val rate = DoubleArray(capacity)
    private val cumulative = DoubleArray(capacity)
    var size = 0; private set

    fun clear() { size = 0 }

    fun add(lx: Double, ly: Double, lz: Double, rx: Double, ry: Double, rz: Double,
            signedV: Double, depth: Double, length: Double) {
        val i = size++; val j = 2*i
        x[j] = lx; y[j] = ly; z[j] = lz
        x[j+1] = rx; y[j+1] = ry; z[j+1] = rz
        velocity[i] = signedV
        rate[i] = SplashMotion.edgeRate(signedV,length) * ((depth-.001)/.024).coerceIn(.0,1.0)
    }

    /** Both banks use independent fractional clocks. Alternate who goes first on a tight budget. */
    inline fun emit(start: Int, end: Int, key: Long, section: Int, phases: FxPhases, tick: Long,
                    density: Double, rate: Double, cx: Double, cy: Double, cz: Double, out: SplashCoordinates,
                    request: (row: Int, side: Int, source: Long, id: Long, ordinal: Int) -> Unit) {
        for (j in 0..1) {
            val side = j xor (tick.toInt() and 1)
            val amount = weigh(start,end,side,cx,cy,cz)
            if (amount <= .0) continue
            val source = key xor (0x1e4bL+side*137L)
            val id = FxKeys.fold(source,section.toLong())
            val count = phases.emit(id,tick,amount,density,min(40.0,rate))
            repeat(count) { k ->
                val ordinal = phases.ordinal+k
                val i = pick(start,end,side,SplashMotion.along(id,ordinal),out)
                request(i,side,source,id,ordinal)
            }
        }
    }

    private fun weigh(start: Int, end: Int, side: Int, cx: Double, cy: Double, cz: Double): Double {
        var sum = .0
        for (i in start until end) {
            val j = 2*i+side
            val dx = x[j]-cx; val dy = y[j]-cy; val dz = z[j]-cz
            val d2 = dx*dx+dy*dy+dz*dz
            if (d2 < 48*48) {
                val lod = ((48-sqrt(d2))/38).coerceAtMost(1.0)
                sum += rate[i]*lod*lod
            }
            cumulative[i] = sum
        }
        return sum
    }

    /** Call only after a positive weight. Skip zero-weight plateaus including a dry first row. */
    private fun pick(start: Int, end: Int, side: Int, fraction: Double, out: SplashCoordinates): Int {
        val target = fraction*cumulative[end-1]
        var lo = start; var hi = end-1
        while (lo < hi) {
            val mid = (lo+hi) ushr 1
            if (cumulative[mid] <= target) lo = mid+1 else hi = mid
        }
        val j = 2*lo+side
        out.x = x[j]; out.y = y[j]; out.z = z[j]; out.speed = velocity[lo]
        return lo
    }
}

/** Mutable world-space position and orthonormal surface basis. */
open class SplashCoordinates {
    var x = .0; var y = .0; var z = .0
    var vx = .0; var vy = .0; var vz = .0
    var nx = .0; var ny = 1.0; var nz = .0
    var tx = .0; var ty = .0; var tz = 1.0
    var speed = .0

    /** Use the transported skin verbatim. Its velocity already includes carrier motion. */
    fun sheet(a: Double, b: Double, c: Double, u: Double, v: Double, w: Double, l: Double, m: Double, n: Double) {
        x = a; y = b; z = c; vx = u; vy = v; vz = w
        speed = sqrt(u*u+v*v+w*w)
        basis(l,m,n,u,v,w)
    }

    protected fun basis(l: Double, m: Double, n: Double, u: Double, v: Double, w: Double) {
        val length = sqrt(l*l + m*m + n*n)
        if (length > 1e-6 && length.isFinite()) {
            nx = l/length; ny = m/length; nz = n/length
        } else { nx = .0; ny = 1.0; nz = .0 }
        val dot = nx*u + ny*v + nz*w
        tx = u - dot*nx; ty = v - dot*ny; tz = w - dot*nz
        var len = sqrt(tx*tx + ty*ty + tz*tz)
        if (len < 1e-6 || !len.isFinite()) {
            if (abs(ny) > .9) { tx = .0; ty = -nz; tz = ny }
            else { tx = nz; ty = .0; tz = -nx }
            len = sqrt(tx*tx + ty*ty + tz*tz)
        }
        tx /= len; ty /= len; tz /= len
    }

    /** Use normal speed for energy only. Retain a little tangential drift, not the incoming plunge. */
    fun deflect(hit: Double) {
        vx = (vx+nx*hit)*.18; vy = (vy+ny*hit)*.18; vz = (vz+nz*hit)*.18
    }

    /** Align a short wake with the sweep across the water. A plunge or a
     * nearly stationary limb leaves the surface tangent as the stable axis. */
    fun skim(incident: Double) {
        deflect(incident)
        val drift = sqrt(vx*vx+vy*vy+vz*vz)
        if (drift > .09 && drift.isFinite()) {
            tx = vx/drift; ty = vy/drift; tz = vz/drift
        }
    }

    /** Candidate on the impact plane, always relative to the server anchor, never the last bead. */
    internal inline fun scatter(a: Double, b: Double, c: Double, id: Long, index: Int, scale: Double,
                                accept: () -> Boolean) {
        val u = (SplashMotion.along(id,index)-.5)*.30*scale
        val v = (SplashMotion.across(id,index)-.5)*.30*scale
        x = a + tx*u + (ny*tz-nz*ty)*v
        y = b + ty*u + (nz*tx-nx*tz)*v
        z = c + tz*u + (nx*ty-ny*tx)*v
        if (!accept()) { x = a; y = b; z = c }
    }
}

/** Ordered SpriteSet clips: four frames per shape, four 16px material tiles per 32px sprite. */
object SplashFrames {
    const val DROP = 0; const val MIST = 1; const val FOAM = 2; const val BUBBLE = 3; const val SPARK = 4
    const val WATER = 0; const val MAGMA = 1; const val AMBER = 2; const val TINTED = 3
    fun frame(t: Double) = (t*4).toInt().coerceIn(0,3)
    fun frameCount(set: Int) = if (set == DROP || set == FOAM) 12 else 4
    fun offset(kind: Int) = when (kind) {
        SlideFxPool.SHEET, SlideFxPool.BOIL -> 4
        SlideFxPool.THREAD, SlideFxPool.CROWN -> 8
        else -> 0
    }
}
