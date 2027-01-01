package net.omori_sunny.create_waterparked.game.physics

import net.minecraft.world.phys.Vec3

/** A missing field or an ineligible rider cannot keep a free flight attached to a moving deck. */
internal enum class BodyExit {
    SKIP, WAIT_FOR_CLEARANCE, LAUNCH;

    fun startsWorldFlight(moving: Boolean, atEnd: Boolean): Boolean = moving && when (this) {
        SKIP -> true
        WAIT_FOR_CLEARANCE -> atEnd
        LAUNCH -> false
    }
}

/** A transfer already sampled the actual, braked velocity. A rebuild reuses the unscaled path. */
internal enum class SlideSegmentSource {
    TRANSFER, REBUILD;

    fun initialScale(previous: Double): Double = if (this == TRANSFER) 1.0 else previous
}

/**
 * Once the rider leaves a moving lip, the deck can brake, rotate or disappear.
 * Convert its last contact and its point velocity once. The remaining samples
 * are ordinary world-space ballistics, even on a carrier with non-unit scale.
 * Apertures are tested live against both end poses of each receiver.
 */
internal object CarrierFlight {
    private const val STEP = .01
    private const val STEPS_PER_SAMPLE = 5

    fun solve(
        start: Vec3, velocity: Vec3, up: Vec3, radius: Float,
        gravity: Vec3, minY: Int, maxLength: Double, maxSamples: Int,
        blocked: (Vec3) -> Boolean
    ): SlideTrajectory? {
        if (!start.lengthSqr().isFinite() || !velocity.lengthSqr().isFinite() ||
            !gravity.lengthSqr().isFinite() || maxSamples < 2 || maxLength <= .0) return null
        val samples = ArrayList<SlideSample>(64)
        var position = start
        var speed = velocity
        var length = .0
        var steps = 0
        var axis = up
        fun record() {
            if (speed.lengthSqr() > 1e-12) axis = speed.normalize()
            samples.add(SlideSample(steps * STEP, position, position, axis, up, radius, speed.length(), inTube = false))
        }
        record()
        val impulse = gravity.scale(STEP)
        while (samples.size < maxSamples && position.y >= minY - 10) {
            // Same semi-implicit 100 Hz integration and 20 Hz wire rate as the tube solver.
            val nextSpeed = speed.add(impulse)
            val displacement = nextSpeed.scale(STEP)
            length += displacement.length()
            if (length > maxLength) break
            val next = position.add(displacement)
            if (blocked(next)) break
            steps++
            position = next
            speed = nextSpeed
            if (steps % STEPS_PER_SAMPLE == 0) record()
        }
        if (steps % STEPS_PER_SAMPLE != 0) record()
        if (samples.size < 2) return null
        return SlideTrajectory(samples, SlideEndReason.EXITED, true, speed)
    }
}
