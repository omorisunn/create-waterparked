package net.omori_sunny.create_waterparked.content.roller

import com.sun.management.ThreadMXBean
import java.lang.management.ManagementFactory
import java.util.IdentityHashMap
import java.util.Locale
import kotlin.random.Random

/** Opt in with ./gradlew rollerRoutingTest --args=--benchmark. Times only lane links and lookups. */
internal object RollerLaneBenchmark {
    private const val WARMUP = 11
    private const val MEASURED = 15
    private const val SEED = 48255
    private class Load(val key: Int, val bottom: Boolean, val pos: Float, val movement: Float)
    private class Sample(val hash: Long, val nanos: Long, val bytes: Long)

    // The pool.9 implementation. Use identical offset, lane and movement inputs for both paths.
    private class Previous {
        private val higher = IdentityHashMap<Load, Load>()
        private val lower = IdentityHashMap<Load, Load>()

        fun clear() {
            if (higher.isEmpty()) return
            higher.clear()
            lower.clear()
        }

        fun ahead(load: Load): Load? = when {
            load.movement > 0f -> higher[load]
            load.movement < 0f -> lower[load]
            else -> null
        }

        fun rebuild(loads: List<Load>, positive: Boolean) {
            clear()
            var top: Load? = null
            var bottom: Load? = null
            for (load in loads) {
                val previous = if (load.bottom) bottom else top
                if (previous != null) {
                    if (positive) {
                        check(previous.pos >= load.pos)
                        higher[load] = previous
                        lower[previous] = load
                    } else {
                        check(previous.pos <= load.pos)
                        higher[previous] = load
                        lower[load] = previous
                    }
                }
                if (load.bottom) bottom = load else top = load
            }
        }
    }

    fun run() {
        val bean = ManagementFactory.getThreadMXBean() as ThreadMXBean
        check(bean.isThreadCpuTimeEnabled && bean.isThreadAllocatedMemoryEnabled)
        val rng = Random(SEED)
        println("Roller lanes: seed=$SEED warmup=$WARMUP measured=$MEASURED, CPU ns/pass and allocated B/pass")
        for (size in listOf(2, 8, 32, 64, 128, 256, 512)) for (faces in 1..2) {
            if (size > 256 && faces == 1) continue
            val loads = List(size) { index ->
                val movement = if (faces == 1) .16f else rng.nextInt(-1, 2) * .14f
                Load(rng.nextInt(65535), faces == 2 && index % 2 == 0, index.toFloat() / faces, movement)
            }
            compare(bean, loads, faces)
        }
    }

    private fun compare(bean: ThreadMXBean, loads: List<Load>, faces: Int) {
        val before = Previous()
        val after = RollerNeighbours<Load>()
        val repeats = 150_000 / loads.size
        val reversed = loads.reversed()

        fun sample(indexed: Boolean, positive: Boolean): Sample {
            val queue = if (positive) reversed else loads
            var hash = 0L
            val startBytes = bean.currentThreadAllocatedBytes
            val startTime = bean.currentThreadCpuTime
            if (indexed) repeat(repeats) {
                check(after.rebuild(queue, positive, Load::bottom, Load::pos))
                var index = 0
                for (load in queue) hash = 31 * hash + (after.ahead(index++, load.movement)?.key ?: -1)
                after.clear()
            } else repeat(repeats) {
                before.rebuild(queue, positive)
                for (load in queue) hash = 31 * hash + (before.ahead(load)?.key ?: -1)
                before.clear()
            }
            val time = bean.currentThreadCpuTime - startTime
            val bytes = bean.currentThreadAllocatedBytes - startBytes
            return Sample(hash, time, bytes)
        }

        val old = ArrayList<Sample>()
        val new = ArrayList<Sample>()
        repeat(WARMUP + MEASURED) { pass ->
            val newFirst = pass % 2 == 0
            val positive = pass % 4 < 2
            val a = sample(newFirst, positive)
            val b = sample(!newFirst, positive)
            check(a.hash == b.hash)
            if (pass >= WARMUP) {
                old.add(if (newFirst) b else a)
                new.add(if (newFirst) a else b)
            }
        }

        fun median(samples: List<Sample>, value: (Sample) -> Long): Double =
            samples.map(value).sorted()[MEASURED / 2] / repeats.toDouble()
        val ratio = old.zip(new) { a, b -> b.nanos.toDouble() / a.nanos }.sorted()[MEASURED / 2]
        println("loads=%d faces=%d cpu=%.1f->%.1f ratio=%.3f allocated=%.1f->%.1f".format(Locale.ROOT,
            loads.size, faces, median(old, Sample::nanos), median(new, Sample::nanos), ratio,
            median(old, Sample::bytes), median(new, Sample::bytes)))
    }
}
