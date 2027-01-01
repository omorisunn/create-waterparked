package net.omori_sunny.create_waterparked.client.ponder.scenes

import net.minecraft.core.BlockPos
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroFace.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.game.water.micro.MicroFallTracer
import net.omori_sunny.create_waterparked.game.water.micro.MicroNetworkSolver

/** Replaceable water circuits on the micro showcase. Coordinates are in
 * actual microcells, including the offset from the edge of the scene. */
internal class MicroFixtureBench(val device: MicroPartDef) {
    private fun at(x: Int, y: Int, z: Int) = MicroCoord.of(3+x,3+y,6+z)
    val loop = device == LIFT_PLATFORM
    val intake = if (loop) at(4,1,1) else at(0,1,1)
    val pump = intake.next(if (loop) S else E)
    val nozzle = when (device) {
        ROCKING_TROUGH -> at(5,4,1)
        LIFT_PLATFORM -> pump.next(U)
        WHIRLPOOL_JET, SWEEPER_JET -> at(4,6,1)
        WAVE_MAKER -> at(5,2,1)
        POLO_GOAL -> at(4,5,1)
        else -> at(4,2,1)
    }
    val selector = at(7,2,1)
    val tank = BlockPos.of(at(0,1,1).host).west()
    val drive = BlockPos.of(pump.host).north()
    val control = if (device == BRIDGE_SPOUT) BlockPos.of(selector.host).east() else BlockPos.of(nozzle.host).north()

    private val parts = buildMap {
        if (loop) {
            put(intake,RETURN_DRAIN.word(E))
            put(pump,BRASS_PUMP.word(U))
            put(nozzle,LIFT_PLATFORM.word(N))
            // Run around the pump, not through its side. The inlet is below.
            for (i in intArrayOf(14,5,8,7)) put(MicroCoord(nozzle.host,i),COPPER_PIPE.word(D))
            return@buildMap
        }
        put(intake,FLUID_PORT.word(W))
        put(pump,BRASS_PUMP.word(E))
        put(at(2,1,1),COPPER_PIPE.word(E))
        if (device == POLO_GOAL) {
            // Carry the feed above the lane. Leave every cell under the
            // whistle and the source under that housing open to the ball.
            for (y in 2..6) put(at(2,y,1),COPPER_PIPE.word(U))
            put(at(3,6,1),COPPER_PIPE.word(E))
            put(nozzle.next(U),COPPER_PIPE.word(U))
            put(nozzle,device.word(E))
            return@buildMap
        }
        if (device == SPRAY_RING) {
            // Approach from two cells away. The west stream must pass
            // through the cell next to the nozzle before reaching its drain.
            put(at(2,2,1),COPPER_PIPE.word(U))
            put(at(2,3,1),COPPER_PIPE.word(U))
            put(at(3,3,1),COPPER_PIPE.word(E))
            put(nozzle.next(U),COPPER_PIPE.word(E))
        } else if (device == ROCKING_TROUGH) {
            // Keep the falling paths AND both lower inlets clear of the supply line.
            for (x in 2..5) put(at(x,1,0),COPPER_PIPE.word(E))
            for (y in 2..3) put(at(5,y,0),COPPER_PIPE.word(U))
        } else put(at(3,1,1),COPPER_PIPE.word(E))
        if (device == WAVE_MAKER) put(at(4,1,1),COPPER_PIPE.word(E))
        if (device == WHIRLPOOL_JET || device == SWEEPER_JET) for (y in 1..4) put(at(4,y,1),COPPER_PIPE.word(U))
        if (device.fixture?.overhead == true) {
            put(at(3,2,1),COPPER_PIPE.word(U))
            put(at(3,3,1),COPPER_PIPE.word(U))
            put(nozzle.next(U),COPPER_PIPE.word(E))
        } else if (device != SPRAY_RING) put(nozzle.next(D),COPPER_PIPE.word(U))
        put(nozzle,device.word(if (device.fixture?.topInlet == true || device == ROCKING_TROUGH) S else E))
        fun drain(cell: MicroCoord) { put(cell,RETURN_DRAIN.word(S)) }
        when (device) {
            BRIDGE_SPOUT -> {
                put(selector,SWITCH_SPOUT.word(E))
                drain(selector.next(N).next(N))
                drain(selector.next(S).next(S))
            }
            SPRAY_RING -> for (x in -1..1) for (z in -1..1) if (x != 0 || z != 0) drain(at(4+x,0,1+z))
            INDEX_SPRINKLER -> for (face in listOf(N,E,S,W)) drain(nozzle.next(face).next(face))
            PULSE_GEYSER, DIVING_PLATFORM, BALL_SPOUT, LIFT_PLATFORM, WHIRLPOOL_JET, WAVE_MAKER, SWEEPER_JET, WATER_CANNON, BUBBLE_LIFT, MOORING_JET -> Unit
            SURF_PAD -> drain(nozzle.next(E).next(E).next(E))
            RAFT_ARCH -> drain(at(9,2,1))
            DRENCH_TANK, TIMED_CURTAIN -> drain(nozzle.next(D).next(D))
            ROCKING_TROUGH -> {
                for (x in listOf(4,6)) put(at(x,2,1),ROCKING_TROUGH.word(S))
                for (x in listOf(3,5,7)) drain(at(x,0,1))
            }
            else -> error(device)
        }
    }
    val hosts = parts.keys.map { BlockPos.of(it.host) }.distinct()
    val grids = mutableMapOf<BlockPos,MicroGrid>()
    val cells = mutableMapOf<MicroCoord,MicroCell>()
    private lateinit var solver: MicroNetworkSolver
    private var step = 0L
    var supply = 0; private set
    var occupied = false

    fun reset(amount: Int) {
        cells.clear()
        grids.clear()
        for ((p,word) in parts) {
            val grid = grids.getOrPut(BlockPos.of(p.host)) { MicroGrid() }
            check(grid.put(p.index,word))
            cells[p] = checkNotNull(grid[p.index])
        }
        cells.getValue(pump).power = if (loop) 0 else 15
        occupied = false
        solver = if (device == BUBBLE_LIFT) MicroNetworkSolver(cells, probe = object :
            MicroFallTracer.Probe, MicroNetworkSolver.BubbleProbe {
            override fun clip(a: MicroPoint,b: MicroPoint) = b
            override fun reserveRise(pos: MicroCoord, cell: MicroCell) = pos == nozzle
        }) else if (device == DIVING_PLATFORM) MicroNetworkSolver(cells) { a, b ->
            // The pool starts immediately beyond the micro host. Clip at the surface.
            if (a.y >= 5.65 && b.y < 5.65 && b.x >= 9.0) a else b
        } else if (device == WATER_CANNON) MicroNetworkSolver(cells) { a,b ->
            val target = nozzle.center().x+7.5
            val surface = 8.0/3
            when {
                a.x < target && b.x >= target && a.y > nozzle.y -> a.lerp(b,(target-a.x)/(b.x-a.x))
                a.y >= surface && b.y < surface -> a.lerp(b,(surface-a.y)/(b.y-a.y))
                else -> b
            }
        } else if (device == BALL_SPOUT) MicroNetworkSolver(cells) { a, b ->
            if (a.y >= 8.0/3 && b.y <= 8.0/3 && b.x >= 9.0) a else b
        } else if (device == WHIRLPOOL_JET || device == SWEEPER_JET || device == WAVE_MAKER || device == POLO_GOAL) MicroNetworkSolver(cells) { a,b ->
            val surface = if (device == WHIRLPOOL_JET || device == SWEEPER_JET) 8.0+2.0/3 else 5.0+2.0/3
            if (a.y >= surface && b.y <= surface) a.lerp(b,(a.y-surface)/(a.y-b.y)) else b
        } else MicroNetworkSolver(cells)
        step = 0L
        supply = amount
    }

    fun prime() {
        check(loop && supply == 125)
        cells.getValue(intake).water = supply
        supply = 0
    }

    fun feed() {
        if (!loop) draw()
        if (device == MOORING_JET) cells.getValue(nozzle).power = if (occupied) 1 else 0
        solver.step(step++)
    }

    private fun draw() {
        val input = cells.getValue(intake)
        val request = solver.intakeRequests(step)[intake] ?: 0
        val drawn = minOf(supply,request)
        input.water += drawn
        supply -= drawn
    }
}
