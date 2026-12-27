package net.omori_sunny.create_waterparked.client.water.render

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import dev.engine_room.flywheel.api.instance.InstancerProvider
import dev.engine_room.flywheel.api.model.Model
import dev.engine_room.flywheel.lib.memory.MemoryBlock
import dev.engine_room.flywheel.lib.model.QuadMesh
import dev.engine_room.flywheel.lib.model.SimpleQuadMesh
import dev.engine_room.flywheel.lib.model.SingleMeshModel
import dev.engine_room.flywheel.lib.vertex.FullVertexView
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.LevelRenderer
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.Level
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.compat.IrisColorwheelCompat
import net.omori_sunny.create_waterparked.client.fluids.ClientFluidVisualResolver
import net.omori_sunny.create_waterparked.client.flywheel.*
import net.omori_sunny.create_waterparked.client.water.WaterFlowSimulation as Store
import net.omori_sunny.create_waterparked.config.ModClientConfig
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.flow.solver.JetTransport
import net.omori_sunny.create_waterparked.game.flow.solver.SurfaceProfileBuilder as Profiles
import net.omori_sunny.create_waterparked.client.water.render.LiquidFlowCoordinates as Flow
import net.omori_sunny.create_waterparked.client.water.render.LiquidAdvection as Adv
import org.joml.Matrix4f
import org.joml.Vector3f
import java.util.WeakHashMap
import kotlin.math.*

/** Marker is carried by the actual mesh, never inferred from UVs or the atlas ID. */
class SlideWaterMesh(mesh: QuadMesh) : QuadMesh by mesh

/** One immutable edge bake per resource generation. Mesh positions are relative to the first ring, not world floats. */
object LiquidMesh {
    fun renderSeconds(level: Level): Float {
        val mc = Minecraft.getInstance()
        val ticks = if (level === mc.level) Math.floorMod(mc.levelRenderer.ticks,1600) + mc.timer.getGameTimeDeltaPartialTick(false)
            else net.createmod.catnip.animation.AnimationTickHolder.getRenderTime(level).mod(1600f)
        return ticks*.05f
    }
    @Volatile var generation = 0
        private set
    private val cache = WeakHashMap<Any,Array<Batch>>()
    // A flight can change without changing the tube bake. Neither array retains the curve key.
    private class Streams(val tick: Long, val draws: Array<Batch>, val sheets: Array<JetSheet?>)
    private val jets = WeakHashMap<Store.CurveWater,Streams>()
    @Synchronized fun invalidate() { cache.clear(); jets.clear(); generation++ }
    fun options() = (((((ModClientConfig.polygonScale().toBits() * 31 + ModClientConfig.dynamicWaterLayer().hashCode()) * 31 +
        ModClientConfig.gpuWaterWaves().hashCode()) * 31 + ModClientConfig.fusionConnectedTextures().hashCode()) * 31 +
        ModClientConfig.shaderWaterCompat().hashCode()) * 31 + IrisColorwheelCompat.shadersInUse().hashCode())

    private const val TOP = 0
    private const val SIDE = 1
    private const val BOTTOM = 2
    private const val CAP = 3
    private data class Point(override val p: Vec3,override val n: Vec3,val u: Double,val restV: Double,val transportT: Double,val amp: Float,
                             val speed: Double,val xi: Double,val bank: Double,override val bottom: Vec3,val depth01: Double,
                             val slope: Double,val lipWeight: Double,val jetAir: Double=.0,val face: Int=TOP,val capOffset: Double=.0) : JetVertex
    // Quad order is independent of downstream direction. Caps live after the swept faces.
    private class Strip(val first: Int,val caps: Int,val end: Int,val a: Point,val b: Point,val h: Double) {
        val dt=abs(b.transportT-a.transportT)
        val bias=80*round((a.transportT+b.transportT)/160)
    }
    private class Batch(val origin: Vec3, val run: WetSpan,val columns: Int,val jet: Boolean=false) {
        val visual = ClientFluidVisualResolver.resolve(run.fluid)
        val style = Flow.Style.of(run.fluid.category)
        val points = ArrayList<Point>()
        val strips = ArrayList<Strip>()
        var probe = origin
        var startLip: Array<Point>? = null
        var endLip: Array<Point>? = null
        val sprite = Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS).let { atlas ->
            // Prefer crisp 16x16 still tiles over stretched 16x32 flowing strips; slide_liquid scrolls two smooth layers in-shader.
            fun lookup(key: ResourceLocation) = atlas.apply(key).takeUnless { it.contents().name() == MissingTextureAtlasSprite.getLocation() }
            lookup(visual.stillTexture) ?: lookup(visual.flowingTexture) ?: atlas.apply(ResourceLocation.withDefaultNamespace("block/white_concrete"))
        }
        val water = run.fluid.category == FluidCategory.WATER && run.fluid.stack.fluid == Fluids.WATER && run.fluid.stack.componentsPatch.isEmpty
        val atlas = IrisColorwheelCompat.shadersInUse()
        val adapter = water && IrisColorwheelCompat.waterShadingActive()
        val tint = if (water && visual.tintArgb == -1) 0xcc44c8f6.toInt() else visual.tintArgb
        val edgeTint = if (style==Flow.Style.LAVA) 0xff471309.toInt() else visual.foamArgb
        val light = if (visual.lightLevel == 15) LightTexture.FULL_BRIGHT else LightTexture.pack(visual.lightLevel,0)
        var model: Model? = null
        private val pu = min(.49f,.5f/sprite.contents().width())
        private val pv = min(.49f,.5f/sprite.contents().height())
        fun atlasU(x: Float) = sprite.u0 + (pu+(1-2*pu)*x)*(sprite.u1-sprite.u0)
        fun atlasV(y: Float) = sprite.v0 + (pv+(1-2*pv)*y)*(sprite.v1-sprite.v0)

        // Static atlas cuts are made before tessellation so every new row gets its own field sample.
        @Synchronized fun bake(): Model {
            model?.let { return it }
            val count = points.size
            val block = MemoryBlock.mallocTracked(36L*count)
            val view = FullVertexView()
            view.ptr(block.ptr()); view.vertexCount(count); view.nativeMemoryOwner(block)
            for (strip in strips) for (i in strip.first until strip.end) {
                val v = points[i]
                view.x(i,v.p.x.toFloat()); view.y(i,v.p.y.toFloat()); view.z(i,v.p.z.toFloat())
                view.normalX(i,v.n.x.toFloat()); view.normalY(i,v.n.y.toFloat()); view.normalZ(i,v.n.z.toFloat())
                val code=style.ordinal+8*v.face
                view.g(i,Adv.channel((255*v.amp).toInt().coerceIn(0,255)))
                view.a(i,Adv.channel(Adv.byte(v.xi)))
                if (atlas) {
                    view.r(i,Adv.channel(Adv.speedCode(v.speed,255))); view.b(i,Adv.channel(Adv.byte(v.depth01)))
                    view.overlay(i,Adv.atlasOverlay(code,water,v.transportT)); view.light(i,light)
                    view.u(i,atlasU(Adv.mirror(v.u).toFloat()))
                    view.v(i,atlasV((Adv.mirror(v.restV)+v.capOffset).coerceIn(.0,1.0).toFloat()))
                } else {
                    val other=if (v.transportT==strip.a.transportT) strip.b else strip.a
                    val end=if (v.face==CAP) (if (v.capOffset>.0) 1 else 0) else if (v.transportT>other.transportT) 1 else 0
                    val dt=if (v.face==CAP) .0 else strip.dt
                    view.r(i,Adv.channel(Adv.byte(v.depth01))); view.b(i,Adv.channel(Adv.slopeMu(v.slope,run.fluid.relativeViscosity)))
                    view.overlay(i,Adv.speedCode(v.speed) or (Adv.surface(code,water,v.bank,v.lipWeight,end) shl 16))
                    view.light(i,Adv.speedCode(if (dt==.0) v.speed else other.speed) or (Adv.dtCode(dt) shl 16))
                    view.u(i,v.u.toFloat()); view.v(i,(if (run.flowSign==0) v.restV else v.transportT-strip.bias).toFloat())
                }
            }
            val mesh = SimpleQuadMesh(view,"waterslide_liquid")
            return SingleMeshModel(if (adapter) SlideWaterMesh(mesh) else mesh,
                WaterslideTubeMesh.WATER_TRANSLUCENT_MATERIAL).also { model = it }
        }
    }
    @Synchronized private fun batches(c: Store.CurveWater): Array<Batch> {
        cache[c.shape]?.let { return it }
        val g = c.geometry ?: return emptyArray()
        val result = LinkedHashMap<WetSpan,Batch>()
        val farEnds = LinkedHashMap<WetSpan,Batch>()
        val sides = WaterslideTubeMesh.crossSections().coerceAtLeast(3)
        val origin = g.frames.first().center
        val dynamic = ModClientConfig.dynamicWaterLayer() && ModClientConfig.gpuWaterWaves()
        val runs = c.field.wetSpans
        WetCoverage.clip(g.arc,runs.indices.toList(),{runs[it].s0},{runs[it].s1}) { _,index,lo,hi ->
            val track = c.coordinates.getOrNull(index) ?: return@clip
            val run = runs[index]
            val columns = track.basis.columns.takeIf { it>0 } ?: (sides/2).coerceIn(8,48)
            fun probe(joint: Flow.Joint) = joint.walls.firstOrNull()?.frame?.center ?: g.frame(joint.section.s).center
            val low=track.basis.low; val high=track.basis.high
            val batch = result.getOrPut(run) { Batch(origin,run,columns).also { b ->
                b.probe=(low ?: high)?.let { probe(it) } ?: origin
            } }
            // One light per instance. A through-edge with two different shared probes needs two instances.
            val splitLight=if (low!=null && high!=null) .5*(run.s0+run.s1) else Double.POSITIVE_INFINITY
            val width = track.repeats(columns)
            fun capAt(s: Double) = track.joint(s)==null && track.lip(s)<1
            fun row(s: Double): Array<Point>? {
                val local = Profiles.interpolate(run,s) ?: return null
                val join = track.joint(s)
                val shared = join?.takeUnless { it.ring }?.section
                val section = shared ?: local
                val f = g.frame(section.s)
                val interval = g.interval(section.centerAngle) ?: return null
                val wall = Flow.Wall(f,interval)
                val fade = track.fade(s)
                val speed = track.speed(s); val slope=track.slope(local); val bank = track.bank(local)
                val rush = (.42*Adv.smooth(4.0,12.0,speed)+.58*Adv.smooth(12.0,30.0,speed))*(.65+.35*max(.0,slope))
                val time = track.time(local); val v = track.v(s)
                val loAngle = max(interval.start,section.centerAngle-section.halfAngle)
                val hiAngle = min(interval.endInclusive,section.centerAngle+section.halfAngle)
                return Array(columns+1) { i ->
                    val fraction = i.toDouble()/columns
                    val angle = loAngle + fraction*(hiAngle-loAngle)
                    val x = (.5+.5*(angle-section.centerAngle)/section.halfAngle.coerceAtLeast(1e-8)).coerceIn(0.0,1.0)
                    // Shared rings already have the conservative inset of BOTH walls. A same-edge
                    // join uses one canonical section, including its bottom and clearance.
                    val ring = join?.vertex(i,sides)
                    val sample = ring ?: if (shared!=null) Profiles.vertex(f,shared,x) else {
                        val p = Profiles.surface(g,c.field,s,x,run) ?: return null
                        RingVertex(p.surface,p.bottom,p.normal,f.tangent,f.tangent)
                    }
                    val r = sample.bottom.distanceTo(f.center)
                    val limit = if (ring!=null) r else wall.limit(angle,r,sides)
                    val inset = sample.normal.scale(max(0.0,r-limit))
                    val xi = track.xi(i,columns); val side = 2*xi-1; val outer = max(0.0,side*bank)
                    val depth = sample.bottom.distanceTo(sample.surface)
                    val amplitude = if (!dynamic || run.flowSign==0 || i==0 || i==columns) 0.0 else
                        minOf(.04,depth*.2,limit*.08,(join?.section ?: section).wallClearance*.45,
                            batch.visual.rippleStrength*(.002+.01*min(1.0,speed/15)+.012*rush+.018*outer))*fade*min(1.0,(1-abs(side))*5)
                    Point(sample.surface.add(inset).subtract(origin),sample.normal,xi*width,v,time,(amplitude/.04).toFloat(),
                        speed,xi,bank,sample.bottom.add(inset).subtract(origin),-expm1(-depth/.18),slope,track.lip(s))
                }
            }
            var start = lo
            var previous = row(lo)
            fun append(end: Double) {
                if (start<splitLight && end>splitLight) append(splitLight)
                val speed0=max(.1,track.speed(start)); val speed1=max(.1,track.speed(end))
                val mid=(start+end)*.5
                if (mid>start && mid<end && (max(speed0,speed1)>1.20*min(speed0,speed1) ||
                    batch.atlas && Adv.high(max(speed0,speed1))*abs(track.transportTime(end)-track.transportTime(start))>.25)) {
                    append(mid); append(end); return
                }
                val a = previous; val b = row(end)
                previous = b
                val capA = start == run.s0 && capAt(start); val capB = end == run.s1 && capAt(end)
                val part=if (start<splitLight) batch else farEnds.getOrPut(run) {
                    Batch(origin,run,columns).also { it.probe=probe(checkNotNull(high)) }
                }
                if (start==run.s0) part.startLip = a
                if (end==run.s1) part.endLip = b
                if (a != null && b != null) part.strip(a,b,capA,capB,end-start)
                start = end
            }
            var indexK = track.knots.binarySearch(lo).let { if (it<0) -it-1 else it+1 }
            while (start<hi) {
                val end=min(hi,track.knots.getOrNull(indexK++) ?: hi)
                // Re-sample T, H, and speed at each baseline integer, rather than copying the start vertex.
                if (batch.atlas || run.flowSign==0) {
                    val va=track.v(start); val vb=track.v(end)
                    Flow.split(va,vb) { _,t,_,_ ->
                        if (t<1) {
                            val target=lerp(va,vb,t); var l=start; var r=end
                            repeat(42) { val m=(l+r)*.5; if ((track.v(m)<target)==(va<vb)) l=m else r=m }
                            val cut=(l+r)*.5
                            if (cut>start+1e-10 && cut<end-1e-10) append(cut)
                        }
                    }
                }
                append(end)
            }
        }
        // An empty bake is not evidence of a dry field. Let the next visual audit retry it.
        return (result.values+farEnds.values).filter { it.points.isNotEmpty() }.toTypedArray().also {
            if (it.isNotEmpty()) cache[c.shape] = it
        }
    }

    /** One topology for tube and flight. Both skins retain the same (U,V,T) at each column. */
    private fun Batch.strip(a: Array<Point>,b: Array<Point>,start: Boolean,end: Boolean,h: Double) {
        val first=points.size
        fun bottom(p: Point) = p.copy(p=p.bottom,n=p.n.scale(-1.0),amp=0f,face=BOTTOM)
        for (i in 0 until columns) {
            val corners = arrayOf(a[i],b[i],b[i+1],a[i+1],bottom(a[i]),bottom(b[i]),bottom(b[i+1]),bottom(a[i+1]))
            WetCoverage.faces(i==0,i+1==columns,false,false) { j,k,l,m ->
                val p = corners[j]; val q = corners[k]; val r = corners[l]; val z = corners[m]
                if (j==0 || j==7) {
                    points.add(p); points.add(q); points.add(r); points.add(z)
                } else {
                    val n = q.p.subtract(p.p).cross(z.p.subtract(p.p)).normalize()
                    fun edge(v: Point): Point {
                        val depth = if (v.face==BOTTOM) .05 else 0.0
                        return v.copy(n=n,u=v.u+if (v.xi<.5) depth else -depth,amp=0f,face=SIDE)
                    }
                    points.add(edge(p)); points.add(edge(q)); points.add(edge(r)); points.add(edge(z))
                }
            }
        }
        val caps=points.size
        fun cap(row: Array<Point>,reverse: Boolean) {
            for (i in 0 until columns) {
                val x=row[i]; val y=row[i+1]
                val n=x.bottom.subtract(x.p).cross(y.p.subtract(x.p)).normalize().scale(if (reverse) -1.0 else 1.0)
                fun skin(v: Point,low: Boolean) = v.copy(p=if (low) v.bottom else v.p,n=n,amp=0f,face=CAP,capOffset=if (low) .05 else .0)
                points.add(skin(x,reverse)); points.add(skin(x,!reverse)); points.add(skin(y,!reverse)); points.add(skin(y,reverse))
            }
        }
        if (start) cap(a,true)
        if (end) cap(b,false)
        strips.add(Strip(first,caps,points.size,a.first(),b.first(),h))
    }
    private fun channel(color: Int, shift: Int) = ((color ushr shift) and 255)/255f
    fun instantiate(c: Store.CurveWater?, origin: Vec3, provider: InstancerProvider, lighting: (Vec3) -> Int): List<LiquidInstance> {
        if (c?.exists != true) return emptyList()
        val out = ArrayList<LiquidInstance>()
        try {
            for (batch in batches(c)) {
                // Instancing sorts by bias globally; indirect orders different instance types separately.
                val w = provider.instancer(LiquidInstanceType.INSTANCE,batch.bake(),1).createInstance()
                out.add(w)
                val offset = batch.origin.subtract(origin)
                w.translation.set(offset.x.toFloat(),offset.y.toFloat(),offset.z.toFloat())
                w.directAtlas = if (batch.adapter && batch.atlas) 2f else if (batch.atlas) 1f else 0f
                w.amplitude = if (!ModClientConfig.gpuWaterWaves()) 0f else if (batch.atlas) .012f else .04f
                w.clockRate = if (batch.run.flowSign == 0) 0f else 1f
                if (batch.atlas) w.sprite.set(batch.atlasU(0f),batch.atlasU(1f),batch.atlasV(0f),batch.atlasV(1f))
                else w.sprite.set(batch.sprite.u0,batch.sprite.u1,batch.sprite.v0,batch.sprite.v1)
                val foam = if (batch.atlas) batch.edgeTint else batch.visual.foamArgb
                w.foam.set(channel(foam,16),channel(foam,8),channel(foam,0))
                val t = batch.tint
                w.color(channel(t,16),channel(t,8),channel(t,0),channel(t,24))
                val env = lighting(batch.probe)
                w.light(maxOf(env and 65535,batch.light and 65535) or maxOf(env and -65536,batch.light and -65536))
                w.setChanged()
            }
        } catch (bad: RuntimeException) { for (w in out) w.delete(); throw bad }
        return out
    }
    internal fun jetSheet(c: Store.CurveWater, index: Int): JetSheet? = streams(c)?.sheets?.get(index)

    /** Prepare the exact same CPU rows for particles and drawing, never a GPU model or a second draw.
     * Carrier transforms use the logical pose, so only mobile streams expire each game tick. */
    @Synchronized private fun streams(c: Store.CurveWater): Streams? {
        val space = c.field.edge.space
        val scene = space is FlowSpaceKey.Ponder
        val fixed = scene || space is FlowSpaceKey.Main
        val tick = if (fixed) 0L else Minecraft.getInstance().level?.gameTime ?: return null
        jets[c]?.let { if (it.tick == tick) return it }
        val result = ArrayList<Batch>()
        val sheets = arrayOfNulls<JetSheet>(c.field.exits.size)
        for ((index,exit) in c.field.exits.withIndex()) {
            val path = exit.flight
            if (path.size < 2) continue
            val lip = batches(c).firstOrNull { it.run.runId == exit.runId && it.run.fluid.key == exit.fluid.key &&
                (if (it.run.flowSign<0) it.run.s0 == exit.s && it.startLip != null else it.run.s1 == exit.s && it.endLip != null) } ?: continue
            val atEnd = lip.run.s1 == exit.s
            val row = (if (atEnd) lip.endLip else lip.startLip) ?: continue
            val start = path.first()
            val worldLip = if (scene) exit.origin else Store.toWorldPosition(space,exit.origin) ?: continue
            val launch = if (scene) exit.velocity else Store.toWorldDirection(space,exit.velocity) ?: continue
            val frame = JetTransport(launch)
            // Reuse the tube's exact local coordinates in the main world. On a moving carrier
            // transform BOTH skins at the live mouth, not at the last replicated launch position.
            val origin = if (fixed) lip.origin else worldLip
            val pivot = worldLip.subtract(origin)
            val batch = Batch(origin,lip.run,lip.columns,jet=true)
            batch.probe=if (scene) lip.probe else Store.toWorldPosition(space,lip.probe) ?: worldLip
            val waves = ModClientConfig.dynamicWaterLayer() && ModClientConfig.gpuWaterWaves() && lip.run.flowSign!=0
            fun transform(point: Point): Point? {
                if (fixed) return point
                fun position(v: Vec3) = Store.toWorldPosition(space,v.add(lip.origin))?.subtract(origin)
                return point.copy(p=position(point.p) ?: return null,bottom=position(point.bottom) ?: return null,
                    n=Store.toWorldDirection(space,point.n)?.normalize() ?: return null)
            }
            val world = WetCoverage.launchRow(row,atEnd,::transform) ?: continue
            val sheet = JetSheet(origin)
            sheet.add(.0,.0,start.velocity,world)
            // A banked edge can be well above the centre hit. Spread its vertical correction
            // over the width of the actual lip; keep the swept footprint and depth unchanged.
            val poolBlend = if (exit.impact != JetImpact.POOL) .0 else
                min(path.last().distance-start.distance,max(.6,2*world.maxOf { it.p.distanceTo(pivot) }))
            var last = world; var previousDistance=start.distance
            for (i in 1 until path.size) {
                val p = path[i-1]; val q = path[i]; val ds = q.distance-p.distance
                if (ds<=0.0) continue
                val dv=q.velocity.subtract(p.velocity)
                val flight=Adv.Flight(p.velocity.lengthSqr(),p.velocity.dot(dv),dv.lengthSqr())
                fun append(h: Double) {
                    val u=flight.fraction(h); val d=lerp(p.distance,q.distance,u)
                    if (d<=previousDistance) return
                    val center = (if (h==1.0) q.position else (if (i==1) worldLip else p.position).lerp(q.position,u)).subtract(origin)
                    val velocity=p.velocity.lerp(q.velocity,h); val speed=velocity.length()
                    frame.advance(velocity)
                    val distance=d-start.distance; val time=lerp(p.time,q.time,h)-start.time
                    val ramp = Flow.smooth(distance/.28)
                    val fade = Flow.smooth((path.last().distance-d)/.28)
                    val fall=max(.0,-velocity.y/max(.1,speed))
                    val air=Adv.jetAir(distance,time,speed,fall)
                    val next = Array(world.size) { j ->
                        val x = world[j]
                        val depth=x.p.distanceTo(x.bottom)*frame.scale
                        val top=frame.point(x.p,pivot,center); val bottom=frame.point(x.bottom,pivot,center)
                        val remaining=path.last().distance-d
                        val shift=if (remaining<poolBlend) JetSheet.poolShift(top,center.y,remaining,poolBlend) else .0
                        x.copy(p=if (shift==.0) top else top.add(.0,shift,.0),bottom=if (shift==.0) bottom else bottom.add(.0,shift,.0),
                            n=frame.direction(x.n),transportT=x.transportT+time,depth01=-expm1(-depth/.18),
                            speed=if (fixed) speed else lerp(x.speed,speed,ramp),slope=lerp(x.slope,fall,ramp),jetAir=air,lipWeight=1-Flow.smooth(distance/.35),
                            amp=if (waves && x.xi>0 && x.xi<1)
                                (min(.010,.10*depth)*air*fade/.04).toFloat() else 0f)
                    }
                    batch.strip(last,next,false,i==path.lastIndex && h==1.0,d-previousDistance)
                    sheet.add(distance,time,velocity,next)
                    last = next; previousDistance=d
                }
                val divisions=ceil(ds/.20).toInt().coerceAtLeast(1)
                val knots=sortedSetOf<Double>()
                for (k in 1..divisions) knots.add(flight.time(k.toDouble()/divisions))
                if (flight.apex>.0 && flight.apex<1.0) knots.add(flight.apex)
                for (d in doubleArrayOf(start.distance+.28,start.distance+.35,path.last().distance-.28)) if (d>p.distance && d<q.distance) {
                    knots.add(flight.time((d-p.distance)/ds))
                }
                for (h in knots) append(h)
            }
            if (batch.points.isNotEmpty()) {
                result.add(batch)
                sheets[index] = sheet
            }
        }
        return Streams(tick,result.toTypedArray(),sheets).also { jets[c] = it }
    }

    fun emitWorld(level: net.minecraft.world.level.Level, camera: Vec3, pose: PoseStack.Pose,
                  buf: VertexConsumer, time: Float, jetsOnly: Boolean) {
        Store.forEachVisibleEdge { key ->
            val c = Store.record(key) ?: return@forEachVisibleEdge
            if (jetsOnly && (c.jetBounds?.distanceToSqr(camera) ?: Double.MAX_VALUE) < 256.0*256)
                streams(c)?.let { draw(it.draws,camera,pose,buf,time,level) }
            if (!jetsOnly && key.space is FlowSpaceKey.Main && (c.bounds?.distanceToSqr(camera) ?: Double.MAX_VALUE) < 160.0*160) {
                val a = c.first; val b = c.last
                fun loaded(p: BlockPos, peer: BlockPos) = level.hasChunkAt(p) &&
                    (level.getBlockEntity(p) as? net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity)?.anchorPeerCurvesView?.containsKey(peer) == true
                if (!loaded(a,b) && !loaded(b,a)) emit(c,camera,pose,buf,time,level)
            }
        }
    }
    fun emit(c: Store.CurveWater?, origin: Vec3, pose: PoseStack.Pose, buf: VertexConsumer, time: Float, level: net.minecraft.world.level.Level) {
        if (c?.exists != true) return
        draw(batches(c),origin,pose,buf,time,level)
        // Only the real world has a separate late world event for jets.
        if (c.field.edge.space is FlowSpaceKey.Ponder && c.field.exits.isNotEmpty())
            streams(c)?.let { draw(it.draws,origin,pose,buf,time,level) }
    }
    private fun lerp(a: Double,b: Double,t: Double) = when (t) {
        0.0 -> a
        1.0 -> b
        else -> a+(b-a)*t
    }
    private fun mixColor(a: Int,b: Int,t: Double): Int {
        if (t<=0.0 || a==b) return a
        if (t>=1.0) return b
        fun ch(s: Int) = lerp((a ushr s and 255).toDouble(),(b ushr s and 255).toDouble(),t).roundToInt() shl s
        return ch(24) or ch(16) or ch(8) or ch(0)
    }
    private class Corner {
        var x=.0; var y=.0; var z=.0; var nx=.0; var ny=.0; var nz=.0
        var u=.0; var v=.0; var color=0
        fun prepare(b: Batch,p: Point,q: Point,row: Adv.Row,near: Boolean) {
            val t=row.x; val side=2*p.xi-1; val bank=lerp(p.bank,q.bank,t)
            val amp=lerp(p.amp.toDouble(),q.amp.toDouble(),t)
            val off=if (amp==.0) .0 else (if (b.atlas) .012 else .04)*amp*row.wave(side,bank)
            nx=lerp(p.n.x,q.n.x,t); ny=lerp(p.n.y,q.n.y,t); nz=lerp(p.n.z,q.n.z,t)
            x=lerp(p.p.x,q.p.x,t)+nx*off; y=lerp(p.p.y,q.p.y,t)+ny*off; z=lerp(p.p.z,q.p.z,t)+nz*off
            u=Adv.mirror(p.u)
            val base=Adv.mirror(lerp(p.restV,q.restV,t))
            val lip=lerp(p.lipWeight,q.lipWeight,t)
            val moving=when {
                b.run.flowSign==0 -> .0
                !b.atlas -> 1.0
                else -> lerp(1.0,if (b.adapter) .48 else .78,if (b.jet) lip else 1.0)
            }
            v=(lerp(base,row.y,moving)+p.capOffset).coerceIn(.0,1.0)
            val depth=lerp(p.depth01,q.depth01,t)*(1-.48*abs(side))
            val gain=if (b.adapter) .05 else if (b.atlas) .09 else .12
            color=if (!b.water) b.tint else mixColor(b.tint,(b.tint and -0x1000000) or
                (if (depth<.5) 0x8eeafb else 0x1456ac),gain*abs(1-2*depth))
            if (p.face==BOTTOM || row.motion==.0) return
            val air=lerp(p.jetAir,q.jetAir,t)
            val edge=row.foam(p.u,side,bank,lerp(p.slope,q.slope,t),air,lip,near && p.face==TOP,b.water && b.run.flowSign!=0)
            val foam=if (b.style==Flow.Style.LAVA) edge*.55 else b.style.foam*edge
            val amount=foam*(if (p.face==TOP) 1.0 else .15)
            color=mixColor(color,b.edgeTint,min(if (b.adapter) .08 else if (b.atlas) .15 else .62,amount))
            if (b.water && air>0 && lip<1) {
                val alpha=((color ushr 24)*(1-.14*air*(1-lip))).roundToInt()
                color=(color and 0xffffff) or (alpha shl 24)
            }
        }
    }
    private class Scratch {
        val cuts=Adv.Cuts(); val row=Adv.Row()
        var prev=Array(0) { Corner() }; var next=Array(0) { Corner() }
        val matrix=Matrix4f(); val eye=Vector3f()
        fun reserve(n: Int) {
            if (prev.size>=n) return
            prev=Array(n) { Corner() }; next=Array(n) { Corner() }
        }
    }
    private val scratch=ThreadLocal.withInitial { Scratch() }
    private fun back(p: Vec3,q: Vec3,r: Vec3,cx: Double,cy: Double,cz: Double): Boolean {
        val ax=q.x-p.x; val ay=q.y-p.y; val az=q.z-p.z
        val bx=r.x-p.x; val by=r.y-p.y; val bz=r.z-p.z
        return (ay*bz-az*by)*(cx-p.x)+(az*bx-ax*bz)*(cy-p.y)+(ax*by-ay*bx)*(cz-p.z)<0
    }
    private fun draw(batches: Array<Batch>, origin: Vec3, pose: PoseStack.Pose, buf: VertexConsumer, time: Float, level: Level) {
        if (batches.isEmpty()) return
        val work=scratch.get(); val row=work.row; val cuts=work.cuts
        // The GUI is orthographic. Translation (including the window centre) must not affect sidedness.
        val scene = level is PonderLevel
        val inverse = work.matrix.set(pose.pose()).invert()
        val eye = if (scene) inverse.transformDirection(work.eye.set(0f,0f,1f)) else inverse.transformPosition(work.eye.zero())
        for (b in batches) {
            val dx = (b.origin.x-origin.x).toFloat(); val dy = (b.origin.y-origin.y).toFloat(); val dz = (b.origin.z-origin.z).toFloat()
            val env = LevelRenderer.getLightColor(level,BlockPos.containing(b.probe))
            val light = maxOf(env and 65535,b.light and 65535) or maxOf(env and -65536,b.light and -65536)
            val clock = if (b.run.flowSign==0) .0 else time.toDouble()
            val cx=(eye.x-dx).toDouble(); val cy=(eye.y-dy).toDouble(); val cz=(eye.z-dz).toDouble()
            val near=scene || cx*cx+cy*cy+cz*cz<48*48
            fun underside(p: Vec3, q: Vec3, r: Vec3) = if (scene)
                back(p,q,r,p.x+eye.x,p.y+eye.y,p.z+eye.z) else back(p,q,r,cx,cy,cz)
            fun emit(a: Corner,alpha: Double) {
                val color=if (alpha==1.0) a.color else (a.color and 0xffffff) or (((a.color ushr 24)*alpha).roundToInt() shl 24)
                buf.addVertex(pose,dx+a.x.toFloat(),dy+a.y.toFloat(),dz+a.z.toFloat())
                    .setColor(color).setUv(b.atlasU(a.u.toFloat()),b.atlasV(a.v.toFloat()))
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                    .setNormal(pose,a.nx.toFloat(),a.ny.toFloat(),a.nz.toFloat())
            }
            val mu=b.run.fluid.relativeViscosity
            for (s in b.strips.indices) {
                val strip=b.strips[s]; val a=strip.a; val c=strip.b
                work.reserve(strip.caps-strip.first)
                cuts.set(a.transportT,c.transportT,a.speed,c.speed,strip.h,clock,b.jet)
                for (j in 0 until cuts.size) {
                    val x=cuts[j]
                    val t=if (strip.dt==.0 || b.jet || x==.0 || x==1.0) lerp(a.transportT,c.transportT,x)
                        else a.transportT+sign(c.transportT-a.transportT)*Adv.integral(strip.h,a.speed,c.speed,x)
                    row.set(x,t,lerp(a.speed,c.speed,if (b.jet) x else Flow.smooth(x)),clock,mu)
                    for (i in strip.first until strip.caps step 4) {
                        val n=i-strip.first; val p=b.points[i]; val q=b.points[i+1]; val r=b.points[i+3]
                        val reverse=underside(p.p,q.p,r.p)
                        if (reverse && p.face==BOTTOM) continue
                        work.next[n].prepare(b,p,q,row,near)
                        work.next[n+1].prepare(b,r,b.points[i+2],row,near)
                        if (j>0) {
                            val alpha=if (!reverse) 1.0 else if (p.face==TOP) .68 else .80
                            // Ponder shares culled glass, unlike the world's NO_CULL liquid layer.
                            if (scene && reverse) {
                                emit(work.prev[n],alpha); emit(work.prev[n+1],alpha); emit(work.next[n+1],alpha); emit(work.next[n],alpha)
                            } else {
                                emit(work.prev[n],alpha); emit(work.next[n],alpha); emit(work.next[n+1],alpha); emit(work.prev[n+1],alpha)
                            }
                        }
                    }
                    val swap=work.prev; work.prev=work.next; work.next=swap
                }
                for (i in strip.caps until strip.end step 4) {
                    val p=b.points[i]; row.set(.0,p.transportT,p.speed,clock,mu)
                    val reverse=underside(p.p,b.points[i+1].p,b.points[i+3].p)
                    val alpha=if (reverse) .80 else 1.0
                    for (k in if (scene && reverse) i+3 downTo i else i..i+3) {
                        val v=b.points[k]; work.next[0].prepare(b,v,v,row,near); emit(work.next[0],alpha)
                    }
                }
            }
        }
    }
}
