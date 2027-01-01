package net.omori_sunny.create_waterparked.client.attachment

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The server pins a shoulder 1.29 blocks above the feet, one 0.586 block
 * arm from the bar. At player scale (15/16) that is the normal model pivot
 * (y = 2) and a ten-pixel reach. Positive model Z points *behind* the rider.
 *
 * Solve both hands from that pivot. Tilt the chest about the shoulders
 * and attach the legs at the resulting hips, not at the world-space bar.
 */
internal class GrabBarPose(progress: Float, armPitch: Float, seated: Boolean) {
    private val load = smooth(progress)
    // A raised crossbar would cut through a Minecraft head. Draw the
    // shoulders back and up on the same ten-pixel arc, keeping the hands
    // fixed. This compensation never moves the eye or the player's hitbox.
    private val lift = armPitch.coerceAtMost(.50f)
    val shoulderY = 2f + 10f * (sin(lift) - sin(armPitch))
    val shoulderZ = 10f * (cos(lift) - cos(armPitch))
    val arm = -(PI / 2.0).toFloat() - lift
    val headLimit = .85f - .805f * smooth((armPitch + .07f) / .48f)
    val lean = if (seated) .12f + .17f * load else .035f + .19f * load
    val leg = if (seated) -.96f - .40f * load else -.12f - .90f * load
    val spread = if (seated) .05f else .02f + .03f * load
    private val dy = cos(lean)
    private val dz = sin(lean)
    val neckY = shoulderY - 2f * dy
    val neckZ = shoulderZ - 2f * dz
    val hipY = shoulderY + 10f * dy
    val hipZ = shoulderZ + 10f * dz

    companion object {
        const val RELEASE_TICKS = 5
        private fun smooth(value: Float): Float {
            val t = value.coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        fun remaining(age: Float) = 1f - smooth(age / RELEASE_TICKS)

        // Keep a normal sideways glance. When looking backwards the neck
        // returns to centre, so ±180° doesn't switch instantly between ears.
        fun headYaw(delta: Float): Float {
            val angle = turn(delta)
            val limit = 65f
            return angle.coerceIn(-limit, limit) * smooth((180f - abs(angle)) / limit)
        }

        // Interpolate across the ±180° seam without spinning through zero.
        fun turn(delta: Float): Float {
            val degrees = delta % 360f
            return when {
                degrees >= 180f -> degrees - 360f
                degrees < -180f -> degrees + 360f
                else -> degrees
            }
        }
    }
}
