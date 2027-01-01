package net.omori_sunny.create_waterparked.client.particle.slide

/** Network stamps belong to the level clock. Particle ages and emission phases advance once
 * per distinct client step, even across a small server time correction. Never replay a gap. */
internal class FxClock {
    private var last = Long.MIN_VALUE
    private var started = false
    var tick = 0L; private set

    fun clear() { last = Long.MIN_VALUE; started = false; tick = 0L }
    fun discontinuity(now: Long) = last != Long.MIN_VALUE && now-last !in EVENT_WINDOW

    /** Several packets can arrive before the next client step. Retire the old
     * timestamps once, keeping the particle carrier's heartbeat monotonic. */
    fun resync(now: Long): Boolean {
        if (!discontinuity(now)) return false
        last = Long.MIN_VALUE
        return true
    }

    fun advance(now: Long): Boolean {
        if (now == last) return false
        tick = if (started) tick+1 else now
        started = true
        last = now
        return true
    }

    companion object { val EVENT_WINDOW = -3L..8L }
}

/** A packet is evidence of one impact, not proof of continuous flow. A second independent sample
 * at the same contact establishes a short lease. Renew on server time, fade on the client clock.
 * The final sample is only a pose: never replay its impulse, sound, or network sequence. */
internal class FxStreams<T : Any>(
    private val sameSource: (T, T) -> Boolean,
    private val sameContact: (T, T) -> Boolean
) {
    class Lane<T : Any> {
        var sample: T? = null
        var key = 0L
        var received = 0L
        var stamp = 0L
        var period = 0
        var candidate = false

        fun gain(now: Long): Double {
            if (sample == null) return .0
            val age = now - received
            if (age !in 0L..14L) { sample = null; return .0 }
            if (period == 0) return .0
            return when {
                age <= period -> 1.0
                else -> ((period + 4 - age)*.25).coerceAtLeast(.0)
            }
        }
    }

    val lanes = Array(256) { Lane<T>() }
    fun clear() { for (lane in lanes) lane.sample = null }

    /** False requests one immediate impact. A skipped catch-up tick may update an existing
     * source but must neither queue an impulse nor start tracking a new source. */
    fun offer(key: Long, now: Long, stamp: Long, sample: T, continuous: Boolean = true, emit: Boolean = true): Boolean {
        val start = mix(key)
        var spare: Lane<T>? = null
        for (k in 0..7) {
            val lane = lanes[(start + k) and lanes.lastIndex]
            val old = lane.sample
            if (old == null || now - lane.received !in 0L..14L) {
                if (spare == null) spare = lane
            } else if (lane.key == key && sameSource(old, sample)) {
                // Check the source's watermark BEFORE its pose: a late packet at the old pool
                // must not displace a newer wall hit or buy another lease at the pool.
                if (stamp < lane.stamp) return !emit || continuous
                if (stamp == lane.stamp) return !emit || continuous && sameContact(old, sample)
                val elapsed = stamp - lane.stamp
                val renew = continuous && lane.candidate && elapsed in 1L..12L && sameContact(old, sample)
                lane.period = if (renew) elapsed.toInt().coerceAtLeast(6) else 0
                lane.candidate = continuous
                lane.sample = sample; lane.received = now; lane.stamp = stamp
                return !emit || renew
            }
        }
        if (!emit || !continuous) return !emit
        val lane = spare ?: return false // A full lease table is not a reason to lose a real impact.
        lane.key = key; lane.sample = sample; lane.candidate = true
        lane.period = 0; lane.received = now; lane.stamp = stamp
        return false
    }
}
