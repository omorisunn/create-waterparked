package net.omori_sunny.create_waterparked.content.pool

/** Motion about a fixed hinge. Pressure is continuous, but the upward
 * stroke always requires a confirmed change of state on the server. */
internal class BoardHinge {
    private var fired = false
    private var loading = false
    private var released = Double.NEGATIVE_INFINITY
    private var changed = Double.NEGATIVE_INFINITY
    private var initial = 0.0
    private var last = 0.0

    /** Both kinds of board use the same short stroke and damped return.
     * Time is in game ticks, including partial ticks, never wall time. */
    fun angle(time: Double, load: Double?, firing: Boolean, press: Double, lift: Double): Double {
        val start = firing && !fired
        if (start) {
            released = time
            initial = last
            loading = false
        }
        fired = firing
        val t = time-released
        // Let the rebound outlive a short burst. A new swimmer can still
        // take control straight away, even before it has come to rest.
        if (t in 0.0..10.0 && (firing || load == null)) {
            last = when {
                t < 2.25 -> blend(initial,lift,t/2.25)
                t < 5 -> blend(lift,-lift*.16,(t-2.25)/2.75)
                t < 7.5 -> blend(-lift*.16,lift*.05,(t-5)/2.5)
                else -> blend(lift*.05,.0,(t-7.5)/2.5)
            }
        } else {
            released = Double.NEGATIVE_INFINITY
            val now = load != null && !firing
            if (now != loading) {
                initial = last
                changed = time
                loading = now
            }
            val target = if (now) -press*(.14+.86*ease(requireNotNull(load))) else .0
            last = blend(initial,target,(time-changed)/3.0)
        }
        return last
    }

    private fun ease(fraction: Double): Double {
        val t = fraction.coerceIn(.0,1.0)
        return t*t*(3-2*t)
    }

    private fun blend(a: Double,b: Double,t: Double) = a+(b-a)*ease(t)
}
