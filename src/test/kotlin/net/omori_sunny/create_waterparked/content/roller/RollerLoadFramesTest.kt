package net.omori_sunny.create_waterparked.content.roller

import net.omori_sunny.create_waterparked.client.renderer.RollerLoadFrames
import kotlin.math.abs

object RollerLoadFramesTest {
    fun run() {
        val frames = RollerLoadFrames()
        fun tick(t: Int, basis: Int = 2) = frames.begin(t, basis, .5f, .25f)
        fun sample(id: Int, x: Float, v: Float, lane: Int = 0, side: Float = 0f) =
            checkNotNull(frames.sample(id, lane, x, x + v, side, side))

        // A keyframe can land between two camera passes and reorder the list.
        tick(1)
        check(frames.sample(0, 0, 0f, 1f, 0f, 0f) == null)
        sample(1, 3f, .25f, side = .1f)
        sample(2, 6f, -.25f, 1)
        val again = sample(1, 3.25f, .25f)
        check(again.start == 3f && again.end == 3.25f)
        tick(2)
        val lower = sample(2, 6f, -.25f, 1)
        val upper = sample(1, 3.5f, .25f, side = .2f)
        check(lower.start == 5.75f && lower.end in 5.5f..5.6f)
        check(upper.start == 3.25f && upper.end in 3.5f..3.6f)
        check(upper.sideStart == .1f && upper.sideEnd in 0.11f..0.14f)

        // Do not drag a load across unrelated lanes, long gaps, edits or a time reset.
        tick(3)
        check(sample(1, 3.75f, -.25f, 1).start == 3.75f)
        tick(4)
        check(sample(1, 5f, -.25f, 1).start == 5f)
        tick(10)
        check(sample(1, 4.5f, -.25f, 1).start == 4.5f)
        tick(11, 3)
        check(sample(1, 4f, -.25f, 1).start == 4f)
        tick(1, 3)
        check(sample(1, 3.5f, -.25f, 1).start == 3.5f)
        tick(4, 3)
        check(sample(1, 2.625f, -.25f, 1).start == 2.75f)

        // Packet phase error alternates between early and late. Both lanes must
        // move continuously, without a reverse step or a jump at a tick boundary.
        for (v in listOf(-.5f, -.25f, -.0625f, .0625f, .25f, .5f)) {
            var last = 0f
            for (t in 0..200) {
                tick(t)
                val jitter = when (t % 9) {
                    3 -> .5f * v
                    4 -> -.5f * v
                    else -> 0f
                }
                val frame = sample(3, t * v + jitter, v)
                check(frame.start == last)
                check((frame.end - last) / v in .599f..1.401f)
                last = frame.end
            }
            val stop = last - v * .5f
            for (t in 201..230) {
                tick(t)
                val frame = sample(3, stop, 0f)
                check(frame.start == last && abs(frame.end - stop) <= abs(last - stop))
                last = frame.end
            }
            check(last == stop)
        }

        // A packet covering older motion can turn up after a stall. The
        // controller already replayed that interval locally. Never draw it
        // going backwards, and honour large edits at equal source times.
        for (v in listOf(-.125f, .125f)) {
            var last = 0f
            for (t in 0..60) {
                val remote = if (t < 2) t else t - 7
                frames.begin(t, 2, .5f, .25f, 100L + remote)
                val f = sample(5, remote * v, v)
                check(f.start == last && (f.end - last) / v in .599f..1.401f)
                if (t == 60) check(f.end == (remote + 1) * v)
                last = f.end
            }
            frames.begin(61, 2, .5f, .25f, 155L)
            check(sample(5, 54 * v + .75f, v).start == 54 * v + .75f)
        }
        frames.begin(300, 2, .5f, .01f)
        sample(4, 0f, .25f)
        frames.begin(301, 2, .5f, .01f)
        check(abs(sample(4, .5f, .25f).end - .51f) < 1e-6f)
    }
}
