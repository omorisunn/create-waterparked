package net.omori_sunny.create_waterparked.parkwork

import net.omori_sunny.create_waterparked.client.parkwork.WhirlpoolArc
import net.omori_sunny.create_waterparked.content.current.CurrentMotion
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.game.water.micro.MicroFallTracer
import net.omori_sunny.create_waterparked.game.water.micro.MicroNetworkSolver
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

internal object WhirlpoolTest {
    private val valve = WaterFixture.WHIRLPOOL_JET

    fun supply(spec: WorkSpec) {
        val n = spec.size.span
        val cycle = WorkCycle(spec)
        check(spec.rate == 5*n && spec.capacity == 1_000*n*n)
        cycle.fill(spec.rate-1,true)
        repeat(10) { check(cycle.tick() == 0 && cycle.fixtureAmount() == 0) }
        check(cycle.fill(spec.capacity,true) == spec.capacity-spec.rate+1)
        repeat(200*n) { check(cycle.tick() == spec.rate) }
        check(cycle.water == 0 && cycle.waitingForCharge)
        for (power in 0..15) {
            val jet = spec.jets[valve.outlet(power,17)]
            val t = jet.fallingTime(-16.0/9)
            val x = jet.x+jet.dx*t
            check(abs(abs(x)-16.0*(n+1)) < 1e-9 && (x > .0) == (power == 0))
            check(jet.dz == .0 && jet.z == 2.0-6*n)
        }
    }

    private fun streaks() {
        val motion = FixtureMotion(valve)
        val epoch = 2_000_000_000L
        motion.update(epoch,0,.8)
        check(motion.whirlTime(epoch+46.25) == 46.25) // shaft has crossed north
        motion.update(epoch+47,1,.8)
        check(motion.whirlTime(epoch+47.0) == 47.0)
        check(motion.whirlTime(epoch+49.5) == 44.5)
        motion.update(epoch+50,-1,.0)
        check(motion.whirlTime(epoch+83.5) == 44.0)
        motion.update(epoch+84,0,.8)
        check(motion.whirlTime(epoch+84.5) == 44.5)

        val arc = WhirlpoolArc()
        for (lane in CurrentMotion.Orbit.entries) for (direction in listOf(1,-1)) {
            val count = lane.ordinal+2
            for (i in 0 until count) for (t in 0..180) {
                val start = t+23.25
                arc.trace(lane,i,count,start,start+direction)
                arc.clip { x,z -> lane.contains(x*x+z*z) }
                check(arc.mask == (1 shl WhirlpoolArc.SEGMENTS)-1)
                for (j in arc.from.indices) {
                    val a = arc.from[j]
                    val b = arc.to[j]
                    check(abs(hypot(a.outerX-a.innerX,a.outerZ-a.innerZ)-.5) < 1e-9)
                    val delta = atan2(a.outerX*b.outerZ-a.outerZ*b.outerX,a.outerX*b.outerX+a.outerZ*b.outerZ)
                    check(abs(lane.radius*delta-direction*lane.speed) < 1e-12)
                }
                arc.clip { _,_ -> false }
                check(arc.mask == 0)
                // A dry outer bank must also hide the whole strip.
                arc.clip { x,z -> hypot(x,z) < lane.radius-.2 }
                check(arc.mask == 0)
            }
        }
        println("PASS whirlpool streaks: four wet annuli, redstone reversal, dry banks and signed speed")
    }

    fun run() {
        streaks()
        val rotor = FixtureMotion(valve)
        rotor.update(4,0,.8)
        val start = rotor.position(4.0)
        check(abs(rotor.position(7.5)-start+28.0) < 1e-6)
        val before = rotor.position(10.0)
        rotor.update(10,1,.5)
        check(rotor.position(10.0) == before && rotor.position(14.0) == before+32.0)
        rotor.update(14,-1,.0)
        check(rotor.position(14.0) == rotor.position(300.5))
        for (face in MicroFace.entries.take(4)) for (index in 0..26) {
            val source = MicroCoord.at(-39,4,72,index)
            val cell = MicroCell(MicroPartDef.WHIRLPOOL_JET.word(face))
            check(!cell.accepts(object : FluidKey {}))
            val surface = source.by*3-1.0/3
            var ready = false
            val solver = MicroNetworkSolver(mapOf(source to cell)) { a,b ->
                if (!ready) null
                else if (a.y >= surface && b.y <= surface) MicroFallTracer.stopAtWater(a,b,b.cell(),surface) else b
            }
            cell.water = cell.part.capacity
            cell.power = 0
            for (step in 0L..3L) check(solver.step(step).sprayed == 0 && cell.water == 100)
            ready = true
            cell.power = -1
            check(solver.step(4L).sprayed == 0 && cell.water == 100)
            for (step in 5L..104L) {
                cell.power = if (step < 55) 0 else 15
                val output = solver.step(step)
                check(output.loss == 1 && output.sprayed == 1 && cell.spilled+cell.water == 100L)
                val origin = cell.path.first()
                val relative = MicroPoint(origin.x-source.bx*3,origin.y-source.by*3,origin.z-source.bz*3)
                check(valve.microOutlet(index,face,relative) == valve.outlet(cell.power,step*2))
                check(abs(cell.path.last().y-surface) < 1e-5)
                val end = cell.path.last()
                val side = (end.z-origin.z)*face.dx-(end.x-origin.x)*face.dz
                check((side > 0) == (cell.power == 0))
            }
            check(solver.step(105L).sprayed == 0 && cell.water == 0 && cell.path.isEmpty())
        }
        for (lane in CurrentMotion.Orbit.entries) {
            for (drag in listOf(.80,.90,.94)) for (start in listOf(lane.radius-.4,lane.radius,lane.edge-.02))
                coast(lane,drag,start)
            val p = CurrentMotion.Pulse()
            for (d in listOf(.0,Double.NaN,Double.POSITIVE_INFINITY,lane.edge+.001)) {
                p.orbit(3,lane,d,.0,false)
                check(p.x == .0 && p.z == .0)
            }
            repeat(2) { order ->
                p.clear()
                if (order == 0) p.offer(7,0,-1,lane.radius,.0,.13)
                p.orbit(8,lane,lane.radius,.0,false)
                if (order == 1) p.offer(7,0,-1,lane.radius,.0,.13)
                check(p.z == -.13 && p.x == .0)
            }
        }
    }

    private fun coast(lane: CurrentMotion.Orbit, drag: Double, start: Double) {
        val pulse = CurrentMotion.Pulse()
        var x = start
        var z = .0
        var vx = .0
        var vz = .0
        repeat(2) { reverse ->
            var angle = .0
            repeat(800) { tick ->
                if (tick%CurrentMotion.PERIOD == 0) {
                    pulse.clear()
                    pulse.orbit(0,lane,x,z,reverse > 0)
                    check(abs(hypot(pulse.x,pulse.z)-lane.speed) < 1e-9)
                    vx = CurrentMotion.approach(vx,pulse.x)
                    vz = CurrentMotion.approach(vz,pulse.z)
                }
                if (drag == .94) { vx *= drag; vz *= drag }
                angle += atan2(x*vz-z*vx,x*x+z*z+x*vx+z*vz)
                x += vx
                z += vz
                if (drag != .94) { vx *= drag; vz *= drag }
                if (tick > 60) check(abs(hypot(x,z)-lane.radius) < .06)
            }
            check(if (reverse > 0) angle < -22 else angle > 22)
        }
    }
}
