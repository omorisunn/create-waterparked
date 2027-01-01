package net.omori_sunny.create_waterparked.parkwork

import net.omori_sunny.create_waterparked.client.particle.WaveCrest
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.game.water.micro.MicroFallTracer
import net.omori_sunny.create_waterparked.game.water.micro.MicroNetworkSolver
import javax.imageio.ImageIO
import kotlin.math.abs

internal object WaveMakerTest {
    fun supply(spec: WorkSpec) {
        val n = spec.size.span
        val jet = spec.jets.single()
        val time = jet.fallingTime(16*8.0/9)
        check(abs(jet.z+time*jet.dz+16*(1+n/2)) < 1e-8)
        val cycle = WorkCycle(spec)
        val wave = checkNotNull(cycle.wave)
        check(wave.unit == n*n*250 && wave.bands == 4)
        for (amount in 0..cycle.capacity) {
            val band = amount/wave.unit
            cycle.restore(amount,Phase.FILL.ordinal,0,0)
            check(cycle.tick() == 0)
            check(wave.reach(amount) == band*(n+1))
            check(wave.radius(amount) == when (n) {
                1 -> if (band >= 3) 1 else 0
                2 -> if (band == 4) 2 else if (band >= 2) 1 else 0
                else -> maxOf(0,band-1)
            })
            check(wave.reserve(7,1,amount) == (band > 0))
            check(!wave.reserve(7,1,amount))
            check(cycle.fixtureAmount() == amount-amount%wave.unit)
            check(cycle.tick() == wave.unit*band && cycle.tick() == 0)
            check(cycle.water == amount%wave.unit)
        }
        // No post-stroke timer. A new reservation can use a real refill
        // immediately, while a duplicate request cannot spend it twice.
        cycle.restore(0,Phase.FILL.ordinal,0,0)
        repeat(8) { step ->
            check(cycle.fill(wave.unit,true) == wave.unit)
            check(wave.reserve(step.toLong(),1,cycle.water))
            check(!wave.reserve(step.toLong(),1,cycle.water))
            check(cycle.tick() == wave.unit && cycle.water == 0)
            check(!wave.reserve(step.toLong(),1,cycle.water) && cycle.tick() == 0)
        }
        check(wave.reserve(7,0,cycle.capacity))
        cycle.restore(cycle.capacity,Phase.DUMP.ordinal,3,1)
        check(!wave.busy && cycle.phase == Phase.FILL && cycle.tick() == 0 && cycle.water == cycle.capacity)
        check(!wave.rising(15) && !wave.rising(0) && wave.rising(1) && !wave.rising(15))
        check(!wave.rising(0) && !wave.rising(-1) && !wave.rising(15))
        repeat(3) { issue ->
            check(wave.reserve(100,3,cycle.capacity))
            wave.invalidate(if (issue == 0) 105 else 102,if (issue == 1) 2 else 3,if (issue == 2) 0 else cycle.capacity)
            check(wave.pending == 0)
        }
    }

    /** Even one-quad displays retain a forward lip. No spray or fallback
     * sheet crosses the cell boundary into a closed lane or a pool wall. */
    private fun crests() {
        // One cell of sheet is a block across and half a block long.
        for ((id,height) in listOf("wave_face" to 8,"wave_lip" to 4)) {
            val path = "/assets/create_waterparked/textures/particle/$id.png"
            val art = checkNotNull(javaClass.getResourceAsStream(path)).use { ImageIO.read(it) }
            check(art.width == 16 && art.height == height)
            for (x in 0 until art.width) check((0 until height).any { y -> art.getRGB(x,y) ushr 24 >= 192 })
        }
        for (width in 1..7) for (band in 1..4) for (face in MicroFace.entries.take(4)) {
            val x = face.dx*width.toDouble()
            val z = face.dz*width.toDouble()
            check(WaveCrest.valid(x,band.toDouble(),z))
            val crest = WaveCrest(x,band.toDouble(),z)
            check(crest.dx == face.dx.toDouble() && crest.dz == face.dz.toDouble())
            for (budget in 0..WaveCrest.MAX_QUADS) {
                var front = -.5
                for (i in 0..32) {
                    var faces = 0
                    var lips = 0
                    crest.sample(i/8.0,budget) { ahead, side, height, half, run, rise, sprite, alpha ->
                        check(abs(ahead)+run*.5 <= .5001 && abs(side)+half <= width*.5+.0001)
                        check(height+.5*abs(rise) <= .5 && height-.5*abs(rise) >= -.01)
                        check(sprite in 0..2 && alpha in 0..255)
                        if (sprite == 1) {
                            check(ahead >= front)
                            front = ahead
                            lips++
                        }
                        faces++
                    }
                    check(faces <= budget && (lips == 0) == (budget == 0))
                }
                if (budget > 0) check(front > .3)
            }
        }
        for (n in listOf(.0,.5,8.0,Double.NaN,Double.POSITIVE_INFINITY)) {
            check(!WaveCrest.valid(n,1.0,.0) && !WaveCrest.valid(1.0,n,.0))
        }
        check(!WaveCrest.valid(-1.0,3.0,2.0))
    }

    fun run() {
        crests()
        for (radius in 0..3) for (bits in 0 until (1 shl (2*radius+1))) {
            val front = WaveFront.connected(bits,radius)
            for (side in -radius..radius) {
                val open = (minOf(0,side)..maxOf(0,side)).all { bits and (1 shl (it+radius)) != 0 }
                check((front and (1 shl (side+radius)) != 0) == open)
            }
        }
        // Grid storage persists real water only. An unpaid click must
        // neither drain on load nor resurrect a travelling front.
        val grid = MicroGrid()
        check(grid.put(23,MicroPartDef.WAVE_MAKER.word(MicroFace.E)))
        val cell = checkNotNull(grid[23])
        cell.water = 249
        check(checkNotNull(cell.wave).reserve(7,1,cell.water))
        val copy = checkNotNull(MicroGrid.restore(grid.occupied,grid.parts(),grid.water(),grid.aux()))
        check(copy[23]?.water == 249 && copy[23]?.wave?.busy == false)
        val paddle = FixtureMotion(WaterFixture.WAVE_MAKER)
        paddle.update(19,-1,.5)
        paddle.update(20,0,.0)
        paddle.update(21,-1,.0)
        check(paddle.position(20.0) == 0.0 && paddle.position(22.0) == 1.0 && paddle.position(30.0) == .0)
        check(paddle.position(21.0) == .5 && paddle.position(26.0) == .5)

        for (face in MicroFace.entries.take(4)) {
            val source = MicroCoord.at(-17,3,31,22+face.dx+3*face.dz)
            val cell = MicroCell(MicroPartDef.WAVE_MAKER.word(face))
            check(!cell.accepts(object : FluidKey {}))
            val wave = checkNotNull(cell.wave)
            check(wave.unit == 125 && wave.reach(249) == 2 && wave.reach(250) == 4 && wave.radius(250) == 0)
            val surface = source.by*3+8.0/3
            var loaded = false
            val solver = MicroNetworkSolver(mapOf(source to cell)) { a,b ->
                if (!loaded) null else if (a.y >= surface && b.y <= surface)
                    MicroFallTracer.stopAtWater(a,b,b.cell(),surface) else b
            }
            cell.water = 249
            check(!wave.reserve(0,face.ordinal,124) && wave.reserve(0,face.ordinal,249))
            check(solver.step(0).deferred && cell.water == 249 && cell.flow == 0)
            loaded = true
            check(solver.step(1,0).deferred && cell.water == 249)
            val shot = solver.step(2)
            check(shot.sprayed == 125 && shot.loss == 125 && cell.water == 124 && cell.spilled == 125L)
            val end = cell.path.last()
            check(abs(end.y-surface) < .00001)
            check(abs(end.x-(source.bx*3+1.5+3*face.dx)) < .001 && abs(end.z-(source.bz*3+1.5+3*face.dz)) < .001)
            check(solver.step(3).sprayed == 0 && !wave.busy && cell.water == 124)
            cell.water = 250
            check(wave.reserve(10,face.ordinal,250))
            check(solver.step(5).loss == 250 && cell.water == 0 && cell.spilled == 375L)
            check(!wave.busy)
        }
    }
}
