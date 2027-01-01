package net.omori_sunny.create_waterparked.client

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalFrame
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SlideCameraMotionTest {
    private val x = Vec3(1.0, .0, .0)
    private val y = Vec3(.0, 1.0, .0)
    private val z = Vec3(.0, .0, 1.0)

    private fun SlideCameraMotion.frame(
        t: Double, tangent: Vec3 = z, body: Vec3 = Vec3.ZERO, felt: Vec3 = y, inTube: Boolean = true
    ) = follow(t.toLong(), (t % 1.0).toFloat(), .9f, tangent, tangent, felt, body, body, 2f, inTube, .5)

    @Test fun responseUsesElapsedTimeAndIgnoresExtraPasses() {
        val turn = Vec3.directionFromRotation(12f, 25f)
        val bank = y.subtract(x.scale(.25))
        val reference = mutableListOf<Float>()
        for (fps in listOf(30, 60, 144)) {
            val camera = SlideCameraMotion(z, 0f, 0f)
            camera.frame(.0)
            repeat(fps / 2) {
                val t = (it + 1) * 20.0 / fps
                camera.frame(t, turn, felt = bank)
                val yaw = camera.yaw
                val roll = camera.roll
                camera.frame(t, turn, felt = bank)
                assertEquals(yaw, camera.yaw)
                assertEquals(roll, camera.roll)
            }
            val values = listOf(camera.yaw, camera.pitch, camera.roll)
            if (reference.isEmpty()) reference.addAll(values)
            values.forEachIndexed { i, value -> assertEquals(reference[i], value, .001f) }
            assertTrue(camera.yaw in 23f..25f)
            assertTrue(camera.pitch in 11f..12f)
            assertTrue(camera.roll > 5f)
            val roll = camera.roll
            camera.frame(11.0, turn, inTube = false)
            assertEquals(roll, camera.roll)
        }
    }

    @Test fun mouseRespondsWithoutWaitingForATick() {
        val camera = SlideCameraMotion(z, 0f, 0f)
        camera.frame(.0)
        camera.turn(18f, -12f)
        camera.frame(.0)
        assertEquals(18f, camera.yaw)
        assertEquals(-12f, camera.pitch)
        camera.frame(1.0)
        assertEquals(18f, camera.yaw)
        assertEquals(-12f, camera.pitch)
    }

    @Test fun attachedEyeDoesNotLagBehindARapidRiderOrLeakThroughANarrowing() {
        val camera = SlideCameraMotion(z, 0f, 0f)
        repeat(240) { i ->
            val tick = i / 6.0
            val body = z.scale(tick * 2.0)
            val eye = camera.frame(tick, body = body)
            assertEquals(body.z, eye.z, 1e-8)
        }
        val eye = camera.follow(40, 0f, .9f, z, z, y, Vec3.ZERO, Vec3.ZERO, .5f, true, 1.0)
        assertEquals(.36, eye.y, 1e-7)
    }

    @Test fun bankedPortalCarriesFreeLookAndHeadOffsetWithoutWorldInterpolation() {
        val a = PortalFrame(Vec3(-20000.0, 64.0, .0), x, y, z, 1.9)
        val b = PortalFrame(Vec3(18000.0, 32.0, 300.0), y, z, x, 1.9)
        val tx = PortalTransform(a, b)
        val camera = SlideCameraMotion(z, 0f, 0f)
        val from = camera.frame(.0, body = a.center)
        camera.turn(19f, -14f)
        val look = Vec3.directionFromRotation(camera.pitch, camera.yaw)
        camera.transport(tx)
        val through = camera.frame(.0, x, b.center)
        assertEquals(.0, through.distanceTo(tx.point(from)), 1e-8)
        assertEquals(.0, Vec3.directionFromRotation(camera.pitch, camera.yaw).distanceTo(tx.vector(look)), .0003)
        camera.transport(tx.inverse())
        val back = camera.frame(.0, z, a.center)
        assertEquals(.0, back.distanceTo(from), 1e-8)
        assertEquals(.0, Vec3.directionFromRotation(camera.pitch, camera.yaw).distanceTo(look), .0005)
    }

    @Test fun releasingOptionalCameraKeepsItsGazeEvenWithOnlyTheEyeAcross() {
        val turn = Vec3.directionFromRotation(24f, 57f)
        val a = PortalFrame(Vec3.ZERO, x, y, z, 1.9)
        val b = PortalFrame(Vec3(18000.0, 32.0, 300.0), y, z, x, 1.9)
        val tx = PortalTransform(a, b)
        val camera = SlideCameraMotion(z, -23f, 32f)
        camera.frame(.0)
        camera.frame(.5, turn)
        camera.aim(62f, -18f, 3f, tx)
        camera.frame(2.0, turn, inTube = false)
        val look = Vec3.directionFromRotation(-18f, 62f)
        assertEquals(.0, tx.vector(Vec3.directionFromRotation(camera.pitch, camera.yaw)).distanceTo(look), .0005)
        assertEquals(3f, camera.roll)
        camera.transport(tx)
        camera.frame(3.0, tx.vector(turn))
        assertEquals(62f, camera.yaw, .02f)
        assertEquals(-18f, camera.pitch, .02f)
        camera.turn(7f, -2f)
        assertEquals(69f, camera.yaw, .02f)
        assertEquals(-20f, camera.pitch, .02f)
        camera.aim(30f, -5f, -3f, null)
        camera.frame(4.0, tx.vector(turn))
        assertEquals(30f, camera.yaw)
        assertEquals(-5f, camera.pitch)
    }

    @Test fun thirdPersonDistanceRetractsImmediatelyThenReleasesGradually() {
        val boom = SlideCameraBoom()
        assertEquals(4.0, boom.distance(4.0, 4.0, 0, 0f))
        assertEquals(.5, boom.distance(4.0, .5, 0, .25f))
        val release = boom.distance(4.0, 4.0, 0, .5f)
        assertTrue(release in .51..3.99)
        assertEquals(release, boom.distance(4.0, 4.0, 0, .5f))
        assertEquals(.2, boom.distance(4.0, .2, 0, .75f))
        boom.clear()
        assertEquals(6.0, boom.distance(6.0, 6.0, 1, 0f))
    }

    @Test fun repeatedWireTicksPreserveFractionalProgress() {
        for (i in 1..100) {
            val elapsed = i / 10.0
            assertEquals(.0, slideClockError(elapsed.toInt(), elapsed))
        }
        assertEquals(-.5, slideClockError(8, 9.5))
        assertEquals(.5, slideClockError(8, 7.5))
    }

    @Test fun outOfOrderRenderPassesCannotAdvanceTheClockTwice() {
        val clock = SlideFrameClock()
        clock.step(100, .5f)
        assertEquals(.0, clock.step(100, .0f))
        assertEquals(.0, clock.step(100, .5f))
        assertEquals(.025, clock.step(101, .0f), 1e-12)
    }

    @Test fun riderClockCannotConsumeAGateStepOrSurgeOnABatchedSync() {
        for (scale in listOf(.03, .08, .2, .5, 1.0)) {
            for (drift in listOf(-4.8, -.85, -.17, .0, .16, .75, 4.8)) {
                val change = riderClockCorrection(drift, scale)
                assertTrue(change * drift >= 0)
                assertTrue(kotlin.math.abs(change) <= .12 * scale)
                assertTrue(scale + change > 0)
            }
        }
        assertEquals(.0, riderClockCorrection(4.0, .0))
        var drift = -.9
        repeat(36) { drift -= riderClockCorrection(drift, 1.0) }
        assertEquals(.0, drift, .01)
    }

    @Test fun syncCorrectionCannotReverseASlowRide() {
        assertEquals(-.25, slideCorrection(-2.0, 1.0))
        assertEquals(.25, slideCorrection(2.0, 1.0))
        assertEquals(.0, .03 + slideCorrection(-.6, .03))
        assertEquals(.0, .03 * 8 + slideCorrection(-.6, .03, 8))
    }
}
