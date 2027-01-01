package net.omori_sunny.create_waterparked.game

import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.resources.ResourceKey
import net.minecraft.util.Mth
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.omori_sunny.create_waterparked.game.physics.SlideSpace
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation
import java.util.Collections
import java.util.WeakHashMap

/** Server-thread registries. No value in this map may hold a level or an anchor entity. */
object SlideAnchorIndex {
    private val levels = WeakHashMap<Level, AnchorSections>()

    fun clear() = levels.clear()
    internal fun unload(level: Level) { levels.remove(level) }

    fun register(level: Level, pos: BlockPos) {
        val space = SlideSpace.ofLevelAndSub(level, pos)
        val anchors = levels.getOrPut(level) { AnchorSections(level.dimension()) }
        val previous = anchors.register(pos, space)
        if (previous == space) return
        if (previous != null) ServerWaterSimulation.markSpaceDirty(level, previous)
        ServerWaterSimulation.markSpaceDirty(level, space)
    }

    fun unregister(level: Level, pos: BlockPos) {
        val anchors = levels[level] ?: return
        val space = anchors.unregister(pos) ?: return
        if (anchors.isEmpty()) levels.remove(level)
        ServerWaterSimulation.markSpaceDirty(level, space)
    }

    fun all(level: Level): Set<BlockPos> = levels[level]?.all().orEmpty()

    fun all(level: Level, space: SlideSpace): Set<BlockPos> = levels[level]?.all(space).orEmpty()

    fun allInBounds(level: Level, space: SlideSpace, box: AABB): Set<BlockPos> =
        levels[level]?.inBounds(space, box).orEmpty()
}

/** Retain section/set traversal order at coincident joints. A drain can unregister
 * stale entries during a scan, so published snapshots must never be mutated. */
internal class AnchorSections(private val dimension: ResourceKey<Level>) {
    private data class Key(val dimension: ResourceKey<Level>, val space: SlideSpace, val section: Long)
    private class Members {
        var count = 0
        var snapshot: Set<BlockPos>? = null
    }

    private val positions = HashMap<BlockPos, SlideSpace>()
    private val sections = HashMap<Key, MutableSet<BlockPos>>()
    private val members = HashMap<SlideSpace, Members>()

    fun isEmpty() = positions.isEmpty()

    /** Returns the old space, including an unchanged registration. */
    fun register(pos: BlockPos, space: SlideSpace): SlideSpace? {
        val old = positions[pos]
        if (old == space) return old
        if (old != null) unregister(pos)
        val stable = pos.immutable()
        positions[stable] = space
        val key = Key(dimension, space, SectionPos.asLong(stable))
        sections.getOrPut(key) { HashSet() }.add(stable)
        val group = members.getOrPut(space, ::Members)
        group.snapshot = null
        group.count++
        return old
    }

    fun unregister(pos: BlockPos): SlideSpace? {
        val space = positions.remove(pos) ?: return null
        val key = Key(dimension, space, SectionPos.asLong(pos))
        val bucket = sections.getValue(key)
        bucket.remove(pos)
        if (bucket.isEmpty()) sections.remove(key)
        val group = members.getValue(space)
        group.snapshot = null
        if (--group.count == 0) members.remove(space)
        return space
    }

    fun all(): Set<BlockPos> = HashSet(positions.keys)

    fun all(space: SlideSpace): Set<BlockPos> {
        val group = members[space] ?: return emptySet()
        group.snapshot?.let { return it }
        val out = HashSet<BlockPos>()
        for ((key, set) in sections) if (key.space == space) out.addAll(set)
        return Collections.unmodifiableSet(out).also { group.snapshot = it }
    }

    fun inBounds(space: SlideSpace, box: AABB): Set<BlockPos> {
        if (space !in members) return emptySet()
        fun section(value: Double) = SectionPos.blockToSectionCoord(Mth.floor(value))
        val minX = section(box.minX)
        val minY = section(box.minY)
        val minZ = section(box.minZ)
        val maxX = section(box.maxX)
        val maxY = section(box.maxY)
        val maxZ = section(box.maxZ)
        val out = HashSet<BlockPos>()
        // Sparse worlds and wide transformed boxes are cheaper to scan by occupied section.
        val volume = (1.0 + maxX - minX) * (1.0 + maxY - minY) * (1.0 + maxZ - minZ)
        if (volume > sections.size) {
            for ((key, cells) in sections) {
                val packed = key.section
                if (key.space == space && SectionPos.x(packed) in minX..maxX &&
                    SectionPos.y(packed) in minY..maxY && SectionPos.z(packed) in minZ..maxZ) out.addAll(cells)
            }
        } else {
            for (x in minX..maxX) for (y in minY..maxY) for (z in minZ..maxZ) {
                val packed = SectionPos.asLong(x, y, z)
                sections[Key(dimension, space, packed)]?.let(out::addAll)
            }
        }
        return out
    }
}
