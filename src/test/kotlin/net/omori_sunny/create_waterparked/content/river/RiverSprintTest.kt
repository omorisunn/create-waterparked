package net.omori_sunny.create_waterparked.content.river

import org.junit.jupiter.api.Test
import java.util.UUID
import kotlin.math.abs

class RiverSprintTest {
    private val hull = UUID(0, 19)
    private fun at(x: Double, z: Double = 3.0) = RiverPoint(x, z)
    private fun launch(x: Double = -4.0) = checkNotNull(RiverSprint.launch(hull, 0, at(x)))

    @Test
    fun displayNeverTruncatesATimeToFit() {
        for (ticks in 1..200) {
            val exact = RiverSprint.time(ticks)
            check(exact.substringAfter('.').length == 2)
            check(abs(exact.toDouble() * 20 - ticks) < 1e-8)
            for (width in 0..5) {
                val cell = RiverSprint.time(ticks, width)
                check(cell.length <= width)
                if (cell.isNotEmpty()) check(cell.toDouble() == exact.toDouble())
            }
        }
        check(RiverSprint.time(0).isEmpty() && RiverSprint.time(201).isEmpty())
        check(RiverSprint.time(21, 3).isEmpty() && RiverSprint.time(21, 4) == "1.05")
        check(RiverSprint.time(30, 3) == "1.5" && RiverSprint.time(30, 2).isEmpty())
        check(RiverSprint.time(200) == "10.00" && RiverSprint.time(200, 2) == "10")
    }

    @Test
    fun lanesFollowThePaintedFace() {
        val point = at(2.0)
        check(RiverPoint.from(-2.0, -3.0, 0, -1) == point)
        check(RiverPoint.from(3.0, -2.0, 1, 0) == point)
        check(RiverPoint.from(2.0, 3.0, 0, 1) == point)
        check(RiverPoint.from(-3.0, 2.0, -1, 0) == point)
        for (side in listOf(-1, 1)) {
            check(at(8.5 * side, 1.5).inside && at(8.5 * side, 6.5).inside)
            for (x in listOf(1.999, 8.501, Double.NaN, Double.POSITIVE_INFINITY))
                check(RiverSprint.launch(hull, 0, at(x * side)) == null)
            for (depth in listOf(1.499, 6.501, -2.0, Double.NaN, Double.POSITIVE_INFINITY))
                check(RiverSprint.launch(hull, 0, at(2.0 * side, depth)) == null)
        }
    }

    @Test
    fun bothDirectionsLeaveTimeForASecondChargedShot() {
        // Four to eight metres of travel, across the range of drift speeds seen in a current.
        for (side in listOf(-1, 1)) for (hundredths in 5..28) {
            val run = launch(-4.0 * side)
            check(run.boat == hull && run.phase == if (side > 0) SprintPhase.TO_RIGHT else SprintPhase.TO_LEFT)
            var shots = 0
            for (tick in 0..160) {
                val x = (-4.0 + tick * hundredths / 100.0) * side
                if (abs(x) > 8.5) break
                if (tick % 4 != 0 && tick < 26) continue
                check(run.observe(tick.toLong(), at(x)))
                if (tick < 26 || x * side < 2.0) continue
                check(run.phase == if (side > 0) SprintPhase.HIT_RIGHT else SprintPhase.HIT_LEFT)
                check(run.award() != null)
                shots++
            }
            check(shots >= 19) { "Insufficient aiming time at $hundredths cm/tick" }
        }
    }

    @Test
    fun shoreTimeDoesNotImproveTheMedalOrStack() {
        val run = launch()
        check(!run.assist() && run.award() == null)
        for (tick in 1L..200L) {
            check(run.observe(tick, at(minOf(3.0, -4.0 + tick / 4.0))))
            check(run.assist() == (tick == 6L))
            check(run.nextCheck in 1..4)
            check(run.award() == when {
                tick < 24 -> null
                tick <= 40 -> SprintPhase.GOLD
                tick <= 80 -> SprintPhase.SILVER
                else -> SprintPhase.BRONZE
            })
        }
        check(!run.observe(201, at(3.0)))
        val lone = launch()
        for (tick in 4L..160L step 4) check(lone.observe(tick, at(-4.0)))
        check(!lone.observe(161, at(-4.0)))
    }

    @Test
    fun turningBackSkippingTheChannelOrLosingSightNeverFinishes() {
        check(!launch().observe(4, at(3.0)))
        check(!launch().observe(9, at(-4.0)))
        check(!launch().observe(-1, at(-4.0)))
        check(!launch().observe(4, at(-4.0, Double.NaN)))
        check(!launch(-2.0).observe(8, at(2.0)))
        val run = launch()
        for ((index, x) in listOf(-2.5, -1.0, 0.0, -1.7, -3.0, -4.1).withIndex()) {
            check(run.observe((index + 1) * 4L, at(x)))
            check(!run.phase.ready && run.award() == null)
        }
    }
}
