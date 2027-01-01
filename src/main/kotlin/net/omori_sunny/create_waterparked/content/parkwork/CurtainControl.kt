package net.omori_sunny.create_waterparked.content.parkwork

/**
 * A full curtain waits for low, then latches the first non-zero signal.
 * The saved control slot holds 0 (waiting), 1 (ready) or ticks left + 1.
 * Both water solvers advance it BEFORE tracing this tick's paid outlets.
 */
internal object CurtainControl {
    const val PERIOD = 4
    const val LIMIT = 15*PERIOD
    const val FIRE = -1

    fun advance(code: Int, power: Int, ticks: Int): Int = when {
        code > 1 -> if (code <= 1+ticks) FIRE else code-ticks
        power == 0 -> 1
        power > 0 && code == 1 -> 1+PERIOD*minOf(power,15)
        else -> code
    }

    fun signal(ticks: Int) = (ticks+PERIOD-1)/PERIOD
}
