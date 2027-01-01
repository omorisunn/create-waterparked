package net.omori_sunny.create_waterparked.client.flywheel

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Replays overlapping audit, relight and Flywheel teardown without a GL context. */
object TubeVisualLifetimeTest {
    @JvmStatic
    fun main(args: Array<String>) {
        val pool = Executors.newFixedThreadPool(4)
        try {
            val held = TubeVisualLifetime()
            val other = TubeVisualLifetime()
            val entered = CountDownLatch(1)
            val resume = CountDownLatch(1)
            val released = AtomicBoolean()
            val editing = pool.submit {
                held.whileLive {
                    entered.countDown()
                    check(resume.await(10, TimeUnit.SECONDS))
                    check(!released.get())
                }
            }
            check(entered.await(10, TimeUnit.SECONDS))
            val deleting = pool.submit { held.retire { check(released.compareAndSet(false, true)) } }
            // Unrelated anchors must be able to progress while this visual is busy.
            try {
                val neighbour = pool.submit<Boolean> {
                    var ran = false
                    other.whileLive { ran = true }
                    ran
                }
                check(neighbour.get(10, TimeUnit.SECONDS))
            } finally {
                resume.countDown()
            }
            editing.get(10, TimeUnit.SECONDS)
            deleting.get(10, TimeUnit.SECONDS)
            check(released.get())
            held.whileLive { error("A stale callback resurrected a retired visual") }
            held.retire { error("Released the same set of instances twice") }

            val visual = TubeVisualLifetime()
            var handles = ArrayList<Int>()
            val retired = HashSet<Int>()
            var serial = 0
            var visits = 0
            fun dispose() {
                for (id in handles) check(retired.add(id))
                handles.clear()
            }
            val start = CountDownLatch(1)
            val tasks = List(4) { worker ->
                pool.submit {
                    check(start.await(10, TimeUnit.SECONDS))
                    repeat(6_000) { step ->
                        visual.whileLive {
                            visits++
                            if ((worker + step) % 3 == 0) {
                                val next = ArrayList<Int>(8)
                                repeat(8) { next.add(++serial) }
                                dispose()
                                handles = next
                            } else {
                                for (id in handles) check(id !in retired)
                            }
                        }
                    }
                }
            }
            start.countDown()
            tasks.forEach { it.get(15, TimeUnit.SECONDS) }
            val deletes = List(4) { pool.submit { visual.retire { dispose() } } }
            deletes.forEach { it.get(10, TimeUnit.SECONDS) }
            check(visits == 24_000 && serial == 64_000 && retired.size == serial && handles.isEmpty())
            println("TubeVisualLifetimeTest passed 24000 callbacks, 64000 handles, separate anchors and stale releases")
        } finally {
            pool.shutdownNow()
        }
    }
}
