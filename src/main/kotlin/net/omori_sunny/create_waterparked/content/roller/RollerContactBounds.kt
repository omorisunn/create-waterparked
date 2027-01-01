package net.omori_sunny.create_waterparked.content.roller

import dev.ryanhcode.sable.companion.math.Pose3dc
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.AABB
import org.joml.Vector3d

/** Shared by lower-face pickup and the Flywheel rider scan. */
internal object RollerContactBounds {
    fun band(pose: Pose3dc?, head: BlockPos, facing: Direction, length: Int, low: Double, high: Double): AABB {
        val dx = facing.stepX * (length - 1.0)
        val dz = facing.stepZ * (length - 1.0)
        val x0 = head.x + minOf(0.0, dx)
        val x1 = head.x + 1.0 + maxOf(0.0, dx)
        val z0 = head.z + minOf(0.0, dz)
        val z1 = head.z + 1.0 + maxOf(0.0, dz)
        val y0 = head.y + low
        val y1 = head.y + high
        if (pose == null) return AABB(x0, y0, z0, x1, y1, z1)
        return project(x0, y0, z0, x1, y1, z1, null) { pose.transformPosition(it) }
    }

    fun local(pose: Pose3dc?, head: BlockPos, bounds: AABB): AABB {
        if (pose == null) return AABB(
            bounds.minX - head.x, bounds.minY - head.y, bounds.minZ - head.z,
            bounds.maxX - head.x, bounds.maxY - head.y, bounds.maxZ - head.z
        )
        return project(bounds.minX, bounds.minY, bounds.minZ, bounds.maxX, bounds.maxY, bounds.maxZ, head) {
            pose.transformPositionInverse(it)
        }
    }

    // Preserve Sable's exact order of operations at large plot coordinates.
    // One local vector visits all eight corners without arrays or cross-thread state.
    private inline fun project(
        x0: Double, y0: Double, z0: Double, x1: Double, y1: Double, z1: Double,
        origin: BlockPos?, transform: (Vector3d) -> Vector3d
    ): AABB {
        val corner = Vector3d()
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var minZ = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        var maxZ = Double.NEGATIVE_INFINITY
        for (i in 0..7) {
            corner.set(if (i and 4 == 0) x0 else x1, if (i and 2 == 0) y0 else y1, if (i and 1 == 0) z0 else z1)
            val p = transform(corner)
            minX = minOf(minX, p.x)
            minY = minOf(minY, p.y)
            minZ = minOf(minZ, p.z)
            maxX = maxOf(maxX, p.x)
            maxY = maxOf(maxY, p.y)
            maxZ = maxOf(maxZ, p.z)
        }
        if (origin == null) return AABB(minX, minY, minZ, maxX, maxY, maxZ)
        return AABB(minX - origin.x, minY - origin.y, minZ - origin.z, maxX - origin.x, maxY - origin.y, maxZ - origin.z)
    }
}
