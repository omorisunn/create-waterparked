package net.omori_sunny.create_waterparked.micro

import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.shapes.Shapes
import net.omori_sunny.create_waterparked.client.micro.microRenderBounds
import net.omori_sunny.create_waterparked.network.MicroStatePayload.Visual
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
        mixedSheets()
        deferredSheet()
        changingDrive()
        occupancy()
        renderBounds()
        println("PASS: five faces, negative seam, allocation, clip and passive inlet")
    }

    private fun changingDrive() {
        val pump = MicroCell(BRASS_PUMP.word(U))
        val row = List(4) { MicroCell(FLUME_SPILLWAY.word(N)).apply { water = 50 } }
        val cells = buildMap {
            row.forEachIndexed { i,c -> put(MicroCoord.of(i,18,0),c) }
            for (z in 1..3) put(MicroCoord.of(0,18,z),MicroCell(FLUME_SPILLWAY.word(E)))
            put(MicroCoord.of(12,18,0),pump)
        }
        val solver = MicroNetworkSolver(cells)
        pump.shaft = 2
        check(solver.step(0,2).deferred)
        pump.shaft = 3
        check(solver.step(1,2).loss == 200)
        check(row.all { it.water == 0 && it.path.last().z < 0 })

        // The corner can become the start of a perpendicular sheet of
        // equal length. Its old staged northward columns are now invalid.
        val corner = row.first()
        corner.water = 50
        check(solver.step(2,2).deferred)
        corner.word = corner.facing(E)
        check(solver.step(3,2).deferred && corner.water == 50)
        check(solver.step(4,2).loss == 50)
        check(corner.path.first().x == 1.0)
    }

    private fun deferredSheet() {
        // The hosts stay loaded. Only the fall at x=47 crosses into the
        // northwest chunk, which can unload while the sheet is waiting.
        for (width in listOf(4,257,513,1025)) {
            val budget = if (width == 4) 2 else 256
            val nodes = (47 until 47+width).associate { x ->
                MicroCoord.of(x,18,0) to MicroCell(FLUME_SPILLWAY.word(N)).apply { water = 50 }
            }
            var loaded = true
            var blocked = false
            val clip = MicroFallTracer.Probe { a,b ->
                when {
                    b.z >= 0 || b.x >= 48 -> b
                    !loaded -> null
                    blocked && b.y < 15 -> a
                    else -> b
                }
            }
            val sheet = object : MicroFallTracer.SheetProbe {
                override fun clearHost(cell: MicroCoord) = cell.bx != 15
                override fun clipColumn(a: MicroPoint,b: MicroPoint,cell: MicroCoord,lane: MicroFallTracer.Lane?): MicroPoint? {
                    val end = lane?.point(b) ?: b
                    val hit = clip.clip(lane?.point(a) ?: a,end)
                    return if (hit === end) b else hit
                }
            }
            val solver = MicroNetworkSolver(nodes,probe = if (width > 512) sheet else clip)
            val turns = (width-1)/budget
            var step = 0L
            repeat(turns) { check(solver.step(step++,budget).deferred) }
            loaded = false
            val stopped = solver.step(step++,budget)
            check(stopped.deferred && stopped.loss == 0)
            check(nodes.values.all { it.water == 50 && it.path.isEmpty() })
            loaded = true
            repeat(turns) { check(solver.step(step++,budget).deferred) }
            blocked = true
            val paid = solver.step(step,budget)
            check(!paid.deferred && paid.loss == width*50)
            check(nodes.values.all { it.water == 0 })
            check(nodes.values.first().path.last().y >= 15)
            check(nodes.values.last().path.last().y < 15)
        }
    }

    private fun occupancy() {
        val boxes = MicroVoxelShapes.boxes
        fun checkShape(mask: Int) {
            val reference = boxes.indices.fold(Shapes.empty()) { s,i ->
                if (mask and (1 shl i) == 0) s else Shapes.or(s,boxes[i])
            }
            check(MicroVoxelShapes.union(mask).toAabbs() == reference.toAabbs())
        }
        checkShape(0)
        val random = kotlin.random.Random(128324)
        repeat(64) { checkShape(random.nextInt(1 shl 27)) }
        for (i in boxes.indices) checkShape((1 shl 27)-1 xor (1 shl i))
        for (set in ShowcaseCircuit.layout.keys.groupBy { it.host }.values)
            checkShape(set.fold(0) { mask,k -> mask or (1 shl k.index) })
        for (a in boxes.indices) for (b in a..boxes.lastIndex) {
            if (a%3 > b%3 || a/3%3 > b/3%3) continue
            var mask = 0
            for (i in a..b) if (i%3 in a%3..b%3 && i/3%3 in a/3%3..b/3%3)
                mask = mask or (1 shl i)
            checkShape(mask)
        }
        checkShape(1 or (1 shl 2) or (1 shl 10)) // three separated cells
    }

    private fun renderBounds() {
        val frames = arrayOfNulls<MicroWaterparkBlockEntity.Frame>(27)
        fun frame(vararg path: MicroPoint) = MicroWaterparkBlockEntity.Frame(
            Visual(1,0,0,BucketPhase.FILL,0,false,false,path.toList()),0,.0,.0)
        for (pos in listOf(BlockPos.ZERO,BlockPos(-29_999_983,-60,29_999_983))) {
            val host = AABB(pos).inflate(.25)
            check(microRenderBounds(pos,frames) == host)
            // A stream can turn back before the tip. Its middle point is still
            // visible, even when both ends and the host lie outside the frustum.
            frames[0] = frame(MicroPoint(.5,.5,.5),MicroPoint(-1.25,5.5,2.0),MicroPoint(.5,1.0,.5))
            frames[26] = frame(MicroPoint(2.5,2.5,2.5),MicroPoint(3.5,-11.0,4.75))
            val expected = AABB(pos.x-1.25/3,pos.y-11.0/3,pos.z.toDouble(),
                pos.x+3.5/3,pos.y+5.5/3,pos.z+4.75/3).inflate(.25)
            check(microRenderBounds(pos,frames) == expected)
            frames.fill(null)
        }
    }

    /** A wide sheet carries its geometry. Reusing the row buffer must
     * preserve both the per-fluid ledger and each emitter's actual position. */
    private fun mixedSheets() {
        val dye = object : FluidKey {}
        val cells = linkedMapOf<MicroCoord,MicroCell>()
        fun sheet(z: Int) = List(7) { x ->
            MicroCell(FLUME_SPILLWAY.word(N)).also { cells[MicroCoord.of(x-3,9,z)] = it }
        }
        val first = sheet(-18)
        val second = sheet(-9)
        fun fill(row: List<MicroCell>) {
            for (i in row.indices) {
                if (i in 2..3) continue
                if (i >= 4) row[i].content = dye
                row[i].water = 50
            }
        }
        fun paid(row: List<MicroCell>,z: Int) {
            check(row.sumOf { it.flow } == 250 && row.all { it.water == 0 })
            for ((i,c) in row.withIndex()) {
                check(c.pathFluid == if (i < 4) PlainWater else dye)
                check(c.path.first().x == i-2.5 && c.path.first().z == z.toDouble())
            }
        }
        fill(first)
        fill(second)
        var loaded = true
        val solver = MicroNetworkSolver(cells) { _,b ->
            if (!loaded && b.z > -12 && b.x in .0..1.0) null else b
        }
        check(solver.step(0,4).loss == 0 && cells.values.sumOf { it.water } == 500)
        val one = solver.step(1,7)
        check(one.deferred && one.lostByFluid == mapOf(PlainWater to 100,dye to 150))
        paid(first,-18)
        check(second.all { it.path.isEmpty() } && second.sumOf { it.water } == 250)
        val two = solver.step(2,3)
        check(!two.deferred && two.lostByFluid == one.lostByFluid)
        paid(second,-9)
        fill(first)
        fill(second)
        val both = solver.step(3,14)
        check(!both.deferred && both.lostByFluid == mapOf(PlainWater to 200,dye to 300))
        paid(first,-18)
        paid(second,-9)

        // Discard a row interrupted by an unloaded column while leaving the
        // other sheet free to use the same scratch buffer.
        fill(first)
        fill(second)
        loaded = false
        val interrupted = solver.step(4,20)
        check(interrupted.deferred && interrupted.lostByFluid == one.lostByFluid)
        check(second.all { it.path.isEmpty() } && second.sumOf { it.water } == 250)
        paid(first,-18)
        loaded = true
        check(solver.step(5,7).lostByFluid == one.lostByFluid)
        paid(second,-9)
    }
}
