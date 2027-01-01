package net.omori_sunny.create_waterparked.game

/** Clip one angular sector against the same 90-degree-anchored ring grid in
 * every renderer. Geometry wraps at zero. Texture distances use the original
 * grid angles, so the last strip reaches the end of the atlas tile. */
internal object TubePolygon {
    const val DEFAULT_SIDES = 8
    const val LENGTH_SUBDIVISIONS = 4
    val allowedSides = 2..32 // 16 times the client's 0.05..2.0 polygon scale, minimum two

    inline fun visit(start: Float, width: Float, segments: Int,
                     emit: (lo: Float, hi: Float, f0: Float, f1: Float, rawLo: Float, rawHi: Float) -> Unit) {
        if (width <= .001f || segments < 1) return
        val step = 360f / segments
        val end = start + width
        for (half in 0..(if (end > 360f) 1 else 0)) {
            val offset = if (half == 0) 0f else 360f
            val min = if (half == 0) start else 0f
            val max = if (half == 0) minOf(end,360f) else end-360f
            for (j in 0 until segments) {
                val a = 90f + j*step
                val b = 90f + (j+1)*step
                for (turn in (if (a >= 360f) 1 else 0)..(if (b > 360f) 1 else 0)) {
                    val raw = if (turn == 0) a else maxOf(a,360f)
                    val base = if (turn == 0) a else raw-360f
                    val limit = if (turn == 0) minOf(b,360f) else b-360f
                    val lo = maxOf(base,min)
                    val hi = minOf(limit,max)
                    if (hi <= lo) continue
                    emit(lo,hi,(lo+offset-start)/width,(hi+offset-start)/width,
                        raw+(lo-base),raw+(hi-base))
                }
            }
        }
    }
}
