package net.omori_sunny.create_waterparked.content.attachment.station

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Settings are values, never ordinals. Saved signals and readings are independent of
 * either the order of the menu or the locale on a joining client.
 */
internal enum class Instrument(val id: String, val default: Int, vararg val choices: Int) {
    SPEED("slide_speedometer", 12, 4, 8, 12, 16, 20, 24, 28, 32),
    MANIFEST("raft_detector", 0, 0, 1, 2, 3, 4),
    DIVIDER("passage_divider", 2, 2, 3, 4, 5, 6, 8, 10, 12, 16),
    DISPATCH("dispatch_timer", 2, 1, 2, 3, 5, 8, 12, 15),
    BELL("slide_bell", 0, 0, 1, 2, 3),
    BRAKE("slide_brake", 4, 2, 4, 6, 8);

    val blockId = "${id}_attachment"
    fun checked(setting: Int) = if (setting in choices) setting else default
    fun next(setting: Int) = choices[(choices.indexOf(checked(setting)) + 1) % choices.size]
    fun maxReading(setting: Int) = when (this) {
        SPEED -> 9999
        MANIFEST -> 4
        DIVIDER -> checked(setting) - 1
        DISPATCH -> 1200
        BELL -> 0
        BRAKE -> 100
    }

    /** Speed is stored in decimetres/sec, headway in ticks, brake reduction in percent. */
    fun signal(value: Int): Int = when (this) {
        SPEED -> value / 20
        DISPATCH -> value / 20
        BRAKE -> value * 15 / 100
        else -> value
    }.coerceIn(0, 15)

    fun halfWidth(setting: Int) = if (this == BRAKE) checked(setting) * .5 else .375

    companion object {
        private val byPath = entries.associateBy { it.id }
        fun byId(id: String) = byPath[id]
    }
}

internal object StationRules {
    /** Include arrival at the stripe but not departure or an idle sample at its centre. */
    fun crosses(from: Double, to: Double, at: Double): Boolean =
        from.isFinite() && to.isFinite() && at.isFinite() &&
            (from < at && to >= at || from > at && to <= at)

    fun speed(metresPerSecond: Double) = if (metresPerSecond.isFinite()) (metresPerSecond.coerceIn(.0, 999.9) * 10).roundToInt() else 0

    fun matches(mode: Int, riders: Int, capacity: Int) = when (mode) {
        0 -> true
        1 -> riders == 0
        2 -> riders > 0
        3 -> riders == capacity
        4 -> riders in 1 until capacity
        else -> false
    }

    fun reduction(rpm: Float): Int {
        if (!rpm.isFinite()) return 0
        val speed = min(256f, abs(rpm))
        return (100f * speed / (64f + speed)).roundToInt()
    }

    /**
     * Limit only the part of this step inside the fins. A fast traveller can cross
     * both ends in one tick. The unslowed run up to the leading edge still counts.
     */
    fun brakeScale(from: Double, to: Double, radius: Double, reduction: Int): Double {
        if (reduction <= 0 || !from.isFinite() || !to.isFinite() || from == to) return 1.0
        val sign = if (to > from) 1.0 else -1.0
        val a = from * sign
        val b = to * sign
        if (a >= radius || b <= -radius) return 1.0
        val before = maxOf(.0, -radius - a)
        val inside = radius - maxOf(a, -radius)
        val ratio = 1.0 - reduction.coerceAtMost(80) * .01
        val total = b - a
        val slowed = min(inside, (total - before) * ratio)
        val after = maxOf(.0, total - before - slowed / ratio)
        return ((before + slowed + after) / total).coerceIn(ratio, 1.0)
    }
}
