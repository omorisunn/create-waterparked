package net.omori_sunny.create_waterparked.content.park

import org.joml.Quaternionf
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Client-only state, owned by one tracked ball. Commit one arc per entity tick even when the
 * ball is off screen. A frame samples that arc without advancing it or retaining world objects.
 */
internal class BeachBallRoll(private val radius: Double) {
    private val start = Quaternionf()
    private val frame = Quaternionf()
    private var lastX = Double.NaN
    private var lastY = .0
    private var lastZ = .0
    private var axisX = 0f
    private var axisZ = 0f
    private var angle = 0f

    fun advance(x: Double, y: Double, z: Double, airborne: Boolean) {
        if (angle != 0f) start.set(sample(1f)).normalize()
        val dx = x - lastX
        val dy = y - lastY
        val dz = z - lastZ
        lastX = x
        lastY = y
        lastZ = z
        val horizontal = dx * dx + dz * dz
        // The server caps each step at 1.5 blocks. Allow for packet quantization, but do
        // not roll across a spawn, teleport or tracking discontinuity.
        val travel = horizontal + dy * dy
        if (!travel.isFinite() || travel > 1.501 * 1.501) {
            angle = 0f
            return
        }
        if (horizontal <= .000001) {
            // After a glancing hit the ball may still spin while falling almost vertically.
            // Keep the last axis until landing, with the same air drag as the server.
            angle = if (airborne && abs(dy) > .001 && angle > .001f) angle * .99f else 0f
            return
        }
        val distance = sqrt(horizontal)
        axisX = (dz / distance).toFloat()
        axisZ = (-dx / distance).toFloat()
        angle = (distance / radius).toFloat()
    }

    /** The borrowed quaternion is consumed immediately by PoseStack. */
    fun sample(partialTick: Float): Quaternionf {
        if (angle == 0f) return start
        // Apply the new world-space axis before the old orientation. The explicit angle
        // keeps fast volleys (> pi radians in one tick) turning in the right direction.
        return frame.rotationAxis(angle * partialTick.coerceIn(0f, 1f), axisX, 0f, axisZ).mul(start)
    }
}
