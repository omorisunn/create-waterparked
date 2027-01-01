package net.omori_sunny.create_waterparked.content.roller

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.ChunkPos

/** One clock per inventory, shared by the block tick, renderer and client plot tick. */
internal class RollerStepClock {
    private var previous = Long.MIN_VALUE

    /** Server time represented by the current pair of client samples.
     * It can step back on receipt even when the local renderer clock advances. */
    var sourceTick = -1L
        private set

    fun keyframe(now: Long, sent: Long = -1L) {
        previous = now
        sourceTick = sent
    }

    fun hasStepped(now: Long): Boolean = previous == now

    fun steps(now: Long, client: Boolean): Int {
        val last = previous
        previous = now
        if (now == last) return 0
        if (!client) return 1
        // A new client copy starts at its keyframe. Don't extrapolate across a long pause.
        if (last == Long.MIN_VALUE) return 0
        val lag = now - last
        if (lag !in 1..20L) return 0
        if (sourceTick >= 0) sourceTick += lag
        return lag.toInt()
    }
}

/**
 * Adjacent loads on the same face, indexed in the order they enter a tick.
 * A load may roll against the drive. Keep both neighbours, including the
 * original reference to a leader that moves or exits before its follower.
 */
internal class RollerNeighbours<T : Any> {
    private var links = emptyArray<Any?>()
    private var size = 0

    fun clear() {
        links.fill(null, 0, size * 2)
        size = 0
    }

    @Suppress("UNCHECKED_CAST")
    fun ahead(index: Int, movement: Float): T? = when {
        index !in 0 until size -> null
        movement > 0f -> links[2 * index] as T?
        movement < 0f -> links[2 * index + 1] as T?
        else -> null
    }

    /** Faces can interleave in any order, but each must be in travel order. */
    inline fun rebuild(loads: List<T>, positive: Boolean, lowerFace: (T) -> Boolean, offset: (T) -> Float): Boolean {
        if (size != 0) clear()
        size = loads.size
        if (size * 2 > links.size) links = arrayOfNulls(maxOf(size * 2, links.size * 2))

        val front = if (positive) 0 else 1
        var upper = -1
        var lower = -1
        for (index in loads.indices) {
            val load = loads[index]
            val bottom = lowerFace(load)
            val previous = if (bottom) lower else upper
            if (previous >= 0) {
                val leader = loads[previous]
                val a = offset(leader)
                val b = offset(load)
                if (positive && a < b || !positive && a > b) {
                    clear()
                    return false
                }
                links[2 * index + front] = leader
                links[2 * previous + 1 - front] = load
            }
            if (bottom) lower = index else upper = index
        }
        return true
    }
}

/**
 * Keep the queried cell and its whole existing deck. Adjacent decks join only as a unit,
 * so extending either end never steals the middle of an inventory from another controller.
 * Offsets increase along the desired facing. A new cell has its own position as owner.
 */
internal fun rollerPartition(limit: Int, ownerAt: (Int) -> BlockPos?): IntRange {
    val owner = ownerAt(0) ?: return IntRange.EMPTY
    var first = 0
    var last = 0
    while (ownerAt(first - 1) == owner) {
        // A server may have lowered its cap since saving. Leave an oversized deck intact.
        if (last - first + 1 >= limit) return IntRange.EMPTY
        first--
    }
    while (ownerAt(last + 1) == owner) {
        if (last - first + 1 >= limit) return IntRange.EMPTY
        last++
    }

    fun join(step: Int) {
        while (last - first + 1 < limit) {
            val next = if (step < 0) first - 1 else last + 1
            val neighbour = ownerAt(next) ?: return
            var size = 1
            while (ownerAt(next + step * size) == neighbour) {
                if (last - first + 1 + size >= limit) return
                size++
            }
            if (step < 0) first -= size else last += size
        }
    }

    join(-1)
    join(1)
    return first..last
}

/** Each row checks once a second. Adjacent heads spread their checks over different ticks. */
internal fun rollerMaintenanceDue(pos: BlockPos, now: Long): Boolean =
    (now + pos.x + 3L * pos.y + 7L * pos.z) % 20L == 0L

/**
 * Check the last known hinge first, then walk the rest of the row in order.
 * The position passed to [inspect] is borrowed. Copy it when retaining a hit.
 */
internal inline fun <T : Any> findRollerMarker(
    start: BlockPos, facing: Direction, length: Int, preferred: Int,
    loaded: (BlockPos) -> Boolean,
    inspect: (BlockPos, Int) -> T?
): T? {
    if (length <= 0) return null
    if (length == 1) return if (loaded(start)) inspect(start, 0) else null
    val first = if (preferred in 0 until length) preferred else 0
    val cursor = BlockPos.MutableBlockPos()
    var chunk = Long.MIN_VALUE
    var available = false
    for (step in 0 until length) {
        val offset = when {
            step == 0 -> first
            step <= first -> step - 1
            else -> step
        }
        cursor.set(start.x + facing.stepX * offset, start.y, start.z + facing.stepZ * offset)
        val next = ChunkPos.asLong(cursor.x shr 4, cursor.z shr 4)
        if (next != chunk) {
            chunk = next
            available = loaded(cursor)
        }
        if (available) inspect(cursor, offset)?.let { return it }
    }
    return null
}
