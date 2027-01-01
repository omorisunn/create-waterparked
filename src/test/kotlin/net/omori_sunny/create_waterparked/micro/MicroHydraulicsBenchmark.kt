package net.omori_sunny.create_waterparked.micro

import com.sun.management.ThreadMXBean
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroFace.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.game.water.micro.MicroNetworkSolver
import java.lang.management.ManagementFactory

/** Opt-in JVM microbenchmark. No world, client, chunk queries or rendering are timed. */
object MicroHydraulicsBenchmark {
    @JvmStatic fun main(args: Array<String>) {
        benchmark("flumes", buildMap {
            for (i in 0 until 4096) put(MicroCoord.of(i%64,0,i/64),MicroCell(FLUME.word(E)).apply { water = 75+i%4 })
        })
        benchmark("pumps", buildMap {
            for (i in 0 until 256) {
                put(MicroCoord.of(0,0,i*3),MicroCell(CREATIVE_PUMP.word(E)).apply { selected = PlainWater })
                for (x in 1..14) put(MicroCoord.of(x,0,i*3),MicroCell(GLASS_PIPE.word(E)))
                put(MicroCoord.of(15,0,i*3),MicroCell(FLUID_PORT.word(E) or MicroPartDef.MODE))
            }
        })
        benchmark("circuits", buildMap {
            for (i in 0 until 64) for ((k,v) in ShowcaseCircuit.layout) {
                val cell = MicroCell(v)
                if (cell.part == BRASS_PUMP) cell.power = 15
                if (cell.part == FLUID_PORT) cell.water = 1000
                put(MicroCoord.of(k.x+60*i,k.y,k.z),cell)
            }
        })
        benchmark("jets", buildMap {
            for (i in 0 until 256) {
                put(MicroCoord.of(0,0,i*3),MicroCell(CREATIVE_PUMP.word(U)).apply { selected = PlainWater })
                put(MicroCoord.of(0,1,i*3),MicroCell(FOUNTAIN_NOZZLE.word(E)))
            }
        })

        // Sixteen independent sheets share a 256-column fall budget. Pumps
        // keep the full width active throughout the measured passes.
        val sheets = buildMap {
            for (row in 0 until 16) for (x in -8 until 8) {
                val lip = MicroCoord.of(x,12,row*4)
                put(lip,MicroCell(FLUME_SPILLWAY.word(N)))
                put(lip.next(D),MicroCell(CREATIVE_PUMP.word(U)).apply { selected = PlainWater })
            }
        }
        benchmark("spillways",sheets)
        check(sheets.values.filter { it.part == FLUME_SPILLWAY }.sumOf { it.flow } == 256*50)
    }

    private fun benchmark(name: String, cells: Map<MicroCoord,MicroCell>) {
        val solver = MicroNetworkSolver(cells)
        val hasPorts = cells.values.any { it.part == FLUID_PORT }
        val ports = cells.values.filter { it.part == FLUID_PORT && it.mode }
        val bean = ManagementFactory.getThreadMXBean()
        val memory = (bean as? ThreadMXBean)?.takeIf { it.isThreadAllocatedMemorySupported && it.isThreadAllocatedMemoryEnabled }
        val cpu = bean.isCurrentThreadCpuTimeSupported && bean.isThreadCpuTimeEnabled
        val thread = Thread.currentThread().threadId()
        fun time() = if (cpu) bean.currentThreadCpuTime else System.nanoTime()
        fun bytes() = memory?.getThreadAllocatedBytes(thread) ?: 0L
        var step = 0L
        var balance = cells.values.sumOf { it.water.toLong() }
        var checksum = 0L
        fun pass(count: Int): Pair<Long,Long> {
            val before = bytes()
            val start = time()
            repeat(count) {
                val requests = if (hasPorts) solver.intakeRequests(step).size else 0
                val result = solver.step(step++)
                val exported = ports.sumOf { it.export(PlainWater,50,true) }
                balance += result.generated-result.loss-exported
                checksum += requests+result.sprayed+result.pumped+result.generated+result.loss+exported
            }
            return (time()-start)/count to (bytes()-before)/count
        }
        pass(700)
        val samples = List(5) { pass(200) }
        check(balance == cells.values.sumOf { it.water.toLong() })
        val clock = if (cpu) "CPU" else "wall"
        val micros = samples.map { it.first }.sorted()[2]/1000
        val allocated = if (memory == null) "n/a" else samples.map { it.second }.sorted()[2].toString()
        println("$name cells=${cells.size} checksum=$checksum median $clock=$micros us/step allocated=$allocated B/step")
    }
}
