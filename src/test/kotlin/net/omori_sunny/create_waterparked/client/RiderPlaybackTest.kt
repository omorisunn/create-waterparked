package net.omori_sunny.create_waterparked.client

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.game.physics.SlideEndReason
import net.omori_sunny.create_waterparked.game.physics.SlidePassage
import net.omori_sunny.create_waterparked.game.physics.SlideSample
import net.omori_sunny.create_waterparked.game.physics.SlideTrajectory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RiderPlaybackTest {
    private val x = Vec3(1.0,.0,.0)
    private val up = Vec3(.0,1.0,.0)
    private val none = Double.POSITIVE_INFINITY

    private fun path(origin: Double, speed: Double = 20.0, edit: (Int,SlideSample) -> SlideSample = { _,p -> p }) =
        SlideTrajectory((0..60).map { i ->
            val p = Vec3(origin+speed*i/20,.0,.0)
            edit(i,SlideSample(i/20.0,p,p,if (speed < 0) x.reverse() else x,up,1.5f,kotlin.math.abs(speed)))
        },SlideEndReason.EXITED,true)

    @Test fun integratedClockCannotRunPastTheNextCarrierUnderLoad() {
        var tick = .0
        for (confirmed in listOf(.0, 1.0, 2.0, 2.0, 6.0, 6.0, 7.0, 8.0)) {
            val next = RiderPlayback.localAdvance(tick, confirmed, 1.0)
            assertTrue(next >= tick && next in confirmed-1.0..confirmed)
            tick = next
        }
        // Multiple client catch-up frames while the server is still solving
        // the first point of a landing must not continue the old free flight.
        repeat(45) { tick = RiderPlayback.localAdvance(tick, 8.0, 1.0) }
        assertEquals(8.0, tick)
        assertEquals(.0, RiderPlayback.localAdvance(.0, .0, 1.0))
    }

    @Test fun integratedClockPreservesFractionalSpeedsAndRebuildOverlap() {
        var tick = .0
        for (i in 1..48) {
            val server = i * .125
            tick = RiderPlayback.localAdvance(tick, server, .125)
            assertEquals(server, tick)
        }
        assertEquals(6.0, RiderPlayback.localAdvance(tick, 6.0, .0))
        assertEquals(6.0, RiderPlayback.localAdvance(tick, 4.0, 1.0))
        assertEquals(7.0, RiderPlayback.localAdvance(tick, 8.0, 1.0))
        assertEquals(8.0, RiderPlayback.localAdvance(7.0, 8.0, 1.0))
    }

    @Test fun aLateSyncNeverReplaysOrSkipsSeveralTicksAtOnce() {
        for (drift in listOf(-26,-7,-6,8,15,28)) {
            val update = RiderPlayback.sync(40+drift,1.0,-1f,40.0,40.44,none)
            assertNull(update.anchor)
            var remaining = update.drift
            repeat(300) {
                val step = riderClockCorrection(remaining,1.0)
                assertTrue(1.0+step in .88..1.12)
                remaining -= step
            }
            assertEquals(.0,remaining,.01)
        }
    }

    @Test fun flowWaitPreservesTheRenderedFractionButAGateIsAuthoritative() {
        // A rebuild arrived at server tick 917 after the eye had shown 943.44.
        val paused = RiderPlayback.sync(917,.0,-1f,943.0,943.44,none)
        assertEquals(943.44,paused.anchor)
        assertEquals(none,paused.ceiling)
        val gate = RiderPlayback.sync(917,.0,917.75f,943.0,943.44,none)
        assertEquals(917.75,gate.anchor)
        assertEquals(917.75,gate.ceiling)
        val approaching = RiderPlayback.sync(915,.7,917.75f,916.0,916.42,none)
        assertNull(approaching.anchor)
        val wait = RiderPlayback.sync(916,.0,-1f,917.5,918.0,approaching.ceiling)
        assertEquals(917.75,wait.anchor)
        assertEquals(917.75,wait.ceiling)
    }

    @Test fun predictionCoastsOnlyAfterTheRegularSyncWindow() {
        var advanced = .0
        for (age in 0L..100L) {
            val rate = RiderPlayback.rate(1.0,age)
            if (age < 22) assertEquals(1.0,rate)
            assertEquals(rate*.5,RiderPlayback.rate(.5,age))
            assertTrue(rate in .0..1.0)
            advanced += rate
        }
        assertTrue(advanced in 25.99..26.0)
    }

    @Test fun anOverlappingPredictionContinuesAtTheSamePlaceInEitherDirection() {
        for (sign in listOf(1.0,-1.0)) {
            val original = path(.0,20.0*sign)
            val replacement = path(6.25*sign,18.0*sign)
            val shown = 14.44 / 20.0
            val ticks = checkNotNull(RiderPlayback.overlapTicks(original,replacement,shown))
            val before = original.sampleAt(shown).sample
            val after = replacement.sampleAt(ticks/20).sample
            assertEquals(before.center.x,after.center.x,1e-6)
            assertEquals(sign,after.tangent.x,1e-6)
        }
    }

    @Test fun crossingsFlightsAndChangedRoutesAreNeverSkipped() {
        val original = path(.0)
        fun carry(next: SlideTrajectory) = RiderPlayback.overlapTicks(original,next,.6)
        assertNull(carry(path(4.0,-20.0)))
        assertNull(carry(path(15.0)))
        assertNull(carry(path(4.0) { i,p -> if (i == 3) p.copy(inTube=false) else p }))
        assertNull(carry(path(4.0) { i,p -> if (i == 3) p.copy(center=p.center.add(up)) else p }))
        fun portal(i: Int,p: SlideSample) = if (i == 6) p.copy(passage=SlidePassage(x,x)) else p
        assertNull(carry(path(4.0,edit=::portal)))
        assertNull(RiderPlayback.overlapTicks(path(.0,edit=::portal),path(4.0),.6))
    }

    @Test fun aFlightShorterThanOneTickStillStartsANewLeg() {
        fun gap(path: SlideTrajectory, index: Int): SlideTrajectory {
            val samples = path.samples.toMutableList()
            val start = samples[index].time
            val takeoff = path.sampleAt(start+.01).sample.copy(inTube=false)
            val landing = path.sampleAt(start+.02).sample
            samples.addAll(index+1,listOf(takeoff,landing))
            return SlideTrajectory(samples,SlideEndReason.EXITED,true)
        }
        assertNull(RiderPlayback.overlapTicks(gap(path(.0),6),path(4.0),.6))
        assertNull(RiderPlayback.overlapTicks(path(.0),gap(path(4.0),2),.6))
    }
}
