package net.omori_sunny.create_waterparked.game

import net.omori_sunny.create_waterparked.game.physics.SlideSpace
import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.resources.ResourceKey
import net.minecraft.util.Mth
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB

object SlideAnchorIndex {
    private data class Key(
        val dim: ResourceKey<Level>,
        val space: SlideSpace,
        val section: Long
    )

    private val anchors = HashMap<Key, MutableSet<BlockPos>>()
    private val registered = java.util.IdentityHashMap<Level,MutableMap<BlockPos,SlideSpace>>()

    fun clear() { registered.clear(); anchors.clear(); snapshots.clear() }
    // Immutable snapshots: draining may unregister a stale anchor during iteration. Keep
    // the old section/set order, which also resolves ties at coincident tube joints.
    private val snapshots = HashMap<ResourceKey<Level>, MutableMap<SlideSpace, Set<BlockPos>>>()

    private fun keyOf(level: Level, space: SlideSpace, pos: BlockPos): Key =
        Key(
            level.dimension(),
            space,
            SectionPos.asLong(
                SectionPos.blockToSectionCoord(pos.x),
                SectionPos.blockToSectionCoord(pos.y),
                SectionPos.blockToSectionCoord(pos.z)
            )
        )

    fun register(level: Level, pos: BlockPos) {
        val space = SlideSpace.ofLevelAndSub(level, pos)
        if (registered[level]?.get(pos)?.let { it != space } == true) unregister(level,pos)
        registered.getOrPut(level) { HashMap() }[pos.immutable()] = space
        if (anchors.getOrPut(keyOf(level, space, pos)) { HashSet() }.add(pos.immutable())) {
            snapshots[level.dimension()]?.remove(space)
            net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation.markSpaceDirty(level,space)
        }
    }

    fun unregister(level: Level, pos: BlockPos) {
        val space = registered[level]?.remove(pos) ?: return
        if (registered[level]?.isEmpty() == true) registered.remove(level)
        net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation.markSpaceDirty(level,space)
        val key = keyOf(level, space, pos)
        val set = anchors[key] ?: return
        if (set.remove(pos)) snapshots[level.dimension()]?.remove(space)
        if (set.isEmpty()) anchors.remove(key)
    }

    fun all(level: Level): Set<BlockPos> {
        val out = HashSet<BlockPos>()
        for ((key, set) in anchors) {
            if (key.dim == level.dimension()) out.addAll(set)
        }
        return out
    }

    fun all(level: Level, space: SlideSpace): Set<BlockPos> {
        val bySpace = snapshots.getOrPut(level.dimension()) { HashMap() }
        bySpace[space]?.let { return it }
        val out = HashSet<BlockPos>()
        for ((key, set) in anchors) {
            if (key.dim == level.dimension() && key.space == space) out.addAll(set)
        }
        if (out.isEmpty()) return emptySet()
        return java.util.Collections.unmodifiableSet(out).also { bySpace[space] = it }
    }

    fun allInBounds(level: Level, space: SlideSpace, box: AABB): Set<BlockPos> {
        val out = HashSet<BlockPos>()
        val minX = SectionPos.blockToSectionCoord(Mth.floor(box.minX))
        val minY = SectionPos.blockToSectionCoord(Mth.floor(box.minY))
        val minZ = SectionPos.blockToSectionCoord(Mth.floor(box.minZ))
        val maxX = SectionPos.blockToSectionCoord(Mth.floor(box.maxX))
        val maxY = SectionPos.blockToSectionCoord(Mth.floor(box.maxY))
        val maxZ = SectionPos.blockToSectionCoord(Mth.floor(box.maxZ))
        for (x in minX..maxX) {
            for (y in minY..maxY) {
                for (z in minZ..maxZ) {
                    val section = SectionPos.asLong(x, y, z)
                    val key = Key(level.dimension(), space, section)
                    anchors[key]?.let(out::addAll)
                }
            }
        }
        return out
    }
}
