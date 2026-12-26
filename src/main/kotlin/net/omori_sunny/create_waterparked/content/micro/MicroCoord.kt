package net.omori_sunny.create_waterparked.content.micro

import kotlin.math.abs
import kotlin.math.floor

enum class MicroFace(val dx: Int, val dy: Int, val dz: Int) {
    N(0,0,-1), E(1,0,0), S(0,0,1), W(-1,0,0), U(0,1,0), D(0,-1,0);

    val back get() = entries[if (ordinal < 4) ordinal xor 2 else ordinal xor 1]
    val bit get() = 1 shl ordinal
    val centerIndex get() = 13 + dx + 3 * dz + 9 * dy
}

/** The packed part is a vanilla block position, never a tripled world position. */
data class MicroCoord(val host: Long, val index: Int) : Comparable<MicroCoord> {
    init { require(index in 0..26) }
    val bx get() = (host shr 38).toInt()
    val by get() = (host shl 52 shr 52).toInt()
    val bz get() = (host shl 26 shr 38).toInt()
    val x get() = bx * 3 + index % 3
    val y get() = by * 3 + index / 9
    val z get() = bz * 3 + index / 3 % 3
    fun aligned(face: MicroFace) = index == face.centerIndex
    fun next(d: MicroFace) = of(x + d.dx, y + d.dy, z + d.dz)
    fun center() = MicroPoint(x + .5, y + .5, z + .5)
    override fun compareTo(other: MicroCoord): Int =
        if (host == other.host) index.compareTo(other.index) else host.compareTo(other.host)

    companion object {
        fun at(bx: Int, by: Int, bz: Int, index: Int) = MicroCoord(
            (bx.toLong() shl 38) or ((bz.toLong() and 0x3ffffff) shl 12) or (by.toLong() and 4095), index
        )
        fun of(x: Int, y: Int, z: Int) = at(x.floorDiv(3), y.floorDiv(3), z.floorDiv(3),
            x.mod(3) + 3 * z.mod(3) + 9 * y.mod(3))
    }
}

data class MicroPoint(val x: Double, val y: Double, val z: Double) {
    fun move(f: MicroFace, n: Double) = MicroPoint(x + f.dx*n, y + f.dy*n, z + f.dz*n)
    fun cell() = MicroCoord.of(floor(x).toInt(), floor(y).toInt(), floor(z).toInt())
    operator fun get(axis: Int) = when (axis) { 0 -> x; 1 -> y; else -> z }
    fun lerp(b: MicroPoint, t: Double) = MicroPoint(x+(b.x-x)*t, y+(b.y-y)*t, z+(b.z-z)*t)
}

object MicroRay {
    data class Hit(val index: Int, val face: MicroFace, val t: Double, val axis: Int)
    private val positive = listOf(MicroFace.E, MicroFace.U, MicroFace.S)
    private const val EPS = 1e-9

    /** Slab test in block-local coordinates. Inside rays use the first positive exit. */
    fun pick(mask: Int, start: MicroPoint, end: MicroPoint): Hit? {
        var best: Hit? = null
        cells@ for (i in 0..26) {
            if (mask and (1 shl i) == 0) continue
            var near = Double.NEGATIVE_INFINITY
            var far = Double.POSITIVE_INFINITY
            var enter = 0
            var exit = 0
            for (axis in 0..2) {
                val lo = when (axis) { 0 -> i % 3; 1 -> i / 9; else -> i / 3 % 3 } / 3.0
                val hi = lo + 1.0/3
                val v = end[axis] - start[axis]
                if (abs(v) < EPS) {
                    if (start[axis] < lo - EPS || start[axis] > hi + EPS) continue@cells
                    continue
                }
                val a = (lo-start[axis])/v
                val b = (hi-start[axis])/v
                if (minOf(a,b) > near + EPS) { near = minOf(a,b); enter = axis }
                if (maxOf(a,b) < far - EPS) { far = maxOf(a,b); exit = axis }
            }
            if (near > far + EPS || far < EPS) continue
            val inside = near < -EPS
            val t = if (inside) far else near
            val axis = if (inside) exit else enter
            if (t > 1 + EPS || (best != null && (t > best.t + EPS || abs(t-best.t) < EPS && axis >= best.axis))) continue
            val pos = positive[axis]
            best = Hit(i, if ((end[axis] > start[axis]) == inside) pos else pos.back, t, axis)
        }
        return best
    }
}
