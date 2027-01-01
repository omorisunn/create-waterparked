package net.omori_sunny.create_waterparked.game.physics

import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.omori_sunny.create_waterparked.game.AnchorSections
import net.minecraft.world.phys.Vec3
import kotlin.random.Random

/** Compare the ordered exact hits with and without the server entry broad phase. */
object SlideEntryIndexTest {
    private fun checkBatchedWalking() {
        val step = Vec3(0.0, 0.0, .21585)
        val at = Vec3(53.5, -38.0, 41.95)
        for (n in 1..10) {
            val sweep = checkNotNull(EntrySweep.between(at, at.add(step.scale(n.toDouble()))))
            check(sweep.start.z < 42 && sweep.end.z > 42)
            val measured = measuredEntryVelocity(sweep.move, n)
            check(measured.distanceTo(step.scale(20.0)) < 1e-10)
            // Apply the default entry impulse once, independently of packet count.
            check(kotlin.math.abs(measured.z + .35 * 20 - 11.317) < 1e-10)
        }
        // A slow frame lets the player walk past the mouth and fall through
        // its visual floor. The chord between game ticks misses the opening.
        val steps = PlayerEntrySteps()
        val start = Vec3(53.5,-38.0,41.40)
        val lip = 42.0
        repeat(3) { steps.accept(start.add(step.scale(it + 1.0))) }
        val floor = Vec3(53.5,-40.0,43.55)
        steps.accept(Vec3(53.5,-38.91,43.14))
        steps.accept(floor)
        check(steps.segments(floor) == 5)
        check(steps.segments(floor.add(.0,.25,.0)) == 1)
        check(start.lerp(floor,(lip-start.z)/(floor.z-start.z)).y < -38.5)
        val entry = (1 until steps.segments(floor)).first { steps[it-1].z < lip && steps[it].z >= lip }
        check(steps[entry].y == -38.0)
        check(measuredEntryVelocity(steps[entry].subtract(steps[entry-1]),1).distanceTo(step.scale(20.0)) < 1e-10)
        steps.reset()
        check(steps.count == 0 && steps.segments(floor) == 1)
        repeat(40) { steps.accept(floor) }
        check(steps.segments(floor) == 1 && steps.count == 40)
        val fast = Vec3(-1.2, -.5, .3)
        for (n in listOf(-1, 0, 1)) check(measuredEntryVelocity(fast, n) == fast.scale(20.0))
        val previous = Int.MAX_VALUE - 1
        val now = Int.MIN_VALUE + 1
        check(measuredEntryVelocity(step.scale(3.0), now - previous).distanceTo(step.scale(20.0)) < 1e-10)
    }

    @JvmStatic fun main(args: Array<String>) {
        checkAnchorSections()
        checkBatchedWalking()
        val random = Random(12345)
        val boxes = List(256) { i ->
            val center = Vec3(((i % 16) - 8) * 32.0, 0.0, ((i / 16) - 8) * 32.0)
            AABB(center, center).inflate(random.nextDouble(1.0, 24.0))
        }
        val ids = boxes.indices.toList()
        var candidates = 0
        var total = 0
        for (scale in listOf(.25, 1.0, 2.5)) {
            // Rotated around Y, translated across the negative chunk boundary.
            fun world(v: Vec3) = Vec3(-v.z * scale - 16, v.y * scale, v.x * scale)
            val index = SlideEntryIndex(ids) { i ->
                val box = boxes[i].inflate(SlideEntryIndex.MAX_TRAVEL + SlideEntryIndex.EPSILON)
                AABB(world(Vec3(box.minX, box.minY, box.minZ)), world(Vec3(box.maxX, box.maxY, box.maxZ)))
            }
            repeat(4096) { n ->
                val box = boxes[n % boxes.size]
                val start = Vec3(box.maxX, 0.0, box.center.z)
                val end = if (n % 3 == 0) start.add(10.0, 0.0, 0.0)
                    else start.add(random.nextDouble(-6.0, 6.0), 0.0, random.nextDouble(-6.0, 6.0))
                val swept = AABB(start, end).inflate(SlideEntryIndex.EPSILON)
                val motion = checkNotNull(EntrySweep.between(start, end))
                check(motion.start == start && motion.end == end && motion.move == end.subtract(start))
                check(motion.bounds == swept)
                val nearby = index.nearby(world(end))
                fun hits(list: List<Int>) = list.filter { boxes[it].intersects(swept) }
                check(hits(nearby) == hits(ids)) { "Changed exact hit order at $end, scale $scale" }
                candidates += nearby.size
                total += ids.size
            }
        }
        check(candidates < total / 5)
        for (distance in listOf(.0, 1e-8, 10.00001, Double.NaN, Double.POSITIVE_INFINITY))
            check(EntrySweep.between(Vec3.ZERO, Vec3(.0, distance, .0)) == null)
        check(EntrySweep.between(Vec3.ZERO, Vec3(10.0, .0, .0)) != null)
        val giant = SlideEntryIndex(ids) { AABB(Vec3.ZERO, Vec3(1e8, 1.0, 1e8)) }
        repeat(10) { check(giant.nearby(Vec3.ZERO) === ids) }
        val tiny = SlideEntryIndex(listOf(1, 2)) { error("Unnecessary small grid") }
        repeat(10) { check(tiny.nearby(Vec3.ZERO).size == 2) }
        println("Slide entry: $candidates of $total candidates, identical ordered sweep hits")
    }

    private fun checkAnchorSections() {
        val registry = ResourceKey.createRegistryKey<Level>(ResourceLocation.parse("test:dimension"))
        val dim = ResourceKey.create(registry, ResourceLocation.parse("test:overworld"))
        val index = AnchorSections(dim)
        val otherWorld = AnchorSections(dim)
        val main = SlideSpace.Main
        val sub = SlideSpace.SubLevel(java.util.UUID(2L, 7L))
        val mutable = BlockPos.MutableBlockPos(-16, 32, -17)
        val first = mutable.immutable()
        check(index.register(mutable, main) == null)
        mutable.move(50, 8, 20)
        val original = index.all(main)
        check(original == setOf(first) && original === index.all(main))
        check(index.register(first, main) == main && original === index.all(main))
        check(index.register(first, sub) == main && index.all(main).isEmpty())
        check(original == setOf(first) && index.all(sub) == original)
        check(otherWorld.all().isEmpty() && otherWorld.isEmpty())
        check(runCatching { (original as MutableSet<BlockPos>).clear() }.isFailure)
        check(index.unregister(first) == sub && index.unregister(first) == null && index.isEmpty())

        val random = Random(6213)
        val entries = HashMap<BlockPos, SlideSpace>()
        repeat(1024) {
            val p = BlockPos(random.nextInt(-1500, 1500), random.nextInt(-64, 320), random.nextInt(-1500, 1500))
            val owner = if (random.nextBoolean()) main else sub
            check(index.register(p, owner) == entries.put(p, owner))
        }
        // A local query includes every anchor in a touched section, as in the server broad phase.
        for ((p, space) in entries) {
            val section = SectionPos.asLong(p)
            val expected = entries.filter { (pos, owner) -> owner == space && SectionPos.asLong(pos) == section }.keys
            val centre = Vec3.atCenterOf(p)
            check(index.inBounds(space, AABB(centre, centre)) == expected)
        }
        val wide = AABB(-29999800.0, -2047.0, -29999800.0, 29999800.0, 2047.0, 29999800.0)
        for (owner in listOf(main, sub)) {
            val snapshot = index.all(owner)
            check(index.inBounds(owner, wide) == entries.filterValues { it == owner }.keys)
            for (pos in snapshot) check(index.unregister(pos) == owner)
            check(index.all(owner).isEmpty() && snapshot.isNotEmpty())
        }
        check(index.isEmpty())
    }
}
