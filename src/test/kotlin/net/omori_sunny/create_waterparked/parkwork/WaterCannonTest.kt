package net.omori_sunny.create_waterparked.parkwork

import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.game.water.micro.MicroNetworkSolver
import kotlin.math.abs

internal object WaterCannonTest {
    fun supply(spec: WorkSpec) {
        val n = spec.size.span
        check(spec.capacity == n*n*250 && spec.jets.size == 2)
        for (mode in 0..1) {
            val cycle = WorkCycle(spec)
            val high = mode == 1
            check(cycle.fill(spec.capacity-1,true) == spec.capacity-1 && !cycle.fireCannon(high))
            check(cycle.fill(1,true) == 1 && cycle.tick() == 0 && cycle.fireCannon(high))
            repeat(10) {
                val saved = WorkCycle(spec)
                saved.restore(cycle.water,cycle.phase.ordinal,cycle.elapsed,cycle.driveCode)
                check(saved.phase == Phase.DUMP && saved.driveCode == mode)
                check(!saved.fireCannon(!high) && saved.fill(1,true) == 0)
                check(cycle.tick() == spec.capacity/10 && saved.tick() == spec.capacity/10)
            }
            check(cycle.phase == Phase.FILL && cycle.water == 0 && cycle.driveCode == 0)
        }
    }

    fun run() {
        for (span in 0..3) {
            val (low,high) = CannonJet.jets(span)
            val datum = if (span == 0) 32.0/3 else .0
            val t = (16*(2+span)+low.z)/-low.dz
            val h = (16*(3+2*span)-8+high.z)/-high.dz
            check(abs(low.height(t)+datum+16.0/9) < 1e-6)
            check(abs(high.height(h)+datum-16*(span+1)-8) < 1e-6 && high.dy == -high.dz)
        }
        for (turn in 0..3) {
            val grid = MicroGrid()
            val word = MicroPartDef.WATER_CANNON.word(MicroFace.entries[turn])
            check(grid.put(22,word))
            val cell = requireNotNull(grid[22])
            check(!cell.accepts(object : FluidKey {}))
            val p = MicroCoord.of(1,2,1)
            val solver = MicroNetworkSolver(mapOf(p to cell))
            for (mode in 0..1) {
                cell.water = 99
                check(!cell.fireCannon(mode == 1))
                cell.water = 100
                check(cell.fireCannon(mode == 1))
                repeat(5) {
                    val aux = grid.aux()
                    check(MicroGrid.restore(1 shl 22,grid.parts(),grid.water(),aux)?.get(22)?.control == mode)
                    aux[3] = 2
                    check(MicroGrid.restore(1 shl 22,grid.parts(),grid.water(),aux) == null)
                    cell.power = if (mode == 0) 15 else 0
                    check(!cell.fireCannon(false))
                    check(solver.step(1L+it+5L*mode).sprayed == 20 && cell.water == 80-20*it)
                    check(WaterFixture.WATER_CANNON.microOutlet(22,cell.face,cell.path.first()) == mode)
                }
                check(cell.phase == BucketPhase.FILL && cell.water == 0 && cell.control == 0)
            }
        }
        println("PASS: two cannon elevations, four target distances, 40 measured micro steps and saved charges")
    }
}
