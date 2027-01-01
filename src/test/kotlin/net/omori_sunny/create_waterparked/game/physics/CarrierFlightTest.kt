package net.omori_sunny.create_waterparked.game.physics

import net.minecraft.world.phys.Vec3
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CarrierFlightTest {
    private val start = Vec3(1876.5, 94.125, 432.5)
    private val up = Vec3(.0, 1.0, .0)
    private val gravity = up.scale(-32.0)
    private val launch = Vec3(31.0, -2.0, -2.4).add(7.0, .0, .0)

    private fun solve(
        position: Vec3 = start, velocity: Vec3 = launch, acceleration: Vec3 = gravity,
        length: Double = 256.0, samples: Int = 6, blocked: (Vec3) -> Boolean = { false }
    ) = CarrierFlight.solve(position, velocity, up, 1.65f, acceleration, -64, length, samples, blocked)

    private fun checkVector(expected: Vec3, actual: Vec3) {
        assertEquals(expected.x, actual.x, 1e-9)
        assertEquals(expected.y, actual.y, 1e-9)
        assertEquals(expected.z, actual.z, 1e-9)
    }

    // Semi-implicit 100 Hz integration applies the impulse before each displacement.
    private fun positionAt(t: Double) = start.add(launch.scale(t)).add(gravity.scale(t * (t + .01) / 2))

    @Test fun inheritedWorldVelocityPersistsBetweenPlaybackSamples() {
        val flight = checkNotNull(solve())
        assertEquals(6, flight.samples.size)
        assertEquals(SlideEndReason.EXITED, flight.endReason)
        assertTrue(flight.endIsOpenEnd)
        assertFalse(flight.landedOnSlide)
        assertNull(flight.openExit)
        flight.samples.forEachIndexed { i, sample ->
            val t = i * .05
            assertEquals(t, sample.time, 1e-12)
            checkVector(positionAt(t), sample.position)
            checkVector(launch.add(gravity.scale(t)), sample.tangent.scale(sample.speed))
            assertEquals(sample.center, sample.tubeCenter)
            assertEquals(up, sample.up)
            assertEquals(1.65f, sample.radius)
            assertFalse(sample.inTube)
            assertNull(sample.flowEdge)
            assertNull(sample.passage)
        }
        val between = flight.sampleAt(.075).sample
        checkVector(launch.add(gravity.scale(.075)), between.tangent.scale(between.speed))
        checkVector(launch.add(gravity.scale(.25)), flight.exitVelocity)
    }

    @Test fun obstructedFirstStepProducesNoFutureExitVelocity() {
        val probes = mutableListOf<Vec3>()
        assertNull(solve { probes.add(it) })
        checkVector(positionAt(.01), probes.single())
    }

    @Test fun obstructionKeepsOnlyTheLastFreePositionAndImpulse() {
        // Cover stops both on and between network sample boundaries.
        for (freeSteps in 1..11) {
            var probes = 0
            val flight = checkNotNull(solve { ++probes > freeSteps })
            val t = freeSteps * .01
            assertEquals(freeSteps + 1, probes)
            assertEquals(t, flight.duration, 1e-12)
            assertEquals(1 + (freeSteps + 4) / 5, flight.samples.size)
            assertTrue(flight.samples.zipWithNext().all { (a, b) -> a.time < b.time })
            checkVector(positionAt(t), flight.exitPosition)
            checkVector(launch.add(gravity.scale(t)), flight.exitVelocity)
        }
    }

    @Test fun travelAndSampleLimitsStopBeforeAnExtraCollisionProbe() {
        var probes = 0
        val short = checkNotNull(solve(velocity = Vec3(3.0, .0, 4.0), acceleration = Vec3.ZERO,
            length = .18) { probes++; false })
        assertEquals(3, probes)
        assertEquals(.03, short.duration, 1e-12)
        checkVector(start.add(.09, .0, .12), short.exitPosition)
        probes = 0
        val capped = checkNotNull(solve(samples = 2) { probes++; false })
        assertEquals(5, probes)
        assertEquals(.05, capped.duration, 1e-12)
        checkVector(positionAt(.05), capped.exitPosition)
    }

    @Test fun descendingPastTheWorldFloorEndsOnTheFinalPartialTick() {
        val nearFloor = Vec3(.0, -73.995, .0)
        val flight = checkNotNull(solve(nearFloor, up.reverse(), Vec3.ZERO))
        assertEquals(.01, flight.duration, 1e-12)
        assertEquals(-74.005, flight.exitPosition.y, 1e-9)
        assertNull(solve(position = flight.exitPosition) { error("already below the floor") })
    }

    @Test fun verticalApexKeepsAFiniteTangentBeforeReversing() {
        val flight = checkNotNull(solve(velocity = up.scale(1.6), samples = 3))
        val apex = flight.samples[1]
        assertEquals(.0, apex.speed, 1e-12)
        checkVector(up, apex.tangent)
        checkVector(up.reverse(), flight.exitTangent)
        checkVector(up.scale(-1.6), flight.exitVelocity)
    }

    @Test fun movingMouthCanCatchBetweenTwoOutsideSamples() {
        val flight = checkNotNull(solve())
        val before = flight.sampleAt(.0).sample.position
        val after = flight.sampleAt(.05).sample.position
        val east = Vec3(1.0, .0, .0)
        // The receiving mouth travels 0.35 blocks this tick at 7 blocks/s.
        val mouth = start.add(.75, .0, .0)
        val next = mouth.add(.35, .0, .0)
        val sweep = checkNotNull(EntrySweep.between(before.subtract(mouth), after.subtract(next)))
        val clearance = .4
        assertTrue(sweep.start.length() > clearance && sweep.end.length() > clearance)
        assertTrue(SlideExit.crossed(sweep.start, sweep.end, Vec3.ZERO, east, clearance))
        assertFalse(SlideExit.crossed(sweep.start, sweep.end, Vec3.ZERO, east.reverse(), clearance))
        assertFalse(SlideExit.crossed(sweep.start, sweep.end, up, east, clearance))
    }

    @Test fun missingBodyCheckCannotKeepTheRiderAttachedToTheCarrier() {
        // The flow field can be absent for a tick after the launch lip is edited.
        for (atEnd in listOf(false, true)) {
            assertTrue(BodyExit.SKIP.startsWorldFlight(moving = true, atEnd = atEnd))
            assertEquals(atEnd, BodyExit.WAIT_FOR_CLEARANCE.startsWorldFlight(moving = true, atEnd = atEnd))
            assertFalse(BodyExit.LAUNCH.startsWorldFlight(moving = true, atEnd = atEnd))
            for (body in BodyExit.entries)
                assertFalse(body.startsWorldFlight(moving = false, atEnd = atEnd))
        }
    }

    @Test fun velocityTransferConsumesTheBrakeOnceWhileARebuildKeepsIt() {
        val brake = .5
        val deckVelocity = Vec3(7.0, .0, .0)
        val exitVelocity = Vec3(30.0, .0, .0).scale(brake).add(deckVelocity)
        val free = checkNotNull(solve(velocity = exitVelocity))
        val rate = SlideSegmentSource.TRANSFER.initialScale(brake)
        val firstTick = free.sampleAt(.05 * rate).sample
        assertEquals(1.1, firstTick.position.x - start.x, 1e-9)

        // A direct transfer seeds the receiving solver with the relative launch speed.
        val receivingDeck = Vec3(4.0, .0, .0)
        val relative = exitVelocity.subtract(receivingDeck)
        checkVector(exitVelocity, relative.scale(rate).add(receivingDeck))
        assertEquals(brake, SlideSegmentSource.REBUILD.initialScale(brake))
        assertEquals(.0, SlideSegmentSource.REBUILD.initialScale(.0))
    }

    @Test fun invalidLaunchNeverProbesTheWorld() {
        val invalid = Vec3(Double.NaN, .0, .0)
        val fail: (Vec3) -> Boolean = { error("invalid launch") }
        assertNull(solve(position = invalid, blocked = fail))
        assertNull(solve(velocity = invalid, blocked = fail))
        assertNull(solve(acceleration = invalid, blocked = fail))
        assertNull(solve(samples = 1, blocked = fail))
        assertNull(solve(length = .0, blocked = fail))
    }
}
