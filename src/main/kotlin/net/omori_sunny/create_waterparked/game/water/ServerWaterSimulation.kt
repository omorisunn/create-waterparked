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
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.game.SlideAnchorIndex
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.flow.solver.*
import net.omori_sunny.create_waterparked.game.fluids.FluidTraits
import net.omori_sunny.create_waterparked.game.fluids.ImmersionSpace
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
    private val dirty = HashMap<ResourceLocation, MutableSet<SlideSpace>>()
    private val unsent = HashSet<FlowSpaceKey.World>()
    private val drained = HashMap<ResourceLocation,Long>()
    private val retry = HashMap<FlowSpaceKey.World,Long>()
    private val executor = Executors.newSingleThreadExecutor { Thread(it,"Waterparked surface solver").apply { isDaemon = true } }
    @Volatile private var published = emptyMap<FlowSpaceKey.World, Snapshot>()
    // Main-thread iteration views. Publishing in one dimension leaves the others untouched.
    private val dimensionFields = HashMap<ResourceLocation,List<SlideSurfaceField>>()
    private val runoff = HashMap<ResourceLocation,Long2ObjectOpenHashMap<SlideRunoff>>()
    private fun publish(key: FlowSpaceKey.World, snapshot: Snapshot?) {
        published = if (snapshot == null) published - key else published + (key to snapshot)
        dimensionFields.remove(key.dimension)
        runoff.remove(key.dimension)
    }

    private class Snapshot(val input: Input, val values: Map<SlideEdgeKey,SlideSurfaceField>,val contacts: ContactIndex,
                                val jets: JetIndex) {
        val geometry get() = input.geometry
        val emitting = values.values.filter { it.exits.isNotEmpty() }
        val transfers = ArrayList<Transfer>()

        init {
            // Preserve source priority when the same run has already crossed another mouth.
            val sources = HashMap<Long,FlowSource>()
            if (emitting.any { f -> f.exits.any { it.target != null } }) {
                for (source in input.sources) sources.putIfAbsent(source.id,source)
                for (source in input.incoming) sources.putIfAbsent(source.id,source)
            }
            for (field in emitting) for (jet in field.exits) {
                val impact = jet.flight.lastOrNull() ?: continue
                val target = jet.target ?: continue
                val src = sources[jet.runId] ?: continue
                if (target in src.visited || src.visited.size >= 12) continue
                val distance = src.distance+field.length+impact.distance
                if (distance >= input.settings.distance) continue
                val run = field.wetSpans.firstOrNull { it.runId == jet.runId && it.arc.contains(jet.s,true) } ?: continue
                val time = SurfaceProfileBuilder.interpolate(run,jet.s)?.travelTime ?: continue
                transfers.add(Transfer(jet,target,impact,distance,time+impact.time,src.visited+jet.edge+target))
            }
        }
    }
    private class Transfer(val jet: JetExitInfo,val target: SlideEdgeKey,val impact: JetPoint,
                           val distance: Double,val elapsed: Double,val visited: Set<SlideEdgeKey>)
    private class Layout(val edges: Map<SlideEdgeKey,FrozenEdge>) {
        // Only server-thread flight sweeps need the index. Source changes reuse the layout.
        val mouths by lazy(LazyThreadSafetyMode.NONE) { JetSweep.MouthIndex(edges.values) }
    }
    private data class Job(val input: Input, val task: Future<List<SlideSurfaceField>>, val started: Long)
    private data class Input(val layout: Layout,val sources: List<FlowSource>,val geometryRev: Long,
                             val sourceRev: Long,val signature: Long, val settings: Settings, val gravity: Vec3,
                             val incoming: List<FlowSource> = emptyList()) {
        val geometry get() = layout.edges
        fun solve(gen: Long): List<SlideSurfaceField> =
            SweptFlowSolver(geometry.values.toList(),settings.distance,settings.friction,settings.segment,settings.limit)
                .solve(sources + incoming,gen,geometryRev,sourceRev)
    }
    private data class Settings(val distance: Double = ModConfig.waterSimMaxBlocks(),
        val friction: Double = ModConfig.slideWaterFriction(),val segment: Double = ModConfig.waterSegmentLength().toDouble(),
        val limit: Double = ModConfig.flowTargetSpeedLimit(),val q: Double = ModConfig.waterDrainRate().let { if (it > 0) it/1000 else .05 },
        val multi: Boolean = ModConfig.multiFluidSlides())

    internal fun unload(level: ServerLevel) {
        if (owner !== level.server) return
        val dim = level.dimension().location()
        jobs.entries.removeIf { (key, job) ->
            if (key.dimension != dim) return@removeIf false
            job.task.cancel(true)
            true
        }
        inputs.keys.removeIf { it.dimension == dim }
        retry.keys.removeIf { it.dimension == dim }
        unsent.removeIf { it.dimension == dim }
        if (published.keys.any { it.dimension == dim }) {
            published = published.filterKeys { it.dimension != dim }
        }
        dimensionFields.remove(dim)
        runoff.remove(dim)
        drained.remove(dim)
        dirty.remove(dim)
    }

    fun clear() {
        installed?.close(); installed = null
        jobs.values.forEach { it.task.cancel(true) }; jobs.clear(); retry.clear(); inputs.clear()
        published = emptyMap(); dimensionFields.clear(); runoff.clear(); unsent.clear(); debug.clear(); dirty.clear(); drained.clear()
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
    fun fields(level: ServerLevel): List<SlideSurfaceField> {
        val session = epochFor(level)
        val dim = level.dimension().location()
        return dimensionFields.getOrPut(dim) {
            buildList {
                for ((key,snap) in published) if (key.dimension == dim && key.epoch == session) addAll(snap.values.values)
            }
        }
    }

    internal fun fields(space: FlowSpaceKey.World) = published[space]?.values?.values.orEmpty()

    // A wet rebuild withdraws its published field before the job completes. Only
    // signal a short wait; never launch off this data or expose it as a live field.
    private fun pendingInput(key: FlowSpaceKey.World, now: Long): Input? {
        if (key in published) return null
        val job = jobs[key] ?: return null
        return job.input.takeIf { it === inputs[key] && !job.task.isCancelled && now - job.started in 0..10L }
    }

    internal enum class Supply { RUNNING, STARTING, OFFLINE }

    /** Debits precede capture. Keep a fractional balance for one capture and
     * the bounded startup window. After a timeout the slide is dry until a
     * fresh field is published, including during a failed job's retry delay.
     * No extra per-anchor timers or reuse of withdrawn outlets. */
    internal fun supply(space: FlowSpaceKey.World, pos: BlockPos, now: Long): Supply {
        if (jobs.isNotEmpty() && pendingInput(space, now) != null) return Supply.STARTING
        // Static spaces report a fresh supply via dirty. Contraptions are audited every tick.
        if (space is FlowSpaceKey.Contraption || dirty.isNotEmpty() && space.dimension in dirty) {
            val sources = inputs[space]?.sources ?: return Supply.STARTING
            val node = pos.asLong()
            // capture() visits anchors in packed position order.
            if (sources.binarySearch { it.node.compareTo(node) } < 0) return Supply.STARTING
        }
        return if (space in published) Supply.RUNNING else Supply.OFFLINE
    }

    internal fun pendingEdge(edge: SlideEdgeKey, now: Long, geometryRev: Long): Boolean {
        val input = pendingInput(edge.space as? FlowSpaceKey.World ?: return false, now) ?: return false
        return input.geometryRev == geometryRev && input.geometry[edge]?.key?.primaryDirection == edge.primaryDirection
    }

    internal fun hasPendingInput(level: ServerLevel) = jobs.keys.any { it.dimension == level.dimension().location() }

    // Once per space per Post: only enough information to keep sampling nearby decks.
    internal fun visitPendingMouths(key: FlowSpaceKey.World, now: Long, visit: (Vec3, Vec3, Double) -> Unit) {
        val input = pendingInput(key, now) ?: return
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
    /** Read-only published geometry for the server entry controller. Never edit the profile or arc arrays. */
    internal fun frozen(edge: SlideEdgeKey) = published[edge.space as? FlowSpaceKey.World]?.geometry?.get(edge)
    fun frames(edge: SlideEdgeKey): List<SlideCurveGeometry.Frame> = frozen(edge)?.frames?.map { it.copy(profile=it.profile?.copyOf()) }.orEmpty()
    fun sectors(edge: SlideEdgeKey): WaterslideSectorConfig? = frozen(edge)?.sectors?.copyOf()
    fun arcAt(edge: SlideEdgeKey,t: Float): Double? = frozen(edge)?.arcAt(t)
    fun field(access: SlideSpaceAccess,a: BlockPos,b: BlockPos): CurveField? {
        val value = field(SlideEdgeKey(spaceKey(access),a,b)) ?: return null
        return curveField(value)
    }
    internal fun curveField(value: SlideSurfaceField): CurveField {
        return CurveField(value.wetSpans.flatMap { r -> r.sections.map { WaterSegment(it.s.toFloat(),(r.flowSign*it.speed).toFloat()) } },
            value.exits.firstOrNull()?.let { ExitInfo(it.origin,it.velocity) })
    }
    fun field(level: Level,a: BlockPos,b: BlockPos): CurveField? {
        if (level !is ServerLevel) return null
        val access = accesses(level).firstOrNull { it.space == SlideSpace.ofLevelAndSub(level,a) } ?: return null
        return field(access,a,b)
    }
    fun markSpaceDirty(level: Level, space: SlideSpace) {
        if (level is ServerLevel) dirty.getOrPut(level.dimension().location(), ::HashSet).add(space)
    }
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
    private inline fun forEachMovingSpace(level: ServerLevel, visit: (SlideSpaceAccess) -> Unit) {
        val subLevels = SubLevelContainer.getContainer(level)?.allSubLevels
        if (!subLevels.isNullOrEmpty()) for (sub in subLevels) {
            if (sub is ServerSubLevel && !RagdollSlideCompat.isRagdollPartSubLevel(sub))
                visit(SubSlideSpaceAccess(level, sub))
        }
        for (id in ContraptionSlideSpaces.carriersIn(level)) {
            val cp = level.getEntity(id) as? AbstractContraptionEntity ?: continue
            if (!cp.isRemoved) visit(ContraptionSlideSpaceAccess(level, cp))
        }
    }

    internal fun accesses(level: ServerLevel): List<SlideSpaceAccess> = buildList {
        add(MainSlideSpaceAccess(level))
        forEachMovingSpace(level) { add(it) }
    }

    /** Shared for one server Post only. Entity-backed accesses must never outlive that tick. */
    internal fun liveSpaces(level: ServerLevel): Map<FlowSpaceKey.World, SlideSpaceAccess> {
        val main = MainSlideSpaceAccess(level)
        val key = spaceKey(main)
        var live: MutableMap<FlowSpaceKey.World, SlideSpaceAccess>? = null
        forEachMovingSpace(level) { access ->
            val spaces = live ?: LinkedHashMap<FlowSpaceKey.World, SlideSpaceAccess>().also {
                it[key] = main
                live = it
            }
            spaces[spaceKey(access)] = access
        }
        return live ?: java.util.Collections.singletonMap(key, main)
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
                    sources.add(FlowSource(pos.asLong(),fluid,settings.q,sourceId(key,pos)))
            }
        }
        val unchanged = old != null && hash == old.signature
        val rotated = old != null && gravity.distanceToSqr(old.gravity) > .0001
        if (unchanged && !rotated && old!!.sources == sources && old.settings == settings) return old
        val layout = if (unchanged && !rotated) old!!.layout else {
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
            Layout(edges)
        }
        return Input(layout,sources,if (unchanged) old!!.geometryRev else ++revision,
            if (old?.sources == sources) old.sourceRev else ++revision,hash,settings,gravity,old?.incoming.orEmpty())
    }

    /** Transfer only a measured jet crossing, never the storage behind its source. */
    private fun incoming(live: Map<FlowSpaceKey.World,SlideSpaceAccess>, captured: Map<FlowSpaceKey.World,Input>): Map<FlowSpaceKey.World,List<FlowSource>> {
        val snapshots = published
        if (snapshots.none { (key,snap) -> snap.transfers.isNotEmpty() && captured[key]?.geometryRev == snap.input.geometryRev })
            return emptyMap()
        val out = HashMap<FlowSpaceKey.World,MutableList<FlowSource>>()
        val active = HashMap<Long,FlowSource>()
        for (input in captured.values) for (source in input.sources) active[source.id] = source
        for ((k,snap) in snapshots) {
            if (captured[k]?.geometryRev != snap.input.geometryRev) continue
            for (transfer in snap.transfers) {
                val jet = transfer.jet
                if (active[jet.runId]?.fluid?.key != jet.fluid.key) continue
                val key = transfer.target.space as? FlowSpaceKey.World ?: continue
                val access = live[key] ?: continue
                val edge = captured[key]?.geometry?.get(transfer.target) ?: continue
                // The receiver can reverse its primary order between flight sweeps.
                val target = edge.key
                val impact = transfer.impact
                val pos = access.worldToLocal(impact.position)
                val first = edge.openStart && (!edge.openEnd || pos.distanceToSqr(edge.frames.first().center) <= pos.distanceToSqr(edge.frames.last().center))
                if (!first && !edge.openEnd) continue
                val f = if (first) edge.frames.first() else edge.frames.last()
                val velocity = access.localVector(impact.position,impact.velocity.subtract(access.worldVelocityAt(pos)))
                val speed = velocity.dot(f.tangent)*(if (first) 1.0 else -1.0)
                if (speed <= .01 || kotlin.math.abs(pos.subtract(f.center).dot(f.tangent)) > .1) continue
                val list = out.getOrPut(key) { ArrayList() }
                if (list.any { it.id == jet.runId && it.target == target }) continue
                list.add(FlowSource(if (first) target.primaryStart else target.primaryEnd,jet.fluid,jet.fluxQ,
                    jet.runId,speed,target,transfer.distance,transfer.elapsed,transfer.visited))
            }
        }
        return out
    }

    fun tickAll(level: ServerLevel) = tickAll(level, liveSpaces(level))

    internal fun tickAll(level: ServerLevel, live: Map<FlowSpaceKey.World, SlideSpaceAccess>) {
        val dim = level.dimension().location()
        val now = level.gameTime
        if (live.size > 1 && drained.put(dim, now) != now) {
            for ((space,a) in live) if (a is ContraptionSlideSpaceAccess) ContraptionSlideSpaces.drain(level, a.entity, space)
        }
        val removed = if (inputs.keys.any { it.dimension == dim && it !in live })
            inputs.keys.filter { it.dimension == dim && it !in live } else emptyList()
        for (key in removed) {
            jobs.remove(key)?.task?.cancel(true); inputs.remove(key); retry.remove(key)
            publish(key,null)
            broadcast(level,key,emptyList())
        }
        if (now%20L == 0L) for (key in unsent.toList()) if (key.dimension == dim)
            broadcast(level,key,published[key]?.values?.values.orEmpty())
        // Retire work for spaces which disappeared. A returning space is always captured afresh.
        val invalidated = dirty.remove(dim)
        if (live.size == 1 && invalidated == null && SlideAnchorIndex.all(level, SlideSpace.Main).isEmpty()) {
            val key = live.keys.first()
            val current = published[key]
            // Preserve initial publication, empty-field broadcasts, job retirement and retries.
            if (current != null && current.values.isEmpty() && inputs[key] === current.input &&
                current.input.geometry.isEmpty() && current.input.sources.isEmpty() && current.input.incoming.isEmpty() &&
                key !in jobs && key !in retry) return
        }
        val settings = Settings()
        val captures = live.mapValues { (key,access) ->
            val old = inputs[key]
            val force = invalidated?.contains(access.space) == true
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
                    if (key in published) publish(key,null)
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
                if (now % (if (live.size > 1) 4L else 40L) == 0L && current.emitting.isNotEmpty())
                    commit(level,live,access,key,input,current.values.values,current)
                continue
            }
            val gen = ++revision
            if ((input.sources.isEmpty() && input.incoming.isEmpty()) || input.geometry.isEmpty()) {
                // No traversal can reach a slide. Publish every dry edge in layout
                // order so the normal commit replaces old films and falling jets.
                val dry = input.geometry.values.map { edge ->
                    SlideSurfaceField(edge.key,edge.length,gen,emptyList(),input.geometryRev,input.sourceRev)
                }
                commit(level,live,access,key,input,dry)
                changed = true
            } else jobs[key] = Job(input, executor.submit(Callable { input.solve(gen) }),now)
        }
        if (changed) for (player in level.players()) if (player.uuid in debug) sendDebug(player)
    }

    private fun commit(level: ServerLevel,live: Map<FlowSpaceKey.World,SlideSpaceAccess>,access: SlideSpaceAccess,
                       key: FlowSpaceKey.World,input: Input,result: Collection<SlideSurfaceField>,reuse: Snapshot? = null) {
        val emitting = reuse?.emitting ?: result.filter { it.exits.isNotEmpty() }
        val receivers = if (emitting.isEmpty()) emptyList() else live.mapNotNull { (space,other) ->
            val mouths = inputs[space]?.layout?.mouths ?: return@mapNotNull null
            if (mouths.empty) null else JetSweep.Receiver(mouths,other)
        }
        val updates = emitting.mapNotNull { field ->
            val exits = field.exits.map { JetSweep.flight(level,access,it,receivers) }
            if (reuse != null && exits.indices.all { JetSweep.sameFlight(field.exits[it],exits[it]) })
                return@mapNotNull null
            SlideSurfaceField(field.edge,field.length,field.generation,field.wetSpans,
                field.geometryRev,field.sourceRev,field.junctions,exits)
        }
        if (reuse != null && updates.isEmpty()) return
        val values = result.associateByTo(LinkedHashMap()) { it.edge }
        for (field in updates) values[field.edge] = field
        publish(key,Snapshot(input,values,reuse?.contacts ?: ContactIndex(input.geometry,values),
            JetIndex(values.values,input.geometry,access)))
        broadcast(level,key,values.values)
    }

    internal fun immersion(access: SlideSpaceAccess) = immersion(access, spaceKey(access))

    internal fun immersion(access: SlideSpaceAccess, key: FlowSpaceKey.World): ImmersionSpace? = published[key]?.let {
        if (it.contacts.isEmpty && it.jets.isEmpty) null else ImmersionSpace(access,it.contacts,it.jets)
    }

    internal fun contact(access: SlideSpaceAccess,point: Vec3,radius: Double): FilmContact? =
        published[spaceKey(access)]?.contacts?.at(point,radius)
    internal fun nearby(access: SlideSpaceAccess,consume: (net.minecraft.world.phys.AABB) -> Unit) {
        val snap = published[spaceKey(access)] ?: return
        snap.contacts.nearby(access,consume); snap.jets.nearby(consume)
    }
    internal fun jetFluid(access: SlideSpaceAccess,p: Vec3,r: Double) = published[spaceKey(access)]?.jets?.at(p,r)
    internal fun wallBlocks(access: SlideSpaceAccess,from: Vec3,to: Vec3,sides: Int): Boolean =
        inputs[spaceKey(access)]?.geometry?.values?.any { SupportGeometry.wallBlocks(it,from,to,sides,access) } == true
    fun waterVelocityAt(level: ServerLevel,pos: Vec3): Vec3? {
        for (access in accesses(level)) {
            val hit = contact(access,access.worldToLocal(pos),.05) ?: continue
            return access.worldVector(hit.point,hit.tangent.scale(hit.speed)).add(access.worldVelocityAt(hit.point))
        }
        return null
    }

    private fun sourceId(space: FlowSpaceKey.World, pos: BlockPos) =
        pos.asLong() xor (space.hashCode().toLong() shl 32)

    /** Build once per published revision, including terminals in other spaces.
     * A run keeps its original id as it crosses one or more slide mouths. */
    private fun runoffBySource(dim: ResourceLocation): Long2ObjectOpenHashMap<SlideRunoff> {
        val runs = Long2ObjectOpenHashMap<SlideRunoff>()
        fun run(id: Long): SlideRunoff = runs[id] ?: SlideRunoff().also { runs.put(id,it) }
        for ((space,snapshot) in published) {
            if (space.dimension != dim) continue
            for (source in snapshot.input.sources) if (source.fluid.category == FluidCategory.WATER)
                run(source.id).source(space)
            for (arrival in snapshot.input.incoming) if (arrival.fluid.category == FluidCategory.WATER)
                arrival.target?.let { run(arrival.id).arrival(it) }
            for (field in snapshot.emitting) for (jet in field.exits)
                if (jet.fluid.category == FluidCategory.WATER) run(jet.runId).exit(jet)
        }
        return runs
    }

    internal fun deliverRunoff(level: ServerLevel, space: FlowSpaceKey.World, source: BlockPos, drained: Int): Int {
        if (drained <= 0 || space.epoch != epoch || space.dimension != level.dimension().location()) return 0
        val runs = runoff.getOrPut(space.dimension) { runoffBySource(space.dimension) }
        return runs[sourceId(space,source)]?.deliver(level,space,drained) ?: 0
    }

    /** Compatibility entry point for main-world anchors with an already measured debit. */
    fun deliverDrainedWaterToFlumes(level: ServerLevel, sourcePos: BlockPos, drained: Int) {
        deliverRunoff(level,spaceKey(MainSlideSpaceAccess(level)),sourcePos,drained)
    }
}
