package net.omori_sunny.create_waterparked.content.parkwork

import kotlin.math.PI
import kotlin.math.sin

/** All buckets keep their real capacity. Only the trip point is half a tank. */
internal object BucketMotion {
    fun threshold(capacity: Int) = capacity / 2

    fun percent(water: Int, capacity: Int, phase: Phase = Phase.FILL): Int? = when (phase) {
        Phase.FILL -> (water * 100 / threshold(capacity)).coerceIn(0, 100)
        Phase.TIP, Phase.DUMP -> 100
        Phase.RETURN -> null // Resetting, not filling the next bucket yet.
    }

    /** One soft rebound against the stop, never through it. Zero velocity at each join. */
    fun bounce(t: Double): Double {
        if (t <= 0.0) return 0.0
        if (t >= 1.0) return 1.0
        if (t < .7) {
            val u = t / .7
            return u * u * (3 - 2 * u)
        }
        val recoil = sin(PI * (t - .7) / .3)
        return 1 - .055 * recoil * recoil
    }
}
