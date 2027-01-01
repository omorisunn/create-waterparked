package net.omori_sunny.create_waterparked.content.current

import kotlin.math.abs
import kotlin.random.Random

object CurrentMotionTest {
    @JvmStatic
    fun main(args: Array<String>) {
        lazyReach()
        for (idle in listOf(.0f, 7.999f, -7.999f, Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)) {
            check(CurrentMotion.range(idle) == 0 && CurrentMotion.target(idle) == .0)
        }
        for (speed in 8..256) {
            val rpm = speed.toFloat()
            check(CurrentMotion.range(rpm) == minOf(16, speed / 2))
            check(CurrentMotion.range(rpm) == CurrentMotion.range(-rpm))
            check(CurrentMotion.target(rpm) == CurrentMotion.target(-rpm))
            check(CurrentMotion.target(rpm) >= CurrentMotion.target(rpm - 1))
            check(CurrentMotion.target(rpm) <= CurrentMotion.MAX_SPEED)
        }
        val pulse = CurrentMotion.Pulse()
        // Equal-distance nozzles must not depend on tick order. Repeated inputs count once.
        for (order in listOf(listOf(9L, 12L, 9L), listOf(12L, 12L, 9L), listOf(9L, 12L))) {
            pulse.clear()
            for (id in order) pulse.offer(id, if (id == 9L) 1 else -1, 0, 2.5, .0, .16)
            check(pulse.x == .16 && pulse.z == .0)
        }

        val random = Random(1306)
        var vx = .0
        var vz = .0
        repeat(100_000) {
            pulse.clear()
            repeat(random.nextInt(1, 10)) {
                val dx = random.nextInt(-1, 2)
                val dz = if (dx == 0) (if (random.nextBoolean()) 1 else -1) else 0
                pulse.offer(random.nextLong(), dx, dz, random.nextDouble(-.5, 15.5),
                    random.nextDouble(-2.0, 2.0), CurrentMotion.target(random.nextInt(8, 261).toFloat()))
            }
            check(abs(pulse.x) + abs(pulse.z) <= CurrentMotion.MAX_SPEED + 1e-10)
            vx = CurrentMotion.approach(vx, pulse.x)
            vz = CurrentMotion.approach(vz, pulse.z)
            check(vx * vx + vz * vz <= CurrentMotion.MAX_SPEED * CurrentMotion.MAX_SPEED + 1e-10)
        }
        for (rpm in listOf(16f, 20f, 32f, 128f, -32f)) {
            for (drag in listOf(.80, .90, .99)) loop(rpm, drag)
        }
        println("PASS current jet: 100000 intersections, 15 four-corner circuits")
    }

    private fun lazyReach() {
        val reach = CurrentMotion.Reach()
        val order = Random(2028)
        for (limit in 1..16) for (length in 1..limit) {
            // Exact boundaries, reverse order and an early obstruction. Probe every source at most once.
            val positions = (-3..limit * 4).map { it / 4.0 }
            for (visitors in listOf(positions, positions.reversed(), positions.shuffled(order))) {
                reach.reset()
                var tested = 1
                for (along in visitors) {
                    val moved = reach.allows(along, limit) { at ->
                        check(at == ++tested && at <= limit)
                        at <= length
                    }
                    check(moved == (along >= -.5 && along < length - .5))
                }
                check(tested == minOf(limit, length + 1))
                for (step in 0..limit + 1) check(reach.verified(step) == (step in 1..length))
            }
        }
        var probes = 0
        for (block in 1..16) {
            reach.reset()
            probes++ // First source at the nozzle.
            check(reach.allows(block - 1.0, 16) { probes++; true })
            check(!reach.allows(Double.NaN, 16) { error("Invalid position") })
        }
        check(probes == 136)
        println("PASS: $probes centreline source checks for one visitor per distance, down from 256")
    }

    private fun loop(rpm: Float, drag: Double) {
        // Centre lines lie two blocks from the walls. A small initial error should self-correct.
        val pulse = CurrentMotion.Pulse()
        val edge = CurrentMotion.range(rpm) - 3.0
        var x = .0
        var z = .38
        var vx = .0
        var vz = .0
        var corners = 0
        var last = 0L
        repeat(12_000) { tick ->
            if (tick % CurrentMotion.PERIOD == 0) {
                pulse.clear()
                fun accept(i: Long, dx: Int, dz: Int, along: Double, across: Double) {
                    if (along >= -.5 && along < edge + 2.5 && abs(across) < .74) {
                        pulse.offer(i, dx, dz, along, across, CurrentMotion.target(rpm))
                    }
                }
                accept(3, 0, -1, edge - z + 1.0, x)
                accept(2, -1, 0, edge - x + 1.0, edge - z)
                accept(1, 0, 1, z + 1.0, edge - x)
                accept(0, 1, 0, x + 1.0, z)
                check(pulse.x != .0 || pulse.z != .0) { "lost flow at $x,$z, $rpm RPM, drag $drag" }
                val next = if (abs(pulse.x) > abs(pulse.z)) {
                    if (pulse.x > .0) 0L else 2L
                } else if (pulse.z > .0) 1L else 3L
                if (next != last) {
                    check(next == (last + 1) % 4) { "reversed at $x,$z" }
                    last = next
                    corners++
                }
                vx = CurrentMotion.approach(vx, pulse.x)
                vz = CurrentMotion.approach(vz, pulse.z)
            }
            x += vx
            z += vz
            vx *= drag
            vz *= drag
        }
        check(corners >= 40) { "only $corners corners at $rpm RPM, drag $drag" }
    }
}
