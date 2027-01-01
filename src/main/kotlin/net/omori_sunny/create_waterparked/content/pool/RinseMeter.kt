package net.omori_sunny.create_waterparked.content.pool

/** A rinse is prepaid. The deadline is absolute so unloading a chunk never extends a cycle. */
internal class RinseMeter {
    var water = 0
        private set
    var stopTick = 0L
        private set

    var caughtThrough = 0
        private set

    val signal get() = if (water == 0) 0 else 1 + 14 * water / CAPACITY
    val rinses get() = water / DOSE

    fun restore(savedWater: Int, savedStop: Long, savedCatch: Int = 0) {
        water = savedWater.coerceIn(0, CAPACITY)
        stopTick = savedStop.coerceAtLeast(0L)
        caughtThrough = if (stopTick > 0L) savedCatch.coerceIn(0, DURATION / INTERVAL) else 0
    }

    fun fill(amount: Int, execute: Boolean): Int {
        val accepted = amount.coerceIn(0, CAPACITY - water)
        if (execute) water += accepted
        return accepted
    }

    fun drain(amount: Int, execute: Boolean): Int {
        val removed = amount.coerceIn(0, water)
        if (execute) water -= removed
        return removed
    }

    fun remaining(now: Long): Int {
        if (stopTick <= now || now < 0L) return 0
        val left = stopTick - now
        return if (left <= DURATION) left.toInt() else 0
    }

    fun start(now: Long): Boolean {
        if (water < DOSE || remaining(now) > 0 || now !in 0..Long.MAX_VALUE - DURATION) return false
        water -= DOSE
        stopTick = now + DURATION
        caughtThrough = 0
        return true
    }

    /** At most one blaster shot from each of the eight prepaid sprays, including across reloads. */
    fun claimSpray(now: Long): Boolean {
        val left = remaining(now)
        if (left == 0 || left % INTERVAL != 0) return false
        val spray = 1 + (DURATION - left) / INTERVAL
        if (spray <= caughtThrough) return false
        caughtThrough = spray
        return true
    }

    fun stop() {
        stopTick = 0
        caughtThrough = 0
    }

    companion object {
        const val BUCKET = 1_000
        const val CAPACITY = 2 * BUCKET
        const val DOSE = 250
        const val DURATION = 40
        const val INTERVAL = 5
    }
}
