package net.omori_sunny.create_waterparked.parkwork

import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.park.BeachBallMotion
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.game.water.micro.MicroFallTracer
import net.omori_sunny.create_waterparked.game.water.micro.MicroNetworkSolver

internal object BubbleLiftTest {
    fun supply(spec: WorkSpec) {
        val cycle = WorkCycle(spec)
        val n = spec.size.span
        check(spec.rate == 8*n && spec.jets.size == 2)
        check(spec.jets.all { it.height(BubbleRise.CONTACT) == 16.0 })
        cycle.fill(spec.rate-1,true)
        repeat(40) { check(cycle.tick() == 0 && cycle.waitingForCharge) }
        cycle.fill(1,true)
        check(cycle.tick() == spec.rate && cycle.water == 0)
        check((0..19).sumOf { cycle.fill(spec.rate,true); cycle.tick() } == 160*n)
    }

    fun run() {
        columns()
        for (size in 0..3) {
            for (h in 1..12) settle(size,h)
            check(BubbleDrive.side(size) == if (size < 2) 1 else 2)
            check(BubbleRise.speed(size,0f) == .0 && BubbleRise.speed(size,Float.NaN) == .0)
            check(BubbleRise.speed(size,.01f) in .01..BubbleRise.speed(size))
            check(BubbleRise.speed(size,-32f) == BubbleRise.speed(size))
            check(BubbleRise.speed(size,64f) == BubbleRise.speed(size,-256f))
        }
        for (mesh in listOf(false,true)) {
            check(BubbleRise.drive(0f,mesh) == 0f)
            check(BubbleRise.drive(Float.NaN,mesh) == 0f)
            check(BubbleRise.drive(.001f,mesh)*64 == if (mesh) -1f else 1f)
            check(BubbleRise.drive(-32f,mesh) == if (mesh) 32f else -32f)
        }
        check(BubbleRise.microDrive(.001f) == 1 && BubbleRise.microDrive(-.001f) == -1)
        check(BubbleRise.microDrive(Float.NaN) == 0 && BubbleRise.microDrive(512f) == 25600)
        for (slot in 0..26) for (face in MicroFace.entries.take(4)) micro(slot,face)
        val rotor = FixtureMotion(WaterFixture.BUBBLE_LIFT)
        rotor.update(1,0,.2,rpm = 20f)
        check(rotor.position(3.0) == -12.0)
        rotor.update(3,1,.2,rpm = -40f)
        rotor.update(6,-1,.0)
        check(rotor.position(12.0) == 24.0)
    }

    private fun settle(size: Int, h: Int) {
        val surface = h-1.0/9
        var y = 0.0
        var v = 0.0
        for (t in 1..160) {
            val gap = surface-y-BeachBallMotion.RADIUS
            if (BubbleRise.liftBall(gap,v)) v = maxOf(v,BubbleRise.speed(size))
            val source = kotlin.math.floor(y+BeachBallMotion.SAMPLE)
            val depth = if (source < h-1) source+1.75-y else surface-y
            v = BeachBallMotion.vertical(v,source < h,depth)
            y += v
            if (t > 120) {
                check(kotlin.math.abs(v) < .04 && kotlin.math.abs(gap) < .08) {
                    "Ball never settled at the exit for size $size and $h layers"
                }
            }
        }
    }

    private fun columns() {
        val cache = BubbleColumns()
        // Stop at the first non-source (including an immediate glass lid).
        // Neither air clearance nor a fixed maximum depth is required.
        for (h in listOf(0,1,2,3,9,27,384,385)) {
            cache.reset()
            var reads = 0
            for (x in -2..2) for (z in -2..2) {
                val actual = cache.depth(x,z,384) { dy -> reads++; dy <= h }
                check(actual == minOf(384,h))
                check(cache.depth(x,z,384) { error("Rescanned water column") } == actual)
            }
            check(reads == 25*minOf(h+1,384))
            check(cache.depth(-3,0,384) { error("Escaped horizontal bound") } == 0)
        }
    }

    private fun micro(slot: Int, face: MicroFace) {
        val cellPos = MicroCoord.at(-16,-7,-17,slot)
        val c = MicroCell(MicroPartDef.BUBBLE_LIFT.word(face))
        check(!c.accepts(object : FluidKey {}))
        var ready = false
        var reads = 0
        val probe = object : MicroFallTracer.Probe, MicroNetworkSolver.BubbleProbe {
            override fun clip(a: MicroPoint,b: MicroPoint): MicroPoint = error("No regular fall here")
            override fun reserveRise(pos: MicroCoord,cell: MicroCell): Boolean {
                check(pos == cellPos && cell === c)
                reads++
                return ready
            }
        }
        val solver = MicroNetworkSolver(mapOf(cellPos to c),probe=probe)
        c.water = 1
        check(solver.step(0).sprayed == 0 && reads == 0)
        c.water = 7
        c.power = -1
        check(solver.step(1).sprayed == 0 && reads == 0)
        c.power = 0
        check(solver.step(2).sprayed == 0 && c.water == 7 && reads == 0)
        c.shaft = BubbleRise.microDrive(32f)
        check(solver.step(3).sprayed == 0 && c.water == 7)
        ready = true
        check(solver.step(4,0).sprayed == 0 && c.water == 7)
        if (slot < 18) {
            check(solver.step(5).sprayed == 0 && c.water == 7 && reads == 0)
            return
        }
        for (step in 1..3) {
            c.power = if (step == 1) 0 else 15
            if (step == 3) c.shaft = -c.shaft
            val reverse = step == 2
            val r = solver.step(4L+step)
            check(r.sprayed == 2 && r.loss == 2 && c.water+2*step == 7)
            check(c.path == BubbleRise.plume(cellPos,face,reverse))
            val a = c.path.first()
            val local = MicroPoint(a.x-3*cellPos.bx,a.y-3*cellPos.by,a.z-3*cellPos.bz)
            check(WaterFixture.BUBBLE_LIFT.microOutlet(slot,face,local) == if (reverse) 1 else 0)
            check(c.path.last().y == cellPos.y+1.0)
        }
        check(solver.step(8).sprayed == 0 && c.water == 1 && c.path.isEmpty() && reads == 4)
        c.water = 8
        c.power = 0
        check(solver.step(9).sprayed == 2 && c.path == BubbleRise.plume(cellPos,face,true))
        c.shaft = 0
        check(solver.step(10).sprayed == 0 && c.water == 6 && c.path.isEmpty() && reads == 5)
        check(c.urgentFlowChange) // stop immediately, without waiting for the normal snapshot
    }
}
