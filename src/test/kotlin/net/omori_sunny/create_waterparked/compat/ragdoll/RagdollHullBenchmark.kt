package net.omori_sunny.create_waterparked.compat.ragdoll

import com.sun.management.ThreadMXBean
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSector
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.flow.solver.FrozenEdge
import org.joml.Matrix3d
import java.lang.management.ManagementFactory
import kotlin.math.cos
import kotlin.math.sin

/** Optional CPU workload. One sample contains six independently oriented, translating
 * and spinning cuboids, a warm 16-block slide mesh and a 25 ms Sable substep. */
internal object RagdollHullBenchmark {
    private class Job(val box: AABB, val at: PartPose, val v: Vec3, val w: Vec3)
    private val tensor = Matrix3d().scaling(30.0)
    private val x = Vec3(1.0,.0,.0)
    private val y = Vec3(.0,1.0,.0)
    private val z = Vec3(.0,.0,1.0)
    private val track = RagdollWall(FrozenEdge(
        SlideEdgeKey(FlowSpaceKey.Ponder.fresh(),1L,2L),
        List(65) { i -> Frame(i/64f,z.scale(i*.25),z,x,y,1.1f) },
        WaterslideSectorConfig().apply { sectors.add(WaterslideSector(1, SectorMaterial.BLOCK)) },
        y.scale(-11.0),true,true),.125)
    private val solver = RagdollHull()
    private const val RIDES = 96

    private fun jobs(speed: Double) = List(6*RIDES) { i ->
        val b = i%6
        val phase = i*.43
        val box = when (b) {
            0 -> AABB(-.1875,-.3125,-.125,.1875,.25,.125)
            1 -> AABB(-.25,-.125,-.25,.25,.125,.25)
            else -> AABB(-.125,-.3125,-.125,.0,.3125,.125)
        }
        val along = 3.0 + (i/6)*.1
        val offset = if (b < 2) .0 else if (b%2 == 0) .25 else -.25
        val p = Vec3(.14*sin(phase)+offset, -.54+.18*cos(phase), along)
        val at = PartPose(p, x, Vec3(.0,cos(phase),sin(phase)), Vec3(.0,-sin(phase),cos(phase)))
        val v = at.local(Vec3(.5*cos(phase),-4.0,speed))
        Job(box,at,v,x.scale(5.0*sin(phase)))
    }

    private fun passes(queue: List<Job>, count: Int): Long {
        var hash = 17L
        repeat(count) {
            for (j in queue) {
                check(solver.begin(j.at,j.v,j.w,.025,5.0,tensor))
                solver.sweep(track,j.box)
                if (solver.impulse.solve()) {
                    hash = hash*31 + solver.impulse.linear.hashCode()
                    hash = hash*31 + solver.impulse.torque.hashCode()
                }
            }
        }
        return hash
    }

    @JvmStatic fun main(args: Array<String>) {
        val cpu = ManagementFactory.getThreadMXBean() as ThreadMXBean
        val id = Thread.currentThread().threadId()
        for (speed in listOf(6.0,18.0,28.0)) {
            val queue = jobs(speed)
            val hash = passes(queue,2)
            repeat(6) { check(hash == passes(queue,2)) }
            val times = LongArray(9)
            val bytes = LongArray(9)
            for (i in times.indices) {
                val start = cpu.currentThreadCpuTime
                val used = cpu.getThreadAllocatedBytes(id)
                check(hash == passes(queue,2))
                bytes[i] = (cpu.getThreadAllocatedBytes(id)-used)/(2*RIDES)
                times[i] = (cpu.currentThreadCpuTime-start)/(2*RIDES)
            }
            println("speed=$speed cpu_ns=${times.sorted()[4]} bytes=${bytes.sorted()[4]} hash=$hash")
        }
    }
}
