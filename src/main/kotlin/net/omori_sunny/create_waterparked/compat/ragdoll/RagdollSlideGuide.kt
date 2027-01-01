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
import net.omori_sunny.create_waterparked.content.attachment.ModSlideAttachments
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentKinetics
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentManager
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentPos
import net.omori_sunny.create_waterparked.content.attachment.accelerator.AcceleratorAttachment
import net.omori_sunny.create_waterparked.content.attachment.SlideSweep
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentTriggerSpec
import net.omori_sunny.create_waterparked.content.attachment.station.RideStation
import net.omori_sunny.create_waterparked.content.attachment.station.StationRules
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.CrossBladePass
import net.omori_sunny.create_waterparked.content.attachment.detector.DetectorAttachment
import net.omori_sunny.create_waterparked.content.attachment.door.MechanicalDoorAttachment
import net.omori_sunny.create_waterparked.content.attachment.logistics.AttachmentAccess
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform
import net.omori_sunny.create_waterparked.content.attachment.portal.SlidePortal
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
    inline fun stations(doorsOnly: Boolean = false, visit: (SlideAttachmentBlockEntity, Double) -> Unit) {
        if (access is ContraptionSlideSpaceAccess) return
        val hosts = SlideAttachmentManager.onEdge(access.level,shape.key)
        if (hosts.isEmpty()) return
        val a = BlockPos.of(shape.key.primaryStart)
        val b = BlockPos.of(shape.key.primaryEnd)
        if (SlideSpace.ofLevelAndSub(access.level, a) != access.space ||
            SlideSpace.ofLevelAndSub(access.level, b) != access.space) return
        for (host in hosts) {
            if (doorsOnly && host.type() !== ModSlideAttachments.MECHANICAL_DOOR) continue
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

    fun requestExits(edge: GuideEdge) {
        if (edge.access is ContraptionSlideSpaceAccess || !SlideAttachmentManager.hasPortals(edge.access.level)) return
        val key = edge.shape.key
        for (host in SlideAttachmentManager.onEdge(edge.access.level,key)) {
            if (host.type() !== ModSlideAttachments.PORTAL) continue
            val e = SlidePortal.peer(host)?.entry ?: continue
            if (e.curveA != e.curveB) request(SlideEdgeKey(key.space,e.curveA,e.curveB,key.branch))
        }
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
    // A tight inner bend can put the torso several metres away by arc
    // while a hand is already over the seam. Keep both connected surfaces
    // eligible. The broad phase of each part will reject distant strips.
    fun contactNeighbor(edge: GuideEdge, start: Boolean): GuideEdge? {
        val shape = edge.shape
        if (if (start) shape.openStart else shape.openEnd) return null
        val anchor = if (start) shape.key.primaryStart else shape.key.primaryEnd
        val other = neighbor(edge,anchor) ?: return null
        val next = other.shape
        val otherStart = next.key.primaryStart == anchor
        if (if (otherStart) next.openStart else next.openEnd) return null
        val a = if (start) shape.frames.first() else shape.frames.last()
        val b = if (otherStart) next.frames.first() else next.frames.last()
        val alignment = a.tangent.dot(b.tangent) * (if (start == otherStart) -1 else 1)
        return other.takeIf { a.center.distanceToSqr(b.center) <= .0625 && alignment >= .5 }
    }

    fun clear() { joints.clear(); edges.clear() }
}

internal fun Projection.project(shape: FrozenEdge, p: Vec3, cursor: Int, adjacent: Boolean = false) =
    search(shape.frames.lastIndex,cursor,adjacent,follow=true) { i ->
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
                                 private val transfer: (GuideEdge, PortalTransform, Vec3) -> Boolean,
                                 private val owns: () -> Boolean) {
    val level = entry.access.level
    private val carrier = entry.access
    var supportEdge = entry
        private set
    var before: GuideEdge? = null
        private set
    var after: GuideEdge? = null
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
    private var wallResponse = .0
    private var torsoDriven = false
    var wallAcceleration = .0
        private set

    fun flowResponse(torso: Boolean) = if (torso && torsoDriven) .0 else wallResponse
    private var previous: Vec3? = null
    private var entering = true
    var clearance: RagdollClearance? = null
        private set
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
        wallResponse = .0
        if (clearance != null) return false
        val now = level.gameTime
        return clock.step(now, false) {
            RagdollSlideCompat.stillOwnsRoot(this) && ServerWaterSimulation.spaceKey(carrier) == key.space &&
                ServerWaterSimulation.pendingEdge(key, now, revision) && validGuideBodies(carrier, root)
        } == GuideStep.WAIT
    }

    private class Passage(val edge: GuideEdge, val tx: PortalTransform, val fraction: Double,
                          val from: Double, val to: Double)

    private fun crossing(initial: GuideEdge, index: RagdollGuideIndex, start: Vec3, p: Vec3): Passage? {
        if (!SlideAttachmentManager.hasPortals(level) || clock.resumed) return null
        val distance = start.distanceTo(p)
        if (distance < 1e-8) return null
        var first: Passage? = null
        initial.stations { host, at ->
            if (host.type() !== ModSlideAttachments.PORTAL || !CompatRules.measuredSpan(abs(arc-at),distance))
                return@stations
            val link = SlidePortal.resolve(host) ?: return@stations
            val t = link.transform.crossing(start,p) ?: return@stations
            if (t >= (first?.fraction ?: 2.0)) return@stations
            val target = link.target
            val dest = SlideEdgeKey(key.space,target.a,target.b,key.branch)
            val next = index[dest] ?: return@stations
            if (!current(next) || next.shape.key.primaryDirection != dest.primaryDirection || next.field() == null)
                return@stations
            first = Passage(next,link.transform,t,at,next.shape.arcAt(target.t) ?: return@stations)
        }
        return first
    }

    // Both delayed and synchronous mounts enter here. A second scan in the mounting tick is a no-op.
    fun sample(entry: GuideEdge, index: RagdollGuideIndex?): Boolean {
        var initial = entry
        val now = level.gameTime
        when (clock.step(now, true) { false }) {
            GuideStep.WAIT -> return true
            GuideStep.STOP -> return false
            GuideStep.SAMPLE -> Unit
        }
        wallResponse = .0
        torsoDriven = false
        if (initial.rev != revision ||
            key != initial.shape.key || key.primaryDirection != initial.shape.key.primaryDirection || !current(initial) ||
            !RagdollSlideCompat.tracks(this) || !valid()) return false
        var initialField = initial.field() ?: return false
        // Collision only. Do not re-enter a station, receive a water boost or
        // reattach to another curve while the legs finish crossing the lip.
        clearance?.let { return it.retain(now) && validGuideBodies(initial.access,root) }
        val system = SubLevelPhysicsSystem.get(level) ?: return false
        if (system.paused) return true
        val handle = system.getPhysicsHandle(root) ?: return false
        if (!handle.isValid()) return false
        val access = initial.access
        if (access is SubSlideSpaceAccess && system.getPhysicsHandle(access.sub)?.isValid() != true) return false
        val world = JOMLConversion.toMojang(root.logicalPose().transformPosition(origin, scratch))
        if (!world.lengthSqr().isFinite() || !level.isLoaded(BlockPos.containing(world))) return false
        var p = access.worldToLocal(world)
        if (!p.lengthSqr().isFinite()) return false
        // Sable 2.0.3 returns linear velocity plus omega x lever arm at this plot-local point.
        val velocity = JOMLConversion.toMojang(Sable.HELPER.getVelocity(level, root, origin, scratch))
        var v = RagdollSlideContact.relativeVelocity(access, p, world, velocity)
        if (!v.lengthSqr().isFinite()) return false
        val start = previous
        var distance = start?.distanceTo(p) ?: 2.0
        if (distance > CompatRules.STEP_LIMIT) return false
        val pass = if (start != null && index != null) crossing(initial,index,start,p) else null
        if (pass != null && start != null) {
            val cut = start.lerp(p,pass.fraction)
            val tx = pass.tx
            val tail = tx.vector(p.subtract(cut))
            val arrival = tx.point(p)
            val newNormal = tx.vector(normal)
            val section = Section(pass.edge.shape,pass.edge.shape.frame(pass.to),tx.point(cut),newNormal)
            if (section.valid && !section.escaped && transfer(pass.edge,tx,tail)) {
                // Keep detector and station sweeps on their own legs. No
                // fictitious contacts along the line between the two portals.
                val approach = RagdollSlideContact(initial.shape,pass.from,cut,v,normal)
                if (!attachments(initial,initial,pass.from,approach)) return false
                val drive = tx.vector(approach.driveDelta() ?: return false)
                if (drive.lengthSqr() > 1e-8) {
                    if (!handle.isValid()) return false
                    handle.addLinearAndAngularVelocity(JOMLConversion.toJOML(access.worldVector(arrival,drive)),zero)
                }
                endPass()
                initial = pass.edge
                initialField = initial.field() ?: return false
                supportEdge = initial
                arc = pass.to
                cursor = initial.shape.cursor(arc)
                normal = newNormal
                previous = tx.point(cut)
                distance = tail.length()
                p = arrival
                v = tx.vector(v).add(drive)
                entering = false
            }
        }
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
                // or trigger stations outside the tube. Overlapping parts may touch the rim.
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
                edge = index?.contactNeighbor(initial,first) ?: return false
                if (!current(edge)) return false
                val next = edge.shape
                val fromStart = next.key.primaryStart == anchor
                val target = if (fromStart) next.frames.first() else next.frames.last()
                val forward = if (fromStart) target.tangent else target.tangent.scale(-1.0)
                if (p.subtract(target.center).dot(forward) < -1e-5) return false
                if (!projection.project(next, p, if (fromStart) 0 else next.frames.lastIndex - 1, true)) return false
                projections += projection.visits
                travel = (if (first) arc else shape.length - arc) + (if (fromStart) projection.arc else next.length - projection.arc)
                // Never skip a second junction in one tick.
                val far = if (fromStart) next.frames.last() else next.frames.first()
                if (p.subtract(far.center).dot(far.tangent) * (if (fromStart) 1 else -1) > .0 &&
                    (if (fromStart) projection.arc >= next.length else projection.arc <= .0)) return false
            }
        }
        // At the inside of a tight bend the closest centreline point can
        // move several blocks for a small real step. Keep the walls live, but
        // never replay the apparent jump as a pass over stations or water.
        val measured = CompatRules.measuredSpan(travel,distance)
        val field = if (edge === initial) initialField else edge.field() ?: return false
        val s = projection.arc
        before = index?.contactNeighbor(edge,true)?.takeIf { current(it) }
        after = index?.contactNeighbor(edge,false)?.takeIf { current(it) }
        val contact = RagdollSlideContact(edge.shape, s, p, v, normal)
        val here = contact.here
        if (!here.valid) return false
        fun depart(at: Vec3, outward: Vec3): Boolean {
            supportEdge = edge
            cursor = projection.segment
            clearance = RagdollClearance(now,at,outward)
            endPass()
            CrossBladePass.forget(player)
            return true
        }
        // The swept seated centre reaches an open sector before the actual upright torso.
        // A falling torso may approach for a few ticks, without touching water or stations.
        if (here.escaped) {
            if (!entering) return depart(here.frame.center.add(here.normal.scale(here.wall)),here.normal)
            previous = p
            return entering && now - clock.start < 12 && reachable(edge.shape, s, p, v)
        }
        fun active() = RagdollSlideCompat.stillOwnsRoot(this) && current(edge) && handle.isValid() && edge.field() === field
        if (!approaching) {
            if (!measured) {
                endPass()
                if (!valid()) return false
            } else if (!attachments(initial, edge, s, contact)) return false
            entering = false
            if (exit) {
                val lip = if (first) shape.frames.first() else shape.frames.last()
                return depart(lip.center, if (first) lip.tangent.scale(-1.0) else lip.tangent)
            }
            if (measured) {
                val response = minOf(ModConfig.flowResponse(),ModConfig.flowMaxResponse())
                wallAcceleration = ModConfig.flowMaxAcceleration()
                if (contact.allowsWallDrive) wallResponse = response
                val run = field.sample(s)
                if (run != null) SurfaceProfileBuilder.interpolate(run, s)?.let { film ->
                    contact.water(film, film.speed * run.flowSign, response, wallAcceleration)
                    torsoDriven = contact.torsoDriven
                }
            }
        }
        val delta = access.worldVector(p, contact.driveDelta() ?: return false)
        previous = p
        supportEdge = edge
        cursor = projection.segment
        arc = s
        normal = here.normal
        val magnitude = delta.length()
        if (!magnitude.isFinite()) return false
        if (magnitude >= 1e-7) {
            if (!active()) return false
            scratch.set(delta.x, delta.y, delta.z)
            if (magnitude > RagdollSlideContact.MAX_DELTA) scratch.mul(RagdollSlideContact.MAX_DELTA / magnitude)
            handle.addLinearAndAngularVelocity(scratch, zero)
        }
        return true
    }

    private fun attachments(initial: GuideEdge, edge: GuideEdge, s: Double, contact: RagdollSlideContact): Boolean {
        if (edge.access is ContraptionSlideSpaceAccess) return true
        val radial = contact.here.normal.scale(contact.here.r)
        fun clears(door: MechanicalDoorAttachment, host: SlideAttachmentBlockEntity): Boolean {
            if (door.fullyOpen) return true
            val e = door.entry
            val pos = SlideAttachmentPos(e.curveA, e.curveB, e.site, e.t, e.angle)
            val ctx = AttachmentAccess.resolve(level, door.type, pos, host.blockPos, host)?.context ?: return false
            return door.clears(abs(radial.dot(ctx.lateral)) + CompatRules.RADIUS,
                abs(radial.dot(ctx.up)) + CompatRules.RADIUS, ctx)
        }
        fun stop(door: MechanicalDoorAttachment, forward: Boolean) =
            (if (forward) MechanicalDoorAttachment.stopL(door.data) else MechanicalDoorAttachment.stopR(door.data)).toDouble()

        // Brake before entering the next edge, including a neighbour whose primary order is reversed.
        fun approach(adjacent: GuideEdge?, start: Boolean) {
            if (adjacent?.field() == null) return
            val joint = if (start) edge.shape.key.primaryStart else edge.shape.key.primaryEnd
            val forward = adjacent.shape.key.primaryStart == joint
            val distance = if (start) s else edge.shape.length - s
            adjacent.stations { host, at ->
                val door = host.attachment() as? MechanicalDoorAttachment ?: return@stations
                if (clears(door, host)) return@stations
                val gap = distance + if (forward) at else adjacent.shape.length - at
                contact.door(if (start) -gap else gap, stop(door, forward))
            }
        }
        approach(before,true)
        approach(after,false)
        // Only measured spans trigger attachments, never the braking lookahead.
        SlideSweep.spans(key, arc, initial.shape.length, edge.shape.key, s, edge.shape.length) { part, from, to ->
            val leg = if (part == key) initial else edge
            leg.stations { host, at ->
                when (val attachment = host.attachment()) {
                    is MechanicalDoorAttachment -> {
                        // The clearance radius is a braking margin. A rotated torso may fit a partial
                        // opening while another limb still touches a leaf. Keep all six contacts live.
                        if (leg === edge && !clears(attachment, host))
                            contact.door(at - to, stop(attachment, at > to))
                        if (abs(to - at) <= CompatRules.RADIUS + .1) attachment.onTrigger(level, host, player, to - at)
                    }
                    is AcceleratorAttachment -> {
                        if (clock.resumed) return@stations // never replay kicks crossed during the outage
                        val data = attachment.data
                        if (!RagdollSlideContact.entersBand(from, to, at, AcceleratorAttachment.distL(data).toDouble(),
                                AcceleratorAttachment.distR(data).toDouble(), entering || leg !== initial)) return@stations
                        val rpm = SlideAttachmentKinetics.drivenSpeed(level, host)
                        if (rpm != 0f) contact.pulseAlong(leg.shape, to, AcceleratorAttachment.directionRadians(data),
                            AcceleratorAttachment.pulseSpeed(rpm))
                    }
                    is RideStation -> {
                        if (clock.resumed || !StationRules.crosses(from, to, at)) return@stations
                        val role = host.type()?.trigger as? SlideAttachmentTriggerSpec.Crossing ?: return@stations
                        if (role.brakes) {
                            contact.brake(attachment.scale(level, host, from - at, to - at))
                        } else {
                            attachment.pass(level, host, player, abs(contact.axial))
                            if (!RagdollSlideCompat.stillOwnsRoot(this) || !current(leg)) return false
                        }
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
            if (!axial.isFinite() || abs(axial) > CompatRules.STEP_LIMIT) return false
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
