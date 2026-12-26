package net.omori_sunny.create_waterparked.content.attachment.cross_blade

import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.physics.SlideSample
import net.omori_sunny.create_waterparked.game.physics.SlideTrajectory

internal object BladeSweep {
    /** sampleAt holds the old arc until the first sample of the next edge. Never
     * interpolate across an airborne gap. A mouth sample still has a real edge/arc. */
    inline fun walk(path: SlideTrajectory, start: Double, end: Double, stop: (SlideSample, SlideSample) -> Boolean) {
        if (!start.isFinite() || !end.isFinite() || end <= start || path.samples.isEmpty()) return
        val first = path.sampleAt(start)
        var previous = first.sample
        var i = first.index + 1
        while (i < path.samples.size && path.samples[i].time < end) {
            val next = path.samples[i++]
            if (previous.inTube && previous.time < next.time && stop(previous, next)) return
            previous = next
        }
        val last = path.sampleAt(end).sample
        if (previous.inTube && previous.time < last.time) stop(previous, last)
    }

    inline fun spans(from: SlideEdgeKey, a: Double, lengthA: Double, to: SlideEdgeKey, b: Double, lengthB: Double,
                     stop: (SlideEdgeKey, Double, Double) -> Boolean): Boolean {
        if (from.space != to.space || a !in 0.0..lengthA || b !in 0.0..lengthB) return false
        if (from == to) return from.primaryDirection == to.primaryDirection && stop(from, a, b)
        val start = from.primaryStart == to.primaryStart || from.primaryStart == to.primaryEnd
        val end = from.primaryEnd == to.primaryStart || from.primaryEnd == to.primaryEnd
        if (start == end) return false // no shared anchor, or two different branches between the same anchors
        val join = if (start) from.primaryStart else from.primaryEnd
        return stop(from, a, if (start) 0.0 else lengthA) || stop(to, if (join == to.primaryStart) 0.0 else lengthB, b)
    }
}
