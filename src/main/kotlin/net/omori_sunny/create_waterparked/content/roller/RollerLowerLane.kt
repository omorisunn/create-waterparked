package net.omori_sunny.create_waterparked.content.roller

import dev.ryanhcode.sable.companion.math.Pose3dc
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.util.Mth
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/** The pickup strip under a hinged run. Both the strip and a single cell are local boxes. */
internal object RollerLowerLane {
    private const val REACH = .6
    private const val TOUCH = .02

    fun offset(head: BlockPos, facing: Direction, length: Int, foot: Vec3): Int {
        // Floor in plot coordinates before projecting, so the integer edges of west/north
        // cells are owned by the same block as in a normal block lookup.
        val dx = Mth.floor(foot.x) - head.x
        val dz = Mth.floor(foot.z) - head.z
        return (dx * facing.stepX + dz * facing.stepZ).coerceIn(0, length - 1)
    }

    fun bounds(pose: Pose3dc, head: BlockPos, facing: Direction, length: Int = 1): AABB =
        RollerContactBounds.band(pose, head, facing, length, -REACH, TOUCH)
}
