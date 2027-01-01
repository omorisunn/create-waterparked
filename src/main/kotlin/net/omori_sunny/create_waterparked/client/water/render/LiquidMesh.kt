package net.omori_sunny.create_waterparked.client.water.render

import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.MeshData
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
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
import net.minecraft.client.renderer.culling.Frustum
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.Level
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.compat.IrisColorwheelCompat
import net.omori_sunny.create_waterparked.client.fluids.ClientFluidVisualResolver
import net.omori_sunny.create_waterparked.client.flywheel.*
import net.omori_sunny.create_waterparked.client.water.WaterBounds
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
class SlideWaterMesh(mesh: QuadMesh, private val u0: Float, private val u1: Float) : QuadMesh by mesh {
    fun waterMidU(u: Float) = Adv.spriteMidU(u,u0,u1)
}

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
    // Both skins, the side walls and the caps share a single transport sample per row.
    private class Sample(val restV: Double,val transportT: Double,val speed: Double,val bank: Double,
                         val slope: Double,val lipWeight: Double,val jetAir: Double=.0)
    private data class Point(override val p: Vec3,override val n: Vec3,val u: Double,val sample: Sample,val amp: Float,
                             val xi: Double,override val bottom: Vec3,val depth01: Double,val face: Int=TOP,
                             val capOffset: Double=.0) : JetVertex {
        // Copying a point for a new flight sample resets this cache. The tube
        // and its launch row share the same fluid, atlas and resource generation.
        private var waterTint = 0
        fun baseColor(batch: Batch,side: Double): Int {
            if (!batch.water) return batch.tint
            if (waterTint == 0) waterTint = batch.depthTint(depth01,side)
            return waterTint
        }
    }
    // Quad order is independent of downstream direction. Caps live after the swept faces.
    private class Strip(val first: Int,val caps: Int,val end: Int,val a: Sample,val b: Sample,val h: Double) {
        val dt=abs(b.transportT-a.transportT)
        val bias=80*round((a.transportT+b.transportT)/160)
        private var bounds: AABB? = null
        fun visible(frustum: Frustum,batch: Batch): Boolean {
            // Caps use the same positions as the swept faces. Derive bounds only
            // when the CPU world pass needs them, never for instanced tube models.
            val box = bounds ?: WaterBounds.strip(batch.origin,batch.points,first,caps)?.also { bounds=it } ?: return true
            return frustum.isVisible(box)
        }
    }
    private class Batch(val origin: Vec3, val run: WetSpan,val columns: Int,val jet: Boolean=false) {
        val visual = ClientFluidVisualResolver.resolve(run.fluid)
        val style = Flow.Style.of(run.fluid.category)
        val points = ArrayList<Point>()
        val strips = ArrayList<Strip>()
        // The simulated jet path only bounds its centreline. Derive the whole
        // footprint once from both skins, including wide or banked lips.
        private var bounds: AABB? = null
        fun visible(frustum: Frustum): Boolean {
            if (strips.size < 2) return true
            val box = bounds ?: WaterBounds.strip(origin,points,0,points.size)?.also { bounds = it } ?: return true
            return frustum.isVisible(box)
        }

        // Adjacent columns and successive strips share immutable points on both skins.
        private var previousTop: Array<Point>? = null
        private var previousBottom: Array<Point>? = null
        fun bottomRow(row: Array<Point>): Array<Point> {
            if (row === previousTop) return checkNotNull(previousBottom)
            val bottom = Array(row.size) { i ->
                val p = row[i]
                p.copy(p=p.bottom,n=p.n.scale(-1.0),amp=0f,face=BOTTOM)
            }
            previousTop = row
            previousBottom = bottom
            return bottom
        }
        var probe = origin
        var startLip: Array<Point>? = null
        var endLip: Array<Point>? = null
        val sprite = Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS).let { atlas ->
            // Prefer crisp 16x16 still tiles over stretched 16x32 flowing strips; slide_liquid scrolls two smooth layers in-shader.
            fun lookup(key: ResourceLocation) = atlas.apply(key).takeUnless { it.contents().name() == MissingTextureAtlasSprite.getLocation() }
            lookup(visual.stillTexture) ?: lookup(visual.flowingTexture) ?: atlas.apply(ResourceLocation.withDefaultNamespace("block/white_concrete"))
        }
        val water = run.fluid.category == FluidCategory.WATER && run.fluid.stack.let {
            it.fluid == Fluids.WATER && it.componentsPatch.isEmpty
        }
        val atlas = IrisColorwheelCompat.shadersInUse()
        val adapter = water && IrisColorwheelCompat.waterShadingActive()
        val tint = if (water && visual.tintArgb == -1) 0xcc44c8f6.toInt() else visual.tintArgb
        private val depthGain = if (adapter) .05 else if (atlas) .09 else .12
        fun depthTint(depth01: Double,side: Double): Int {
            val depth = depth01*(1-.48*abs(side))
            val shaded = (tint and -0x1000000) or if (depth < .5) 0x8eeafb else 0x1456ac
            return mixColor(tint,shaded,depthGain*abs(1-2*depth))
        }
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
            for (strip in strips) {
                // Quantise strip endpoints once. Quads, walls and end caps use the same two samples.
                val maxCode = if (atlas) 255 else 32767
                val speedA = Adv.speedCode(strip.a.speed,maxCode)
                val speedB = Adv.speedCode(strip.b.speed,maxCode)
                val slopeA = if (atlas) 0f else Adv.channel(Adv.slopeMu(strip.a.slope,run.fluid.relativeViscosity))
                val slopeB = if (atlas) 0f else Adv.channel(Adv.slopeMu(strip.b.slope,run.fluid.relativeViscosity))
                val duration = if (atlas) 0 else Adv.dtCode(strip.dt)
                // Face codes occupy the same five high-word bits for both formats.
                // The remaining channels are constant across each end of the strip.
                fun overlay(row: Sample,other: Sample,speed: Int) =
                    if (atlas) Adv.atlasOverlay(0,water,row.transportT) else speed or
                        (Adv.surface(0,water,row.bank,row.lipWeight,if (row.transportT>other.transportT) 1 else 0) shl 16)
                val tileV = if (atlas) Adv.atlasOrigin(strip.a.restV, strip.b.restV) else .0
                var tileU = .0
                fun vertical(row: Sample) = when {
                    atlas -> Adv.atlasLocal(row.restV, tileV)
                    run.flowSign==0 -> row.restV
                    else -> row.transportT-strip.bias
                }
                val overlayA = overlay(strip.a,strip.b,speedA); val overlayB = overlay(strip.b,strip.a,speedB)
                val vA = vertical(strip.a); val vB = vertical(strip.b)
                val lightA = Adv.transportLight(speedA,speedB,duration,false)
                val lightB = Adv.transportLight(speedB,speedA,duration,false)
                for (i in strip.first until strip.end) {
                    val v = points[i]; val row = v.sample
                    val first = row===strip.a
                    val speed = if (first) speedA else speedB
                    view.x(i,v.p.x.toFloat()); view.y(i,v.p.y.toFloat()); view.z(i,v.p.z.toFloat())
                    view.normalX(i,v.n.x.toFloat()); view.normalY(i,v.n.y.toFloat()); view.normalZ(i,v.n.z.toFloat())
                    val code=style.ordinal+8*v.face
                    view.g(i,Adv.channel((255*v.amp).toInt().coerceIn(0,255)))
                    view.a(i,Adv.channel(Adv.byte(v.xi)))
                    val base = if (first) vA else vB
                    val packed = Adv.withSurfaceCode(if (first) overlayA else overlayB,code)
                    if (atlas) {
                        view.r(i,Adv.channel(speed)); view.b(i,Adv.channel(Adv.byte(v.depth01)))
                        view.overlay(i,packed); view.light(i,light)
                        if (i % 4 == 0) tileU = Adv.atlasOrigin(v.u, points[i+2].u)
                        view.u(i,atlasU(Adv.atlasLocal(v.u, tileU).toFloat()))
                        view.v(i,atlasV((if (v.face == CAP) v.capOffset else base).toFloat()))
                    } else {
                        view.r(i,Adv.channel(Adv.byte(v.depth01))); view.b(i,if (first) slopeA else slopeB)
                        if (v.face==CAP) {
                            val end = if (v.capOffset>.0) 1 else 0
                            view.overlay(i,speed or (Adv.surface(code,water,row.bank,row.lipWeight,end) shl 16))
                            view.light(i,speed)
                        } else {
                            view.overlay(i,packed)
                            view.light(i,if (first) lightA else lightB)
                        }
                        view.u(i,v.u.toFloat()); view.v(i,base.toFloat())
                    }
                }
            }
            val mesh = SimpleQuadMesh(view,"waterslide_liquid")
            return SingleMeshModel(if (adapter) SlideWaterMesh(mesh,sprite.u0,sprite.u1) else mesh,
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
        var lastRun: WetSpan? = null
        var lastArc = Double.NaN
        var lastRow: Array<Point>? = null
        WetCoverage.clipIndexed(g.arc,runs,{it.s0},{it.s1}) { _,index,run,lo,hi ->
            val track = c.coordinates.getOrNull(index) ?: return@clipIndexed
            val columns = track.columns(sides)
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
                val surface = Profiles.SurfaceRow(g,c.field,run,section)
                val f = surface.frame
                val interval = g.interval(section.centerAngle) ?: return null
                val wall = Flow.Wall(f,interval)
                val fade = track.fade(s)
                val speed = track.speed(s); val slope=track.slope(local); val bank = track.bank(local)
                val rush = (.42*Adv.smooth(4.0,12.0,speed)+.58*Adv.smooth(12.0,30.0,speed))*(.65+.35*max(.0,slope))
                val time = track.time(local); val v = track.v(s)
                val lip = track.lip(s)
                val data = Sample(v,time,speed,bank,slope,lip)
                val crest = .002+.01*min(1.0,speed/15)+.012*rush
                val maxWave = min(.04,(join?.section ?: section).wallClearance*.45)
                val loAngle = max(interval.start,section.centerAngle-section.halfAngle)
                val hiAngle = min(interval.endInclusive,section.centerAngle+section.halfAngle)
                return Array(columns+1) { i ->
                    val fraction = i.toDouble()/columns
                    val angle = loAngle + fraction*(hiAngle-loAngle)
                    val x = (.5+.5*(angle-section.centerAngle)/section.halfAngle.coerceAtLeast(1e-8)).coerceIn(0.0,1.0)
                    // Shared rings already have the conservative inset of BOTH walls. A same-edge
                    // join uses one canonical section, including its bottom and clearance.
                    val ring = join?.vertex(i,sides,columns)
                    val sample = ring ?: if (shared!=null) Profiles.vertex(f,shared,x) else surface.at(x)
                    val r = sample.bottom.distanceTo(f.center)
                    val limit = if (ring!=null) r else wall.limit(angle,r,sides)
                    val inset = sample.normal.scale(max(0.0,r-limit))
                    val xi = track.xi(i,columns); val side = 2*xi-1; val outer = max(0.0,side*bank)
                    val depth = sample.bottom.distanceTo(sample.surface)
                    val amplitude = if (!dynamic || run.flowSign==0 || i==0 || i==columns) 0.0 else
                        min(minOf(maxWave,depth*.2,limit*.08),batch.visual.rippleStrength*(crest+.018*outer))*
                            fade*min(1.0,(1-abs(side))*5)
                    Point(sample.surface.add(inset).subtract(origin),sample.normal,xi*width,data,(amplitude/.04).toFloat(),
                        xi,sample.bottom.add(inset).subtract(origin),-expm1(-depth/.18))
                }
            }
            var start = lo
            var previous = if (lastRun === run && lastArc == lo) lastRow else row(lo)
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
                            val cut=track.atlasCut(start,end,lerp(va,vb,t),va<vb)
                            if (cut>start+1e-10 && cut<end-1e-10) append(cut)
                        }
                    }
                }
                append(end)
            }
            lastRun = run
            lastArc = hi
            lastRow = previous
        }
        // An empty bake is not evidence of a dry field. Let the next visual audit retry it.
        return (result.values+farEnds.values).filter { it.points.isNotEmpty() }.toTypedArray().also {
            if (it.isNotEmpty()) cache[c.shape] = it
        }
    }

    /** One topology for tube and flight. Both skins retain the same (U,V,T) at each column. */
    private fun Batch.strip(a: Array<Point>,b: Array<Point>,start: Boolean,end: Boolean,h: Double) {
        val first=points.size
        val bottomA = bottomRow(a)
        val bottomB = bottomRow(b)
        for (i in 0 until columns) {
            fun corner(j: Int) = when (j) {
                0 -> a[i]; 1 -> b[i]; 2 -> b[i+1]; 3 -> a[i+1]
                4 -> bottomA[i]; 5 -> bottomB[i]; 6 -> bottomB[i+1]; else -> bottomA[i+1]
            }
            WetCoverage.faces(i==0,i+1==columns,false,false) { j,k,l,m ->
                val p = corner(j); val q = corner(k); val r = corner(l); val z = corner(m)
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
        strips.add(Strip(first,caps,points.size,a.first().sample,b.first().sample,h))
    }
    /** The main translucent pass doesn't always write depth (notably under Iris).
     * Reuse its cached top skin as coverage for a wet portal. No new simulation,
     * light probes, UV cuts, end caps, underside or airborne jets. */
    internal fun portalSurface(c: Store.CurveWater, eye: Vec3, normal: Vec3, distance: Double,
                               time: Float, aperture: Double?, reach: Double, exitFluid: FluidKey?): MeshData? {
        if (!c.exists) return null
        val sheets = batches(c)
        if (sheets.isEmpty()) return null
        val front = Adv.Row()
        val back = Adv.Row()
        val buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_COLOR)
        for (b in sheets) {
            val offset = b.origin.subtract(eye)
            val atDoor = aperture != null && b.run.arc.contains(aperture,true)
            val shared = atDoor && reach > .0 && exitFluid == b.run.fluidKey
            val different = atDoor && exitFluid != null && exitFluid != b.run.fluidKey
            val cutoff = -distance-normal.dot(offset)-.05 - (if (shared) reach else .0)
            val clock = if (b.run.flowSign==0) .0 else time.toDouble()
            val mu = b.run.fluid.relativeViscosity
            for (strip in b.strips) {
                var ready = false
                for (i in strip.first until strip.caps step 4) {
                    if (b.points[i].face!=TOP) continue
                    if (normal.dot(b.points[i].p)<cutoff && normal.dot(b.points[i+1].p)<cutoff &&
                        normal.dot(b.points[i+2].p)<cutoff && normal.dot(b.points[i+3].p)<cutoff) continue
                    if (!ready) {
                        front.set(.0,strip.a.transportT,strip.a.speed,clock,mu)
                        back.set(1.0,strip.b.transportT,strip.b.speed,clock,mu)
                        ready = true
                    }
                    for (j in i until i+4) {
                        val p = b.points[j]
                        val phase = if (p.sample===strip.a) front else back
                        val wave = if (p.amp==0f) .0 else
                            (if (b.atlas) .012 else .04)*p.amp*phase.wave(2*p.xi-1,p.sample.bank)
                        // Sampler0 is already shaded and blended. Keep its full
                        // colour except where two different liquids overlap.
                        val alpha = if (!different) 255 else if (b.water) (120+105*p.depth01).roundToInt() else b.tint ushr 24
                        buffer.addVertex((offset.x+p.p.x+p.n.x*wave).toFloat(),
                            (offset.y+p.p.y+p.n.y*wave).toFloat(),(offset.z+p.p.z+p.n.z*wave).toFloat())
                            .setColor(if (shared) 255 else 0,255,255,alpha)
                    }
                }
            }
        }
        return buffer.build()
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
        val cuts = Adv.FlightCuts()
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
            val launchSample = world.first().sample
            val launchDepth = DoubleArray(world.size) { world[it].p.distanceTo(world[it].bottom) }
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
                    val remaining = path.last().distance-d
                    val fade = Flow.smooth(remaining/.28)
                    val lipWeight = 1-Flow.smooth(distance/.35)
                    val fall=max(.0,-velocity.y/max(.1,speed))
                    val air=Adv.jetAir(distance,time,speed,fall)
                    val sample = Sample(launchSample.restV + distance,launchSample.transportT+time,
                        if (fixed) speed else lerp(launchSample.speed,speed,ramp),launchSample.bank,
                        lerp(launchSample.slope,fall,ramp),lipWeight,air)
                    val next = Array(world.size) { j ->
                        val x = world[j]
                        val depth=launchDepth[j]*frame.scale
                        val top=frame.point(x.p,pivot,center); val bottom=frame.point(x.bottom,pivot,center)
                        val shift=if (remaining<poolBlend) JetSheet.poolShift(top,center.y,remaining,poolBlend) else .0
                        x.copy(p=if (shift==.0) top else top.add(.0,shift,.0),bottom=if (shift==.0) bottom else bottom.add(.0,shift,.0),
                            n=frame.direction(x.n),sample=sample,depth01=-expm1(-depth/.18),
                            amp=if (waves && x.xi>0 && x.xi<1)
                                (min(.010,.10*depth)*air*fade/.04).toFloat() else 0f)
                    }
                    batch.strip(last,next,false,i==path.lastIndex && h==1.0,d-previousDistance)
                    sheet.add(distance,time,velocity,next)
                    last = next; previousDistance=d
                }
                cuts.set(flight,p.distance,q.distance,start.distance,path.last().distance,
                    if (batch.atlas) launchSample.restV else null)
                for (j in 0 until cuts.size) append(cuts[j])
            }
            if (batch.points.isNotEmpty()) {
                result.add(batch)
                sheets[index] = sheet
            }
        }
        return Streams(tick,result.toTypedArray(),sheets).also { jets[c] = it }
    }

    @JvmOverloads
    fun emitWorld(level: net.minecraft.world.level.Level, camera: Vec3, pose: PoseStack.Pose,
                  buf: VertexConsumer, time: Float, jetsOnly: Boolean, frustum: Frustum? = null) {
        Store.forEachVisibleCurve(jetsOnly) { c ->
            if (jetsOnly && (c.jetBounds?.distanceToSqr(camera) ?: Double.MAX_VALUE) < 256.0*256)
                streams(c)?.let { draw(it.draws,camera,pose,buf,time,level,frustum) }
            if (!jetsOnly && c.field.edge.space is FlowSpaceKey.Main && (c.bounds?.distanceToSqr(camera) ?: Double.MAX_VALUE) < 160.0*160) {
                val a = c.first; val b = c.last
                fun loaded(p: BlockPos, peer: BlockPos) = level.hasChunkAt(p) &&
                    (level.getBlockEntity(p) as? net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity)?.anchorPeerCurvesView?.containsKey(peer) == true
                if (!loaded(a,b) && !loaded(b,a)) draw(batches(c),camera,pose,buf,time,level,frustum)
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
    /** Animation parameters are constant across a cut. Only depth, the ripple and
     * foam vary with the column. Caps use the same sample at both ends. */
    private class DrawRow {
        val phase=Adv.Row()
        var v=.0; var bank=.0; var lip=.0; var air=.0; var slope=.0
        fun set(b: Batch,a: Sample,c: Sample,x: Double,t: Double,speed: Double,clock: Double,mu: Double) {
            phase.set(x,t,speed,clock,mu)
            bank=lerp(a.bank,c.bank,x)
            lip=lerp(a.lipWeight,c.lipWeight,x)
            air=lerp(a.jetAir,c.jetAir,x)
            slope=lerp(a.slope,c.slope,x)
            v = when {
                b.atlas -> lerp(a.restV,c.restV,x)
                b.run.flowSign == 0 -> Adv.mirror(lerp(a.restV,c.restV,x))
                else -> phase.y
            }
        }
    }
    private class Corner {
        val position = Vector3f()
        val normal = Vector3f()
        var u=.0; var v=.0; var color=0
        fun prepare(b: Batch,p: Point,q: Point,row: DrawRow,near: Boolean,
                    pose: PoseStack.Pose,dx: Float,dy: Float,dz: Float) {
            var x: Double; var y: Double; var z: Double
            val nx: Double; val ny: Double; val nz: Double
            val t=row.phase.x; val side=2*p.xi-1
            val endpoint = when (t) { .0 -> p; 1.0 -> q; else -> null }
            val amp: Double
            if (endpoint != null) {
                amp = endpoint.amp.toDouble()
                nx = endpoint.n.x; ny = endpoint.n.y; nz = endpoint.n.z
                x = endpoint.p.x; y = endpoint.p.y; z = endpoint.p.z
                color = endpoint.baseColor(b,side)
            } else {
                amp=lerp(p.amp.toDouble(),q.amp.toDouble(),t)
                nx=lerp(p.n.x,q.n.x,t); ny=lerp(p.n.y,q.n.y,t); nz=lerp(p.n.z,q.n.z,t)
                x=lerp(p.p.x,q.p.x,t); y=lerp(p.p.y,q.p.y,t); z=lerp(p.p.z,q.p.z,t)
                color=if (!b.water) b.tint else b.depthTint(lerp(p.depth01,q.depth01,t),side)
            }
            if (amp != .0) {
                val off=(if (b.atlas) .012 else .04)*amp*row.phase.wave(side,row.bank)
                x+=nx*off; y+=ny*off; z+=nz*off
            }
            // Each interior corner can feed four quads. Transform it once,
            // keeping atlas seams and per-face transmission at emission time.
            pose.pose().transformPosition(dx+x.toFloat(),dy+y.toFloat(),dz+z.toFloat(),position)
            pose.transformNormal(nx.toFloat(),ny.toFloat(),nz.toFloat(),normal)
            u = if (b.atlas) p.u else Adv.mirror(p.u)
            v = when {
                !b.atlas -> (row.v+p.capOffset).coerceIn(.0,1.0)
                p.face == CAP -> p.capOffset
                else -> row.v
            }
            if (p.face==BOTTOM || row.phase.motion==.0) return
            val air=row.air; val lip=row.lip
            val edge=row.phase.foam(p.u,side,row.bank,row.slope,air,lip,near && p.face==TOP,b.water && b.run.flowSign!=0)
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
        val cuts=Adv.Cuts(); val row=DrawRow()
        var prev=Array(0) { Corner() }; var next=Array(0) { Corner() }
        val matrix=Matrix4f(); val eye=Vector3f()
        var reverse=BooleanArray(0)
        fun reserve(n: Int) {
            if (prev.size>=n) return
            reverse=BooleanArray(n/2)
            prev=Array(n) { Corner() }; next=Array(n) { Corner() }
        }
    }
    private val scratch=ThreadLocal.withInitial { Scratch() }
    private fun back(p: Vec3,q: Vec3,r: Vec3,cx: Double,cy: Double,cz: Double): Boolean {
        val ax=q.x-p.x; val ay=q.y-p.y; val az=q.z-p.z
        val bx=r.x-p.x; val by=r.y-p.y; val bz=r.z-p.z
        return (ay*bz-az*by)*(cx-p.x)+(az*bx-ax*bz)*(cy-p.y)+(ax*by-ay*bx)*(cz-p.z)<0
    }
    private fun draw(batches: Array<Batch>, origin: Vec3, pose: PoseStack.Pose, buf: VertexConsumer, time: Float,
                     level: Level, frustum: Frustum? = null) {
        if (batches.isEmpty()) return
        val work=scratch.get(); val row=work.row; val cuts=work.cuts
        // The GUI is orthographic. Translation (including the window centre) must not affect sidedness.
        val scene = level is PonderLevel
        val inverse = work.matrix.set(pose.pose()).invert()
        val eye = if (scene) inverse.transformDirection(work.eye.set(0f,0f,1f)) else inverse.transformPosition(work.eye.zero())
        for (b in batches) {
            if (frustum != null && !b.visible(frustum)) continue
            val dx = (b.origin.x-origin.x).toFloat(); val dy = (b.origin.y-origin.y).toFloat(); val dz = (b.origin.z-origin.z).toFloat()
            val env = LevelRenderer.getLightColor(level,BlockPos.containing(b.probe))
            val light = maxOf(env and 65535,b.light and 65535) or maxOf(env and -65536,b.light and -65536)
            val clock = if (b.run.flowSign==0) .0 else time.toDouble()
            val cx=(eye.x-dx).toDouble(); val cy=(eye.y-dy).toDouble(); val cz=(eye.z-dz).toDouble()
            val near=scene || cx*cx+cy*cy+cz*cz<48*48
            fun underside(p: Vec3, q: Vec3, r: Vec3) = if (scene)
                back(p,q,r,p.x+eye.x,p.y+eye.y,p.z+eye.z) else back(p,q,r,cx,cy,cz)
            // A shared corner may be on opposite edges of two adjacent tiles.
            // Rebase at emission, after reusing the geometric row.
            var tileU = .0
            var tileV = .0
            fun emit(a: Corner,alpha: Double) {
                val color=if (alpha==1.0) a.color else (a.color and 0xffffff) or (((a.color ushr 24)*alpha).roundToInt() shl 24)
                val p = a.position
                val n = a.normal
                buf.addVertex(p.x,p.y,p.z,color,b.atlasU(Adv.atlasLocal(a.u,tileU).toFloat()),
                    b.atlasV(Adv.atlasLocal(a.v,tileV).toFloat()),OverlayTexture.NO_OVERLAY,light,n.x,n.y,n.z)
            }
            val mu=b.run.fluid.relativeViscosity
            var previous: Sample? = null
            for (s in b.strips.indices) {
                val strip=b.strips[s]
                if (frustum!=null && !strip.visible(frustum,b)) {
                    previous=null
                    continue
                }
                val a=strip.a; val c=strip.b
                if (b.atlas) tileV = Adv.atlasOrigin(a.restV,c.restV)
                work.reserve((strip.caps-strip.first)/2)
                if (b.atlas) cuts.endpoints() else cuts.set(a.transportT,c.transportT,a.speed,c.speed,strip.h,clock,b.jet)
                // Shared top corners are still in prev after the last cut.
                // Sides and culling can change, so refresh those at the seam.
                val shared = previous===a
                previous = c
                for (j in 0 until cuts.size) {
                    val reuse = shared && j==0
                    val current = if (reuse) work.prev else work.next
                    val x=cuts[j]
                    val t=if (strip.dt==.0 || b.jet || x==.0 || x==1.0) lerp(a.transportT,c.transportT,x)
                        else a.transportT+sign(c.transportT-a.transportT)*Adv.integral(strip.h,a.speed,c.speed,x)
                    row.set(b,a,c,x,t,lerp(a.speed,c.speed,if (b.jet) x else Flow.smooth(x)),clock,mu)
                    var lastTop = -1
                    for (i in strip.first until strip.caps step 4) {
                        val n=(i-strip.first)/2; val p=b.points[i]; val q=b.points[i+1]; val r=b.points[i+3]
                        if (j==0) {
                            // Winding uses the unperturbed quad, independent of the cut.
                            work.reverse[n/2]=underside(p.p,q.p,r.p)
                            if (shared && p.face==TOP) continue
                        }
                        val reverse=work.reverse[n/2]
                        if (reverse && p.face==BOTTOM) continue
                        // Top quads wind along +s then +angle. Their common column has
                        // identical waves, foam and colour even when sidedness changes.
                        val left = if (p.face==TOP && lastTop>=0) lastTop else n
                        if (left==n) current[n].prepare(b,p,q,row,near,pose,dx,dy,dz)
                        current[n+1].prepare(b,r,b.points[i+2],row,near,pose,dx,dy,dz)
                        if (p.face==TOP) lastTop = n+1
                        if (j>0) {
                            if (b.atlas) tileU = Adv.atlasOrigin(p.u,r.u)
                            val alpha=if (!reverse) 1.0 else if (p.face==TOP) .68 else .80
                            // Ponder shares culled glass, unlike the world's NO_CULL liquid layer.
                            if (scene && reverse) {
                                emit(work.prev[left],alpha); emit(work.prev[n+1],alpha); emit(work.next[n+1],alpha); emit(work.next[left],alpha)
                            } else {
                                emit(work.prev[left],alpha); emit(work.next[left],alpha); emit(work.next[n+1],alpha); emit(work.prev[n+1],alpha)
                            }
                        }
                    }
                    if (!reuse) {
                        val swap=work.prev; work.prev=work.next; work.next=swap
                    }
                }
                tileV = .0
                var capSample: Sample? = null
                for (i in strip.caps until strip.end step 4) {
                    val p=b.points[i]; val sample=p.sample
                    if (b.atlas) tileU = Adv.atlasOrigin(p.u,b.points[i+2].u)
                    if (sample!==capSample) {
                        row.set(b,sample,sample,.0,sample.transportT,sample.speed,clock,mu)
                        capSample = sample
                    }
                    val reverse=underside(p.p,b.points[i+1].p,b.points[i+3].p)
                    val alpha=if (reverse) .80 else 1.0
                    // Keep the four corners in Ponder's winding order without
                    // allocating a range object for each cap quad.
                    val backwards = scene && reverse
                    for (j in 0..3) {
                        val k = if (backwards) i+3-j else i+j
                        val v=b.points[k]; work.next[0].prepare(b,v,v,row,near,pose,dx,dy,dz); emit(work.next[0],alpha)
                    }
                }
            }
        }
    }
}
