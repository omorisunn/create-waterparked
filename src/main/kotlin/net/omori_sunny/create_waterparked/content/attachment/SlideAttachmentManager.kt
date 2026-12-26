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
    internal var arcAt: ((SlideEdgeKey, Float) -> Double?)? = null

    fun register(be: SlideAttachmentBlockEntity) {
        unregister(be)
        val level = be.level as? ServerLevel ?: return
        val e = be.entry ?: return
        val key = key(level, e.curveA.asLong(), e.curveB.asLong())
        reverse[be] = key
        if (be.type() === ModSlideAttachments.CROSS_BLADE) BladeIndex.register(level, be, key.low, key.high)
        edges[key] = (edges[key].orEmpty() + be).sortedWith(compareBy({ it.entry?.t }, { it.blockPos.asLong() }))
    }

    fun unregister(be: SlideAttachmentBlockEntity) {
        live.remove(be)
        be.getBehaviour(PortInventory.TYPE)?.detach()
        val key = reverse.remove(be) ?: return
        BladeIndex.unregister(key.level, be, key.low, key.high)
        edges.computeIfPresent(key) { _, list -> (list - be).ifEmpty { null } }
    }

    fun clear() {
        BladeIndex.clear()
        AttachmentAccess.clear()
        reverse.keys.forEach { it.getBehaviour(PortInventory.TYPE)?.detach() }
        reverse.clear(); edges.clear(); live.clear(); last.clear(); GrabBarAttachment.clear()
    }
    fun allAttachments(): Collection<SlideAttachmentBlockEntity> = reverse.keys
    fun onEdge(level: ServerLevel, a: BlockPos, b: BlockPos) = edges[key(level, a.asLong(), b.asLong())].orEmpty()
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

    fun updatePorts(level: ServerLevel, space: FlowSpaceKey.Main) {
        for ((be, key) in reverse) {
            if (key.level !== level || be.isRemoved) continue
            val inventory = be.getBehaviour(PortInventory.TYPE) ?: continue
            val e = be.entry ?: continue
            // Moving hosts keep their stock until their coordinates can be resolved authoritatively.
            val field = if (connected(level, be) && Sable.HELPER.getContaining(be) == null &&
                Sable.HELPER.getContaining(level, e.curveA) == null) ServerFlowViews.field(SlideEdgeKey(space, key.low, key.high)) else null
            val s = field?.let { arcAt?.invoke(it.edge, e.t) }
            val port = if (field != null && s != null && s in 0.0..field.length)
                CargoPort(field.edge, s, be.blockPos.asLong(), field.geometryRev, be.bindingRev) else null
            if (port == null) live.remove(be) else live[be] = port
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
        for ((be, key) in reverse) {
            if (key.level !== level || be.type()?.trigger !is SlideAttachmentTriggerSpec.Path) continue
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
            if (a * (b - a) >= 0.0) return@offsets
            val delta = from.center.subtract(from.tubeCenter)
            val half = rider.bbWidth * .5
            if (door.clears(abs(delta.dot(ctx.lateral)) + half, abs(delta.dot(ctx.up)) + rider.bbHeight * .5, ctx)) return@offsets
            val stop = max(half + .08, (if (a < 0) MechanicalDoorAttachment.stopL(door.data) else MechanicalDoorAttachment.stopR(door.data)).toDouble())
            scale = min(scale, ((abs(a) - stop) / abs(b - a)).coerceIn(0.0, 1.0))
        }
        return scale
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
        for (be in reverse.keys) if (be.level === rider.level()) (be.attachment() as? DetectorAttachment)?.leave(rider)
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
    }
    fun serverTick(level: ServerLevel) {
        BladeIndex[level]?.budget?.advance(level.gameTime)
        AttachmentAccess.expire(level)
        GrabBarAttachment.releaseStale(level)
        last.keys.removeIf { it.isRemoved || !it.isAlive }
        // An unresolved anchor may simply be in an unloaded chunk. Leave the host and inventory intact.
    }
}
