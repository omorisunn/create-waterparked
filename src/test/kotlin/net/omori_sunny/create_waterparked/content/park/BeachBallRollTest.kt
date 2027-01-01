package net.omori_sunny.create_waterparked.content.park

import org.joml.Quaternionf
import org.junit.jupiter.api.Test
import kotlin.math.abs

class BeachBallRollTest {
    private val radius = .375

    private fun Quaternionf.matches(expected: Quaternionf) {
        check(abs(1f - abs(dot(expected))) < 1e-5f) { "$this != $expected" }
    }

    @Test
    fun slowingBallNeverRewindsOrSnapsUpright() {
        val roll = BeachBallRoll(radius)
        roll.advance(400.0, 72.0, .0, false)
        repeat(200) { roll.advance(400.0, 72.0, .0, false) }
        roll.advance(400.3, 72.0, .0, true)
        roll.sample(.5f).matches(Quaternionf().rotationZ(-.4f))
        roll.advance(400.582, 72.0, .0, true)
        roll.sample(0f).matches(Quaternionf().rotationZ(-.8f))
        roll.sample(.5f).matches(Quaternionf().rotationZ(-1.176f))
        repeat(8) { roll.advance(400.582, 72.0, .0, false) }
        roll.sample(.75f).matches(Quaternionf().rotationZ(-1.552f))
    }

    @Test
    fun worldAxesAndReverseBouncesRemainContinuous() {
        val roll = BeachBallRoll(radius)
        roll.advance(.0, .0, .0, false)
        roll.advance(1.5, .0, .0, true)
        // Four radians in one tick. Shortest-path quaternion interpolation turns backwards.
        roll.sample(.5f).matches(Quaternionf().rotationZ(-2f))
        val first = Quaternionf(roll.sample(1f))
        roll.advance(1.5, .0, radius, true)
        roll.sample(0f).matches(first)
        roll.sample(1f).matches(Quaternionf().rotationX(1f).mul(first))
        roll.advance(1.5, .0, .0, true)
        roll.sample(1f).matches(first)
    }

    @Test
    fun fallingRetainsSpinButRelocationAndRetrackingDoNotAddTravel() {
        val roll = BeachBallRoll(radius)
        roll.advance(.0, 5.0, .0, true)
        roll.advance(.0, 4.5, radius, true)
        roll.advance(.0, 4.0, radius, true)
        val landed = Quaternionf().rotationX(1.99f)
        roll.sample(1f).matches(landed)
        roll.advance(.0, 3.5, radius, false)
        roll.sample(1f).matches(landed)
        roll.advance(70.0, 62.0, -300.0, true)
        roll.sample(.25f).matches(landed)
        roll.advance(70.0, 62.0, -300.0 + radius, true)
        roll.sample(.25f).matches(Quaternionf().rotationX(2.24f))

        val reloaded = BeachBallRoll(radius)
        reloaded.advance(70.0, 62.0, -300.0 + radius, true)
        reloaded.sample(.25f).matches(Quaternionf())
    }

    @Test
    fun offScreenAndRepeatedPauseFramesDoNotAffectTheNextTick() {
        val shown = BeachBallRoll(radius)
        val hidden = BeachBallRoll(radius)
        for (i in 0..8192) {
            val x = i * .125
            val z = (i and 7) * .0625
            shown.advance(x, .0, z, false)
            hidden.advance(x, .0, z, false)
            val paused = Quaternionf(shown.sample(.4f))
            shown.sample(.9f)
            shown.sample(.4f).matches(paused)
        }
        shown.sample(.3f).matches(hidden.sample(.3f))
        check(abs(hidden.sample(.3f).lengthSquared() - 1f) < 1e-5f)
    }
}
