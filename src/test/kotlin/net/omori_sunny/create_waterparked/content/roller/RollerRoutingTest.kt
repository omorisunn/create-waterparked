package net.omori_sunny.create_waterparked.content.roller

import dev.ryanhcode.sable.companion.math.Pose3d
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.random.Random

object RollerRoutingTest {
    @JvmStatic fun main(args: Array<String>) {
        renderBounds()
        lowerLane()
        RollerContactBoundsTest.run()
        spacing()
        clock()
        partition()
        maintenance()
        RollerTargetTest.run()
        RollerModelTest.run()
        RollerFlickerTest.run()
        RollerLoadFramesTest.run()
        if ("--bounds-benchmark" in args) RollerContactBoundsTest.benchmark()
        if ("--benchmark" in args) RollerLaneBenchmark.run()
        if ("--target-benchmark" in args) RollerTargetBenchmark.run()
        println("PASS: roller bounds and offsets on all four headings, stable capped decks, independent lanes, reversal, mirror catch-up, six-slot interpolation, roller geometry and shaft clearance")
    }

    private fun maintenance() {
        val origin = BlockPos(-32, -57, -17)
        for (dir in Direction.Plane.HORIZONTAL) {
            val rows = List(20) { origin.relative(dir, it) }
            val checks = rows.map { head -> (0L until 20L).single { rollerMaintenanceDue(head, it) } }
            check(checks.toSet().size == 20)
            for (length in listOf(1, 2, 17, 64, 256)) for (hint in listOf(-1, 0, 4, length - 1, length)) {
                val order = (0 until length).sortedBy { it != hint }
                val visited = mutableListOf<Int>()
                var probes = 0
                fun loaded(p: BlockPos) = (if (dir.axis == Direction.Axis.X) p.x else p.z) shr 4 != -3
                val missing = findRollerMarker<Int>(origin, dir, length, hint, { probes++; loaded(it) }) { pos, i ->
                    check(pos == origin.relative(dir, i) && loaded(pos))
                    visited.add(i)
                    null
                }
                check(missing == null && visited == order.filter { loaded(origin.relative(dir, it)) })
                val chunks = (0 until length).map { origin.relative(dir, it) }.map { (it.x shr 4) to (it.z shr 4) }
                check(probes <= chunks.distinct().size + 1)
                if (hint == 0 && dir == Direction.EAST && length == 64) check(probes == 4)
                var reads = 0
                val hit = findRollerMarker(origin, dir, length, hint, { true }) { pos, i ->
                    reads++
                    if (i == order.first()) pos.immutable() else null
                }
                check(reads == 1 && hit == origin.relative(dir, order.first()))
            }
        }
    }

    private fun renderBounds() {
        val head = BlockPos(-132, 70, 211)
        for (heading in Direction.Plane.HORIZONTAL) for (length in listOf(1, 2, 64, 256)) {
            val box = RollerRenderBounds.deck(head, heading, length)
            check(box.ysize <= 5.0 && minOf(box.xsize, box.zsize) <= 4.0)
            val tail = Vec3.atCenterOf(head.relative(heading, length - 1))
            check(box.distanceToSqr(tail) == 0.0)
            check(box.distanceToSqr(tail.add(0.0, 70.0, 0.0)) > 64 * 64)
            val positions = listOf(-1.0, 0.0, .5, length - .5, length.toDouble(), length + 1.0)
            for (distance in positions) for (side in listOf(-.675, 0.0, .675)) {
                val x = head.x + .5 + heading.stepX * (distance - .5) + side * kotlin.math.abs(heading.stepZ)
                val z = head.z + .5 + heading.stepZ * (distance - .5) - side * kotlin.math.abs(heading.stepX)
                for (face in RollerDeckFace.entries) for (large in listOf(true, false)) {
                    val y = head.y + face.surface + face.lift * .25
                    val cargo = RollerRenderBounds.cargo(x, y, z, large)
                    check(cargo.minX >= box.minX && cargo.maxX <= box.maxX)
                    check(cargo.minY >= box.minY && cargo.maxY <= box.maxY)
                    check(cargo.minZ >= box.minZ && cargo.maxZ <= box.maxZ)
                }
            }
        }
    }

    private fun partition() {
        val origin = BlockPos(-257, 7, 271)
        for (facing in Direction.Plane.HORIZONTAL) for (cap in listOf(1, 2, 3, 16, 64, 256)) {
            // Build from either end, then fill a gap between two independent runs.
            val line = (0..cap * 2).map { origin.relative(facing, it) }
            val orders = listOf(line, line.reversed(), line.filterIndexed { i, _ -> i != cap } + line[cap])
            for (order in orders) {
                val owners = HashMap<BlockPos, BlockPos>()
                fun group(pos: BlockPos, dir: Direction): List<BlockPos> {
                    var queries = 0
                    val range = rollerPartition(cap) {
                        queries++
                        owners[pos.relative(dir, it)]
                    }
                    check(queries <= cap * 4 + 5) { "Unbounded search on a $cap-cell deck" }
                    check(0 in range && range.last - range.first < cap)
                    return range.map { pos.relative(dir, it) }
                }
                for (pos in order) {
                    owners[pos] = pos
                    val members = group(pos, facing)
                    for (cell in members) owners[cell] = members.first()
                }
                val expected = if (order[0] == line.last()) listOf(1, cap, cap) else
                    if (order.last() == line[cap]) listOf(cap, 1, cap) else listOf(cap, cap, 1)
                val groups = line.groupBy { owners.getValue(it) }.values
                check(groups.map { it.size } == expected)
                for (members in groups) for (cell in members) {
                    check(owners[cell] == members.first())
                    check(group(cell, facing) == members)
                    check(group(cell, facing.opposite) == members.reversed())
                }
            }
        }
        // Preserve an old controller after the server lowers the configured maximum.
        check(rollerPartition(3) { if (it in -1..2) origin else null }.isEmpty())
        check(rollerPartition(64) { null }.isEmpty())
        val motion = RollerMotion()
        check(motion.claimPassenger(4) && !motion.claimPassenger(4) && motion.claimPassenger(5))
    }

    private fun lowerLane() {
        val head = BlockPos(5_000_000, 16, -6_000_000)
        val pose = Pose3d()
        pose.rotationPoint().set(5_000_000.5, 16.0, -5_999_999.5)
        pose.position().set(8.0, 64.0, -3.0)
        for (angle in 0..16) {
            pose.orientation().identity().rotateXYZ(angle * .21, -angle * .15, angle * .05)
            for (facing in Direction.Plane.HORIZONTAL) for (length in listOf(1, 2, 16, 64)) {
                // Reference the old per-cell sweep, including inclined and inverted plots.
                var union: AABB? = null
                val strip = RollerLowerLane.bounds(pose, head, facing, length)
                for (offset in 0 until length) {
                    val cell = head.relative(facing, offset)
                    var band: AABB? = null
                    for (x in 0..1) for (y in listOf(-.6, .02)) for (z in 0..1) {
                        val p = pose.transformPosition(Vec3(cell.x + x.toDouble(), cell.y + y, cell.z + z.toDouble()))
                        val corner = AABB(p, p)
                        band = band?.minmax(corner) ?: corner
                    }
                    check(RollerLowerLane.bounds(pose, cell, facing) == band)
                    union = union?.minmax(requireNotNull(band)) ?: band
                    val foot = Vec3.atBottomCenterOf(cell).add(.0, -.25, .0)
                    val local = pose.transformPositionInverse(pose.transformPosition(foot))
                    check(RollerLowerLane.offset(head, facing, length, local) == offset) { "$facing, $offset of $length" }
                    check(RollerLowerLane.offset(head, facing, length, Vec3.atLowerCornerOf(cell)) == offset)
                }
                check(strip == union)
                val outside = Vec3.atCenterOf(head.relative(facing, length + 1))
                check(RollerLowerLane.offset(head, facing, length, outside) == length - 1)
            }
        }
    }

    private data class Load(val lower: Boolean, val pos: Float)

    private fun spacing() {
        val links = RollerNeighbours<Load>()
        val loads = List(24) { Load(it % 2 == 1, it / 2f) }
        fun build(items: List<Load>, positive: Boolean) = links.rebuild(items, positive, Load::lower, Load::pos)
        for (positive in listOf(false, true)) {
            val ordered = if (positive) loads.reversed() else loads
            check(build(ordered, positive))
            for ((index, load) in ordered.withIndex()) {
                // Each follower must see its own face even when moving against the drive.
                val same = loads.filter { it.lower == load.lower }
                check(links.ahead(index, 1f) === same.firstOrNull { it.pos > load.pos })
                check(links.ahead(index, -1f) === same.lastOrNull { it.pos < load.pos })
                check(links.ahead(index, 0f) == null)
            }
            check(!build(ordered.reversed(), positive))
        }
        // Identity is distinct even when the two loads have identical components and offsets.
        val one = Load(false, .5f)
        val two = one.copy()
        check(build(listOf(one, two), true))
        check(links.ahead(1, 1f) === one && links.ahead(0, 1f) == null)
        links.clear()
        check(links.ahead(1, 1f) == null)

        // Both faces may have the same offset. Check ordering using the actual
        // indices, including equal neighbours and lookups after leaders leave.
        val random = Random(48255)
        repeat(384) {
            val positive = random.nextBoolean()
            val queue = List(random.nextInt(0, 513)) {
                Load(random.nextBoolean(), random.nextInt(0, 129) / 2f)
            }.sortedBy { if (positive) -it.pos else it.pos }.toMutableList()
            check(build(queue, positive))
            val start = queue.toList()
            val iterator = queue.iterator()
            for ((index, item) in start.withIndex()) {
                check(iterator.next() === item)
                if (random.nextBoolean()) iterator.remove()
                fun neighbour(step: Int): Load? {
                    var cursor = index + step
                    while (cursor in start.indices) {
                        if (start[cursor].lower == item.lower) return start[cursor]
                        cursor += step
                    }
                    return null
                }
                check(links.ahead(index, 1f) === neighbour(if (positive) -1 else 1))
                check(links.ahead(index, -1f) === neighbour(if (positive) 1 else -1))
            }
            check(links.ahead(start.size, 1f) == null)
        }
    }

    private fun clock() {
        val server = RollerStepClock()
        val client = RollerStepClock()
        check(!server.hasStepped(1))
        check(server.steps(1, false) == 1 && server.steps(1, false) == 0)
        check(server.hasStepped(1) && !server.hasStepped(2))
        check(server.steps(7, false) == 1)
        check(client.steps(1, true) == 0)
        check(client.steps(7, true) == 6 && client.steps(7, true) == 0)
        check(client.steps(27, true) == 20)
        check(client.steps(48, true) == 0 && client.steps(49, true) == 1)
        client.keyframe(55)
        check(client.steps(55, true) == 0 && client.steps(56, true) == 1)
        check(client.steps(1, true) == 0 && client.steps(2, true) == 1)
        check(client.sourceTick == -1L)
        client.keyframe(20, 14)
        check(client.sourceTick == 14L && client.steps(20, true) == 0)
        check(client.steps(24, true) == 4 && client.sourceTick == 18L)
        client.keyframe(25, 13)
        check(client.sourceTick == 13L && client.steps(25, true) == 0)
        check(client.steps(66, true) == 0 && client.sourceTick == 13L)
    }
}
