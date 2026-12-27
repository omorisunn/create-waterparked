package net.omori_sunny.create_waterparked.client.particle.slide

/** All lanes share the actual frame counter, including ticks that run before one render. */
class SlideSplashBudget {
    companion object {
        const val REQUESTS = 2048
        private const val LANES = 128
        fun tier(distance: Double, previous: Int): Int = when {
            !distance.isFinite() || distance < 0 || distance >= 64 || previous == 3 && distance >= 62 -> 3
            distance >= 32 + when (previous) { 0, 1 -> 1; 2, 3 -> -1; else -> 0 } -> 2
            distance >= 16 + when (previous) { 0 -> 1; 1, 2, 3 -> -1; else -> 0 } -> 1
            else -> 0
        }
    }
    private val lane = LongArray(LANES)
    private val weight = IntArray(LANES)
    private val head = IntArray(LANES * 3)
    private val tail = IntArray(head.size)
    private val next = IntArray(REQUESTS)
    private val source = IntArray(REQUESTS)
    private val sourceIds = LongArray(REQUESTS * 2)
    private val sourceCount = IntArray(sourceIds.size)
    private val rim = IntArray(64)
    private var rimCount = 0
    private var rimLimit = 0
    internal val acceptsRim get() = rimLimit > 0 && rimCount < rim.size && count < REQUESTS
    private var lanes = 0
    private var cursor = 0
    private var count = 0
    private var limit = 0
    private var single = 0
    private var visible = 0
    private var quads = 0
    val served = IntArray(LANES)
    val requested = IntArray(LANES)
    val capped = IntArray(LANES)
    val winner = IntArray(REQUESTS)
    var granted = 0; private set
    var overflow = 0; private set
    var frameBirths = 0; private set
    var drawn = 0; private set
    var faces = 0; private set
    var fused = 0; private set

    fun frame(maxVisible: Int, maxQuads: Int) {
        visible = maxVisible.coerceAtLeast(0); quads = maxQuads.coerceAtLeast(0)
        frameBirths = 0; drawn = 0; faces = 0; fused = 0
    }

    fun draw(cost: Int): Boolean {
        if (cost <= 0 || drawn >= visible || cost > quads - faces) return false
        drawn++; faces += cost
        return true
    }

    /** Two halves of a neck belong to two already admitted particles. Never displace a silhouette. */
    internal fun fuse(): Boolean {
        if (drawn / 2 <= fused || quads - faces < 2) return false
        faces += 2; fused++
        return true
    }

    /** Keep a symmetric crown at reduced detail, or leave the last faces for cheaper particles. */
    fun drawGroup(preferred: Int, minimum: Int): Int {
        val cost = minOf(preferred, quads - faces)
        return if (cost >= minimum && draw(cost)) cost else 0
    }

    fun begin(perTick: Int, perFrame: Int, free: Int, perSource: Int) {
        limit = minOf(perTick, perFrame.coerceAtLeast(0) - frameBirths, free).coerceIn(0, REQUESTS)
        single = perSource.coerceAtLeast(0)
        rimCount = 0; rimLimit = minOf(16,limit/3,free/8)
        count = 0; lanes = 0; granted = 0; overflow = 0
        sourceCount.fill(-1); head.fill(-1); served.fill(0); requested.fill(0); capped.fill(0)
    }

    /** Index in the caller's reusable request buffer, or -1. 0 = event, 1 = drop/wake, 2 = mist. */
    fun request(route: Long, id: Long, priority: Int, importance: Int): Int {
        if (count == REQUESTS || priority !in 0..2) { overflow++; return -1 }
        var l = 0
        while (l < lanes && lane[l] != route) l++
        if (l == LANES) { overflow++; return -1 }
        if (l == lanes) { lanes++; lane[l] = route; weight[l] = 1 }
        weight[l] = maxOf(weight[l], importance.coerceIn(1, 4)); requested[l]++
        source[count] = sourceSlot(id)
        val q = l * 3 + priority
        if (head[q] < 0) head[q] = count else next[tail[q]] = count
        tail[q] = count; next[count] = -1
        return count++
    }

    private fun sourceSlot(id: Long): Int {
        var slot = mix(id) and sourceIds.lastIndex
        while (sourceCount[slot] >= 0 && sourceIds[slot] != id) slot = (slot + 1) and sourceIds.lastIndex
        if (sourceCount[slot] < 0) { sourceIds[slot] = id; sourceCount[slot] = 0 }
        return slot
    }

    /** Submitted last. Never add a route, change its weight, or compete in the event passes. */
    internal fun requestRim(id: Long): Int {
        if (!acceptsRim) return -1
        source[count] = sourceSlot(id)
        rim[rimCount++] = count
        return count++
    }

    private fun grant(l: Int, last: Int): Boolean {
        for (q in l * 3..l * 3 + last) {
            while (head[q] >= 0) {
                val i = head[q]; head[q] = next[i]
                val s = source[i]
                if (sourceCount[s] >= single) { capped[l]++; continue }
                sourceCount[s]++; served[l]++; winner[granted++] = i
                return true
            }
        }
        return false
    }

    fun resolve() {
        if (limit == 0) return
        val start = cursor % maxOf(1,lanes)
        if (lanes > 0) cursor = (start + 1) % lanes
        // Reserve at most 24 in circular passes. Borrow unused priority slots immediately.
        repeat(4) {
            for (k in 0 until lanes) {
                if (granted >= minOf(limit, 24)) break
                grant((start + k) % lanes, 1)
            }
        }
        val eventEnd = minOf(limit, granted + 12)
        for (priority in 0..2) {
            val end = if (priority == 0) eventEnd else limit
            while (granted < end) {
                val before = granted
                for (k in 0 until lanes) {
                    val l = (start + k) % lanes
                    for (j in 0 until weight[l]) if (granted == end || !grant(l, priority)) break
                    if (granted == end) break
                }
                if (before == granted) break
            }
        }
        val rimEnd = minOf(limit,granted + rimLimit)
        for (j in 0 until rimCount) {
            if (granted >= rimEnd) break
            val i = rim[j]; val s = source[i]
            if (sourceCount[s] >= single) continue
            sourceCount[s]++; winner[granted++] = i
        }
        frameBirths += granted
        limit = 0
    }
}

internal fun mix(key: Long): Int {
    val x = (key xor (key ushr 32)).toInt() * -1640531527
    return x xor (x ushr 16)
}

/** mix() selects a table bucket. Phase identities instead retain and avalanche every 64-bit
 * input independently: Long.hashCode() folds the upper half of packed block positions away. */
internal object FxKeys {
    fun fold(seed: Long, value: Long): Long {
        var z = (seed xor value) - 7046029254386353131L
        z = (z xor (z ushr 30)) * -4658895280553007687L
        z = (z xor (z ushr 27)) * -7723592293110705685L
        return z xor (z ushr 31)
    }

    fun world(epoch: Long, namespace: String, path: String): Long {
        var h = fold(0L,epoch)
        for (c in namespace) h = (h xor c.code.toLong()) * 1099511628211L
        h = (h xor 58L) * 1099511628211L // ':' cannot occur in either part
        for (c in path) h = (h xor c.code.toLong()) * 1099511628211L
        return h
    }

    fun edge(space: Long, a: Long, b: Long, branch: Int) =
        fold(fold(fold(space,minOf(a,b)),maxOf(a,b)),branch.toLong())

    // Nonnegative span indices and complemented outlet indices partition the same run.
    fun channel(edge: Long, run: Long, index: Int) = fold(fold(edge,run),index.toLong())
}

/** Fractional phase belongs to a source, never to a frame. Full credits expire even on denial. */
class FxPhases {
    private val ids = LongArray(4096)
    private val ticks = LongArray(ids.size) { Long.MIN_VALUE }
    private val fractions = DoubleArray(ids.size)
    private val tiers = IntArray(ids.size)
    private val ordinals = IntArray(ids.size)
    private val rates = DoubleArray(ids.size)
    var ordinal = 0; private set
    var tier = 0; private set
    var first = false; private set
    fun clear() = ticks.fill(Long.MIN_VALUE)

    fun emit(id: Long, tick: Long, amount: Double, density: Double, rate: Double, distance: Double = 0.0,
             smooth: Boolean = false): Int {
        first = false
        if (!amount.isFinite() || !density.isFinite() || !rate.isFinite() || amount < 0 || density <= 0 || rate <= 0) return 0
        val start = mix(id) and ids.lastIndex
        var i = -1
        for (k in 0..7) {
            val j = (start + k) and ids.lastIndex
            if (ticks[j] == Long.MIN_VALUE || tick - ticks[j] !in 0L..2L) {
                if (i < 0) i = j
            } else if (ids[j] == id) { i = j; break }
        }
        if (i < 0) return 0
        first = ticks[i] == Long.MIN_VALUE || ids[i] != id || tick - ticks[i] !in 0L..2L
        if (first) {
            fractions[i] = (mix(id xor 0x55af) ushr 8) / 16777216.0; tiers[i] = -1
            ordinals[i] = mix(id xor 0x2197) and 255
        }
        else if (ticks[i] == tick) return 0
        ids[i] = id; ticks[i] = tick
        tier = SlideSplashBudget.tier(distance, tiers[i]); tiers[i] = tier
        val lod = when (tier) { 0 -> 1.0; 1 -> .5; 2 -> .15; else -> 0.0 }
        rates[i] = if (!smooth || first || amount == .0) amount else rates[i] + (amount-rates[i])*.4
        val total = fractions[i] + minOf(rates[i] * density, rate / 20.0, 256.0) * lod
        fractions[i] = total - total.toInt()
        ordinal = ordinals[i]; ordinals[i] += total.toInt()
        return total.toInt()
    }
}
