package net.omori_sunny.create_waterparked.client.water.render

import kotlin.math.floor
import net.omori_sunny.create_waterparked.client.water.render.LiquidAdvection.mix
import net.omori_sunny.create_waterparked.client.water.render.LiquidAdvection.smooth

/** Periodic 2D gradient noise. Keep in sync with flywheel/water_flecks.glsl.
 * No lookup texture or per-vertex allocations. Both octaves wrap at the 80 s clock seam. */
internal object WaterFlecks {
    private fun dot(x: Int, y: Int, dx: Double, dy: Double): Double {
        var h = x*0x1f1f1f1f xor (y*0x45d9f3b)
        h = (h xor (h ushr 16))*0x7feb352d
        h = h xor (h ushr 15)
        val a = if (h and 1 == 0) dx else -dx
        val b = if (h and 2 == 0) dy else -dy
        return if (h and 4 != 0) (a+b)*.7071067811865476 else if (h and 8 == 0) a else b
    }

    private fun fade(t: Double) = t*t*t*(t*(6*t-15)+10)
    internal fun perlin(x: Double, y: Double): Double {
        val xx = floor(x); val yy = floor(y)
        val u = x-xx; val v = y-yy
        val i = xx.toInt(); val j = yy.toInt().mod(640); val k = if (j==639) 0 else j+1
        val w = fade(u)
        return mix(mix(dot(i,j,u,v),dot(i+1,j,u-1,v),w),
                   mix(dot(i,k,u,v-1),dot(i+1,k,u-1,v-1),w),fade(v))
    }

    /** A cell occupies 1/8 second of travel, so its length in blocks grows with local speed.
     * Multiplying elapsed time by local speed instead would shear at changes of slope. */
    fun mask(across: Double, travelMinusClock: Double): Double {
        val x = across*7+.37; val y = travelMinusClock*8+.19
        val n = perlin(x,y) + .39*perlin(2*x+17.3,2*y+3.7)
        return .40*smooth(.205,.345,n) + .60*smooth(.34,.47,n)
    }

    /** Coarser vertex lattice on spillways. The world column survives joins and atlas wraps;
     * the lip is time zero for both the horizontal run and the falling sheet. */
    class Curtain(private val column: Int, ticks: Double) {
        private val clock = ticks.mod(3200.0)*.05
        fun sample(u: Double, seconds: Double) = mask((column+u)*.25,(seconds-clock)*.5)
        fun tint(rgb: Int, u: Double, seconds: Double): Int {
            val w = .35*sample(u,seconds)
            if (w==.0) return rgb
            fun channel(shift: Int): Int {
                val c = rgb ushr shift and 255
                return (c+((255-c)*w).toInt()) shl shift
            }
            return (rgb and -0x1000000) or channel(16) or channel(8) or channel(0)
        }
    }
}
