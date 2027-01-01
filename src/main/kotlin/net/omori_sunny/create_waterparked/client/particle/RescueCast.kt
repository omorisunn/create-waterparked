package net.omori_sunny.create_waterparked.client.particle

import net.omori_sunny.create_waterparked.content.park.RescueAid
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Relative to the spool. The line meets the near side of the ring, even on a steep throw. */
internal class RescueCast(val dx: Double, val dy: Double, val dz: Double) {
    private val horizontal = sqrt(dx * dx + dz * dz)
    private val towardsX = if (horizontal < 1e-6) -1.0 else -dx / horizontal
    private val towardsZ = if (horizontal < 1e-6) .0 else -dz / horizontal

    inline fun sample(time: Double, budget: Int,
        span: (Double, Double, Double, Double, Double, Double, Double, Int, Int) -> Unit,
        drop: (Double, Double, Double, Double, Int) -> Unit
    ) {
        if (budget <= 0 || time !in .0..DURATION.toDouble() || time == .0 || time == DURATION.toDouble()) return
        val progress = minOf(1.0, time / IMPACT, (DURATION - time) / RETRACT)
        val alpha = (250 * minOf(1.0, 4 * progress)).toInt()
        val ring = if (budget >= 11) OCTAGON else if (budget >= 7) HEXAGON else null
        val sides = (ring?.size ?: 0) / 2
        val cord = minOf(6, budget - sides)
        val radius = if (ring == null) .0 else .29 + .2 * progress
        val tilt = (1 - progress) * .55
        val rim = radius * cos(tilt)
        val rise = radius * sin(tilt)
        val x = dx * progress
        val y = dy * progress + (if (time < IMPACT) 1.5 else .55) * progress * (1 - progress)
        val z = dz * progress
        val endX = x + towardsX * rim
        val endY = y + rise
        val endZ = z + towardsZ * rim
        val slack = .16 * minOf(6.0, horizontal) * progress
        var ax = .0
        var ay = .0
        var az = .0
        for (i in 1..cord) {
            val u = i.toDouble() / cord
            val bx = endX * u
            val by = endY * u - slack * u * (1 - u)
            val bz = endZ * u
            span(ax, ay, az, bx, by, bz, .026, if (i == cord) RED else TWINE, alpha)
            ax = bx
            ay = by
            az = bz
        }
        if (ring == null) return
        for (i in 1..sides) {
            val offset = (i % sides) * 2
            val u = ring[offset]
            val v = ring[offset + 1]
            val bx = x + towardsX * rim * u - towardsZ * radius * v
            val by = y + rise * u
            val bz = z + towardsZ * rim * u + towardsX * radius * v
            span(ax, ay, az, bx, by, bz, .08, if (i % 2 == 0) RED else IVORY, alpha)
            ax = bx
            ay = by
            az = bz
        }
        val splash = time - IMPACT
        if (splash < 0 || splash >= 5) return
        for (i in 0 until minOf(4, budget - sides - cord)) {
            val spread = .29 + .085 * splash
            val height = .05 + splash * (.14 - .03 * splash)
            drop(dx + OCTAGON[i * 4] * spread, dy + height, dz + OCTAGON[i * 4 + 1] * spread,
                .048, (235 - 45 * splash).toInt())
        }
    }

    companion object {
        const val DURATION = 18
        const val IMPACT = 4.0
        const val RETRACT = 7.0
        const val MAX_QUADS = 18
        private const val RED = 0xf84c36
        private const val IVORY = 0xfff1ce
        private const val TWINE = 0xe6cb95
        private fun circle(sides: Int) = DoubleArray(sides * 2) {
            val angle = 2 * PI * (it / 2) / sides
            if (it % 2 == 0) cos(angle) else sin(angle)
        }
        private val HEXAGON = circle(6)
        private val OCTAGON = circle(8)

        fun valid(dx: Double, dy: Double, dz: Double) =
            dx * dx + dy * dy + dz * dz in .0001..(RescueAid.REEL_REACH * RescueAid.REEL_REACH + .001)
    }
}
