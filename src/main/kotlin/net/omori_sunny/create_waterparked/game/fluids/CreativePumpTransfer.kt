package net.omori_sunny.create_waterparked.game.fluids

/** The receiver may synchronously replace either endpoint during SIMULATE. */
object CreativePumpTransfer {
    const val RATE = 1000
    const val DISPLAY_CAPACITY = 1_000_000
    /** Create extracts floor(inbound / 2); a micro port can supply 50 mB every two ticks. */
    fun pressure(fullSize: Boolean) = if (fullSize) RATE*2f else 50f
    fun branch(pressure: Float, count: Int) = if (count > 0 && pressure.isFinite() && pressure > 0) pressure/count else 0f

    inline fun push(limit: Int, valid: () -> Boolean, fill: (amount: Int, execute: Boolean) -> Int): Int {
        if (limit <= 0 || !valid()) return 0
        val accepted = fill(limit,false).coerceIn(0,limit)
        return if (accepted == 0 || !valid()) 0 else fill(accepted,true).coerceIn(0,accepted)
    }
}
