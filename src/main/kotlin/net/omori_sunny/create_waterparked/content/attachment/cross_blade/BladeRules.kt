package net.omori_sunny.create_waterparked.content.attachment.cross_blade

import java.time.LocalDate
import java.time.Month
import java.util.ArrayDeque
import java.util.UUID
import kotlin.math.abs

internal object BladeRules {
    const val PATH = "cross_blade_attachment"
    const val EPS = 1e-5
    fun visible(date: LocalDate, configured: Boolean) = configured || date.month == Month.APRIL && date.dayOfMonth == 1
    fun rpm(speed: Float) = if (speed.isFinite()) speed else 0f
    fun damage(speed: Float) = 14f + 8f * (abs(rpm(speed)) / 128f).coerceAtMost(1f)

    /** Binary search from the open end. Classify both endpoints with the same snap tolerance. */
    inline fun <T> visit(sorted: List<T>, from: Double, to: Double, arc: (T) -> Double, stop: (Int) -> Boolean): Boolean {
        if (from == to || !from.isFinite() || !to.isFinite()) return false
        val forward = to > from
        var lo = 0
        var hi = sorted.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            val s = arc(sorted[mid])
            if (if (forward) s <= from + EPS else s < from - EPS) lo = mid + 1 else hi = mid
        }
        var i = if (forward) lo else lo - 1
        while (i in sorted.indices) {
            val s = arc(sorted[i])
            if (if (forward) s > to + EPS else s < to - EPS) break
            if (stop(i)) return true
            i += if (forward) 1 else -1
        }
        return false
    }
}

/** A constant-speed interval. Clients and physics evaluate the same clock without a per-tick packet. */
internal class BladePhase(val start: Long, degrees: Double, speed: Float) {
    val angle = if (degrees.isFinite()) degrees % 360.0 else 0.0
    val rpm = BladeRules.rpm(speed)
    val step = rpm * .3

    fun at(tick: Long, partial: Double = 0.0): Double {
        if (start == DETACHED || step == 0.0) return angle
        return (angle + ((tick - start) * step) % 360.0 + partial.coerceIn(0.0, 1.0) * step) % 360.0
    }

    fun align(tick: Long, speed: Float): BladePhase =
        if (start != DETACHED && rpm == BladeRules.rpm(speed)) this else BladePhase(tick, at(tick), speed)

    companion object {
        // A disk load resumes from the saved orientation when the chunk first acquires a clock.
        const val DETACHED = Long.MIN_VALUE
    }
}

/** Per level. No entity references survive a cut, even when hurt() removes the rider. */
internal class BladeBudget {
    private data class Cut(val rider: UUID, val host: Long, val revision: Long)
    private class Counts(var candidates: Int = 0, var hits: Int = 0)
    private val counts = HashMap<UUID, Counts>()
    private val cooling = HashSet<Cut>()
    private val expiry = ArrayDeque<Pair<Long, Cut>>()
    private var lastTick = Long.MIN_VALUE
    private var effects = 0
    var overflows = 0L
        private set

    fun advance(tick: Long) {
        if (tick == lastTick) return
        counts.clear(); effects = 0
        while (expiry.isNotEmpty() && expiry.first.first <= tick) cooling.remove(expiry.removeFirst().second)
        lastTick = tick
    }
    fun candidate(id: UUID, tick: Long): Boolean {
        advance(tick)
        val count = counts.getOrPut(id) { Counts() }
        if (++count.candidates <= 16 && count.hits < 4) return true
        overflows++
        return false
    }
    fun reserve(id: UUID, host: Long, revision: Long, tick: Long): Boolean {
        advance(tick)
        val count = counts.getOrPut(id) { Counts() }
        val cut = Cut(id, host, revision)
        if (count.hits >= 4 || !cooling.add(cut)) return false
        count.hits++
        expiry.addLast(tick + 10 to cut)
        return true
    }
    fun effect() = effects++ < 32
}
