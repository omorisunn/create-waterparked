package net.omori_sunny.create_waterparked.client.water.render

object WetCoverage {
    /** The field and GPU instance lists have separate lifetimes. */
    fun canReuse(previous: Any?, next: Any?, wet: Boolean, instanced: Boolean) =
        previous === next && wet == instanced

    /** Keep +flight × +column facing the free surface, including launches from s0. */
    inline fun <T : Any> launchRow(row: Array<T>, atEnd: Boolean, transform: (T)->T?): Array<T>? {
        val out = row.copyOf()
        for (j in row.indices) out[j] = transform(row[if (atEnd) j else row.lastIndex-j]) ?: return null
        return out
    }

    /** Corners 0..3 wind along +s then +angle. Corners 4..7 are their wall-side partners. */
    inline fun faces(left: Boolean,right: Boolean,start: Boolean,end: Boolean, face: (Int,Int,Int,Int)->Unit) {
        face(0,1,2,3)
        face(7,6,5,4)
        if (left) face(4,5,1,0)
        if (right) face(3,2,6,7)
        if (start) face(4,0,3,7)
        if (end) face(1,5,6,2)
    }

    inline fun <R> clip(prefix: DoubleArray, runs: List<R>, start: (R) -> Double, end: (R) -> Double,
                        emit: (Int, R, Double, Double) -> Unit) =
        clipIndexed(prefix,runs,start,end) { frame,_,run,lo,hi -> emit(frame,run,lo,hi) }

    inline fun <R> clipIndexed(prefix: DoubleArray, runs: List<R>, start: (R) -> Double, end: (R) -> Double,
                               emit: (Int, Int, R, Double, Double) -> Unit) {
        var frame = 0
        var j = 0
        while (frame < prefix.lastIndex && j < runs.size) {
            val run = runs[j]
            val a = prefix[frame + 1]; val b = end(run)
            val lo = maxOf(prefix[frame], start(run)); val hi = minOf(a, b)
            if (hi > lo) emit(frame, j, run, lo, hi)
            if (a <= b) frame++
            if (b <= a) j++
        }
    }

    /** Ray between two wall vertices with angular gaps a and b. The two radii need not match. */
    fun wallRay(r0: Double, r1: Double, a: Double, b: Double): Double {
        if (a <= 0.0) return r0.coerceAtLeast(0.0)
        if (b <= 0.0) return r1.coerceAtLeast(0.0)
        if (r0 <= 0 || r1 <= 0) return 0.0
        val divisor = r1*kotlin.math.sin(b) + r0*kotlin.math.sin(a)
        if (divisor < 1e-12) return minOf(r0,r1)
        return r0*r1*kotlin.math.sin(a+b)/divisor
    }

    /** Inscribed polygon, not the circumcircle. Never let even the bottom touch the wall. */
    fun bottom(inner: Double, target: Double, clearance: Double, cuts: Int) =
        minOf(target, inner * kotlin.math.cos(Math.PI / cuts.coerceAtLeast(3)) - maxOf(1.0 / 512, clearance)).coerceAtLeast(0.0)
}
