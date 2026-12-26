package net.omori_sunny.create_waterparked.client.particle.slide

/** Many textured fluids supply a white (unmodulated) vertex tint. Grayscale FX need a base pigment. */
object FxPigment {
    fun tinted(tint: Int, fallback: Int): Int = if ((tint and 0xffffff) == 0xffffff) fallback else tint and 0xffffff
}

object FxImpactGate {
    // Switch as the regular 64-block spray starts fading. Matches the server's broadcast radius.
    const val IMPACT_RANGE = 128.0
    fun distantFoam(distanceSq: Double) = distanceSq >= 52.0*52 && distanceSq < IMPACT_RANGE*IMPACT_RANGE

    fun downward(vx: Double, vy: Double, vz: Double, nx: Double, ny: Double, nz: Double): Boolean =
        ny > .5 && vy < 0 && vx*nx + vy*ny + vz*nz < 0
}

/** Dense live index + free stack. Slots never move, including when the configured live limit shrinks. */
class SlideFxPool(capacity: Int = 4096) {
    companion object {
        const val DROP = 0; const val MIST = 1; const val RING = 2; const val WAKE = 3
        const val BOIL = 4; const val CROWN = 5; const val SHEET = 6; const val THREAD = 7
        const val FIZZ = 8; const val ARC = 9; const val SKIM = 10
        fun surface(kind: Int) = kind == RING || kind == WAKE || kind == BOIL || kind == FIZZ
        fun range(kind: Int, distantImpact: Boolean) = when (kind) {
            MIST, WAKE, FIZZ -> 32.0
            RING, BOIL -> if (distantImpact) FxImpactGate.IMPACT_RANGE else 64.0
            else -> 64.0
        }
    }
    private val n = capacity.coerceIn(0, 4096)
    private val stack = IntArray(n) { n - 1 - it }
    private val index = IntArray(n) { -1 }
    val active = IntArray(n)
    var count = 0; private set
    private var maximum = n
    val free get() = maximum - count
    val x = DoubleArray(n); val y = DoubleArray(n); val z = DoubleArray(n)
    val px = DoubleArray(n); val py = DoubleArray(n); val pz = DoubleArray(n)
    val vx = DoubleArray(n); val vy = DoubleArray(n); val vz = DoubleArray(n)
    val nx = DoubleArray(n); val ny = DoubleArray(n); val nz = DoubleArray(n)
    val tx = DoubleArray(n); val ty = DoubleArray(n); val tz = DoubleArray(n)
    val gravity = DoubleArray(n); val size = DoubleArray(n); val drag = DoubleArray(n)
    val age = IntArray(n); val life = IntArray(n); val kind = IntArray(n)
    val seed = IntArray(n); val color = IntArray(n); val light = IntArray(n)
    val attachment = IntArray(n); val s = DoubleArray(n); val lateral = DoubleArray(n)
    val width = DoubleArray(n); val spread = DoubleArray(n); val sprite = IntArray(n)
    val contracted = BooleanArray(n)
    val strand = BooleanArray(n)
    val distantImpact = BooleanArray(n)
    val palette = IntArray(n)
    val bounce = IntArray(n)
    private val plane = DoubleArray(n)
    /** Installed once by the owner so even expiry, shrink and invalid samples drop object references. */
    var onRelease: Release? = null

    fun limit(value: Int) {
        maximum = value.coerceIn(0, n)
        while (count > maximum) release(active[count - 1])
    }

    fun take(): Int {
        if (count >= maximum) return -1
        val i = stack[n - 1 - count]
        index[i] = count; active[count++] = i
        age[i] = 0; life[i] = 1; attachment[i] = -1; drag[i] = 1.0; gravity[i] = 0.0
        x[i] = 0.0; y[i] = 0.0; z[i] = 0.0; vx[i] = 0.0; vy[i] = 0.0; vz[i] = 0.0
        px[i] = .0; py[i] = .0; pz[i] = .0
        nx[i] = .0; ny[i] = 1.0; nz[i] = .0; tx[i] = .0; ty[i] = .0; tz[i] = 1.0
        width[i] = .0; lateral[i] = .5; s[i] = .0; spread[i] = .0; size[i] = .0
        bounce[i] = 0; plane[i] = .0; contracted[i] = false; strand[i] = false; kind[i] = DROP
        distantImpact[i] = false
        palette[i] = 0; sprite[i] = 0; seed[i] = 0; light[i] = 0; color[i] = -1
        return i
    }

    fun release(i: Int) {
        if (i !in 0 until n || index[i] < 0) return
        val last = active[--count]
        active[index[i]] = last; index[last] = index[i]; index[i] = -1
        stack[n - 1 - count] = i
        onRelease?.freed(i)
    }

    fun offset(i: Int, across: Double, lift: Double) {
        x[i] += (ny[i]*tz[i]-nz[i]*ty[i])*across + nx[i]*lift
        y[i] += (nz[i]*tx[i]-nx[i]*tz[i])*across + ny[i]*lift
        z[i] += (nx[i]*ty[i]-ny[i]*tx[i])*across + nz[i]*lift
    }

    /** World-space carrier + local launch impulses in blocks/s. Convert exactly once. */
    fun launch(i: Int, dx: Double, dy: Double, dz: Double, inherit: Double, along: Double, across: Double, up: Double) {
        vx[i] = (dx*inherit + tx[i]*along + (ny[i]*tz[i]-nz[i]*ty[i])*across + nx[i]*up)/20
        vy[i] = (dy*inherit + ty[i]*along + (nz[i]*tx[i]-nx[i]*tz[i])*across + ny[i]*up)/20
        vz[i] = (dz*inherit + tz[i]*along + (nx[i]*ty[i]-ny[i]*tx[i])*across + nz[i]*up)/20
    }

    fun armBounce(i: Int) {
        plane[i] = nx[i]*x[i] + ny[i]*y[i] + nz[i]*z[i]
        bounce[i] = 1
    }

    /** Match the swept path under -32 blocks/s². Advance() adds v before g, so launch with the
     * midpoint velocity for the first step. A bounded outward peel is the only extra impulse. */
    fun peel(i: Int, dx: Double, dy: Double, dz: Double, across: Double, up: Double) {
        strand[i] = true; gravity[i] = 32.0/400; drag[i] = 1.0
        launch(i,dx,dy,dz,1.0,.0,across,up)
        vy[i] -= gravity[i]*.5
    }

    private fun contact(i: Int) {
        val h = nx[i]*x[i] + ny[i]*y[i] + nz[i]*z[i] - plane[i]
        if (h > .0) return
        val v = nx[i]*vx[i] + ny[i]*vy[i] + nz[i]*vz[i]
        if (v >= .0) return
        offset(i, .0, -h)
        if (bounce[i] == 1) {
            val rebound = (-v*.32).coerceIn(.035, .085)
            vx[i] = (vx[i]-v*nx[i])*.48 + rebound*nx[i]
            vy[i] = (vy[i]-v*ny[i])*.48 + rebound*ny[i]
            vz[i] = (vz[i]-v*nz[i])*.48 + rebound*nz[i]
            bounce[i] = 2; size[i] *= .77
        } else {
            // The second contact reuses this very slot; it is not an unbudgeted child emission.
            bounce[i] = 0; kind[i] = FIZZ; sprite[i] = SplashFrames.BUBBLE
            age[i] = 0; life[i] = 5; size[i] *= 1.65
            vx[i] = .0; vy[i] = .0; vz[i] = .0; gravity[i] = .0
        }
    }

    /** Velocity is stored in blocks/tick. Discard unseen old paths; never integrate a giant step. */
    fun advance(elapsed: Int, constraint: Constraint? = null) {
        if (elapsed <= 0) return
        for (k in count - 1 downTo 0) {
            val i = active[k]
            if (elapsed >= life[i] - age[i]) { release(i); continue }
            age[i] += elapsed
            for (step in 0 until minOf(elapsed, 2)) {
                px[i] = x[i]; py[i] = y[i]; pz[i] = z[i]
                x[i] += vx[i]; y[i] += vy[i]; z[i] += vz[i]
                vx[i] *= drag[i]; vy[i] = vy[i] * drag[i] - gravity[i]; vz[i] *= drag[i]
                if (bounce[i] != 0) contact(i)
                if (!x[i].isFinite() || !y[i].isFinite() || !z[i].isFinite() || constraint?.keep(i) == false) {
                    release(i); break
                }
            }
        }
    }

    fun interface Constraint { fun keep(i: Int): Boolean }
    fun interface Release { fun freed(i: Int) }
}
