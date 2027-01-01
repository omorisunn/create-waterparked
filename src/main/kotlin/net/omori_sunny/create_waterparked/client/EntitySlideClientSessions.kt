package net.omori_sunny.create_waterparked.client

import com.simibubi.create.content.contraptions.AbstractContraptionEntity
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.JOMLConversion
import dev.ryanhcode.sable.sublevel.ClientSubLevel
import net.minecraft.client.Minecraft
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.api.distmarker.Dist
import net.neoforged.api.distmarker.OnlyIn
import net.omori_sunny.create_waterparked.game.physics.SlideEndReason
import net.omori_sunny.create_waterparked.game.physics.SlideTrajectory
import net.omori_sunny.create_waterparked.network.SlideEntityTrajectoryPayload
import org.joml.Vector3d
import java.util.UUID

// client playback state for entity rides; the server keeps physics authority
@OnlyIn(Dist.CLIENT)
object EntitySlideClientSessions {

    // must match the server viewer range; beyond it the ride pauses
    const val VIEWER_RANGE_SQ = 48.0 * 48.0

    class Active(
        val sessionId: Long,
        val entityId: Int,
        var trajectory: SlideTrajectory,
        var subLevelId: UUID?,
        var contraptionEntityId: Int?,
        var lastGameTime: Long,
        var correction: Double = 0.0,
        var scaledTicks: Double = 0.0,
        var scale: Double = 1.0,
        var targetScale: Double = 1.0
    )

    private val sessions = HashMap<Int, Active>()

    @JvmStatic
    fun start(payload: SlideEntityTrajectoryPayload) {
        if (payload.samples.isEmpty()) return
        val level = Minecraft.getInstance().level ?: return
        val active = Active(
            payload.sessionId,
            payload.entityId,
            SlideTrajectory(payload.samples.map { it.toSample() }, SlideEndReason.EXITED, true),
            payload.subLevelId,
            payload.contraptionEntityId,
            level.gameTime,
            scaledTicks = (level.gameTime - payload.startGameTime).coerceAtLeast(0L).toDouble()
        )
        sessions[payload.entityId] = active
    }

    // trajectory replaced after a space handoff; restart the clock
    @JvmStatic
    fun segment(payload: SlideEntityTrajectoryPayload) = start(payload)

    @JvmStatic
    @JvmOverloads
    fun sync(sessionId: Long, elapsedTicks: Int, timeScale: Float = 1f) {
        if (!timeScale.isFinite() || elapsedTicks < 0) return
        val active = sessions.values.firstOrNull { it.sessionId == sessionId } ?: return
        advanceClock(Minecraft.getInstance().level ?: return, active)
        active.targetScale = timeScale.toDouble().coerceIn(.0, 1.0)
        val drift = slideClockError(elapsedTicks, active.scaledTicks)
        if (kotlin.math.abs(drift) > 5 || timeScale == 0f) {
            active.scaledTicks = elapsedTicks.toDouble()
            active.scale = active.targetScale
            active.correction = 0.0
        } else active.correction = drift
    }

    @JvmStatic
    fun end(sessionId: Long) {
        sessions.entries.removeIf { it.value.sessionId == sessionId }
    }

    @JvmStatic
    fun clear() = sessions.clear()

    @JvmStatic
    fun active(): Map<Int, Active> = sessions

    internal fun hasPortals(entity: Entity): Boolean {
        if (entity is net.minecraft.client.player.LocalPlayer && SlideClientSession.hasPortals()) return true
        return sessions[entity.id]?.trajectory?.passages?.isNotEmpty() == true
    }

    // The renderer may skip an entire stretch of ticks (offscreen/late tracking).
    private fun advanceClock(level: Level, active: Active) {
        val ticks = (level.gameTime - active.lastGameTime).coerceAtLeast(0L)
        active.lastGameTime = level.gameTime
        if (ticks == 0L) return
        active.scale = active.nextScale(ticks)
        val correction = slideCorrection(active.correction, active.scale, ticks)
        active.correction -= correction
        active.scaledTicks += active.scale * ticks + correction
    }

    private fun Active.nextScale(ticks: Long): Double = when {
        targetScale <= scale -> targetScale
        ticks == 1L -> scale + (targetScale - scale) * .25
        else -> scale + (targetScale - scale) * (1.0 - Math.pow(.75, ticks.toDouble()))
    }

    // null when there is no active ride or the entity is out of viewer range
    fun poseFor(entity: Entity, partialTick: Float): Pose? {
        if (entity is net.minecraft.client.player.LocalPlayer) SlideClientSession.riderPose(entity, partialTick)?.let { return it }
        val active = sessions[entity.id] ?: return null
        val player = Minecraft.getInstance().player
        if (player != null && player.distanceToSqr(entity) > VIEWER_RANGE_SQ) return null
        val level = entity.level()
        advanceClock(level, active)
        val scale = active.nextScale(1L)
        val elapsed = (active.scaledTicks + (scale + slideCorrection(active.correction, scale)) * partialTick) / 20.0
        if (elapsed < 0.0) return null
        val clamped = elapsed.coerceAtMost(active.trajectory.duration)
        val at = active.trajectory.sampleAt(clamped)
        return Pose(
            toWorldPos(level, active, at.sample.position, partialTick) ?: return null,
            toWorldNormal(level, active, at.sample.tangent, partialTick).normalize(),
            toWorldNormal(level, active, at.sample.up, partialTick).normalize()
        )
    }

    data class Pose(val position: Vec3, val tangent: Vec3, val up: Vec3 = Vec3(0.0, 1.0, 0.0))

    // Tracking packets can arrive before the structure. Keep wire coordinates
    // relative until it exists; meanwhile render the ordinary entity position.
    private fun toWorldPos(level: Level, session: Active, local: Vec3, partialTick: Float): Vec3? {
        if (session.subLevelId != null) {
            val sub = subLevel(level, session) ?: return null
            val plotPos = local.add(Vec3.atLowerCornerOf(sub.getPlot().getCenterBlock()))
            val out = sub.renderPose(partialTick).transformPosition(JOMLConversion.toJOML(plotPos), Vector3d())
            return JOMLConversion.toMojang(out)
        }
        if (session.contraptionEntityId != null) return contraption(level, session)?.slideRenderPoint(local, partialTick)
        return local
    }

    private fun toWorldNormal(level: Level, session: Active, local: Vec3, partialTick: Float): Vec3 {
        val sub = subLevel(level, session)
        if (sub != null) {
            val out = sub.renderPose(partialTick).transformNormal(JOMLConversion.toJOML(local), Vector3d())
            return JOMLConversion.toMojang(out).normalize()
        }
        val cp = contraption(level, session)
        if (cp != null) {
            return cp.applyRotation(local, partialTick).normalize()
        }
        return local.normalize()
    }

    private fun subLevel(level: Level, session: Active): ClientSubLevel? {
        if (session.subLevelId == null) return null
        val container = SubLevelContainer.getContainer(level) ?: return null
        return container.getSubLevel(session.subLevelId) as? ClientSubLevel
    }

    private fun contraption(level: Level, session: Active): AbstractContraptionEntity? {
        val id = session.contraptionEntityId ?: return null
        return level.getEntity(id) as? AbstractContraptionEntity
    }

    // sample positions are entity box centres; the render anchor needs the feet
    fun feetOffsetY(entity: Entity): Double =
        (entity as? net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity)
            ?.slideCentreOffsetY()
            ?: entity.bbHeight / 2.0

    fun yawOf(tangent: Vec3): Float =
        Math.toDegrees(kotlin.math.atan2(-tangent.x, tangent.z)).toFloat()

    fun pitchOf(tangent: Vec3): Float =
        Math.toDegrees(
            kotlin.math.atan2(-tangent.y, kotlin.math.sqrt(tangent.x * tangent.x + tangent.z * tangent.z))
        ).toFloat()

    // degrees; positive when up leans toward the tangent-relative right
    fun rollOf(tangent: Vec3, up: Vec3): Float {
        val worldUp = Vec3(0.0, 1.0, 0.0)
        if (tangent.lengthSqr() < 1.0E-12) return 0f
        var right = tangent.cross(worldUp)
        right = if (right.lengthSqr() < 1.0E-8) Vec3(1.0, 0.0, 0.0) else right.normalize()
        val idealUp = right.cross(tangent).normalize()
        return Math.toDegrees(
            kotlin.math.atan2(up.dot(right), up.dot(idealUp))
        ).toFloat()
    }
}

// The wire contains floor(elapsed * 20), not the exact phase. At slow
// speed several successive packets can all describe the same tick. Keep
// the fractional phase whenever it already lies inside that tick.
internal fun slideClockError(wireTick: Int, localTicks: Double): Double {
    val first = wireTick.toDouble()
    return localTicks.coerceIn(first, first + 1.0) - localTicks
}

// Never let a negative clock correction run a slowing ride backwards.
internal fun slideCorrection(error: Double, scale: Double, ticks: Long = 1L) =
    error.coerceIn(-minOf(scale, .25) * ticks, .25 * ticks)

// A rider renders from this clock. At a gate, correcting a quarter of a
// nominal tick in one step can consume several ticks of actual travel.
// Pay down drift over several steps and leave the hard stop to clampToStop.
internal fun riderClockCorrection(error: Double, scale: Double): Double {
    if (scale <= .0) return .0
    val limit = .12 * scale
    return (error * .125).coerceIn(-limit, limit)
}

// Create's partial tick interpolates rotation only. Its world/local helpers
// always use the current anchor, so also account for the translating frame.
private fun AbstractContraptionEntity.slideAnchorDelta(pt: Float): Vec3 =
    prevAnchorVec.subtract(anchorVec).scale(1.0 - pt)

internal fun AbstractContraptionEntity.slideRenderPoint(local: Vec3, pt: Float): Vec3 =
    toGlobalVector(local, pt).add(slideAnchorDelta(pt))

internal fun AbstractContraptionEntity.slideLocalPoint(world: Vec3, pt: Float): Vec3 =
    toLocalVector(world.subtract(slideAnchorDelta(pt)), pt)
