package net.omori_sunny.create_waterparked.game.flow.solver

import com.simibubi.create.content.trains.track.BezierConnection
import io.netty.buffer.Unpooled
import net.createmod.catnip.data.Couple
import net.minecraft.core.BlockPos
import net.minecraft.core.RegistryAccess
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.nbt.CompoundTag
import kotlin.math.*
import net.omori_sunny.create_waterparked.game.flow.api.FluidCategory
import net.omori_sunny.create_waterparked.game.flow.api.SlideAnchorLiftContract as Lift
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.water.render.WetCoverage
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.game.flow.api.JetPoint
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideFluidSpec
import net.omori_sunny.create_waterparked.network.flow.FlowWire
import net.omori_sunny.create_waterparked.network.flow.ReplicatedEdge
import net.omori_sunny.create_waterparked.network.SlideEditStamp
import net.omori_sunny.create_waterparked.network.SectorEditAction
import net.omori_sunny.create_waterparked.network.WaterslideSectorEditPayload
import net.omori_sunny.create_waterparked.network.withSectors
import net.omori_sunny.create_waterparked.game.physics.*

/** Standalone JVM checks: no Minecraft bootstrap, network or world. */
object SlideFlowNumericsTest {
    private fun gravity() {
        val k = -ln(.99)/.03
        fun run(angle: Double, mu: Double, distance: Double, step: Double): Double {
            var v = 4.0
            for (cell in FlowMath.sweep(0.0,distance,step)) {
                val result = FlowMath.advanceCell(v,32*sin(Math.toRadians(angle)),k*sqrt(mu),cell.length,30.0)
                check(!result.stopped && result.dt.isFinite() && result.v1 >= v)
                v = result.v1
            }
            return v
        }
        for ((angle,mu,distance,target) in listOf(doubleArrayOf(10.0,16.0,4.0,4.107442),
            doubleArrayOf(10.0,16.0,8.0,4.135984),doubleArrayOf(10.0,16.0,16.0,4.145879),
            doubleArrayOf(10.0,1.0,16.0,10.387895),doubleArrayOf(25.0,1.0,16.0,17.670298),
            doubleArrayOf(45.0,1.0,16.0,23.690331),doubleArrayOf(90.0,1.0,16.0,28.732149))) {
            val ref = run(angle,mu,distance,.25)
            check(abs(ref-target)<2e-5) { "$angle/$mu/$distance: $ref != $target" }
            for (step in listOf(.125,.5,.317)) check(abs(run(angle,mu,distance,step)-ref)<1e-6)
        }
        val flat = FlowMath.advanceCell(4.0,0.0,k,16.0,30.0)
        check(flat.stopped && abs(flat.distance-11.93989950)<1e-6 && flat.dt.isFinite())
        check(FlowMath.advanceCell(0.0,-1.0,k,.5,30.0).stopped)
        check(FlowMath.advanceCell(0.0,32.0,0.0,12.25,30.0).v1 == 28.0)
        check(FlowMath.advanceCell(4.0,-32.0,0.0,1.0,30.0).distance == .25)
        check(FlowMath.advanceCell(4.0,-32.0,k,1.0,30.0).distance < .25)
        check(FlowMath.advanceCell(4.0,k*4, k,.25,30.0).dt == .0625)
        check(FlowMath.advanceCell(4.0,1.0,-ln(1e-6)/.03,.5,30.0).v1 > 0.0)
        val capped = FlowMath.advanceCell(29.9,32.0,k,.5,30.0)
        check(capped.v1==30.0 && capped.capDistance in 0.0..0.5 && capped.dt > .5/30)
        check(FlowMath.advanceCell(capped.v1,-32.0,k,.5,30.0).v1 < 30.0)
        fun area(v: Double,slope: Double) = FlowMath.film(1.0,v,.05,slope,1.0,PI).area
        check(abs(area(28.0,1.0)/area(4.0,0.0)-.485444)<1e-5)
        check(abs(FlowMath.advance(.0,4.0,4.0,.0,.05,40.0)-.72507699)<1e-7)
        check(FlowMath.advance(.0,28.0,4.0,.0,.05,40.0)==2.0)
        check(FlowMath.advance(.0,28.0,4.0,32.0,.05,40.0)==3.6)
    }

    /** Run from a bootstrapped fixture only: the standalone main must never initialize Fluids. */
    fun registered(access: net.minecraft.core.RegistryAccess, space: FlowSpaceKey.World, water: SlideFluidSpec) {
        val z = Vec3(0.0,.5,-sqrt(.75)); val x = Vec3(-1.0,0.0,0.0); val y = z.cross(x)
        fun edge(a: Long,b: Long,start: Double,end: Double) = FrozenEdge(SlideEdgeKey(space,b,a),
            listOf(Frame(0f,z.scale(-end),z,x,y,1f),Frame(1f,z.scale(-start),z,x,y,1f)),
            WaterslideSectorConfig.defaultConfig(),Vec3(0.0,-32.0,0.0),true,true)
        val parts = listOf(edge(1,2,.0,5.123),edge(2,3,5.123,16.0))
        fun solve(edges: List<FrozenEdge>) = SweptFlowSolver(edges,512.0,.01,.5,30.0).solve(
            listOf(FlowSource(1,water,.05,initialRadial=y.scale(-1.0).add(x.scale(.1)))),1,1,1)
        val split = solve(parts); val whole = solve(listOf(edge(1,3,.0,16.0)))
        val a = split.last().wetSpans.single().sections.first(); val b = whole.single().wetSpans.single().sections.first()
        check(abs(a.speed-b.speed)<1e-6 && abs(a.travelTime-b.travelTime)<1e-6)
        check(abs(split.first().wetSpans.single().sections.first().centerAngle-split.last().wetSpans.single().sections.last().centerAngle)<1e-7)
        val field = split.last(); val exit = field.exits.single()
        val flight = listOf(JetPoint(.0,.0,exit.origin,exit.velocity),JetPoint(.0123,.27,exit.origin.add(.0,-.27,.0),exit.velocity.add(.0,-.3936,.0)))
        val jet = net.omori_sunny.create_waterparked.game.flow.api.JetExitInfo(field.edge,exit.s,exit.origin,exit.velocity,exit.frame,
            water,exit.fluxQ,exit.runId,flight=flight)
        val data = ReplicatedEdge(net.omori_sunny.create_waterparked.game.flow.api.SlideSurfaceField(field.edge,field.length,1,
            field.wetSpans,1,1,field.junctions,listOf(jet)),parts.last().frames,parts.last().sectors)
        val copy = FlowWire.decode(access,space,FlowWire.encode(access,listOf(data))).single().field
        for ((p,q) in copy.wetSpans.single().sections.zip(field.wetSpans.single().sections))
            check(p.speed.toBits()==q.speed.toBits() && p.travelTime.toBits()==q.travelTime.toBits())
        for ((p,q) in copy.exits.single().flight.zip(flight)) check(p==q && p.time.toBits()==q.time.toBits() && p.distance.toBits()==q.distance.toBits())
    }

    private fun anchorEdits() {
        // v1 clamped all sub-default raw values to the same actual height. Do not move them on load.
        fun saved(version: Int) = CompoundTag().apply {
            putInt("SlideGeometryVersion", version)
            putFloat("Lift", .25f)
        }
        val v1 = saved(1)
        check(Lift.tagForRead(v1).getFloat("Lift") == .5f && v1.getFloat("Lift") == .25f)
        check(Lift.tagForRead(saved(0)).getFloat("Lift") == .25f)
        check(Lift.tagForRead(saved(2)).getFloat("Lift") == .25f)
        check(!Lift.tagForRead(CompoundTag()).contains("Lift"))

        val base = Vec3(3.0, 5.0, 9.0)
        val x = Vec3(1.0, .0, .0)
        val y = Vec3(.0, 1.0, .0)
        for (normal in listOf(y, x, Vec3(.0, .6, .8))) {
            val center = base.add(normal.scale(1.5))
            val target = Lift.handleTarget(center, normal, base, .5f, .25f)!!
            check(abs(target.subtract(center).dot(normal) - (Lift.HANDLE_OFFSET - .25)) < 1e-7)
            check(Lift.dragLift(center, normal, target, .5f, 16f) == .25f)
            check(Lift.dragLift(center, normal, center.add(normal.scale(50.0)), .5f, 16f) == 16f)
            check(Lift.dragLift(center, normal, Vec3(Double.NaN, .0, .0), .5f, 16f) == null)
            check(Lift.handleTarget(center, normal, base, .5f, Float.POSITIVE_INFINITY) == null)
        }

        val a = BlockPos.ZERO
        val b = a.east(6)
        fun curve(start: Vec3, axis: Vec3 = x) = BezierConnection(Couple.create(a,b),
            Couple.create(start, base.add(6.0, .0, .0)), Couple.create(axis, x.scale(-1.0)),
            Couple.create(y, y), true, false, null)
        val original = curve(base)
        check(SlideAnchorClearance.reciprocal(a,b,original,original.secondary()))
        check(!SlideAnchorClearance.reciprocal(a,b,original,curve(base.add(y)).secondary()))
        check(!SlideAnchorClearance.reciprocal(a,b,original,original))
        check(!SlideAnchorClearance.reciprocal(a,b,original,null))
        check(SlideAnchorClearance.validControls(original))
        check(!SlideAnchorClearance.validControls(curve(base, Vec3.ZERO)))
        check(!SlideAnchorClearance.validControls(curve(Vec3(Double.NaN, .0, .0))))
        check(!SlideAnchorClearance.validControls(curve(base.add(6.0, .0, .0))))
        // Moving a two-leg hub must update the unselected leg too. A tangent edit may also
        // repin a neighbor's other leg, but not a disconnected edge or a duplicate.
        val c = a.west(6)
        val far = b.east(6)
        fun link(from: BlockPos, to: BlockPos) = BezierConnection(Couple.create(from, to),
            Couple.create(Vec3.atCenterOf(from), Vec3.atCenterOf(to)), original.axes, original.normals, true, false, null)
        val left = link(c, a)
        val hub = mapOf(b to original, c to left.secondary())
        fun batch(repin: Boolean, vararg curves: BezierConnection) =
            SlideAnchorClearance.batchProblem(a, hub, curves.toList(), repin)
        check(batch(false, original, left) == null)
        check(batch(false, original) == net.omori_sunny.create_waterparked.game.SlideEditFailure.MISSING)
        check(batch(false, original, original) != null)
        check(batch(false, original, link(a,c)) != null)
        check(batch(false, original, left, link(b, far)) != null)
        check(batch(true, original, left, link(b, far)) == null)
        check(batch(true, original, left, link(far, far.east(2))) != null)
        // A wall crossing the seat is valid; malformed frames still fail.
        val seat = Frame(0f, Vec3.ZERO, x, y, x.cross(y), 1f)
        check(SlideAnchorClearance.validFrame(seat))
        check(!SlideAnchorClearance.validFrame(seat.copy(radius = Float.NaN)))
        check(!SlideAnchorClearance.validFrame(seat.copy(profile = floatArrayOf(Float.POSITIVE_INFINITY))))

        val sent = SlideEditStamp("main", 1L)
        check(SlideEditStamp.matches(sent, sent.copy()))
        check(!SlideEditStamp.matches(sent, sent.copy(revision = 2L)))
        check(!SlideEditStamp.matches(sent, sent.copy(space = "sub")))
        check(!SlideEditStamp.matches(null, null))
    }

    private fun sectorEdits() {
        val geometry = SlideEditStamp("main", 37)
        val original = WaterslideSectorConfig.defaultConfig().apply {
            sectors += WaterslideSector(newId(), SectorMaterial.OPEN)
        }
        fun reload(config: WaterslideSectorConfig) = WaterslideSectorConfig.read(CompoundTag().also(config::write))
        val pressed = geometry.withSectors(original)
        check(SlideEditStamp.matches(pressed, geometry.withSectors(reload(original))))
        val resized = original.copyOf()
        WaterslideSectorLayout.applyBoundaryResize(resized, 0, 120f)
        check(resized.sectors.first().widthDegrees == 120f && original.sectors.first().type == SectorType.AUTO)
        check(!SlideEditStamp.matches(pressed, geometry.withSectors(resized))) { "concurrent boundary edit accepted" }
        check(geometry.withSectors(resized) == geometry.withSectors(reload(resized)))
        fun changed(edit: WaterslideSectorConfig.() -> Unit) {
            check(pressed != geometry.withSectors(original.copyOf().apply(edit)))
        }
        changed { startAngle = 20f }
        changed { nextId++ }
        changed { sectors.reverse() }
        changed { sectors[1] = sectors[1].copy(id = 42) }
        changed { sectors[0] = sectors[0].copy(blockId = null) }
        changed { sectors[1] = sectors[1].copy(material = SectorMaterial.BLOCK) }
        check(pressed.withSectors(original) != pressed.withSectors(resized))
        val a = BlockPos(-3, 8, 7)
        val b = BlockPos(2, 7, -16)
        fun request(id: Int) = WaterslideSectorEditPayload(a, b, SectorEditAction.RESIZE, 180f, null, id, pressed)
        check(request(99).edited(original) == null && request(0).withAngle(Float.NaN).edited(original) == null)
        val buf = RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY)
        try {
            val codec = WaterslideSectorEditPayload.STREAM_CODEC
            val preview = request(0).withAngle(120f)
            codec.encode(buf, preview)
            val released = codec.decode(buf)
            check(!buf.isReadable && released.curveA == a && released.curveB == b && released.expected == pressed)
            check(released.action == SectorEditAction.RESIZE && released.angleDegrees == 120f && released.sectorId == 0)
            check(released.edited(original)!!.sectors == resized.sectors)
            check(preview.edited(original)!!.sectors == resized.sectors)
            val block = original.sectors.first().blockId!!
            codec.encode(buf, WaterslideSectorEditPayload(a, b, SectorEditAction.ADD_BLOCK, 90f, block, -1, pressed))
            val add = codec.decode(buf)
            check(!buf.isReadable && add.blockId == block && add.expected == pressed)
        } finally {
            buf.release()
        }
        check(pressed == geometry.withSectors(original))
    }

    @JvmStatic fun main(args: Array<String>) {
        gravity()
        anchorEdits()
        sectorEdits()
        SupportGeometryTest.run()
        fun near(a: Double, b: Double, tolerance: Double = 1e-7) = check(abs(a - b) <= tolerance) { "$a != $b" }
        // An unchanged snapshot must not suppress recreation of lost liquid instances.
        val shape = Any()
        check(!WetCoverage.canReuse(shape,shape,wet=true,instanced=false))
        check(WetCoverage.canReuse(shape,shape,wet=true,instanced=true))
        check(!WetCoverage.canReuse(shape,Any(),wet=true,instanced=true))
        check(!WetCoverage.canReuse(null,null,wet=false,instanced=true))
        check(WetCoverage.canReuse(null,null,wet=false,instanced=false))
        val wet = FlowMath.sweep(0.25, 2.65, 0.5)
        check(wet.size == 6 && wet.zipWithNext().all { (a, b) -> a.s1 == b.s0 })
        near(wet.sumOf { it.length }, 2.4)
        check(FlowMath.sweep(2.65, .25, .5) == wet)
        check(wet.none { it.contains(2.66) })
        near(FlowMath.bank(8.0, .125, 9.81), -atan2(8.0, 9.81))
        near(FlowMath.bank(-8.0, .125, 9.81), FlowMath.bank(8.0, .125, 9.81))
        check(FlowMath.bank(8.0, -.125, 9.81) > 0)
        near(Lift.safeLift(Lift.outerRadius(1.0, .5)), 2.405)
        for (multiplier in listOf(1.0, 2.5)) {
            val reference = Lift.safeLift(Lift.outerRadius(1.0, .5, multiplier))
            near(Lift.effectiveLift(1.0, .5, reference), reference)
            near(Lift.effectiveLift(1.0, .25, reference), reference - .25)
            near(Lift.effectiveLift(1.0, 1.5, reference), reference + 1.0)
        }
        for (bad in listOf(Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY)) {
            check(runCatching { Lift.effectiveLift(1.0, bad, 2.405) }.isFailure)
            check(runCatching { Lift.effectiveLift(bad, .5, 2.405) }.isFailure)
            check(runCatching { Lift.effectiveLift(1.0, .5, bad) }.isFailure)
        }
        for (r in listOf(.35, .5, 1.0, 20.0)) {
            val bottom = FlowMath.bottom(Lift.innerRadius(r))
            check(bottom > 0 && bottom < r - .1)
            for (v in listOf(.0, .05, 1.0, 50.0)) {
                val film = FlowMath.film(bottom, v, .05, .3, 1.0, PI)
                check(film.depth in 0.0..bottom && film.half > 0.0)
                near((2 * bottom - film.depth) * film.depth * film.half + film.excess, film.area)
            }
        }
        for (step in listOf(.01, .025, .05)) {
            var v = 0.0
            repeat((.05 / step).roundToInt()) { v = FlowMath.advance(v, 10.0, 4.0, 0.0, step, 40.0) }
            near(v, 1.81269247)
        }
        near(FlowMath.advance(10.0, -10.0, 4.0, 0.0, .25, 40.0), 0.0)
        near(FlowMath.advance(10.0, 0.0, 4.0, 0.0, .05, 40.0), 8.18730753)
        near(FlowMath.advance(10.0, 0.0, 0.0, 0.0, .05, 40.0), 10.0)
        near(FlowMath.advance(12.0, 10.0, 4.0, 8.0, .05, 40.0), 12.0)
        val h = 1e-6
        fun join(t: Double) = if (t <= 0) FlowMath.hermite(1.0, 2.0, .2, .8, 1+t, 1.0)
            else FlowMath.hermite(2.0, 3.0, .8, .1, t/2, 2.0)
        near(join(0.0), 2.0)
        near((join(0.0)-join(-h))/h, (join(h)-join(0.0))/h, 1e-5)
        for (kind in FluidCategory.entries) check(FlowMath.classify { it == kind } == kind)
        check(FlowMath.classify { false } == FluidCategory.GENERIC)
        val x = Vec3(1.0,.0,.0); val y = Vec3(.0,1.0,.0); val z = Vec3(.0,.0,1.0)
        val sample = SlideSample(.0,Vec3.ZERO,Vec3.ZERO,z,y,1f,10.0,watered=true)
        val traj = SlideTrajectory(listOf(sample,sample.copy(time=1.0,tangent=z.scale(-1.0),watered=false)),SlideEndReason.STOPPED,false)
        near(traj.sampleAt(.5).sample.speed,.0)
        check(traj.sampleAt(.75).sample.watered && !traj.sampleAt(1.0).sample.watered)
        val front = SupportFace(WaterslideSupportPart.BEAM,Vec3.ZERO,x,x.add(y),y)
        val back = SupportFace(WaterslideSupportPart.BRACKET,z,z.add(x),z.add(x).add(y),z.add(y))
        val p = Vec3(.25,.5,-1.0); val q = Vec3(.25,.5,2.0)
        check(SupportGeometry.pick(listOf(back,front),p,q)?.face === front)
        check(SupportGeometry.pick(listOf(front,back),q,p)?.face === back)
        check(front.hit(p.add(x),q.add(x)) == null && front.hit(p,p.add(x)) == null)
        val key = SlideEdgeKey(FlowSpaceKey.Ponder.fresh(),1L,2L)
        val config = WaterslideSectorConfig().apply {
            startAngle = 180f
            sectors.add(WaterslideSector(1,SectorMaterial.BLOCK))
            sectors.add(WaterslideSector(2,SectorMaterial.OPEN))
        }
        val path = listOf(Frame(0f,z.scale(-1.0),z,x,y,1f),Frame(0f,Vec3.ZERO,z,x,y,1f),
            Frame(1f,z,z,x,y,1f),Frame(1f,z.scale(2.0),z,x,y,1f))
        val edge = FrozenEdge(key,path,config,y.scale(-32.0),true,true)
        near(edge.arcAt(0f)!!,1.0); near(edge.arcAt(.5f)!!,1.5); near(edge.arcAt(1f)!!,2.0)
        check(edge.interval(PI/2) == null && edge.interval(-PI/2) != null)
        val section = SurfaceProfileBuilder.section(edge,1.5,8.0,1,.05,1.0,0.0,null)!!
        near(section.centerAngle,-PI/2)
        val f = edge.frame(section.s)
        // A narrow lava film: the player's centre misses the arc, but the sphere touches its edge.
        run {
            val narrow = section.copy(halfAngle=.06)
            val rim = SurfaceProfileBuilder.vertex(f,narrow,1.0)
            fun contact(offset: Double, distance: Double): Double? {
                val radial = f.radial(narrow.centerAngle+offset).scale(distance)
                val fraction = FilmGeometry.fraction(edge,f,narrow,radial,.3) ?: return null
                val v = SurfaceProfileBuilder.vertex(f,narrow,fraction)
                return FilmGeometry.depth(f.center.add(radial),.3,v.surface,v.bottom,v.normal)
            }
            check(contact(.30,.80) != null && contact(-.30,.80) != null)
            check(contact(.43,.63) == null) // within angular margin but too far from the actual corner
            check(contact(.0,.905) == null && contact(.0,1.02) == null) // solid wall, even inside the margin
            check(contact(.0,.89) != null)
            check(FilmGeometry.depth(rim.bottom,.3,rim.surface,rim.bottom,rim.normal) != null)
        }
        // Transport both skins through a 90-degree fall. Reverse the columns, not the UVs, for a -s launch.
        for (forward in listOf(true,false)) {
            val tangent = z.scale(if (forward) 1.0 else -1.0)
            val frame = JetTransport(tangent.scale(8.0))
            val lip = Array(25) { SurfaceProfileBuilder.vertex(f,section,it/24.0) }
            val launch = WetCoverage.launchRow(lip,forward) { it }!!
            val origin = lip[12].surface
            for (j in 0..24) {
                val v = launch[j]
                check(v === lip[if (forward) j else 24-j])
                if (j < 24) {
                    val w = launch[j+1]
                    check(tangent.cross(w.surface.subtract(v.surface)).dot(v.normal) > 0.0)
                }
            }
            // Both rims of a wide waterfall hit, including on a rotated, translated carrier.
            for (rotated in listOf(false,true)) {
                fun vector(p: Vec3) = if (rotated) Vec3(p.z,p.y,-p.x) else p
                fun world(p: Vec3) = vector(p).add(10.0,2.0,-5.0)
                val velocity = tangent.scale(8.0)
                val flight = listOf(JetPoint(.0,.0,world(origin),vector(velocity)),
                    JetPoint(.125,1.0,world(origin.add(tangent)),vector(velocity)))
                val ribbon = JetRibbon(f,section,origin,velocity,flight,::vector)
                fun hit(point: Vec3) = ribbon.touches(1,.5,world(point.add(tangent.scale(.5))),.08)
                check(hit(lip.first().surface) && hit(lip.last().bottom))
                check(!hit(f.center) && !hit(lip.last().bottom.add(x.scale(.4))))
            }
            frame.advance(tangent.scale(8.0).subtract(y.scale(8.0)))
            frame.advance(y.scale(-32.0))
            val center = origin.add(tangent).subtract(y)
            for (v in lip) {
                val a = frame.point(v.surface,origin,center); val b = frame.point(v.bottom,origin,center)
                near(a.distanceTo(b),v.surface.distanceTo(v.bottom)*.5)
                near(a.subtract(b).dot(y),0.0)
            }
            frame.advance(y.scale(-128.0))
            near(frame.scale,.45)
        }
        var area = .0
        repeat(256) { i ->
            val v = SurfaceProfileBuilder.vertex(f,section,(i+.5)/256.0)
            val inner = v.surface.distanceTo(f.center); val outer = v.bottom.distanceTo(f.center)
            check(inner in .0..<outer && outer < .9)
            area += (outer*outer-inner*inner)*section.halfAngle/256
        }
        val expectedArea = FlowMath.film(FlowMath.bottom(0.9), 8.0, .05, 0.0, 1.0, PI / 2).area
        near(area, expectedArea, expectedArea * 0.005)
        val missing = FrozenEdge(key,path,config,y.scale(32.0),true,true)
        check(SurfaceProfileBuilder.section(missing,1.5,8.0,-1,.05,1.0,0.0,null) == null)
        // Two opposing curves meeting at a C1 anchor must carry inertial bank smoothly across the junction (no pinch/kink).
        run {
            val space = FlowSpaceKey.Ponder.fresh()
            fun arcFrames(signCurv: Double, startPos: Vec3, r: Double): List<Frame> = (0..16).map { i ->
                val theta = signCurv * (i / 16.0) * (PI / 3)
                val c = if (signCurv > 0) Vec3(startPos.x + r * sin(theta), startPos.y, startPos.z + r * (1 - cos(theta)))
                        else Vec3(startPos.x - r * sin(theta), startPos.y, startPos.z + r * (1 - cos(theta)))
                val t = Vec3(cos(theta), 0.0, signCurv * sin(theta)).normalize()
                val lat = Vec3(0.0, 1.0, 0.0).cross(t).normalize()
                val up = t.cross(lat).normalize()
                Frame(i / 16f, c, t, lat, up, 1.45f)
            }
            val f1 = arcFrames(1.0, Vec3.ZERO, 8.0)
            val end1 = f1.last()
            // Continue from end1 with exact C1 tangent, curving opposite direction.
            val t0 = end1.tangent
            val left0 = Vec3(0.0, 1.0, 0.0).cross(t0).normalize()
            val f2 = (0..16).map { i ->
                val theta = (i / 16.0) * (PI / 3)
                val pos = end1.center.add(t0.scale(8.0 * sin(theta))).add(left0.scale(8.0 * (1 - cos(theta))))
                val tan = t0.scale(cos(theta)).add(left0.scale(sin(theta))).normalize()
                val lat = Vec3(0.0, 1.0, 0.0).cross(tan).normalize()
                val up = tan.cross(lat).normalize()
                Frame(i / 16f, pos, tan, lat, up, 1.45f)
            }
            val e1 = FrozenEdge(SlideEdgeKey(space, 10L, 20L), f1, config, y.scale(-32.0), true, false)
            val e2 = FrozenEdge(SlideEdgeKey(space, 20L, 30L), f2, config, y.scale(-32.0), false, true)
            var prev1: net.omori_sunny.create_waterparked.game.flow.api.SurfaceCrossSection? = null
            for (k in 0..16) {
                val s = e1.length * k / 16.0
                prev1 = SurfaceProfileBuilder.section(e1, s, 10.0, 1, 0.05, 1.0, s / 10.0, prev1)!!
            }
            val s1 = prev1!!
            check(abs(s1.centerAngle + PI / 2) > 0.15) { "Expected centrifugal bank on curve 1: ${s1.centerAngle}" }
            val exitRadial = e1.frame(s1.s).radial(s1.centerAngle)
            val s2 = SurfaceProfileBuilder.section(e2, 0.0, 10.0, 1, 0.05, 1.0, s1.travelTime, null, exitRadial)!!
            val stepAfter = SurfaceProfileBuilder.section(e2, 0.5, 10.0, 1, 0.05, 1.0, s1.travelTime + 0.05, s2)!!
            near(s1.centerAngle, s2.centerAngle, 1e-4)
            near(s1.halfAngle, s2.halfAngle, 1e-4)
            near(s1.bankIntensity, s2.bankIntensity, 1e-4)
            check(abs(stepAfter.centerAngle - s2.centerAngle) < 0.25) {
                "Sudden junction bank kink: ${s2.centerAngle} -> ${stepAfter.centerAngle}"
            }
        }
        println("SlideFlowNumericsTest OK")
    }
}
