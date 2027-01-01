package net.omori_sunny.create_waterparked.client

import net.minecraft.client.Camera
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.RenderBlockScreenEffectEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.client.event.ViewportEvent
import net.omori_sunny.create_waterparked.client.portal.PortalViews
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform
import net.omori_sunny.create_waterparked.network.SlideReplayFrame
import java.lang.ref.WeakReference
import java.util.UUID
import kotlin.math.abs

/** The same eight corner tests as ScreenEffectRenderer, at the eye that is
 * actually on screen. Each coordinate is independent, even at a block edge. */
internal fun replayEyeSamplesBlock(eye: Vec3, width: Float, scale: Float, block: BlockPos): Boolean {
    val side = (.5f * width * .8f).toDouble()
    val height = (.05f * scale).toDouble()
    fun touches(at: Double, reach: Double, cell: Int) =
        Mth.floor(at - reach) == cell || Mth.floor(at + reach) == cell
    return touches(eye.x, side, block.x) && touches(eye.y, height, block.y) && touches(eye.z, side, block.z)
}

// The vanilla remote player normally chases even a teleport over three ticks.
// Require the eye itself to have arrived near the network destination first.
internal fun replayProxyCrossed(eye: Vec3, current: Vec3, target: Vec3) =
    current.distanceToSqr(target) > 16.0 * 16.0 && eye.distanceToSqr(target) <= 6.0 * 6.0

internal fun interpolateReplayEye(start: SlideReplayFrame, end: SlideReplayFrame, t: Float) = end.copy(
    eye = start.eye.lerp(end.eye, t.toDouble()),
    carrier = start.carrier?.between(end.carrier, t.toDouble()),
    yaw = Mth.rotLerp(t, start.yaw, end.yaw),
    pitch = Mth.lerp(t, start.pitch, end.pitch),
    roll = Mth.rotLerp(t, start.roll, end.roll),
    fov = if (start.fov > 0 && end.fov > 0) Mth.lerp(t, start.fov, end.fov) else end.fov
)

/** Streaming fallback while the timeline is loading or unavailable. */
internal class ReplayEye {
    private val frames = ArrayDeque<SlideReplayFrame>()
    private var hold = 300
    private val delay = 40

    fun accept(frame: SlideReplayFrame) {
        if (!frame.active || !frame.valid()) {
            frames.clear()
            hold = 300
            return
        }
        val prev = frames.lastOrNull()
        val dt = if (prev != null && frame.rider == prev.rider) frame.ms - prev.ms else 0
        if (prev == null || dt !in 1..165 || frame.eye.distanceToSqr(prev.eye) >= 64.0) frames.clear()
        frames.addLast(frame)
        while (frames.size > 2 && frames[1].ms <= frame.ms - delay) frames.removeFirst()
        // A slow shader frame can span several seconds. Allow two ticks of
        // jitter, bounded even if a recording never supplies a release.
        // A second copy of the same frame may correct its packet timestamp.
        // It gives no new evidence about the interval between rendered frames.
        hold = when {
            frame.fov <= 0 -> 300
            dt in 150..4000 -> minOf(4000, dt * 2 + 100)
            hold > 300 && dt in 1..149 && prev?.copy(ms = frame.ms) == frame -> hold
            else -> 300
        }
    }

    fun sample(
        id: UUID, timestamp: Int, index: ReplayEyeTimeline? = null,
        portals: (() -> List<PortalTransform>)? = null
    ): SlideReplayFrame? {
        if (index != null && index.covers(timestamp)) return index.sample(id, timestamp, portals)
        val end = frames.lastOrNull() ?: return null
        if (id != end.rider || timestamp < 0 || timestamp - end.ms !in -15..hold) return null
        // Keep a fixed playback delay. Using the latest packet interval as
        // the delay would make the eye jump on every change of frame rate.
        val at = timestamp - delay
        val i = frames.indexOfFirst { it.ms > at }
        if (i < 0) return end
        if (i == 0) return frames.first()
        val a = frames[i - 1]
        val b = frames[i]
        return interpolateReplayEye(a, b, (at - a.ms).toFloat() / (b.ms - a.ms))
    }
}

/** The recorder's public duration is the last packet time, which may be old
 * while the render thread is busy. Re-anchor after each save and pause. */
internal class ReplayCaptureClock {
    private var savedAt = 0L
    private var stamp = -1

    fun reset() { stamp = -1 }
    fun due(now: Long) = stamp < 0 || now - savedAt >= 15
    fun estimate(last: Int, now: Long): Int {
        if (stamp < 0 || stamp > last || now < savedAt) return last
        return (stamp + (now - savedAt)).coerceIn(last.toLong(), Int.MAX_VALUE.toLong()).toInt()
    }

    fun saved(at: Long, ms: Int) {
        savedAt = at
        stamp = ms
    }
}

internal object SlideReplay {
    private var track = ReplayEye()
    private var reader: ReplayEyeReader? = null
    private var current: SlideReplayFrame? = null
    private val clock = ReplayCaptureClock()
    private var listener: WeakReference<Any>? = null
    private var last: SlideReplayFrame? = null
    private var fovEvent: ViewportEvent.ComputeFov? = null

    fun clear() {
        track = ReplayEye()
        current = null
        ReplayCarrierPose.clear()
        releaseClosedReader()
        clock.reset()
        last = null
        listener = null
        fovEvent = null
    }

    // Read it in RenderFrameEvent.Post, after other listeners (such as the
    // optional show camera) have applied the final world projection.
    fun rememberFov(event: ViewportEvent.ComputeFov) { fovEvent = event }

    fun capture(@Suppress("UNUSED_PARAMETER") event: RenderFrameEvent.Post) {
        current = null
        ReplayCarrierPose.clear()
        releaseClosedReader()
        val fov = fovEvent?.fov?.toFloat()?.takeIf { it in 1f..179f } ?: 0f
        fovEvent = null
        val sliding = SlideClientSession.isSliding()
        val previous = last
        if (!sliding && previous == null) return
        val mc = Minecraft.getInstance()
        if (mc.isPaused) {
            clock.reset()
            return
        }
        val player = mc.player
        val camera = mc.gameRenderer.mainCamera
        val viewing = sliding && player != null && camera.entity === player &&
            !camera.isDetached && mc.options.cameraType.isFirstPerson
        if (!viewing && previous == null) return
        val now = System.nanoTime() / 1_000_000L
        if (viewing && !clock.due(now)) return
        val recorder = ReplayBridge.recorder()
        if (recorder == null || recorder !== listener?.get()) {
            last = null
            clock.reset()
            listener = recorder?.let { WeakReference(it) }
            if (recorder == null || !viewing) return
        }
        val duration = ReplayBridge.duration(recorder)
        if (duration < 0) return
        val ms = clock.estimate(duration, now)
        if (!viewing) {
            previous?.let { ReplayBridge.save(recorder, it.copy(ms = ms, active = false, carrier = null)) }
            last = null
            clock.reset()
            return
        }

        val frame = SlideReplayFrame(player!!.uuid, ms, camera.position, camera.yRot, camera.xRot, camera.roll, fov,
            carrier = ReplayCarrierPose.capture(camera.partialTickTime))
        if (!frame.valid()) return
        ReplayBridge.save(recorder, frame)
        val written = ReplayBridge.duration(recorder)
        if (written < 0) return
        // A resumed recorder or the first frame may have had no recent packet.
        // Correct that sample in-place on the timeline without reading private fields.
        last = if (abs(written - ms) > 15)
            frame.copy(ms = written).also { ReplayBridge.save(recorder, it) } else frame
        clock.saved(System.nanoTime() / 1_000_000L, ReplayBridge.duration(recorder))
    }

    // Seeking can restore the vanilla player before any custom packets are
    // delivered. Either the first spectator frame or the first packet may
    // start the index. Both must share one reader for this replay.
    private fun recording(playback: Any): ReplayEyeReader {
        val previous = reader
        if (previous != null && previous.owner === playback) return previous
        previous?.cancel()
        track = ReplayEye()
        return ReplayEyeReader(playback).also { reader = it }
    }

    fun receive(frame: SlideReplayFrame) {
        if (!SlideClientSession.isReplayView()) return
        recording(ReplayBridge.playback() ?: return)
        track.accept(frame)
        if (!frame.active || !frame.valid()) return
        alignProxy(frame)
    }

    private fun alignProxy(frame: SlideReplayFrame) {
        val mc = Minecraft.getInstance()
        val rider = mc.cameraEntity as? net.minecraft.client.player.RemotePlayer ?: return
        if (rider.uuid != frame.rider) return
        val target = Vec3(rider.lerpTargetX(), rider.lerpTargetY(), rider.lerpTargetZ())
        if (!replayProxyCrossed(frame.eye, rider.position(), target)) return
        val yaw = rider.lerpTargetYRot()
        val pitch = rider.lerpTargetXRot()
        rider.lerpTo(target.x, target.y, target.z, yaw, pitch, 0)
        rider.moveTo(target.x, target.y, target.z, yaw, pitch)
        rider.setOldPosAndRot()
    }

    private fun releaseClosedReader() {
        val replay = reader ?: return
        if (replay.owner !== ReplayBridge.playback()) {
            replay.cancel()
            reader = null
            track = ReplayEye()
        }
    }

    /** Camera.setup posts ComputeCameraAngles before positioning the eye.
     * Latch one replay timestamp for all components of that projection. */
    fun select(camera: Camera): SlideReplayFrame? {
        current = null
        ReplayCarrierPose.clear()
        val subject = subject(camera) ?: return null
        val playback = ReplayBridge.playback() ?: return null
        val index = recording(playback).timeline
        val timestamp = ReplayBridge.timestamp(playback)
        val frame = track.sample(subject, timestamp, index, PortalViews::current) ?: return null
        current = frame
        alignProxy(frame)
        frame.carrier?.let { ReplayCarrierPose.bind(it, camera.partialTickTime) }
        return frame
    }

    private fun subject(camera: Camera): UUID? {
        val mc = Minecraft.getInstance()
        val subject = mc.cameraEntity ?: return null
        if (subject === mc.player || camera.entity !== subject || camera.isDetached ||
            !mc.options.cameraType.isFirstPerson || !SlideClientSession.isReplayView()) return null
        return subject.uuid
    }

    fun view(camera: Camera) = current?.takeIf { it.rider == subject(camera) }

    fun blockOverlay(event: RenderBlockScreenEffectEvent) {
        if (event.overlayType != RenderBlockScreenEffectEvent.OverlayType.BLOCK || current == null) return
        val camera = Minecraft.getInstance().gameRenderer.mainCamera
        val frame = view(camera) ?: return
        val rider = camera.entity as? net.minecraft.world.entity.player.Player ?: return
        // A replay can lerp its proxy player through an entire building
        // after a portal cut. Only accept overlays at the recorded eye.
        if (!replayEyeSamplesBlock(frame.eye, rider.bbWidth, rider.scale, event.blockPos))
            event.isCanceled = true
    }

    @JvmStatic fun hasRecordedEye() = current != null && view(Minecraft.getInstance().gameRenderer.mainCamera) != null
}
