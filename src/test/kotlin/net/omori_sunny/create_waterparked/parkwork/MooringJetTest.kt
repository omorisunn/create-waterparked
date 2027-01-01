package net.omori_sunny.create_waterparked.parkwork

import net.omori_sunny.create_waterparked.content.current.CurrentMotion
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.game.water.micro.MicroNetworkSolver
import kotlin.math.abs

internal object MooringJetTest {
    fun supply(spec: WorkSpec) {
        val span = spec.size.span
        check(spec.jets.size == Mooring.ports(span) && spec.rate == Mooring.rate(span))
        for ((i,jet) in spec.jets.withIndex()) {
            val t = jet.fallingTime(16*Mooring.WATERLINE)
            val z = jet.z+jet.dz*t
            check(abs(z+16*Mooring.distance(span,i)) < 1e-6 && abs(jet.x+jet.dx*t) < 1e-6)
            check(t < jet.end && abs(jet.height(t)-16*Mooring.WATERLINE) < 1e-6)
        }
        val cost = listOf(0,250,700,1050)[span]*spec.jets.size
        check(Mooring.charge(span)*spec.jets.size == cost && cost <= spec.capacity)
        val cycle = WorkCycle(spec)
        check(cycle.fill(cost,true) == cost)
        repeat(Mooring.dwell(span)+Mooring.RELEASE) {
            for (port in spec.jets.indices) check(cycle.tick() == 5*span)
        }
        check(cycle.water == 0 && cycle.tick() == 0)
        val pin = FixtureMotion(WaterFixture.MOORING_JET)
        pin.update(1,-1,1.0)
        pin.update(2,spec.jets.lastIndex,.8)
        check(pin.position(20.0) == 1.0)
        pin.update(21,-1,.6)
        check(pin.position(40.0) == .0)
    }

    fun run() {
        // Waiting, transverse and fast arrivals. The previous position
        // covers a contact between two sensor ticks, never a teleport.
        check(Mooring.arrival(.0,.0,.0,.0))
        check(Mooring.arrival(1.25,.2,1.25,.2))
        check(Mooring.arrival(.0,1.22,.0,.34))
        check(!Mooring.arrival(.0,1.22,.0,-.55))
        check(!Mooring.arrival(.0,1.0,.0,1.0))
        check(!Mooring.arrival(.0,1.5,.0,.6))
        check(Mooring.departure(-.01,1.0,.0) == -1)
        check(Mooring.departure(.0,-1.0,.0) == -1)
        check(Mooring.departure(.0,.0,-.6) == 1)
        for (sign in listOf(-1,1)) for (i in 0..100) {
            // A craft crossing the centre at one block/tick is sampled
            // in either phase, regardless of its fractional starting point.
            val start = i*.01
            for (phase in 0..1) {
                check((-4..4 step 2).any { tick ->
                    val b = (start+tick+phase)*sign
                    Mooring.arrival(.0,b,.0,b-sign)
                })
            }
        }
        for (turn in 0..3) {
            val face = MicroFace.entries[turn]
            val cell = MicroCell(MicroPartDef.MOORING_JET.word(face))
            check(!cell.accepts(object : FluidKey {}))
            val pos = MicroCoord.of(-2,2,7)
            val solver = MicroNetworkSolver(mapOf(pos to cell))
            cell.water = 100
            check(solver.step(1).sprayed == 0)
            cell.power = 1
            repeat(20) {
                check(solver.step(2L+it).sprayed == 2 && cell.water == 98-2*it)
                val end = cell.path.last()
                val start = pos.center().move(face,3.0)
                check(abs(end.y+1.0/3) < 1e-6 && abs(end.x-start.x)+abs(end.z-start.z) < 1e-6)
            }
            cell.power = 0
            check(solver.step(22).sprayed == 0 && cell.water == 60 && cell.spilled == 40L)
            val plugged = MicroCell(MicroPartDef.COPPER_PIPE.word(face))
            val blocked = MicroNetworkSolver(mapOf(pos to cell,pos.next(face) to plugged))
            cell.power = 1
            check(blocked.step(23).sprayed == 0 && cell.water == 60 && plugged.water == 0)
        }
        val pulse = CurrentMotion.Pulse()
        for (order in listOf(listOf(1,2,3,4),listOf(4,3,2,1))) {
            for (n in order) when (n) {
                1 -> pulse.orbit(1,CurrentMotion.Orbit.MICRO,1.25,.0,false)
                2 -> pulse.offer(2,0,1,.0,.0,.20)
                3 -> pulse.berth(3,.25,.03,.04)
                4 -> pulse.berth(4,.25,-.04,-.03)
            }
            pulse.berth(2,.0,Double.NaN,.0)
            pulse.berth(2,.0,.2,.2)
            check(pulse.x == .03 && pulse.z == .04)
            check(pulse.moored && pulse.approach(.97,.0) == CurrentMotion.approach(CurrentMotion.MAX_SPEED,.0))
            pulse.clear()
            check(!pulse.moored && pulse.approach(.97,.0) == CurrentMotion.approach(.97,.0))
            pulse.offer(2,0,1,.0,.0,.20)
            check(pulse.z == .2)
            pulse.clear()
        }
        println("PASS: two independent berths, four bank distances and metered stops over competing currents")
    }
}
