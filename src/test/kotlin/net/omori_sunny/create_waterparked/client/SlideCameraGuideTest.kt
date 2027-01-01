package net.omori_sunny.create_waterparked.client

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.game.physics.SlideEndReason
import net.omori_sunny.create_waterparked.game.physics.SlidePassage
import net.omori_sunny.create_waterparked.game.physics.SlideSample
import net.omori_sunny.create_waterparked.game.physics.SlideTrajectory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class SlideCameraGuideTest {
    private val x = Vec3(1.0, .0, .0)
    private val y = Vec3(.0, 1.0, .0)
    private val z = Vec3(.0, .0, 1.0)

    private fun path(samples: List<SlideSample>) = SlideTrajectory(samples, SlideEndReason.EXITED, true)
    private fun sample(i: Int, center: Vec3, tangent: Vec3) =
        SlideSample(i * .05, center, center, tangent.normalize(), y, 2f, 20.0)

    @Test fun weavingRiderDoesNotSteerTheViewOnAStraight() {
        val samples = (0..80).map {
            val t = it * .55
            sample(it, z.scale(it.toDouble()), z.add(.19 * cos(t), .0, .0))
                .copy(center = Vec3(.35 * sin(t), -.8, it.toDouble()))
        }
        val track = path(samples)
        val guide = SlideCameraGuide(track)
        for (i in 0..320) {
            val at = track.sampleAt(i * .0125)
            assertTrue(abs(guide.direction(at, 1.0).x) < .018)
            val eye = guide.eyeAnchor(at, 1.0)
            assertTrue(abs(eye.x) < .13)
            assertEquals(at.sample.center.y, eye.y)
            assertEquals(at.sample.center.z, eye.z)
            assertEquals(at.sample.tangent, guide.direction(at, .0))
            assertEquals(at.sample.center, guide.eyeAnchor(at, .0))
        }
        assertEquals(samples, track.samples)
    }

    @Test fun fullWidthWeaveOnCarriageAndInclineDoesNotRockTheEye() {
        for (axis in listOf(x, z.scale(-1.0), Vec3(.42, -.6, -.35).normalize())) {
            val side = axis.cross(y).normalize()
            val down = axis.cross(side).normalize()
            val samples = (0..80).map { i ->
                val mid = axis.scale(i.toDouble())
                val phase = .42 * i
                sample(i, mid, axis.add(side.scale(.39 * cos(phase))))
                    .copy(center = mid.add(down.scale(.7)).add(side.scale(.85 * sin(phase))), radius = 1.58f)
            }
            val track = path(samples)
            val guide = SlideCameraGuide(track)
            for (i in 0..320) {
                val at = track.sampleAt(i * .0125)
                val eye = guide.eyeAnchor(at, 1.0)
                assertTrue(abs(eye.subtract(at.sample.tubeCenter).dot(side)) < .014)
                assertEquals(.0, eye.subtract(at.sample.position).dot(axis), 1e-7)
                assertEquals(.0, eye.subtract(at.sample.position).dot(down), 1e-7)
                assertEquals(1.0, guide.direction(at, 1.0).dot(axis), 1e-7)
                assertEquals(at.sample.position, guide.eyeAnchor(at, .0))
                val half = guide.eyeAnchor(at, .5)
                assertEquals(.0, half.distanceTo(eye.lerp(at.sample.position, .5)), 1e-7)
            }
        }
    }

    @Test fun ridingUpTheFacetsDoesNotBounceTheViewOrFlattenTheGrade() {
        for (axis in listOf(z, Vec3(.42, -.6, -.35).normalize())) {
            val side = axis.cross(y).normalize()
            val up = side.cross(axis)
            val samples = (0..112).map { i ->
                val mid = axis.scale(i * .7)
                val phase = .37 * i
                sample(i, mid, axis.add(side.scale(.25 * cos(phase))))
                    .copy(center = mid.add(up.scale(-.87 + .18 * cos(phase * 2)))
                        .add(side.scale(.75 * sin(phase))), radius = 1.58f)
            }
            val track = path(samples)
            val guide = SlideCameraGuide(track)
            for (i in 64..384) {
                val at = track.sampleAt(i * .0125)
                val eye = guide.eyeAnchor(at, 1.0)
                assertEquals(-.87, eye.subtract(at.sample.tubeCenter).dot(up), .012)
                assertEquals(.0, eye.subtract(at.sample.position).dot(axis), 1e-7)
                assertEquals(at.sample.position, guide.eyeAnchor(at, .0))
                val half = guide.eyeAnchor(at, .5)
                assertEquals(.0, half.distanceTo(eye.lerp(at.sample.position, .5)), 1e-7)
            }
        }
    }

    @Test fun aNewHeightBeyondThePortalDoesNotLiftTheApproach() {
        val before = (0..10).map { i ->
            sample(i, z.scale(i.toDouble()), z).copy(center = Vec3(.0, -.92, i.toDouble()))
        }
        val after = (10..28).map { i ->
            val mid = x.scale(i.toDouble()).add(.0, 120.0, .0)
            sample(i, mid, x).copy(center = mid.add(.0, -.32, .0),
                passage = if (i == 10) SlidePassage(z, x) else null)
        }
        val path = path(before + after)
        val guide = SlideCameraGuide(path)
        for (i in 0..112) {
            val at = path.sampleAt(i * .0125)
            assertEquals(at.sample.position, guide.eyeAnchor(at, 1.0))
        }
    }

    @Test fun heightFilterIsContinuousThroughTurningAndBankedApertures() {
        for (exitUp in listOf(y, y.scale(-1.0), Vec3(.0, .6, -.8))) {
            val entry = (0..20).map { i ->
                val mid = z.scale(i.toDouble())
                sample(i, mid, z).copy(center = mid.add(-.34, -.40 - .02 * i, .0))
            }
            val exit = (20..40).map { i ->
                val mid = x.scale(i.toDouble()).add(20000.0, 128.0, 13.0)
                val pos = mid.add(exitUp.scale(-.8 - .38 * sin(.25 * (i - 20)))).add(x.cross(exitUp).scale(.34))
                sample(i, mid, x).copy(center = pos, up = exitUp, radius = 1.7f,
                    passage = if (i == 20) SlidePassage(z, x) else null)
            }
            val path = path(entry + exit)
            val guide = SlideCameraGuide(path)
            val before = guide.eyeAnchor(SlideTrajectory.AtTime(entry.last(), 20), 1.0)
            val after = guide.eyeAnchor(path.sampleAt(1.0), 1.0)
            val rel = before.subtract(entry.last().tubeCenter)
            val mapped = exit.first().tubeCenter.add(exitUp.scale(rel.y)).add(x.cross(exitUp).scale(-rel.x))
            assertEquals(.0, after.distanceTo(mapped), 1e-8)
            assertEquals(.0, before.z - entry.last().center.z, 1e-9)
        }
    }

    @Test fun receivingTubeInANewPacketFadesInFromTheTrueLanding() {
        val samples = (0..32).map { i ->
            sample(i, x.scale(i.toDouble()), x.add(.0, -.1, -.2))
                .copy(center = Vec3(i.toDouble(), -.5 - .2 * sin(.5 * i), .95))
        }
        val path = path(samples)
        val landing = SlideCameraGuide(path, landing = true)
        val ordinary = SlideCameraGuide(path)
        val start = path.sampleAt(.0)
        assertEquals(start.sample.position, landing.eyeAnchor(start, 1.0))
        assertEquals(1.0, landing.direction(start, 1.0).dot(start.sample.tangent), 1e-8)
        val half = path.sampleAt(.1)
        assertEquals(.0, landing.eyeAnchor(half, 1.0)
            .distanceTo(half.sample.position.lerp(ordinary.eyeAnchor(half, 1.0), .5)), 1e-9)
        val settled = path.sampleAt(.2)
        assertEquals(ordinary.eyeAnchor(settled, 1.0), landing.eyeAnchor(settled, 1.0))
    }

    @Test fun boardingFadesOnlyTheEyeAndKeepsTheFirstHeading() {
        val path = path(List(20) { i ->
            sample(i, x.scale(i.toDouble()), x.add(.0, -.1, -.2))
                .copy(center = Vec3(i.toDouble(), -.5 - .2 * sin(.5 * i), .95))
        })
        val fresh = SlideCameraGuide(path, boarding = true)
        val updated = SlideCameraGuide(path)
        for ((time, weight) in listOf(.0 to .0, .1 to .5, .2 to 1.0, .5 to 1.0)) {
            val at = path.sampleAt(time)
            assertEquals(updated.direction(at, 1.0), fresh.direction(at, 1.0))
            val expected = at.sample.position.lerp(updated.eyeAnchor(at, 1.0), weight)
            assertEquals(.0, fresh.eyeAnchor(at, 1.0).distanceTo(expected), 1e-9)
        }
    }

    @Test fun noChordAcrossPortalAtTheSameTimestamp() {
        val a = (0..6).map { sample(it, z.scale(it.toDouble()), z) }
        val b = (6..12).map {
            sample(it, x.scale(20000.0 + it), x).copy(passage = if (it == 6) SlidePassage(z, x) else null)
        }
        val track = path(a + b)
        val guide = SlideCameraGuide(track)
        for (t in listOf(.0, .14, a.last().time - .0001, a.last().time, .31, .44, .60)) {
            val at = track.sampleAt(t)
            val forward = if (t < a.last().time) z else x
            assertEquals(1.0, guide.direction(at, 1.0).dot(forward), 1e-9)
            assertEquals(at.sample.center, guide.eyeAnchor(at, 1.0))
        }
    }

    @Test fun launchAndLandingKeepTheRealVelocityAndPosition() {
        val track = path((0..32).map {
            sample(it, x.scale(it.toDouble()), x.add(.0, .2, .2))
                .copy(inTube = it !in 10..21, center = Vec3(it.toDouble(), .0, .45))
        })
        val guide = SlideCameraGuide(track)
        for (i in 9..22) {
            val at = track.sampleAt(i * .05)
            assertEquals(1.0, guide.direction(at, 1.0).dot(at.sample.tangent), 1e-9)
            assertEquals(at.sample.center, guide.eyeAnchor(at, 1.0))
        }
    }

    @Test fun reversingRiderAndVerticalDropHaveFiniteAxes() {
        val samples = (0..9).map {
            val progress = minOf(it, 9 - it)
            sample(it, y.scale(progress.toDouble()), y.scale(if (it < 5) 1.0 else -1.0))
        }
        val track = path(samples)
        val guide = SlideCameraGuide(track)
        samples.forEach {
            val at = track.sampleAt(it.time)
            assertEquals(1.0, guide.direction(at, 1.0).dot(it.tangent), 1e-9)
            assertEquals(it.center, guide.eyeAnchor(at, 1.0))
        }
    }
}
