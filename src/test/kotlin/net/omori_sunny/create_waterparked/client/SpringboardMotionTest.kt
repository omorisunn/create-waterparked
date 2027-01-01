package net.omori_sunny.create_waterparked.client

import net.omori_sunny.create_waterparked.content.parkwork.DiveAim
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

object SpringboardMotionTest {
    @JvmStatic
    fun main(args: Array<String>) {
        check(DiveAim.FULL == 20)
        for (distance in listOf(.0, .1, .5, 1.5, 2.4, 3.4)) for (turn in -180..180 step 15) {
            val duration = SpringboardApproach.duration(distance, turn.toFloat())
            var last = .0
            for (tick in 1..duration) {
                val step = SpringboardApproach.smooth(tick.toDouble() / duration)
                check(step > last && step <= 1.0)
                check((step - last) * distance <= SpringboardApproach.SPEED)
                check((step - last) * abs(turn) < 23.0)
                last = step
            }
            check(last == 1.0)
        }
        for (held in listOf(0, 1, 10, 14, 15, 19, 20, 1200)) for (success in listOf(false, true)) {
            val rider = SpringboardMotion(1, 2)
            rider.charge = 10
            val release = 10 + held
            val last = rider.sample(release, 0f)
            check(last.weight == 1f)
            if (held >= 20) check(last.eyeDrop in .20f.. .22f)
            for (tick in 10..release) {
                val pose = rider.sample(tick, 0f)
                check(abs(pose.hipY + 12f * cos(pose.leg) - 24f) < .00001f)
                check(abs(pose.hipZ + 12f * sin(pose.leg)) < .00001f)
                check(abs(pose.shoulderZ + 12f * sin(pose.lean) - pose.hipZ) < .00001f)
            }
            rider.waiting = release
            check(rider.sample(release + 4, .5f) == last)
            rider.finish(release + 5, success)
            check(rider.sample(release + 5, 0f) == last)
            val push = rider.sample(release + 9, 0f)
            if (success) check(push.arm < -2.7f && push.eyeDrop < .02f)
            else check(push.arm > 0f && push.weight < .15f)
            val flip = success && held >= 15
            var previous = 0f
            for (sub in 0..64) {
                val tick = release+5+sub/4
                val partial = sub%4*.25f
                val turn = rider.forwardTurn(tick,partial)
                val pose = rider.sample(tick,partial)
                check(turn in previous..360f && turn-previous < 13f)
                if (flip && sub == 30) {
                    check(abs(turn-180f) < .001f && pose.tuck == 1f)
                    check(pose.leg < -1f && pose.arm > -1.2f && pose.lean > .8f)
                }
                if (flip && sub >= 16) check(pose.eyeDrop < .02f)
                if (!flip) check(turn == 0f && pose.tuck == 0f)
                previous = turn
            }
            check(previous == if (flip) 360f else 0f)
            check(rider.expired(release + 21) && rider.sample(release + 21, 0f).weight == 0f)
        }
        val canceled = SpringboardMotion(12,0)
        canceled.charge = 2
        canceled.finish(22,false)
        check(canceled.load(22,0f) == 1f)
        check(canceled.load(24,.5f) == .5f)
        check(canceled.load(27,0f) == 0f)
        // Trust the accepted server duration even if the local press started
        // earlier, or a remote viewer first saw the rider at release.
        val remote = SpringboardMotion(2, 8)
        remote.finish(8,true,DiveAim.FULL)
        check(remote.forwardTurn(15,.5f) == 180f)
        val short = SpringboardMotion(3, 0)
        short.charge = 0
        short.finish(40,true,2)
        check(short.forwardTurn(47,.5f) == 0f)
        println("PASS jump approach, planted feet, charge, waiting, push-off, tuck, forward turn and cancellation")
    }
}
