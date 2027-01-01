package net.omori_sunny.create_waterparked.game.flow.solver

import com.sun.management.ThreadMXBean
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.flywheel.TubeArc
import java.lang.management.ManagementFactory
import java.util.Random

/** Compare the old vector path to the scalar path in alternating order. No timing threshold. */
internal object TubeArcBenchmark {
    private const val REPEATS = 64
    private val random = Random(904281)
    private fun vector() = Vec3(random.nextDouble()-.5, random.nextDouble()-.5, random.nextDouble()-.5)
    private class Input {
        val start = vector()
        val end = start.add(vector())
        val from = vector().normalize()
        val to = vector().normalize()
    }
    private val inputs = Array(512) { Input() }

    private fun batch(reference: Boolean): Int {
        var checksum = 0
        repeat(REPEATS) {
            for (i in inputs.indices) {
                val e = inputs[i]
                val t = if (i%4 == 0) 1f else (i%4)*.25f
                val span = if (reference) TubeArcTest.reference(e.start,e.end,e.from,e.to,t)
                    else TubeArc.length(e.start,e.end,e.from,e.to,t)
                checksum = checksum*31 + span.toBits()
            }
        }
        return checksum
    }

    @JvmStatic fun main(args: Array<String>) {
        val thread = ManagementFactory.getThreadMXBean() as ThreadMXBean
        val id = Thread.currentThread().threadId()
        thread.isThreadAllocatedMemoryEnabled = true
        thread.isThreadCpuTimeEnabled = true
        TubeArcTest.run()
        val expected = batch(false)
        val count = inputs.size.toDouble()*REPEATS
        println("round,reference,thread_ns_per_call,bytes_per_call,checksum")
        repeat(24) { round ->
            for (i in 0..1) {
                val reference = (round+i)%2 == 0
                val before = thread.getThreadAllocatedBytes(id)
                val start = thread.currentThreadCpuTime
                check(batch(reference) == expected)
                val elapsed = thread.currentThreadCpuTime-start
                val allocated = thread.getThreadAllocatedBytes(id)-before
                println("$round,$reference,${elapsed/count},${allocated/count},$expected")
            }
        }
    }
}
