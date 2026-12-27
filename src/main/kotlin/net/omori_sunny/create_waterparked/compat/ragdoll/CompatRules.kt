package net.omori_sunny.create_waterparked.compat.ragdoll

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

internal object CompatRules {
    const val RADIUS = .35
    const val MARGIN = RADIUS + .03
    const val DT = .05

    inline fun enabled(config: Boolean, loaded: (String) -> Boolean) =
        config && loaded("ragdoll_reactions") && loaded("sable_player_ragdoll")

    inline fun assemblyClear(top: Int, clear: (Int) -> Boolean): Boolean {
        for (i in 1..6) if (!clear(top - i)) return false
        return true
    }

    fun correction(gap: Double, outward: Double, step: Double = DT) =
        (outward - maxOf(-2.0, gap / step)).coerceAtLeast(.0)

    fun wetDelta(flow: Double, axial: Double, immersion: Double, response: Double) =
        ((flow - axial) * (response * DT * immersion).coerceIn(.0, .2)).coerceIn(-1.0, 1.0)

    inline fun contact(r: Double, theta: Double, center: Double, half: Double, bottom: Double,
                       surfaceAt: (Double) -> Double = { bottom }): Double {
        val d = theta - center
        val offset = atan2(sin(d), cos(d))
        if (half <= .0 || abs(offset) > half) return .0
        // The distance to the water volume is zero everywhere inside it, not just at the surface.
        val distance = maxOf(.0, surfaceAt(offset / half) - r, r - bottom)
        return (1.0 - distance / RADIUS).coerceIn(.0, 1.0)
    }
}

internal class LaunchBudget {
    private var last: Int? = null
    fun available(tick: Int, active: Int, limit: Int) = last != tick && active < minOf(8, limit)
    fun reserve(tick: Int, active: Int, limit: Int): Boolean {
        if (!available(tick, active, limit)) return false
        last = tick
        return true
    }
}

/** Bind the event itself before other listeners can emit a nested launch for the same player. */
internal class LaunchProtection(private val player: Any) {
    private var first: Any? = null
    private var checked = false
    var approved = false

    fun bind(subject: Any, event: Any) {
        if (subject === player && first == null) first = event
    }

    fun matches(event: Any): Boolean {
        if (checked || first !== event) return false
        checked = true
        return true
    }
}

/** Reused nearest-segment accumulator. Inputs are components of p-a and b-a, not allocated vectors. */
internal class Projection {
    var visits = 0
    var segment = -1
    var arc = .0
    var distanceSq = .0
    var u = .0

    inline fun search(count: Int, cursor: Int, adjacent: Boolean, visit: (Int) -> Unit): Boolean {
        visits = 0
        segment = -1
        distanceSq = Double.POSITIVE_INFINITY
        val lo = if (adjacent) { if (cursor == 0) 0 else maxOf(0, count - 12) } else maxOf(0, cursor - 12)
        val hi = if (adjacent) { if (cursor == 0) minOf(count, 12) else count } else minOf(count, cursor + 13)
        for (i in lo until hi) {
            visits++
            visit(i)
        }
        return segment >= 0 && !(segment == lo && lo > 0 && u <= .0 || segment == hi - 1 && hi < count && u >= 1.0)
    }

    fun segment(i: Int, x: Double, y: Double, z: Double, dx: Double, dy: Double, dz: Double,
                start: Double, length: Double) {
        val l2 = dx * dx + dy * dy + dz * dz
        if (l2 <= 1e-12 || !l2.isFinite() || !start.isFinite() || !length.isFinite()) return
        val t = ((x * dx + y * dy + z * dz) / l2).coerceIn(.0, 1.0)
        val rx = x - t * dx; val ry = y - t * dy; val rz = z - t * dz
        val d2 = rx * rx + ry * ry + rz * rz
        if (d2 < distanceSq) {
            segment = i
            u = t
            distanceSq = d2
            arc = start + t * length
        }
    }
}
