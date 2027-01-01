package net.omori_sunny.create_waterparked.content.attachment.cross_blade

import dev.ryanhcode.sable.Sable
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.*
import net.omori_sunny.create_waterparked.content.attachment.logistics.AttachmentAccess
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.game.flow.api.*
import java.util.IdentityHashMap
import java.util.UUID

/** Loaded hosts are indexed before the first water snapshot exists. Space and primary
 * orientation are therefore verified when materialising the sorted arc list, not on load. */
internal object BladeIndex {
    private val levels = IdentityHashMap<ServerLevel, State>()
    operator fun get(level: ServerLevel) = levels[level]
    fun clear() = levels.clear()
    fun unload(level: ServerLevel) { levels.remove(level) }
    data class PairKey(val low: Long, val high: Long)
    class State {
        val buckets = HashMap<PairKey, Bucket>()
        val active = HashSet<UUID>()
        val budget = BladeBudget()
    }

    fun register(level: ServerLevel, be: SlideAttachmentBlockEntity, low: Long, high: Long) {
        val bucket = levels.getOrPut(level) { State() }.buckets.getOrPut(PairKey(low, high)) { Bucket() }
        bucket.hosts.add(be)
        bucket.invalidate()
    }
    fun unregister(level: ServerLevel, be: SlideAttachmentBlockEntity, low: Long, high: Long) {
        val state = levels[level] ?: return
        val key = PairKey(low, high)
        val bucket = state.buckets[key] ?: return
        if (!bucket.hosts.remove(be)) return
        bucket.invalidate()
        if (bucket.hosts.isEmpty()) state.buckets.remove(key)
        if (state.buckets.isEmpty()) levels.remove(level)
    }

    class Station(val be: SlideAttachmentBlockEntity, val s: Double, val center: Vec3, val pos: SlideAttachmentPos) {
        val host = be.blockPos.asLong()
        val revision = be.bindingRev
        private val binding = be.entry!!
        private val t = binding.t
        fun bound(level: ServerLevel, edge: SlideEdgeKey) =
            be.bindingRev == revision && be.entry === binding && binding.t == t && live(level, be, edge)

        fun valid(level: ServerLevel, edge: SlideEdgeKey): Boolean {
            if (!bound(level,edge)) return false
            // A synchronous edit can precede publication of the next frozen geometry.
            // Recheck the actual wall, reach, clearance and curve only for crossed stations.
            val current = AttachmentAccess.resolve(level, ModSlideAttachments.CROSS_BLADE, pos, be.blockPos, be) ?: return false
            return current.curve.getPosition(pos.t.toDouble()).distanceToSqr(center) <= 1e-8
        }
    }

    private fun live(level: ServerLevel, be: SlideAttachmentBlockEntity, edge: SlideEdgeKey): Boolean {
        if (be.level !== level || be.type() !== ModSlideAttachments.CROSS_BLADE || !level.isLoaded(be.blockPos) ||
            level.getBlockEntity(be.blockPos) !== be || !SlideAttachmentManager.connected(level, be)) return false
        val sub = Sable.HELPER.getContaining(be)
        val entry = be.entry ?: return false
        if (Sable.HELPER.getContaining(level, entry.curveA) !== sub || Sable.HELPER.getContaining(level, entry.curveB) !== sub) return false
        return when (val space = edge.space) {
            is FlowSpaceKey.Main -> sub == null
            is FlowSpaceKey.SubLevel -> sub?.uniqueId == space.uuid
            else -> false
        }
    }

    class Bucket {
        val hosts = LinkedHashSet<SlideAttachmentBlockEntity>()
        private var key: SlideEdgeKey? = null
        private var revision = 0L
        private var length = 0.0
        private var stations = emptyList<Station>()
        fun invalidate() { key = null; stations = emptyList() }

        fun sorted(level: ServerLevel, field: SlideSurfaceField): List<Station> {
            val edge = field.edge
            if (key == edge && key?.primaryDirection == edge.primaryDirection && revision == field.geometryRev &&
                length == field.length) return stations
            val lookup = SlideAttachmentManager.arcAt ?: return emptyList()
            val a = BlockPos.of(edge.primaryStart)
            val b = BlockPos.of(edge.primaryEnd)
            if (!level.isLoaded(a) || !level.isLoaded(b)) return emptyList()
            val first = level.getBlockEntity(a) as? WaterslideAnchorBlockEntity ?: return emptyList()
            val second = level.getBlockEntity(b) as? WaterslideAnchorBlockEntity ?: return emptyList()
            val primary = first.anchorPeerCurvesView[b]?.takeIf { it.isPrimary } ?: return emptyList()
            val reverse = second.anchorPeerCurvesView[a] ?: return emptyList()
            val mirrored by lazy {
                !reverse.isPrimary && (0..4).all {
                    primary.getPosition(it * .25).distanceToSqr(reverse.getPosition(1 - it * .25)) <= 1e-8
                }
            }
            stations = hosts.mapNotNull { be ->
                val entry = be.entry ?: return@mapNotNull null
                if (!live(level, be, edge)) return@mapNotNull null
                val t = when {
                    entry.curveA == a && entry.curveB == b -> entry.t
                    entry.curveA == b && entry.curveB == a && mirrored -> 1f - entry.t
                    else -> return@mapNotNull null
                }
                val pos = SlideAttachmentPos(a, b, entry.site, t, entry.angle)
                val resolved = AttachmentAccess.resolve(level, ModSlideAttachments.CROSS_BLADE, pos, be.blockPos, be)
                    ?: return@mapNotNull null
                val arc = lookup(edge, t)?.takeIf { it in 0.0..field.length } ?: return@mapNotNull null
                Station(be, arc, resolved.curve.getPosition(t.toDouble()), pos)
            }.sortedWith(compareBy(Station::s, Station::host))
            key = edge; revision = field.geometryRev; length = field.length
            return stations
        }
    }
}
