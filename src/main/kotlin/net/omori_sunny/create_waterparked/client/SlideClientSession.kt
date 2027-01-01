package net.omori_sunny.create_waterparked.client

import com.simibubi.create.content.contraptions.AbstractContraptionEntity
import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.JOMLConversion
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.water.WaterFlowSimulation
import net.omori_sunny.create_waterparked.config.ModClientConfig
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform
import net.omori_sunny.create_waterparked.game.physics.PlayerSlideController
import net.omori_sunny.create_waterparked.game.physics.PortalPlayback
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

    data class CameraState(val pos: Vec3, val yaw: Float, val pitch: Float, val roll: Float)

    private class Active(
        val sessionId: Long,
        var trajectory: SlideTrajectory,
        var subLevelId: UUID?,
        var contraptionEntityId: Int?,
        val swimmingPose: Boolean,
        var startTick: Long
    ) {
        var wasShiftDown = false
        var lastCancelSentTick = 0L
        var targetOffsetTicks = 0.0
        var timeOffsetTicks = 0.0
        var scaledTicks = 0.0
        var stopTicks = Double.POSITIVE_INFINITY
        var scale = 1.0
        var lastEntityYaw = 0f
        var lastEntityPitch = 0f
        lateinit var camera: SlideCameraMotion
        val fovClock = SlideFrameClock()
        var fovBoost = 1.0
        var clientTicks = 0L
        // Packet age is monotone even when the server corrects level.gameTime.
        var lastPacket = 0L
        var guide = SlideCameraGuide(trajectory, boarding = true)
        var portals = PortalPlayback.of(trajectory)
        var lastCameraTime = .0
        var cameraEye: Vec3? = null
        var eyePortal: PortalTransform? = null
        var lastTickTime = .0
        val localClock = Minecraft.getInstance().hasSingleplayerServer() &&
            PlayerSlideController.localStep?.ride == sessionId

        fun localStep() = if (!localClock) null else PlayerSlideController.localStep?.takeIf {
            it.ride == sessionId && it.segment == startTick
        }

        fun packetAge(level: Level) = if (localClock) localStep()?.ticks ?: .0
            else (level.gameTime - startTick).coerceAtLeast(0L).toDouble() * scale

        // Predict the *same* step that the tick will commit, including clock
        // correction. Applying a quarter-tick correction only at the tick
        // boundary used to displace a fast rider by half a block in one frame.
        fun rate() = if (localClock) localStep()?.scale ?: .0 else RiderPlayback.rate(scale,clientTicks-lastPacket)
        fun correction(rate: Double) = if (localClock) .0 else riderClockCorrection(targetOffsetTicks-timeOffsetTicks,rate)
        fun renderTime(pt: Float): Double {
            val rate = rate()
            val next = scaledTicks + timeOffsetTicks + (rate + correction(rate))*pt
            return minOf(stopTicks,maxOf(lastCameraTime*20.0,next)) / 20.0
        }

        fun clampToStop() {
            if (scaledTicks + timeOffsetTicks < stopTicks) return
            scaledTicks = stopTicks
            timeOffsetTicks = .0
            targetOffsetTicks = .0
        }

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

    internal fun hasPortals(): Boolean = active?.portals != null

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

    internal fun fovBoost(partialTick: Float): Double {
        val session = active ?: return 1.0
        val dt = session.fovClock.step(session.clientTicks, partialTick)
        // Frustum, world, hand and shader passes may all request a FOV.
        if (dt > 0.0) {
            val target = 1.0 + (currentSpeedBlocksPerSecond() / 40f).coerceIn(0f, 1f) * 0.5
            session.fovBoost += (target - session.fovBoost) * SlideFrameClock.blend(.75, dt)
        }
        return session.fovBoost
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

    private fun PortalTransform.world(level: Level, session: Active, partialTick: Float): PortalTransform {
        if (session.subLevelId == null && session.contraptionEntityId == null) return this
        fun point(local: Vec3) = toWorldPos(level, session, local, partialTick)
        fun normal(local: Vec3) = toWorldNormal(level, session, local, partialTick)
        return map(::point, ::normal)
    }

    private fun transportCamera(level: Level, session: Active, time: Double, partialTick: Float) {
        session.portals?.between(session.lastCameraTime, time) { local ->
            session.camera.transport(local.world(level, session, partialTick))
        }
        session.lastCameraTime = time
    }

    private fun eyeTransform(level: Level, session: Active, time: Double, eye: Vec3, body: Vec3, partialTick: Float): PortalTransform? {
        val path = session.portals ?: return null
        val sub = session.subLevel(level)
        val local = if (sub != null) JOMLConversion.toMojang(
            sub.renderPose(partialTick).transformPositionInverse(JOMLConversion.toJOML(eye), Vector3d()))
        else session.contraption(level)?.slideLocalPoint(eye, partialTick) ?: eye
        return path.eyeCrossing(time, local, body)?.world(level, session, partialTick)
    }

    // Use the eye's frame time even on an ordinary slide. Vanilla renders the
    // previous tick, which lets the model drift behind a moving third-person pivot.
    internal fun riderPose(entity: net.minecraft.world.entity.Entity, partialTick: Float): EntitySlideClientSessions.Pose? {
        val session = active ?: return null
        if (entity !== Minecraft.getInstance().player || isReplayView()) return null
        val level = entity.level()
        if (!session.ready(level) || session.playerId != entity.id) return null
        val time = session.renderTime(partialTick)
        val sample = session.trajectory.sampleAt(time).sample
        val offset = EntitySlideClientSessions.feetOffsetY(entity) - slideFeetOffset(session.swimmingPose)
        return EntitySlideClientSessions.Pose(toWorldPos(level, session, sample.position, partialTick).add(.0, offset, .0),
            toWorldNormal(level, session, sample.tangent, partialTick), toWorldNormal(level, session, sample.up, partialTick))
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
        val camera = session.camera
        camera.turn(mouseDyaw, mouseDpitch)
        session.lastEntityYaw = player.getYRot()
        session.lastEntityPitch = player.getXRot()
        val nowTime = session.renderTime(partialTick)
        val prevTime = max(0.0, nowTime - 1.0 / 20.0)
        val atNow = session.trajectory.sampleAt(nowTime)
        val atPrev = session.trajectory.sampleAt(prevTime)
        // The aperture and the eye must use the same interpolated Sable pose.
        // Simulation ticks still use the authoritative logical pose.
        val smoothing = ModClientConfig.cameraSmoothing()
        val strength = if (mc.options.cameraType.isFirstPerson) (smoothing / .9).coerceIn(.0, 1.0) else .0
        val guide = session.guide
        val worldPos = toWorldPos(level, session, guide.eyeAnchor(atNow, strength), partialTick)
        val worldTanNow = toWorldNormal(level, session, guide.direction(atNow, strength), partialTick)
        transportCamera(level, session, nowTime, partialTick)
        val priorDirection = guide.direction(atPrev, strength)
        val previous = session.portals?.direction(priorDirection, prevTime, nowTime) ?: priorDirection
        val worldTanPrev = toWorldNormal(level, session, previous, partialTick)
        val tubeCenter = toWorldPos(level, session, atNow.sample.tubeCenter, partialTick)
        val atNext = session.trajectory.sampleAt(nowTime + 1.0 / 20.0)
        val vPrev = worldTanPrev.scale(atPrev.sample.speed)
        val nextDirection = guide.direction(atNext, strength)
        val next = session.portals?.direction(nextDirection, nowTime + .05, nowTime) ?: nextDirection
        val vNext = toWorldNormal(level, session, next, partialTick).scale(atNext.sample.speed)
        val felt = vNext.subtract(vPrev).scale(10.0).add(0.0, 32.0, 0.0)
        val eye = camera.follow(
            session.clientTicks, partialTick, smoothing, worldTanNow, worldTanPrev, felt,
            worldPos, tubeCenter, atNow.sample.radius, atNow.sample.inTube,
            player.getEyeHeight().toDouble() - slideFeetOffset(session.swimmingPose)
        )
        val across = eyeTransform(level, session, nowTime, eye, atNow.sample.position, partialTick)
        session.cameraEye = across?.point(eye) ?: eye
        session.eyePortal = across
        if (across != null) {
            val look = across.vector(Vec3.directionFromRotation(camera.pitch, camera.yaw))
            SlideSableOrientation.update(player, camera.roll, across.vector(worldTanNow))
            return CameraState(across.point(eye), yawOf(look), pitchOf(look), 0f)
        }
        SlideSableOrientation.update(player, camera.roll, worldTanNow)
        return CameraState(eye, camera.yaw, camera.pitch, 0f)
    }

    /** Hand the current eye angles back to free look. Does not steer or move the rider.
     * An optional camera can do this on each main pass to avoid resetting orientation
     * when disabled mid-ride, crossing a portal or leaving the slide. */
    @JvmStatic
    fun adoptView(yaw: Float, pitch: Float, roll: Float) {
        val session = active ?: return
        if (isReplayView() || !yaw.isFinite() || !pitch.isFinite() || !roll.isFinite()) return
        session.camera.aim(yaw, pitch, roll, session.eyePortal)
    }

    /** Read-only, in the space of the current eye. A camera controller
     * can anticipate a bend without advancing playback or moving the seat.
     * Call after ComputeCameraAngles has sampled the rider for this frame. */
    data class RideView(val eye: Vec3, val forward: Vec3, val bend: Float, val speed: Float)

    @JvmStatic
    fun rideView(partialTick: Float): RideView? {
        val session = active ?: return null
        val level = Minecraft.getInstance().level ?: return null
        if (!session.ready(level) || isReplayView()) return null
        val eye = session.cameraEye ?: return null
        val time = session.lastCameraTime
        val path = session.trajectory
        val here = path.sampleAt(time).sample
        fun direction(offset: Double): Vec3 {
            val at = path.sampleAt((time + offset).coerceIn(.0, path.duration))
            val axis = session.guide.direction(at, 1.0)
            val local = session.portals?.direction(axis, at.sample.time, time) ?: axis
            val world = toWorldNormal(level, session, local, partialTick)
            return session.eyePortal?.vector(world) ?: world
        }
        // Reduce the look-ahead at speed, especially on short landing flares.
        // Average directions in one frame, never positions across a portal.
        val span = (8.5 / here.speed.coerceAtLeast(1.0)).coerceIn(.32, .54)
        val near = direction(-.085).add(direction(.0)).add(direction(.14 * span))
        val far = direction(.65 * span).add(direction(.82 * span)).add(direction(span))
        val forward = near.add(direction(.31 * span).scale(1.5)).add(direction(.48 * span).scale(1.5)).add(far)
        val turn = Mth.wrapDegrees(yawOf(far) - yawOf(near))
        return RideView(eye, if (forward.lengthSqr() < .01) direction(.0) else forward.normalize(),
            turn, (here.speed * session.scale).toFloat())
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
        session.scaledTicks = session.packetAge(level)
        val initial = session.trajectory.sampleAt(.0)
        val tan = toWorldNormal(level, session, session.guide.direction(initial, ModClientConfig.cameraSmoothing() / .9))
        session.lastEntityYaw = player?.yRot ?: yawOf(tan)
        session.lastEntityPitch = player?.xRot ?: pitchOf(tan)
        session.camera = SlideCameraMotion(tan, session.lastEntityYaw, session.lastEntityPitch)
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
        val landing = payload.samples.first().inTube &&
            !session.trajectory.sampleAt(session.lastCameraTime).sample.inTube
        val next = SlideTrajectory(
            payload.samples.map { it.toSample(origin) }, SlideEndReason.EXITED, true
        )
        val sameSpace = session.subLevelId == payload.subLevelId &&
            session.contraptionEntityId == payload.contraptionEntityId
        val shown = maxOf(session.lastCameraTime,session.lastTickTime)
        val overlap = if (sameSpace && !landing)
            RiderPlayback.overlapTicks(session.trajectory,next,shown) else null
        session.trajectory = next
        session.guide = SlideCameraGuide(session.trajectory, landing)
        session.portals = PortalPlayback.of(session.trajectory)
        session.lastCameraTime = (overlap ?: .0)/20.0
        session.lastTickTime = session.lastCameraTime
        session.subLevelId = payload.subLevelId
        session.contraptionEntityId = payload.contraptionEntityId
        session.startTick = payload.startTick
        session.lastPacket = session.clientTicks
        session.stopTicks = Double.POSITIVE_INFINITY
        session.timeOffsetTicks = 0.0
        val age = session.packetAge(level)
        session.scaledTicks = overlap ?: age
        session.targetOffsetTicks = if (overlap == null) .0 else age - overlap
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
        val rawFeet = Vec3(payload.x,payload.y,payload.z)
        val velocity = Vec3(payload.vx.toDouble(), payload.vy.toDouble(), payload.vz.toDouble())
        val (feet, exitPose) = resolveSafeExitPose(player.level(), player, rawFeet, session.originalPose)
        player.setPos(feet)
        player.deltaMovement = velocity.scale(1.0 / 20.0)
        player.setYRot(session.camera.yaw)
        player.setXRot(session.camera.pitch)
        player.setYHeadRot(session.camera.yaw)
        player.yRotO = session.camera.yaw
        player.xRotO = session.camera.pitch
        player.yHeadRotO = session.camera.yaw
        player.setNoGravity(session.originalNoGravity)
        player.pose = exitPose
        player.refreshDimensions()
        player.setPos(feet)
    }

    @JvmStatic
    @JvmOverloads
    fun sync(sessionId: Long, elapsedTicks: Int, timeScale: Float = 1f, stopTicks: Float = -1f) {
        val session = active ?: return
        if (session.sessionId != sessionId) return
        if (!timeScale.isFinite() || elapsedTicks < 0 || !stopTicks.isFinite()) return
        session.lastPacket = session.clientTicks
        // The server has already eased and hard-clamped this scale. Never ease it a second time.
        session.scale = timeScale.toDouble().coerceIn(.0, 1.0)
        val update = RiderPlayback.sync(elapsedTicks,session.scale,stopTicks,
            session.scaledTicks + session.timeOffsetTicks,session.lastCameraTime*20.0,session.stopTicks)
        session.stopTicks = update.ceiling
        if (update.anchor != null) {
            session.scaledTicks = update.anchor
            session.timeOffsetTicks = .0
        }
        session.targetOffsetTicks = session.timeOffsetTicks + update.drift
        session.clampToStop()
    }

    // lock input before vanilla movement
    @JvmStatic
    fun onClientTickPre(event: ClientTickEvent.Pre) {
        val player = Minecraft.getInstance().player ?: return
        val session = active ?: return
        if (isReplayView() || Minecraft.getInstance().isPaused) return
        if (player.id != session.playerId || !player.isAlive || !session.ready(player.level()) ||
            session.clientTicks - session.lastPacket > 100L) {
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

        if (isReplayView() || mc.isPaused || session.playerId != player.id || !session.ready(level)) return
        val rate: Double
        if (session.localClock) {
            // Segment changes use different coordinate frames. Wait for the
            // matching packet instead of applying the new clock to the old path.
            val step = session.localStep() ?: return
            rate = step.scale
            session.scaledTicks = RiderPlayback.localAdvance(session.scaledTicks, step.ticks, rate)
            session.lastPacket = session.clientTicks
        } else {
            rate = session.rate()
            session.timeOffsetTicks += session.correction(rate)
            session.scaledTicks += rate
        }
        session.clientTicks++
        session.clampToStop()
        val elapsed = (session.scaledTicks + session.timeOffsetTicks) / 20.0
        val at = session.trajectory.sampleAt(elapsed)
        val worldPos = toWorldPos(level, session, at.sample.position)
        val sitPos = worldPos.subtract(0.0, slideFeetOffset(session.swimmingPose), 0.0)
        val worldTan = toWorldNormal(level, session, at.sample.tangent)

        val entityYaw = yawOf(worldTan)
        val entityPitch = pitchOf(worldTan)
        val jumped = session.trajectory.crossesPortal(minOf(session.lastTickTime,elapsed),maxOf(session.lastTickTime,elapsed))
        session.lastTickTime = elapsed
        val prev = if (jumped) sitPos else player.position()
        player.yRotO = if (jumped) entityYaw else player.yRot
        player.xRotO = if (jumped) entityPitch else player.xRot
        player.yHeadRotO = if (jumped) entityYaw else player.yHeadRot
        player.yBodyRotO = if (jumped) entityYaw else player.yBodyRot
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
        val relative = if (session.scaledTicks + session.timeOffsetTicks >= session.stopTicks) Vec3.ZERO
            else at.sample.tangent.scale(at.sample.speed * rate)
        val carrier = session.contraption(level)
        val sub = session.subLevel(level)
        val frameVelocity = when {
            carrier != null -> worldPos.subtract(carrier.toGlobalVector(local, 0f, true)).scale(20.0)
            sub != null -> Sable.HELPER.getVelocity(level, sub, local)
            else -> Vec3.ZERO
        }
        val velocity = toWorldPos(level, session, local.add(relative)).subtract(worldPos).add(frameVelocity)
        player.deltaMovement = velocity.scale(1.0 / 20.0)
        player.setPose(if (session.swimmingPose) Pose.SWIMMING else Pose.SITTING)
        player.setNoGravity(true)
        player.fallDistance = 0f
        player.setSprinting(false)
    }

    private fun plotOffset(level: Level?, subLevelId: UUID?): Vec3? {
        if (level == null || subLevelId == null) return null
        val container = SubLevelContainer.getContainer(level) ?: return null
        val sub = container.getSubLevel(subLevelId) as? dev.ryanhcode.sable.sublevel.ClientSubLevel ?: return null
        return Vec3.atLowerCornerOf(sub.getPlot().getCenterBlock())
    }

    private fun toWorldPos(level: Level, session: Active, local: Vec3, partialTick: Float? = null): Vec3 {
        val sub = session.subLevel(level)
        if (sub != null) {
            val pose = if (partialTick == null) sub.logicalPose() else sub.renderPose(partialTick)
            val out = pose.transformPosition(JOMLConversion.toJOML(local), Vector3d())
            return JOMLConversion.toMojang(out)
        }
        val cp = session.contraption(level)
        if (cp != null) {
            return if (partialTick == null) cp.toGlobalVector(local, 1f) else cp.slideRenderPoint(local, partialTick)
        }
        return local
    }

    private fun toWorldNormal(level: Level, session: Active, local: Vec3, partialTick: Float? = null): Vec3 {
        val sub = session.subLevel(level)
        if (sub != null) {
            val pose = if (partialTick == null) sub.logicalPose() else sub.renderPose(partialTick)
            val out = pose.transformNormal(JOMLConversion.toJOML(local), Vector3d())
            return JOMLConversion.toMojang(out).normalize()
        }
        val cp = session.contraption(level)
        if (cp != null) {
            return cp.applyRotation(local, partialTick ?: 1f).normalize()
        }
        return local.normalize()
    }
}

private fun yawOf(tangent: Vec3): Float =
    Math.toDegrees(atan2(-tangent.x, tangent.z)).toFloat()

private fun pitchOf(tangent: Vec3): Float {
    val horiz = sqrt(tangent.x * tangent.x + tangent.z * tangent.z)
    return Math.toDegrees(atan2(-tangent.y, horiz)).toFloat()
}

/** Advance only once per presented game time. A second pass, paused game or
 * repeated FOV request must not advance the filter on its own. */
internal class SlideFrameClock {
    private var last = Double.NaN

    fun step(tick: Long, partialTick: Float): Double {
        val now = tick + partialTick.toDouble()
        val previous = last
        // Hand and shader passes can ask for an older partial tick. Do not
        // charge the same fraction again when the world pass resumes.
        if (now < previous && previous - now <= 1.0) return .0
        last = now
        return if (previous.isNaN()) 1.0 / 60.0 else ((now - previous) / 20.0).coerceIn(0.0, .1)
    }

    companion object {
        // Keep the configured response at 60 Hz, independent of the frame rate.
        fun blend(memory: Double, dt: Double): Double = when {
            dt <= .0 -> .0
            memory <= .0 -> 1.0
            else -> 1.0 - Math.pow(memory, 60.0 * dt)
        }
    }
}

/** Keep only angles and displacements across frames. There is no previous
 * world position to blend through a bend, space handoff or portal. */
internal class SlideCameraMotion(
    private var track: Vec3, initialYaw: Float, initialPitch: Float
) {
    private val clock = SlideFrameClock()
    private var targetYaw = initialYaw
    private var targetPitch = initialPitch
    private var swing = Vec3.ZERO
    private var head: Vec3? = null
    var yaw = initialYaw
        private set
    var pitch = initialPitch
        private set
    var roll = 0f
        private set

    // Smooth automatic turns only. Mouse motion must be visible this frame,
    // even if the server is holding the rider at a closed gate.
    fun turn(dy: Float, dp: Float) {
        yaw += dy
        targetYaw += dy
        if (dp != 0f) {
            pitch = (pitch + dp).coerceIn(-90f, 90f)
            targetPitch = (targetPitch.coerceIn(-90f, 90f) + dp).coerceIn(-90f, 90f)
        }
    }

    fun aim(eyeYaw: Float, eyePitch: Float, eyeRoll: Float, across: PortalTransform?) {
        // The camera state lives on the body side, even while only the eye
        // has entered the portal. Match both ends to prevent residual drift.
        val local = across?.inverse()?.vector(Vec3.directionFromRotation(eyePitch, eyeYaw))
        yaw = if (local == null) eyeYaw else yawOf(local)
        pitch = if (local == null) eyePitch.coerceIn(-90f, 90f) else pitchOf(local)
        targetYaw = yaw
        targetPitch = pitch
        roll = eyeRoll
    }

    fun transport(tx: PortalTransform) {
        // Carry both ends of the angular filter, including unconsumed free
        // look. Adding the portal's Euler angles fails for banked exits.
        val look = tx.vector(Vec3.directionFromRotation(pitch, yaw))
        val target = tx.vector(Vec3.directionFromRotation(targetPitch.coerceIn(-90f, 90f), targetYaw))
        yaw = yawOf(look)
        pitch = pitchOf(look)
        targetYaw = yawOf(target)
        targetPitch = pitchOf(target)
        track = tx.vector(track)
        swing = tx.vector(swing)
        head = head?.let(tx::vector)
    }

    fun follow(
        ticks: Long, partialTick: Float, smoothing: Float,
        tangent: Vec3, previous: Vec3, felt: Vec3, body: Vec3, center: Vec3,
        radius: Float, inTube: Boolean, eyeHeight: Double
    ): Vec3 {
        val dt = clock.step(ticks, partialTick)
        val blend = SlideFrameClock.blend(smoothing.toDouble(), dt)
        targetYaw += Mth.wrapDegrees(yawOf(tangent) - yawOf(track))
        targetPitch += pitchOf(tangent) - pitchOf(track)
        track = tangent
        // Rates in degrees per second, including at low FPS or during a hitch.
        fun followAngle(delta: Float, rate: Double): Float {
            val limit = rate * dt
            return (delta * blend).coerceIn(-limit, limit).toFloat()
        }
        yaw += followAngle(Mth.wrapDegrees(targetYaw - yaw), 360.0)
        pitch += followAngle(targetPitch.coerceIn(-90f, 90f) - pitch, 240.0)
        // Lock the last bank in free flight. On re-entry, resume from it.
        if (inTube) {
            val lean = bank(tangent, felt)
            val damped = lean * (1 - smoothing * .65f)
            val limit = dt * 85.0
            val amount = SlideFrameClock.blend(maxOf(.7, smoothing.toDouble()), dt)
            roll += ((damped - roll) * amount).coerceIn(-limit, limit).toFloat()
        }

        val offset = tangent.subtract(previous).scale(.8 - .65 * smoothing)
        swing = swing.lerp(offset, SlideFrameClock.blend(.75, dt))
        val target = swing.add(.0, eyeHeight, .0)
        val relative = head?.lerp(target, blend) ?: target
        var eye = body.add(relative)
        if (inTube) {
            // Clamp the final eye, so the filter cannot carry a previous
            // tube's clearance through a narrowing or a sharp turn.
            val rel = eye.subtract(center)
            val radial = rel.subtract(tangent.scale(rel.dot(tangent)))
            val distance = radial.length()
            val maxDistance = max(.1, radius - SLIDE_WALL_THICKNESS) - .04
            if (distance > maxDistance) eye = eye.add(radial.scale(maxDistance / distance - 1.0))
        }
        head = eye.subtract(body)
        return eye
    }

    private fun bank(tangent: Vec3, felt: Vec3): Float {
        val right = tangent.cross(Vec3(0.0, 1.0, 0.0))
        if (right.lengthSqr() < 1.0E-9) return 0f
        val lateral = felt.dot(right)
        if (abs(lateral) < 1e-6) return 0f
        // Both projection axes have equal length; the axial component drops out.
        val up = felt.dot(right.cross(tangent))
        return Math.toDegrees(atan2(lateral, up)).toFloat().coerceIn(-30f, 30f)
    }
}
