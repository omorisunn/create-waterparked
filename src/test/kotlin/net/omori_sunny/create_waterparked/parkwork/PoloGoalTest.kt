package net.omori_sunny.create_waterparked.parkwork

import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.game.water.micro.MicroNetworkSolver
import kotlin.math.abs

internal object PoloGoalTest {
    fun supply(spec: WorkSpec) {
        val gate = WorkCycle(spec)
        val n = spec.size.span
        check(gate.capacity == n*n*250)
        check(gate.fill(gate.capacity-1,true) == gate.capacity-1 && !gate.scoreGoal())
        check(gate.fill(1,true) == 1 && gate.tick() == 0)
        check(!gate.serveBall() && !gate.openHatch() && gate.scoreGoal())
        repeat(10) {
            check(!gate.scoreGoal() && gate.fill(1,true) == 0)
            check(gate.tick() == gate.capacity/10)
        }
        check(gate.water == 0 && gate.phase == Phase.FILL && !gate.scoreGoal())
        val jet = spec.jets.single()
        val t = jet.fallingTime(-16.0/9)
        check(abs(jet.z+t*jet.dz+16*(1+.5*n)) < 1e-7)
    }

    fun run() {
        for (face in Direction.Plane.HORIZONTAL) for ((span, aperture) in PoloMouth.entries.withIndex()) {
            val x = -143.5
            val z = 278.5
            val line = if (span == 0) 1.0/6 else .5
            fun p(a: Double, b: Double, y: Double = 64.0-.375-1.0/9) =
                Vec3(x+(a+line)*face.stepX-b*face.stepZ,y,z+(a+line)*face.stepZ+b*face.stepX)
            fun cross(points: List<Vec3>, strike: Vec3 = points.first()): Vec3? {
                val shot = PoloShot(strike,80)
                for ((from,to) in points.zipWithNext())
                    aperture.crossing(face,x,64,z,shot,from,to)?.let { return it }
                return null
            }
            val limit = listOf(.0625,.125,.5,1.0)[span]
            for (sign in listOf(-1,1)) {
                val good = sign*(limit-.001)
                fun path(side: Double = good) = (4 downTo -4).map { p(it*.125,side) }
                val run = path()
                check(checkNotNull(cross(run)).distanceTo(p(-.375,good)) < 1e-8)
                check(cross(run.dropLast(2)) == null && cross(run.reversed()) == null)
                check(cross(path(sign*limit)) == null && cross(path(sign*(limit+.001))) == null)
                check(cross(run,p(.375,good)) == null && cross(run.drop(2)) == null)
                for (index in 1..7) {
                    val a = .5-index*.125
                    // Keep each invalid touch below one substep in length.
                    val clipped = run.toMutableList()
                    clipped[index] = p(a,sign*(limit+.001))
                    check(cross(clipped) == null)
                    clipped.removeAt(index)
                    check(cross(clipped) == null)
                }
                check(cross(run.subList(0,5)+run.subList(3,9)) == null) // backed out, then crept over
                for (height in listOf(63.9,63.25)) check(cross((4 downTo -4).map { p(it*.125,good,height) }) == null)
            }
            // Integrate the return with wet drag. A strike on either side
            // travels the same distance down the lane and settles on axis.
            for (side in listOf(.0,limit-.001,.001-limit)) {
                val start = p(-.45,side)
                var pos = start
                var v = aperture.rebound(face,x,z,start)
                repeat(200) {
                    v = v.scale(.94)
                    pos = pos.add(v)
                    val offset = (pos.z-z)*face.stepX-(pos.x-x)*face.stepZ
                    check(abs(offset) <= abs(side)+1e-7 && offset*side >= -1e-7)
                }
                val distance = face.stepX*(pos.x-start.x)+face.stepZ*(pos.z-start.z)
                check(abs(distance-(3+2*span)) < .0001 && abs((pos.z-z)*face.stepX-(pos.x-x)*face.stepZ) < .00001)
            }
        }
        for (turn in 0..3) {
            val cell = MicroCell(MicroPartDef.POLO_GOAL.word(MicroFace.entries[turn]))
            val solver = MicroNetworkSolver(mapOf(MicroCoord.of(2,8,4) to cell))
            check(!cell.accepts(object : FluidKey {}))
            cell.water = 99
            check(!cell.scoreGoal())
            cell.water = 100
            check(!cell.serveBall() && solver.step(0).sprayed == 0 && cell.scoreGoal())
            check(solver.step(1,0).deferred && cell.water == 100 && cell.remaining == 10)
            repeat(5) {
                check(!cell.scoreGoal())
                check(solver.step(it+2L).sprayed == 20 && cell.water == 80-it*20)
            }
            check(cell.phase == BucketPhase.FILL && cell.spilled == 100L && !cell.scoreGoal())
        }
        println("PASS: water polo line, grazes, approach, depth, return ranges, four charged whistles")
    }
}
