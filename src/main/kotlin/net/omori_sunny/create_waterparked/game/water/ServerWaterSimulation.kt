package net.omori_sunny.create_waterparked.game.water

import com.simibubi.create.content.contraptions.AbstractContraptionEntity
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.network.PacketDistributor
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.compat.ragdoll.RagdollSlideCompat
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.parkwork.ParkworkFlow
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.game.SlideAnchorIndex
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.flow.solver.*
import net.omori_sunny.create_waterparked.game.fluids.FluidTraits
import net.omori_sunny.create_waterparked.game.fluids.SlideFluidImmersion
import net.omori_sunny.create_waterparked.game.physics.*
import net.omori_sunny.create_waterparked.network.WaterslideDebugTrajectoryPayload
import net.omori_sunny.create_waterparked.network.flow.FlowNetwork
import java.util.UUID
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.*

/** Main-thread snapshot/commit. No Minecraft object, capability or registry is queried by a solve job. */
object ServerWaterSimulation : SlideFlowReadView {
    // Compatibility records for pre-v11 Ponder and diagnostics. Never used to infer wetness.
    data class WaterSegment(val arc: Float, val speed: Float)
    data class ExitInfo(val pos: Vec3, val vel: Vec3)
    data class CurveField(val segments: List<WaterSegment>, val exit: ExitInfo?)

    private val epochs = AtomicLong(System.currentTimeMillis())
    private var owner: MinecraftServer? = null
    private var epoch = 0L
    private var installed: AutoCloseable? = null
    private var revision = 0L
    private val debug = HashSet<UUID>()
    private val jobs = HashMap<FlowSpaceKey.World, Job>()
    private val inputs = HashMap<FlowSpaceKey.World, Input>()
    private val dirty = HashSet<String>()
    private val unsent = HashSet<FlowSpaceKey.World>()
    private val drained = HashMap<ResourceLocation,Long>()
    private val retry = HashMap<FlowSpaceKey.World,Long>()
    private val executor = Executors.newSingleThreadExecutor { Thread(it,"Waterparked surface solver").apply { isDaemon = true } }
    @Volatile private var published = emptyMap<FlowSpaceKey.World, Snapshot>()
    private data class Snapshot(val input: Input, val values: Map<SlideEdgeKey,SlideSurfaceField>,val contacts: ContactIndex,
                                val jets: JetIndex) {
        val geometry get() = input.geometry
    }
    private data class Job(val input: Input, val task: Future<List<SlideSurfaceField>>, val started: Long)
    private data class Input(val geometry: Map<SlideEdgeKey,FrozenEdge>,val sources: List<FlowSource>,val geometryRev: Long,
                             val sourceRev: Long,val signature: Long, val settings: Settings, val gravity: Vec3,
                             val incoming: List<FlowSource> = emptyList()) {
        fun solve(gen: Long): List<SlideSurfaceField> =
            SweptFlowSolver(geometry.values.toList(),settings.distance,settings.friction,settings.segment,settings.limit)
                .solve(sources + incoming,gen,geometryRev,sourceRev)
    }
    private data class Settings(val distance: Double = ModConfig.waterSimMaxBlocks(),
        val friction: Double = ModConfig.slideWaterFriction(),val segment: Double = ModConfig.waterSegmentLength().toDouble(),
        val limit: Double = ModConfig.flowTargetSpeedLimit(),val q: Double = ModConfig.waterDrainRate().let { if (it > 0) it/1000 else .05 },
        val multi: Boolean = ModConfig.multiFluidSlides())

    fun clear() {
        installed?.close(); installed = null
        jobs.values.forEach { it.task.cancel(true) }; jobs.clear(); retry.clear(); inputs.clear()
        published = emptyMap(); unsent.clear(); debug.clear(); dirty.clear(); drained.clear()
        SlideAnchorIndex.clear(); ContraptionSlideSpaces.invalidate(); ContraptionSlideSpaces.invalidatePose()
        SlideFluidImmersion.clear(); owner = null
    }
    fun epochFor(level: ServerLevel): Long {
        if (owner !== level.server) {
            if (owner != null) clear()
            owner = level.server
            epoch = epochs.incrementAndGet()
            installed = ServerFlowViews.register(this)
        }
        return epoch
    }
    fun spaceKey(access: SlideSpaceAccess): FlowSpaceKey.World {
        val epoch = epochFor(access.level)
        val dim = access.level.dimension().location()
        return when (val space = access.space) {
            SlideSpace.Main -> FlowSpaceKey.Main(epoch,dim)
            is SlideSpace.SubLevel -> FlowSpaceKey.SubLevel(epoch,dim,space.id)
            is SlideSpace.Contraption -> FlowSpaceKey.Contraption(epoch,dim,(access as ContraptionSlideSpaceAccess).entity.uuid)
        }
    }
    fun fields(level: ServerLevel) = published.filterKeys { it.dimension == level.dimension().location() && it.epoch == epochFor(level) }
        .values.flatMap { it.values.values }

    // A wet rebuild withdraws its published field before the job completes. Only
    // signal a short wait; never launch off this data or expose it as a live field.
    private fun pendingInput(key: FlowSpaceKey.World, now: Long): Input? {
        if (key in published) return null
        val job = jobs[key] ?: return null
        return job.input.takeIf { it === inputs[key] && !job.task.isCancelled && now - job.started in 0..10L }
    }

    internal fun pendingEdge(edge: SlideEdgeKey, now: Long, geometryRev: Long): Boolean {
        val input = pendingInput(edge.space as? FlowSpaceKey.World ?: return false, now) ?: return false
        return input.geometryRev == geometryRev && input.geometry[edge]?.key?.primaryDirection == edge.primaryDirection
    }

    // Once per space per Post: only enough information to keep sampling nearby decks.
    internal fun visitPendingMouths(access: SlideSpaceAccess, visit: (Vec3, Vec3, Double) -> Unit) {
        val input = pendingInput(spaceKey(access), access.level.gameTime) ?: return
        for (shape in input.geometry.values) {
            if (shape.openStart) with(shape.frames.first()) { visit(center, tangent, (radius * maxMultiplier).toDouble()) }
            if (shape.openEnd) with(shape.frames.last()) { visit(center, tangent.reverse(), (radius * maxMultiplier).toDouble()) }
        }
    }

    internal fun pendingMouth(access: SlideSpaceAccess, crosses: (SlideCurveGeometry.Frame, Boolean) -> Boolean): Boolean {
        val input = pendingInput(spaceKey(access), access.level.gameTime) ?: return false
        for ((edge, shape) in input.geometry) {
            fun matches(first: Boolean): Boolean {
                val frame = if (first) shape.frames.first() else shape.frames.last()
                if (!crosses(frame.copy(profile = frame.profile?.copyOf()), first)) return false
                val a = BlockPos.of(if (first) edge.primaryStart else edge.primaryEnd)
                val b = BlockPos.of(if (first) edge.primaryEnd else edge.primaryStart)
                val lip = access.getBlockEntity(a) as? WaterslideAnchorBlockEntity ?: return false
                val peer = access.getBlockEntity(b) as? WaterslideAnchorBlockEntity ?: return false
                return lip.legCount() == 1 && b in lip.anchorPeerCurvesView && a in peer.anchorPeerCurvesView
            }
            if (shape.openStart && matches(true) || shape.openEnd && matches(false)) return true
        }
        return false
    }

    override fun field(edge: SlideEdgeKey) = published[edge.space as? FlowSpaceKey.World]?.values?.get(edge)
    override fun surface(field: SlideSurfaceField,s: Double,lateral01: Double): SurfaceSample? {
        val snap = published[field.edge.space as? FlowSpaceKey.World] ?: return null
        if (snap.values[field.edge] !== field) return null
        val edge = snap.geometry[field.edge] ?: return null
        return SurfaceProfileBuilder.surface(edge,field,s,lateral01)
    }
    private fun frozen(edge: SlideEdgeKey) = published[edge.space as? FlowSpaceKey.World]?.geometry?.get(edge)
    fun frames(edge: SlideEdgeKey): List<SlideCurveGeometry.Frame> = frozen(edge)?.frames?.map { it.copy(profile=it.profile?.copyOf()) }.orEmpty()
    fun sectors(edge: SlideEdgeKey): WaterslideSectorConfig? = frozen(edge)?.sectors?.copyOf()
    fun arcAt(edge: SlideEdgeKey,t: Float): Double? = frozen(edge)?.arcAt(t)
    fun field(access: SlideSpaceAccess,a: BlockPos,b: BlockPos): CurveField? {
        val value = field(SlideEdgeKey(spaceKey(access),a,b)) ?: return null
        return CurveField(value.wetSpans.flatMap { r -> r.sections.map { WaterSegment(it.s.toFloat(),(r.flowSign*it.speed).toFloat()) } },
            value.exits.firstOrNull()?.let { ExitInfo(it.origin,it.velocity) })
    }
    fun field(level: Level,a: BlockPos,b: BlockPos): CurveField? {
        if (level !is ServerLevel) return null
        val access = accesses(level).firstOrNull { it.space == SlideSpace.ofLevelAndSub(level,a) } ?: return null
        return field(access,a,b)
    }
    fun markSpaceDirty(level: Level,space: SlideSpace) { if (level is ServerLevel) dirty.add(space.cacheKey(level)) }
    fun markDirty(level: Level) = markSpaceDirty(level,SlideSpace.Main)
    fun resync(level: Level) { if (level is ServerLevel) accesses(level).forEach { markSpaceDirty(level,it.space) } }
    fun refresh(level: ServerLevel) { resync(level); tickAll(level) }
    fun setDebug(player: ServerPlayer,enable: Boolean) {
        if (enable) { debug.add(player.uuid); sendDebug(player) } else debug.remove(player.uuid)
    }
    private fun sendDebug(player: ServerPlayer) {
        val lines = fields(player.serverLevel()).flatMap { it.exits }.take(64).map { it.flight.map(JetPoint::position) }
        PacketDistributor.sendToPlayer(player,WaterslideDebugTrajectoryPayload(lines))
    }
    fun resendTo(level: ServerLevel,player: ServerPlayer? = null) {
        for ((key,snap) in published) if (key.dimension == level.dimension().location()) {
            if (player != null) FlowNetwork.sendFull(player,key,snap.values.values) else broadcast(level,key,snap.values.values)
        }
    }
    private fun broadcast(level: ServerLevel,key: FlowSpaceKey.World,fields: Collection<SlideSurfaceField>) {
        try {
            FlowNetwork.broadcast(level,key,fields)
            unsent.remove(key)
        } catch (e: Exception) {
            if (unsent.add(key)) CreateWaterparked.LOGGER.error("Flow send failed: {}",key,e)
        }
    }
    internal fun accesses(level: ServerLevel): List<SlideSpaceAccess> = buildList {
        add(MainSlideSpaceAccess(level))
        SubLevelContainer.getContainer(level)?.allSubLevels?.forEach {
            if (it is ServerSubLevel && !RagdollSlideCompat.isRagdollPartSubLevel(it)) add(SubSlideSpaceAccess(level, it))
        }
        for (id in ContraptionSlideSpaces.carriersIn(level)) {
            val cp = level.getEntity(id) as? AbstractContraptionEntity ?: continue
            if (!cp.isRemoved) add(ContraptionSlideSpaceAccess(level,cp))
        }
    }

    /** Structural signature excludes quantity. A missing peer is unknown, never an inferred free lip. */
    private fun capture(access: SlideSpaceAccess,key: FlowSpaceKey.World,old: Input?,settings: Settings): Input {
        val level = access.level
        val gravity = access.localGravity()
        val sources = ArrayList<FlowSource>()
        val anchors = LinkedHashMap<BlockPos,WaterslideAnchorBlockEntity>()
        var hash = 1125899906842597L
        fun add(x: Any?) { hash = hash * 31 + (x?.hashCode() ?: 0) }
        for (pos in ContraptionSlideSpaces.anchorPositions(access).sortedBy { it.asLong() }) {
            if (access !is ContraptionSlideSpaceAccess && !level.hasChunkAt(pos)) continue
            val be = access.getBlockEntity(pos) as? WaterslideAnchorBlockEntity ?: continue
            anchors[pos] = be
            add(pos.asLong()); add(be.radius); add(be.openEndExtensionBlocks); add(be.legCount())
            for ((peer,bc) in be.anchorPeerCurvesView) {
                add(peer); add(bc.isPrimary); add(bc.starts.first); add(bc.starts.second); add(bc.axes.first); add(bc.axes.second)
                add(bc.normals.first); add(bc.normals.second); add(bc.smoothing?.first); add(bc.smoothing?.second)
                add(be.curveProfileFor(peer)?.signature()); add(be.sectorConfigFor(peer)?.sectors); add(be.sectorConfigFor(peer)?.startAngle)
            }
            if (be.hasWater()) {
                val fluid = FluidTraits.resolve(be.slideFluid())
                if (settings.multi || fluid.category == FluidCategory.WATER)
                    sources.add(FlowSource(pos.asLong(),fluid,settings.q,pos.asLong() xor (key.hashCode().toLong() shl 32)))
            }
        }
        val unchanged = old != null && hash == old.signature
        val rotated = old != null && gravity.distanceToSqr(old.gravity) > .0001
        if (unchanged && !rotated && old!!.sources == sources && old.settings == settings) return old
        val geometry = if (unchanged && !rotated) old!!.geometry else {
            val edges = LinkedHashMap<SlideEdgeKey,FrozenEdge>()
            for (be in anchors.values) for (raw in be.anchorPeerCurvesView.values) {
                val bc = if (raw.isPrimary) raw else raw.secondary()
                if (!WaterslideTrackMaterials.isWaterslide(bc)) continue
                val a = bc.bePositions.first; val b = bc.bePositions.second
                if (a == b) continue
                val edge = SlideEdgeKey(key,a,b)
                if (edge in edges || !raw.isPrimary && anchors[a]?.anchorPeerCurvesView?.containsKey(b) == true) continue
                val first = anchors[a]; val last = anchors[b]
                val frames = SlideCurveGeometry.sampleFrames(access,bc,first?.radius ?: last?.radius ?: continue,
                    last?.radius ?: first?.radius ?: continue,.5)
                if (frames.size < 2 || frames.any { it.tangent.lengthSqr() < .9 || it.up.lengthSqr() < .9 }) continue
                val config = first?.sectorConfigFor(b) ?: last?.sectorConfigFor(a) ?: WaterslideSectorConfig.defaultConfig()
                edges[edge] = FrozenEdge(edge,frames,config,gravity,first?.legCount()==1,last?.legCount()==1)
            }
            edges
        }
        return Input(geometry,sources,if (unchanged) old!!.geometryRev else ++revision,
            if (old?.sources == sources) old.sourceRev else ++revision,hash,settings,gravity,old?.incoming.orEmpty())
    }

    /** Transfer only a measured jet crossing, never the storage behind its source. */
    private fun incoming(live: Map<FlowSpaceKey.World,SlideSpaceAccess>, captured: Map<FlowSpaceKey.World,Input>): Map<FlowSpaceKey.World,List<FlowSource>> {
        val out = HashMap<FlowSpaceKey.World,MutableList<FlowSource>>()
        val active = captured.values.flatMap { it.sources }.associateBy { it.id }
        for ((k,snap) in published) {
            if (captured[k]?.geometryRev != snap.input.geometryRev) continue
            for (field in snap.values.values) for (jet in field.exits) {
                if (active[jet.runId]?.fluid?.key != jet.fluid.key) continue
                val target = jet.target ?: continue
                val key = target.space as? FlowSpaceKey.World ?: continue
                val access = live[key] ?: continue
                val edge = captured[key]?.geometry?.get(target) ?: continue
                val impact = jet.flight.lastOrNull() ?: continue
                val src = snap.input.sources.firstOrNull { it.id == jet.runId } ?:
                    snap.input.incoming.firstOrNull { it.id == jet.runId } ?: continue
                if (target in src.visited || src.visited.size >= 12) continue
                val pos = access.worldToLocal(impact.position)
                val first = edge.openStart && (!edge.openEnd || pos.distanceToSqr(edge.frames.first().center) <= pos.distanceToSqr(edge.frames.last().center))
                if (!first && !edge.openEnd) continue
                val f = if (first) edge.frames.first() else edge.frames.last()
                val velocity = access.localVector(impact.position,impact.velocity.subtract(access.worldVelocityAt(pos)))
                val speed = velocity.dot(f.tangent)*(if (first) 1.0 else -1.0)
                if (speed <= .01 || kotlin.math.abs(pos.subtract(f.center).dot(f.tangent)) > .1) continue
                val distance = src.distance+field.length+impact.distance
                if (distance >= snap.input.settings.distance) continue
                val elapsed = field.wetSpans.firstOrNull { it.runId == jet.runId && it.arc.contains(jet.s,true) }
                    ?.let { SurfaceProfileBuilder.interpolate(it,jet.s)?.travelTime } ?: continue
                val list = out.getOrPut(key) { ArrayList() }
                if (list.any { it.id == jet.runId && it.target == target }) continue
                list.add(FlowSource(if (first) target.primaryStart else target.primaryEnd,jet.fluid,jet.fluxQ,
                    jet.runId,speed,target,distance,elapsed+impact.time,src.visited+jet.edge+target))
            }
        }
        return out
    }

    fun tickAll(level: ServerLevel) {
        val dim = level.dimension().location()
        val now = level.gameTime
        val live = accesses(level).associateBy(::spaceKey)
        if (drained.put(dim,now) != now) for (a in live.values) if (a is ContraptionSlideSpaceAccess)
            ContraptionSlideSpaces.drain(level,a.entity)
        val removed = inputs.keys.filter { it.dimension == dim && it !in live }
        for (key in removed) {
            jobs.remove(key)?.task?.cancel(true); inputs.remove(key); retry.remove(key)
            published = published - key
            broadcast(level,key,emptyList())
        }
        if (now%20L == 0L) for (key in unsent.toList()) if (key.dimension == dim)
            broadcast(level,key,published[key]?.values?.values.orEmpty())
        val settings = Settings()
        val captures = live.mapValues { (key,access) ->
            val old = inputs[key]
            val force = dirty.remove(access.space.cacheKey(level))
            val audit = force || old == null || old.settings != settings || now%10L == 0L || access is ContraptionSlideSpaceAccess ||
                old.gravity.distanceToSqr(access.localGravity()) > .0001
            if (audit) capture(access,key,old,settings) else old!!
        }
        val arrivals = incoming(live,captures)
        var changed = false
        for ((key,access) in live) {
            val old = inputs[key]
            val captured = captures.getValue(key)
            val transfer = arrivals[key].orEmpty()
            val input = if (captured.incoming == transfer) captured else captured.copy(incoming=transfer,sourceRev=++revision)
            if (old !== input) {
                inputs[key] = input
                // Keep the emitter alive when adding a receiver in the same space. Otherwise the
                // next tick loses its only evidence of the jet and cancels the pending solve.
                if (old?.geometryRev != input.geometryRev || old?.sources != input.sources ||
                    old.incoming.any { previous -> input.incoming.none {
                        it.id == previous.id && it.target == previous.target && it.fluid.key == previous.fluid.key
                    } }) {
                    jobs.remove(key)?.task?.cancel(true)
                    if (key in published) published = published-key
                }
            }
            val job = jobs[key]
            if (job != null && job.task.isDone) {
                jobs.remove(key)
                try {
                    val result = job.task.get()
                    if (input === job.input || input.geometryRev == job.input.geometryRev && input.settings == job.input.settings) {
                        commit(level,live,access,key,job.input,result)
                        changed = true
                        retry.remove(key)
                    }
                } catch (e: Exception) {
                    retry[key] = now + 20
                    CreateWaterparked.LOGGER.error("Slide flow failed for {}",key,e)
                }
            } else if (job != null && now-job.started > 200) {
                job.task.cancel(true); jobs.remove(key); retry[key] = now+2
            }
            if (key in jobs || now < (retry[key] ?: 0)) continue
            val current = published[key]
            if (current?.input === input) {
                if (now % (if (live.size > 1) 4L else 40L) == 0L && current.values.values.any { it.exits.isNotEmpty() })
                    commit(level,live,access,key,input,current.values.values.toList(),current)
                continue
            }
            val gen = ++revision
            if ((input.sources.isEmpty() && input.incoming.isEmpty()) || input.geometry.isEmpty()) {
                commit(level,live,access,key,input,input.solve(gen)); changed = true
            } else jobs[key] = Job(input, executor.submit(Callable { input.solve(gen) }),now)
        }
        if (changed) for (player in level.players()) if (player.uuid in debug) sendDebug(player)
    }

    private fun commit(level: ServerLevel,live: Map<FlowSpaceKey.World,SlideSpaceAccess>,access: SlideSpaceAccess,
                       key: FlowSpaceKey.World,input: Input,result: List<SlideSurfaceField>,reuse: Snapshot? = null) {
        val values = result.map { field ->
            if (field.exits.isEmpty()) field else SlideSurfaceField(field.edge,field.length,field.generation,field.wetSpans,
                field.geometryRev,field.sourceRev,field.junctions,field.exits.map { exit ->
                    JetSweep.flight(level,access,exit,live.mapValues { inputs[it.key]?.geometry?.values.orEmpty() to it.value })
                })
        }.associateBy { it.edge }
        if (reuse != null && values.all { (edge,field) ->
            val old = reuse.values.getValue(edge)
            old.exits.indices.all { i -> val x = old.exits[i]; val y = field.exits[i]
                x.target == y.target && x.impact == y.impact && x.flight == y.flight }
        }) return
        published = published + (key to Snapshot(input,values,reuse?.contacts ?: ContactIndex(input.geometry,values),
            JetIndex(values.values,input.geometry,access)))
        broadcast(level,key,values.values)
    }

    internal fun contact(access: SlideSpaceAccess,point: Vec3,radius: Double): FilmContact? =
        published[spaceKey(access)]?.contacts?.at(point,radius)
    internal fun nearby(access: SlideSpaceAccess,consume: (net.minecraft.world.phys.AABB) -> Unit) {
        val snap = published[spaceKey(access)] ?: return
        snap.contacts.nearby(access,consume); snap.jets.nearby(consume)
    }
    internal fun jetFluid(access: SlideSpaceAccess,p: Vec3,r: Double) = published[spaceKey(access)]?.jets?.at(p,r)
    internal fun wallBlocks(access: SlideSpaceAccess,from: Vec3,to: Vec3): Boolean =
        inputs[spaceKey(access)]?.geometry?.values?.any { SupportGeometry.wallBlocks(it,from,to) } == true
    fun waterVelocityAt(level: ServerLevel,pos: Vec3): Vec3? {
        for (access in accesses(level)) {
            val hit = contact(access,access.worldToLocal(pos),.05) ?: continue
            return access.worldVector(hit.point,hit.tangent.scale(hit.speed)).add(access.worldVelocityAt(hit.point))
        }
        return null
    }

    /** Forward actually-drained source water to any flume basins caught under its terminal slide jets. */
    fun deliverDrainedWaterToFlumes(level: ServerLevel, sourcePos: BlockPos, drained: Int) {
        if (drained <= 0) return
        val dim = level.dimension().location()
        val targets = ArrayList<BlockPos>()
        for ((key, snap) in published) {
            if (key.dimension != dim) continue
            val runId = sourcePos.asLong() xor (key.hashCode().toLong() shl 32)
            for (field in snap.values.values) for (jet in field.exits) {
                if (jet.runId != runId || jet.target != null || jet.fluid.category != FluidCategory.WATER) continue
                if (jet.impact != JetImpact.WALL) continue
                val end = jet.flight.lastOrNull()?.position ?: continue
                val direct = BlockPos.containing(end)
                val below = BlockPos.containing(end.x, end.y - 0.05, end.z)
                targets += if (direct == below) direct else below
            }
        }
        if (targets.isEmpty()) return
        val share = drained / targets.size
        var extra = drained % targets.size
        for (pos in targets) {
            val give = share + if (extra > 0) { extra--; 1 } else 0
            if (give <= 0) continue
            if (ParkworkFlow.collectFlume(level, pos, give) == 0) {
                ParkworkFlow.collectFlume(level, pos.above(), give)
            }
        }
    }
}
