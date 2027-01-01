package net.omori_sunny.create_waterparked.game.physics

import com.sun.management.ThreadMXBean
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.raft.RaftPose
import java.lang.management.ManagementFactory
import java.util.Random

internal object RaftPoseTest {
    private val z = Vec3(.0, .0, 1.0)
    private val up = Vec3(.0, 1.0, .0)
    private val seat = Vec3(-.375, -.15, .45)
    private val headings = floatArrayOf(0f, -90f, 90f, 180f, -180f, 270f, -270f)
    private fun previous(yaw: Float) = RaftPose.from(z.yRot(-yaw * .017453292f), up)

    fun run() {
        fun verify(yaw: Float) {
            val actual = RaftPose.flat(yaw)
            val expected = previous(yaw)
            check(actual.forward == expected.forward && actual.up == expected.up && actual.right == expected.right) {
                "Changed boat orientation at $yaw degrees"
            }
            check(actual.transform(seat) == expected.transform(seat))
        }
        for (yaw in headings) {
            check(RaftPose.flat(yaw) === RaftPose.flat(yaw))
            verify(Math.nextDown(yaw))
            verify(Math.nextUp(yaw))
        }
        for (angle in -5760..5760) verify(angle / 8f)
    }

    private inline fun sample(angles: FloatArray, pose: (Float) -> RaftPose): Double {
        var total = .0
        for (angle in angles) {
            val point = pose(angle).transform(seat)
            total += point.x + point.y + point.z
        }
        return total
    }

    /** Compare one flat basis and one passenger seat transform at a time. */
    fun benchmark() {
        val bean = ManagementFactory.getThreadMXBean() as ThreadMXBean
        check(bean.isThreadCpuTimeEnabled && bean.isThreadAllocatedMemoryEnabled)
        val random = Random(79581623)
        val count = 32768
        val rows = FloatArray(count) { headings[random.nextInt(headings.size)] }
        val turns = FloatArray(count) { random.nextFloat() * 720f - 360f }
        val mixed = FloatArray(count) { if (it % 2 == 0) rows[it] else turns[it] }
        val scenarios = listOf("straight" to FloatArray(count) { 90f }, "rows" to rows, "turns" to turns, "mixed" to mixed)
        repeat(24) { check(sample(mixed, ::previous) == sample(mixed, RaftPose::flat)) }
        for ((name, angles) in scenarios) {
            val expected = sample(angles, ::previous)
            val cpu = Array(2) { LongArray(15) }
            val bytes = Array(2) { LongArray(15) }
            repeat(16) { check(sample(angles, RaftPose::flat) == expected && sample(angles, ::previous) == expected) }
            for (round in 0..14) for (turn in 0..1) {
                val mode = (round + turn) % 2
                val allocated = bean.currentThreadAllocatedBytes
                val start = bean.currentThreadCpuTime
                val total = if (mode == 0) sample(angles, ::previous) else sample(angles, RaftPose::flat)
                cpu[mode][round] = bean.currentThreadCpuTime - start
                bytes[mode][round] = bean.currentThreadAllocatedBytes - allocated
                check(total == expected)
            }
            val results = cpu.indices.joinToString(" -> ") {
                "${cpu[it].sorted()[7].toDouble() / count} ns, ${bytes[it].sorted()[7] / count} B"
            }
            println("Raft pose $name, reference -> optimized, $results")
        }
    }
}
