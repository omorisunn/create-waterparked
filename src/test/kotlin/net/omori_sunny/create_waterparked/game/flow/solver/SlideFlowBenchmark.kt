package net.omori_sunny.create_waterparked.game.flow.solver

import com.sun.management.ThreadMXBean
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.water.render.LiquidFlowCoordinates as Flow
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSector
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.flow.api.SurfaceCrossSection
import java.lang.management.ManagementFactory
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** Optional CPU benchmarks. Fixtures are built outside the timed loops. No world or GPU is required. */
object SlideFlowBenchmark {
    private const val SEED = 283472
    private const val WARMUP = 3
    private const val PASSES = 7
    private data class Sample(val nanos: Long, val bytes: Long)

    @JvmStatic fun main(args: Array<String>) {
        println("seed=$SEED warmup=$WARMUP measured=$PASSES")
        val random = Random(SEED)
        mouths(random)
        profiles(random)
        sweeps()
        tracks(random)
        cells(random)
    }

    /** Alternate evaluation order and require matching results on every pass. */
    private fun measure(count: Int, vararg names: String, run: (Int) -> Long) {
        val bean = ManagementFactory.getThreadMXBean()
        val memory = (bean as? ThreadMXBean)?.takeIf { it.isThreadAllocatedMemorySupported && it.isThreadAllocatedMemoryEnabled }
        val cpu = bean.isCurrentThreadCpuTimeSupported && bean.isThreadCpuTimeEnabled
        val thread = Thread.currentThread().threadId()
        fun time() = if (cpu) bean.currentThreadCpuTime else System.nanoTime()
        fun bytes() = memory?.getThreadAllocatedBytes(thread) ?: 0L
        val samples = List(names.size) { ArrayList<Sample>() }
        var checksum: Long? = null
        repeat(WARMUP+PASSES) { pass ->
            for (j in names.indices) {
                val i = (j+pass)%names.size
                val before = bytes()
                val start = time()
                val result = run(i)
                val elapsed = time()-start
                val allocated = bytes()-before
                if (checksum == null) checksum = result
                check(result == checksum) { "Inconsistent result for ${names[i]} on pass $pass" }
                if (pass >= WARMUP) samples[i].add(Sample(elapsed/count,allocated/count))
            }
        }
        val clock = if (cpu) "CPU" else "wall"
        for (i in names.indices) {
            val nanos = samples[i].map { it.nanos }.sorted()[PASSES/2]
            val bytes = if (memory == null) "n/a" else samples[i].map { it.bytes }.sorted()[PASSES/2].toString()
            println("${names[i]} count=$count checksum=$checksum median $clock=$nanos ns/op allocated=$bytes B/op")
        }
    }

    private fun mouths(random: Random) {
        val space = FlowSpaceKey.Ponder.fresh()
        val source = SlideEdgeKey(space,-1,-2)
        val x = Vec3(1.0,.0,.0); val y = Vec3(.0,1.0,.0); val z = Vec3(.0,.0,1.0)
        val config = WaterslideSectorConfig().apply {
            startAngle = 180f
            sectors += WaterslideSector(1,SectorMaterial.BLOCK)
            sectors += WaterslideSector(2,SectorMaterial.OPEN)
        }
        val edges = List(144) { i ->
            val center = Vec3((i%12-6)*12.0,-5.0,(i/12-6)*12.0)
            val first = Frame(0f,center,z,x,y,1.5f)
            val last = first.copy(t=1f,center=center.add(z.scale(6.0)))
            FrozenEdge(SlideEdgeKey(space,2L*i,2L*i+1),listOf(first,last),config,y.scale(-32.0),true,true)
        }
        val index = JetSweep.MouthIndex(edges)
        val probes = List(12_000) { i ->
            val mouth = edges.random(random).frames.random(random)
            val direction = if (mouth.t == 0f) 1.0 else -1.0
            val a = if (i%2 == 0) mouth.center.add(random.nextDouble(-2.0,2.0),random.nextDouble(-1.5,.5),-.4*direction)
                else Vec3(random.nextDouble(-80.0,80.0),random.nextDouble(-10.0,.0),random.nextDouble(-80.0,80.0))
            a to a.add(.0,-.12,.8*direction)
        }
        measure(probes.size,"mouths/exhaustive","mouths/index") { mode ->
            var sum = 0L
            for ((a,b) in probes) {
                val hit = if (mode == 0) JetMouthIndexTest.reference(edges,a,b,source,1.0)
                    else index.crossing(a,b,source,1.0)
                if (hit != null) sum += hit.fraction.toBits()+hit.edge.primaryStart
            }
            sum
        }
    }

    private fun profiles(random: Random) {
        val edge = SlideFlowNumericsTest.profileBend()
        val distances = DoubleArray(8192) { random.nextDouble(.4,edge.length-.4) }
        measure(distances.size,"profiles/full frames","profiles/vectors") { mode ->
            var sum = 0L
            for (s in distances) {
                val center = if (mode == 0) edge.frame(s).center else edge.center(s)
                val low = if (mode == 0) edge.frame(s-.4).tangent else edge.tangent(s-.4)
                val high = if (mode == 0) edge.frame(s+.4).tangent else edge.tangent(s+.4)
                sum += center.hashCode()+31L*low.hashCode()+997L*high.hashCode()
            }
            sum
        }
        val axes = edge.SectionAxes()
        measure(distances.size,"walls/full profiles","walls/neighbor samples") { mode ->
            var sum = 0L
            for (s in distances) {
                val floor = -PI/2
                val bank = floor + .35*sin(s)
                if (mode == 0) {
                    val frame = edge.frame(s)
                    sum += frame.wall(floor).toBits()+31*frame.wall(bank).toBits()
                } else {
                    axes.moveTo(s)
                    sum += axes.wall(floor).toBits()+31*axes.wall(bank).toBits()
                }
            }
            sum
        }
    }

    private fun sweeps() {
        // Alternate complete and early-stopping runs, using the same clipped tail.
        val distances = DoubleArray(1024) { 8.17+it%64 }
        measure(distances.size,"sweeps/list","sweeps/stream") { mode ->
            var sum = 0L
            for (i in distances.indices) {
                val stop = if (i%2 == 0) distances[i] else 1.0
                if (mode == 0) {
                    for (cell in FlowMath.sweep(.0,distances[i],.25)) {
                        sum += cell.s0.toBits()+31*cell.s1.toBits()
                        if (cell.s1 >= stop) break
                    }
                } else {
                    FlowMath.sweepWhile(.0,distances[i],.25) { lo,hi ->
                        sum += lo.toBits()+31*hi.toBits()
                        hi < stop
                    }
                }
            }
            sum
        }
    }

    private fun cells(random: Random) {
        val cellsPerTrace = 128
        val speeds = DoubleArray(256*cellsPerTrace) { random.nextDouble(.0,30.0) }
        val gravity = DoubleArray(speeds.size) { random.nextDouble(-32.0,32.0) }
        fun digest(d: Double, v: Double, t: Double, stop: Boolean, x: Double, cap: Double) =
            d.toBits()+31*v.toBits()+97*t.toBits()+131*x.toBits()+257*cap.toBits()+(if (stop) 1 else 0)
        // Measure whole traces so one scratch allocation stays visible in bytes/op.
        measure(speeds.size/cellsPerTrace,"cells/128 snapshots","cells/128 trace steps") { mode ->
            var sum = 0L
            for (start in speeds.indices step cellsPerTrace) {
                val step = if (mode == 0) null else FlowMath.CellIntegrator(.27,30.0)
                for (i in start until start+cellsPerTrace) {
                    if (step == null) {
                        val cell = FlowMath.advanceCell(speeds[i],gravity[i],.27,.25,30.0)
                        sum += digest(cell.distance,cell.v1,cell.dt,cell.stopped,cell.capDistance,cell.capTime)
                    } else {
                        step.advance(speeds[i],gravity[i],.25)
                        sum += digest(step.distance,step.v1,step.dt,step.stopped,step.capDistance,step.capTime)
                    }
                }
            }
            sum
        }
    }

    private fun tracks(random: Random) {
        val inputs = List(256) { i ->
            val phase = random.nextDouble(2*PI)
            val samples = List(256) { j ->
                val speed = .02+12*(1+sin(.032*j+phase))
                SurfaceCrossSection(j*.25,-PI/2,.83,1.7,.02,speed,.3,.6,thickness=.04)
            }
            val sign = if (i%2 == 0) 1 else -1
            Flow.Basis(.0,false,1.0,24,.2,.2,Flow.Joint(samples.first().copy(speed=8.0)),
                Flow.Joint(samples.last().copy(speed=4.0)),sign,samples.last().s,samples,.3,.0)
        }
        fun build(label: String, bases: List<Flow.Basis>) = measure(bases.size,label) {
            var sum = 0L
            for (basis in bases) {
                val track = Flow.Track(basis)
                val end = if (basis.sign > 0) basis.length else .0
                sum += track.transportTime(end).toBits()+track.v(end).toBits()+track.knots.size
            }
            sum
        }
        build("coordinates/256 samples",inputs)
        val plain = inputs.map { it.copy(low=null,high=null,lipDistance=.35) }
        build("coordinates/ordinary",plain)
        build("coordinates/resting",plain.map { basis ->
            basis.copy(sign=0,samples=basis.samples.map { it.copy(speed=.0) })
        })
    }
}
