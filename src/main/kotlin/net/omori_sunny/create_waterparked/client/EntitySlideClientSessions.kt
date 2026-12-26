package net.omori_sunny.create_waterparked.client

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.JOMLConversion
import dev.ryanhcode.sable.sublevel.ClientSubLevel
import net.minecraft.client.Minecraft
import net.minecraft.util.Mth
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
        val active = sessions.values.firstOrNull { it.sessionId == sessionId } ?: return
        advanceClock(Minecraft.getInstance().level ?: return, active)
        active.targetScale = timeScale.toDouble()
        val drift = elapsedTicks - active.scaledTicks
        if (kotlin.math.abs(drift) > 5 || timeScale == 0f) {
            active.scaledTicks = elapsedTicks.toDouble()
            active.scale = active.targetScale
            active.correction = 0.0
        } else active.correction = if (kotlin.math.abs(drift) > 1) drift else 0.0
    }

    @JvmStatic
    fun end(sessionId: Long) {
        sessions.entries.removeIf { it.value.sessionId == sessionId }
    }

    @JvmStatic
    fun clear() = sessions.clear()

    @JvmStatic
    fun active(): Map<Int, Active> = sessions

    // The renderer may skip an entire stretch of ticks (offscreen/late tracking).
    private fun advanceClock(level: Level, active: Active) {
        val ticks = (level.gameTime - active.lastGameTime).coerceAtLeast(0L)
        active.lastGameTime = level.gameTime
        if (ticks == 0L) return
        val correction = active.correction.coerceIn(-.25 * ticks, .25 * ticks)
        active.correction -= correction
        if (active.targetScale < active.scale) active.scale = active.targetScale
        else active.scale += (active.targetScale - active.scale) * (1.0 - Math.pow(.75, ticks.toDouble()))
        active.scaledTicks += active.scale * ticks + correction
    }

    // null when there is no active ride or the entity is out of viewer range
    fun poseFor(entity: Entity, partialTick: Float): Pose? {
        val active = sessions[entity.id] ?: return null
        val player = Minecraft.getInstance().player
        if (player != null && player.distanceToSqr(entity) > VIEWER_RANGE_SQ) return null
        val level = entity.level()
        advanceClock(level, active)
        val elapsed = (active.scaledTicks + active.scale * partialTick) / 20.0
        if (elapsed < 0.0) return null
        val clamped = elapsed.coerceAtMost(active.trajectory.duration)
        val at = active.trajectory.sampleAt(clamped)
        return Pose(
            toWorldPos(level, active, at.sample.position) ?: return null,
            toWorldNormal(level, active, at.sample.tangent).normalize(),
            toWorldNormal(level, active, at.sample.up).normalize()
        )
    }

    data class Pose(val position: Vec3, val tangent: Vec3, val up: Vec3 = Vec3(0.0, 1.0, 0.0))

    // Tracking packets can arrive before the structure. Keep wire coordinates
    // relative until it exists; meanwhile render the ordinary entity position.
    private fun toWorldPos(level: Level, session: Active, local: Vec3): Vec3? {
        if (session.subLevelId != null) {
            val sub = subLevel(level, session) ?: return null
            val plotPos = local.add(Vec3.atLowerCornerOf(sub.getPlot().getCenterBlock()))
            val out = sub.logicalPose().transformPosition(JOMLConversion.toJOML(plotPos), Vector3d())
            return JOMLConversion.toMojang(out)
        }
        if (session.contraptionEntityId != null) return contraption(level, session)?.toGlobalVector(local, 1.0f)
        return local
    }

    private fun toWorldNormal(level: Level, session: Active, local: Vec3): Vec3 {
        val sub = subLevel(level, session)
        if (sub != null) {
            val out = sub.logicalPose().transformNormal(JOMLConversion.toJOML(local), Vector3d())
            return JOMLConversion.toMojang(out).normalize()
        }
        val cp = contraption(level, session)
        if (cp != null) {
            val p = cp.toGlobalVector(local, 1.0f)
            val q = cp.toGlobalVector(Vec3.ZERO, 1.0f)
            val n = p.subtract(q).normalize()
            return if (n.lengthSqr() < 1.0E-12) local.normalize() else n
        }
        return local.normalize()
    }

    private fun subLevel(level: Level, session: Active): ClientSubLevel? {
        if (session.subLevelId == null) return null
        val container = SubLevelContainer.getContainer(level) ?: return null
        return container.getSubLevel(session.subLevelId) as? ClientSubLevel
    }

    private fun contraption(level: Level, session: Active): com.simibubi.create.content.contraptions.AbstractContraptionEntity? {
        val id = session.contraptionEntityId ?: return null
        return level.getEntity(id) as? com.simibubi.create.content.contraptions.AbstractContraptionEntity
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
