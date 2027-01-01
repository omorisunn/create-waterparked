package net.omori_sunny.create_waterparked.game.physics

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap
import net.minecraft.util.Mth
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame

/** Horizontal broad phase. Inserts preserve the ordering used to resolve overlapping mouths. */
internal class SlideColumns<T> {
    private val columns = Long2ObjectOpenHashMap<MutableList<T>>()
    private fun column(x: Double) = Mth.floor(x) shr 4

    fun add(box: AABB, value: T) {
        for (x in column(box.minX)..column(box.maxX)) for (z in column(box.minZ)..column(box.maxZ)) {
            val key = ChunkPos.asLong(x, z)
            val bucket = columns.get(key) ?: ArrayList<T>().also { columns.put(key, it) }
            bucket.add(value)
        }
    }

    fun nearby(point: Vec3): List<T> =
        columns.get(ChunkPos.asLong(column(point.x), column(point.z))).orEmpty()
}

/**
 * One tick's ordered edges. The exact sweep runs in local space and rejects moves over
 * MAX_TRAVEL. Inflate locally before transforming the corners, so rotation and scale
 * cannot hide an edge from the column containing the final world position.
 */
internal class SlideEntryIndex<T>(
    private val edges: List<T>,
    private val searchBox: (T) -> AABB
) {
    private var queries = 0
    private var index: SlideColumns<T>? = null

    fun nearby(point: Vec3): List<T> {
        // Most worlds have few slides or only one rider. Avoid building a grid for those.
        if (edges.size < 8 || ++queries < 4) return edges
        if (queries == 4) {
            val columns = SlideColumns<T>()
            for (edge in edges) {
                val box = searchBox(edge)
                // Extremely scaled contraptions can cover millions of chunks. Keep
                // the original ordered scan for the remainder of this tick instead.
                if (box.xsize !in 0.0..256.0 || box.zsize !in 0.0..256.0) return edges
                columns.add(box, edge)
            }
            index = columns
        }
        return index?.nearby(point) ?: edges
    }

    companion object {
        const val MAX_TRAVEL = 10.0
        const val EPSILON = .001
    }
}

/**
 * A client catching up after a slow frame can send several walking steps before
 * the next level Post. Keep the whole sweep for the lip test, but average its
 * displacement over the steps. Server-driven motion can have zero packets.
 */
internal fun measuredEntryVelocity(displacement: Vec3, packets: Int): Vec3 =
    displacement.scale(20.0 / packets.coerceAtLeast(1))

/** Reused per armed player. Ten client ticks can arrive in one render frame.
 * Trace the actual route through the lip, including a fall after crossing it.
 * Keep the cost bounded even when a server catches up with a long backlog. */
internal class PlayerEntrySteps {
    private val stops = arrayOfNulls<Vec3>(20)
    var count = 0
        private set

    fun accept(point: Vec3) {
        if (count < stops.size) stops[count] = point
        count++
    }

    fun reset() { count = 0 }

    // A server-side force or command can change the final point. In that case
    // fall back to the original sweep and the average accepted walking speed.
    fun segments(current: Vec3): Int =
        if (count in 2..stops.size && stops[count-1] == current) count else 1

    operator fun get(index: Int) = checkNotNull(stops[index])
}

/** The same entity motion can cross dozens of edges in one local coordinate space. */
internal class EntrySweep private constructor(val start: Vec3, val end: Vec3, val move: Vec3) {
    val bounds: AABB = AABB(start, end).inflate(SlideEntryIndex.EPSILON)

    companion object {
        fun between(start: Vec3, end: Vec3): EntrySweep? {
            val move = end.subtract(start)
            val maxTravel = SlideEntryIndex.MAX_TRAVEL
            if (move.lengthSqr() !in 1e-12..(maxTravel * maxTravel)) return null
            return EntrySweep(start, end, move)
        }
    }
}

/** Union the expanded samples without allocating a box per frame. */
internal fun entryBounds(frames: List<Frame>): AABB {
    var minX = Double.POSITIVE_INFINITY
    var minY = Double.POSITIVE_INFINITY
    var minZ = Double.POSITIVE_INFINITY
    var maxX = Double.NEGATIVE_INFINITY
    var maxY = Double.NEGATIVE_INFINITY
    var maxZ = Double.NEGATIVE_INFINITY
    for (frame in frames) {
        val r = frame.radius * frame.maxMultiplier + .5
        val c = frame.center
        minX = minOf(minX, c.x - r)
        minY = minOf(minY, c.y - r)
        minZ = minOf(minZ, c.z - r)
        maxX = maxOf(maxX, c.x + r)
        maxY = maxOf(maxY, c.y + r)
        maxZ = maxOf(maxZ, c.z + r)
    }
    return AABB(minX, minY, minZ, maxX, maxY, maxZ)
}
