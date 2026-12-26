package net.omori_sunny.create_waterparked.client.editor

import dev.ryanhcode.sable.companion.math.Pose3dc
import dev.silvergold.simulatedcoasters.client.track.CoasterAnchorClientSpace
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.game.flow.api.ClientToolArbiter.Candidate
import net.omori_sunny.create_waterparked.game.flow.api.ClientToolArbiter.Decision
import net.omori_sunny.create_waterparked.game.flow.api.SlideAnchorLiftContract
import kotlin.math.sqrt

/** A missing focus (e.g. menu or lost window) has no session and cannot release a drag. */
internal data class HandleSession(val slot: Int, val stackId: Long, val epoch: Long, val space: String, val revision: Long)

/** A repeat use event is not a new press, even if the first owner was the Coasters tick. */
internal class HandleUse<T : Any> {
    enum class Edge { IDLE, HOLD, RELEASE, CANCEL }
    var owner: T? = null
        private set
    private var released: T? = null
    private var keyUp = false
    private var missed = false
    var blocked = false
        private set
    val canGrab get() = !blocked && !missed

    fun begin(value: T): Boolean {
        if (!canGrab) return false
        released = null
        owner = value
        blocked = true
        return true
    }

    fun rejectPress() { released = null; blocked = true }

    // A miss blocks only another grab, never the original use action or its repeats.
    fun missPress() { missed = true }

    fun keyReleased() {
        keyUp = owner != null
        missed = false
        if (owner == null) blocked = false
    }

    /** Both senders run later in the same client tick. No carry-over on cancellation or key repeat. */
    fun takeRelease(): T? = released.also { released = null }

    fun tick(down: Boolean, valid: Boolean): Edge {
        released = null
        val repressed = keyUp && down
        keyUp = false
        if (!down) {
            blocked = false
            missed = false
        }
        if (owner == null) return Edge.IDLE
        if (valid && !repressed && down) return Edge.HOLD
        if (valid && !repressed) released = owner
        owner = null
        return if (released != null) Edge.RELEASE else Edge.CANCEL
    }
}

/** Track the next obstacle too: the active tube can hide a second tube on the same ray. */
internal class HandleObstacles(reach: Double) {
    var limit = reach
        private set

    fun wall(depth: Double, active: Boolean) {
        if (!active) limit = minOf(limit, depth)
    }
}

internal object ToolDepthRules {
    const val EPS = 1e-5

    fun obstacleDepth(eye: Vec3, location: Vec3, pose: Pose3dc?) =
        eye.distanceTo(CoasterAnchorClientSpace.toRenderWorld(pose, location))

    fun handleDepth(eye: Vec3, end: Vec3, tip: Vec3, radius: Double, limit: Double): Double? {
        val segment = end.subtract(eye)
        val length = segment.length()
        if (!length.isFinite() || length < EPS || !radius.isFinite() || radius <= 0.0) return null
        val delta = tip.subtract(eye)
        val along = delta.dot(segment) / length
        val disc = along * along - delta.lengthSqr() + radius * radius
        if (!disc.isFinite() || disc < 0.0) return null
        val half = sqrt(disc)
        if (along + half < 0.0) return null
        return (along - half).coerceAtLeast(0.0).takeIf { it <= minOf(length, limit) + EPS }
    }

    fun liftTip(center: Vec3, normal: Vec3): Vec3 = center.add(normal.normalize().scale(SlideAnchorLiftContract.HANDLE_OFFSET))

    fun validPreview(valid: Boolean, target: Vec3): Boolean = valid && target.lengthSqr().isFinite()

    @JvmStatic fun validExtension(blocks: Float): Boolean = blocks.isFinite() && blocks >= 0f

    fun winner(limit: Double, candidates: List<Candidate>): Candidate? {
        val nearest = candidates.filter { it.decision != Decision.Pass && it.depth <= limit + EPS }
            .minOfOrNull { it.depth } ?: return null
        return candidates.asSequence().filter { it.decision != Decision.Pass && it.depth <= minOf(limit,nearest) + EPS }
            .minWithOrNull(compareBy<Candidate> { it.priority }.thenBy { it.owner })
    }
}
