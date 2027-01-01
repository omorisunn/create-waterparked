package net.omori_sunny.create_waterparked.game.physics

/**
 * Ease the rider down to a crawl on the last uninterrupted stretch before a
 * closed gate. Use the same forecast as the client, in seconds on the solved
 * path. The detector still sees actual travel and the next step must always
 * satisfy the live door/station limit, even if a panel just changed state.
 */
internal class DoorApproach {
    private var releaseTick = RELEASE_TICKS
    private var releaseFrom = 1.0

    fun reset() {
        releaseTick = RELEASE_TICKS
    }

    fun advance(path: SlideTrajectory, from: SlideTrajectory.AtTime, stop: Double?,
                previous: Double, hardLimit: Double): Double {
        // Stations and sudden block changes retain their ordinary restart.
        val eased = previous + (hardLimit - previous) * .25
        val allowed = if (hardLimit - eased < .001) hardLimit else eased
        if (allowed <= 0.0) return 0.0
        return minOf(allowed, envelope(path, from, stop, previous))
    }

    private fun envelope(path: SlideTrajectory, from: SlideTrajectory.AtTime, stop: Double?, previous: Double): Double {
        val now = from.sample.time
        if (stop != null && stop > now && stop - now < APPROACH && continuous(path, from, stop)) {
            releaseTick = 0
            // A nonzero floor ensures that an unpowered gate actually reaches
            // its exact stop and that a detector near that line can fire.
            return CRAWL + (1 - CRAWL) * smooth((stop - now) / APPROACH)
        }
        if (releaseTick >= RELEASE_TICKS) return 1.0
        if (releaseTick == 0) releaseFrom = previous
        releaseTick++
        val phase = releaseTick / RELEASE_TICKS.toDouble()
        return releaseFrom + (1 - releaseFrom) * smooth(phase)
    }

    private fun continuous(path: SlideTrajectory, from: SlideTrajectory.AtTime, stop: Double): Boolean {
        if (!from.sample.inTube) return false
        for (i in from.index + 1 until path.samples.size) {
            val sample = path.samples[i]
            if (sample.time > stop) break
            if (!sample.inTube || sample.passage != null) return false
        }
        return true
    }

    private fun smooth(x: Double) = x * x * (3 - 2 * x)

    private companion object {
        const val APPROACH = .85
        const val CRAWL = .08
        const val RELEASE_TICKS = 16
    }
}
