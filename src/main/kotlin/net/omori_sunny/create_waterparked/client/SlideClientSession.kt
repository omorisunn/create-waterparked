package net.omori_sunny.create_waterparked.client

import com.simibubi.create.content.contraptions.AbstractContraptionEntity
import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.JOMLConversion
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.attachment.GrabBarHoldClient
import net.omori_sunny.create_waterparked.client.water.WaterFlowSimulation
import net.omori_sunny.create_waterparked.config.ModClientConfig
import net.omori_sunny.create_waterparked.game.physics.SlideEndReason
import net.omori_sunny.create_waterparked.game.physics.SlideSpace
import net.omori_sunny.create_waterparked.game.physics.SlideTrajectory
import net.omori_sunny.create_waterparked.game.physics.resolveSafeExitPose
import net.omori_sunny.create_waterparked.game.physics.slideFeetOffset
import net.omori_sunny.create_waterparked.game.physics.SLIDE_WALL_THICKNESS
import net.omori_sunny.create_waterparked.network.SlideCancelPayload
import net.omori_sunny.create_waterparked.network.SlideEndPayload
import net.omori_sunny.create_waterparked.network.SlideSegmentPayload
import net.omori_sunny.create_waterparked.network.SlideTrajectoryPayload
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.minecraft.util.Mth
import net.minecraft.world.entity.Pose
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.api.distmarker.Dist
import net.neoforged.api.distmarker.OnlyIn
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.network.PacketDistributor
import org.joml.Vector3d
import java.util.UUID
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.sqrt

@OnlyIn(Dist.CLIENT)
object SlideClientSession {

    private const val MAX_CAMERA_YAW_STEP = 6f
    private const val MAX_CAMERA_PITCH_STEP = 4f
    private const val MAX_CAMERA_ROLL_STEP = 4f

    data class CameraState(val pos: Vec3, val yaw: Float, val pitch: Float, val roll: Float)

    private class Active(
        val sessionId: Long,
        var trajectory: SlideTrajectory,
        var subLevelId: UUID?,
        var contraptionEntityId: Int?,
        val swimmingPose: Boolean,
        var startTick: Long
    ) {
        var hintTick = 0L
        var wasShiftDown = false
        var lastCancelSentTick = 0L
        var targetOffsetTicks = 0.0
        var timeOffsetTicks = 0.0
        var scaledTicks = 0.0
        var scale = 1.0
        var lastPacket = Minecraft.getInstance().level?.gameTime ?: startTick
        var startTrackYaw = 0f
        var startTrackPitch = 0f
        var freeLookYaw = 0f
        var freeLookPitch = 0f
        var lastEntityYaw = 0f
        var lastEntityPitch = 0f
        var lastCameraYaw = 0f
        var lastCameraPitch = 0f
        var lastTrackYaw: Float? = null
        var lastRoll: Float? = null
        var lastOffset: Vec3? = null
        var lastSmoothedTrackDelta: Float? = null
        var lastSmoothedTrackPitch: Float? = null
        var lastSmoothedRoll: Float? = null
        var thrownRollLock: Float? = null
        var lastFrameYaw: Float? = null
        var lastFramePitch: Float? = null
        var lastAppliedPos: Vec3? = null

        val originalNoGravity = Minecraft.getInstance().player?.isNoGravity ?: false
        val originalPose = if (swimmingPose) Pose.SWIMMING else Pose.STANDING
        val playerId = Minecraft.getInstance().player?.id
        val dimension = Minecraft.getInstance().level?.dimension()

        fun ready(level: Level): Boolean = level.dimension() == dimension &&
            (subLevelId == null || subLevel(level) != null) &&
            (contraptionEntityId == null || contraption(level)?.isRemoved == false)

        fun subLevel(level: Level): dev.ryanhcode.sable.sublevel.ClientSubLevel? {
            if (subLevelId == null) return null
            val container = SubLevelContainer.getContainer(level) ?: return null
            return container.getSubLevel(subLevelId) as? dev.ryanhcode.sable.sublevel.ClientSubLevel
        }

        fun contraption(level: Level): AbstractContraptionEntity? {
            val id = contraptionEntityId ?: return null
            return level.getEntity(id) as? AbstractContraptionEntity
        }
    }

    private var active: Active? = null
    private var latestSession = Long.MIN_VALUE

    @JvmStatic
    fun isReplayView(): Boolean {
        val mc = Minecraft.getInstance()
        val player = mc.player
        var replay = false
        val conn = mc.connection
        if (conn == null) {
            replay = player != null && mc.level != null
        } else if (conn.javaClass.name.startsWith("com.replaymod.replay.ReplayHandler")) {
            replay = true
        } else if (player?.javaClass?.name?.startsWith("com.replaymod") == true) {
            replay = true
        } else if (mc.level?.javaClass?.name?.startsWith("com.replaymod") == true) {
            replay = true
        }
        return replay
    }

    @JvmStatic
    fun isSliding(): Boolean = active != null

    // drop a dangling session so it cannot write into another context
    @JvmStatic
    fun resetActive() {
        val session = active
        active = null
        latestSession = Long.MIN_VALUE
        val player = Minecraft.getInstance().player
        if (session != null && player != null && player.id == session.playerId && !isReplayView()) {
            player.setNoGravity(session.originalNoGravity)
            player.pose = session.originalPose
            player.refreshDimensions()
        }
        SlideSableOrientation.clearAll()
    }

    // current playback speed from the velocity already applied by the tick
    @JvmStatic
    fun currentSpeedBlocksPerSecond(): Float {
        if (active == null) return 0f
        val player = Minecraft.getInstance().player ?: return 0f
        return (player.deltaMovement.length() * 20.0).toFloat()
    }

    @JvmStatic
    fun currentSpace(): SlideSpace {
        val session = active ?: return SlideSpace.Main
        session.contraptionEntityId?.let { return SlideSpace.Contraption(it) }
        return session.subLevelId?.let { SlideSpace.SubLevel(it) } ?: SlideSpace.Main
    }

    // true while the real collision box intersects a rendered water band
    @JvmStatic
    fun isOnWateredSegment(level: Level): Boolean {
        val session = active ?: return false
        val playerBox = Minecraft.getInstance().player?.boundingBox ?: return false

        val space = currentSpace()
        val localBox = if (space is SlideSpace.Main) playerBox else toLocalBox(level, session, playerBox)
        return (localBox != null && WaterFlowSimulation.intersectsWateredTubeBox(level, localBox, space)) ||
            WaterFlowSimulation.intersectsStreamBox(level, playerBox, 0.45)
    }

    private fun toLocalBox(
        level: Level,
        session: Active,
        worldBox: net.minecraft.world.phys.AABB
    ): net.minecraft.world.phys.AABB? {
        val pose = session.subLevel(level)?.logicalPose()
        val carrier = session.contraption(level)
        val corners = listOf(
            Vec3(worldBox.minX, worldBox.minY, worldBox.minZ),
            Vec3(worldBox.minX, worldBox.minY, worldBox.maxZ),
            Vec3(worldBox.minX, worldBox.maxY, worldBox.minZ),
            Vec3(worldBox.minX, worldBox.maxY, worldBox.maxZ),
            Vec3(worldBox.maxX, worldBox.minY, worldBox.minZ),
            Vec3(worldBox.maxX, worldBox.minY, worldBox.maxZ),
            Vec3(worldBox.maxX, worldBox.maxY, worldBox.minZ),
            Vec3(worldBox.maxX, worldBox.maxY, worldBox.maxZ)
        )
        val local = corners.map { corner ->
            if (carrier != null) return@map carrier.toLocalVector(corner, 1f)
            if (pose == null) return null
            val out = pose.transformPositionInverse(JOMLConversion.toJOML(corner), Vector3d())
            JOMLConversion.toMojang(out)
        }
        return net.minecraft.world.phys.AABB(
            local.minOf { it.x }, local.minOf { it.y }, local.minOf { it.z },
            local.maxOf { it.x }, local.maxOf { it.y }, local.maxOf { it.z }
        )
    }

    // per-frame camera state, lerped by partialTick like Sable
    @JvmStatic
    fun cameraState(partialTick: Float): CameraState? {
        val mc = Minecraft.getInstance()
        val level = mc.level ?: return null
        val player = mc.player ?: return null
        val session = active ?: return null
        if (isReplayView() || !session.ready(level) || player.id != session.playerId) return null
        val mouseDyaw = Mth.wrapDegrees(player.getYRot() - session.lastEntityYaw)
        val mouseDpitch = player.getXRot() - session.lastEntityPitch
        session.freeLookYaw += mouseDyaw
        session.freeLookPitch += mouseDpitch
        session.lastEntityYaw = player.getYRot()
        session.lastEntityPitch = player.getXRot()
        val nowTime = (session.scaledTicks + session.scale * partialTick + session.timeOffsetTicks) / 20.0
        val prevTime = max(0.0, nowTime - 1.0 / 20.0)
        val atNow = session.trajectory.sampleAt(nowTime)
        val atPrev = session.trajectory.sampleAt(prevTime)
        val worldPos = toWorldPos(level, session, atNow.sample.position)
        val basePos = worldPos.subtract(0.0, slideFeetOffset(session.swimmingPose), 0.0)
        val worldTanNow = toWorldNormal(level, session, atNow.sample.tangent)
        val worldTanPrev = toWorldNormal(level, session, atPrev.sample.tangent)
        val rawOffset = worldTanNow.subtract(worldTanPrev).scale(0.8)
        val offset = if (session.lastOffset == null) rawOffset
        else session.lastOffset!!.lerp(rawOffset, 0.25)
        session.lastOffset = offset
        val rawPos = basePos.add(0.0, player.getEyeHeight().toDouble(), 0.0).add(offset)
        val tubeCenter = toWorldPos(level, session, atNow.sample.tubeCenter)
        val inner = max(0.1, (atNow.sample.radius - SLIDE_WALL_THICKNESS).toDouble())
        val maxDist = inner - 0.04
        val rel = rawPos.subtract(tubeCenter)
        val axial = rel.dot(worldTanNow)
        val radial = rel.subtract(worldTanNow.scale(axial))
        val radialDist = radial.length()
        val pos = if (atNow.sample.inTube && radialDist > maxDist && radialDist > 1.0E-9) {
            val clamped = tubeCenter.add(radial.scale(maxDist / radialDist))
                .add(worldTanNow.scale(axial))
            val prevPos = session.lastAppliedPos
            if (prevPos == null) clamped else prevPos.lerp(clamped, 0.25)
        } else rawPos
        val rawYaw = yawOf(worldTanNow)
        val trackYaw = if (session.lastTrackYaw == null) rawYaw
        else session.lastTrackYaw!! + Mth.wrapDegrees(rawYaw - session.lastTrackYaw!!)
        session.lastTrackYaw = trackYaw
        val targetTrackDelta = trackYaw - session.startTrackYaw
        val prevTrackDelta = session.lastSmoothedTrackDelta
        val trackDelta = if (prevTrackDelta == null) targetTrackDelta
        else prevTrackDelta + Mth.wrapDegrees(targetTrackDelta - prevTrackDelta)
            .coerceIn(-MAX_CAMERA_YAW_STEP, MAX_CAMERA_YAW_STEP)
        session.lastSmoothedTrackDelta = trackDelta
        val yaw = session.freeLookYaw + trackDelta

        val targetTrackPitch = pitchOf(worldTanNow) - session.startTrackPitch
        val prevTrackPitch = session.lastSmoothedTrackPitch
        val trackPitch = if (prevTrackPitch == null) targetTrackPitch
        else prevTrackPitch + (targetTrackPitch - prevTrackPitch)
            .coerceIn(-MAX_CAMERA_PITCH_STEP, MAX_CAMERA_PITCH_STEP)
        session.lastSmoothedTrackPitch = trackPitch
        val pitch = (session.freeLookPitch + trackPitch).coerceIn(-90f, 90f)

        val atNext = session.trajectory.sampleAt(nowTime + 1.0 / 20.0)
        val vPrev = worldTanPrev.scale(atPrev.sample.speed)
        val vNext = toWorldNormal(level, session, atNext.sample.tangent).scale(atNext.sample.speed)
        val felt = vNext.subtract(vPrev).scale(10.0).add(0.0, 32.0, 0.0)
        val right = worldTanNow.cross(Vec3(0.0, 1.0, 0.0))
        val thrownNow = !atNow.sample.inTube
        val preThrownRoll = session.lastSmoothedRoll
        var roll: Float
        if (right.lengthSqr() < 1.0E-9) {
            val prev = session.lastRoll ?: 0f
            val eased = prev * 0.8f
            session.lastRoll = eased
            val targetRoll = eased.coerceIn(-30f, 30f)
            val prevSmoothedRoll = session.lastSmoothedRoll
            val smoothedRoll = if (prevSmoothedRoll == null) targetRoll
            else prevSmoothedRoll + Mth.wrapDegrees(targetRoll - prevSmoothedRoll)
                .coerceIn(-MAX_CAMERA_ROLL_STEP, MAX_CAMERA_ROLL_STEP)
            session.lastSmoothedRoll = smoothedRoll
            roll = smoothedRoll.coerceIn(-30f, 30f)
        } else {
            val rightN = right.normalize()
            val upCam = rightN.cross(worldTanNow).normalize()
            val perp = felt.subtract(worldTanNow.scale(felt.dot(worldTanNow)))
            val rawRoll = Math.toDegrees(Math.atan2(perp.dot(rightN), perp.dot(upCam))).toFloat()
            val prevRoll = session.lastRoll ?: 0f
            val unwrapped = prevRoll + Mth.wrapDegrees(rawRoll - prevRoll)
            session.lastRoll = unwrapped
            val targetRoll = unwrapped.coerceIn(-30f, 30f)
            val prevSmoothedRoll = session.lastSmoothedRoll ?: 0f
            val smoothedRoll = prevSmoothedRoll + Mth.wrapDegrees(targetRoll - prevSmoothedRoll)
                .coerceIn(-MAX_CAMERA_ROLL_STEP, MAX_CAMERA_ROLL_STEP)
            session.lastSmoothedRoll = smoothedRoll
            roll = smoothedRoll.coerceIn(-30f, 30f)
        }
        if (thrownNow) {
            if (session.thrownRollLock == null) {
                session.thrownRollLock = preThrownRoll ?: roll
            }
            val locked = session.thrownRollLock!!
            session.lastRoll = locked
            session.lastSmoothedRoll = locked
            roll = locked
        } else {
            session.thrownRollLock = null
        }
        val smoothing = ModClientConfig.cameraSmoothing()
        val k = 1f - smoothing
        val smoothYaw: Float
        val smoothPitch: Float
        val smoothRoll: Float
        val smoothPos: Vec3
        if (smoothing <= 0f) {
            smoothYaw = yaw
            smoothPitch = pitch
            smoothRoll = roll
            smoothPos = pos
        } else {
            smoothYaw = session.lastCameraYaw + Mth.wrapDegrees(yaw - session.lastCameraYaw) * k
            smoothPitch = session.lastCameraPitch + (pitch - session.lastCameraPitch) * k
            smoothRoll = session.lastSmoothedRoll?.let { it + Mth.wrapDegrees(roll - it) * k } ?: roll
            smoothPos = session.lastAppliedPos?.lerp(pos, k.toDouble()) ?: pos
        }
        session.lastCameraYaw = smoothYaw
        session.lastCameraPitch = smoothPitch
        session.lastSmoothedRoll = smoothRoll
        session.lastAppliedPos = smoothPos
        val lastYaw = session.lastFrameYaw
        val lastPitch = session.lastFramePitch
        if (lastYaw != null && lastPitch != null) {
            val dy = Mth.wrapDegrees(smoothYaw - lastYaw)
            val dp = smoothPitch - lastPitch
            if (abs(dy) > 8f || abs(dp) > 6f) {
                CreateWaterparked.LOGGER.debug(
                    "CamJump dy={} dp={} y={} p={} r={} t={} pt={}",
                    dy, dp, smoothYaw, smoothPitch, smoothRoll, level.gameTime, partialTick
                )
            }
        }
        session.lastFrameYaw = smoothYaw
        session.lastFramePitch = smoothPitch
        SlideSableOrientation.update(player, smoothRoll, worldTanNow)
        return CameraState(smoothPos, smoothYaw, smoothPitch, 0f)
    }

    @JvmStatic
    fun start(payload: SlideTrajectoryPayload) {
        if (isReplayView()) return
        if (payload.sessionId <= latestSession) return
        val level = Minecraft.getInstance().level ?: return
        val origin = plotOffset(level, payload.subLevelId)
        if (payload.samples.size < 2 || payload.subLevelId != null && origin == null ||
            payload.contraptionEntityId?.let { level.getEntity(it) !is AbstractContraptionEntity } == true) {
            PacketDistributor.sendToServer(SlideCancelPayload(payload.sessionId))
            return
        }
        resetActive()
        latestSession = payload.sessionId
        val session = Active(
            payload.sessionId,
            SlideTrajectory(payload.samples.map { it.toSample(origin) }, SlideEndReason.EXITED, true),
            payload.subLevelId,
            payload.contraptionEntityId,
            payload.swimmingPose,
            payload.startTick
        )
        active = session
        val mc = Minecraft.getInstance()
        val player = mc.player
        session.scaledTicks = (level.gameTime - payload.startTick).coerceAtLeast(0L).toDouble()
        val tan = toWorldNormal(level, session, session.trajectory.samples.first().tangent)
        session.startTrackYaw = yawOf(tan)
        session.startTrackPitch = pitchOf(tan)
        session.freeLookYaw = player?.yRot ?: session.startTrackYaw
        session.freeLookPitch = player?.xRot ?: session.startTrackPitch
        session.lastEntityYaw = session.freeLookYaw
        session.lastEntityPitch = session.freeLookPitch
        session.lastCameraYaw = session.freeLookYaw
        session.lastCameraPitch = session.freeLookPitch
    }

    @JvmStatic
    fun appendSegment(payload: SlideSegmentPayload) {
        val session = active ?: return
        if (session.sessionId != payload.sessionId) return
        if (isReplayView()) return
        val level = Minecraft.getInstance().level ?: return
        if (payload.startTick < session.startTick) return
        val origin = plotOffset(level, payload.subLevelId)
        if (payload.samples.size < 2 || payload.subLevelId != null && origin == null ||
            payload.contraptionEntityId?.let { level.getEntity(it) !is AbstractContraptionEntity } == true) {
            PacketDistributor.sendToServer(SlideCancelPayload(session.sessionId))
            resetActive()
            return
        }
        session.trajectory = SlideTrajectory(
            payload.samples.map { it.toSample(origin) }, SlideEndReason.EXITED, true
        )
        session.subLevelId = payload.subLevelId
        session.contraptionEntityId = payload.contraptionEntityId
        session.startTick = payload.startTick
        session.lastPacket = level.gameTime
        session.timeOffsetTicks = 0.0
        session.targetOffsetTicks = 0.0
        session.scaledTicks = (level.gameTime - payload.startTick).coerceAtLeast(0L).toDouble() * session.scale
    }

    @JvmStatic
    fun end(payload: SlideEndPayload) {
        latestSession = maxOf(latestSession, payload.sessionId)
        val session = active ?: return
        if (session.sessionId != payload.sessionId) return
        CreateWaterparked.LOGGER.debug(
            "Slide end {} reason {}{}", payload.sessionId, payload.reason,
            if (isReplayView()) " (replay view -> not applying to player)" else ""
        )
        if (isReplayView()) {
            active = null
            SlideSableOrientation.clearAll()
            return
        }
        active = null
        SlideSableOrientation.clearAll()
        val player = Minecraft.getInstance().player ?: return
        if (player.id != session.playerId || player.level().dimension() != session.dimension) return
        if (player.isRemoved || !player.isAlive) {
            player.setNoGravity(session.originalNoGravity)
            return
        }
        // End carries the committed world feet and velocity in blocks/s. Do not fly the player
        // through intervening walls to mask a discrepancy after a cancellation or a lost seat.
        val rawFeet = Vec3(payload.x.toDouble(), payload.y.toDouble(), payload.z.toDouble())
        val velocity = Vec3(payload.vx.toDouble(), payload.vy.toDouble(), payload.vz.toDouble())
        val (feet, exitPose) = resolveSafeExitPose(player.level(), player, rawFeet, session.originalPose)
        player.setPos(feet)
        player.deltaMovement = velocity.scale(1.0 / 20.0)
        player.setYRot(session.lastCameraYaw)
        player.setXRot(session.lastCameraPitch)
        player.setYHeadRot(session.lastCameraYaw)
        player.yRotO = session.lastCameraYaw
        player.xRotO = session.lastCameraPitch
        player.yHeadRotO = session.lastCameraYaw
        player.setNoGravity(session.originalNoGravity)
        player.pose = exitPose
        player.refreshDimensions()
        player.setPos(feet)
    }

    @JvmStatic
    @JvmOverloads
    fun sync(sessionId: Long, elapsedTicks: Int, timeScale: Float = 1f) {
        val session = active ?: return
        if (session.sessionId != sessionId) return
        if (!timeScale.isFinite() || elapsedTicks < 0) return
        session.lastPacket = Minecraft.getInstance().level?.gameTime ?: session.lastPacket
        // The server has already eased and hard-clamped this scale. Never ease it a second time.
        session.scale = timeScale.toDouble().coerceIn(.0, 1.0)
        val drift = session.scaledTicks - elapsedTicks
        if (session.scale == .0 || abs(drift) > 5.0) {
            session.scaledTicks = elapsedTicks.toDouble()
            session.timeOffsetTicks = .0
            session.targetOffsetTicks = .0
        } else session.targetOffsetTicks = -drift
    }

    // lock input before vanilla movement
    @JvmStatic
    fun onClientTickPre(event: ClientTickEvent.Pre) {
        val player = Minecraft.getInstance().player ?: return
        val session = active ?: return
        if (isReplayView()) return
        if (player.id != session.playerId || !player.isAlive || !session.ready(player.level()) ||
            player.level().gameTime - session.lastPacket > 100L) {
            if (player.isAlive && player.id == session.playerId) PacketDistributor.sendToServer(SlideCancelPayload(session.sessionId))
            resetActive()
            return
        }
        player.input.forwardImpulse = 0f
        player.input.leftImpulse = 0f
        player.input.up = false
        player.input.down = false
        player.input.left = false
        player.input.right = false
        player.input.jumping = false
        player.setNoGravity(true)
        player.setDeltaMovement(Vec3.ZERO)
        player.fallDistance = 0f

        val shift = Minecraft.getInstance().options.keyShift.isDown
        if (shift && (!session.wasShiftDown || player.level().gameTime - session.lastCancelSentTick >= 10)) {
            session.lastCancelSentTick = player.level().gameTime
            CreateWaterparked.LOGGER.debug(
                "Sending slide cancel {}", session.sessionId
            )
            PacketDistributor.sendToServer(SlideCancelPayload(session.sessionId))
        }
        session.wasShiftDown = shift
    }

    // play the trajectory after the vanilla tick
    @JvmStatic
    fun onClientTickPost(event: ClientTickEvent.Post) {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        val level = mc.level ?: return
        val session = active ?: return

        if (isReplayView()) {
            return
        }

        if (session.playerId != player.id || !session.ready(level)) return
        session.timeOffsetTicks += (session.targetOffsetTicks - session.timeOffsetTicks).coerceIn(-.25, .25)
        session.scaledTicks += session.scale
        val elapsed = (session.scaledTicks + session.timeOffsetTicks) / 20.0
        val at = session.trajectory.sampleAt(elapsed)
        val worldPos = toWorldPos(level, session, at.sample.position)
        val sitPos = worldPos.subtract(0.0, slideFeetOffset(session.swimmingPose), 0.0)
        val worldTan = toWorldNormal(level, session, at.sample.tangent)

        val entityYaw = yawOf(worldTan)
        val entityPitch = pitchOf(worldTan)
        val prev = player.position()
        player.yRotO = player.yRot
        player.xRotO = player.xRot
        player.yHeadRotO = player.yHeadRot
        player.yBodyRotO = player.yBodyRot
        player.setYRot(entityYaw)
        player.setXRot(entityPitch)
        player.setYHeadRot(entityYaw)
        player.setYBodyRot(entityYaw)
        session.lastEntityYaw = entityYaw
        session.lastEntityPitch = entityPitch

        player.xo = prev.x
        player.yo = prev.y
        player.zo = prev.z
        player.xOld = prev.x
        player.yOld = prev.y
        player.zOld = prev.z
        player.setPos(sitPos)
        val local = at.sample.position
        val relative = at.sample.tangent.scale(at.sample.speed * session.scale)
        val carrier = session.contraption(level)
        val sub = session.subLevel(level)
        val frameVelocity = when {
            carrier != null -> worldPos.subtract(carrier.toGlobalVector(local, 0f)).scale(20.0)
            sub != null -> Sable.HELPER.getVelocity(level, sub, local)
            else -> Vec3.ZERO
        }
        val velocity = toWorldPos(level, session, local.add(relative)).subtract(worldPos).add(frameVelocity)
        player.deltaMovement = velocity.scale(1.0 / 20.0)
        player.setPose(if (session.swimmingPose) Pose.SWIMMING else Pose.SITTING)
        player.setNoGravity(true)
        player.fallDistance = 0f
        player.setSprinting(false)

        val holdingGrabBar = GrabBarHoldClient.isHolding(player.id)
        if (!holdingGrabBar && ModClientConfig.showSlideExitHint() && level.gameTime - session.hintTick >= 100) {
            session.hintTick = level.gameTime
            player.displayClientMessage(
                Component.translatable(
                    "create_waterparked.slide.exit_hint",
                    mc.options.keyShift.getTranslatedKeyMessage()
                ),
                true
            )
        }

    }

    private fun plotOffset(level: Level?, subLevelId: UUID?): Vec3? {
        if (level == null || subLevelId == null) return null
        val container = SubLevelContainer.getContainer(level) ?: return null
        val sub = container.getSubLevel(subLevelId) as? dev.ryanhcode.sable.sublevel.ClientSubLevel ?: return null
        return Vec3.atLowerCornerOf(sub.getPlot().getCenterBlock())
    }

    private fun toWorldPos(level: Level, session: Active, local: Vec3): Vec3 {
        val sub = session.subLevel(level)
        if (sub != null) {
            val out = sub.logicalPose().transformPosition(JOMLConversion.toJOML(local), Vector3d())
            return JOMLConversion.toMojang(out)
        }
        val cp = session.contraption(level)
        if (cp != null) {
            return cp.toGlobalVector(local, 1.0f)
        }
        return local
    }

    private fun toWorldNormal(level: Level, session: Active, local: Vec3): Vec3 {
        val sub = session.subLevel(level)
        if (sub != null) {
            val out = sub.logicalPose().transformNormal(JOMLConversion.toJOML(local), Vector3d())
            return JOMLConversion.toMojang(out).normalize()
        }
        val cp = session.contraption(level)
        if (cp != null) {
            val p = cp.toGlobalVector(local, 1.0f)
            val q = cp.toGlobalVector(Vec3.ZERO, 1.0f)
            val n = p.subtract(q).normalize()
            return if (n.lengthSqr() < 1.0E-12) local.normalize() else n
        }
        return local.normalize()
    }

    private fun yawOf(tangent: Vec3): Float =
        Math.toDegrees(atan2(-tangent.x, tangent.z)).toFloat()

    private fun pitchOf(tangent: Vec3): Float {
        val horiz = sqrt(tangent.x * tangent.x + tangent.z * tangent.z)
        return Math.toDegrees(atan2(-tangent.y, horiz)).toFloat()
    }
}
