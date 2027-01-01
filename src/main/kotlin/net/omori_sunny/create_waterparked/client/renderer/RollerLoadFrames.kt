package net.omori_sunny.create_waterparked.client.renderer

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A controller replaces its TransportedItemStack instances on every keyframe.
 * Follow its wire load ids instead. These endpoints are for drawing only:
 * processors, queues and handoffs must see the authoritative positions.
 */
internal class RollerLoadFrames {
    private val frames = Int2ObjectOpenHashMap<Frame>()
    private var lastTick = Int.MIN_VALUE
    private var lastSweep = Int.MIN_VALUE
    private var sourceTick = -1L
    private var basis = -1
    private var threshold = 0f
    private var speed = 0f

    // Sweeps bound the working set on an indefinitely running line. A different
    // deck length or axis means an old local offset no longer names this point.
    fun begin(tick: Int, deckBasis: Int, threshold: Float, speed: Float, sourceTick: Long = -1L) {
        this.sourceTick = sourceTick
        if (basis != deckBasis || tick < lastTick || tick.toLong() - lastTick > 4) {
            frames.clear()
            lastSweep = tick
            basis = deckBasis
        } else if (tick - lastSweep >= 20) {
            lastSweep = tick
            val it = frames.values.iterator()
            while (it.hasNext()) if (tick - it.next().tick > 4) it.remove()
        }
        lastTick = tick
        this.threshold = threshold
        this.speed = speed
    }

    fun sample(id: Int, lane: Int, from: Float, to: Float, fromSide: Float, toSide: Float): Frame? {
        if (id <= 0) return null // Old saves and virtual items have no shared identity.
        val frame = frames[id] ?: Frame().also { frames.put(id, it) }
        if (frame.tick == lastTick && frame.lane == lane) return frame
        val gap = lastTick.toLong() - frame.tick
        var start = from
        var sideStart = fromSide
        if (frame.lane == lane && gap in 1..4) {
            val skipped = (gap - 1).toFloat()
            val old = frame.end + skipped * (to - from)
            val oldSide = frame.sideEnd + skipped * (toSide - fromSide)
            // Compare the authoritative pair at the same source time. A frame
            // from a delayed packet may be six ticks older than the pair just
            // drawn, even though it follows exactly the same line at full speed.
            // This also keeps the correction alive until the display catches up.
            val elapsed = sourceTick - frame.sourceTick
            val step = to - from
            val sameRun = sourceTick >= 0 && frame.sourceTick >= 0 && elapsed - gap in -10L..10L &&
                frame.step * step > 0f && abs(old - from) <= 4f &&
                abs(frame.target + (elapsed - 1).toFloat() * step - from) <= threshold
            if (abs(old - from) <= threshold || sameRun) start = old
            if (abs(oldSide - fromSide) <= threshold) sideStart = oldSide
        }
        frame.start = start
        frame.end = correct(start, from, to, speed)
        frame.sideStart = sideStart
        frame.sideEnd = correct(sideStart, fromSide, toSide, speed)
        frame.sourceTick = sourceTick
        frame.target = to
        frame.step = to - from
        frame.lane = lane
        frame.tick = lastTick
        return frame
    }

    class Frame {
        var tick = Int.MIN_VALUE
        var sourceTick = -1L
        var target = 0f
        var step = 0f
        var lane = -1
        var start = 0f
        var end = 0f
        var sideStart = 0f
        var sideEnd = 0f
    }

    private fun correct(shown: Float, from: Float, to: Float, speed: Float): Float {
        if (shown == from) return to
        val step = to - from
        val drift = from - shown
        // A late packet must not reverse a moving stack. On a stopped line
        // converge to the exact hold point rather than slowly creeping past it.
        val cap = if (step == 0f) speed else min(speed, abs(step) * .4f)
        val amount = min(cap, max(abs(drift) * .25f, .002f))
        if (abs(drift) <= amount) return to
        return shown + step + drift.coerceIn(-amount, amount)
    }
}
