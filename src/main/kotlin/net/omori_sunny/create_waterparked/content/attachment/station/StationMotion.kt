package net.omori_sunny.create_waterparked.content.attachment.station

import kotlin.math.PI
import kotlin.math.sin

/**
 * Readout animation sampled on the render thread. No ticking, persistence or references to the
 * level. Pause, backwards Ponder seeks and a first observation all give a well-defined pose.
 */
internal class StationMotion {
    private var observed = Double.NaN
    private var changedAt = 0.0
    private var triggeredAt = Double.NEGATIVE_INFINITY
    private var on = false
    private var from = 0f
    private var target = 0
    private var oldUnits = 0f
    private var oldTens = 0f

    fun observe(reading: Int, powered: Boolean, time: Double) {
        if (observed.isNaN() || time < observed || time - observed > 40.0) {
            from = reading.toFloat()
            oldUnits = (reading % 10).toFloat()
            oldTens = (reading / 10).toFloat()
            target = reading
            changedAt = time
            triggeredAt = Double.NEGATIVE_INFINITY
            on = false
        }
        observed = time
        if (powered && !on) triggeredAt = time
        on = powered
        if (reading == target) return
        from = value
        oldUnits = units
        oldTens = tens
        target = reading
        changedAt = time
    }

    private fun ease(ticks: Double, duration: Double): Float {
        val t = (ticks / duration).coerceIn(0.0, 1.0)
        return (t * t * (3 - 2 * t)).toFloat()
    }

    private fun wheel(start: Float, end: Int): Float {
        // The next face after 9 is 0. Never send the wheel all the way around in reverse.
        val delta = (end - start) % 10f
        val shortest = if (delta > 5f) delta - 10f else if (delta < -5f) delta + 10f else delta
        return (start + shortest * ease(observed - changedAt, 4.0)) % 10f
    }

    val value get() = from + (target - from) * ease(observed - changedAt, 6.0)
    val units get() = wheel(oldUnits, target % 10)
    val tens get() = wheel(oldTens, target / 10)
    val needleDegrees get() = 76f - value.coerceIn(0f, 320f) * .475f
    val pinRise get() = value.coerceIn(0f, 4f) / 4f
    val glassDegrees get() = 180f * ease(observed - triggeredAt, 10.0)
    val bellDegrees: Float get() {
        val elapsed = observed - triggeredAt
        if (elapsed >= 18.0) return 0f
        val decay = 1 - elapsed / 18.0
        return (16 * sin(elapsed * PI / 4.0) * decay * decay).toFloat()
    }
}
