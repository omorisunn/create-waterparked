package net.omori_sunny.create_waterparked.parkwork

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.shapes.BooleanOp
import net.minecraft.world.phys.shapes.Shapes
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroFace.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.game.water.micro.MicroFallTracer
import net.omori_sunny.create_waterparked.game.water.micro.MicroNetworkSolver
import net.omori_sunny.create_waterparked.network.MicroStatePayload
import kotlin.math.abs

internal object LiftPlatformTest {
    fun full(spec: WorkSpec) {
        val n = spec.size.span
        val charge = 500*n*n
        val jet = spec.jets.single()
        val time = jet.fallingTime(16.0)
        check(abs(jet.z+jet.dz*time+16*(n/2+1)) < 1e-8)
        check(jet.height((-8.0*(if (n == 1) 1 else 3)-jet.z)/jet.dz) > 16.0)

        val tank = WorkCycle(spec)
        fun verify(height: Int) {
            val copy = WorkCycle(spec).also { it.restore(tank.water,tank.phase.ordinal,tank.elapsed,tank.driveCode) }
            check(tank.lift == height && copy.lift == height)
            check(copy.phase == tank.phase && copy.driveCode == tank.driveCode && copy.elapsed == tank.elapsed)
            check(copy.fixtureAmount() == tank.fixtureAmount())
        }
        check(tank.fill(charge-1,true) == charge-1)
        check(!tank.advanceLift { _,_ -> error("Insufficient pressure") } && tank.tick() == 0)
        check(tank.fill(25,true) == 1)
        for (age in 1..30) {
            if (age <= 10) {
                check(!tank.advanceLift { _,_ -> false })
                verify(age-1)
            }
            check(tank.advanceLift { from,to -> check(age == to && from+1 == to); true })
            check(tank.water == charge && tank.fill(1,true) == 0)
            verify(minOf(age,10))
            if (age < 30) check(tank.tick() == 0)
        }
        repeat(10) { index ->
            check(tank.phase == Phase.DUMP && !tank.advanceLift { _,_ -> error("Retracting") })
            check(tank.tick() == charge/10)
            verify(9-index)
        }
        check(tank.phase == Phase.FILL && tank.water == 0)
        tank.restore(0,Phase.FILL.ordinal,0,10)
        verify(0)
        for (bad in intArrayOf(Int.MIN_VALUE,-1,0,6,10,Int.MAX_VALUE)) {
            tank.restore(charge/2,Phase.DUMP.ordinal,bad,10)
            check(tank.water == charge/2 && tank.phase == Phase.FILL && tank.lift == 0)
        }

        for (step in 0..10) {
            val body = FixtureBody(spec,step)
            val top = (6+step)/16.0
            for (turn in 0..3) for (cell in spec.cells) {
                val part = body.shape(turn,cell)
                check(abs(part.max(Direction.Axis.Y)-top) < 1e-8)
                val rise = top-.25
                val expected = ((n-.25)*(n-.25)*rise+n*n*.25+2*2*1.25/4096)
                if (cell != Cell.ORIGIN) continue
                val volume = spec.cells.sumOf { body.shape(turn,it).toAabbs().sumOf { b -> b.xsize*b.ysize*b.zsize } }
                check(abs(volume-expected) < 1e-8) { "Mismatched float collision $n $turn $step" }
            }
        }
    }

    private class World : MicroFallTracer.Probe, MicroNetworkSolver.LiftSafety {
        var jam = true
        var loaded = true
        override fun raise(pos: MicroCoord, from: Int, to: Int): Boolean {
            check(to == from+2)
            return !jam
        }
        override fun clip(a: MicroPoint, b: MicroPoint): MicroPoint? = if (loaded) b else null
    }

    fun run() {
        val motion = FixtureMotion(WaterFixture.LIFT_PLATFORM)
        motion.update(20,-1,1.0,lift=0)
        motion.update(21,-1,1.0,lift=1)
        check(motion.position(21.5) == .5 && motion.position(22.0) == 1.0)
        motion.update(30,-1,1.0,lift=3)
        check(motion.position(30.5) == 1.5 && motion.position(31.0) == 2.0 && motion.position(32.0) == 3.0)
        motion.update(40,0,.8,lift=1)
        check(motion.position(41.0) == 2.0 && motion.position(42.0) == 1.0 && motion.position(400.0) == 1.0)
        val origin = BlockPos(-300,50,255)
        val alien = object : FluidKey {}
        for (f in listOf(N,E,S,W)) for (index in 0..26) {
            val grid = MicroGrid()
            check(grid.put(index,LIFT_PLATFORM.word(f)))
            val cell = checkNotNull(grid[index])
            check(!cell.accepts(alien))
            val pos = MicroCoord(origin.asLong(),index)
            val drain = MicroCell(RETURN_DRAIN.word(E))
            val world = World()
            val solver = MicroNetworkSolver(mapOf(pos to cell,pos.next(f) to drain),probe=world)
            var step = 0L
            fun advance(height: Int, budget: Int = 1) {
                val result = solver.step(step++,budget)
                check(result.loss == 0 && result.generated == 0 && cell.water+drain.water == 125)
                check(cell.lift == height) { "micro lift $pos $step got ${cell.lift}, expected $height" }
                val copy = checkNotNull(MicroGrid.restore(grid.occupied,grid.parts(),grid.water(),grid.aux()))
                check(copy[index]?.lift == height && copy[index]?.phase == cell.phase)
                val shape = MicroFixtureCollision.union(copy)
                check(abs(shape.max(Direction.Axis.Y)-(index/9+(6+height)/16.0)/3) < 1e-8)
                check(!Shapes.joinIsNotEmpty(shape,MicroVoxelShapes.boxes[index],BooleanOp.ONLY_FIRST))
                val visual = cell.visualAt(origin,step*2,null)
                check(MicroStatePayload.Visual.unpack(visual.packed()).since.toInt() == height)
            }
            cell.water = 125
            advance(0)
            world.jam = false
            repeat(14) { advance(minOf(10,(it+1)*2)) }
            advance(10,0)
            check(cell.phase == BucketPhase.DUMP && cell.control == 10)
            for (bad in intArrayOf(0,1,25,100,124))
                check(MicroGrid.restore(grid.occupied,grid.parts(),intArrayOf(bad),grid.aux()) == null)
            world.loaded = false
            advance(10)
            check(cell.remaining == 10 && cell.water == 125)
            world.loaded = true
            repeat(5) {
                advance(8-2*it)
                check(drain.water == (it+1)*25)
            }
            check(cell.water == 0 && cell.phase == BucketPhase.FILL)
            for (bad in intArrayOf(-1,1,2,10,29,30,Int.MAX_VALUE)) {
                val data = grid.aux().also { it[3] = bad }
                check(MicroGrid.restore(grid.occupied,grid.parts(),grid.water(),data) == null)
            }
        }
        println("PASS: four float sizes, clearance, blocked rises, 108 micro layouts and paid returns")
    }
}
