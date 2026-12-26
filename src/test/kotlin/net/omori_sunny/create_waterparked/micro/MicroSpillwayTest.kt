package net.omori_sunny.create_waterparked.micro

import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroFace.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.game.water.micro.*
import net.omori_sunny.create_waterparked.client.micro.MicroSpillwayGeometry

object MicroSpillwayTest {
    @JvmStatic fun main(args: Array<String>) {
        for (f in MicroFace.entries.take(4)) for (d in MicroFace.entries) {
            val c = MicroCell(FLUME_SPILLWAY.word(f))
            val pipe = MicroCell(COPPER_PIPE.word(d))
            check(pipe.feeds(d.back,c) == (d != f))
            check(!c.feeds(d,pipe))
            check(MicroSpillway.joins(f,d,f) == (d.dy == 0 && d != f && d != f.back))
            check(!MicroSpillway.joins(f,d,f.back))
            val flume = MicroCell(FLUME.word(f))
            check(!pipe.feeds(d,flume))
            check(flume.feeds(d.back,c) == (d != f && d.dy == 0))
        }
        for (length in 1..80) for (step in -3L..9L) for (q in listOf(0,1,2,50*length)) {
            val widths = (0 until length).map { MicroSpillwayGeometry.edges(it>0,it+1<length).let { e -> e.last-e.first } }
            var x = 0
            check(widths.sumOf { w -> MicroSpillway.share(q,x,x+w,16*length-4,step).also { x+=w } } == q)
        }
        val nodes = (-2..2).associate { MicroCoord.of(it,3,0) to MicroCell(FLUME_SPILLWAY.word(N)) }
        val here = MicroCoord.of(-1,3,0)
        check(here.index%3 == 2 && here.next(E).bx == 0 && here.next(E).index%3 == 0)
        check(nodes.getValue(here).connectionMask(here,nodes::get) == (E.bit or W.bit) shl 6)
        nodes.values.first().water = 1
        val solver = MicroNetworkSolver(nodes) { a,b -> if (b.x in 0.0..1.0 && b.y < 2) a else b }
        check(solver.step(0,4).deferred && nodes.values.first().water == 1)
        check(solver.step(1).loss == 1 && nodes.values.all { it.path.size >= 2 && it.pathFluid == PlainWater })
        check(nodes.values.sumOf { it.flow } == 1 && nodes.getValue(here.next(E)).path.last().y > 1.5)
        check(nodes.getValue(here).path.last().y < 0)
        solver.step(2); check(nodes.values.all { it.path.isEmpty() })
        val port = MicroCell(FLUID_PORT.word(S)).apply { water = 50 }
        MicroNetworkSolver(nodes + (here.next(S) to port)).step(3)
        check(nodes.getValue(here).water == 50 && port.water == 0)
        println("PASS: five faces, negative seam, allocation, clip and passive inlet")
    }
}
