package net.omori_sunny.create_waterparked.client

import dev.ryanhcode.sable.companion.math.Pose3d
import io.netty.buffer.Unpooled
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalAccess
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalFrame
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform
import net.omori_sunny.create_waterparked.network.ReplayCarrier
import org.joml.Quaterniond
import org.joml.Vector3d
import net.minecraft.core.BlockPos
import net.minecraft.core.RegistryAccess
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.network.connection.ConnectionType
import net.omori_sunny.create_waterparked.network.SlideReplayFrame
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.UUID
import kotlin.math.abs

class ReplayEyeTest {
    @Test fun portalCutDoesNotDrawBlocksAlongTheProxyPlayersInterpolatedPath() {
        val exit = Vec3(-1319.511, 100.795, 390.299)
        assertFalse(replayEyeSamplesBlock(exit, .6f, 1f, BlockPos(-1473, 56, 394)))
        assertFalse(replayEyeSamplesBlock(exit, .6f, 1f, BlockPos(-1422, 71, 392)))
        assertFalse(replayEyeSamplesBlock(exit, .6f, 1f, BlockPos(-1388, 81, 391)))
        assertTrue(replayEyeSamplesBlock(exit, .6f, 1f, BlockPos(-1320, 100, 390)))
    }

    @Test fun realBlockOverlayStillWorksAtNegativeCoordinatesAndScaledEyeEdges() {
        val eye = Vec3(-.1, 1.08, -2.98)
        assertTrue(replayEyeSamplesBlock(eye, .6f, 1f, BlockPos(-1, 1, -3)))
        assertTrue(replayEyeSamplesBlock(eye, .6f, 1f, BlockPos(0, 1, -4)))
        assertFalse(replayEyeSamplesBlock(eye, .6f, 1f, BlockPos(0, 0, -4)))
        assertTrue(replayEyeSamplesBlock(eye, 1.2f, 2f, BlockPos(0, 0, -4)))
        assertFalse(replayEyeSamplesBlock(eye, .2f, 1f, BlockPos(0, 1, -3)))
    }

    private val rider = UUID(12L, 45L)
    private val start = SlideReplayFrame(rider, 1200, Vec3(1.0, 2.0, 3.0), 179f, 2f, -179f, 70f)
    private val next = start.copy(ms = 1240, eye = Vec3(3.0, 4.0, 5.0), yaw = -179f,
        pitch = 10f, roll = 179f, fov = 82f)
    private val track = ReplayEye()

    private fun recording(vararg packets: Pair<Int, SlideReplayFrame>, legacy: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        val data = DataOutputStream(out)
        val buf = RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE)
        try {
            for ((time, frame) in packets) {
                buf.clear()
                buf.writeVarInt(0x19)
                buf.writeResourceLocation(SlideReplayFrame.TYPE.id)
                SlideReplayFrame.CODEC.encode(buf, frame)
                if (legacy) buf.writerIndex(buf.writerIndex() - 5)
                data.writeInt(time)
                data.writeInt(buf.readableBytes())
                buf.readBytes(out, buf.readableBytes())
            }
        } finally {
            buf.release()
        }
        return out.toByteArray()
    }

    @Test fun croppedReplayUsesTheEditedEnvelopeAndIgnoresPreroll() {
        val shift = 338_013
        val a = start.copy(ms = 10_338 + shift - 15)
        val b = next.copy(ms = 10_378 + shift)
        val timeline = ReplayEyeTimeline.read(recording(
            0 to start, 0 to next, 0 to next.copy(active = false), 10_338 to a,
            10_378 to b, 10_389 to b.copy(ms = b.ms + 11, active = false)
        ).inputStream())
        assertNull(timeline.sample(rider, 0))
        assertNull(timeline.sample(rider, 10_337))
        val middle = requireNotNull(timeline.sample(rider, 10_358))
        assertEquals(Vec3(2.0, 3.0, 4.0), middle.eye)
        assertEquals(180f, abs(middle.yaw))
        assertEquals(180f, abs(middle.roll))
        assertEquals(6f, middle.pitch)
        assertEquals(76f, middle.fov)
        assertEquals(b, timeline.sample(rider, 10_388))
        assertNull(timeline.sample(rider, 10_389))
        assertNull(timeline.sample(UUID(12L, 46L), 10_358))
        // Pause, scrub back, then seek forward into the same interval.
        assertEquals(a, timeline.sample(rider, 10_338))
        assertEquals(middle, timeline.sample(rider, 10_358))
        assertEquals(middle, timeline.sample(rider, 10_358))
    }

    @Test fun editsEvenBetweenNearbyEyesAreCutsAndPortalSpaceIsNeverBlended() {
        val edited = next.copy(ms = next.ms + 8000)
        val portal = start.copy(ms = edited.ms + 20, eye = start.eye.add(110.0, .0, 30.0))
        val timeline = ReplayEyeTimeline.read(recording(
            30 to start, 70 to edited, 90 to portal, 200 to portal.copy(ms = portal.ms + 110, active = false)
        ).inputStream())
        assertEquals(start, timeline.sample(rider, 69))
        assertEquals(edited, timeline.sample(rider, 89))
        assertEquals(portal, timeline.sample(rider, 90))
        assertNull(timeline.sample(rider, 200))
    }

    @Test fun legacyTimelineSkipsUnrelatedPacketsAndBoundsTruncatedRecordings() {
        val wrongChannel = recording(5 to start).also { it[10] = 0 }
        val badLength = byteArrayOf(0, 0, 0, 42, 0x7f, -1, -1, -1)
        val bytes = wrongChannel + recording(20 to start, 60 to next, legacy = true) + badLength
        val timeline = ReplayEyeTimeline.read(bytes.inputStream())
        assertNull(timeline.sample(rider, 5))
        assertEquals(0f, timeline.sample(rider, 40)?.fov)
        assertEquals(Vec3(2.0, 3.0, 4.0), timeline.sample(rider, 40)?.eye)
        assertNull(timeline.sample(rider, 361))
        assertNull(ReplayEyeTimeline.read(bytes.inputStream()) { true }.sample(rider, 40))
    }

    @Test fun unevenPacketSpacingUsesAStableStreamingClock() {
        for (ms in listOf(0, 20, 40, 55, 80, 104, 129, 163)) {
            track.accept(start.copy(ms = ms, eye = Vec3(ms.toDouble(), .0, .0).scale(.02)))
            val sample = requireNotNull(track.sample(rider, ms))
            assertEquals(maxOf(0, ms - 40) * .02, sample.eye.x, 1e-6)
        }
    }

    @Test fun unsupportedAndCappedFilesFallBackOnlyOutsideTheIndex() {
        val missing = ReplayEyeTimeline.read(byteArrayOf().inputStream())
        val prefix = recording(1200 to start, 1240 to next.copy(active = false))
        val tooLarge = byteArrayOf(0, 0, 5, 0, 0x7f, -1, -1, -1)
        val partial = ReplayEyeTimeline.read((prefix + tooLarge).inputStream())
        val complete = ReplayEyeTimeline.read(prefix.inputStream())
        track.accept(next)
        assertEquals(next, track.sample(rider, 1250, missing))
        assertEquals(next, track.sample(rider, 1250, partial))
        assertNull(track.sample(rider, 1240, partial))
        assertNull(track.sample(rider, 1250, complete))
        val other = UUID(12L, 46L)
        track.accept(next.copy(rider = other, ms = 1210))
        assertNull(track.sample(other, 1210, partial))
        assertNull(track.sample(other, 1210, complete))
    }

    @Test fun lensAndAnglesUseTheSameInterval() {
        track.accept(start)
        track.accept(next)
        val sample = requireNotNull(track.sample(rider, 1260))
        assertEquals(Vec3(2.0, 3.0, 4.0), sample.eye)
        assertEquals(180f, abs(sample.yaw))
        assertEquals(180f, abs(sample.roll))
        assertEquals(6f, sample.pitch)
        assertEquals(76f, sample.fov)
        assertEquals(sample, track.sample(rider, 1260))
        assertEquals(next, track.sample(rider, 1500))
        assertNull(track.sample(UUID(12L, 46L), 1260))
        assertNull(track.sample(rider, 1100))
        assertNull(track.sample(rider, 1541))
    }

    @Test fun neverDrawAnIntervalThroughAPortalOrSeek() {
        track.accept(start)
        val portal = next.copy(eye = next.eye.add(160.0, 45.0, 0.0))
        track.accept(portal)
        assertEquals(portal, track.sample(rider, 1241))
        track.accept(start)
        assertEquals(start, track.sample(rider, 1200))
        track.accept(start.copy(ms = 1201, active = false))
        assertNull(track.sample(rider, 1201))
        track.accept(next)
        assertEquals(next, track.sample(rider, 1241))
    }

    @Test fun slowFrameIsHeldOnlyUntilReleaseOrTimeout() {
        track.accept(start)
        track.accept(next.copy(ms = 2010))
        assertEquals(next.eye, track.sample(rider, 3150)?.eye)
        assertNull(track.sample(rider, 4300))
        track.accept(next.copy(ms = 3170, active = false))
        assertNull(track.sample(rider, 3171))
        track.accept(start.copy(fov = 0f))
        track.accept(next.copy(ms = 2010, fov = 0f))
        assertNull(track.sample(rider, 2400))
    }

    @Test fun verySlowShaderFramesDoNotDropBackToTheVanillaEye() {
        track.accept(start)
        val slow = next.copy(ms = start.ms + 3135)
        track.accept(slow)
        assertEquals(slow, track.sample(rider, slow.ms + 3050))
        assertNull(track.sample(rider, slow.ms + 4001))
        track.accept(slow.copy(ms = slow.ms + 3200, active = false))
        assertNull(track.sample(rider, slow.ms + 3201))
        track.accept(slow)
        track.accept(start) // a reverse seek restores the short timeout
        assertNull(track.sample(rider, start.ms + 301))
    }

    @Test fun retimestampedSlowFramesRetainTheirObservedCadence() {
        track.accept(start)
        val slow = next.copy(ms = start.ms + 905)
        track.accept(slow)
        assertEquals(slow, track.sample(rider, slow.ms + 1859))
        val timed = slow.copy(ms = slow.ms + 18)
        track.accept(timed)
        assertEquals(timed.eye, track.sample(rider, timed.ms + 1428)?.eye)
        assertNull(track.sample(rider, timed.ms + 1911))
        // A genuinely new frame at normal speed ends the extended hold.
        val moved = timed.copy(ms = timed.ms + 33, yaw = timed.yaw + 1)
        track.accept(moved)
        assertNull(track.sample(rider, moved.ms + 301))
    }

    @Test fun malformedFramesCannotOverrideCamera() {
        for (invalid in listOf(start.copy(eye = Vec3(Double.NaN, .0, .0)), start.copy(pitch = 91f),
            start.copy(ms = -1), start.copy(roll = Float.POSITIVE_INFINITY), start.copy(yaw = Float.NaN),
            start.copy(fov = -4f), start.copy(fov = Float.NaN), start.copy(fov = 180f))) {
            track.accept(start)
            track.accept(invalid)
            assertNull(track.sample(rider, 1210))
        }
    }

    @Test fun roundTripsAndReadsLegacyFrames() {
        val buf = RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE)
        try {
            for (frame in listOf(start, next, next.copy(active = false))) {
                SlideReplayFrame.CODEC.encode(buf, frame)
                assertEquals(frame, SlideReplayFrame.CODEC.decode(buf))
                assertFalse(buf.isReadable)
            }
            SlideReplayFrame.CODEC.encode(buf, start)
            buf.writerIndex(buf.writerIndex() - 5)
            assertEquals(start.copy(fov = 0f), SlideReplayFrame.CODEC.decode(buf))
            assertFalse(buf.isReadable)
        } finally {
            buf.release()
        }
    }

    @Test fun slowClientClockReanchorsAfterSavePauseAndNewRecording() {
        val clock = ReplayCaptureClock()
        assertTrue(clock.due(0L))
        clock.saved(7900L, 1400)
        assertFalse(clock.due(7914L))
        assertTrue(clock.due(7915L))
        assertEquals(2800, clock.estimate(1410, 9300L))
        assertEquals(2850, clock.estimate(2850, 9300L))
        assertEquals(12, clock.estimate(12, 9300L))
        clock.reset()
        assertEquals(1450, clock.estimate(1450, 59000L))
    }

    private val entry = PortalFrame(Vec3.ZERO, Vec3(1.0, .0, .0), Vec3(.0, 1.0, .0), Vec3(.0, .0, 1.0), 2.0)
    private val exit = PortalFrame(Vec3(100.0, 10.0, .0), entry.normal, entry.up, entry.lateral.reverse(), 2.0)

    @Test fun portalReplayAdvancesThroughTheActualPlaneAndRotatesTheLens() {
        val portal = PortalTransform(entry, exit)
        val a = start.copy(eye = Vec3(.125, .25, -.15), yaw = 0f, pitch = -8f, roll = -3f)
        val b = a.copy(ms = a.ms + 20, eye = portal.point(a.eye.add(.0, .0, .6)), yaw = 90f, fov = 80f)
        val timeline = ReplayEyeTimeline.read(recording(30 to a, 50 to b).inputStream())
        for (ms in 1..19) {
            val eye = requireNotNull(timeline.sample(rider, 30 + ms) { listOf(portal) })
            val p = a.eye.add(.0, .0, .03*ms)
            val after = ms >= 5
            assertEquals(.0, eye.eye.distanceTo(if (after) portal.point(p) else p), 1e-8)
            assertEquals(if (after) 90f else 0f, eye.yaw, 1e-4f)
            assertEquals(a.pitch, eye.pitch, 1e-4f)
            assertEquals(a.roll, eye.roll, 1e-4f)
            assertEquals(70f + ms * .5f, eye.fov, 1e-5f)
        }
        assertEquals(a, timeline.sample(rider, 49))
        assertEquals(b, timeline.sample(rider, 50) { error("Exact samples need no portal search") })
    }

    @Test fun directSpectatorSeekKeepsTheRecordedPitchThroughAPortalWithoutLiveEyePackets() {
        val portal = PortalTransform(entry, exit)
        val a = start.copy(ms = 12886, eye = Vec3(.125, .25, -.15), yaw = 0f, pitch = 10.064f, roll = 0f)
        val b = a.copy(ms = 12903, eye = portal.point(a.eye.add(.0, .0, .6)), yaw = 90f)
        val index = ReplayEyeTimeline.read(recording(
            a.ms to a, b.ms to b, 13100 to b.copy(ms = 13100, active = false)
        ).inputStream())
        // A camera selected by a seek can precede the first callback, or
        // the stream can still be supplying the old position and angles.
        for (stale in listOf(false, true)) {
            if (stale) track.accept(a.copy(pitch = 39.375f))
            for (time in listOf(12899, 12886, 12890, 12891, 12903, 12888, 12899)) {
                val eye = requireNotNull(track.sample(rider, time, index) { listOf(portal) })
                assertEquals(a.pitch, eye.pitch, 1e-4f)
                assertEquals(if (time < 12891) a.yaw else b.yaw, eye.yaw, 1e-4f)
            }
            assertNull(track.sample(rider, 13100, index))
            assertNull(track.sample(UUID(7L, 9L), 12889, index))
        }
    }

    @Test fun slopingExitsKeepTheSameLineOfSightInThePortalImage() {
        for (run in listOf(3.0, 4.0)) {
            val down = Vec3(-run, -1.0, .0).normalize()
            val ramp = PortalFrame(exit.center, exit.lateral, down.cross(exit.lateral), down, 2.0)
            val portal = PortalTransform(entry, ramp)
            val slope = Math.toDegrees(kotlin.math.atan(1.0 / run)).toFloat()
            val a = start.copy(eye = Vec3(.0, .1, -.09), yaw = 0f, pitch = 2f, roll = 0f)
            val b = a.copy(ms = a.ms + 17, eye = portal.point(a.eye.add(.0, .0, .17)),
                yaw = 90f, pitch = a.pitch + slope)
            val index = ReplayEyeTimeline.read(recording(a.ms to a, b.ms to b).inputStream())
            // The exit looks down the ramp. A constant world-space pitch
            // would move the vanishing point by the entire slope in one frame.
            val expected = Vec3.directionFromRotation(a.pitch, a.yaw)
            for (ms in 0..17) {
                val frame = requireNotNull(track.sample(rider, a.ms + ms, index) { listOf(portal) })
                val view = Vec3.directionFromRotation(frame.pitch, frame.yaw)
                val relative = if (frame.eye.x > 50) portal.inverse().vector(view) else view
                assertEquals(.0, relative.distanceTo(expected), 3e-4)
                assertEquals(0f, frame.roll, 1e-4f)
            }
        }
    }

    @Test fun wrongDirectionOutsideTheApertureAndEditedCutsDoNotMatch() {
        val portal = PortalTransform(entry, exit, true, PortalAccess.BACKWARD)
        val a = start.copy(eye = Vec3(.0, .0, .25), yaw = 179f)
        val b = a.copy(ms = a.ms + 20, eye = portal.point(a.eye.add(.0, .0, -.5)), yaw = 89f)
        val at = requireNotNull(ReplayPortal.sample(a, b, 20, 14, listOf(portal)))
        assertEquals(89f, at.yaw, 1e-4f)
        assertEquals(.0, portal.point(Vec3(.0, .0, -.1)).distanceTo(at.eye), 1e-8)
        for (access in listOf(PortalAccess.FORWARD, PortalAccess.EXIT_BACKWARD)) {
            assertNull(ReplayPortal.sample(a, b, 20, 14, listOf(PortalTransform(entry, exit, true, access))))
        }
        val outside = a.eye.add(3.0, .0, .0)
        assertNull(ReplayPortal.sample(a.copy(eye = outside),
            b.copy(eye = portal.point(outside.add(.0, .0, -.5))), 20, 14, listOf(portal)))
        assertNull(ReplayPortal.sample(a, b.copy(ms = 1400), 20, 14, listOf(portal)))
        assertNull(ReplayPortal.sample(a, b.copy(active = false), 20, 14, listOf(portal)))
        assertNull(ReplayPortal.sample(a, b.copy(rider = UUID(0, 1)), 20, 14, listOf(portal)))
        assertNull(ReplayPortal.sample(a, b.copy(eye = b.eye.add(.0, .0, 9.0)), 20, 14, listOf(portal)))
    }

    @Test fun carrierAndEyeUseOneTimestampAcrossSeeksAndTakeTheShortArc() {
        val id = UUID(1, 2)
        val first = ReplayCarrier(id, Vec3.ZERO, Quaterniond().rotationY(Math.toRadians(179.0)))
        val last = ReplayCarrier(id, Vec3(1.0, 2.0, 3.0), Quaterniond().rotationY(Math.toRadians(-179.0)))
        val a = start.copy(carrier = first)
        val b = next.copy(carrier = last)
        val timeline = ReplayEyeTimeline.read(recording(0 to a, 40 to b, 80 to next.copy(ms = 1280)).inputStream())
        assertEquals(b, timeline.sample(rider, 40))
        assertNull(timeline.sample(rider, 60)?.carrier)
        val eye = requireNotNull(timeline.sample(rider, 20))
        val middle = requireNotNull(eye.carrier)
        assertEquals(Vec3(2.0, 3.0, 4.0), eye.eye)
        assertEquals(Vec3(.5, 1.0, 1.5), middle.center)
        assertEquals(1.0, abs(middle.rotation().y), 1e-6)
        assertEquals(a, timeline.sample(rider, 0))
        assertNull(first.between(last.copy(id = rider), .5))
        assertNull(first.between(last.copy(center = Vec3(.0, 90.0, .0)), .5))
        for (invalid in listOf(first.copy(w = Float.NaN), first.copy(x = 3f),
            first.copy(center = Vec3(Double.NaN, .0, .0)))) {
            val corrupt = ReplayEyeTimeline.read(recording(0 to a.copy(carrier = invalid), 40 to b).inputStream())
            assertNull(corrupt.sample(rider, 10))
            assertEquals(b, corrupt.sample(rider, 40))
        }
    }

    @Test fun carrierAlignmentRespectsScaleAndOffCentrePivotAndNeverWritesToSable() {
        val pose = Pose3d()
        pose.position().set(20.0, 30.0, 40.0)
        pose.rotationPoint().set(20481032.125, 119.0, 20481036.0)
        pose.scale().set(1.25, 1.0, 1.25)
        val pivot = Vector3d(20481032.5, 128.5, 20481032.5)
        val before = pose.transformPosition(pivot, Vector3d())
        val target = Vec3(before.x + 1.0, before.y, before.z + 1.125)
        val carrier = ReplayCarrier(UUID(1, 2), target, Quaterniond().rotationY(-.17))
        val bound = requireNotNull(ReplayCarrierPose.align(pose, pivot, carrier))
        assertNotSame(pose, bound)
        assertEquals(.0, bound.transformPosition(pivot, Vector3d()).distance(target.x, target.y, target.z), 1e-8)
        assertEquals(pose.scale(), bound.scale())
        assertEquals(pose.rotationPoint(), bound.rotationPoint())
        assertEquals(before, pose.transformPosition(pivot, Vector3d()))
        assertEquals(1.0, pose.orientation().w, 1e-8)
        assertNull(ReplayCarrierPose.align(pose, pivot, carrier.copy(center = target.add(20.0, .0, .0))))
        assertNull(ReplayCarrierPose.align(pose, pivot, ReplayCarrier(carrier.id, target, Quaterniond().rotationX(2.0))))
    }

    @Test fun trackedPlayerCanFollowTheExitButCannotSnapToTheEntranceOrARegularStep() {
        val before = Vec3(96.0, 71.0, 132.0)
        val after = Vec3(14.0, 83.8, .5)
        val eye = after.add(.5, 1.6, .0)
        assertTrue(replayProxyCrossed(eye, before, after))
        assertFalse(replayProxyCrossed(before, before, after))
        assertFalse(replayProxyCrossed(eye, after.add(3.0, .0, .0), after))
        assertFalse(replayProxyCrossed(eye, before, after.add(.0, 12.0, .0)))
    }
}
