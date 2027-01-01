package net.omori_sunny.create_waterparked.parkwork

import net.minecraft.core.BlockPos
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroFace.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.game.water.micro.MicroNetworkSolver
import net.omori_sunny.create_waterparked.network.MicroStatePayload.Visual
import kotlin.math.abs

internal object SprayRingTest {
    private val x = intArrayOf(0,1,1,1,0,-1,-1,-1)
    private val z = intArrayOf(-1,-1,0,1,1,1,0,-1)

    fun geometry(spec: WorkSpec) {
        check(spec.jets.size == 8 && spec.rate == 32*spec.size.span)
        val distance = spec.size.span*16
        for ((slot,jet) in spec.jets.withIndex()) {
            check(jet.dy < 0 && !jet.vertical && jet.fallingTime(-16.0) == 3.0)
            check(jet.x+jet.dx*3 == x[slot]*distance.toDouble())
            check(jet.z+jet.dz*3 == z[slot]*distance.toDouble())
        }
    }

    fun run() {
        val rotor = FixtureMotion(WaterFixture.SPRAY_RING)
        rotor.update(0,0,1.0)
        check(rotor.position(6.0) == 0.0)
        rotor.update(12,1,1.0)
        check(rotor.position(16.0) == -45.0)
        rotor.update(20,8,1.0)
        check(rotor.position(32.0) == -90.0)
        rotor.update(64,-1,0.0)
        check(rotor.position(68.0) == rotor.position(164.0))
        check(SprayRing.open(-1) == 0 && SprayRing.open(Int.MAX_VALUE) == 8)
        for (face in listOf(N,E,S,W)) for (power in -1..15) {
            val origin = MicroCoord.of(-4,5,2)
            val source = MicroCell(SPRAY_RING.word(face)).apply { this.power = power }
            val nodes = mutableMapOf(origin to source)
            val trays = List(8) { i ->
                MicroCell(RETURN_DRAIN.word(S)).also {
                    nodes[MicroCoord.of(origin.x+x[i],origin.y-2,origin.z+z[i])] = it
                }
            }
            val center = MicroCell(RETURN_DRAIN.word(N))
            nodes[origin.next(D).next(D)] = center
            val solver = MicroNetworkSolver(nodes)
            val count = maxOf(0,(power+1)/2)
            for (step in -3L..48L) {
                source.water = 100
                for (tray in trays) tray.water = 0
                val old = source.path
                val result = solver.step(step)
                val start = if (count == 8) 0 else step.floorDiv(6).mod(8)
                val first = (start+face.ordinal*2).mod(8)
                if (old.isNotEmpty() && (count == 8 || step.mod(6) != 0)) check(source.path === old)
                check(!result.deferred && result.sprayed == 3*count && result.loss == 0)
                check(center.water == 0 && source.water == 100-3*count)
                for (i in 0..7) check(trays[i].water == if ((i-first).mod(8)<count) 3 else 0)
                val packed = source.visualAt(BlockPos.of(origin.host),2*step,null).packed()
                val arcs = Visual.unpack(packed).path.ringStreams()
                check(arcs.size == count)
                val ends = IntArray(8) { if (trays[it].water == 0) 0 else -1 }
                check(SprayRing.lead(ends) == when (count) { 0 -> -1; 8 -> 8; else -> first })
                if (count > 0) {
                    val local = WaterFixture.SPRAY_RING.microOutlet(origin.index,face,arcs.first().first())
                    check(local == start)
                }
                for ((i,arc) in arcs.withIndex()) {
                    val slot = (first+i)%8
                    check(arc.zipWithNext().all { (a,b) -> a.y>b.y })
                    val end = arc.last()
                    check(abs(end.x-origin.index%3-.5-x[slot]) < .01)
                    check(abs(end.z-origin.index/3%3-.5-z[slot]) < .01)
                }
            }
        }
        suspended()
        partial()
        liveReceivers()
    }

    /** A cached endpoint never reserves space in a tray or hides a newly
     * placed obstruction. Also exercise a shortened prefix of a paid ring. */
    private fun liveReceivers() {
        val origin = MicroCoord.of(0,2,0)
        val ring = MicroCell(SPRAY_RING.word(N)).apply { power = 15 }
        val nodes = mutableMapOf(origin to ring)
        val trays = List(8) { i ->
            MicroCell(RETURN_DRAIN.word(N)).also { nodes[MicroCoord.of(x[i],0,z[i])] = it }
        }
        var state = 0
        val solver = MicroNetworkSolver(nodes) { a,b ->
            when {
                b.z >= 0 || b.x !in 0.4..0.6 -> b
                state == 1 -> a
                state == 2 -> null
                else -> b
            }
        }
        fun run(step: Long): MicroNetworkSolver.Result {
            ring.water = 100
            return solver.step(step)
        }
        check(run(0).loss == 0 && trays.all { it.water == 3 })
        val full = ring.path
        check(run(6).loss == 0 && ring.path === full)
        for (i in 4..7) trays[i].water = 500
        check(run(7).sprayed == 12 && ring.path == full.take(full.size/2))
        check(run(8).sprayed == 12 && ring.path.ringStreams().size == 4)
        for (tray in trays) tray.water = 0
        state = 1
        check(run(9).loss == 3 && trays.first().water == 0 && trays.drop(1).all { it.water == 3 })
        check(ring.path != full)
        state = 2
        check(run(10).deferred && ring.water == 100 && ring.path.isEmpty())
        state = 0
        check(run(11).loss == 0 && ring.path == full && trays.first().water == 3)
        check(full.ringStreams().size == 8)
    }

    private fun suspended() {
        val origin = MicroCoord.of(1,2,1)
        val ring = MicroCell(SPRAY_RING.word(N)).apply { water = 100; power = 15 }
        val east = MicroCell(RETURN_DRAIN.word(N))
        val nodes = mapOf(origin to ring,origin.next(E).next(D).next(D) to east)
        var blocked = true
        val solver = MicroNetworkSolver(nodes) { _,b -> if (blocked && b.z > 2) null else b }
        repeat(7) {
            check(solver.step(it.toLong(),1).deferred)
            check(ring.flow == 0 && ring.water == 100 && east.water == 0)
        }
        // The unloaded sector vetoes all seven already staged outlets.
        check(solver.step(7,1).deferred && ring.water == 100 && east.water == 0)
        blocked = false
        check(solver.step(8,1).deferred)
        ring.power = 0
        check(!solver.step(9,1).deferred && ring.water == 100 && east.water == 0)
        ring.power = 15
        val result = solver.step(10)
        check(result.loss == 21 && east.water == 3 && ring.water == 76)
        check(ring.path.size <= 48 && ring.path.ringStreams().size == 8)
    }

    private fun partial() {
        val origin = MicroCoord.of(0,2,0)
        val ring = MicroCell(SPRAY_RING.word(N)).apply { water = 3; power = 15 }
        val north = MicroCell(RETURN_DRAIN.word(N)).apply { water = 500 }
        val east = MicroCell(RETURN_DRAIN.word(N))
        val nodes = mapOf(origin to ring,origin.next(N).next(D).next(D) to north,
            origin.next(E).next(D).next(D) to east)
        val solver = MicroNetworkSolver(nodes)
        val result = solver.step(0)
        check(result.sprayed == 2 && result.loss == 1 && east.water == 1)
        check(north.water == 500 && ring.water == 1 && ring.path.ringStreams().size == 2)
        check(solver.step(1).sprayed == 0 && ring.path.isEmpty())
        check(solver.step(12).sprayed == 1 && east.water == 2 && ring.water == 0)
    }
}
