package net.omori_sunny.create_waterparked.parkwork

import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.game.water.micro.MicroNetworkSolver
import kotlin.math.abs

/** Exercise continuous charging and the sample trajectories shown in Ponder.
 * A pool is useful for the example, never an activation requirement. */
internal object DivingPlatformTest {
    fun run() {
        for (span in 0..3) {
            val plate = FixtureMotion(WaterFixture.DIVING_PLATFORM)
            val scale = maxOf(1,span)
            plate.update(0,-1,1.0)
            plate.aim(2,DiveAim.LIMIT)
            check(plate.boardAngle(2.0,span) == .0)
            var last = .0
            for (sub in 1..80) {
                val t = 2+sub*.25
                val angle = plate.boardAngle(t,span)
                check(angle <= last && plate.boardAngle(t,span) == angle)
                last = angle
            }
            check(abs(last*scale+8.0)<1e-6)
            plate.update(23,0,.8)
            plate.aim(23,0)
            check(plate.boardAngle(23.0,span) == last)
            check(abs(plate.boardAngle(25.25,span)*scale-24.0) < 1e-6)
            plate.update(26,-1,.3)
            check(plate.boardAngle(28.0,span) < .0)
            check(plate.boardAngle(30.5,span) > .0)
            check(plate.boardAngle(33.0,span) == .0)
            plate.aim(36,DiveAim.LIMIT)
            plate.boardAngle(36.0,span)
            check(plate.boardAngle(48.0,span) < .0)
            plate.aim(48,0)
            for (age in 0..24) check(plate.boardAngle(48+age*.25,span) <= .0)
            check(plate.boardAngle(55.0,span) == .0)
        }
        val motion = FixtureMotion(WaterFixture.DIVING_PLATFORM)
        motion.update(12,-1,1.0)
        motion.aim(12,DiveAim.LIMIT)
        check(DiveAim.marker(-1.0) == .0)
        for (age in 0L..(DiveAim.FULL*4).toLong()) {
            val position = checkNotNull(motion.marker(12.0+age))
            check(position == minOf(1.0,age.toDouble()/DiveAim.FULL) && motion.position(12.0+age) == .0)
            val snapshot = FixtureMotion(WaterFixture.DIVING_PLATFORM)
            snapshot.aim(12+age,DiveAim.remaining(age))
            check(snapshot.marker(12.0+age) == position)
            for (span in 0..3) {
                val arc = DiveArc.charged(span,position)
                if (age in 1L..DiveAim.FULL.toLong()) {
                    val prev = DiveArc.charged(span,DiveAim.marker(age-1.0))
                    check(arc.forward > prev.forward && arc.lift > prev.lift)
                }
                if (age == 0L) check(arc == DiveArc.of(span,1))
                if (age == DiveAim.FULL/2L) check(arc == DiveArc.of(span,2))
                if (age >= DiveAim.FULL) check(arc == DiveArc.of(span,3))
            }
        }
        motion.aim(100,13)
        check(motion.marker(101.5) == DiveAim.marker(DiveAim.LIMIT-11.5))
        motion.aim(102,0)
        check(motion.marker(102.0) == null)
        motion.update(110,0,.9)
        motion.update(111,0,.8)
        check(motion.position(110.0) == 0.0 && motion.position(111.5) == .5 && motion.position(113.0) == 1.0)
        motion.update(120,-1,.0)
        check(motion.position(121.5) == .5 && motion.position(123.0) == 0.0)
        var samples = 0
        for (span in 0..3) for (band in 1..3) {
            val arc = DiveArc.of(span,band)
            if (band > 1) {
                val prior = DiveArc.of(span,band-1)
                check(arc.forward > prior.forward && arc.lift > prior.lift && arc.rows > prior.rows)
            }
            val edge = DiveArc.dryRows(span)-.5
            val offsets = if (span == 0) listOf(-.5,-.333,.0,.333,.5) else listOf(-.28,.0,.28)
            val levels = if (span == 0) listOf(0.0,1.0/3,2.0/3) else listOf(0.0)
            for (start in levels) for (offset in offsets)
                for (grip in listOf(.6,1.0)) for (gravity in listOf(.0799,.08,.0801)) {
                    var x = offset
                    var y = start
                    var dx = arc.forward
                    var dy = arc.lift
                    var tick = 0
                    while (y > -.125 && tick < 30) {
                        y += dy
                        // Vertical motion resolves first, while the feet are still at the old x.
                        if (y < 0.0) check(x-.305 > edge) { "$span $band $start $offset $x" }
                        x += dx
                        check(x+.305 < edge+arc.rows && y+1.82 < arc.height)
                        dx *= .91*if (tick++ == 0) grip else 1.0
                        dy = (dy-gravity)*.98
                    }
                    check(tick in 8..24 && y in -1.1..-.125)
                    samples++
                }
        }
        micro()
        println("PASS: $samples hydraulic diving trajectories, continuous power and held full charge, paid jets and pressure recovery")
    }

    fun supply(spec: WorkSpec) {
        check(spec.jets.size == 2 && spec.jets[0].x == -spec.jets[1].x)
        for (jet in spec.jets) {
            check(abs(jet.z+jet.dz*jet.fallingTime(16.0)+16*(spec.size.span+1)) < 1e-8)
            check(jet.y == 14.0 && jet.dy > 0)
        }
        val tank = WorkCycle(spec)
        check(tank.capacity == 500*spec.size.span*spec.size.span)
        check(tank.fill(tank.capacity-1,true) == tank.capacity-1 && !tank.launchDive())
        check(tank.fill(1,true) == 1 && !tank.openHatch() && !tank.stepOnPad())
        repeat(60) { check(tank.tick() == 0 && tank.fixtureAmount() == 0) }
        check(tank.launchDive())
        repeat(10) {
            check(!tank.launchDive() && tank.fill(1,true) == 0)
            val copy = WorkCycle(spec)
            copy.restore(tank.water,tank.phase.ordinal,tank.elapsed,0)
            val paid = tank.tick()
            check(paid == tank.capacity/10 && copy.tick() == paid && copy.water == tank.water)
            check(portion(paid,0,2)+portion(paid,1,2) == paid)
        }
        check(tank.phase == Phase.FILL && tank.water == 0)
    }

    private fun micro() {
        for (face in MicroFace.entries.filter { it.dy == 0 }) {
            val origin = MicroCoord.of(-6,13,7)
            val plate = MicroCell(MicroPartDef.DIVING_PLATFORM.word(face))
            val drain = MicroCell(MicroPartDef.RETURN_DRAIN.word(face))
            val end = origin.next(face).next(face)
            val solver = MicroNetworkSolver(mapOf(origin to plate,end to drain))
            check(!plate.accepts(object : FluidKey {}))
            plate.water = 124
            check(!plate.launchDive())
            plate.water = 125
            for (tick in 0L..39L) check(solver.step(tick).sprayed == 0)
            check(!plate.openHatch() && !plate.stepOnPad() && plate.launchDive())
            check(solver.step(40,0).deferred && plate.water == 125 && plate.remaining == 10)
            repeat(5) {
                check(!plate.launchDive())
                val result = solver.step(41L+it)
                check(result.sprayed == 25 && result.loss == 0 && plate.water+drain.water == 125)
                val start = plate.path.first()
                check(start.x == origin.x+.5+.375*face.dx && start.z == origin.z+.5+.375*face.dz)
                check(start.y == origin.y+.875 && plate.path.last().cell() == end)
            }
            check(plate.phase == BucketPhase.FILL && plate.water == 0 && drain.water == 125)
        }
    }
}
