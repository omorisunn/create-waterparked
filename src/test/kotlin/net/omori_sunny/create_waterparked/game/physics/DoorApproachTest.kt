package net.omori_sunny.create_waterparked.game.physics

import net.minecraft.world.phys.Vec3
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

class DoorApproachTest {
    private val axis = Vec3(1.0, .0, .0)
    private val up = Vec3(.0, 1.0, .0)
    private fun path(air: Int = -1, portal: Int = -1): SlideTrajectory {
        val samples = (0..80).map {
            val center = axis.scale(it * .68)
            SlideSample(it * .05, center, center, axis, up, 1.45f, 13.6,
                inTube = it != air, passage = if (it == portal) SlidePassage(axis, axis) else null)
        }
        return SlideTrajectory(samples, SlideEndReason.EXITED, true)
    }

    @Test fun poweredGateKeepsRollingAndPicksUpSmoothly() {
        val path = path()
        val brake = DoorApproach()
        val stop = 1.20
        var clock = .0
        var scale = 1.0
        var motorTicks = 0
        var lowest = 1.0
        repeat(100) {
            if (clock >= stop - .4) motorTicks++
            val closed = motorTicks <= 38
            val limit = if (closed) ((stop - clock) * 20).coerceIn(.0, 1.0) else 1.0
            val next = brake.advance(path, path.sampleAt(clock), stop.takeIf { closed }, scale, limit)
            assertTrue(next > 0 && next <= limit)
            assertTrue(abs(next - scale) <= .10, "$it scale $scale -> $next")
            if (closed) assertTrue(next <= scale + 1e-8) else assertTrue(next >= scale - 1e-8)
            lowest = minOf(lowest, next)
            clock += next * .05
            if (closed) assertTrue(clock <= stop)
            scale = next
        }
        assertTrue(lowest in 0.08..0.16)
        assertEquals(1.0, scale)
        assertTrue(clock > stop + .5)
    }

    @Test fun unpoweredGateStopsExactlyThenReleasesFromRest() {
        val path = path()
        val brake = DoorApproach()
        var clock = .0
        var scale = 1.0
        val stop = .9762
        repeat(90) {
            val limit = ((stop - clock) * 20).coerceIn(.0, 1.0)
            scale = brake.advance(path, path.sampleAt(clock), stop, scale, limit)
            assertTrue(scale in .0..limit)
            clock += scale * .05
        }
        assertEquals(stop, clock, 1e-9)
        assertEquals(.0, scale)
        // The last sync may still advertise the stop on the first open tick.
        val opening = brake.advance(path, path.sampleAt(clock), clock, scale, 1.0)
        assertTrue(opening > .0 && opening < .04)
        assertEquals(.0, brake.advance(path, path.sampleAt(clock), null, opening, .0))
    }

    @Test fun noAnticipationAcrossLaunchOrApertureAndNoStaleBrakingAfterTransfer() {
        val brake = DoorApproach()
        for (path in listOf(path(air = 3), path(portal = 2))) {
            assertEquals(1.0, brake.advance(path, path.sampleAt(.0), .41, 1.0, 1.0))
        }
        val path = path()
        assertTrue(brake.advance(path, path.sampleAt(.0), .41, 1.0, 1.0) < .6)
        brake.reset()
        assertEquals(1.0, brake.advance(path, path.sampleAt(.0), null, 1.0, 1.0))
        assertEquals(.017, brake.advance(path, path.sampleAt(.0), null, 1.0, .017))
        assertEquals(.25, brake.advance(path, path.sampleAt(.0), null, .0, 1.0))
    }
}
