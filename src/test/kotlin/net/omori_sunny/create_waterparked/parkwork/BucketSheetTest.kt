package net.omori_sunny.create_waterparked.parkwork

import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.micro.MicroBucketSheet
import net.omori_sunny.create_waterparked.client.parkwork.BucketSheet
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.game.water.micro.MicroFallTracer
import net.omori_sunny.create_waterparked.network.MicroStatePayload.Visual
import kotlin.math.*

/** Inspect the submitted quads, including atlas cuts, before any float or camera transforms. */
internal object BucketSheetTest {
    private const val EPS = .0001 / 16
    private data class Quad(val a: Vec3, val b: Vec3, val c: Vec3, val d: Vec3,
                            val v0: Double, val v1: Double, val u0: Double, val u1: Double) {
        val start get() = a.lerp(b,.5)
        val end get() = d.lerp(c,.5)
    }
    private class Mesh : BucketSheet.Sink {
        val quads = mutableListOf<Quad>()
        override fun emit(a: Vec3,b: Vec3,c: Vec3,d: Vec3,v0: Double,v1: Double,u0: Double,u1: Double) {
            quads.add(Quad(a,b,c,d,v0,v1,u0,u1))
        }
    }
    private fun close(a: Vec3,b: Vec3) = a.distanceTo(b) < EPS
    private fun continuous(lane: List<Quad>) {
        for ((p,q) in lane.zipWithNext()) {
            check(close(p.d,q.a) && close(p.c,q.b)) { "Disconnected rows: $p -> $q" }
            check(abs(p.v1-q.v0) < 1e-7 || abs(p.v1-q.v0-1) < 1e-7) { "UV phase reset" }
        }
        check(lane.all { it.v0 >= 0 && it.v1 <= 1.0000001 && it.v1 >= it.v0 })
    }

    /** Undo facing and drum rotation, then clip the actual edges to the wooden rim's Z slab.
     * The two endpoints alone miss a connection that dives through the wood between them. */
    private fun clearRim(rows: List<Quad>, center: Vec3, forward: Vec3, degrees: Double,
                         pivot: Double, top: Double, outside: Double, inside: Double) {
        val theta = Math.toRadians(degrees)
        fun local(p: Vec3): Vec3 {
            val delta = p.subtract(center).scale(16.0)
            val z = -delta.dot(forward)
            return Vec3(0.0,pivot+delta.y*cos(theta)+z*sin(theta),8+z*cos(theta)-delta.y*sin(theta))
        }
        fun clear(a: Vec3, b: Vec3) {
            val dz = b.z-a.z
            if (max(a.z,b.z) <= outside+1e-7 || min(a.z,b.z) >= inside-1e-7) return
            val lo = if (abs(dz) < 1e-8) 0.0 else ((outside-a.z)/dz).coerceIn(0.0,1.0)
            val hi = if (abs(dz) < 1e-8) 1.0 else ((inside-a.z)/dz).coerceIn(0.0,1.0)
            val y0 = a.lerp(b,lo).y; val y1 = a.lerp(b,hi).y
            check(min(y0,y1) >= top-1e-7 && (y0+y1)*.5 > top+1e-7) {
                "Sheet hidden by rim y=$top z=$outside..$inside: $a -> $b"
            }
        }
        for (quad in rows) {
            clear(local(quad.a),local(quad.d)); clear(local(quad.b),local(quad.c))
            val start = local(quad.start); val end = local(quad.end)
            clear(start,end)
            check(abs(quad.v1-quad.v0-start.distanceTo(end)/16) < EPS) { "Flow V doesn't follow the fold" }
        }
    }

    private fun normal(spec: WorkSpec, face: Direction) {
        val cycle = WorkCycle(spec)
        cycle.fill(spec.capacity/2,true)
        val n = spec.size.span
        val count = spec.jets.size
        val stops = intArrayOf(-513,4910,2220,0,-1,5301,1900).copyOf(count)
        fun mesh(ends: IntArray, angle: Double = -90.0) = Mesh().apply {
            BucketSheet.parkwork(spec,face,angle,cycle.water.toDouble()/spec.capacity,ends,18.75,this)
        }.quads
        // TIP reaches the stop before any debit. Even DUMP alone does not imply a path.
        repeat(spec.duration(Phase.TIP)) { check(cycle.tick() == 0) }
        for (ends in listOf(intArrayOf(),IntArray(count))) for (angle in listOf(-90.0,-85.05,0.0)) {
            val surface = mesh(ends,angle)
            check(surface.isNotEmpty() && surface.all { abs(it.start.y-it.end.y) < EPS })
        }
        val side = Vec3(-face.stepZ.toDouble(),0.0,face.stepX.toDouble())
        // Moving models: [top, outer Z, inner Z] = [12,3,6], [19,0,3], [26,-3,0].
        fun exposed(rows: List<Quad>, angle: Double) = clearRim(rows,Vec3(.5,spec.pivot/16.0,.5),
            Vec3(face.stepX.toDouble(),0.0,face.stepZ.toDouble()),angle,spec.pivot.toDouble(),
            5+7.0*n,6-3.0*n,9-3.0*n)
        val lip = ParkworkFlow.point(spec.jets[count/2],0.0,face)
        val lipWidth = listOf(8,20,36)[n-1]/16.0
        repeat(spec.duration(Phase.DUMP)) { step ->
            check(cycle.tick() > 0)
            if (step != 0 && cycle.phase != Phase.RETURN) return@repeat
            val rows = mesh(stops)
            exposed(rows,-90.0)
            check(rows.any { abs(it.end.y-lip.y) < EPS && it.start.y > lip.y+EPS }) {
                "${spec.id} $face: no face between the level surface and the lip, ${cycle.water} mB"
            }
            val lanes = List(count) { i -> rows.filter { abs(it.u0-i.toDouble()/count) < EPS } }
            if (cycle.water > 0) {
                val front = lanes.first().first { it.start.y-it.end.y > EPS }
                val h = spec.pivot+(3*n-1.1)*(2.0*cycle.water/spec.capacity-1)
                check(abs(front.start.y-h/16) < EPS)
                check(abs(front.a.distanceTo(front.b)*count-listOf(5.9,17.9,33.9)[n-1]/16) < EPS)
            }
            for ((i,lane) in lanes.withIndex()) {
                if (stops[i] == 0) {
                    check(lane.all { abs(it.end.y-it.start.y) < EPS })
                    continue
                }
                continuous(lane)
                val mouth = lane.first { close(it.a,lip.add(side.scale((i.toDouble()/count-.5)*lipWidth))) }
                check(close(mouth.b,lip.add(side.scale(((i+1.0)/count-.5)*lipWidth))))
                check(abs(mouth.v0-(-18.75/12).mod(1.0)) < EPS)
                val target = ParkworkFlow.point(spec.jets[i],abs(stops[i])/ParkworkFlow.STEPS,face)
                check(close(lane.last().end,target)) { "${spec.id}: changed jet $i endpoint" }
                if (i > 0 && stops[i-1] != 0) for ((l,r) in lanes[i-1].zip(lane)) {
                    check(close(l.b,r.a) && close(l.c,r.d) && l.u1 == r.u0 && l.v0 == r.v0 && l.v1 == r.v1)
                }
            }
        }
        val returning = -90*(1-BucketMotion.bounce(.99/spec.duration(Phase.RETURN)))
        exposed(mesh(IntArray(count) { -513 },returning),returning)
        check(cycle.water == 0 && cycle.phase == Phase.RETURN && mesh(intArrayOf()).isEmpty())
    }

    private fun micro(face: MicroFace, slot: Int) {
        val origin = MicroCoord(0,slot)
        val cell = MicroCell(MicroPartDef.TIPPING_BUCKET.word(face))
        fun trace(probe: MicroFallTracer.Probe) = MicroFallTracer(emptyMap(),probe).traceFall(origin,cell,0)!!.path
        val path = trace { _,b -> b }
        val clipped = trace { a,b -> a.lerp(b,.5) }
        val blocked = trace { a,_ -> a }
        val atRim = trace { a,b ->
            val h = origin.y+2.4/16
            if (b.y < h) a.lerp(b,(h-a.y)/(b.y-a.y)) else b
        }
        val v = Visual(150,0,0,BucketPhase.DUMP,0,false,false,path)
        check(MicroBucketSheet.flow(v.copy(paid=false)) == null)
        check(MicroBucketSheet.flow(v.copy(path=emptyList())) == null)
        check(MicroBucketSheet.flow(v.copy(phase=BucketPhase.TIP)) == null)
        val empty = v.copy(water=0,content=null)
        val last = empty.copy(phase=BucketPhase.RETURN)
        check(MicroBucketSheet.flow(empty) == PlainWater && MicroBucketSheet.flow(last) == PlainWater)
        val honey = object : FluidKey {}
        check(MicroBucketSheet.flow(last.copy(pathFluid=honey)) === honey)
        fun MicroPoint.vec() = Vec3(x,y,z)
        val center = origin.center().vec()
        val forward = Vec3(face.dx.toDouble(),0.0,face.dz.toDouble())
        val angle = Math.toRadians(-110.0)
        val lip = center.add(forward.scale(-4.75*(sin(angle)-cos(angle))/16))
            .add(0.0,4.75*(cos(angle)+sin(angle))/16,0.0)
        for (state in listOf(v,last)) for (points in listOf(path,clipped,blocked,atRim,Visual.unpack(v.packed()).path)) {
            val mesh = Mesh()
            MicroBucketSheet.draw(slot,face,-110.0,state.water/500.0,points,5.75,mesh)
            val lane = mesh.quads
            clearRim(lane,center,forward,-110.0,8.0,12.75,3.25,4.25)
            if (state.water > 0) {
                val surface = lane.first()
                check(abs(surface.a.distanceTo(surface.b)-7.94/16) < EPS && abs(surface.start.y-surface.end.y) < EPS)
            }
            if (points.last().y < lip.y) {
                val mouth = lane.indexOfFirst { close(it.start,lip) }
                check(mouth > 0) { "Micro $face slot $slot: missing low lip, ${state.water} mB" }
                check(abs(lane[mouth].a.distanceTo(lane[mouth].b)-.5) < EPS)
                check(abs(lane[mouth].v0-(-5.75/12).mod(1.0)) < EPS)
                check(lane.drop(mouth).all { it.end.y <= it.start.y+EPS }) { "Stream turned uphill" }
                check(lane.any { close(it.end,points[1].vec().with(Direction.Axis.Y,lip.y)) })
            }
            continuous(lane)
            check(close(lane.last().end,points.last().vec())) { "Moved micro collision" }
        }
        // A solid neighbour can clip exactly at the launch point. The empty drum has
        // already started its rebound before the next two-tick snapshot clears that path.
        val returning = -110*(1-BucketMotion.bounce(1.99/BucketPhase.RETURN.duration))
        for (points in listOf(blocked,path,atRim)) {
            val rebound = Mesh()
            MicroBucketSheet.draw(slot,face,returning,0.0,points,7.99,rebound)
            clearRim(rebound.quads,center,forward,returning,8.0,12.75,3.25,4.25)
            check(close(rebound.quads.last().end,points.last().vec())) { "Dropped the clip during RETURN" }
        }
        val dry = Mesh()
        MicroBucketSheet.draw(slot,face,-110.0,0.0,emptyList(),5.75,dry)
        check(dry.quads.isEmpty())
    }

    fun run() {
        for (face in MicroFace.entries.filter { it.dy == 0 }) {
            for (size in WorkSize.entries) normal(WorkSpec(WorkKind.TIPPING_BUCKET,size),
                Direction.fromDelta(face.dx,0,face.dz)!!)
            for (slot in listOf(0,13,25)) micro(face,slot)
        }
        println("PASS: bucket sheets, three sizes and micro, four facings, clipped ends and final debit")
    }
}
