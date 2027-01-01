package net.omori_sunny.create_waterparked.content.river

import net.minecraft.util.StringRepresentable
import java.util.UUID
import kotlin.math.abs

/** One tide lamp lights at the start, two at the exit, and three to five for a finish. */
internal enum class SprintPhase(val progress: Int) : StringRepresentable {
    IDLE(0), TO_LEFT(3), TO_RIGHT(3), HIT_LEFT(6), HIT_RIGHT(6), BRONZE(9), SILVER(12), GOLD(15);

    val ready get() = progress == 6
    val won get() = progress >= 9
    override fun getSerializedName() = name.lowercase()
}

/** Coordinates relative to the centre of the target block, seen from the water. */
internal data class RiverPoint(val across: Double, val out: Double) {
    val inside get() = abs(across) <= 8.5 && out in 1.5..6.5

    companion object {
        fun from(x: Double, z: Double, stepX: Int, stepZ: Int) =
            RiverPoint(x * stepZ - z * stepX, x * stepX + z * stepZ)
    }
}

/**
 * One floating hull owns the run. Its crew can swap roles without saving player identities.
 * The server samples the hull on each shot and every four ticks in between. Never infer a pass
 * by joining shots through a teleport, a missing section of the river or an unloaded chunk.
 */
internal class RiverSprint private constructor(
    val boat: UUID, private val start: Long, first: RiverPoint
) {
    private val toRight = first.across < 0.0
    private var last = first
    private var seen = start
    private var crossed = false
    private var helped = false

    val elapsed get() = (seen - start).toInt()
    private val limit get() = if (helped) LIMIT + ASSIST else LIMIT
    val nextCheck get() = minOf(INTERVAL, limit - elapsed + 1)

    val phase: SprintPhase
        get() {
            val ready = crossed && (if (toRight) last.across else -last.across) >= MARK
            return if (toRight) {
                if (ready) SprintPhase.HIT_RIGHT else SprintPhase.TO_RIGHT
            } else {
                if (ready) SprintPhase.HIT_LEFT else SprintPhase.TO_LEFT
            }
        }

    fun observe(now: Long, point: RiverPoint): Boolean {
        if (!point.inside || now < seen || now - start > limit) return false
        val dt = now - seen
        if (dt > INTERVAL * 2) return false
        val dx = point.across - last.across
        val dz = point.out - last.out
        val reach = .65 + .65 * dt
        if (dx * dx + dz * dz > reach * reach) return false
        if (abs(point.across) <= 1.5) crossed = true
        if (!crossed && (point.across < 0.0) != toRight) return false
        last = point
        seen = now
        return true
    }

    /** A shore helper buys time once. A volley at launch cannot grant the bonus. */
    fun assist(): Boolean {
        if (helped || elapsed < 6) return false
        helped = true
        return true
    }

    fun award(): SprintPhase? = when {
        !phase.ready || elapsed < 6 -> null
        elapsed <= 40 -> SprintPhase.GOLD
        elapsed <= 80 -> SprintPhase.SILVER
        else -> SprintPhase.BRONZE
    }

    companion object {
        const val INTERVAL = 4
        const val LIMIT = 160
        const val ASSIST = 40
        const val HOLD = 40
        const val MARK = 2.0

        // Keep every tick exact on narrow displays: 1.50 can become 1.5, never 1.
        fun time(ticks: Int, columns: Int = 5): String {
            if (ticks !in 1..LIMIT + ASSIST || columns <= 0) return ""
            val exact = "${ticks / 20}.${(ticks % 20 * 5).toString().padStart(2, '0')}"
            if (exact.length <= columns) return exact
            return exact.trimEnd('0').trimEnd('.').takeIf { it.length <= columns }.orEmpty()
        }

        fun launch(boat: UUID, now: Long, point: RiverPoint): RiverSprint? =
            if (now >= 0 && point.inside && abs(point.across) >= MARK) RiverSprint(boat, now, point) else null
    }
}
