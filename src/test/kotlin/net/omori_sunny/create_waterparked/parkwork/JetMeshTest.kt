package net.omori_sunny.create_waterparked.parkwork

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.parkwork.FoamSources
import net.omori_sunny.create_waterparked.client.micro.MicroWaterPass
import net.omori_sunny.create_waterparked.client.parkwork.JetFoam
import net.omori_sunny.create_waterparked.client.parkwork.JetMesh
import net.omori_sunny.create_waterparked.client.parkwork.hasWaterGeometry
import net.omori_sunny.create_waterparked.client.parkwork.waterRenderBounds
import net.omori_sunny.create_waterparked.content.micro.BucketPhase
import net.omori_sunny.create_waterparked.content.micro.MicroCell
import net.omori_sunny.create_waterparked.content.micro.MicroCoord
import net.omori_sunny.create_waterparked.content.micro.MicroFace
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef
import net.omori_sunny.create_waterparked.content.micro.MicroPoint
import net.omori_sunny.create_waterparked.content.parkwork.NozzleMotion
import net.omori_sunny.create_waterparked.content.parkwork.ParkworkFlow
import net.omori_sunny.create_waterparked.content.parkwork.SweeperJet
import net.omori_sunny.create_waterparked.content.parkwork.WorkSpec
import net.omori_sunny.create_waterparked.content.parkwork.WorkKind
import net.omori_sunny.create_waterparked.game.water.micro.MicroFallTracer
import net.omori_sunny.create_waterparked.network.MicroStatePayload.Visual
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.roundToInt

/** No GL context. Collect the same positions, light bands and sprite coordinates
 * submitted to the client, including cuts at whole texture repeats. */
internal object JetMeshTest {
    private class Point(val p: Vec3, val u: Float, val v: Float)
    private val points = ArrayList<Point>()
    private val mesh = JetMesh { x,y,z,u,v,nx,ny,nz,shine ->
        check(x.isFinite() && y.isFinite() && z.isFinite())
        check(abs(nx*nx+ny*ny+nz*nz - 1f) < 1e-5f && shine in 0..3)
        check(u in 0f..1f && v in 0f..1f)
        points.add(Point(Vec3(x.toDouble(),y.toDouble(),z.toDouble()),u,v))
    }

    private fun close(a: Vec3,b: Vec3) {
        check(a.distanceToSqr(b) < 1e-9) { "stream seam $a to $b" }
    }

    private fun checkStrip(start: Vec3, stop: Vec3, sides: Int, density: Double, width: Double, cap: Boolean) {
        val group = 4*sides
        val count = points.size - if (cap) 4 else 0
        check(count in group..6000 && count % group == 0)
        fun mid(k: Int, end: Boolean): Vec3 {
            val offset = if (end) 2 else 0
            var total = Vec3.ZERO
            for (j in 0 until sides) {
                val i = k+4*j+offset
                total = total.add(points[i].p).add(points[i+1].p)
            }
            return total.scale(.5/sides)
        }
        close(mid(0,false),start)
        close(mid(count-group,true),stop)
        for (k in 0 until count step group) {
            val length = mid(k,false).distanceTo(mid(k,true))
            for (j in 0 until sides) {
                val i = k+j*4
                val a = points[i]
                val b = points[i+1]
                val c = points[i+2]
                val d = points[i+3]
                if (k > 0) {
                    close(a.p,points[i-group+3].p)
                    close(b.p,points[i-group+2].p)
                }
                if (sides == 4) {
                    val next = k+4*((j+1)%4)
                    close(b.p,points[next].p)
                    close(c.p,points[next+3].p)
                }
                check(abs((b.u-a.u)-width*density) < 1e-6)
                check(abs((c.v-b.v)-length*density) < 1e-5)
                check(a.u == d.u && b.u == c.u && a.v == b.v && c.v == d.v)
            }
        }
        if (cap) for (i in 0..3) close(points[count+i].p,points[count-group+4*i+3].p)
    }

    private fun nozzles() {
        val t = 4_000_000_000L
        val now = t.toDouble()
        val dry = intArrayOf()
        val face = Direction.WEST
        check(NozzleMotion.supports(WorkKind.FOUNTAIN_NOZZLE))
        check(NozzleMotion.supports(WorkKind.PULSE_GEYSER))
        check(!NozzleMotion.supports(WorkKind.SWEEPER_JET))
        var checks = 0
        for (spec in WorkSpec.all.filter { NozzleMotion.supports(it.kind) }) {
            for (jets in listOf(spec.jets,spec.verticalJets).distinct()) {
                val wet = IntArray(jets.size) { -(jets[it].end*ParkworkFlow.STEPS).roundToInt() }
                val motion = NozzleMotion(jets.size,dry)
                motion.update(t,jets,wet)
                val partial = wet.copyOf().also { it[0] /= 2 }
                motion.update(t+2,jets,partial)
                check(motion.displayEnds(now+2,partial)[0] == partial[0])
                for ((i,jet) in jets.withIndex()) {
                    val port = motion[i]
                    val end = abs(partial[i])/ParkworkFlow.STEPS
                    fun draw(tick: Double) {
                        points.clear()
                        mesh.stream(jet,face,end,tick,true,port)
                    }
                    val start = ParkworkFlow.point(jet,.0,face)
                    draw(now)
                    check(points.isEmpty())
                    draw(now+2)
                    check(port.pressure(now+2) == .5 && points.isNotEmpty())
                    if (jet.straightUp) {
                        checkStrip(start,ParkworkFlow.point(jet,end*.5,face),4,.5,jet.width/16,true)
                    } else {
                        check(port.at(now+2,jet,end) < .5)
                    }
                    draw(now+30.5)
                    checkStrip(start,ParkworkFlow.point(jet,minOf(jet.end,end),face),4,.5,jet.width/16,jet.straightUp)
                    val full = points.map { it.p }
                    draw(now+30.5)
                    check(points.map { it.p } == full)
                    points.clear()
                    mesh.stream(jet,face,end,now+30.5,false,port)
                    checkStrip(start,ParkworkFlow.point(jet,minOf(jet.end,end),face),2,.5,jet.width/16,false)
                    checks++
                }
                motion.update(t+31,jets,dry)
                check(motion.displayEnds(now+31.5,dry).contentEquals(partial))
                check(motion.displayEnds(now+47,dry) === dry)
                for ((i,jet) in jets.withIndex()) {
                    val port = motion[i]
                    val end = minOf(jet.end,abs(partial[i])/ParkworkFlow.STEPS)
                    points.clear()
                    mesh.stream(jet,face,end,now+33,true,port)
                    check(port.pressure(now+33) == .5)
                    if (jet.straightUp) {
                        checkStrip(ParkworkFlow.point(jet,.0,face),ParkworkFlow.point(jet,end*.5,face),
                            4,.5,jet.width/16,true)
                    } else {
                        check(port.at(now+33,jet,end) > .5)
                    }
                    points.clear()
                    mesh.stream(jet,face,end,now+47,true,port)
                    check(points.isEmpty())
                }
            }
        }
        // A short supply can drop just the outer nozzles. Do not restart
        // the centre or erase the previous paid cutoff during the tail.
        val jets = WorkSpec.all.last { it.kind == WorkKind.FOUNTAIN_NOZZLE }.jets
        val initial = IntArray(jets.size) { -8192 }
        val centre = IntArray(jets.size).also { it[0] = -4096 }
        // An already late packet must still draw the lip, crest and tail
        // over consecutive local ticks. Extra shader passes consume no time.
        val delayed = NozzleMotion(jets.size, dry)
        val clock = NozzleMotion.renderTime()
        delayed.receive(jets, initial)
        check(delayed[0].pressure(clock) == 0.0)
        repeat(4) {
            val at = NozzleMotion.renderTime(.5f)
            val head = delayed[0].pressure(at)
            check(head > .0 && head < 1.0 && delayed[0].at(at, jets[0], jets[0].end) == .0)
            check(at == NozzleMotion.renderTime(.5f))
            NozzleMotion.stepClock()
        }
        check(NozzleMotion.renderTime() == clock + 4 && delayed[0].pressure(clock + 4) == 1.0)
        delayed.receive(jets, dry)
        repeat(6) { NozzleMotion.stepClock() }
        check(delayed[0].pressure(NozzleMotion.renderTime()) == .0)
        check(delayed.displayEnds(NozzleMotion.renderTime(), dry).isNotEmpty())
        repeat(12) { NozzleMotion.stepClock() }
        check(delayed.displayEnds(NozzleMotion.renderTime(), dry) === dry)

        val faded = NozzleMotion(jets.size,initial)
        faded.update(t,jets,centre)
        check(faded[0].pressure(now+2) == 1.0 && faded[1].pressure(now+2) == .5)
        check(faded.displayEnds(now+2,centre)[0] == -4096 && faded.displayEnds(now+2,centre)[1] == -8192)
        check(faded.displayEnds(now+10,centre) === centre)
        check(centre[1] == 0 && initial[0] == -8192)

        // Alternate the valve faster than the stroke: older packets still
        // determine the tail and pressure never jumps between render passes.
        val port = NozzleMotion.Port(true)
        for (i in 0..40) {
            val time = t+i
            val before = port.pressure(time.toDouble())
            val tail = port.pressure(time-9.625)
            port.update(time,i%2 != 0)
            check(port.pressure(time.toDouble()) == before && port.pressure(time-9.625) == tail)
            for (j in 1..8) check(port.pressure(time+j/8.0) in .25..1.0)
        }
        println("PASS: $checks nozzle outlets, delayed arcs, vertical crests, shutoff and rapid valve changes")
    }

    private fun foam() {
        val cache = FoamSources<Any>()
        val near = Any()
        val far = Any()
        var ticks = 0
        var lookups = 0
        // At 10 fps the first drawn frame can skip an entire simulation tick.
        // Repeated passes, camera changes and world swaps share no stale indices.
        for (t in listOf(12L,14L,17L,20L,5L)) repeat(4) {
            check(cache.index(t,near,{ ticks++ }) { lookups++; 2 } == 2)
            check(cache.index(t,far,{ ticks++ }) { lookups++; -1 } == -1)
        }
        check(ticks == 5 && lookups == 10)
        cache.clear()
        check(cache.index(5L,near,{ ticks++ }) { lookups++; 0 } == 0 && ticks == 6)
        check(JetFoam.matches(-60.11, -60.11, 3.0))
        check(JetFoam.matches(-60.046, -60.11, 10.0))
        check(!JetFoam.matches(-60.036, -60.11, 10.0))
        check(!JetFoam.matches(1.0, 1.2, 10.0))
        check(!JetFoam.matches(1.0, 1.0, -2.0))
        check(!JetFoam.matches(1.0, 1.0, .0))
        val path = "/assets/create_waterparked/textures/block/park_foam.png"
        val atlas = checkNotNull(javaClass.getResourceAsStream(path)).use { ImageIO.read(it) }
        check(atlas.width == 32 && atlas.height == 32)
        val tiles = mutableSetOf<List<Int>>()
        for (u in 0..16 step 16) for (v in 0..16 step 16) {
            val pixels = atlas.getRGB(u,v,16,16,null,0,16).toList()
            check(tiles.add(pixels))
            check(pixels.count { it ushr 24 > 0 } in 16..100)
            for (i in 0..15) for (j in listOf(0,15))
                check((pixels[i*16+j] or pixels[j*16+i]) ushr 24 == 0)
        }
    }

    private fun stillWater() {
        val visible = setOf(WorkKind.RETURN_DRAIN,WorkKind.FLUME,WorkKind.FLUME_SPILLWAY,WorkKind.TIPPING_BUCKET)
        val empty = intArrayOf()
        val last = intArrayOf(-1)
        var hidden = 0
        for (work in WorkSpec.all) {
            check(!work.hasWaterGeometry(0,empty))
            check(work.hasWaterGeometry(0,last))
            val exposed = work.kind in visible
            check(work.hasWaterGeometry(1,empty) == exposed)
            check(work.hasWaterGeometry(work.capacity,empty) == exposed)
            if (!exposed) hidden++
        }
        println("PASS: $hidden sealed water stores skip empty fluid draws, charged basins and final streams remain visible")
    }

    private fun bounds() {
        val origin = BlockPos(-78,-60,54)
        val base = Vec3.atLowerCornerOf(origin)
        var tiles = 0
        var formerlyClipped = 0
        for (spec in WorkSpec.all) {
            if (spec.expandable) continue
            val r = .5*spec.size.span
            val body = AABB(base.add(.5-r,.0,.5-r),base.add(.5+r,spec.height/16.0,.5+r))
            val outlets = if (spec.kind == WorkKind.SWEEPER_JET)
                List(SweeperJet.TURN) { SweeperJet.jets(spec.size.span,it) }
            else listOf(spec.jets,spec.verticalJets).distinct()
            for (face in Direction.Plane.HORIZONTAL) {
                val dry = spec.waterRenderBounds(origin,face,spec.jets,IntArray(0))
                check(dry == body.inflate(.35))
                for (jets in outlets) for (mode in 0..2) {
                    // Full flight, early obstacle, descending onto a source 1 block down.
                    val stops = IntArray(jets.size) {
                        val jet = jets[it]
                        val t = when (mode) {
                            0 -> jet.end
                            1 -> -jet.end*.12
                            else -> -if (jet.straightUp) jet.end else jet.fallingTime(-16.0/9)
                        }
                        (t*ParkworkFlow.STEPS).roundToInt()
                    }
                    val bounds = spec.waterRenderBounds(origin,face,jets,stops).inflate(1e-6)
                    for ((i,jet) in jets.withIndex()) {
                        val end = minOf(jet.end,abs(stops[i])/ParkworkFlow.STEPS)
                        val tip = base.add(ParkworkFlow.point(jet,end,face))
                        val foot = base.add(ParkworkFlow.point(jet,.0,face))
                        check(body.inflate(1e-6).contains(foot))
                        if (!jet.sheet) {
                            points.clear()
                            mesh.stream(jet,face,end,5.0,true)
                            check(points.all { bounds.contains(base.add(it.p)) }) { "${spec.id} $face $mode" }
                        } else {
                            val side = Vec3(-face.stepZ.toDouble(),.0,face.stepX.toDouble()).scale(jet.width/32)
                            for (p in listOf(foot,tip)) check(bounds.contains(p.add(side)) && bounds.contains(p.subtract(side)))
                        }
                        if (mode != 2 || jet.straightUp) continue
                        tiles++
                        val old = spec.waterRenderBounds(origin,face,jets,IntArray(stops.size) { -stops[it] }).inflate(1e-6)
                        val a = tip.add(-.5,.012,-.5)
                        val b = tip.add(.5,.012,.5)
                        check(bounds.contains(a) && bounds.contains(b))
                        if (!old.contains(a) || !old.contains(b)) formerlyClipped++
                    }
                }
            }
        }
        check(formerlyClipped > 0)
        println("PASS: $tiles foam tiles inside stream bounds, including $formerlyClipped beyond the dry margin")
    }

    private fun microPasses() {
        // An empty host or 27 cutout paths stay in the solid pass. One
        // translucent surface must still enqueue the entire mixed host once.
        val solid = MicroWaterPass(solid=true,translucent=false)
        val late = MicroWaterPass(solid=false,translucent=true)
        val direct = MicroWaterPass(solid=true,translucent=true)
        check(!solid.pending)
        repeat(27) {
            check(solid.draws(true) && !solid.pending)
            check(!late.draws(true) && late.draws(false) && !late.pending)
            check(direct.draws(true) && direct.draws(false) && !direct.pending)
        }
        check(!solid.draws(false) && solid.pending)
        check(solid.draws(true) && solid.pending)
    }

    // Measure all four outer edges of each stream, including extra vertices at UV wraps.
    private fun edgeError(a: List<Point>, b: List<Point>): Double {
        var worst = .0
        for (i in a.indices step 4) {
            val p = a[i].p
            var best = Double.POSITIVE_INFINITY
            for (j in i%16 until b.size step 16) {
                val q = b[j].p
                val e = b[j+3].p
                val dx = e.x-q.x; val dy = e.y-q.y; val dz = e.z-q.z
                val x = p.x-q.x; val y = p.y-q.y; val z = p.z-q.z
                val t = ((x*dx+y*dy+z*dz)/maxOf(dx*dx+dy*dy+dz*dz,1e-20)).coerceIn(.0,1.0)
                val rx = x-t*dx; val ry = y-t*dy; val rz = z-t*dz
                best = minOf(best,rx*rx+ry*ry+rz*rz)
            }
            worst = maxOf(worst,best)
        }
        return kotlin.math.sqrt(worst)/3 // 48 local units per block at 16 px/block
    }

    private fun pressureArcs(part: MicroPartDef, width: Double) {
        var old = 0
        var reduced = 0
        var worst = .0
        var samples = 0
        val fixture = checkNotNull(part.fixture)
        fun verify(raw: List<MicroPoint>, complete: Boolean) {
            val path = Visual.unpack(Visual(125,0,0,BucketPhase.DUMP,0,true,false,raw).packed()).path
            fun pos(p: MicroPoint) = Vec3(16*p.x,16*p.y,16*p.z)
            val start = pos(path.first())
            val end = pos(path.last())
            points.clear()
            mesh.micro(path,width,15.25,Vec3.ZERO,true,false)
            val full = points.toList()
            points.clear()
            mesh.micro(path,width,15.25,Vec3.ZERO,true,false,fixture)
            checkStrip(start,end,4,1.0/48,width,false)
            val near = points.toList()
            // Texture wrap cuts can slide within the last segment. Compare
            // the actual mouth and impact rings, then bound the whole outline.
            for (i in 0..15) if (i%4 < 2) {
                close(full[i].p,near[i].p)
                close(full[full.lastIndex-i].p,near[near.lastIndex-i].p)
            }
            if (path.size <= 8) check(near.map { it.p } == full.map { it.p })
            worst = maxOf(worst,edgeError(full,near),edgeError(near,full))
            samples++
            if (!complete) return
            old += full.size
            reduced += near.size
            // No geometry swap at the distance threshold. Translucent far
            // streams keep their existing crossed strips and the same stations.
            for (cutout in listOf(true,false)) {
                points.clear()
                mesh.micro(path,width,15.25,Vec3.ZERO,false,cutout,fixture)
                checkStrip(start,end,if (cutout) 4 else 2,1.0/48,width,false)
                if (cutout) check(near.map { it.p } == points.map { it.p })
                else check(points.size*2 == near.size)
            }
        }
        val powers = if (part == MicroPartDef.WHIRLPOOL_JET) listOf(0,15) else listOf(0)
        for (index in 0..26) for (face in MicroFace.entries.take(4)) for (power in powers) {
            val key = MicroCoord.at(0,0,0,index)
            val cell = MicroCell(part.word(face)).apply { this.power = power }
            val aim = MicroFace.entries[(face.ordinal+fixture.turn(power,0L)) and 3]
            val tracer = MicroFallTracer(mapOf(key to cell)) { _,b -> b }
            val path = checkNotNull(tracer.traceFall(key,cell,0)).path
            verify(path,true)
            // Source water in front, either at the deck or one block below.
            val floor = if (part == MicroPartDef.DIVING_PLATFORM) 0 else -1
            val level = (floor+(8f/9f).toDouble())*3
            val pool = MicroFallTracer(mapOf(key to cell)) { a,b ->
                val at = b.cell()
                if (at.bx*aim.dx+at.bz*aim.dz > 0 && at.by == floor && b.y <= level)
                    MicroFallTracer.stopAtWater(a,b,at,level) else b
            }
            val clipped = checkNotNull(pool.traceFall(key,cell,0)).path
            if (clipped.size >= 2) verify(clipped,false)
            // The polo whistle can fire only in the top row. A low fitting
            // would reach the surface under its own housing first.
            if (floor == -1 && (part != MicroPartDef.POLO_GOAL || index >= 18)) {
                val wire = Visual.unpack(Visual(125,0,0,BucketPhase.DUMP,0,true,false,clipped).packed())
                check(abs(wire.path.last().y-level)*16/3 < .007)
            }
            if (index%13 == 0) for (i in 1..path.lastIndex)
                verify(path.take(i)+path[i-1].lerp(path[i],.37),false)
        }
        println("PASS: $part $samples paths, $old to $reduced vertices, max edge error $worst px at 16px/block")
        check(worst < .25 && reduced*3 < old*2)
    }

    fun run() {
        stillWater()
        bounds()
        microPasses()
        pressureArcs(MicroPartDef.BALL_SPOUT,4.0)
        pressureArcs(MicroPartDef.POLO_GOAL,4.0)
        pressureArcs(MicroPartDef.DIVING_PLATFORM,2.5)
        pressureArcs(MicroPartDef.WHIRLPOOL_JET,2.0)
        foam()
        nozzles()
        val path = "/assets/create_waterparked/textures/block/park_jet.png"
        val image = checkNotNull(javaClass.getResourceAsStream(path)).use { ImageIO.read(it) }
        check(image.width == 32 && image.height == 32)
        val jets = WorkSpec.all.flatMap { it.jets + it.verticalJets }.distinct().filterNot { it.sheet }
        var shots = 0
        for (jet in jets) for (facing in Direction.Plane.HORIZONTAL) for (near in listOf(true,false)) {
            for (t in listOf(.0,38.25)) {
                val end = if (t == .0) jet.end else jet.end*.413
                points.clear()
                mesh.stream(jet,facing,end,t,near)
                val width = jet.width/16
                val sides = if (near && width >= 1.0/16) 4 else 2
                checkStrip(ParkworkFlow.point(jet,.0,facing),ParkworkFlow.point(jet,end,facing),
                    sides,.5,width,jet.straightUp && near)
                shots++
            }
        }
        val pathPoints = List(24) { val t = it/6.0; MicroPoint(t,.5+t*(2.5-t),.0) }
        val offset = Vec3(.2,1.0,.4)
        for (cutout in listOf(false,true)) for (near in listOf(true,false)) for (width in listOf(.72,2.0,4.0)) {
            points.clear()
            mesh.micro(pathPoints,width,49.625,offset,near,cutout)
            fun pos(p: MicroPoint) = offset.add(p.x*16,p.y*16,p.z*16)
            checkStrip(pos(pathPoints.first()),pos(pathPoints.last()),if (cutout || near && width >= 1.5) 4 else 2,
                1.0/48,width,false)
        }
        points.clear()
        mesh.stream(jets.first(),Direction.EAST,.0,5.0,true)
        mesh.micro(pathPoints.take(1),2.0,1.0,offset,true,false)
        check(points.isEmpty())
        println("PASS: $shots full-size jet traces plus 12 micro profiles with clipped endpoints, closed seams and scaled UVs")
    }
}
