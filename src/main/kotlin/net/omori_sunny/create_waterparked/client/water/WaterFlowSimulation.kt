package net.omori_sunny.create_waterparked.client.water

import com.simibubi.create.content.contraptions.AbstractContraptionEntity
import com.simibubi.create.content.trains.track.BezierConnection
import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.JOMLConversion
import dev.ryanhcode.sable.sublevel.ClientSubLevel
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.fluids.FluidStack
import net.omori_sunny.create_waterparked.client.water.render.LiquidFlowCoordinates as Flow
import net.omori_sunny.create_waterparked.client.water.render.WetCoverage
import net.omori_sunny.create_waterparked.client.water.sync.FlowReceiver
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.flow.solver.sweptWallRadius
import net.omori_sunny.create_waterparked.game.flow.solver.FrozenEdge
import net.omori_sunny.create_waterparked.game.flow.solver.FlowSource
import net.omori_sunny.create_waterparked.game.flow.solver.JetSweep
import net.omori_sunny.create_waterparked.game.flow.solver.SweptFlowSolver
import net.omori_sunny.create_waterparked.game.flow.solver.SurfaceProfileBuilder
import net.omori_sunny.create_waterparked.game.physics.SlideSpace
import net.omori_sunny.create_waterparked.network.flow.ReplicatedEdge
import org.joml.Vector3d
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/** One immutable map per logical space. A scene is never a world subscription. */
object WaterFlowSimulation {
    private fun freeze(data: ReplicatedEdge) = if (data.frames.size < 2) null else FrozenEdge(data.field.edge, data.frames,
        data.config ?: WaterslideSectorConfig.defaultConfig(), Vec3(0.0,-32.0,0.0), false, false)
    class CurveWater internal constructor(val data: ReplicatedEdge, internal val geometry: FrozenEdge?,
                                          internal val body: Flow.Shape, prior: CurveWater? = null) {
        val shape: Any get() = body
        internal val coordinates get() = body.coordinates
        val field = data.field
        val exists = field.wetSpans.isNotEmpty()
        internal val first = BlockPos.of(field.edge.primaryStart)
        internal val last = BlockPos.of(field.edge.primaryEnd)
        internal val bounds: AABB? = prior?.bounds ?: WaterBounds.tube(data.frames)
        internal val jetBounds = WaterBounds.jets(field.exits)
    }
    private class Curves(edges: Map<SlideEdgeKey,CurveWater>, val versions: WaterAnchorVersions) :
        Map<SlideEdgeKey,CurveWater> by edges {
        val wet = ArrayList<CurveWater>()
        val jets = ArrayList<CurveWater>()
        init {
            for (curve in edges.values) {
                if (curve.exists) wet.add(curve)
                if (curve.jetBounds != null) jets.add(curve)
            }
        }
    }
    private val snapshots = ConcurrentHashMap<FlowSpaceKey, Curves>()
    private val carriers = ConcurrentHashMap<java.util.UUID,WeakReference<AbstractContraptionEntity>>()
    @Volatile private var epoch: Long? = null
    @Volatile private var rev = 0
    private var debug = emptyList<List<Vec3>>()
    private var handle: AutoCloseable? = null
    private class Scene(val level: WeakReference<Level>, val handle: AutoCloseable)
    private val scenes = ConcurrentHashMap<FlowSpaceKey.Ponder, Scene>()
    private val view = object : SlideFlowReadView {
        override fun field(edge: SlideEdgeKey) = snapshots[edge.space]?.get(edge)?.field
        override fun surface(field: SlideSurfaceField, s: Double, lateral01: Double): SurfaceSample? {
            val record = snapshots[field.edge.space]?.get(field.edge) ?: return null
            if (record.field !== field) return null
            return SurfaceProfileBuilder.surface(record.geometry ?: return null, field, s, lateral01)
        }
    }
    fun install() { if (handle == null) handle = ClientFlowViews.register(view) }
    fun tick() {
        install(); FlowReceiver.tick()
        if (scenes.isNotEmpty()) for ((k,v) in scenes) if (v.level.get() == null) endScene(k)
    }
    fun currentEpoch() = epoch ?: 0L
    internal fun hasEpoch() = epoch != null
    private fun scene(level: Level) = scenes.entries.firstOrNull { it.value.level.get() === level }?.key
    fun beginScene(level: Level): FlowSpaceKey.Ponder {
        require(level !== Minecraft.getInstance().level)
        scene(level)?.let { endScene(it) }
        val key = FlowSpaceKey.Ponder.fresh()
        scenes[key] = Scene(WeakReference(level), ClientFlowViews.registerScene(key, view))
        return key
    }
    fun endScene(key: FlowSpaceKey.Ponder) {
        val old = scenes.remove(key) ?: return
        old.handle.close(); snapshots.remove(key); rev++
    }
    fun endScenes() { for (k in scenes.keys.toList()) endScene(k) }
    fun publishScene(key: FlowSpaceKey.Ponder, fields: Collection<SlideSurfaceField>) {
        val level = scenes[key]?.level?.get() ?: return
        publish(key, fields.map { f ->
            require(f.edge.space == key)
            val a = BlockPos.of(f.edge.primaryStart); val b = BlockPos.of(f.edge.primaryEnd)
            val be = level.getBlockEntity(a) as? WaterslideAnchorBlockEntity
            val bc = be?.anchorPeerCurvesView?.get(b)
            val frames = if (bc == null) emptyList() else SlideCurveGeometry.sampleFrames(level, bc, be.radius, SlideCurveGeometry.radiusAt(level,b))
            ReplicatedEdge(f, frames, be?.sectorConfigFor(b)?.copyOf())
        })
    }
    @JvmStatic @JvmOverloads fun injectPonderField(level: Level, bc: BezierConnection, speed: Float,
        fluid: SlideFluidSpec = SlideFluidSpec(FluidStack(Fluids.WATER,1), FluidCategory.WATER)) {
        solveScene(level,listOf(if (bc.isPrimary) bc else bc.secondary()),speed,fluid,replace=false)
    }

    /** Freeze each curve once. The solver and the replicated geometry must use the same radii. */
    internal fun solveScene(level: Level, curves: List<BezierConnection>, speed: Float?, spec: SlideFluidSpec?,
                            entrances: Set<BlockPos> = emptySet(), replace: Boolean = true) {
        if (level === Minecraft.getInstance().level || speed?.isFinite()==false) return
        if (speed==null) { scene(level)?.let { publish(it,emptyList()) }; return }
        val k = scene(level) ?: beginScene(level)
        val fluid = spec ?: SlideFluidSpec(FluidStack(Fluids.WATER,1), FluidCategory.WATER)
        val degree = curves.flatMap { listOf(it.bePositions.first,it.bePositions.second) }.groupingBy { it }.eachCount()
        val edges = curves.mapNotNull { primary ->
            val a = primary.bePositions.first; val b = primary.bePositions.second
            val frames = SlideCurveGeometry.sampleFrames(level,primary,SlideCurveGeometry.radiusAt(level,a),SlideCurveGeometry.radiusAt(level,b))
            if (frames.size<2) return@mapNotNull null
            val cfg = (level.getBlockEntity(a) as? WaterslideAnchorBlockEntity)?.sectorConfigFor(b) ?: WaterslideSectorConfig.defaultConfig()
            FrozenEdge(SlideEdgeKey(k,a,b),frames,cfg,Vec3(.0,-32.0,.0),degree[a] == 1,degree[b] == 1)
        }.sortedWith(compareBy({ it.key.primaryStart },{ it.key.primaryEnd }))
        val generation = rev.toLong()+1
        val fields = if (speed==0f) edges.map { still(it,fluid,generation) } else {
            val nodes = HashMap<Long,MutableList<FrozenEdge>>()
            for (e in edges) for (node in listOf(e.key.primaryStart,e.key.primaryEnd)) nodes.getOrPut(node) { ArrayList() }.add(e)
            val seen = HashSet<FrozenEdge>(); val sources = ArrayList<FlowSource>()
            for (root in edges) {
                if (!seen.add(root)) continue
                val component = arrayListOf(root)
                var i=0
                while (i<component.size) {
                    val e=component[i++]
                    for (node in listOf(e.key.primaryStart,e.key.primaryEnd))
                        for (next in nodes.getValue(node)) if (seen.add(next)) component.add(next)
                }
                fun entry(e: FrozenEdge) = if (speed<0) e.key.primaryEnd else e.key.primaryStart
                val ids=component.flatMap { listOf(it.key.primaryStart,it.key.primaryEnd) }.distinct()
                val explicit=ids.filter { BlockPos.of(it) in entrances }
                val ends=ids.filter { nodes.getValue(it).size==1 }
                val loop=explicit.isEmpty() && ends.isEmpty()
                val starts=when {
                    loop -> listOf(entry(root))
                    explicit.isNotEmpty() -> explicit
                    else -> listOf(ends.minWith(compareBy({ id -> entry(nodes.getValue(id).single())!=id },{ id -> id })))
                }
                for (node in starts) sources += FlowSource(node,fluid,.2,initialSpeed=abs(speed.toDouble()),
                    target=if (loop) root.key else null)
            }
            SweptFlowSolver(edges,512.0,.01,.5,30.0).solve(sources,generation,generation,generation).map { f ->
                if (f.exits.isEmpty()) f else SlideSurfaceField(f.edge,f.length,f.generation,f.wetSpans,
                    f.geometryRev,f.sourceRev,f.junctions,f.exits.map { JetSweep.sceneFlight(level,it) })
            }
        }
        val other=if (replace) emptyList() else snapshots[k].orEmpty().values.filter { old -> edges.none { it.key==old.field.edge } }.map { it.data }
        publish(k,other+fields.mapIndexed { i,field -> ReplicatedEdge(field,edges[i].frames,edges[i].sectors) })
    }

    private fun still(edge: FrozenEdge,fluid: SlideFluidSpec,generation: Long): SlideSurfaceField {
        val sections = ArrayList<SurfaceCrossSection>()
        val runs = ArrayList<WetSpan>()
        fun flush() {
            if (sections.size > 1) runs += WetSpan(sections.first().s,sections.last().s,0,fluid,.0,fluxQ=.2,sections=sections)
            sections.clear()
        }
        val sampler = SurfaceProfileBuilder.SectionSampler(edge,0,.2,fluid.relativeViscosity)
        for (s in edge.arc) {
            val f = sampler.sample(s,.0,.0,sections.lastOrNull())
            if (f == null) flush() else sections.add(f)
        }
        flush()
        return SlideSurfaceField(edge.key,edge.length,generation,runs)
    }
    fun clearPonderField(level: Level, bc: BezierConnection) {
        val k = scene(level) ?: return
        val id = SlideEdgeKey(k,bc.bePositions.first,bc.bePositions.second)
        publish(k, snapshots[k].orEmpty().values.filter { it.field.edge != id }.map { it.data })
    }
    private fun sameGeometry(a: ReplicatedEdge, b: ReplicatedEdge): Boolean {
        if (a === b) return true
        val x = a.field; val y = b.field
        if (x.primaryDirection != y.primaryDirection ||
            x.length != y.length ||
            a.config?.startAngle != b.config?.startAngle || a.config?.sectors != b.config?.sectors || a.frames.size != b.frames.size) return false
        for (i in a.frames.indices) {
            val u = a.frames[i]; val v = b.frames[i]
            if (u.t != v.t || u.center != v.center || u.tangent != v.tangent || u.lateral != v.lateral || u.up != v.up || u.radius != v.radius || !u.profile.contentEquals(v.profile)) return false
        }
        return true
    }

    private fun sameBody(x: SlideSurfaceField, y: SlideSurfaceField): Boolean {
        if (x === y) return true
        if (x.wetSpans.size != y.wetSpans.size || x.junctions.size != y.junctions.size || x.exits.size != y.exits.size) return false
        for (i in x.wetSpans.indices) {
            val u = x.wetSpans[i]; val v = y.wetSpans[i]
            if (u.arc != v.arc || u.flowSign != v.flowSign || u.fluid != v.fluid || u.runId != v.runId || u.sourceId != v.sourceId ||
                u.avgSpeed != v.avgSpeed || u.minSpeed != v.minSpeed || u.maxSpeed != v.maxSpeed || u.fluxQ != v.fluxQ || u.sections != v.sections) return false
        }
        for (i in x.junctions.indices) {
            val u = x.junctions[i]; val v = y.junctions[i]
            if (u.anchor != v.anchor || u.runId != v.runId || u.frame != v.frame || u.section != v.section || u.fluidKey != v.fluidKey ||
                u.vertices != v.vertices || u.dTimeDs != v.dTimeDs || u.phase != v.phase) return false
        }
        for (i in x.exits.indices) {
            val u = x.exits[i]; val v = y.exits[i]
            if (u.s != v.s || u.runId != v.runId || u.fluid != v.fluid || (u.flight.size < 2) != (v.flight.size < 2)) return false
        }
        return true
    }

    // Only called after comparing all frames, runs and junctions.
    private fun sameRevision(x: SlideSurfaceField, y: SlideSurfaceField): Boolean {
        if (x === y) return true
        if (x.generation != y.generation || x.geometryRev != y.geometryRev || x.sourceRev != y.sourceRev) return false
        for (i in x.exits.indices) {
            val u = x.exits[i]; val v = y.exits[i]
            if (u.s != v.s || u.origin != v.origin || u.velocity != v.velocity || u.frame != v.frame || u.fluid != v.fluid || u.fluxQ != v.fluxQ ||
                u.runId != v.runId || !JetSweep.sameFlight(u,v)) return false
        }
        return true
    }

    /** Reuse frame and track data by input index. Ordered snapshots are common
     * when only a jet has changed. Reordering is valid and falls back to key lookup. */
    private fun buildCurves(k: FlowSpaceKey, entries: List<ReplicatedEdge>,
                       old: Map<SlideEdgeKey,CurveWater>): Map<SlideEdgeKey,CurveWater> {
        val curves = arrayOfNulls<CurveWater>(entries.size)
        val geometry = arrayOfNulls<FrozenEdge>(entries.size)
        val bodies = arrayOfNulls<Flow.Shape>(entries.size)
        val prior = old.values.iterator()
        var ordered = old.size == entries.size
        var flightOnly = ordered
        for ((i,data) in entries.withIndex()) {
            val field = data.field
            require(field.edge.space == k)
            val candidate = if (ordered) prior.next() else null
            if (candidate?.field?.edge != field.edge) ordered = false
            val previous = if (ordered) candidate else old[field.edge]
            // A speed or material edit can keep the tube and bounds, but must
            // reconnect tracks and invalidate the cached liquid mesh.
            val match = previous?.takeIf { sameGeometry(it.data,data) }
            curves[i] = match
            geometry[i] = match?.geometry ?: freeze(data)
            if (match != null && sameBody(match.field,field)) {
                bodies[i] = match.body
                if (match.field.geometryRev != field.geometryRev) flightOnly = false
            } else flightOnly = false
        }
        // A duplicate scene edge can mask a deletion. Wire pages are already unique.
        if (flightOnly && !ordered) {
            val seen = HashSet.newHashSet<SlideEdgeKey>(entries.size)
            flightOnly = entries.all { seen.add(it.field.edge) }
        }
        // Reconnect all tracks after a changed body or ring, since even one
        // upstream change can affect downstream prefixes and wall insets.
        val tracks = if (flightOnly) emptyMap() else {
            val spans = ArrayList<Flow.Span>(entries.size)
            for ((i,data) in entries.withIndex()) Flow.appendSpans(data,geometry[i],spans)
            Flow.connect(spans) { old[it]?.coordinates }
        }
        // Replace only invalidated candidates. A duplicate publication needs
        // neither a new map nor a new set of anchor stamps.
        var changed = !flightOnly
        for ((i,data) in entries.withIndex()) {
            val previous = curves[i]
            val body = if (flightOnly) checkNotNull(bodies[i]) else Flow.shape(tracks[data.field.edge].orEmpty(),bodies[i])
            if (previous != null && previous.body === body && sameRevision(previous.field,data.field)) continue
            curves[i] = CurveWater(data,geometry[i],body,previous)
            changed = true
        }
        if (!changed) return old
        val next = LinkedHashMap.newLinkedHashMap<SlideEdgeKey,CurveWater>(entries.size)
        for (candidate in curves) {
            val curve = checkNotNull(candidate)
            next[curve.field.edge] = curve
        }
        return next
    }

    internal fun publish(k: FlowSpaceKey, entries: List<ReplicatedEdge>) {
        if (k is FlowSpaceKey.World) { install(); require(epoch == null || k.epoch == epoch); epoch = k.epoch }
        if (entries.isEmpty()) {
            if (snapshots.remove(k) == null) return
            if (k is FlowSpaceKey.Contraption) carriers.remove(k.contraptionId)
            rev++
            return
        }
        val previous = snapshots[k]
        val old = previous.orEmpty()
        val next = buildCurves(k,entries,old)
        if (next === old) return
        // Keep zero reserved for missing anchors, including after an Int wrap.
        val version = if (rev == -1) 1 else rev+1
        val stamps = WaterAnchorVersions.update(previous?.versions,old,next,version) ?: return
        snapshots[k] = Curves(next,stamps)
        rev = version // geometry and endpoint versions are now visible in one snapshot
    }
    fun key(level: Level, space: SlideSpace): FlowSpaceKey? {
        if (level !== Minecraft.getInstance().level) return scene(level)
        val e = epoch ?: return null
        val d = level.dimension().location()
        return when (space) {
            SlideSpace.Main -> FlowSpaceKey.Main(e,d)
            is SlideSpace.SubLevel -> FlowSpaceKey.SubLevel(e,d,space.id)
            is SlideSpace.Contraption -> (level.getEntity(space.entityId) as? AbstractContraptionEntity)?.let { FlowSpaceKey.Contraption(e,d,it.uuid) }
        }
    }
    fun versionAt(space: FlowSpaceKey?, pos: BlockPos): Int {
        val curves = snapshots[space ?: return 0] ?: return 0
        return curves.versions[pos.asLong()]
    }
    fun versionAt(level: Level, pos: BlockPos) = versionAt(key(level, SlideSpace.ofLevelAndSub(level,pos)),pos)
    @JvmStatic fun version() = rev
    @JvmStatic fun resultFor(level: Level, space: SlideSpace, bc: BezierConnection) = fieldFor(level,space,bc.bePositions.first,bc.bePositions.second)
    @JvmStatic fun resultFor(level: Level, bc: BezierConnection) = resultFor(level,SlideSpace.ofLevelAndSub(level,bc.bePositions.first),bc)
    fun fieldFor(level: Level, space: SlideSpace, a: BlockPos, b: BlockPos): CurveWater? {
        val k = key(level,space) ?: return null
        return snapshots[k]?.get(SlideEdgeKey(k,a,b))
    }
    fun record(edge: SlideEdgeKey) = snapshots[edge.space]?.get(edge)
    fun forEachVisibleEdge(visit: (SlideEdgeKey) -> Unit) = forEachVisibleCurve(false) { visit(it.field.edge) }

    internal fun forEachVisibleCurve(jetsOnly: Boolean, visit: (CurveWater) -> Unit) {
        val level = Minecraft.getInstance().level ?: return
        for ((k,m) in snapshots) {
            if (k !is FlowSpaceKey.World || k.dimension != level.dimension().location() || k.epoch != epoch) continue
            val curves = if (jetsOnly) m.jets else m.wet
            if (curves.isEmpty()) continue
            if (k is FlowSpaceKey.Contraption && carrier(k) == null || k is FlowSpaceKey.SubLevel && sub(k) == null) continue
            for (c in curves) if (c.exists) visit(c)
        }
    }
    private fun sub(k: FlowSpaceKey.SubLevel): ClientSubLevel? {
        val level = Minecraft.getInstance().level ?: return null
        return SubLevelContainer.getContainer(level)?.getSubLevel(k.uuid) as? ClientSubLevel
    }
    private fun carrier(k: FlowSpaceKey.Contraption): AbstractContraptionEntity? {
        val level = Minecraft.getInstance().level ?: return null
        carriers[k.contraptionId]?.get()?.let { if (!it.isRemoved && it.level() === level && it.uuid == k.contraptionId) return it }
        val found = level.entitiesForRendering().firstOrNull { it.uuid == k.contraptionId && !it.isRemoved } as? AbstractContraptionEntity ?: return null
        carriers[k.contraptionId] = WeakReference(found)
        return found
    }
    fun toWorldPosition(space: FlowSpaceKey, localPoint: Vec3): Vec3? = when (space) {
        is FlowSpaceKey.Main -> localPoint
        is FlowSpaceKey.Ponder -> null
        is FlowSpaceKey.Contraption -> carrier(space)?.toGlobalVector(localPoint,1f)
        is FlowSpaceKey.SubLevel -> sub(space)?.let { JOMLConversion.toMojang(it.logicalPose().transformPosition(JOMLConversion.toJOML(localPoint),Vector3d())) }
    }
    fun toWorldDirection(space: FlowSpaceKey, localVector: Vec3): Vec3? = when (space) {
        is FlowSpaceKey.Main -> localVector
        is FlowSpaceKey.Ponder -> null
        is FlowSpaceKey.Contraption -> carrier(space)?.let { it.toGlobalVector(localVector,1f).subtract(it.toGlobalVector(Vec3.ZERO,1f)) }
        is FlowSpaceKey.SubLevel -> sub(space)?.let { JOMLConversion.toMojang(it.logicalPose().transformNormal(JOMLConversion.toJOML(localVector),Vector3d())) }
    }
    fun carrierVelocity(space: FlowSpaceKey, localPoint: Vec3): Vec3? = when (space) {
        is FlowSpaceKey.Main -> Vec3.ZERO
        is FlowSpaceKey.Ponder -> null
        is FlowSpaceKey.Contraption -> carrier(space)?.let { it.toGlobalVector(localPoint,1f).subtract(it.toGlobalVector(localPoint,0f)).scale(20.0) }
        is FlowSpaceKey.SubLevel -> sub(space)?.let { Sable.HELPER.getVelocity(it.getLevel(),it,localPoint) }
    }
    fun intersectsWateredTubeBox(level: Level, box: AABB, space: SlideSpace = SlideSpace.Main): Boolean {
        val k = key(level,space) ?: return false
        for (c in snapshots[k]?.wet ?: return false) {
            if (c.bounds?.intersects(box) != true) continue
            val edge = c.geometry ?: continue
            WetCoverage.clip(edge.arc,c.field.wetSpans,{it.s0},{it.s1}) { i,run,lo,hi ->
                val a = if (lo == edge.arc[i]) edge.frames[i] else edge.frame(lo)
                val b = if (hi == edge.arc[i+1]) edge.frames[i+1] else edge.frame(hi)
                if (WaterBounds.overlaps(box,a.center,b.center,sweptWallRadius(a,b))) {
                    val mid = SurfaceProfileBuilder.surface(edge,c.field,(lo+hi)*.5,.5)
                    if (mid != null && mid.runId == run.runId && AABB(mid.surface,mid.bottom).minmax(AABB(mid.leftEdge,mid.rightEdge)).inflate((hi-lo)*.5+.05).intersects(box)) return true
                }
            }
        }
        return false
    }
    fun intersectsStreamBox(level: Level, box: AABB, radius: Double): Boolean {
        if (level !== Minecraft.getInstance().level) return false
        for ((key,curves) in snapshots) {
            if (key !is FlowSpaceKey.World || key.dimension != level.dimension().location() || key.epoch != epoch) continue
            for (c in curves.jets) {
                if (!WaterBounds.overlaps(box,c.jetBounds ?: continue,radius)) continue
                for (x in c.field.exits) for (i in 1 until x.flight.size) {
                    if (WaterBounds.overlaps(box,x.flight[i-1].position,x.flight[i].position,radius)) return true
                }
            }
        }
        return false
    }
    @JvmStatic fun debugPolylines() = debug
    @JvmStatic fun applyDebugTrajectories(polylines: List<List<Vec3>>) { debug = polylines }
    @JvmStatic fun clearDebugTrajectories() { debug = emptyList() }
    internal fun clearWorld() {
        snapshots.keys.removeIf { it is FlowSpaceKey.World }
        carriers.clear(); epoch = null; rev++; clearDebugTrajectories()
    }
    @JvmStatic fun clear() { FlowReceiver.clear(); clearWorld(); handle?.close(); handle = null }
}
