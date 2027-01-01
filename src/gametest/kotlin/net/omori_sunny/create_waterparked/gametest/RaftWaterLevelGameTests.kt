package net.omori_sunny.create_waterparked.gametest

import com.sun.management.ThreadMXBean
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.tags.FluidTags
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LiquidBlock
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.raft.raftWaterLevel
import java.lang.management.ManagementFactory
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RaftWaterLevelGameTests {
    // Retain the original per-block lookup as a reference for both hull sizes.
    private fun reference(level: Level, hull: AABB): Double {
        var surface = Double.NEGATIVE_INFINITY
        val box = hull.deflate(1e-6)
        for (pos in BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY - .025, box.minZ),
                BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            if (!level.hasChunkAt(pos)) continue
            val fluid = level.getFluidState(pos)
            if (!fluid.`is`(FluidTags.WATER)) continue
            val top = pos.y + fluid.getHeight(level, pos).toDouble()
            if (top >= box.minY - .025) surface = maxOf(surface, top)
        }
        return surface
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun raftWaterLevelAcrossChunks(test: GameTestHelper) {
        val level = test.level
        val origin = Vec3.atLowerCornerOf(test.absolutePos(BlockPos(0, 1, 0)))
        for (x in 0..18) for (z in 0..18) {
            val pos = BlockPos(x, 1, z)
            test.setBlock(pos.below(), Blocks.STONE)
            if (x == 0 || x == 18 || z == 0 || z == 18) {
                test.setBlock(pos, Blocks.STONE)
            } else {
                val elevation = if (x > 11) x * z % 8 else 0
                test.setBlock(pos, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, elevation))
                if (x > 11 && x * z % 5 == 1) test.setBlock(pos.above(), Blocks.WATER)
            }
        }

        val random = Random(907514)
        fun hull(width: Double, i: Int, mixed: Boolean, dry: Boolean = false): AABB {
            val angle = if (i % 8 == 0) 0.0 else random.nextDouble() * Math.PI
            val x = 2 + random.nextDouble() * if (mixed) 15.0 else 8.0
            val z = 2 + random.nextDouble() * 15.0
            val y = if (dry) 2.5 else if (mixed) random.nextDouble() * 2 - .125 else 8.0 / 9 - .0625
            val c = abs(cos(angle))
            val s = abs(sin(angle))
            return AABB.ofSize(origin.add(x, y + .09375, z), 2 * c + width * s, .1875, 2 * s + width * c)
        }

        fun verify(box: AABB) {
            val expected = reference(level, box)
            val actual = raftWaterLevel(level, box)
            check(actual == expected) { "Raft surface at $box was $actual, expected $expected" }
        }
        repeat(8192) { verify(hull(if (it % 2 == 0) 1.0 else 2.0, it, mixed = true)) }
        // Flush against a block boundary and the 0.025-block flotation tolerance.
        for (dx in listOf(-2e-6, .0, 2e-6)) for (dy in listOf(-2e-6, .0, 2e-6)) {
            val edge = origin.add(10.0 + dx, (8f / 9f).toDouble() + .025 + dy, 8.0)
            verify(AABB(edge, edge.add(2.0, .1875, 1.0)))
        }

        if (System.getenv("WATERPARKED_RAFT_BENCH") == "1") {
            val routes = listOf(
                "1x2" to Array(512) { hull(1.0, it, mixed = false) },
                "2x2" to Array(512) { hull(2.0, it, mixed = false) },
                "mixed" to Array(512) { hull(2.0, it, mixed = true) },
                "dry" to Array(512) { hull(1.0, it, mixed = false, dry = true) }
            )
            benchmark(level, routes)
        }
        test.succeed()
    }

    /** Explicit developer run only. Never assert speed thresholds on a shared machine. */
    private fun benchmark(level: Level, routes: List<Pair<String, Array<AABB>>>) {
        val bean = ManagementFactory.getThreadMXBean() as ThreadMXBean
        check(bean.isThreadCpuTimeEnabled && bean.isThreadAllocatedMemoryEnabled)
        fun measure(path: Array<AABB>, grouped: Boolean): Long {
            var sum = 0L
            repeat(8) {
                for (box in path) {
                    val surface = if (grouped) raftWaterLevel(level, box) else reference(level, box)
                    sum += surface.toRawBits()
                }
            }
            return sum
        }
        repeat(8) { for ((_, path) in routes) check(measure(path, false) == measure(path, true)) }
        for ((name, path) in routes) {
            val cpu = Array(2) { LongArray(9) }
            val bytes = Array(2) { LongArray(9) }
            val expected = measure(path, false)
            for (round in 0..8) for (turn in 0..1) {
                val index = (turn + round) % 2
                val allocated = bean.currentThreadAllocatedBytes
                val start = bean.currentThreadCpuTime
                val value = measure(path, index == 1)
                cpu[index][round] = (bean.currentThreadCpuTime - start) / (8 * path.size)
                bytes[index][round] = (bean.currentThreadAllocatedBytes - allocated) / (8 * path.size)
                check(value == expected)
            }
            val medians = cpu.indices.joinToString(" -> ") { "${cpu[it].sorted()[4]} ns, ${bytes[it].sorted()[4]} B" }
            println("Raft water level, $name, reference -> grouped, $medians")
        }
    }
}
