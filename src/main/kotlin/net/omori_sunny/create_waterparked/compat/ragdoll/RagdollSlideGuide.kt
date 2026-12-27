package net.omori_sunny.create_waterparked.compat.ragdoll

import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.JOMLConversion
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentKinetics
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentManager
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentPos
import net.omori_sunny.create_waterparked.content.attachment.accelerator.AcceleratorAttachment
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.BladeSweep
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.CrossBladePass
import net.omori_sunny.create_waterparked.content.attachment.detector.DetectorAttachment
import net.omori_sunny.create_waterparked.content.attachment.door.MechanicalDoorAttachment
import net.omori_sunny.create_waterparked.content.attachment.logistics.AttachmentAccess
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.game.flow.api.ServerFlowViews
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideSurfaceField
import net.omori_sunny.create_waterparked.game.flow.solver.FrozenEdge
import net.omori_sunny.create_waterparked.game.flow.solver.SurfaceProfileBuilder
import net.omori_sunny.create_waterparked.game.physics.ContraptionSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.MainSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.SlideSpace
import net.omori_sunny.create_waterparked.game.physics.SlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.SubSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation
import org.joml.Vector3d
import kotlin.math.abs

internal class GuideEdge(val access: SlideSpaceAccess, val shape: FrozenEdge, val rev: Long) {
    fun field(): SlideSurfaceField? = ServerFlowViews.field(shape.key)?.takeIf {
        it.geometryRev == rev && it.primaryDirection == shape.key.primaryDirection &&
            abs(it.length - shape.length) < .01
    }

    // Contraption block coordinates are not world hosts. Never resolve them against an unrelated BE.
    inline fun stations(visit: (SlideAttachmentBlockEntity, Double) -> Unit) {
        if (access is ContraptionSlideSpaceAccess) return
        val a = BlockPos.of(shape.key.primaryStart)
        val b = BlockPos.of(shape.key.primaryEnd)
        val hosts = SlideAttachmentManager.onEdge(access.level, a, b)
        if (hosts.isEmpty() || SlideSpace.ofLevelAndSub(access.level, a) != access.space ||
            SlideSpace.ofLevelAndSub(access.level, b) != access.space) return
        for (host in hosts) {
            val entry = host.entry ?: continue
            if (entry.curveA != a || entry.curveB != b || host.isRemoved || host.level !== access.level ||
                access.getBlockEntity(host.blockPos) !== host || SlideSpace.ofLevelAndSub(access.level, host.blockPos) != access.space ||
                !SlideAttachmentManager.connected(access.level, host)) continue
            visit(host, shape.arcAt(entry.t) ?: continue)
        }
    }
}

/** A scan spans several moving spaces. Equal packed anchor positions need not be a junction. */
internal class RagdollGuideIndex {
    private class Joint {
        var count = 0
        var a: GuideEdge? = null
        var b: GuideEdge? = null
        fun add(edge: GuideEdge) {
            when (++count) { 1 -> a = edge; 2 -> b = edge }
        }
    }
    private val joints = HashMap<FlowSpaceKey, Long2ObjectOpenHashMap<Joint>>()
    private val edges = HashMap<SlideEdgeKey, GuideEdge?>()

    fun request(key: SlideEdgeKey) {
        if (edges.containsKey(key)) return
        edges[key] = null
        val space = joints.getOrPut(key.space) { Long2ObjectOpenHashMap() }
        space.putIfAbsent(key.primaryStart, Joint())
        space.putIfAbsent(key.primaryEnd, Joint())
    }

    fun add(access: SlideSpaceAccess, shape: FrozenEdge, rev: Long) {
        val key = shape.key
        val space = joints[key.space] ?: return
        val a = space.get(key.primaryStart)
        val b = space.get(key.primaryEnd)
        if (a == null && b == null) return
        val edge = GuideEdge(access, shape, rev)
        if (edges.containsKey(key)) edges[key] = edge
        a?.add(edge)
        b?.add(edge)
    }

    operator fun get(key: SlideEdgeKey) = edges[key]
    fun neighbor(edge: GuideEdge, anchor: Long): GuideEdge? {
        val j = joints[edge.shape.key.space]?.get(anchor) ?: return null
        if (j.count != 2) return null
        val next = if (j.a === edge) j.b else if (j.b === edge) j.a else null
        return next?.takeIf { it.shape.key.space == edge.shape.key.space && it.shape.key != edge.shape.key }
    }
    fun clear() { joints.clear(); edges.clear() }
}

internal fun Projection.project(shape: FrozenEdge, p: Vec3, cursor: Int, adjacent: Boolean = false) =
    search(shape.frames.lastIndex, cursor, adjacent) { i ->
        val a = shape.frames[i].center
        val b = shape.frames[i + 1].center
        segment(i, p.x - a.x, p.y - a.y, p.z - a.z, b.x - a.x, b.y - a.y, b.z - a.z,
            shape.arc[i], shape.arc[i + 1] - shape.arc[i])
    }

internal fun FrozenEdge.cursor(s: Double): Int {
    val i = arc.binarySearch(s)
    return (if (i < 0) -i - 2 else i).coerceIn(0, frames.lastIndex - 1)
}

internal enum class GuideStep { SAMPLE, WAIT, STOP }

/** Missing publications consume real ticks too. Never catch up by integrating a backlog. */
internal class GuideClock(val start: Long) {
    private var last: Long? = null
    private var waiting = false
    var resumed = false
        private set

    fun step(now: Long, live: Boolean, pending: () -> Boolean): GuideStep {
        if (now == last) return GuideStep.WAIT
        if (now != (last?.plus(1) ?: start) || now - start !in 0L until 400L) return GuideStep.STOP
        if (!live && !pending()) return GuideStep.STOP
        last = now
        resumed = waiting && live
        waiting = !live
        return if (live) GuideStep.SAMPLE else GuideStep.WAIT
    }
}

internal fun validGuideBodies(carrier: SlideSpaceAccess, root: ServerSubLevel): Boolean {
    val system = SubLevelPhysicsSystem.get(carrier.level) ?: return false
    return system.getPhysicsHandle(root)?.isValid() == true && (carrier !is SubSlideSpaceAccess ||
        carrier.sub !== root && system.getPhysicsHandle(carrier.sub)?.isValid() == true)
}

/** A guide is only an impulse source. SPR owns the seat, limbs, lifetime, gravity and networking. */
internal class RagdollSlideGuide(val player: ServerPlayer, val seat: Entity, val root: ServerSubLevel,
                                 entry: GuideEdge, private var arc: Double, private val clock: GuideClock,
                                 private val owns: () -> Boolean) {
    val level = entry.access.level
    private val carrier = entry.access
    var supportEdge = entry
        private set
    val key get() = supportEdge.shape.key
    private val revision get() = supportEdge.rev
    var cursor = entry.shape.cursor(arc)
        private set
    private val projection = Projection()
    private val origin = JOMLConversion.toJOML(Vec3.atCenterOf(root.plot.centerBlock))
    private val scratch = Vector3d()
    private val zero = Vector3d()
    private val detectors = HashSet<DetectorAttachment>()
    private var previous: Vec3? = null
    private var entering = true
    private var normal = entry.shape.frames[cursor].up
    var projections = 0L
        private set

    fun endPass() {
        for (detector in detectors) detector.leave(player)
        detectors.clear()
    }

    fun valid(): Boolean {
        if (!player.isAlive || player.isRemoved || player.hasDisconnected() || player.level() !== level || player.vehicle !== seat ||
            seat.level() !== level || seat.isRemoved || root.isRemoved || root.level !== level ||
            level.server.playerList.getPlayer(player.uuid) !== player ||
            SubLevelContainer.getContainer(level)?.getSubLevel(root.uniqueId) !== root) return false
        return owns()
    }

    private fun current(edge: GuideEdge): Boolean {
        val access = edge.access
        if (access.level !== level || edge.shape.key.space != key.space || ServerWaterSimulation.spaceKey(access) != key.space) return false
        return when (carrier) {
            is MainSlideSpaceAccess -> access is MainSlideSpaceAccess
            is SubSlideSpaceAccess -> access is SubSlideSpaceAccess && carrier.sub === access.sub &&
                access.sub !== root && !access.sub.isRemoved && access.sub.level === level &&
                SubLevelContainer.getContainer(level)?.getSubLevel(access.sub.uniqueId) === access.sub
            is ContraptionSlideSpaceAccess -> access is ContraptionSlideSpaceAccess && carrier.entity === access.entity &&
                !access.entity.isRemoved && level.getEntity(access.entity.id) === access.entity
            else -> false
        }
    }

    fun tick(index: RagdollGuideIndex): Boolean {
        val edge = index[key]
        if (edge != null) return sample(edge, index)
        val now = level.gameTime
        return clock.step(now, false) {
            RagdollSlideCompat.stillOwnsRoot(this) && ServerWaterSimulation.spaceKey(carrier) == key.space &&
                ServerWaterSimulation.pendingEdge(key, now, revision) && validGuideBodies(carrier, root)
        } == GuideStep.WAIT
    }

    // Both delayed and synchronous mounts enter here. A second scan in the mounting tick is a no-op.
    fun sample(initial: GuideEdge, index: RagdollGuideIndex?): Boolean {
        val now = level.gameTime
        when (clock.step(now, true) { false }) {
            GuideStep.WAIT -> return true
            GuideStep.STOP -> return false
            GuideStep.SAMPLE -> Unit
        }
        if (initial.rev != revision ||
            key != initial.shape.key || key.primaryDirection != initial.shape.key.primaryDirection || !current(initial) ||
            !RagdollSlideCompat.tracks(this) || !valid()) return false
        val initialField = initial.field() ?: return false
        val system = SubLevelPhysicsSystem.get(level) ?: return false
        if (system.paused) return true
        val handle = system.getPhysicsHandle(root) ?: return false
        if (!handle.isValid()) return false
        val access = initial.access
        if (access is SubSlideSpaceAccess && system.getPhysicsHandle(access.sub)?.isValid() != true) return false
        val world = JOMLConversion.toMojang(root.logicalPose().transformPosition(origin, scratch))
        if (!world.lengthSqr().isFinite() || !level.isLoaded(BlockPos.containing(world))) return false
        val p = access.worldToLocal(world)
        if (!p.lengthSqr().isFinite()) return false
        // Sable 2.0.3 returns linear velocity plus omega x lever arm at this plot-local point.
        val velocity = JOMLConversion.toMojang(Sable.HELPER.getVelocity(level, root, origin, scratch))
        val v = RagdollSlideContact.relativeVelocity(access, p, world, velocity)
        if (!v.lengthSqr().isFinite()) return false
        val distance = previous?.distanceTo(p) ?: 2.0
        if (distance > 3.0) return false
        var edge = initial
        val shape = edge.shape
        if (!projection.project(shape, p, cursor)) return false
        projections += projection.visits
        val atStart = projection.segment == 0
        val atEnd = projection.segment == shape.frames.lastIndex - 1
        val first = atStart && p.subtract(shape.frames.first().center).dot(shape.frames.first().tangent) < -1e-5
        val last = atEnd && p.subtract(shape.frames.last().center).dot(shape.frames.last().tangent) > 1e-5
        var exit = false
        var approaching = false
        var travel = abs(projection.arc - arc)
        if (first || last) {
            if (first && shape.openStart || last && shape.openEnd) {
                projection.arc = if (first) .0 else shape.length
                travel = abs(projection.arc - arc)
                val lip = if (first) shape.frames.first() else shape.frames.last()
                val inward = if (first) lip.tangent else lip.tangent.scale(-1.0)
                val outside = lip.center.subtract(p).dot(inward)
                // The grab bar starts the shoulders just upstream of the lip. Do not move the player
                // or trigger stations outside the tube. Only the overlapping torso can touch the rim.
                approaching = entering && travel <= ENTRY_REACH && outside <= ENTRY_REACH &&
                    now - clock.start < 12 && v.dot(inward) > .0
                if (entering && !approaching && travel <= ENTRY_REACH) return false
                exit = !approaching
                if (approaching && outside > CompatRules.RADIUS) {
                    previous = p
                    return reachable(shape, arc, p, v)
                }
            } else {
                val anchor = if (first) key.primaryStart else key.primaryEnd
                edge = index?.neighbor(initial, anchor) ?: return false
                if (!current(edge)) return false
                val next = edge.shape
                val fromStart = next.key.primaryStart == anchor
                val lip = if (first) shape.frames.first() else shape.frames.last()
                val target = if (fromStart) next.frames.first() else next.frames.last()
                val forward = if (fromStart) target.tangent else target.tangent.scale(-1.0)
                if (lip.center.distanceToSqr(target.center) > .0625 ||
                    forward.dot(lip.tangent) * (if (first) -1 else 1) < .5 ||
                    p.subtract(target.center).dot(forward) < -1e-5) return false
                if (!projection.project(next, p, if (fromStart) 0 else next.frames.lastIndex - 1, true)) return false
                projections += projection.visits
                travel = (if (first) arc else shape.length - arc) + (if (fromStart) projection.arc else next.length - projection.arc)
                // Never skip a second junction in one tick.
                val far = if (fromStart) next.frames.last() else next.frames.first()
                if (p.subtract(far.center).dot(far.tangent) * (if (fromStart) 1 else -1) > .0 &&
                    (if (fromStart) projection.arc >= next.length else projection.arc <= .0)) return false
            }
        }
        if (travel > distance * 1.6 + .35) return false
        val field = if (edge === initial) initialField else edge.field() ?: return false
        val s = projection.arc
        val contact = RagdollSlideContact(edge.shape, s, p, v, normal)
        val here = contact.here
        if (!here.valid) return false
        // The swept seated centre reaches an open sector before the actual upright torso.
        // A falling torso may approach for a few ticks, without touching water or stations.
        if (here.escaped) {
            previous = p
            return entering && now - clock.start < 12 && reachable(edge.shape, s, p, v)
        }
        fun active() = RagdollSlideCompat.stillOwnsRoot(this) && current(edge) && handle.isValid() && edge.field() === field
        var hit = false
        if (!approaching) {
            if (!attachments(initial, edge, s, contact, index)) return false
            entering = false
            if (CrossBladePass.present(level)) {
                if (!active()) return false
                hit = CrossBladePass.commitBody(level, access, player, key, arc, edge.shape.key, s)
                if (!active()) return false
            }
            if (exit && !hit) return false
            val run = field.sample(s)
            if (run != null) SurfaceProfileBuilder.interpolate(run, s)?.let { film ->
                contact.water(film, film.speed * run.flowSign, ModConfig.flowResponse())
            }
        }
        val delta = if (hit) {
            val kick = here.frame.tangent.scale(if (contact.axial < 0) -3.0 else 3.0)
            access.worldVector(p, kick).add(.0, 2.0, .0)
        } else access.worldVector(p, contact.driveDelta() ?: return false)
        previous = p
        supportEdge = edge
        cursor = projection.segment
        arc = s
        normal = here.normal
        val magnitude = delta.length()
        if (!magnitude.isFinite()) return false
        if (magnitude >= .01) {
            if (!active()) return false
            scratch.set(delta.x, delta.y, delta.z)
            if (magnitude > RagdollSlideContact.MAX_DELTA) scratch.mul(RagdollSlideContact.MAX_DELTA / magnitude)
            handle.addLinearAndAngularVelocity(scratch, zero)
        }
        return !hit
    }

    private fun attachments(initial: GuideEdge, edge: GuideEdge, s: Double, contact: RagdollSlideContact,
                            index: RagdollGuideIndex?): Boolean {
        if (edge.access is ContraptionSlideSpaceAccess) return true
        val radial = contact.here.normal.scale(contact.here.r)
        fun clears(door: MechanicalDoorAttachment, host: SlideAttachmentBlockEntity): Boolean {
            val e = door.entry
            val pos = SlideAttachmentPos(e.curveA, e.curveB, e.site, e.t, e.angle)
            val ctx = AttachmentAccess.resolve(level, door.type, pos, host.blockPos, host)?.context ?: return false
            return door.clears(abs(radial.dot(ctx.lateral)) + CompatRules.RADIUS,
                abs(radial.dot(ctx.up)) + CompatRules.RADIUS, ctx)
        }
        fun stop(door: MechanicalDoorAttachment, forward: Boolean) =
            (if (forward) MechanicalDoorAttachment.stopL(door.data) else MechanicalDoorAttachment.stopR(door.data)).toDouble()

        // Brake before entering the next edge, including a neighbour whose primary order is reversed.
        if (index != null) for (start in listOf(true, false)) {
            val joint = if (start) edge.shape.key.primaryStart else edge.shape.key.primaryEnd
            val adjacent = index.neighbor(edge, joint) ?: continue
            if (!current(adjacent) || adjacent.field() == null) continue
            val forward = adjacent.shape.key.primaryStart == joint
            val distance = if (start) s else edge.shape.length - s
            adjacent.stations { host, at ->
                val door = host.attachment() as? MechanicalDoorAttachment ?: return@stations
                if (clears(door, host)) return@stations
                val gap = distance + if (forward) at else adjacent.shape.length - at
                contact.door(if (start) -gap else gap, stop(door, forward))
            }
        }
        // Only measured spans trigger attachments, never the braking lookahead.
        BladeSweep.spans(key, arc, initial.shape.length, edge.shape.key, s, edge.shape.length) { part, from, to ->
            val leg = if (part == key) initial else edge
            leg.stations { host, at ->
                when (val attachment = host.attachment()) {
                    is MechanicalDoorAttachment -> {
                        if (!clears(attachment, host)) {
                            if ((from - at) * (to - at) < .0) return false // never guide through a closed gate
                            if (leg === edge) contact.door(at - to, stop(attachment, at > to))
                        }
                        if (abs(to - at) <= CompatRules.RADIUS + .1) attachment.onTrigger(level, host, player, to - at)
                    }
                    is AcceleratorAttachment -> {
                        if (clock.resumed) return@stations // never replay kicks crossed during the outage
                        val data = attachment.data
                        if (!RagdollSlideContact.entersBand(from, to, at, AcceleratorAttachment.distL(data).toDouble(),
                                AcceleratorAttachment.distR(data).toDouble(), entering || leg !== initial)) return@stations
                        val rpm = SlideAttachmentKinetics.drivenSpeed(level, host)
                        if (rpm != 0f) contact.pulse(leg.shape.frame(at), AcceleratorAttachment.directionRadians(data),
                            AcceleratorAttachment.pulseSpeed(rpm))
                    }
                    is DetectorAttachment -> {
                        val inside = leg === edge && to - at in -DetectorAttachment.distL(attachment.data).toDouble()..
                            DetectorAttachment.distR(attachment.data).toDouble()
                        if (inside) detectors.add(attachment) else detectors.remove(attachment)
                        attachment.cross(level, host, player, from - at, to - at)
                        if (!RagdollSlideCompat.stillOwnsRoot(this) || !current(leg)) return false
                        if (leg !== edge) attachment.leave(player)
                    }
                }
            }
            false
        }
        return true
    }

    companion object {
        private const val ENTRY_REACH = .55

        fun reachable(shape: FrozenEdge, arc: Double, torso: Vec3, velocity: Vec3 = Vec3.ZERO): Boolean {
            if (arc !in .0..shape.length || !torso.lengthSqr().isFinite()) return false
            val start = shape.frame(arc)
            val axial = torso.subtract(start.center).dot(start.tangent)
            if (!axial.isFinite() || abs(axial) > 3.0) return false
            val frame = shape.frame(arc + axial)
            val at = Section(shape, frame, torso, frame.up)
            val lip = shape.openStart && arc <= ENTRY_REACH && arc + axial < .0 ||
                shape.openEnd && shape.length - arc <= ENTRY_REACH && arc + axial > shape.length
            val tolerance = if (lip) ENTRY_REACH else .35
            return at.valid && (!at.escaped || at.approaching(velocity)) && (!at.solid || at.gap >= -.12) &&
                abs(torso.subtract(frame.center).dot(frame.tangent)) <= tolerance
        }
    }
}
