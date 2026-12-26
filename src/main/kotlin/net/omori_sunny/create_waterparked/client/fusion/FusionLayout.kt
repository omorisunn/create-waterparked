package net.omori_sunny.create_waterparked.client.fusion

/** Bits clockwise from top. Quad quadrants are TL, TR, BL, BR. Values are row-major atlas indices. */
enum class FusionLayout(val cols: Int, val rows: Int) {
    FULL(8, 6), SIMPLE(4, 4), COMPACT(5, 1), PIECED(5, 1), HORIZONTAL(4, 1), VERTICAL(1, 4);

    private val tiles by lazy { IntArray(1024) { compute(normalize(it and 255), it shr 8) } }
    fun tile(mask: Int, quadrant: Int = 0) = tiles[mask or (quadrant shl 8)]

    private fun compute(m: Int, q: Int): Int {
        fun bit(i: Int) = (m shr i) and 1
        val t = bit(0); val r = bit(2); val b = bit(4); val l = bit(6)
        val tr = bit(1); val br = bit(3); val bl = bit(5); val tl = bit(7)
        val c = t + 2*r + 4*b + 8*l
        val d = tr + 2*br + 4*bl + 8*tl
        val xy = when (this) {
            HORIZONTAL -> return axis[l + 2*r]
            VERTICAL -> return axis[t + 2*b]
            PIECED -> return pieces[(if (q and 1 == 0) l else r) + 2*(if (q < 2) t else b) +
                4*when (q) { 0 -> tl; 1 -> tr; 2 -> bl; else -> br }]
            SIMPLE -> simple[c]
            COMPACT -> return when {
                c == 15 -> when (d) { 15 -> 1; 0 -> 4; else -> 0 }
                c == 5 || (c and 5 == 5 && d.countOneBits() == 2) -> 2
                c == 10 || (c and 10 == 10 && d.countOneBits() == 2) -> 3
                else -> 0
            }
            FULL -> when (c) {
                3 -> if (tr == 1) 13 else 41
                6 -> if (br == 1) 11 else 40
                9 -> if (tl == 1) 33 else 51
                12 -> if (bl == 1) 31 else 50
                7 -> intArrayOf(60,42,62,12)[tr + 2*br]
                11 -> intArrayOf(61,43,63,23)[tl + 2*tr]
                13 -> intArrayOf(71,73,53,32)[tl + 2*bl]
                14 -> intArrayOf(70,72,52,21)[bl + 2*br]
                15 -> full[d]
                else -> intArrayOf(0,3,10,0,1,2,0,0,30,0,20)[c]
            }
        }
        return xy / 10 + (xy % 10) * cols
    }

    companion object {
        private val axis = intArrayOf(0,3,1,2)
        private val pieces = intArrayOf(0,3,2,4,0,3,2,1)
        private val simple = intArrayOf(0,31,21,23,20,11,22,2,30,33,1,3,32,13,12,10)
        private val full = intArrayOf(14,45,44,24,54,4,34,75,55,25,5,74,35,64,65,22)
        fun normalize(m: Int): Int {
            val sides = m and 85
            return sides or (m and (sides shl 1) and ((sides shr 1) or (sides shl 7)))
        }
    }
}
