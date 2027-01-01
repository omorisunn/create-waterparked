package net.omori_sunny.create_waterparked.content.roller

import com.sun.management.ThreadMXBean
import net.omori_sunny.create_waterparked.client.flywheel.RollerConveyorSpin
import net.omori_sunny.create_waterparked.client.flywheel.RollerTargetSampler
import java.lang.management.ManagementFactory

/** Opt in with rollerRoutingTest --args=--target-benchmark. This times CPU-side contact sampling only. */
internal object RollerTargetBenchmark {
    private data class Load(val position: Float, val speed: Float, val underside: Boolean)
    private data class Sample(val checksum: Long, val nanos: Long, val bytes: Long)

    fun run() {
        val clock = ManagementFactory.getThreadMXBean() as ThreadMXBean
        check(clock.isThreadCpuTimeEnabled && clock.isThreadAllocatedMemoryEnabled)
        println("Roller target sampling, CPU ns/run tick and allocated B/run tick, 6 warmups and 11 paired samples")
        for (length in listOf(4, 16, 64, 256)) for (faces in 1..2) compare(clock, length, faces)
    }

    private fun compare(clock: ThreadMXBean, length: Int, faces: Int) {
        val separate = Array(length) { RollerTargetSampler() }
        val shared = RollerTargetSampler()
        val loads = List(length * faces) { index ->
            val underside = faces == 2 && index % 2 == 1
            Load(index / faces + if (underside) .625f else .375f, if (underside) .08f else .125f, underside)
        }
        var tick = 0
        val repeats = 8192 / length

        fun time(merged: Boolean): Sample {
            var checksum = 0L
            val startBytes = clock.currentThreadAllocatedBytes
            val startTime = clock.currentThreadCpuTime
            repeat(repeats) { step ->
                tick++
                val drift = (step and 3) * .0625f
                for (i in 0 until length) {
                    val receiver = if (merged) shared else separate[i]
                    val base = if (merged) 0 else i
                    val result = receiver.sample(tick, this, loads, tick, base, 1f,
                        length = if (merged) length else 1, selected = if (merged) i else 0) {
                        for (load in loads) {
                            val p = (load.position + drift) - base
                            if (!merged && (p <= -1f || p >= 2f)) continue
                            receiver.load(p, load.speed, load.underside)
                        }
                    }
                    for (slot in 0 until RollerConveyorSpin.ROLLER_COUNT)
                        checksum = checksum * 31 + result[slot].toRawBits()
                }
            }
            val elapsed = clock.currentThreadCpuTime - startTime
            val bytes = clock.currentThreadAllocatedBytes - startBytes
            return Sample(checksum, elapsed / repeats, bytes / repeats)
        }

        val separateTimes = mutableListOf<Sample>()
        val sharedTimes = mutableListOf<Sample>()
        repeat(17) { i ->
            val first = time(i % 2 == 1)
            val second = time(i % 2 == 0)
            check(first.checksum == second.checksum)
            if (i >= 6) {
                separateTimes += if (i % 2 == 0) first else second
                sharedTimes += if (i % 2 == 0) second else first
            }
        }
        fun List<Sample>.median(read: (Sample) -> Long) = map(read).sorted()[size / 2]
        println("length=$length faces=$faces CPU=${separateTimes.median(Sample::nanos)}->${sharedTimes.median(Sample::nanos)} " +
            "bytes=${separateTimes.median(Sample::bytes)}->${sharedTimes.median(Sample::bytes)}")
    }
}
