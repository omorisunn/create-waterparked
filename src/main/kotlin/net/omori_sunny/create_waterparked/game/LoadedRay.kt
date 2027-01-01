package net.omori_sunny.create_waterparked.game

import net.minecraft.util.Mth
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3

/** LevelReader expects ordered box corners, even for rays travelling west, north or down. */
@Suppress("DEPRECATION")
internal fun Level.isRayLoaded(from: Vec3, to: Vec3): Boolean =
    checkRayBounds(from, to) { x0, y0, z0, x1, y1, z1 -> hasChunksAt(x0, y0, z0, x1, y1, z1) }

internal inline fun checkRayBounds(
    from: Vec3,
    to: Vec3,
    loaded: (Int, Int, Int, Int, Int, Int) -> Boolean
): Boolean {
    // BlockGetter.traverseBlocks extends both ends slightly. At an exact chunk boundary
    // a clip can therefore read the chunk immediately behind its starting point.
    val dx = kotlin.math.abs(to.x - from.x) * 1e-7
    val dy = kotlin.math.abs(to.y - from.y) * 1e-7
    val dz = kotlin.math.abs(to.z - from.z) * 1e-7
    if (!dx.isFinite() || !dy.isFinite() || !dz.isFinite()) return false
    return loaded(
        Mth.floor(minOf(from.x, to.x) - dx), Mth.floor(minOf(from.y, to.y) - dy), Mth.floor(minOf(from.z, to.z) - dz),
        Mth.floor(maxOf(from.x, to.x) + dx), Mth.floor(maxOf(from.y, to.y) + dy), Mth.floor(maxOf(from.z, to.z) + dz)
    )
}
