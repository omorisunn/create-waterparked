package net.omori_sunny.create_waterparked.client

/** One short flash per failure, even if both local prediction and the
 * server report it. A held button cannot extend an existing flash. */
internal class ActionPulse {
    private var start: Long? = null

    fun trigger(now: Long): Boolean {
        val last = start
        if (last != null && now - last in 0L until 600L) return false
        start = now
        return true
    }

    fun alpha(now: Long): Int {
        val age = now - (start ?: return 0)
        if (age !in 0L until 360L) return 0
        return minOf(255, (360 - age.toInt()) * 255 / 240)
    }

    fun clear() {
        start = null
    }
}
