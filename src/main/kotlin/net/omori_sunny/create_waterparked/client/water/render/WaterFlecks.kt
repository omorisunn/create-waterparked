package net.omori_sunny.create_waterparked.client.water.render

import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt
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

    // Jet.height(t) is in pixels; t = 16 * seconds. All curtain jets leave horizontally.
    fun fallSpeed(launch: Double,seconds: Double): Double {
        val down=32*maxOf(.0,seconds)
        return sqrt(launch*launch+down*down)
    }

    // Micro fall tracer: s = u + u² microcells, one UV cycle takes .6 seconds.
    fun microTime(distance: Double) = .3*(sqrt(1+4*distance)-1)
    fun microSpeed(seconds: Double) = (1+2*maxOf(.0,seconds)/.6)/.6
    fun spillwayAlpha(strength: Int) = if (strength>0) 170+strength.coerceAtMost(255)*46/255 else 182

    /** Slide rush at full descent, without motion or distance gates: even a still lip has flecks. */
    fun gain(speed: Double): Double {
        val rush=.42*smooth(4.0,12.0,speed)+.58*smooth(12.0,30.0,speed)
        return .48+.16*rush
    }

    /** Use a wider cross-flow cell on the vertex lattice, but the slide's exact 1/8 s travel
     * coordinate. Local acceleration stretches patches without shearing the clock at joins. */
    class Curtain(private val column: Int, ticks: Double) {
        private val clock = ticks.mod(1600.0)*.05
        fun sample(u: Double, seconds: Double) = mask((column+u)*.375,seconds-clock)
        fun tint(argb: Int, u: Double, seconds: Double, speed: Double): Int {
            val flecks=sample(u,seconds)
            if (flecks==.0) return argb
            val foam=flecks*gain(speed)
            fun channel(shift: Int, froth: Int): Int {
                val c=argb ushr shift and 255
                return (c+((froth-c)*foam).roundToInt()) shl shift
            }
            val alpha=minOf(255,(argb ushr 24)+(.17*255*foam).roundToInt())
            return (alpha shl 24) or channel(16,242) or channel(8,252) or channel(0,255)
        }
    }
}
