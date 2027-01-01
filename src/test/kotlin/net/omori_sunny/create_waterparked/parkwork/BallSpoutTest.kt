package net.omori_sunny.create_waterparked.parkwork

import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.park.BeachBallMotion
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.game.water.micro.MicroFallTracer
import net.omori_sunny.create_waterparked.game.water.micro.MicroNetworkSolver
import kotlin.math.abs

/** Independently replay beach ball drag, buoyancy and gravity. The requested
 * pass ends on first contact with the water, with no mid-flight steering. */
internal object BallSpoutTest {
    fun run() {
        trajectories()
        micro()
        val motion = FixtureMotion(WaterFixture.BALL_SPOUT)
        motion.update(10,-1,1.0)
        motion.update(12,0,.9)
        motion.update(13,0,.8)
        check(motion.position(12.0) == .0 && motion.position(13.5) == .5 && motion.position(15.0) == 1.0)
        motion.update(22,-1,.0)
        check(motion.position(23.5) == .5 && motion.position(25.0) == .0)
    }

    private fun trajectories() {
        val mark = Vec3(-345.5,60.0+(8f/9f).toDouble(),-538.5)
        var samples = 0
        for (span in 0..3) for (face in Direction.Plane.HORIZONTAL) for (high in listOf(false,true)) {
            val serve = BallServe.of(span,high)
            check(serve.blocks == if (high) 5+2*span else 3+span)
            val panel = (if (high) 1 else -1)*BallServe.panelWidth(span)*.5
            val depth = if (span == 0) 8.0 else 8.0*span-1
            fun hit(across: Double, y: Double, rear: Double) = BallSpout.valve(face,span,
                face.clockWise.stepX*across-face.stepX*rear,y,face.clockWise.stepZ*across-face.stepZ*rear)
            check(hit(panel,9.0,depth) === serve)
            check(hit(panel,4.9,depth) == null && hit(panel,14.1,depth) == null)
            check(hit(.0,9.0,depth) == null && hit(panel,9.0,-depth) == null)
            check(hit(BallServe.panelWidth(span)+.1,9.0,depth) == null)
            for (x in listOf(-.45,.0,.45)) for (z in listOf(-.45,.0,.45)) for (b in -8..8) {
                var position = mark.add(x,b*.02-.375,z)
                var velocity = checkNotNull(serve.impulse(mark,face,position))
                var ticks = 0
                var apex = .0
                var out = false
                do {
                    val wet = position.y+.01 < 61.0
                    val depthNow = mark.y-position.y
                    val next = if (wet) velocity.multiply(.94,.85,.94)
                        .add(.0,((depthNow-.375)*.13).coerceIn(-.035,.09),.0)
                    else velocity.add(.0,-.035,.0).scale(.99)
                    check(next == BeachBallMotion.step(velocity,wet,depthNow))
                    velocity = next
                    check(velocity.lengthSqr() < 2.25)
                    position = position.add(velocity)
                    if (position.y > mark.y) out = true
                    apex = maxOf(apex,position.y-mark.y)
                    check(++ticks <= 40)
                } while (!out || position.y > mark.y)
                val target = mark.relative(face,serve.blocks.toDouble())
                check(abs(position.x-target.x) < 1e-6 && abs(position.z-target.z) < 1e-6)
                check(apex in .1..4.0 && (!high || apex > 1.2))
                samples++
            }
        }
        println("PASS: $samples beach ball serves with bob height, two valves, all turns, buoyancy and air drag")
    }

    fun supply(spec: WorkSpec) {
        val span = spec.size.span
        val jet = spec.jets.single()
        val end = jet.fallingTime(-16.0/9)
        val reach = if (span == 1) 16.0 else 32.0
        check(abs(jet.z+end*jet.dz+reach) < 1e-8 && jet.height(end) < 0)
        val cycle = WorkCycle(spec)
        check(cycle.capacity == 500*span*span)
        check(cycle.fill(cycle.capacity-1,true) == cycle.capacity-1 && !cycle.serveBall())
        check(cycle.fill(1,true) == 1 && !cycle.launchDive() && !cycle.openHatch() && !cycle.stepOnPad())
        repeat(90) { check(cycle.tick() == 0 && cycle.fixtureAmount() == 0) }
        check(cycle.serveBall())
        repeat(10) {
            val copy = WorkCycle(spec)
            copy.restore(cycle.water,cycle.phase.ordinal,cycle.elapsed,0)
            check(!copy.serveBall() && !cycle.serveBall() && cycle.fill(100,true) == 0)
            val paid = cycle.tick()
            check(paid == cycle.capacity/10 && copy.tick() == paid && copy.water == cycle.water)
        }
        check(cycle.water == 0 && cycle.phase == Phase.FILL)
    }

    private fun micro() {
        for (index in 0..26) for (face in MicroFace.entries.take(4)) {
            val origin = MicroCoord.at(-525,40,-392,index)
            val spout = MicroCell(MicroPartDef.BALL_SPOUT.word(face))
            val cells = mapOf(origin to spout)
            val trace = MicroFallTracer(cells) { _,b -> b }
            val path = checkNotNull(trace.traceFall(origin,spout,0)).path
            val start = path.first()
            check(start == origin.center().move(MicroFace.U,.25).move(face,.3125))
            val end = path[path.lastIndex-1]
            check(abs(end.y-119-2.0/3) < 1e-6)
            check(end.cell().bx == origin.bx+face.dx && end.cell().bz == origin.bz+face.dz)
            val direction = face.dx*(end.x-origin.bx*3-1.5)+face.dz*(end.z-origin.bz*3-1.5)
            check(abs(direction-3) < 1e-6)
            val solver = MicroNetworkSolver(cells)
            check(!spout.accepts(object : FluidKey {}))
            spout.water = 124
            check(!spout.serveBall())
            spout.water = 125
            check(solver.step(0).sprayed == 0 && !spout.openHatch() && !spout.launchDive() && spout.serveBall())
            check(solver.step(1,0).deferred && spout.water == 125 && spout.remaining == 10)
            repeat(5) {
                check(!spout.serveBall())
                check(solver.step(2L+it).sprayed == 25 && spout.water == 100-25*it)
                check(spout.path == path)
            }
            check(spout.phase == BucketPhase.FILL && spout.water == 0 && spout.spilled == 125L)
        }
        println("PASS: 108 micro ball spouts, centered stream endpoints, paused supply and exact release")
    }
}
