package net.omori_sunny.create_waterparked.content.roller

import net.omori_sunny.create_waterparked.client.flywheel.RollerConveyorSpin
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

/** Orthographic tread coverage over a full rotation, independent of camera tilt and frame rate. */
internal object RollerFlickerTest {
    @JvmStatic fun main(args: Array<String>) {
        RollerModelTest.run()
        run()
    }

    fun run() {
        val deck = RollerConveyorSpin.Deck()
        val phases = FloatArray(RollerConveyorSpin.ROLLER_COUNT) { slot ->
            deck.advance(slot, 0f, 0.0).offset.also { check(it == RollerConveyorSpin.rollerPhase(slot)) }
        }
        val old = spread(4, FloatArray(phases.size))
        val single = spread(RollerConveyorSpin.SPINDLE_FACES, floatArrayOf(0f))
        val row = spread(RollerConveyorSpin.SPINDLE_FACES, phases)
        check(abs(old - (sqrt(2.0) - 1)) < 1e-6)
        check(single < .083 && row < .0025) { "Excess spindle pulse: single=$single, row=$row" }
        clock(0, 30)
        clock(1_728_000, 144) // 24 hours into a session
        clock((1 shl 22) - 20, 60) // cross the phase wrap during acceleration
        println(String.format(Locale.ROOT, "PASS: projected roller width (max/min - 1), original %.3f%%, single %.3f%%, row %.3f%%",
            old * 100, single * 100, row * 100))
    }

    private fun spread(faces: Int, phases: FloatArray): Double {
        var min = Double.POSITIVE_INFINITY
        var max = 0.0
        // Project each front-facing flat onto the camera plane. Every flat has the same width,
        // which divides out in the ratio. The model test checks the actual widths and normals.
        repeat(1440) { step ->
            var coverage = 0.0
            for (phase in phases) for (face in 0 until faces) {
                val degrees = step * .25 + phase + face * (360.0 / faces)
                coverage += cos(Math.toRadians(degrees)).coerceAtLeast(0.0)
            }
            min = minOf(min, coverage)
            max = maxOf(max, coverage)
        }
        return max / min - 1
    }

    private fun clock(start: Int, fps: Int) {
        val deck = RollerConveyorSpin.Deck()
        var ticks = start.toDouble()
        val spins = Array(RollerConveyorSpin.ROLLER_COUNT) { deck.advance(it, 0f, ticks) }
        var frame = 0
        for (rpm in intArrayOf(128, -128, 0)) {
            val target = rpm / 480f * RollerConveyorSpin.ROLL_SPEED_PER_BLOCK
            repeat(fps * 3) {
                val last = ticks
                frame++
                ticks = start + frame * 20.0 / fps
                for (slot in spins.indices) {
                    val old = spins[slot]
                    val spin = deck.advance(slot, target, ticks)
                    if (old.speed == target) check(spin === old) // no steady upload
                    check(deck.advance(slot, -target, ticks) === spin) // same frame, second pass
                    val expected = old.angleAt(last) + (old.speed + spin.speed) * .5 / fps
                    val actual = spin.angleAt(ticks)
                    closeAngle(actual.toDouble(), expected)

                    // Reproduce roller.vert in single precision with an independent 64-bit
                    // product. Negative velocities and the whole-tick carry must agree too.
                    val phase = (ticks.toLong() * spin.phaseStep and 0x3fffffL).toFloat()
                    val sub = (ticks - ticks.toLong()).toFloat()
                    val shader = spin.offset + (phase + sub * spin.phaseStep) * (360f / 4194304f)
                    closeAngle(shader.toDouble(), actual.toDouble())
                    spins[slot] = spin
                }
            }
            check(spins.all { it.speed == target })
        }
        for (slot in spins.indices) {
            val stopped = spins[slot]
            check(deck.advance(slot, 0f, ticks + 1200.0) === stopped)
            check(stopped.angleAt(ticks + 1200.0) == stopped.angleAt(ticks))
        }
    }

    private fun closeAngle(actual: Double, expected: Double) {
        check(abs((actual - expected + 180).mod(360.0) - 180) < .001) { "$expected° vs $actual°" }
    }
}
