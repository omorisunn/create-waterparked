package net.omori_sunny.create_waterparked.game.physics

import net.minecraft.world.phys.Vec3
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SlideDoorForecastTest {
    private val east = Vec3(1.0, .0, .0)

    private fun point(t: Double, x: Double, tube: Boolean = true, portal: Boolean = false): SlideSample {
        val p = east.scale(x)
        return SlideSample(t, p, p, east, Vec3(.0, 1.0, .0), 1.35f, 20.0, inTube = tube,
            passage = if (portal) SlidePassage(east, east) else null)
    }

    private fun ride(vararg samples: SlideSample) = SlideTrajectory(samples.toList(), SlideEndReason.EXITED, true)

    @Test fun fractionStartsAtTheCurrentSubtickAndRespectsTheHorizon() {
        val path = ride(point(.0, .0), point(.05, 1.0), point(.1, 2.0))
        val stop = path.stopBefore(.02, .07) { a, b ->
            assertEquals(.4, a.center.x, 1e-9)
            assertEquals(1.0, b.center.x, 1e-9)
            .5
        }
        assertEquals(.035, checkNotNull(stop), 1e-9)
        assertNull(path.stopBefore(.02, .03) { _, _ -> .5 })
        assertNull(path.stopBefore(.1, .2) { _, _ -> error("past the end") })
        assertNull(path.stopBefore(.05, .05) { _, _ -> error("empty window") })
        assertEquals(.05, checkNotNull(path.stopBefore(.05, .1) { _, _ -> .0 }), 1e-9)
    }

    @Test fun neverConsultTheImaginaryPathThroughAPortalOrFlight() {
        val path = ride(
            point(.0, .0), point(.05, 1.0), point(.05, 200.0, portal = true),
            point(.1, 201.0), point(.15, 202.0, tube = false), point(.2, 203.0, tube = false),
            point(.25, 204.0), point(.3, 205.0)
        )
        val seen = mutableListOf<Pair<Int, Int>>()
        val stop = path.stopBefore(.0, 1.0) { a, b ->
            seen += a.center.x.toInt() to b.center.x.toInt()
            if (a.center.x >= 204) .25 else 1.0
        }
        assertEquals(listOf(0 to 1, 200 to 201, 204 to 205), seen)
        assertEquals(.2625, checkNotNull(stop), 1e-9)
        assertNull(path.stopBefore(.05, .25) { a, b ->
            assertEquals(200.0, a.center.x)
            assertEquals(201.0, b.center.x)
            1.0
        })
    }
}
