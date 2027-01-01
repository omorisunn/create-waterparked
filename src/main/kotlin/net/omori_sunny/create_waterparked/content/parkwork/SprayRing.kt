package net.omori_sunny.create_waterparked.content.parkwork

/**
 * The inlet feeds a clockwise bank of eight taps. Each tap lands in its
 * own tray two levels below. Saving the world never resets the opening.
 */
internal object SprayRing {
    const val PORTS = 8
    const val TICKS = 12
    const val PER_TICK = 4
    const val PER_MICRO_STEP = 3

    val microJets = jets(1)

    fun open(power: Int) = (power.coerceIn(0,15)+1)/2
    fun first(ticks: Long) = ticks.floorDiv(TICKS.toLong()).mod(PORTS)
    fun port(first: Int, offset: Int) = (first+offset) and 7

    fun amount(open: Int, span: Int, available: Int) = minOf(available,open*PER_TICK*span)

    /** Find the leading wet tap, even when the open bank crosses north.
     * A full circle has no leading edge. The spindle can free-run locally. */
    fun lead(ends: IntArray): Int {
        if (ends.size != PORTS) return -1
        for (i in ends.indices) if (ends[i] != 0 && ends[port(i,-1)] == 0) return i
        return if (ends[0] != 0) PORTS else -1
    }

    fun jets(span: Int): List<Jet> {
        val lip = 5.5*span
        // At t=3 the stream is 16 pixels below the mounting block. Keep
        // the diagonal outlets on the corners of the same square of trays.
        val speed = (16.0*span-lip)/3
        return List(PORTS) { slot ->
            val x = when (slot) { 1,2,3 -> 1; 5,6,7 -> -1; else -> 0 }
            val z = when (slot) { 7,0,1 -> -1; 3,4,5 -> 1; else -> 0 }
            Jet(lip*x,5.0,lip*z,speed*x,-4.0,speed*z,1.7+.45*span)
        }
    }
}
