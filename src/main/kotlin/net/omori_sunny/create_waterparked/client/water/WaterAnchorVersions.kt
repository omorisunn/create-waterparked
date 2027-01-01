package net.omori_sunny.create_waterparked.client.water

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey

/** Immutable per-space lookup published with the curves. Zero always means absent.
 * Removing the last incident edge thus invalidates even a visual that skipped several updates. */
internal class WaterAnchorVersions private constructor(private val entries: Long2IntOpenHashMap) {
    operator fun get(pos: Long): Int = entries.get(pos)

    companion object {
        fun <T : Any> update(previous: WaterAnchorVersions?, old: Map<SlideEdgeKey,T>,
                             next: Map<SlideEdgeKey,T>, revision: Int): WaterAnchorVersions? {
            require(revision != 0)
            if (old.size == next.size && next.all { (key,value) -> old[key] === value }) return null

            val expected = if (previous != null && old.size == next.size) previous.entries.size else 2*next.size
            val versions = Long2IntOpenHashMap(expected)
            var common = 0
            for ((edge,curve) in next) {
                val prior = old[edge]
                if (prior != null) common++
                val a = edge.primaryStart
                val b = edge.primaryEnd
                if (prior === curve && previous != null) {
                    versions.putIfAbsent(a,previous[a])
                    versions.putIfAbsent(b,previous[b])
                } else {
                    versions.put(a,revision)
                    versions.put(b,revision)
                }
            }
            // A removed branch changes the shared anchor even if its surviving
            // neighbours reused every curve. Never reinsert an orphan endpoint.
            if (common < old.size) for (edge in old.keys) if (edge !in next) {
                versions.replace(edge.primaryStart,revision)
                versions.replace(edge.primaryEnd,revision)
            }
            return WaterAnchorVersions(versions)
        }
    }
}
