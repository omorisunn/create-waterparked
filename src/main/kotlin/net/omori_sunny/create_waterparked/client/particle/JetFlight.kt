package net.omori_sunny.create_waterparked.client.particle

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Visual motion in blocks from the nozzle and time in ticks. The liquid leaves as a short
 * tapered stream, breaks into drops, and rebounds only when the server reports contact. */
internal class JetFlight(
    val dx: Double, val dy: Double, val dz: Double, val contact: Boolean,
    val underwater: Boolean, phase: Double
) {
    val distance = sqrt(dx * dx + dy * dy + dz * dz)
    val travel = .65 + distance * .10
    val tail = 1.65
    val bend = .0024 * distance * distance
    val speedX = dx / distance
    val speedY = dy / distance
    val speedZ = dz / distance
    val duration = if (contact) 8 else 5
    private val radial = DoubleArray(DROPS * 3)

    init {
        // A basis perpendicular to the jet, including near-vertical shots.
        val side = sqrt(speedZ * speedZ + speedX * speedX)
        val ux = if (side < 1e-6) 1.0 else speedZ / side
        val uz = if (side < 1e-6) .0 else -speedX / side
        val vx = speedY * uz
        val vy = speedZ * ux - speedX * uz
        val vz = -speedY * ux
        for (n in 0 until DROPS) {
            // A golden-angle spread stays balanced even with only a few particles enabled.
            val angle = phase + n * PI * (3.0 - sqrt(5.0))
            val x = cos(angle)
            val y = sin(angle)
            radial[n * 3] = ux * x + vx * y
            radial[n * 3 + 1] = vy * y
            radial[n * 3 + 2] = uz * x + vz * y
        }
    }

    fun offset(i: Int) = radial[i]
    fun arc(u: Double) = dy * u + bend * u * (1 - u)

    /** No vectors, geometry lists or callbacks are allocated by a frame. */
    inline fun sample(time: Double, budget: Int,
                      strip: (Double, Double, Double, Int) -> Unit,
                      drop: (Double, Double, Double, Double, Int) -> Unit) {
        if (time !in .0..duration.toDouble() || budget <= 0) return
        val head = ((time + .12) / travel).coerceIn(.0, 1.0)
        val start = ((time - tail) / travel).coerceIn(.0, 1.0)
        var available = min(budget, MAX_QUADS)
        if (start < head) {
            val pieces = min(available, 1 + (distance * (head - start) * .6).toInt())
            val span = (head - start) / pieces
            // Draw the furthest part first for a view down the barrel.
            for (i in pieces - 1 downTo 0) {
                val u = start + i * span
                val fade = if (head < 1.0) 1.0 else min(1.0, (1 - start) * 2)
                strip(u, u + span, (.018 + .013 * (1.0 - u)) * fade, (215 * fade).toInt())
            }
            available -= pieces
            if (available > 0 && head < 1) {
                drop(dx * head, arc(head), dz * head, .047, 232)
                available--
            }
        }
        // Detached beads leave the nozzle later and fall behind the core. They do not turn
        // into impact drops halfway through their flight.
        for (n in 0 until min(4, available / 2)) {
            val elapsed = time - (.25 + .38 * n)
            val u = elapsed / (travel * 1.45)
            if (u !in .0..1.0) continue
            val spread = .015 + .10 * u
            val y = if (underwater) .085 * u else -.023 * elapsed * elapsed
            drop(dx * u + offset(n * 3) * spread, arc(u) + offset(n * 3 + 1) * spread + y,
                dz * u + offset(n * 3 + 2) * spread, .023 + .004 * n, (186 * (1 - u * u)).toInt())
            available--
        }
        if (!contact || time < travel) return
        for (n in 0 until min(DROPS, available)) {
            val t = time - travel - n * .075
            if (t < 0) break
            val jitter = (n * 7 % 11) / 11.0
            val fade = 1 - t / (4.1 + 1.2 * jitter)
            if (fade <= .0) continue
            val extent = (.058 + .046 * jitter) * t / (1 + .16 * t)
            val rebound = .03 + t * (.036 + .024 * jitter)
            val y = if (underwater) t * .07 else t * (.067 - .017 * t)
            val radius = (.025 + .021 * jitter) * (.55 + .45 * fade)
            val i = n * 3
            drop(dx - speedX * rebound + offset(i) * extent,
                dy - speedY * rebound + offset(i + 1) * extent + y,
                dz - speedZ * rebound + offset(i + 2) * extent, radius, (236 * fade).toInt())
        }
    }

    companion object {
        const val DROPS = 10
        const val MAX_QUADS = 18
        fun valid(x: Double, y: Double, z: Double) = x * x + y * y + z * z in .0001..101.0
    }
}
