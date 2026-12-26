package net.omori_sunny.create_waterparked.game.flow.api

import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceLocation
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/** Only World keys belong on the wire. Epoch identifies a world session, not a game tick. */
sealed interface FlowSpaceKey {
    sealed interface World : FlowSpaceKey {
        val epoch: Long
        val dimension: ResourceLocation
    }

    data class Main(override val epoch: Long, override val dimension: ResourceLocation) : World

    data class Contraption(
        override val epoch: Long, override val dimension: ResourceLocation,
        val contraptionId: UUID, val generation: Long = 0L
    ) : World

    data class SubLevel(override val epoch: Long, override val dimension: ResourceLocation, val uuid: UUID) : World

    /** Allocate once per (level identity, scene, replay). Never retain a Level here. */
    data class Ponder(val sceneToken: Long) : FlowSpaceKey {
        companion object {
            private val next = AtomicLong()
            @JvmStatic fun fresh() = Ponder(next.incrementAndGet())
        }
    }
}

/** Supply endpoints in primary order when publishing. A lookup may use either order.
 * Read direction from the returned field's edge, NOT from the lookup key or a map's key set. */
class SlideEdgeKey(val space: FlowSpaceKey, val primaryStart: Long, val primaryEnd: Long, val branch: Int = 0) {
    init { require(primaryStart != primaryEnd) }

    val minPacked = minOf(primaryStart, primaryEnd)
    val maxPacked = maxOf(primaryStart, primaryEnd)
    val primaryDirection: Int = if (primaryStart == minPacked) 1 else -1

    constructor(space: FlowSpaceKey, start: BlockPos, end: BlockPos, branch: Int = 0) :
        this(space, start.asLong(), end.asLong(), branch)

    override fun equals(other: Any?) = other is SlideEdgeKey && space == other.space &&
        minPacked == other.minPacked && maxPacked == other.maxPacked && branch == other.branch

    override fun hashCode() = ((space.hashCode() * 31 + minPacked.hashCode()) * 31 + maxPacked.hashCode()) * 31 + branch

    override fun toString() = "$space:$primaryStart->$primaryEnd#$branch"
}

enum class SlideEntryState { IDLE, ARMED, HOLDING, CAPTURE, RIDING, AIRBORNE, PAUSED_AT_DOOR, EXIT_GUARD }
enum class MotionOwner { VANILLA, FREE, SESSION, BOAT_ROOT, GRAB_BAR, CARGO }
