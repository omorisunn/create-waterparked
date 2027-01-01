package net.omori_sunny.create_waterparked.client.attachment

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

object GrabBarPoseTest {
    @JvmStatic
    fun main(args: Array<String>) {
        // At all bar heights the hand centre stays on the solved grip.
        val pixel = .9375 / 16.0
        for (seated in listOf(false, true)) for (angle in -90..90 step 2) {
            val pitch = (angle * PI / 180).toFloat()
            var last = GrabBarPose(0f, pitch, seated)
            for (step in 0..100) {
                val pose = GrabBarPose(step / 100f, pitch, seated)
                val handY = 1.501 * .9375 - (pose.shoulderY + 10f * cos(pose.arm)) * pixel
                val forward = -(pose.shoulderZ + 10f * sin(pose.arm)) * pixel
                check(abs(handY - (1.29 + .586 * sin(pitch))) < .0003)
                check(abs(forward - .586 * cos(pitch)) < .0001)
                check(abs(pose.neckY + 12f * cos(pose.lean) - pose.hipY) < .00001)
                check(abs(pose.neckZ + 12f * sin(pose.lean) - pose.hipZ) < .00001)
                check(pose.leg <= last.leg && pose.lean >= last.lean)
                check(pose.hipZ + 12f * sin(pose.leg) < pose.shoulderZ) // feet toward the slide
                check(pose.hipY + 12f * cos(pose.leg) <= 24f)
                if (seated) check(pose.leg < -.9f)
                if (angle >= 25) {
                    // Even a diagonally turned, hatted head looking down must
                    // clear the near face of the 0.15 block square crossbar.
                    val depth = 4.5 * cos(pose.headLimit) + 8.5 * sin(pose.headLimit)
                    val headFront = pose.neckZ - kotlin.math.hypot(4.5, depth)
                    val barBack = (-forward + .075) / pixel
                    check(headFront > barBack)
                }
                last = pose
            }
        }
        for (yaw in -720..720) {
            val correction = GrabBarPose.turn(yaw.toFloat())
            check(correction >= -180 && correction < 180)
            check((yaw - correction) % 360 == 0f)
            val head = GrabBarPose.headYaw(yaw.toFloat())
            check(abs(head) <= 65f && head == -GrabBarPose.headYaw(-yaw.toFloat()))
            if (abs(correction) <= 65f) check(head == correction)
            // Turn through both rear-view seams without a 130 degree snap.
            check(abs(head - GrabBarPose.headYaw(yaw + 1f)) <= 1.51f)
        }
        check(GrabBarPose.turn(-179f - 179f) == 2f)
        check(GrabBarPose.turn(179f + 179f) == -2f)

        // Stalled packets, a cancelled charge and a new charge share no clock.
        val fresh = GrabBarPose(.2f, 0f, false)
        for (progress in listOf(.2f, .2f, .2f, .93f, 0f, .2f)) {
            val pose = GrabBarPose(progress, 0f, false)
            if (progress == .2f) check(pose.lean == fresh.lean && pose.leg == fresh.leg)
            if (progress == 0f) check(pose.leg > fresh.leg && pose.lean < fresh.lean)
        }
        var last = 1f
        for (step in -1..GrabBarPose.RELEASE_TICKS * 10 + 1) {
            val w = GrabBarPose.remaining(step / 10f)
            check(w in 0f..last)
            last = w
        }
        check(last == 0f && GrabBarPose.remaining(0f) == 1f)
        println("PASS grab bar: arm reach, stance, hips, charge reversal, free look and launch blend")
    }
}
