package net.omori_sunny.create_waterparked.content.park

/** The gauge counts contiguous clear water cells, including when the reader is below the surface. */
internal sealed interface PoolDepth {
    data object Dry : PoolDepth
    data object OverLimit : PoolDepth
    data class Reading(val blocks: Int, val bottomY: Int) : PoolDepth

    companion object {
        const val LIMIT = 64

        inline fun measure(startY: Int, openWater: (Int) -> Boolean): PoolDepth {
            if (!openWater(startY)) return Dry
            var bottom = startY
            var top = startY
            while (openWater(bottom - 1)) {
                bottom--
                if (top - bottom >= LIMIT) return OverLimit
            }
            while (openWater(top + 1)) {
                top++
                if (top - bottom >= LIMIT) return OverLimit
            }
            return Reading(top - bottom + 1, bottom)
        }
    }
}

internal object RescueAid {
    const val RADIUS = 3.0
    const val REEL_REACH = 10.0
    const val BREATHING_TICKS = 5 * 20
    const val COOLDOWN_TICKS = 20 * 20
    private const val AIR = 5 * 30

    fun airAfterRescue(air: Int, maximum: Int) =
        if (air >= maximum) air else minOf(maximum, maxOf(air, 0) + AIR)

    /** Prefer the swimmer most in need, then the closest one. Only raycast potential winners. */
    inline fun <T : Any> choose(
        swimmers: List<T>,
        airFraction: (T) -> Double,
        distanceSquared: (T) -> Double,
        visible: (T) -> Boolean
    ): T? = chooseInRange(swimmers, RADIUS, airFraction, distanceSquared, visible)

    inline fun <T : Any> chooseInRange(
        swimmers: List<T>,
        radius: Double,
        airFraction: (T) -> Double,
        distanceSquared: (T) -> Double,
        visible: (T) -> Boolean
    ): T? {
        var chosen: T? = null
        var bestAir = Double.POSITIVE_INFINITY
        var bestDistance = Double.POSITIVE_INFINITY
        for (candidate in swimmers) {
            val distance = distanceSquared(candidate)
            if (distance > radius * radius) continue
            val air = airFraction(candidate)
            if (air > bestAir || (air == bestAir && distance >= bestDistance) || !visible(candidate)) continue
            chosen = candidate
            bestAir = air
            bestDistance = distance
        }
        return chosen
    }
}
