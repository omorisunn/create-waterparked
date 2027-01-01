package net.omori_sunny.create_waterparked.parkwork

import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroFace.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.game.water.micro.MicroNetworkSolver

internal object TimedCurtainTest {
    fun run() {
        for (power in 1..15) {
            for (size in WorkSize.entries) full(size,power)
            micro(power)
        }
        val hand = FixtureMotion(WaterFixture.TIMED_CURTAIN)
        hand.update(0,-1,1.0,60)
        check(hand.position(0.0) == -62.0 && hand.position(30.0) == 0.0)
        hand.update(43,-1,1.0,17)
        check(hand.position(60.0) == 62.0)
        hand.update(60,0,.9)
        hand.update(70,-1,.0)
        check(hand.position(73.0) == -62.0)
    }

    private fun full(size: WorkSize, power: Int) {
        val spec = WorkSpec(WorkKind.TIMED_CURTAIN,size)
        val tank = WorkCycle(spec)
        repeat(2) {
            check(tank.fill(spec.capacity-1,true) == spec.capacity-1)
            check(!tank.advanceCurtain(0) && !tank.advanceCurtain(15) && tank.tick() == 0)
            check(tank.fill(1,true) == 1 && !tank.openHatch())
            repeat(65) { check(!tank.advanceCurtain(power) && tank.tick() == 0) }
            check(!tank.advanceCurtain(-1) && tank.advanceCurtain(0))
            check(!tank.advanceCurtain(-1) && tank.advanceCurtain(power))
            repeat(4*power) { t ->
                check(tank.tick() == 0 && tank.fixtureAmount() == 0 && tank.water == spec.capacity)
                check(tank.countdown == 4*power-t)
                check(CurtainControl.signal(tank.countdown) == power-t/4)
                tank.restore(tank.water,tank.phase.ordinal,tank.elapsed,tank.driveCode)
                check(tank.advanceCurtain(if (t%2 == 0) 0 else 15))
            }
            check(tank.phase == Phase.DUMP && tank.countdown == 0)
            repeat(10) {
                check(!tank.advanceCurtain(15) && tank.fill(1,true) == 0)
                check(tank.tick() == spec.capacity/10)
            }
            check(tank.phase == Phase.FILL && tank.water == 0 && tank.tick() == 0)
        }
    }

    private fun micro(power: Int) {
        val origin = MicroCoord.of(1,5,-1)
        val grid = MicroGrid()
        check(grid.put(origin.index,TIMED_CURTAIN.word(E)))
        val gate = checkNotNull(grid[origin.index])
        val drain = MicroCell(RETURN_DRAIN.word(N))
        var loaded = false
        val solver = MicroNetworkSolver(mapOf(origin to gate,origin.next(D).next(D) to drain)) { _,b ->
            b.takeIf { loaded }
        }
        gate.water = 250
        gate.power = 15
        check(solver.step(0).sprayed == 0 && gate.countdown == 0)
        gate.power = 0
        check(solver.step(1).sprayed == 0)
        gate.power = power
        for (t in 0 until 2*power) {
            check(solver.step(2L+t).sprayed == 0)
            check(gate.countdown == 4*power-2*t && gate.water == 250)
            val copy = checkNotNull(MicroGrid.restore(grid.occupied,grid.parts(),grid.water(),grid.aux()))
            check(copy[origin.index]!!.countdown == gate.countdown && gate.persistedChange)
            gate.power = if (t%2 == 0) 0 else -1
        }
        val at = 2L+2*power
        check(solver.step(at).deferred && gate.countdown == 0)
        check(gate.phase == BucketPhase.DUMP && gate.remaining == 10)
        loaded = true
        check(solver.step(at+1,0).deferred && gate.remaining == 10)
        repeat(5) {
            val result = solver.step(at+2+it)
            check(result.sprayed == 50 && result.loss == 0 && gate.water+drain.water == 250)
        }
        check(gate.phase == BucketPhase.FILL && drain.water == 250)
        for (v in listOf(1,62)) {
            val bad = grid.aux().apply { this[3] = v }
            check(MicroGrid.restore(grid.occupied,grid.parts(),grid.water(),bad) == null)
        }
    }
}
