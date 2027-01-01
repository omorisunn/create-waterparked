package net.omori_sunny.create_waterparked.client.flywheel

import net.minecraft.world.phys.Vec3
import kotlin.math.floor

/** The block atlas cannot repeat a sub-image. Split geometry at the same
 * seam that rewinds its texture coordinates. Keep the two ends of a full
 * tile distinct, even when an edge lands exactly on the next tile. */
internal object TubeTiles {
    inline fun axis(start: Float, end: Float, pixels: Int, border: Float,
                    emit: (a: Double, b: Double, uv0: Float, uv1: Float) -> Unit) {
        if (!(end > start) || !start.isFinite() || !end.isFinite() || pixels < 1) return
        val pad = border.toDouble().coerceIn(.0, (pixels - 1)*.5)
        val stride = pixels - 2*pad
        val width = end.toDouble() - start
        var lo = start.toDouble()
        var tile = floor(lo/stride)*stride
        while (lo < end) {
            val hi = minOf(tile + stride, end.toDouble())
            if (hi <= lo) break
            emit((lo-start)/width,(hi-start)/width,((pad + lo-tile)/pixels).toFloat(),((pad + hi-tile)/pixels).toFloat())
            tile += stride
            lo = hi
        }
    }

    fun lerp(a: Vec3, b: Vec3, t: Double): Vec3 = when (t) {
        .0 -> a
        1.0 -> b
        else -> a.lerp(b,t)
    }

    /** Corners run around the quad in increasing U, then increasing V.
     * The caller supplies the physical start/end in pixels on each axis.
     * t is the physical length fraction, not the wrapping V coordinate. */
    inline fun quad(a: Vec3, b: Vec3, c: Vec3, d: Vec3, x0: Float, x1: Float,
                    y0: Float, y1: Float, width: Int, height: Int, border: Float, reverse: Boolean,
                    emit: (p: Vec3, u: Float, v: Float, t: Float) -> Unit) {
        axis(x0,x1,width,border) { s,e,u0,u1 ->
            val first = lerp(a,b,s)
            val last = lerp(a,b,e)
            val nextFirst = lerp(d,c,s)
            val nextLast = lerp(d,c,e)
            axis(y0,y1,height,border) { lo,hi,v0,v1 ->
                emit(lerp(first,nextFirst,lo),u0,v0,lo.toFloat())
                if (reverse) emit(lerp(first,nextFirst,hi),u0,v1,hi.toFloat())
                else emit(lerp(last,nextLast,lo),u1,v0,lo.toFloat())
                emit(lerp(last,nextLast,hi),u1,v1,hi.toFloat())
                if (reverse) emit(lerp(last,nextLast,lo),u1,v0,lo.toFloat())
                else emit(lerp(first,nextFirst,hi),u0,v1,hi.toFloat())
            }
        }
    }
}
