package net.omori_sunny.create_waterparked.content.attachment

import dev.ryanhcode.sable.Sable
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.BladeIndex
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.CrossBladePass
import net.omori_sunny.create_waterparked.content.attachment.detector.DetectorAttachment
import net.omori_sunny.create_waterparked.content.attachment.door.MechanicalDoorAttachment
import net.omori_sunny.create_waterparked.content.attachment.grab_bar.GrabBarAttachment
import net.omori_sunny.create_waterparked.content.attachment.logistics.PortInventory
import net.omori_sunny.create_waterparked.content.attachment.logistics.AttachmentAccess
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.physics.SlideSample
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.*

object SlideAttachmentManager {
    private data class Edge(val level: ServerLevel, val low: Long, val high: Long)
    private fun key(level: ServerLevel, a: Long, b: Long) = Edge(level, min(a,b), max(a,b))
    private val reverse = ConcurrentHashMap<SlideAttachmentBlockEntity, Edge>()
    private val edges = ConcurrentHashMap<Edge, List<SlideAttachmentBlockEntity>>()
    private val live = hashMapOf<SlideAttachmentBlockEntity, CargoPort>()
    private val last = hashMapOf<Entity, SlideSample>()

    private class Binding(val host: SlideAttachmentBlockEntity, val edge: Edge)

    /**
     * Build on first use after a membership change. Preserve reverse iteration order for
     * simultaneous transfers and keep unbound or unrelated attachments out of hot paths.
     * The published lists never change. A receiver can safely rebind a later host while
     * this tick is still walking the old list, so each visit checks the binding identity.
     */
    private class Roles(level: ServerLevel) {
        val ports = ArrayList<Binding>()
        val paths = ArrayList<Binding>()
        var hasPortals = false
        var hasDoors = false
        var hasStations = false
        var hasBrakes = false

        init {
            for ((host, edge) in reverse) {
                if (edge.level !== level) continue
                val type = host.type()
                // A behaviour can still be initializing between bind() and onLoad().
                if (type?.extraBehaviours != null || host.getBehaviour(PortInventory.TYPE) != null)
                    ports.add(Binding(host, edge))
                if (type === ModSlideAttachments.PORTAL) hasPortals = true
                if (type === ModSlideAttachments.MECHANICAL_DOOR) hasDoors = true
                when (val role = type?.trigger) {
                    is SlideAttachmentTriggerSpec.Path -> paths.add(Binding(host, edge))
                    is SlideAttachmentTriggerSpec.Crossing -> {
                        hasStations = true
                        if (role.brakes) hasBrakes = true
                    }
                    else -> Unit
                }
            }
        }
    }
    private val routing = ConcurrentHashMap<ServerLevel, Roles>()
    private fun roles(level: ServerLevel): Roles? =
        if (reverse.isEmpty()) null else routing[level] ?: routing.computeIfAbsent(level, ::Roles)

    private val portalRevisions = HashMap<ServerLevel, Long>()
    internal fun portalChanged(level: ServerLevel) {
        portalRevisions[level] = portalRevision(level) + 1
    }
    internal fun portalRevision(level: ServerLevel) = portalRevisions[level] ?: 0L
    internal fun hasDoors(level: ServerLevel) = roles(level)?.hasDoors == true
    internal fun hasPortals(level: ServerLevel) = roles(level)?.hasPortals == true

    internal var arcAt: ((SlideEdgeKey, Float) -> Double?)? = null

    fun register(be: SlideAttachmentBlockEntity) {
        unregister(be)
        val level = be.level as? ServerLevel ?: return
        val e = be.entry ?: return
        val key = key(level, e.curveA.asLong(), e.curveB.asLong())
        reverse[be] = key
        routing.remove(level)
        if (be.type() === ModSlideAttachments.PORTAL) portalChanged(level)
        if (be.type() === ModSlideAttachments.CROSS_BLADE) BladeIndex.register(level, be, key.low, key.high)
        edges[key] = (edges[key].orEmpty() + be).sortedWith(compareBy({ it.entry?.t }, { it.blockPos.asLong() }))
    }

    fun unregister(be: SlideAttachmentBlockEntity) {
        live.remove(be)
        be.getBehaviour(PortInventory.TYPE)?.detach()
        val key = reverse.remove(be) ?: return
        routing.remove(key.level)
        if (be.type() === ModSlideAttachments.PORTAL) portalChanged(key.level)
        BladeIndex.unregister(key.level, be, key.low, key.high)
        edges.computeIfPresent(key) { _, list -> (list - be).ifEmpty { null } }
    }

    internal fun unload(level: ServerLevel) {
        reverse.forEach { (be, edge) -> if (edge.level === level) unregister(be) }
        edges.keys.removeIf { it.level === level }
        routing.remove(level)
        last.keys.removeIf { it.level() === level }
        portalRevisions.remove(level)
        BladeIndex.unload(level)
        AttachmentAccess.unload(level)
        GrabBarAttachment.unload(level)
    }

    fun clear() {
        BladeIndex.clear()
        AttachmentAccess.clear()
        reverse.keys.forEach { it.getBehaviour(PortInventory.TYPE)?.detach() }
        reverse.clear()
        edges.clear()
        routing.clear()
        portalRevisions.clear()
        live.clear()
        last.clear()
        GrabBarAttachment.clear()
    }
    fun allAttachments(): Collection<SlideAttachmentBlockEntity> = reverse.keys
    fun onEdge(level: ServerLevel, a: BlockPos, b: BlockPos) = edges[key(level, a.asLong(), b.asLong())].orEmpty()
    internal fun hasStations(level: ServerLevel) = roles(level)?.hasStations == true
    internal fun hasBrakes(level: ServerLevel) = roles(level)?.hasBrakes == true
    internal fun onEdge(level: ServerLevel, edge: SlideEdgeKey) =
        edges[key(level, edge.primaryStart, edge.primaryEnd)].orEmpty()
    fun forAnchor(anchorPos: BlockPos) = reverse.filterValues { it.low == anchorPos.asLong() || it.high == anchorPos.asLong() }.keys

    fun connected(level: ServerLevel, be: SlideAttachmentBlockEntity): Boolean {
        val e = be.entry ?: return false
        if (be.isRemoved || !level.isLoaded(e.curveA) || !level.isLoaded(e.curveB)) return false
        val a = level.getBlockEntity(e.curveA) as? WaterslideAnchorBlockEntity ?: return false
        val b = level.getBlockEntity(e.curveB) as? WaterslideAnchorBlockEntity ?: return false
        return e.curveB in a.anchorPeerCurvesView && e.curveA in b.anchorPeerCurvesView
    }

    fun livePort(level: ServerLevel, port: CargoPort): Boolean {
        val pos = BlockPos.of(port.host)
        if (!level.isLoaded(pos)) return false
        val be = level.getBlockEntity(pos) as? SlideAttachmentBlockEntity ?: return false
        return live[be] == port && connected(level, be) && be.bindingRev == port.bindingRev
    }

    fun updatePorts(level: ServerLevel, space: FlowSpaceKey.Main) = updatePorts(level, space, ServerFlowViews)

    internal fun updatePorts(level: ServerLevel, space: FlowSpaceKey.Main, view: SlideFlowReadView) {
        val ports = roles(level)?.ports ?: return
        for (index in ports.indices) {
            val binding = ports[index]
            val be = binding.host
            val key = binding.edge
            if (be.isRemoved || reverse[be] !== key) continue
            val inventory = be.getBehaviour(PortInventory.TYPE) ?: continue
            val e = be.entry ?: continue
            // Moving hosts keep their stock until their coordinates can be resolved authoritatively.
            val previous = live[be]
            val field = if (connected(level, be) && Sable.HELPER.getContaining(be) == null &&
                Sable.HELPER.getContaining(level, e.curveA) == null) {
                val lookup = previous?.edge?.takeIf { it.space == space && it.primaryStart == key.low &&
                    it.primaryEnd == key.high && it.branch == 0 } ?: SlideEdgeKey(space, key.low, key.high)
                view.field(lookup)?.takeIf { it.edge == lookup }
            } else null
            val s = field?.let { arcAt?.invoke(it.edge, e.t) }
            if (reverse[be] !== key || be.isRemoved) continue
            val port = when {
                field == null || s == null || s !in 0.0..field.length -> null
                previous != null && previous.edge === field.edge && previous.geometryRev == field.geometryRev &&
                    previous.bindingRev == be.bindingRev && previous.host == be.blockPos.asLong() &&
                    previous.s.toBits() == s.toBits() -> previous
                else -> CargoPort(field.edge, s, be.blockPos.asLong(), field.geometryRev, be.bindingRev)
            }
            if (previous !== port) {
                if (port == null) live.remove(be) else live[be] = port
            }
            inventory.update(level, port)
        }
    }

    fun cargoStop(level: ServerLevel, field: SlideSurfaceField, from: Double, to: Double): Double? {
        val forward = to > from
        val list = edges[key(level, field.edge.primaryStart, field.edge.primaryEnd)] ?: return null
        for (be in if (forward) list else list.asReversed()) {
            val door = be.attachment() as? MechanicalDoorAttachment ?: continue
            val s = arcAt?.invoke(field.edge, door.entry.t) ?: continue
            if ((forward && s < from) || (!forward && s > from)) continue
            if (door.clears(.15, .15, SlideAttachmentGeometry.resolve(level, door.entry.curveA, door.entry.curveB,
                    door.entry.t, door.entry.angle, be.blockPos)?.context ?: continue)) continue
            val line = if (forward) max(from, s - .24) else min(from, s + .24)
            if (line in min(from,to)..max(from,to)) return line
        }
        return null
    }

    private fun offsets(level: ServerLevel, from: SlideSample, to: SlideSample,
                        action: (SlideAttachmentBlockEntity, SlideAttachmentModelContext, Double, Double) -> Unit) {
        if (!from.inTube || !to.inTube) return
        val start = from.flowEdge
        val end = to.flowEdge
        val lookup = arcAt
        if (start != null && end != null && lookup != null) {
            fun visit(edge: SlideEdgeKey, a: Double, b: Double) {
                for (be in edges[key(level, edge.primaryStart, edge.primaryEnd)].orEmpty()) {
                    if (be.type()?.trigger !is SlideAttachmentTriggerSpec.Path || !connected(level, be)) continue
                    val e = be.entry ?: continue
                    val at = lookup(edge, e.t) ?: continue
                    val r = SlideAttachmentGeometry.resolve(level, e.curveA, e.curveB, e.t, e.angle, be.blockPos, e.data) ?: continue
                    action(be, r.context, a - at, b - at)
                }
            }
            if (start == end) {
                visit(start, from.arc, to.arc)
                return
            }
            if (start.space != end.space) return
            val join = when {
                start.primaryEnd == end.primaryStart || start.primaryEnd == end.primaryEnd -> start.primaryEnd
                start.primaryStart == end.primaryStart || start.primaryStart == end.primaryEnd -> start.primaryStart
                else -> return
            }
            val exit = if (start.primaryStart == join) 0.0 else ServerFlowViews.field(start)?.length ?: return
            val entry = if (end.primaryStart == join) 0.0 else ServerFlowViews.field(end)?.length ?: return
            // Extend the other endpoint by the distance travelled on the neighbouring edge.
            // Each door thus limits the whole time step rather than just its own portion.
            visit(start, from.arc, exit + (if (exit == 0.0) -1 else 1) * abs(to.arc - entry))
            visit(end, entry + (if (entry == 0.0) -1 else 1) * abs(from.arc - exit), to.arc)
            return
        }
        // Legacy trajectories: match the tube spine, never the rider's feet.
        val paths = roles(level)?.paths ?: return
        for (index in paths.indices) {
            val binding = paths[index]
            val be = binding.host
            if (reverse[be] !== binding.edge) continue
            val e = be.entry ?: continue
            if (!connected(level, be)) continue
            val r = SlideAttachmentGeometry.resolve(level, e.curveA, e.curveB, e.t, e.angle, be.blockPos, e.data) ?: continue
            val origin = r.curve.getPosition(e.t.toDouble())
            if (origin.distanceToSqr(from.tubeCenter) > 100 && origin.distanceToSqr(to.tubeCenter) > 100) continue
            val table = SlideAttachmentGeometry.arcTable(r.curve)
            val at = table.distance(e.t.toDouble())
            val a = table.project(from.tubeCenter, e.t.toDouble()) ?: continue
            val b = table.project(to.tubeCenter, e.t.toDouble()) ?: continue
            action(be, r.context, a - at, b - at)
        }
    }

    /** Call BEFORE advancing elapsed; the limit is a hard bound, not a delayed easing target. */
    fun planAdvance(level: ServerLevel, rider: Entity, from: SlideSample, to: SlideSample): Double {
        var scale = 1.0
        offsets(level, from, to) { be, ctx, a, b ->
            val door = be.attachment() as? MechanicalDoorAttachment ?: return@offsets
            // A seated player still has vanilla standing dimensions. Once both
            // panels are retracted the shell alone constrains the rider.
            if (door.fullyOpen) return@offsets
            if (a * (b - a) >= 0.0) return@offsets
            val delta = from.center.subtract(from.tubeCenter)
            val half = rider.bbWidth * .5
            if (door.clears(abs(delta.dot(ctx.lateral)) + half, abs(delta.dot(ctx.up)) + rider.bbHeight * .5, ctx)) return@offsets
            val stop = max(half + .08, (if (a < 0) MechanicalDoorAttachment.stopL(door.data) else MechanicalDoorAttachment.stopR(door.data)).toDouble())
            scale = min(scale, ((abs(a) - stop) / abs(b - a)).coerceIn(0.0, 1.0))
        }
        return scale
    }

    /** Finish traversing the entrance side, then start a new detector history at
     * the exit. Detectors between two apertures on the same edge never see a sweep. */
    internal fun transfer(level: ServerLevel, rider: Entity, before: SlideSample, after: SlideSample) {
        commitPass(level,rider,before)
        if (rider.isRemoved || !rider.isAlive || rider.level() !== level) return
        endPass(rider)
        commitPass(level,rider,after)
    }

    fun commitPass(level: ServerLevel, rider: Entity, sample: SlideSample) {
        val previous = last.put(rider, sample) ?: sample
        offsets(level, previous, sample) { be, _, a, b ->
            when (val attachment = be.attachment()) {
                is DetectorAttachment -> attachment.cross(level, be, rider, a, b)
                is MechanicalDoorAttachment -> if (abs(b) <= rider.bbWidth * .5 + .1) attachment.onTrigger(level, be, rider, b)
            }
        }
    }
    fun endPass(rider: Entity) {
        CrossBladePass.forget(rider)
        last.remove(rider)
        val level = rider.level() as? ServerLevel ?: return
        val paths = roles(level)?.paths ?: return
        for (index in paths.indices) {
            val binding = paths[index]
            val be = binding.host
            if (reverse[be] === binding.edge) (be.activeAttachment as? DetectorAttachment)?.leave(rider)
        }
    }

    // Existing controller adapter until the integration changes to planAdvance/commitPass.
    fun sessionSpeedScale(rider: Entity): Double {
        val at = last[rider] ?: return 1.0
        val step = at.tangent.scale(at.speed * .05)
        return planAdvance(rider.level() as? ServerLevel ?: return 1.0, rider, at,
            at.copy(center = at.center.add(step), tubeCenter = at.tubeCenter.add(step)))
    }
    fun onSessionTick(level: ServerLevel, rider: Entity, worldPos: Vec3, worldVel: Vec3) =
        commitPass(level, rider, SlideSample(level.gameTime * .05, worldPos, worldPos, worldVel.normalize(), Vec3(0.0,1.0,0.0), 1f, worldVel.length()))

    fun onServerTick(event: net.neoforged.neoforge.event.tick.ServerTickEvent.Post) {
        for (level in event.server.allLevels) serverTick(level)
        // Rider history is server-wide, so sweep it just once.
        if (last.isNotEmpty()) last.keys.removeIf { it.isRemoved || !it.isAlive }
    }
    fun serverTick(level: ServerLevel) {
        BladeIndex[level]?.budget?.advance(level.gameTime)
        AttachmentAccess.expire(level)
        GrabBarAttachment.releaseStale(level)
        // An unresolved anchor may simply be in an unloaded chunk. Leave the host and inventory intact.
    }
}
