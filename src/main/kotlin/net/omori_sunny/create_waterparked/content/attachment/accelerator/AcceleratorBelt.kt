package net.omori_sunny.create_waterparked.content.attachment.accelerator

import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelProvider.Quad
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** A positive pulse points along cos(angle) * tangent + sin(angle) * lateral.
 * The arrow in the image points towards +U. Reverse both texture axes on a
 * negative pulse, then move the image towards +U in either orientation. */
internal class AcceleratorBelt(angle: Double, rate: Float) {
    companion object {
        // A one-block motif strobes at high shaft speeds. Limit only its visual cadence.
        fun displayRate(rate: Float) = if (rate.isFinite()) rate.coerceIn(-2.5f, 2.5f) else 0f
    }

    val running = angle.isFinite() && rate.isFinite() && rate != 0f
    val scroll = if (running) -abs(displayRate(rate)) else 0f
    private val direction = if (rate < 0f) -1.0 else 1.0
    private val forward = if (running) direction * cos(angle) else 1.0
    private val lateral = if (running) direction * sin(angle) else 0.0

    fun showBrakeStripes(marked: Boolean) = marked && running && forward < -1e-6

    /** Lay out the actual polygon in blocks. Floor and ceiling meet at the
     * sides, so a lateral arrow points towards the same side on both halves.
     * The grid starts at 90 degrees. Open sectors remove faces, never UVs. */
    class Row(val along: Double, sides: Int, radius: (Double) -> Double) {
        private val n = if (sides < 3) 4 else sides
        private val across = DoubleArray(n + 1)

        init {
            var x = 0.0
            var y = radius(PI / 2)
            for (i in 1..n) {
                val angle = PI / 2 + 2 * PI * i / n
                val r = radius(angle)
                val nextX = r * cos(angle)
                val nextY = r * sin(angle)
                across[i] = across[i - 1] + hypot(nextX - x, nextY - y)
                x = nextX
                y = nextY
            }
            // Fold at vertices, never in the middle of a facet. On irregular
            // profiles the two perimeters can differ. Share the same extent
            // so both UVs agree along the joins, even for a diagonal pulse.
            val left = (n + 2) / 4
            val right = n - left
            val start = across[left]
            val total = across[n]
            val lower = across[right] - start
            val upper = total - lower
            val width = total / 2
            for (i in 0 until n) {
                val arc = across[i] - start
                across[i] = width * when {
                    i < left -> -arc / upper
                    i <= right -> arc / lower
                    else -> (total - arc) / upper
                }
            }
            across[n] = across[0]
            val floor = at(270.0)
            for (i in across.indices) across[i] -= floor
        }

        fun at(degrees: Double): Double {
            val index = ((degrees - 90) * n / 360).coerceIn(0.0, n.toDouble())
            if (index == n.toDouble()) return across[n]
            val i = index.toInt()
            return across[i] + (across[i + 1] - across[i]) * (index - i)
        }
    }

    fun map(face: Quad, a: Row, b: Row, start: Double, end: Double): Quad {
        val al = a.at(start)
        val ar = a.at(end)
        val bl = b.at(start)
        val br = b.at(end)
        fun u(s: Double, x: Double) = (.5 + s * forward + x * lateral).toFloat()
        fun v(s: Double, x: Double) = (.5 - s * lateral + x * forward).toFloat()
        val length = sqrt(face.nx * face.nx + face.ny * face.ny + face.nz * face.nz).coerceAtLeast(1e-12)
        return face.copy(
            u0 = u(a.along, al), v0 = v(a.along, al),
            u1 = u(b.along, bl), v1 = v(b.along, bl),
            u2 = u(b.along, br), v2 = v(b.along, br),
            u3 = u(a.along, ar), v3 = v(a.along, ar),
            nx = face.nx / length, ny = face.ny / length, nz = face.nz / length
        )
    }
}
