package net.omori_sunny.create_waterparked.content.roller

import com.sun.management.ThreadMXBean
import dev.ryanhcode.sable.companion.math.Pose3d
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.lang.management.ManagementFactory
import kotlin.random.Random

internal object RollerContactBoundsTest {
    private const val LOW = -1.3125
    private const val HIGH = 1.1875

    private class Case(index: Int, length: Int) {
        val facing = Direction.from2DDataValue(index % 4)
        val head = BlockPos(5_000_000 + index, 64, -6_000_000 - index)
        val pose = Pose3d().apply {
            val random = Random(735 + index)
            rotationPoint().set(head.x + .5, head.y + .125, head.z + .5)
            position().set(18.0, 70.0, -12.0)
            orientation().identity().rotateXYZ(index * .21, index * -.31, index * .14)
            scale().set(random.nextDouble(.5, 2.0), random.nextDouble(.5, 2.0), random.nextDouble(.5, 2.0))
        }
        val band = AABB(
            head.x.toDouble(), head.y + LOW, head.z.toDouble(), head.x + 1.0, head.y + HIGH, head.z + 1.0
        ).expandTowards(facing.stepX * (length - 1.0), 0.0, facing.stepZ * (length - 1.0))
        val rider = AABB(17.3, 70.025, -12.4, 18.6, 71.91, -11.72)
        val world = reference(band, null) { pose.transformPosition(it) }
        val local = reference(rider, head) { pose.transformPositionInverse(it) }
    }

    // The old Flywheel scan transformed each corner as an immutable Minecraft vector.
    private inline fun reference(box: AABB, origin: BlockPos?, transform: (Vec3) -> Vec3): AABB {
        var minX = Double.MAX_VALUE
        var minY = Double.MAX_VALUE
        var minZ = Double.MAX_VALUE
        var maxX = -Double.MAX_VALUE
        var maxY = -Double.MAX_VALUE
        var maxZ = -Double.MAX_VALUE
        for (x in doubleArrayOf(box.minX, box.maxX)) {
            for (y in doubleArrayOf(box.minY, box.maxY)) {
                for (z in doubleArrayOf(box.minZ, box.maxZ)) {
                    val p = transform(Vec3(x, y, z))
                    if (p.x < minX) minX = p.x
                    if (p.y < minY) minY = p.y
                    if (p.z < minZ) minZ = p.z
                    if (p.x > maxX) maxX = p.x
                    if (p.y > maxY) maxY = p.y
                    if (p.z > maxZ) maxZ = p.z
                }
            }
        }
        if (origin == null) return AABB(minX, minY, minZ, maxX, maxY, maxZ)
        return AABB(minX - origin.x, minY - origin.y, minZ - origin.z, maxX - origin.x, maxY - origin.y, maxZ - origin.z)
    }

    fun run() {
        for (length in intArrayOf(1, 2, 16, 64)) repeat(128) {
            val c = Case(it, length)
            check(RollerContactBounds.band(c.pose, c.head, c.facing, length, LOW, HIGH) == c.world)
            check(RollerContactBounds.local(c.pose, c.head, c.rider) == c.local)
            check(RollerContactBounds.band(null, c.head, c.facing, length, LOW, HIGH) == c.band)
            check(RollerContactBounds.local(null, c.head, c.rider) == c.rider.move(c.head.multiply(-1)))
        }
    }

    /** Time one moving contact band and one rider in the same pose. */
    fun benchmark() {
        val cases = Array(128) { Case(it, 1) }
        val world = arrayOfNulls<AABB>(cases.size)
        val local = arrayOfNulls<AABB>(cases.size)
        val clock = ManagementFactory.getThreadMXBean() as ThreadMXBean
        check(clock.isThreadCpuTimeEnabled && clock.isThreadAllocatedMemoryEnabled)
        val cpu = Array(2) { LongArray(15) }
        val allocated = Array(2) { LongArray(15) }
        val loops = 64
        repeat(27) { trial ->
            repeat(2) { order ->
                val route = (order + trial) % 2
                val bytes = clock.currentThreadAllocatedBytes
                val start = clock.currentThreadCpuTime
                repeat(loops) {
                    for (i in cases.indices) {
                        val c = cases[i]
                        if (route == 0) {
                            world[i] = reference(c.band, null) { c.pose.transformPosition(it) }
                            local[i] = reference(c.rider, c.head) { c.pose.transformPositionInverse(it) }
                        } else {
                            world[i] = RollerContactBounds.band(c.pose, c.head, c.facing, 1, LOW, HIGH)
                            local[i] = RollerContactBounds.local(c.pose, c.head, c.rider)
                        }
                    }
                }
                val elapsed = clock.currentThreadCpuTime - start
                val delta = clock.currentThreadAllocatedBytes - bytes
                for (i in cases.indices) check(world[i] == cases[i].world && local[i] == cases[i].local)
                if (trial >= 12) {
                    cpu[route][trial - 12] = elapsed
                    allocated[route][trial - 12] = delta
                }
            }
        }
        fun median(samples: LongArray) = samples.sortedArray()[7].toDouble() / (loops * cases.size)
        println("Contact projections CPU ns=${median(cpu[0])}->${median(cpu[1])} " +
            "bytes=${median(allocated[0])}->${median(allocated[1])}")
    }
}
