package net.omori_sunny.create_waterparked.parkwork

import net.minecraft.core.Direction
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.game.water.micro.MicroNetworkSolver
import kotlin.math.abs
import kotlin.math.hypot

internal object SweeperJetTest {
    fun supply(spec: WorkSpec) {
        val n = spec.size.span
        val cycle = WorkCycle(spec)
        val step = 10*n
        check(spec.rate == step && spec.jets.size == 1)
        cycle.restore(step-1,0,0,95)
        repeat(60) { check(cycle.tick() == 0 && cycle.driveCode == 95) }
        check(cycle.fill(1,true) == 1 && cycle.tick() == step)
        check(cycle.water == 0 && cycle.waitingForCharge)
        for (bad in listOf(-1,96,Int.MAX_VALUE)) {
            cycle.restore(0,0,0,bad)
            check(cycle.driveCode == 0)
        }
        val dirs = listOf(Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST)
        for (i in 0 until SweeperJet.TURN) {
            val jets = SweeperJet.jets(n,i)
            check(jets === SweeperJet.jets(n,i))
            val jet = jets.single()
            check(abs(hypot(jet.x,jet.z) - (8*n-1)) < 1e-7 && jet.drop == 1)
            check(jet.height(.5)+jet.width*.5 < 11.0) // clear on an ordinary jump
            val t = jet.fallingTime(-16.0/9)
            check(abs(hypot(jet.x+t*jet.dx,jet.z+t*jet.dz)-24*(n+1)) < 1e-6)
            for ((turn,face) in dirs.withIndex()) {
                val rotated = SweeperJet.jets(n,SweeperJet.world(i,turn)).single()
                val a = ParkworkFlow.point(jet,t,face)
                check(a.distanceTo(ParkworkFlow.point(rotated,t,Direction.NORTH)) < 1e-7)
            }
        }
    }

    fun run() {
        val tracker = SweepContacts()
        tracker.mark(7)
        repeat(1000) {
            tracker.advance(1)
            check(!tracker.ready(7) && tracker.ready(9))
            tracker.advance(-1)
            check(!tracker.ready(7))
        }
        repeat(95) { tracker.advance(-1); check(!tracker.ready(7)) }
        tracker.advance(-1)
        check(tracker.ready(7))
        tracker.mark(7)
        tracker.advance(96)
        check(tracker.ready(7))
        val motion = FixtureMotion(WaterFixture.SWEEPER_JET)
        motion.update(1,95,.5)
        motion.update(3,1,.5)
        check(abs(motion.position(4.0)) < 1e-7)
        motion.update(6,95,.5)
        check(abs(motion.position(7.0).mod(360.0)) < 1e-7)
        check(motion.position(8.0) == motion.position(500.0))
        // For every possible start, compare the corrected, paid stream
        // against the nozzle throughout both directions of rotation.
        for (start in 0 until SweeperJet.TURN) for (reverse in listOf(false,true)) {
            val m = FixtureMotion(WaterFixture.SWEEPER_JET)
            val end = SweeperJet.advance(start,reverse,2)
            m.update(200,start,.5)
            m.update(202,end,.5)
            for (step in 0..32) {
                val t = 202+step/16.0
                val current = m.position(t)
                val adjusted = -end*SweeperJet.DEGREES + m.sweepCorrection(t)
                check(abs(current-adjusted)<1e-7)
                check(abs(m.sweepCorrection(t))-2*SweeperJet.DEGREES <= 1e-7)
                val ref = -SweeperJet.DEGREES*(start + (if (reverse) -step else step)/16.0)
                check(abs((ref-current+180).mod(360.0)-180) < 1e-7)
            }
            check(m.sweepCorrection(204.0) == .0 && m.sweepCorrection(9999.0) == .0)
        }
        for (index in 0..26) for (face in MicroFace.entries.take(4)) micro(index,face)
        catchAtRim()
    }

    private fun micro(index: Int,face: MicroFace) {
        val pos = MicroCoord.at(-16,-3,-17,index)
        val grid = MicroGrid()
        check(grid.put(index,MicroPartDef.SWEEPER_JET.word(face)))
        val c = checkNotNull(grid[index])
        check(!c.accepts(object : FluidKey {}))
        c.water = 1
        var active = false
        val surface = pos.y-1.0/3
        val solver = MicroNetworkSolver(mapOf(pos to c)) { a,b ->
            if (!active) null
            else if (a.y >= surface && b.y <= surface) a.lerp(b,(a.y-surface)/(a.y-b.y)) else b
        }
        check(solver.step(0).sprayed == 0 && c.water == 1)
        c.water = 100
        check(solver.step(1).deferred && c.control == 0)
        active = true
        c.power = -1
        check(solver.step(2).sprayed == 0 && c.control == 0)
        c.power = 0
        check(solver.step(3,0).deferred && c.control == 0)
        for (tick in 1..50) {
            c.power = if (tick <= 25) 0 else 15
            val r = solver.step(3L+tick)
            check(r.sprayed == 2 && c.spilled == tick*2L && c.water+tick*2 == 100)
            check(c.control == 2*minOf(tick,50-tick))
            val restored = MicroGrid.restore(grid.occupied,grid.parts(),grid.water(),grid.aux())
            check(restored?.get(index)?.control == c.control)
            val end = c.path.last()
            val jet = SweeperJet.jets(0,SweeperJet.world(c.control,face.ordinal)).single()
            check(abs(c.path.first().x-pos.x-.5-jet.x/16) < 1e-8)
            check(abs(end.y-surface) < 1e-5) { "$index $face $tick $end expected Y $surface" }
            check(abs(hypot(end.x-pos.x-.5,end.z-pos.z-.5)-5.0) < .035)
            check(c.path.size <= 9)
        }
        check(solver.step(54).sprayed == 0 && c.path.isEmpty() && c.control == 0)
        for (bad in listOf(-1,1,95,96,200)) {
            val aux = grid.aux().apply { this[3] = bad }
            check(MicroGrid.restore(grid.occupied,grid.parts(),grid.water(),aux) == null)
        }
    }

    private fun catchAtRim() {
        val origin = MicroCoord.of(0,3,0)
        val c = MicroCell(MicroPartDef.SWEEPER_JET.word(MicroFace.N))
        c.control = 94
        c.water = 2
        val drain = MicroCell(MicroPartDef.RETURN_DRAIN.word(MicroFace.N))
        drain.water = drain.part.capacity-1
        val solver = MicroNetworkSolver(mapOf(origin to c,MicroCoord.of(0,2,-4) to drain))
        val result = solver.step(0)
        check(c.water == 0 && c.control == 0 && c.flow == 2)
        check(c.spilled == 1L && result.loss == 1 && drain.water == drain.part.capacity)
    }
}
