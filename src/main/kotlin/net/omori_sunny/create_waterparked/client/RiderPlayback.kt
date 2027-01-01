package net.omori_sunny.create_waterparked.client

import net.omori_sunny.create_waterparked.game.physics.SlideSample
import net.omori_sunny.create_waterparked.game.physics.SlideTrajectory
import kotlin.math.pow

/** Corrections apply to progress along the server's samples, never to XYZ.
 * A genuine reversal in the path still moves the player backwards. */
internal object RiderPlayback {
    // At normal speed keep the client phase instead of jumping every time
    // the two tick boundaries swap order. A dropped frame may skip several
    // completed steps. Never run ahead down an old ballistic tail or rewind
    // a continuous overlap while waiting for a replacement segment.
    fun localAdvance(current: Double, confirmed: Double, rate: Double): Double {
        val end = maxOf(current, confirmed)
        return (current + rate).coerceIn(end - rate, end)
    }

    // A cruising rider normally hears from the server every 20 ticks. Allow
    // a little jitter, then coast for at most another four ticks in total.
    fun rate(scale: Double, silence: Long): Double =
        if (silence < 22) scale else scale * .8.pow((silence - 21).toInt())

    class Update(val anchor: Double?, val drift: Double, val ceiling: Double)

    fun sync(wire: Int, scale: Double, stop: Float, local: Double, rendered: Double,
             previousCeiling: Double): Update {
        val limit = if (stop >= wire) stop.toDouble() else Double.POSITIVE_INFINITY
        if (scale > .0) return Update(null,slideClockError(wire,local),limit)
        // A real door owns the exact fractional stop, even after packet loss.
        if (limit.isFinite()) return Update(limit,.0,limit)
        // A missing flow field asks us to wait for a new segment. Freeze the
        // displayed sample, including its partial tick, without crossing a door.
        return Update(minOf(previousCeiling,maxOf(local,rendered)),.0,previousCeiling)
    }

    /** A server rebuild can replace a segment whose opening seconds were
     * already rendered. Only inherit the overlapping, continuous tube. */
    fun overlapTicks(old: SlideTrajectory, next: SlideTrajectory, shown: Double): Double? {
        val end = minOf(shown,old.duration)
        if (end <= .0) return null
        val start = nearest(old,next.samples.first(),maxOf(.0,end-1.5),end) ?: return null
        val span = end - start
        if (span <= 1e-6 || !old.continuous(start,end)) return null
        val resume = nearest(next,old.sampleAt(end).sample,.0,minOf(next.duration,span*1.5+.05))
            ?: return null
        if (resume < span*.5 || !next.continuous(.0,resume)) return null

        // Two curves can cross or return to the same point. Check both
        // ends and the interior before accepting any skipped prefix.
        val steps = kotlin.math.ceil(maxOf(span,resume)*20).toInt().coerceAtLeast(1)
        for (i in 0..steps) {
            val fraction = i.toDouble()/steps
            val a = old.sampleAt(start + span*fraction).sample
            val b = next.sampleAt(resume*fraction).sample
            if (!a.inTube || !b.inTube || a.tangent.dot(b.tangent) < .9 || a.up.dot(b.up) < .95 ||
                a.tubeCenter.distanceToSqr(b.tubeCenter) > .5*.5 ||
                a.position.distanceToSqr(b.position) > .6*.6) return null
        }
        return resume * 20.0
    }

    // A flight or jump can start and finish between two regular tick samples.
    private fun SlideTrajectory.continuous(start: Double, end: Double): Boolean {
        val first = sampleAt(start).index
        for (i in first..sampleAt(end).index) {
            if (!samples[i].inTube || i > first && samples[i].passage != null) return false
        }
        return true
    }

    private fun nearest(path: SlideTrajectory, point: SlideSample, low: Double, high: Double): Double? {
        if (!point.inTube || high <= low) return null
        val begin = path.sampleAt(low)
        var a = begin.sample
        var closest = Double.POSITIVE_INFINITY
        var time: Double? = null
        for (i in begin.index+1 until path.samples.size) {
            val sample = path.samples[i]
            val b = if (sample.time > high) path.sampleAt(high).sample else sample
            if (b.passage == null && b.inTube && a.inTube && b.time > a.time) {
                val delta = b.position.subtract(a.position)
                val fraction = (point.position.subtract(a.position).dot(delta) /
                    delta.lengthSqr().coerceAtLeast(1e-12)).coerceIn(.0,1.0)
                val distance = a.position.lerp(b.position,fraction).distanceToSqr(point.position)
                if (distance < closest) {
                    closest = distance
                    time = a.time + (b.time-a.time)*fraction
                }
            }
            if (b.time >= high) break
            a = b
        }
        return time
    }
}
