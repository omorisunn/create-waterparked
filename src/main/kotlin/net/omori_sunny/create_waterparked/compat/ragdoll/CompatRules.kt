package net.omori_sunny.create_waterparked.compat.ragdoll

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.pow

internal object CompatRules {
    const val RADIUS = .35
    const val MARGIN = RADIUS + .03
    const val DT = .05
    const val STEP_LIMIT = 3.0
    // Keep half the per-tick travel budget for incoming velocity and reactions
    // from the other five jointed bodies. This only caps motor work at contact.
    const val MOTOR_LIMIT = STEP_LIMIT * .5 / DT

    // Beta explicitly opts into slide launches. Keep the default exit-only
    // behaviour restricted to installations that also have Reactions.
    fun enabled(beta: Boolean, exit: Boolean, playerMod: Boolean, reactions: Boolean) =
        playerMod && (beta || exit && reactions)

    inline fun assemblyClear(top: Int, clear: (Int) -> Boolean): Boolean {
        for (i in 1..6) if (!clear(top - i)) return false
        return true
    }

    // Never re-enter in the same tick, or retry a stale session after its inlet window.
    fun retryWindow(age: Long) = age in 1L..20L

    fun measuredSpan(arc: Double, distance: Double) = arc <= distance * 1.6 + .35

    /** Water can carry a stalled part, or oppose upstream travel, without
     * braking a faster downhill rider. Keep the same response over N substeps. */
    fun wetDelta(flow: Double, axial: Double, immersion: Double, response: Double,
                 dt: Double = DT, maxAcceleration: Double = 20.0): Double {
        if (!flow.isFinite() || !axial.isFinite() || !immersion.isFinite() || !response.isFinite() ||
            !maxAcceleration.isFinite() || dt !in .0..DT || maxAcceleration <= .0 || response <= .0 ||
            immersion <= .0 || flow == .0 || (if (flow > .0) axial >= flow else axial <= flow)) return .0
        val rate = (response * DT * immersion).coerceIn(.0,.2)
        val gain = if (dt == DT) rate else 1.0 - (1.0-rate).pow(dt/DT)
        val limit = minOf(20.0,maxAcceleration) * dt
        return ((flow-axial)*gain).coerceIn(-limit,limit)
    }

    // A water film carries most of the normal load. Preserve material order
    // and cap the residual drag so even slow currents can restart a rider.
    fun wetFriction(dry: Double) = minOf(.003,dry * .01)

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

    inline fun search(count: Int, cursor: Int, adjacent: Boolean, follow: Boolean = false, visit: (Int) -> Unit): Boolean {
        visits = 0
        segment = -1
        distanceSq = Double.POSITIVE_INFINITY
        val lo = if (adjacent) { if (cursor == 0) 0 else maxOf(0, count - 12) } else maxOf(0, cursor - 12)
        val hi = if (adjacent) { if (cursor == 0) minOf(count, 12) else count } else minOf(count, cursor + 13)
        for (i in lo until hi) {
            visits++
            visit(i)
        }
        if (segment < 0) return false
        val step = when {
            segment == lo && lo > 0 -> -1
            segment == hi-1 && hi < count -> 1
            else -> return true
        }
        if (!follow) return if (step < 0) u > .0 else u < 1.0
        // On the inside of a tight bend several consecutive segments can
        // each have an interior minimum. Keep following strictly decreasing
        // distances. Stop at the first non-improving segment, even if a later
        // loop of the same tube comes closer in world space.
        while (true) {
            val next = segment + step
            if (next !in 0 until count) return true
            visits++
            visit(next)
            if (segment != next) return true
        }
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
