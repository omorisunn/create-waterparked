package net.omori_sunny.create_waterparked.game.physics

import com.simibubi.create.content.contraptions.AbstractContraptionEntity
import com.simibubi.create.content.equipment.armor.DivingBootsItem
import com.simibubi.create.content.trains.track.BezierConnection
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.JOMLConversion
import dev.ryanhcode.sable.mixinterface.entity.entities_stick_sublevels.EntityStickExtension
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.EntityMovementExtension
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.LivingEntityMovementExtension
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.compat.ragdoll.RagdollGuideIndex
import net.omori_sunny.create_waterparked.compat.ragdoll.RagdollSlideCompat
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.CrossBladePass
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Item
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat2x2Item
import net.omori_sunny.create_waterparked.content.raft.RaftClearance
import net.omori_sunny.create_waterparked.content.raft.RaftPose
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.sit.SlideSitEntity
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorLayout
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.content.attachment.grab_bar.GrabBarAttachment
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentManager
import net.omori_sunny.create_waterparked.game.cargo.SlideCargoServer
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.flow.solver.FrozenEdge
import net.omori_sunny.create_waterparked.game.flow.solver.wall
import net.omori_sunny.create_waterparked.game.fluids.FlowResponse
import net.omori_sunny.create_waterparked.game.fluids.FluidTraits
import net.omori_sunny.create_waterparked.game.fluids.SlideFluidImmersion
import net.omori_sunny.create_waterparked.game.SlideAnchorIndex
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation
import net.omori_sunny.create_waterparked.game.water.SlideWaterManager
import net.omori_sunny.create_waterparked.mixin.ServerTeleportAccessor
import net.omori_sunny.create_waterparked.network.SlideEndPayload
import net.omori_sunny.create_waterparked.network.SlidePackets
import net.omori_sunny.create_waterparked.network.SlideSampleWire
import net.omori_sunny.create_waterparked.network.SlideSegmentPayload
import net.omori_sunny.create_waterparked.network.SlideSyncPayload
import net.omori_sunny.create_waterparked.network.SlideTrajectoryPayload
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityDimensions
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Pose
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import org.joml.Vector3d
import java.util.UUID
import kotlin.math.atan2
import kotlin.math.abs
import kotlin.math.sqrt

// Trajectory positions refer to the seat pivot, or the feet for a prone player.
// Raised slightly from 0.7 so a seated rider rests cleanly atop the flowing water instead of clipping into the slide floor.
internal fun slideFeetOffset(swimming: Boolean) = if (swimming) 0.0 else 0.52

/** Resolves a standing exit position cleanly on top of the floor/ground so players never land crouched/crawling unless under a real low ceiling. */
internal fun resolveSafeExitPose(level: Level, entity: Entity, feet: Vec3, preferred: Pose): Pair<Vec3, Pose> {
    if (entity !is Player) return feet to preferred
    val target = if (preferred == Pose.SITTING) Pose.STANDING else preferred
    if (target != Pose.SWIMMING) {
        val dims = entity.getDimensions(target)
        for (lift in doubleArrayOf(0.0, 0.12, 0.25, 0.40, 0.60, 0.85)) {
            val candidate = if (lift == 0.0) feet else feet.add(0.0, lift, 0.0)
            if (level.noCollision(entity, dims.makeBoundingBox(candidate).deflate(0.001))) {
                return candidate to target
            }
        }
        val crouchDims = entity.getDimensions(Pose.CROUCHING)
        for (lift in doubleArrayOf(0.0, 0.15, 0.35)) {
            val candidate = if (lift == 0.0) feet else feet.add(0.0, lift, 0.0)
            if (level.noCollision(entity, crouchDims.makeBoundingBox(candidate).deflate(0.001))) {
                return candidate to Pose.CROUCHING
            }
        }
        return feet to Pose.SWIMMING
    }
    return feet to Pose.SWIMMING
}

object PlayerSlideController {

    private const val STEP = 0.05
    private const val ENTRY_LOOK_TICKS = 5L
    private const val VIEWER_RANGE_SQ = 48.0 * 48.0
    private val CREATIVE_PHYSICS_STAFF =
        ResourceLocation.fromNamespaceAndPath("simulated", "creative_physics_staff")

    private class Session(
        val id: Long,
        val entity: Entity,
        val player: ServerPlayer?,
        var trajectory: SlideTrajectory,
        var subLevelId: UUID?,
        var contraption: AbstractContraptionEntity?,
        val swimmingPose: Boolean,
        val sit: SlideSitEntity?,
        val startTick: Long,
        val centreOffset: Double,
        var boxRad: Double?,
        val keepEntryLook: Boolean,
        val originalPose: Pose,
        val originalNoGravity: Boolean,
        val level: ServerLevel
    ) {
        var elapsed = 0.0
        var timeScale = 1.0
        var targetScale = 1.0
        var lastSyncTick = startTick - 20L
        var sentToClients = false
        var notified = false
        var lastFeet = entity.position()
        var poolHit = false
        // startRiding sends its own position packet before this session is constructed.
        val teleportAtStart = (player?.connection as? ServerTeleportAccessor)?.`waterparked$getTeleportId`()
        var checkedExit: SlideExit? = null
        var pausedTicks = 0
        var state = SlideEntryState.CAPTURE
        var raftLaunch: RaftLaunch? = null
        var raftDeparture: SlideEdgeKey? = null
        var mobDeparture: SlideEdgeKey? = null
        var rollerRemainder = 1.0

        fun subLevel(level: ServerLevel): ServerSubLevel? {
            if (subLevelId == null) return null
            val container = SubLevelContainer.getContainer(level) ?: return null
            return container.getSubLevel(subLevelId) as? ServerSubLevel
        }

        fun access(level: ServerLevel): SlideSpaceAccess? = when {
            subLevelId != null -> subLevel(level)?.let { SubSlideSpaceAccess(level, it) }
            contraption != null -> contraption?.takeIf { !it.isRemoved && it.level() === level &&
                ContraptionSlideSpaces.carriesSlides(it) }?.let { ContraptionSlideSpaceAccess(level, it) }
            else -> MainSlideSpaceAccess(level)
        }
    }

    private data class ScanEdge(val access: SlideSpaceAccess, val curve: BezierConnection,
                                val shape: FrozenEdge, val bounds: AABB)
    // Built at most once for this Post's boats. findEntry rejects local moves over ten blocks,
    // so the final point's column covers every edge the swept interval could touch.
    private class ScanEdges(all: List<ScanEdge>) : List<ScanEdge> by all {
        private val columns by lazy(LazyThreadSafetyMode.NONE) {
            val index = RaftColumns<ScanEdge>()
            for (edge in all) {
                index.add(poseToWorldBox(edge.access, edge.bounds.inflate(10.001)), edge)
            }
            index
        }

        fun nearby(point: Vec3) = columns.nearby(point)
    }
    private data class SlideEntry(val edge: ScanEdge, val towardSecond: Boolean, val startT: Float?,
                                  val point: Vec3, val tangent: Vec3, val fraction: Double,
                                  val inward: Double, val clearance: Double, val primaryArc: Double,
                                  val launch: RaftLaunch? = null) {
        fun solverRadius(raft: RaftClearance?, fallback: Double?): Double? {
            if (raft == null || startT != null) return fallback
            val frame = if (towardSecond) edge.shape.frames.first() else edge.shape.frames.last()
            return raft.solverRadius(frame, point, tangent)
        }

        // A roller moves the root directly. Use measured slide-relative advance once,
        // without adding carrier velocity or tipping the hull with deck centring / bob.
        fun raftVelocity(raft: RaftClearance?): Vec3? =
            if (raft != null && startT == null) tangent.scale(inward) else null
    }
    private data class Baseline(val dimension: ResourceKey<Level>, val tick: Long, val feet: Vec3,
                                val id: Int, val state: SlideEntryState, val waiting: RaftLaunch? = null)
    private data class Flight(val dimension: ResourceKey<Level>, val id: Int, val until: Long,
                              var feet: Vec3, var velocity: Vec3, val source: Long)

    private val sessions = mutableMapOf<UUID, Session>()
    private val lastPos = mutableMapOf<UUID, Baseline>()
    private val flights = mutableMapOf<UUID, Flight>()
    private val geometry = HashMap<SlideEdgeKey, Pair<Long, Pair<FrozenEdge, AABB>>>()
    // Only retain immutable geometry between the Post scan and the next deck step.
    private val rollerMouths = RaftMouths()
    private val entryCooldown = mutableMapOf<UUID, Long>()
    private var nextSessionId = 1L

    @JvmStatic
    fun onServerTick(event: ServerTickEvent.Post) {
        val levels = event.server.allLevels.toSet()
        rollerMouths.clear()
        RagdollSlideCompat.prune(levels)
        for (session in sessions.values.toList()) {
            interrupted(session, session.level !in levels)
        }
        for (level in event.server.allLevels) {
            val spaces = ServerWaterSimulation.accesses(level)
            for (access in spaces) {
                if (access is ContraptionSlideSpaceAccess) continue // drained by tickAll
                for (pos in SlideAnchorIndex.all(level, access.space)) {
                    val be = access.getBlockEntity(pos) as? WaterslideAnchorBlockEntity
                    if (be != null) SlideWaterManager.tickServer(level, be)
                    else SlideAnchorIndex.unregister(level, pos)
                }
            }
            ServerWaterSimulation.tickAll(level)
            SlideCargoServer.tick(level)
            val guideIndex = RagdollSlideCompat.beginScan(level)
            val edges = scanEdges(level, spaces, guideIndex)
            // Absent means this space has never been scanned. An empty scan means normal ejection.
            for (space in spaces) rollerMouths.scanned(ServerWaterSimulation.spaceKey(space))
            for (edge in edges) rollerMouths.add(edge.shape)
            if (guideIndex != null) RagdollSlideCompat.tick(level, guideIndex)
            BeltSlideFeeder.tick(level)
            SubLevelSlideController.tick(level)
            net.omori_sunny.create_waterparked.content.waterslide.WaterslideRivetSpawner.serverTick(level)
            tickFlights(level)
            for (session in sessions.values.toList()) {
                if (session.level !== level) continue
                val remaining = session.rollerRemainder
                session.rollerRemainder = 1.0
                if (remaining > 1e-6) tickSession(level, session, edges, remaining)
            }
            val seen = HashSet<Entity>()
            val waiting = HashMap<InflatableBoat1x2Entity, RaftLaunch>()
            for (space in spaces) ServerWaterSimulation.visitPendingMouths(space) { center, inward, radius ->
                val world = space.toWorld(center)
                val box = AABB(world, world).inflate(radius + 1.0)
                for (boat in level.getEntitiesOfClass(InflatableBoat1x2Entity::class.java, box)) {
                    if (boat.uuid in sessions || boat in waiting) continue
                    val run = RaftLaunch.under(boat) ?: continue
                    if (run.space != space.space || !run.nearLip(center, inward, space.worldToLocal(boat.boundingBox.center))) continue
                    waiting[boat] = run
                    seen.add(boat)
                }
            }
            for (edge in edges) {
                val box = poseToWorldBox(edge.access, edge.bounds).inflate(5.0)
                for (entity in level.getEntities(null, box)) {
                    if (entity is Player || entity !is LivingEntity && entity !is ItemEntity) continue
                    seen.add(entity)
                }
            }
            seen.addAll(level.players())
            for (entity in seen) {
                if (entity.isRemoved || entity.uuid in sessions) continue
                if (entity is ServerPlayer && RagdollSlideCompat.blocksMotion(entity)) continue
                val owner = motionOwner(entity)
                val now = level.gameTime
                val guard = entryCooldown[entity.uuid]
                val state = when {
                    guard != null && now < guard -> SlideEntryState.EXIT_GUARD
                    owner == MotionOwner.GRAB_BAR -> SlideEntryState.HOLDING
                    owner != MotionOwner.FREE && owner != MotionOwner.BOAT_ROOT && entity !is ItemEntity -> SlideEntryState.IDLE
                    isWearingDivingBoots(entity) || entity.isShiftKeyDown -> SlideEntryState.IDLE
                    else -> SlideEntryState.ARMED
                }
                val pos = entity.position()
                val pending = if (entity is InflatableBoat1x2Entity) waiting[entity] else null
                val previous = lastPos.put(entity.uuid, Baseline(level.dimension(), now, pos, entity.id, state, pending))
                // Refresh the baseline every Post, even when no fields are published. Never rewind a boat.
                if (pending != null || previous?.waiting != null &&
                    (entity !is InflatableBoat1x2Entity || !previous.waiting.sameRun(RaftLaunch.under(entity)))) continue
                if (state == SlideEntryState.ARMED && previous?.state == SlideEntryState.ARMED &&
                    previous.id == entity.id && previous.dimension == level.dimension() && previous.tick == now - 1 &&
                    previous.feet.distanceToSqr(pos) <= 64.0 && entity.isAlive && !entity.isPassenger) {
                    tryStartSlide(level, entity, previous.feet, edges)
                } else if (previous == null && state == SlideEntryState.ARMED && isMobRider(entity)) {
                    MobSlide.firstStep(Vec3(entity.xo, entity.yo, entity.zo), pos, entity.tickCount)?.let {
                        tryStartSlide(level, entity, it, edges, firstScan = true)
                    }
                }
                if (owner == MotionOwner.FREE && entity.uuid !in sessions && entity.uuid !in entryCooldown &&
                    !entity.isRemoved && entity.isAlive && !entity.isPassenger && entity.level() === level &&
                    (entity !is ServerPlayer || !RagdollSlideCompat.blocksMotion(entity)) && !isHoldingCreativePhysicsStaff(entity) &&
                    state != SlideEntryState.EXIT_GUARD) SlideFluidImmersion.pushFree(entity)
            }
            SlideFluidImmersion.tick(level)
            ContraptionSlideSpaces.updatePrev(level)
            lastPos.entries.removeIf { it.value.dimension == level.dimension() && it.value.tick != level.gameTime }
            entryCooldown.entries.removeIf { it.value <= level.gameTime }
        }
    }

    // Grab bars always own a SlideSitEntity. In-transit cargo is a ledger record, not a living root.
    private fun motionOwner(entity: Entity): MotionOwner = when {
        entity.uuid in sessions -> MotionOwner.SESSION
        entity.vehicle is SlideSitEntity -> MotionOwner.GRAB_BAR
        entity.isPassenger || !entity.isAlive || entity.isSpectator || entity is net.minecraft.world.entity.FlyingMob ||
            entity is Player && (entity.abilities.flying || entity.isSleeping) ||
            entity is LivingEntity && entity.isFallFlying -> MotionOwner.VANILLA
        entity is InflatableBoat1x2Entity -> MotionOwner.BOAT_ROOT
        entity is ItemEntity -> MotionOwner.CARGO
        entity is LivingEntity -> MotionOwner.FREE
        else -> MotionOwner.VANILLA
    }

    @JvmStatic
    fun onPlayerLoggedOut(event: PlayerEvent.PlayerLoggedOutEvent) {
        val player = event.entity
        sessions[player.uuid]?.takeIf { it.entity === player }?.let { interrupted(it, true) }
        lastPos.remove(player.uuid)
        flights.remove(player.uuid)
        entryCooldown.remove(player.uuid)
    }

    @JvmStatic
    fun onPlayerLoggedIn(event: PlayerEvent.PlayerLoggedInEvent) {
        val level = event.entity.level()
        ServerWaterSimulation.resync(level)
        if (level is ServerLevel) ServerWaterSimulation.resendTo(level, event.entity as? ServerPlayer)
    }

    @JvmStatic
    fun onCancel(player: ServerPlayer, sessionId: Long) {
        val session = sessions[player.uuid]
        if (session == null) {
            CreateWaterparked.LOGGER.debug(
                "Slide cancel ignored: no session for {}", player.uuid
            )
            return
        }
        if (session.id != sessionId) {
            CreateWaterparked.LOGGER.debug(
                "Slide cancel ignored: id {} != {}", sessionId, session.id
            )
            return
        }
        if (player === session.entity && player.serverLevel() === session.level)
            endSession(session, SlideEndReason.CANCELLED)
    }

    private fun isMobRider(entity: Entity) = entity is LivingEntity && entity !is Player && entity !is InflatableBoat1x2Entity

    private fun tryStartSlide(level: ServerLevel, entity: Entity, previous: Vec3, edges: ScanEdges, firstScan: Boolean = false) {
        val player = entity as? ServerPlayer
        val mob = isMobRider(entity)
        val swimming = player != null && entity.pose == Pose.SWIMMING
        val target = if (swimming) Pose.SWIMMING else Pose.SITTING
        val dims = if (entity is LivingEntity) entity.getDimensions(target) else entityDimensions(entity)
        val offset = when {
            player != null -> slideFeetOffset(swimming)
            entity is InflatableBoat1x2Entity -> entity.slideCentreOffsetY()
            else -> dims.height * .5
        }
        val radius = when {
            mob -> dims.width * .5
            player == null -> Math.hypot(dims.width.toDouble(), dims.height.toDouble()) * .5
            else -> null
        }
        val current = entity.position()
        val inherited = (entity as? LivingEntityMovementExtension)?.`sable$getInheritedVelocity`()
        val velocity = if (inherited == null) entity.deltaMovement else entity.deltaMovement.add(inherited.x, inherited.y, inherited.z)
        // Player packets and pushed mobs can cross the lip even when vanilla has zeroed deltaMovement.
        val vWorld = if (player != null || mob) current.subtract(previous).scale(20.0) else velocity.scale(20.0)
        val lift = if (swimming) dims.width * .5 else offset
        val entry = findEntry(edges, entity, previous.add(.0, lift, .0), current.add(.0, lift, .0),
            vWorld, dims, radius, null, firstScan = firstScan) ?: return
        val access = entry.edge.access
        val pWorld = access.toWorld(entry.point).add(.0, offset - lift, .0)
        val start = access.worldToLocal(pWorld)
        val raft = raftClearance(access, entity, edges)
        val solverRadius = entry.solverRadius(raft, radius)
        val local = entry.raftVelocity(raft) ?: access.localVector(pWorld, vWorld.subtract(access.worldVelocityAt(start)))
        val boosted = local.add(entry.tangent.scale(ModConfig.entranceBoost() * 20.0))
        val speedLimit = ModConfig.slideMaxEntrySpeed()
        val speed = boosted.length()
        if (!speed.isFinite() || !start.lengthSqr().isFinite()) return
        val velocityLocal = if (speed > speedLimit) boosted.scale(speedLimit / speed) else boosted
        if (player != null && RagdollSlideCompat.enabled && RagdollSlideCompat.tryLaunch(player, access, entry.edge.shape,
                entry.point, entry.primaryArc, start, velocityLocal)) return
        val response = FlowResponse.forEntity(entity)
        val path = PhysicsSlideTrajectoryBuilder.build(access, entry.edge.curve, entry.towardSecond, entry.startT,
            start, velocityLocal, dims.width.toDouble(), solverHeight(entity, dims, swimming),
            poseRad = solverRadius ?: dims.width * .5, response = response, feetOffset = offset,
            launch = entry.launch, raft = raft, mob = mob)?.let { safeTrajectory(entity, it, raft) } ?: return
        if (!beginSession(level, entity, access, swimming, start, path, solverRadius, offset, false)) return
        val session = sessions[entity.uuid] ?: return
        session.raftLaunch = entry.launch
        val remaining = 1.0 - entry.fraction
        if (remaining > 1e-6) tickSession(level, session, edges, remaining)
    }

    private fun rollerAccess(level: ServerLevel, run: RaftLaunch) = if (run.space == SlideSpace.Main)
        MainSlideSpaceAccess(level) else ServerWaterSimulation.accesses(level).firstOrNull { it.space == run.space }

    private inline fun crossesMouth(access: SlideSpaceAccess, point: Vec3,
                                    crosses: (SlideCurveGeometry.Frame, Boolean) -> Boolean): Boolean? {
        val mouths = rollerMouths.nearby(ServerWaterSimulation.spaceKey(access), point) ?: return null
        return mouths.any { (edge, first) ->
            crosses(if (first) edge.frames.first() else edge.frames.last(), first) && ServerWaterSimulation.field(edge.key) != null
        }
    }

    internal fun crossedRaftMouth(boat: InflatableBoat1x2Entity): Boolean {
        val level = boat.level() as? ServerLevel ?: return false
        val prev = lastPos[boat.uuid] ?: return false
        if (prev.state != SlideEntryState.ARMED || prev.id != boat.id || prev.dimension != level.dimension() ||
            prev.tick != level.gameTime - 1 || prev.feet.distanceToSqr(boat.position()) !in 1e-12..64.0) return false
        val run = RaftLaunch.under(boat) ?: return false
        if (prev.waiting != null) return prev.waiting.sameRun(run)
        val access = rollerAccess(level, run) ?: return false
        val before = previousLocal(access, prev.feet.add(.0, boat.slideCentreOffsetY(), .0))
        val after = access.worldToLocal(boat.boundingBox.center)
        val flat = RaftPose.flat(boat.yRot)
        val pose = RaftPose.from(access.worldNormalToLocal(flat.forward), access.worldNormalToLocal(flat.up))
        return crossesMouth(access, after) { f, first ->
            run.crossed(f, if (first) f.tangent else f.tangent.reverse(), before, after, pose, boat.bbWidth * .5)
        } == true
    }

    /** Called before generic item ejection. True reserves this step, not necessarily a successful spawn. */
    internal fun feedRaft(level: ServerLevel, run: RaftLaunch, remaining: Double, step: Double, stack: ItemStack): Boolean {
        val item = stack.item as? InflatableBoat1x2Item ?: return false
        val halfWidth = if (item is InflatableBoat2x2Item) 1.0 else .5
        val space = rollerAccess(level, run) ?: return true
        fun crosses(f: SlideCurveGeometry.Frame, first: Boolean) =
            run.crossing(space.space, f, if (first) f.tangent else f.tangent.reverse(), remaining, step, halfWidth) != null
        fun release() = run.release(remaining, step, { center, velocity ->
            val direction = space.toWorldNormal(run.axis)
            val yaw = Math.toDegrees(atan2(-direction.x, direction.z)).toFloat()
            val origin = space.toWorld(center).subtract(.0, InflatableBoat1x2Entity.CENTRE_OFFSET_Y, .0)
            val motion = direction.scale(velocity.length()).add(space.worldVelocityAt(center).scale(.05))
            item.deploy(level, stack, origin, yaw, velocity = motion)
        }, { stack.shrink(1) })
        val start = run.exit.subtract(run.axis.scale(remaining))
        val crossed = crossesMouth(space, start, ::crosses) ?: return true // first BE tick precedes Post
        if (!crossed) return ServerWaterSimulation.pendingMouth(space, ::crosses) || release()
        // Only a real candidate needs a fresh connectivity check and full route geometry.
        val edges = scanEdges(level, listOf(space))
        var entry: SlideEntry? = null
        var matched = false
        for (edge in edges) for (first in listOf(true, false)) {
            val shape = edge.shape
            if (!(if (first) shape.openStart else shape.openEnd)) continue
            val frame = if (first) shape.frames.first() else shape.frames.last()
            val inward = if (first) frame.tangent else frame.tangent.reverse()
            val hit = run.crossing(edge.access.space, frame, inward, remaining, step, halfWidth) ?: continue
            matched = true
            if (hit.clearance < .0 || GrabBarAttachment.blocksEntry(level, edge.access, edge.curve, first, null)) continue
            if (entry != null) return true // ambiguous: do not pick a lane by iteration order
            entry = SlideEntry(edge, first, null, hit.point, inward, hit.fraction, hit.speed, hit.clearance,
                if (first) .0 else shape.length, run)
        }
        val chosen = entry ?: return matched || release()
        val access = chosen.edge.access
        val direction = access.toWorldNormal(run.axis)
        val yaw = Math.toDegrees(atan2(-direction.x, direction.z)).toFloat()
        val origin = access.toWorld(chosen.point).subtract(.0, InflatableBoat1x2Entity.CENTRE_OFFSET_Y, .0)
        val boat = item.prepare(level, stack, origin, yaw) ?: return true
        val raft = raftClearance(access, boat, edges) ?: return true
        val radius = chosen.solverRadius(raft, null) ?: return true
        val speed = minOf(chosen.inward + ModConfig.entranceBoost() * 20.0, ModConfig.slideMaxEntrySpeed())
        val offset = boat.slideCentreOffsetY()
        val path = PhysicsSlideTrajectoryBuilder.build(access, chosen.edge.curve, chosen.towardSecond, null,
            chosen.point, chosen.tangent.scale(speed), boat.bbWidth.toDouble(), boat.bbHeight.toDouble(),
            radius, FlowResponse.forEntity(boat), offset, run, raft)?.let { safeTrajectory(boat, it, raft) } ?: return true
        if (RaftSlideEntry.handoff({ level.addFreshEntity(boat) }, {
                beginSession(level, boat, access, false, chosen.point, path, radius, offset, false)
            }, boat::discard, { stack.shrink(1) })) {
            sessions[boat.uuid]?.let { session ->
                session.raftLaunch = run
                session.rollerRemainder = 1.0 - chosen.fraction
            }
        }
        return true
    }

    @JvmStatic
    fun startSlideAt(level: ServerLevel, player: ServerPlayer, access: SlideSpaceAccess,
                     startPos: Vec3, trajectory: SlideTrajectory): Boolean {
        return beginSession(level, player, access, false, startPos, trajectory, null, slideFeetOffset(false), true)
    }

    /** True consumes this charge. If a dismount was vetoed, the player still owns the bar seat. */
    internal fun tryLaunchFromBar(player: ServerPlayer, seat: SlideSitEntity, access: SlideSpaceAccess,
                                  curve: BezierConnection, t: Float, start: Vec3, velocity: Vec3): Boolean {
        if (!RagdollSlideCompat.enabled) return false
        if (RagdollSlideCompat.blocksEntry(player) || player.vehicle !== seat || seat.passengers.singleOrNull() !== player) return true
        if (!(RagdollSlideCompat.launchEnabled(player) ?: return true)) return false
        val a = curve.bePositions.getFirst()
        val b = curve.bePositions.getSecond()
        val key = SlideEdgeKey(ServerWaterSimulation.spaceKey(access), a, b)
        val field = ServerFlowViews.field(key) ?: return false
        if (field.primaryDirection != key.primaryDirection) return false
        val first = access.getBlockEntity(a) as? WaterslideAnchorBlockEntity ?: return false
        val last = access.getBlockEntity(b) as? WaterslideAnchorBlockEntity ?: return false
        val frames = ServerWaterSimulation.frames(key)
        if (frames.size < 2) return false
        val shape = FrozenEdge(key, frames, ServerWaterSimulation.sectors(key) ?: return false,
            access.localGravity(), first.legCount() == 1, last.legCount() == 1)
        // Extended lips repeat t=0 or t=1. The bar is on the outermost frame, not the Bezier endpoint.
        val arc = when {
            t == 0f && shape.openStart -> 0.0
            t == 1f && shape.openEnd -> shape.length
            else -> return false
        }
        // ReactionLauncher rejects passengers. Detach only our bar without vanilla dismount repositioning.
        val feet = player.position()
        player.removeVehicle()
        if (player.vehicle === seat) return true
        if (player.isPassenger || player.level() !== access.level || player.position() != feet ||
            player.isRemoved || !player.isAlive || player.hasDisconnected()) return true
        if (RagdollSlideCompat.tryLaunch(player, access, shape, start, arc, start, velocity)) return true
        // Only an untouched, unclaimed player can go back to the ordinary launch path.
        return player.isPassenger || seat.isRemoved || seat.isVehicle || !player.startRiding(seat, true) || player.vehicle !== seat
    }

    @JvmStatic
    fun isSliding(entity: Entity): Boolean = sessions[entity.uuid]?.entity === entity ||
        entity is ServerPlayer && RagdollSlideCompat.blocksMotion(entity)

    internal fun canLaunchRagdoll(player: ServerPlayer) = !player.isRemoved && !player.isVehicle &&
        !player.isShiftKeyDown && !isWearingDivingBoots(player) && !isHoldingCreativePhysicsStaff(player) &&
        player.uuid !in flights && player.uuid !in entryCooldown && motionOwner(player) == MotionOwner.FREE

    internal fun ragdollTransition(player: ServerPlayer, cooldown: Int) {
        if (player.uuid in sessions) return
        lastPos.remove(player.uuid)
        flights.remove(player.uuid)
        if (cooldown > 0) entryCooldown[player.uuid] = player.level().gameTime + cooldown
    }

    private fun beginSession(level: ServerLevel, entity: Entity, access: SlideSpaceAccess, swimming: Boolean,
                             start: Vec3, trajectory: SlideTrajectory, boxRad: Double?, offset: Double,
                             fromBar: Boolean): Boolean {
        if (entity.isRemoved || !entity.isAlive || entity.level() !== level || entity.uuid in sessions ||
            trajectory.duration <= 0.0 || !trajectory.duration.isFinite()) return false
        val player = entity as? ServerPlayer
        if (player != null && (RagdollSlideCompat.blocksEntry(player) || !fromBar && player.isPassenger)) return false
        val first = trajectory.samples.first()
        val feet = access.toWorld(first.position).subtract(.0, offset, .0)
        if (!feet.lengthSqr().isFinite() || first.position.distanceToSqr(start) > 4.0 ||
            !level.worldBorder.isWithinBounds(BlockPos.containing(feet))) return false
        val target = if (swimming) Pose.SWIMMING else Pose.SITTING
        if (!level.hasChunkAt(BlockPos.containing(feet)) || player != null &&
            !level.noCollision(player, player.getDimensions(target).makeBoundingBox(feet).deflate(.001))) return false
        if (isMobRider(entity) && !level.noBlockCollision(entity, entity.getDimensions(target).makeBoundingBox(feet).deflate(.001))) return false
        if (entity is InflatableBoat1x2Entity) {
            val dir = access.toWorldNormal(first.tangent)
            val yaw = Math.toDegrees(atan2(-dir.x, dir.z)).toFloat()
            val box = entity.placementBox(yaw).move(feet.subtract(entity.position()))
            if (!level.noBlockCollision(entity, box.deflate(1e-6))) return false
        }
        val oldPose = entity.pose
        val gravity = entity.isNoGravity
        val previousVehicle = entity.vehicle
        val previousPosition = entity.position()
        val oldMotion = entity.deltaMovement
        val sit = if (player != null && !swimming) spawnSit(level, player) ?: return false else null
        if (sit != null && !entity.startRiding(sit, true)) {
            sit.discard()
            if (previousVehicle != null && entity.vehicle !== previousVehicle) entity.startRiding(previousVehicle, true)
            entity.setPos(previousPosition)
            entity.deltaMovement = oldMotion
            return false
        }
        val session = Session(nextSessionId++, entity, player, trajectory, (access as? SubSlideSpaceAccess)?.sub?.uniqueId,
            (access as? ContraptionSlideSpaceAccess)?.entity, swimming, sit, level.gameTime, offset, boxRad, fromBar,
            if (fromBar) Pose.STANDING else oldPose, gravity, level)
        sessions[entity.uuid] = session
        flights.remove(entity.uuid)
        lastPos.remove(entity.uuid)
        applySample(session, access, first)
        if (interrupted(session)) return false
        if (player != null) {
            val origin = wireOffset(level, session)
            SlidePackets.sendTo(player, SlideTrajectoryPayload(session.id, session.startTick, swimming,
                session.subLevelId, session.contraption?.id, trajectory.samples.map { SlideSampleWire.from(it, origin) }))
            session.notified = true
        } else if (level.players().any { !it.isSpectator && it.distanceToSqr(entity) < VIEWER_RANGE_SQ }) {
            session.sentToClients = true
            sendEntityTrajectory(level, session, level.gameTime)
        }
        return true
    }

    private fun entityTrajectory(level: ServerLevel, session: Session, startGameTime: Long): net.omori_sunny.create_waterparked.network.SlideEntityTrajectoryPayload {
        val origin = wireOffset(level, session)
        return net.omori_sunny.create_waterparked.network.SlideEntityTrajectoryPayload(
            session.id, session.entity.id, startGameTime, session.subLevelId, session.contraption?.id,
            session.trajectory.samples.map { SlideSampleWire.from(it, origin) }
        )
    }

    private fun sendEntityTrajectory(level: ServerLevel, session: Session, startGameTime: Long) {
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayersInDimension(level, entityTrajectory(level, session, startGameTime))
        session.notified = true
    }

    fun syncRaftTo(boat: InflatableBoat1x2Entity, viewer: ServerPlayer) {
        val session = sessions[boat.uuid] ?: return
        if (session.entity !== boat || !session.sentToClients || viewer.level() !== boat.level()) return
        val level = viewer.serverLevel()
        val elapsed = (session.elapsed * 20.0).toInt()
        SlidePackets.sendTo(viewer, entityTrajectory(level, session, level.gameTime - elapsed))
        SlidePackets.sendTo(viewer, net.omori_sunny.create_waterparked.network.SlideEntitySyncPayload(session.id, elapsed, session.timeScale.toFloat()))
    }

    private fun spawnSit(level: ServerLevel, player: ServerPlayer): SlideSitEntity? {
        val sit = SlideSitEntity(ModEntityTypes.SLIDE_SIT, level)
        sit.setPos(player.position())
        sit.setDeltaMovement(Vec3.ZERO)
        return if (level.addFreshEntity(sit)) sit else null
    }

    private fun cleanupSit(session: Session, entity: Entity) {
        val sit = session.sit ?: return
        if (entity.vehicle === sit) entity.stopRiding()
        sit.discard()
    }

    // A published field exists even for dry edges. Its geometry revision covers both profiles,
    // handles, neighbours, sector layout and the two physical extensions.
    private fun scanEdges(level: ServerLevel, spaces: List<SlideSpaceAccess>, guides: RagdollGuideIndex? = null): ScanEdges {
        val bySpace = spaces.associateBy(ServerWaterSimulation::spaceKey)
        val result = ArrayList<ScanEdge>()
        for (field in ServerWaterSimulation.fields(level)) {
            val key = field.edge
            val access = bySpace[key.space] ?: continue
            val a = BlockPos.of(key.primaryStart)
            val b = BlockPos.of(key.primaryEnd)
            val first = access.getBlockEntity(a) as? WaterslideAnchorBlockEntity ?: continue
            val last = access.getBlockEntity(b) as? WaterslideAnchorBlockEntity ?: continue
            val curve = first.anchorPeerCurvesView[b] ?: continue
            if (!curve.isPrimary || last.anchorPeerCurvesView[a] == null || !WaterslideTrackMaterials.isWaterslide(curve)) continue
            val cached = geometry[key]
            val openStart = first.legCount() == 1
            val openEnd = last.legCount() == 1
            val (shape, bounds) = if (cached != null && cached.first == field.geometryRev &&
                cached.second.first.key.primaryDirection == key.primaryDirection &&
                cached.second.first.openStart == openStart && cached.second.first.openEnd == openEnd) cached.second else {
                val frames = ServerWaterSimulation.frames(key)
                if (frames.size < 2) continue
                val config = ServerWaterSimulation.sectors(key) ?: continue
                val frozen = FrozenEdge(key, frames, config, access.localGravity(), openStart, openEnd)
                var box = AABB(frames.first().center, frames.first().center)
                for (f in frames) box = box.minmax(AABB(f.center, f.center).inflate(f.radius * f.maxMultiplier + .5))
                if (geometry.size > 2048) geometry.clear()
                (frozen to box).also { geometry[key] = field.geometryRev to it }
            }
            guides?.add(access, shape, field.geometryRev)
            result += ScanEdge(access, curve, shape, bounds)
        }
        return ScanEdges(result)
    }

    private fun previousLocal(access: SlideSpaceAccess, world: Vec3): Vec3 = when (access) {
        is SubSlideSpaceAccess -> JOMLConversion.toMojang(access.sub.lastPose()
            .transformPositionInverse(JOMLConversion.toJOML(world), Vector3d()))
        is ContraptionSlideSpaceAccess -> access.entity.toLocalVector(world, 0f)
        else -> world
    }

    private val entryOrder = compareBy<SlideEntry> { it.fraction }.thenByDescending { it.inward }
        .thenByDescending { it.clearance }.thenBy { it.edge.shape.key.toString() }.thenBy { it.towardSecond }

    private fun inwardCrossing(before: Double, after: Double): Double? =
        if (before < .0 && after >= .0 && before.isFinite() && after.isFinite()) -before / (after - before) else null

    private fun findEntry(edges: ScanEdges, entity: Entity, before: Vec3, after: Vec3, velocity: Vec3,
                          dims: EntityDimensions, boxRadius: Double?, exclude: SlideSpace?,
                          departed: SlideEdgeKey? = null, firstScan: Boolean = false): SlideEntry? {
        var best: SlideEntry? = null
        val mob = isMobRider(entity)
        val deck = if (entity is InflatableBoat1x2Entity && entity.slidePose == null) RaftLaunch.under(entity) else null
        val worldDeck by lazy(LazyThreadSafetyMode.NONE) {
            if (deck == null || deck.space !is SlideSpace.SubLevel) null else
                rollerAccess(entity.level() as ServerLevel, deck)?.let {
                    deck.onMain(it.toWorld(deck.exit), it.toWorldNormal(deck.axis), it.toWorldNormal(Vec3(.0, 1.0, .0)))
                }
        }
        var freeMouth: SlideEntry? = null
        var ambiguous = false
        val candidates = if (entity is InflatableBoat1x2Entity) edges.nearby(after) else edges
        for (edge in candidates) {
            if (!mob && edge.shape.key == departed) continue
            val access = edge.access
            val launch = when {
                deck == null || access.space == deck.space -> deck
                access.space == SlideSpace.Main -> worldDeck ?: continue
                else -> continue
            }
            if (access.space == exclude || access is SubSlideSpaceAccess && isHoldingCreativePhysicsStaff(entity)) continue
            val start = previousLocal(access, before)
            val end = access.worldToLocal(after)
            val move = end.subtract(start)
            if (move.lengthSqr() !in 1e-12..100.0 || !edge.bounds.intersects(AABB(start, end).inflate(.001))) continue
            val shape = edge.shape
            val radius = access.localVector(after, Vec3(.0, boxRadius ?: dims.width * .5, .0)).length()
            if (radius <= .0 || !radius.isFinite()) continue
            if (mob) {
                val height = access.localVector(after, Vec3(.0, dims.height.toDouble(), .0)).length()
                val body = MobSlide(radius * 2, height, access.localGravity())
                val hit = body.hit(shape, start, end, access.worldNormalToLocal(entity.lookAngle), firstScan,
                    departed = departed,
                    flow = { ServerFlowViews.field(shape.key)?.signedSpeedAt(it) },
                    blocked = { GrabBarAttachment.blocksEntry(access.level, access, edge.curve, it, null) }) ?: continue
                val candidate = SlideEntry(edge, hit.towardSecond, hit.startT, hit.point, hit.tangent,
                    hit.fraction, hit.inward, hit.clearance, hit.arc)
                if (best?.let { entryOrder.compare(candidate, it) < 0 } != false) best = candidate
                continue
            }
            val boatPose = if (entity is InflatableBoat1x2Entity) {
                val pose = entity.slidePose ?: RaftPose.flat(entity.yRot)
                RaftPose.from(access.worldNormalToLocal(pose.forward), access.worldNormalToLocal(pose.up))
            } else null
            fun accept(hit: SlideEntry) {
                if (best?.let { entryOrder.compare(hit, it) >= 0 } == true) return
                if (GrabBarAttachment.blocksEntry(access.level, access, edge.curve, hit.towardSecond, hit.startT)) return
                best = hit
            }
            fun mouth(first: Boolean) {
                val frame = if (first) shape.frames.first() else shape.frames.last()
                val inward = if (first) frame.tangent else frame.tangent.scale(-1.0)
                if (boatPose != null) {
                    val hit = RaftSlideEntry.hit(frame, inward, start, end, boatPose, dims.width * .5, launch,
                        airborne = departed != null) {
                        GrabBarAttachment.blocksEntry(access.level, access, edge.curve, first, null)
                    } ?: return
                    if (hit.clearance < .0) {
                        if (access.level.gameTime % 40L == 0L) warnTightSlide(entity)
                        return
                    }
                    if (freeMouth != null) ambiguous = true
                    freeMouth = SlideEntry(edge, first, null, hit.point, inward, hit.fraction, hit.speed,
                        hit.clearance, if (first) .0 else shape.length, launch)
                    return
                }
                val a = start.subtract(frame.center).dot(inward)
                val b = end.subtract(frame.center).dot(inward)
                val tau = inwardCrossing(a, b) ?: return
                val point = start.lerp(end, tau)
                val local = access.localVector(access.toWorld(point), velocity.subtract(access.worldVelocityAt(point)))
                val speed = local.dot(inward)
                if (speed <= 1e-5) return
                val radial = point.subtract(frame.center)
                // Vanilla maps SITTING to standing dimensions. Project the two ends of
                // the seated capsule, rather than testing a single foot or a standing box.
                val half = if (entity is Player && entity.pose != Pose.SWIMMING)
                    (slideFeetOffset(false) - dims.width * .5).coerceAtLeast(.0) else .0
                val extent = access.localVector(after, Vec3(.0, half, .0))
                val margin = minOf(mouthClearance(frame, radial.add(extent), radius),
                    mouthClearance(frame, radial.subtract(extent), radius))
                if (margin < -.012) return
                accept(SlideEntry(edge, first, null, point, inward, tau, speed, margin, if (first) .0 else shape.length))
            }
            if (shape.openStart) mouth(true)
            if (shape.openEnd) mouth(false)
            if (launch?.projected == true) continue // only a real axial crossing can transfer spaces
            if (shape.placed.none { it.sector.material == SectorMaterial.OPEN }) continue
            val look = access.localVector(after, entity.lookAngle)
            for (i in 1..shape.frames.lastIndex) {
                val side = sideCrossing(edge, i, start, move, radius, velocity, look) ?: continue
                if (boatPose != null) {
                    // A non-null startT skips the axial guard. Let the hull projection decide which bars are in reach.
                    if (!RaftSlideEntry.topEntry(shape, side.primaryArc, side.point, move, boatPose, dims.width * .5) {
                            GrabBarAttachment.blocksEntry(access.level, access, edge.curve, it, null)
                        }) continue
                }
                accept(side)
            }
        }
        if (ambiguous) return null
        return listOfNotNull(freeMouth, best).minWithOrNull(entryOrder)
    }

    // Sample the projected body disk, not just the polar angle of its centre (undefined on axis).
    private fun mouthClearance(f: SlideCurveGeometry.Frame, radial: Vec3, radius: Double): Double {
        var clearance = Double.POSITIVE_INFINITY
        for (i in 0 until 24) {
            val angle = i * Math.PI / 12
            val x = radial.dot(f.lateral) + radius * Math.cos(angle)
            val y = radial.dot(f.up) + radius * Math.sin(angle)
            clearance = minOf(clearance, f.wall(atan2(y, x)) - Math.hypot(x, y))
        }
        return clearance
    }

    // Clip the continuous path to the finite axial span. Split at closest approach so an
    // outside -> outside high-speed crossing still brackets the first inward root.
    private fun sideCrossing(edge: ScanEdge, i: Int, start: Vec3, move: Vec3, radius: Double,
                             velocity: Vec3, look: Vec3): SlideEntry? {
        val shape = edge.shape
        val a = shape.frames[i - 1]
        val b = shape.frames[i]
        val axis = b.center.subtract(a.center)
        val len2 = axis.lengthSqr()
        if (len2 < 1e-12) return null
        val rel = start.subtract(a.center)
        val q0 = rel.dot(axis) / len2
        val dq = move.dot(axis) / len2
        var lo = .0
        var hi = 1.0
        if (abs(dq) < 1e-12) {
            if (q0 !in .0..1.0) return null
        } else {
            val enter = -q0 / dq
            val exit = (1.0 - q0) / dq
            lo = maxOf(lo, minOf(enter, exit))
            hi = minOf(hi, maxOf(enter, exit))
            if (hi <= lo) return null
        }
        val r0 = rel.subtract(axis.scale(q0))
        val dr = move.subtract(axis.scale(dq))
        if (dr.lengthSqr() < 1e-12) return null
        val near = (-r0.dot(dr) / dr.lengthSqr()).coerceIn(lo, hi)
        if (near <= lo) return null
        val outer = maxOf(a.radius * a.maxMultiplier, b.radius * b.maxMultiplier)
        if (r0.add(dr.scale(near)).lengthSqr() > outer * outer) return null
        fun arc(t: Double) = shape.arc[i - 1] + (shape.arc[i] - shape.arc[i - 1]) * (q0 + dq * t).coerceIn(.0, 1.0)
        fun gap(t: Double): Double {
            val f = shape.frame(arc(t))
            val r = r0.add(dr.scale(t))
            return r.length() + radius - f.wall(atan2(r.dot(f.up), r.dot(f.lateral)))
        }
        if (gap(lo) <= 0 || gap(near) > 0) return null
        hi = near
        repeat(18) {
            val mid = (lo + hi) * .5
            if (gap(mid) > 0) lo = mid else hi = mid
        }
        val point = start.add(move.scale(hi))
        val f = shape.frame(arc(hi))
        val radial = point.subtract(f.center)
        val angle = atan2(radial.dot(f.up), radial.dot(f.lateral))
        val half = Math.asin((radius / f.wall(angle)).coerceIn(.0, 1.0))
        for (j in -4..4) {
            val deg = Math.toDegrees(angle + half * j / 4).toFloat()
            if (WaterslideSectorLayout.sectorAt(shape.placed, deg)?.sector?.material != SectorMaterial.OPEN) return null
        }
        val local = edge.access.localVector(edge.access.toWorld(point), velocity.subtract(edge.access.worldVelocityAt(point)))
        val speed = -local.dot(radial.normalize())
        if (speed <= 1e-5) return null
        val gravity = edge.access.localGravity()
        val down = gravity.subtract(f.tangent.scale(gravity.dot(f.tangent)))
        if (down.lengthSqr() < 1e-9 || shape.interval(atan2(down.dot(f.up), down.dot(f.lateral))) == null) return null
        val along = local.dot(f.tangent)
        val slope = gravity.dot(f.tangent)
        val direction = when {
            abs(along) >= .5 -> along
            abs(slope) > .01 -> slope
            else -> ServerFlowViews.field(shape.key)?.signedSpeedAt(arc(hi))?.takeIf { abs(it) > .01 }
                ?: look.dot(f.tangent).takeIf { abs(it) > .1 } ?: along
        }
        if (abs(direction) < 1e-5) return null
        val tangent = if (direction > 0) f.tangent else f.tangent.scale(-1.0)
        return SlideEntry(edge, direction > 0, f.t, point, tangent, hi, speed, f.wall(angle) - radius, arc(hi))
    }

    private fun warnTightSlide(entity: Entity) {
        entity.passengers.filterIsInstance<ServerPlayer>().forEach {
            it.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.create_waterparked.raft_too_wide"), true)
        }
    }

    private fun raftClearance(access: SlideSpaceAccess, entity: Entity, edges: List<ScanEdge>): RaftClearance? {
        if (entity !is InflatableBoat1x2Entity) return null
        val clearance = RaftClearance(entity)
        for (edge in edges) if (edge.access.space == access.space) clearance.add(edge.shape.frames, edge.shape.sectors)
        return clearance
    }

    private fun safeTrajectory(entity: Entity, trajectory: SlideTrajectory, clearance: RaftClearance?): SlideTrajectory? {
        if (clearance == null) return trajectory
        val blocked = trajectory.samples.indexOfFirst { it.inTube && !clearance.fits(it) }
        if (blocked < 0) return trajectory
        warnTightSlide(entity)
        if (blocked < 2) {
            entryCooldown[entity.uuid] = entity.level().gameTime + 20
            return null
        }
        return RaftClearance.stopped(trajectory.samples.take(blocked))
    }

    internal fun stale(sample: SlideSample): Boolean {
        if (!sample.inTube) return false
        val key = sample.flowEdge ?: return false // unassigned junction interval
        val current = ServerFlowViews.field(key) ?: return true
        if (current.generation != sample.flowGeneration || current.primaryDirection != key.primaryDirection) return true
        // A dry body can be above an existing film. A non-null run records actual contact.
        return sample.flowRun != null && current.sample(sample.arc)?.runId != sample.flowRun
    }

    internal fun rebuildAt(access: SlideSpaceAccess, sample: SlideSample, width: Double, height: Double,
                           radius: Double, response: FlowResponse, feetOffset: Double = height / 2.0,
                           launch: RaftLaunch? = null, raft: RaftClearance? = null, mob: Boolean = false): SlideTrajectory? {
        val key = sample.flowEdge ?: return null
        if (key.space != ServerWaterSimulation.spaceKey(access) || ServerFlowViews.field(key) == null) return null
        val a = BlockPos.of(key.primaryStart)
        val b = BlockPos.of(key.primaryEnd)
        val be = access.getBlockEntity(a) as? WaterslideAnchorBlockEntity ?: return null
        val raw = be.anchorPeerCurvesView[b] ?: return null
        val curve = if (raw.isPrimary) raw else raw.secondary() ?: return null
        if (!WaterslideTrackMaterials.isWaterslide(curve) || access.getBlockEntity(b) !is WaterslideAnchorBlockEntity) return null
        val frames = ServerWaterSimulation.frames(key)
        val near = frames.minByOrNull { it.center.distanceToSqr(sample.tubeCenter) } ?: return null
        if (near.center.distanceToSqr(sample.tubeCenter) > 1.0) return null
        val velocity = sample.tangent.scale(sample.speed)
        return PhysicsSlideTrajectoryBuilder.build(access, curve, velocity.dot(near.tangent) >= 0.0,
            near.t, sample.position, velocity, width, height, poseRad = radius, response = response,
            feetOffset = feetOffset, launch = launch?.takeIf { it.live(access) }, raft = raft, mob = mob)
    }

    private fun tickSession(level: ServerLevel, session: Session, edges: ScanEdges, remaining: Double = 1.0) {
        if (interrupted(session)) return
        val entity = session.entity
        val player = session.player
        val sit = session.sit
        val access = session.access(level)
        if (access == null || player != null && (player.isShiftKeyDown || player.isSpectator || player.abilities.flying ||
                player.isFallFlying || session.subLevelId != null && isHoldingCreativePhysicsStaff(player))) {
            endSession(session, SlideEndReason.CANCELLED)
            return
        }
        if (player == null) {
            val visible = level.players().any { !it.isSpectator && it.distanceToSqr(entity) < VIEWER_RANGE_SQ }
            if (visible && !session.sentToClients) {
                sendEntityTrajectory(level, session, level.gameTime - (session.elapsed * 20.0).toLong())
            }
            session.sentToClients = visible // no audience suppresses packets, not simulation
        }
        val now = session.trajectory.sampleAt(session.elapsed)
        val mob = isMobRider(entity)
        if (session.raftLaunch?.cleared(now.sample.center) == true) session.raftLaunch = null
        val future = session.trajectory.sampleAt(session.elapsed + STEP)
        if (now.sample.inTube && (now.index..future.index).any { stale(session.trajectory.samples[it]) }) {
            val dims = entityDimensions(entity)
            val raft = raftClearance(access, entity, edges)
            // A connector has no field of its own. Rebuild from the adjoining edge without
            // jumping to its first sample (which could skip an attachment or a closed door).
            val seed = if (mob && now.sample.flowEdge == null) now.sample.copy(flowEdge =
                (now.index..future.index).firstNotNullOfOrNull { session.trajectory.samples[it].flowEdge }) else now.sample
            val rebuilt = rebuildAt(access, seed, dims.width.toDouble(), solverHeight(entity, dims, session.swimmingPose),
                session.boxRad ?: dims.width * .5, FlowResponse.forEntity(entity), session.centreOffset, session.raftLaunch, raft, mob)?.let {
                safeTrajectory(entity, it, raft)
            }
            if (rebuilt == null || rebuilt.duration <= .0 || rebuilt.samples.first().position.distanceToSqr(now.sample.position) > .25) {
                val key = seed.flowEdge
                val pending = mob && key != null && geometry[key]?.let {
                    ServerWaterSimulation.pendingEdge(key, level.gameTime, it.first)
                } == true
                if (++session.pausedTicks > (if (pending) 10 else 5)) return endSession(session, SlideEndReason.CANCELLED)
                session.timeScale = 0.0
                session.targetScale = 0.0
                applySample(session, access, now.sample)
                if (interrupted(session)) return
                sync(session)
                return
            }
            if (!startPlaybackSegment(session, access, rebuilt)) return
        }
        session.pausedTicks = 0
        val from = session.trajectory.sampleAt(session.elapsed).sample
        val to = session.trajectory.sampleAt(session.elapsed + 0.05).sample
        val targetScale = SlideAttachmentManager.planAdvance(level, entity, from, to).coerceIn(.0, 1.0)
        session.targetScale = targetScale
        val ease = if (targetScale < session.timeScale) .5 else .25
        val eased = session.timeScale + (targetScale - session.timeScale) * ease
        session.timeScale = if (targetScale - eased < .001) targetScale else minOf(eased, targetScale)
        val step = STEP * minOf(remaining, session.timeScale)
        val path = session.trajectory
        val oldTime = session.elapsed
        val newTime = minOf(oldTime + step, path.duration)
        session.elapsed = newTime
        val at = path.sampleAt(newTime)
        val previousFeet = session.lastFeet
        val previousVelocity = worldVelocity(access, from, session.timeScale)
        applySample(session, access, at.sample)
        if (interrupted(session)) return
        if (newTime > oldTime && CrossBladePass.present(level)) {
            val abort = CrossBladePass.commitRide(level, access, entity, path, oldTime, newTime)
            if (interrupted(session, abort)) return
        }
        val velocity = worldVelocity(access, at.sample, session.timeScale)
        if (!from.inTube || session.state == SlideEntryState.AIRBORNE) {
            if (!session.poolHit) session.poolHit = poolImpact(level, previousFeet, session.lastFeet,
                previousVelocity, velocity, session.id)
            if (session.poolHit && !inFluid(level, session.lastFeet) && velocity.y > 0) session.poolHit = false
        }
        if (entity is InflatableBoat1x2Entity && from.inTube && !at.sample.inTube) {
            session.raftDeparture = path.samples.lastOrNull { it.inTube && it.flowEdge != null }?.flowEdge
        }
        if (mob && from.inTube && !at.sample.inTube) session.mobDeparture = at.sample.flowEdge ?: from.flowEdge
        if (!at.sample.inTube && !session.poolHit && step > 0 &&
            (mob || entity is InflatableBoat1x2Entity || edges.any { it.access.space != access.space })) {
            val previous = previousFeet.add(.0, session.centreOffset, .0)
            val current = session.lastFeet.add(.0, session.centreOffset, .0)
            val dims = entityDimensions(entity)
            val body = if (entity is InflatableBoat1x2Entity) Math.hypot(dims.width.toDouble(), dims.height.toDouble()) * .5 else session.boxRad
            val departed = session.raftDeparture ?: session.mobDeparture
            val hit = findEntry(edges, entity, previous, current, velocity, dims, body,
                if (departed == null) access.space else null, departed)
            if (hit != null) {
                // A live transfer attempt is not a free exit even when its next path cannot be built.
                if (player != null && path.openExit != null && at.index >= path.openExit.sampleIndex)
                    session.checkedExit = path.openExit
                val next = hit.edge.access
                val raft = raftClearance(next, entity, edges)
                val solverRadius = hit.solverRadius(raft, body)
                val local = hit.raftVelocity(raft) ?: next.localVector(next.toWorld(hit.point), velocity.subtract(next.worldVelocityAt(hit.point)))
                val path = PhysicsSlideTrajectoryBuilder.build(next, hit.edge.curve, hit.towardSecond, hit.startT,
                    hit.point, local, dims.width.toDouble(), solverHeight(entity, dims, session.swimmingPose),
                    poseRad = solverRadius ?: dims.width * .5, response = FlowResponse.forEntity(entity),
                    feetOffset = session.centreOffset, raft = raft, mob = mob)
                    ?.let { safeTrajectory(entity, it, raft) }
                if (path != null && path.duration > .0 && path.samples.first().position.distanceToSqr(hit.point) < 4.0) {
                    clearStick(entity)
                    sit?.let(::clearStick)
                    session.boxRad = solverRadius
                    session.raftLaunch = null
                    session.raftDeparture = null
                    session.mobDeparture = null
                    startPlaybackSegment(session, next, path)
                    return
                }
            }
        }
        // A swept transfer takes precedence. Do not wait for the end of the ballistic tail.
        if (player != null && !at.sample.inTube && step > .0 && !session.poolHit &&
            path.openExit != null && RagdollSlideCompat.exitEnabled && ModConfig.ragdollOnSlideExit() &&
            readyForExit(session, player, access, edges, at, velocity))
            return endSession(session, SlideEndReason.EXITED, velocity)
        if (session.elapsed >= session.trajectory.duration) return endSession(session, session.trajectory.endReason)
        sync(session)
    }

    private fun sameRider(session: Session, player: ServerPlayer): Boolean =
        session.teleportAtStart != null && session.teleportAtStart ==
            (player.connection as? ServerTeleportAccessor)?.`waterparked$getTeleportId`() &&
            player.level() === session.level && player.isAlive && !player.isRemoved && !player.hasDisconnected() &&
            !player.isChangingDimension && session.level.server.playerList.getPlayer(player.uuid) === player

    private fun readyForExit(session: Session, player: ServerPlayer, access: SlideSpaceAccess, edges: ScanEdges,
                             at: SlideTrajectory.AtTime, velocity: Vec3): Boolean {
        val path = session.trajectory
        val exit = path.openExit ?: return false
        if (session.checkedExit === exit || at.index < exit.sampleIndex || path.landedOnSlide ||
            !sameRider(session, player) || player.position() != session.lastFeet || player.isVehicle ||
            player.isShiftKeyDown || player.isSleeping || player.isFallFlying || player.abilities.flying ||
            player.isSpectator || isWearingDivingBoots(player) || isHoldingCreativePhysicsStaff(player) ||
            !velocity.lengthSqr().isFinite() || velocity.lengthSqr() <= 1e-12) return false
        val key = path.samples[exit.sampleIndex].flowEdge ?: return false
        if (key.space != ServerWaterSimulation.spaceKey(access)) return false
        val shape = edges.firstOrNull { it.shape.key == key }?.shape ?: return false
        val field = ServerFlowViews.field(key) ?: return false
        val frame = if (exit.first) shape.frames.first() else shape.frames.last()
        val outward = if (exit.first) frame.tangent.reverse() else frame.tangent
        val open = if (exit.first) shape.openStart else shape.openEnd
        val feet = session.lastFeet
        val standing = player.getDimensions(Pose.STANDING).makeBoundingBox(feet)
        val body = SlideExit.body(standing.minmax(player.boundingBox), feet, player.yBodyRot,
            player.getSwimAmount(1f), if (player.isInWater) player.xRot else 0f)
        if (!SlideExit.cleared(body, frame.center, outward, access::worldToLocal)) return false
        session.checkedExit = exit
        if (!exit.eligible(path, at, shape.key, field.geometryRev, open, frame.center, outward,
                (frame.radius * frame.maxMultiplier).toDouble() + player.bbWidth * .5) ||
            !session.level.noCollision(player, standing.deflate(.001))) return false

        // The solver knows same-space re-entry. Another carrier can move into the remaining
        // flight since the path was built; also test the live openings before giving up control.
        val otherSpaces = edges.filter { it.access.space != access.space }
        if (otherSpaces.isNotEmpty()) {
            val candidates = ScanEdges(otherSpaces)
            val dims = entityDimensions(player)
            var previous = access.toWorld(at.sample.position)
            for (i in at.index + 1..path.samples.lastIndex) {
                val sample = path.samples[i]
                val next = access.toWorld(sample.position)
                val speed = worldVelocity(access, sample, session.timeScale)
                val parts = kotlin.math.ceil(previous.distanceTo(next) / 6.0).toInt().coerceIn(1, 32)
                val start = previous
                for (part in 1..parts) {
                    val point = if (part == parts) next else start.lerp(next, part.toDouble() / parts)
                    if (findEntry(candidates, player, previous, point, speed, dims, null, null) != null) return false
                    previous = point
                }
            }
        }
        return true
    }

    private fun worldVelocity(access: SlideSpaceAccess, sample: SlideSample, timeScale: Double,
                              velocity: Vec3 = sample.tangent.scale(sample.speed)): Vec3 =
        access.worldVector(sample.position, velocity.scale(timeScale)).add(access.worldVelocityAt(sample.position))

    private fun applySample(session: Session, access: SlideSpaceAccess, sample: SlideSample) {
        val entity = session.entity
        val level = session.level
        val feet = access.toWorld(sample.position).subtract(.0, session.centreOffset, .0)
        session.state = when {
            !sample.inTube -> SlideEntryState.AIRBORNE
            session.timeScale == .0 -> SlideEntryState.PAUSED_AT_DOOR
            else -> SlideEntryState.RIDING
        }
        session.lastFeet = feet
        if (entity is LivingEntity) {
            entity.pose = if (session.swimmingPose) Pose.SWIMMING else Pose.SITTING
            entity.setNoGravity(true)
            entity.isSprinting = false
        }
        bindToSpace(entity, session.sit, session.subLevel(level), access.worldToLocal(feet))
        entity.setPos(feet)
        session.sit?.setPos(feet)
        entity.deltaMovement = worldVelocity(access, sample, session.timeScale).scale(1.0 / 20.0)
        val tan = access.toWorldNormal(sample.tangent)
        if (!holdsEntryLook(level, session)) applyRotation(entity, tan)
        if (entity is InflatableBoat1x2Entity) {
            entity.slidePose = RaftPose.from(tan, access.toWorldNormal(sample.up), entity.slidePose)
            entity.passengers.forEach { entity.positionRider(it) }
        }
        entity.fallDistance = 0f
        SlideAttachmentManager.commitPass(level, entity, sample)
    }

    private fun sync(session: Session) {
        val level = session.level
        val interval = if (session.timeScale < 1.0 || session.targetScale < 1.0) 1L else 20L
        if (level.gameTime - session.lastSyncTick < interval) return
        session.lastSyncTick = level.gameTime
        val elapsed = (session.elapsed * 20.0).toInt()
        if (session.player != null) SlidePackets.sendTo(session.player, SlideSyncPayload(
            session.id, elapsed, session.timeScale.toFloat()))
        else if (session.sentToClients) net.neoforged.neoforge.network.PacketDistributor.sendToPlayersInDimension(
            level, net.omori_sunny.create_waterparked.network.SlideEntitySyncPayload(
                session.id, elapsed, session.timeScale.toFloat()))
    }

    private fun startPlaybackSegment(session: Session, access: SlideSpaceAccess, path: SlideTrajectory): Boolean {
        val level = session.level
        session.trajectory = path
        session.elapsed = 0.0
        session.subLevelId = (access as? SubSlideSpaceAccess)?.sub?.uniqueId
        session.contraption = (access as? ContraptionSlideSpaceAccess)?.entity
        applySample(session, access, path.samples.first())
        if (interrupted(session)) return false
        val player = session.player
        if (player != null) {
            val origin = wireOffset(level, session)
            SlidePackets.sendTo(player, SlideSegmentPayload(session.id, level.gameTime, session.subLevelId,
                session.contraption?.id, path.samples.map { SlideSampleWire.from(it, origin) }))
        } else if (session.sentToClients) sendEntityTrajectory(level, session, level.gameTime)
        return true
    }

    // An attachment may synchronously kill, dismount, discard, move or replace the rider. Never replay
    // the exit pose/velocity in that case: the event handler (not this trajectory) owns its location.
    private fun interrupted(session: Session, abort: Boolean = false): Boolean {
        val entity = session.entity
        if (sessions[entity.uuid] !== session) return true
        if (!abort && entity.isAlive && !entity.isRemoved && entity.level() === session.level &&
            entity.vehicle === session.sit && session.sit?.isRemoved != true &&
            (entity !is ServerPlayer || !RagdollSlideCompat.blocksMotion(entity))) return false
        flights.remove(entity.uuid)
        detach(session)
        finishInterrupted(session)
        return true
    }

    private fun finishInterrupted(session: Session) {
        val entity = session.entity
        if (entity.uuid !in sessions && entity.isAlive && !entity.isRemoved) restoreEntity(session, session.originalPose)
        if (session.notified) {
            val player = session.player
            if (player == null) sendEntityEnd(session)
            else if (!player.hasDisconnected()) {
                val feet = player.position()
                SlidePackets.sendTo(player, SlideEndPayload(session.id, SlideEndReason.CANCELLED.ordinal.toByte(),
                    feet.x.toFloat(), feet.y.toFloat(), feet.z.toFloat(), 0f, 0f, 0f))
            }
        }
    }

    private fun detach(session: Session) {
        val entity = session.entity
        if (!sessions.remove(entity.uuid, session)) return
        lastPos.remove(entity.uuid)
        SlideAttachmentManager.endPass(entity)
        cleanupSit(session, entity)
        clearStick(entity)
    }

    private fun sendEntityEnd(session: Session) = net.neoforged.neoforge.network.PacketDistributor.sendToPlayersInDimension(
        session.level, net.omori_sunny.create_waterparked.network.SlideEntityEndPayload(session.id))

    private fun endSession(session: Session, reason: SlideEndReason, exitVelocity: Vec3? = null) {
        val level = session.level
        val entity = session.entity
        val player = session.player
        val sample = session.trajectory.sampleAt(session.elapsed).sample
        val cancelled = reason == SlideEndReason.CANCELLED
        // Capture before dismount: vanilla may reposition the passenger during stopRiding().
        val rawFeet = if (cancelled) entity.position() else session.lastFeet
        val velocity = exitVelocity ?: session.access(level)?.let { access ->
            val local = if (cancelled) sample.tangent.scale(sample.speed) else session.trajectory.exitVelocity
            worldVelocity(access, sample, session.timeScale, local)
        } ?: entity.deltaMovement.scale(20.0)
        detach(session)
        if (exitVelocity != null && player != null && (!sameRider(session, player) || player.isPassenger ||
                player.uuid in sessions || RagdollSlideCompat.blocksMotion(player))) return finishInterrupted(session)
        val (feet, exitPose) = resolveSafeExitPose(level, entity, rawFeet, session.originalPose)
        entity.setPos(feet)
        restoreEntity(session, exitPose)
        entity.setPos(feet)
        // SPR rejects passengers and seats asynchronously. Only an unclaimed launch may keep
        // ordinary velocity; never schedule a second flight for a pending or mounted body.
        val ordinary = if (exitVelocity != null && player != null && feet == rawFeet && canLaunchRagdoll(player)) {
            player.deltaMovement = Vec3.ZERO
            SlideExit.handoff(velocity) { RagdollSlideCompat.tryStartAtExit(player, it) }
        } else velocity
        if (ordinary == null) {
            if (player != null && !player.hasDisconnected() && player.level() === level) {
                val end = player.position()
                SlidePackets.sendTo(player, SlideEndPayload(session.id, reason.ordinal.toByte(),
                    end.x.toFloat(), end.y.toFloat(), end.z.toFloat(), 0f, 0f, 0f))
            }
            return
        }
        entity.deltaMovement = ordinary.scale(1.0 / 20.0)
        if (entity is InflatableBoat1x2Entity) {
            entity.xRot = 0f
            entity.passengers.forEach { entity.positionRider(it) }
            entity.hurtMarked = true
        }
        if (!session.poolHit && !inFluid(level, feet)) flights[entity.uuid] = Flight(level.dimension(), entity.id,
            level.gameTime + 100L, feet, velocity, session.id)
        val cooldown = if (cancelled) ModConfig.slideCancelCooldownTicks().coerceAtLeast(1) else 4
        entryCooldown[entity.uuid] = level.gameTime + cooldown
        if (player == null) sendEntityEnd(session) else SlidePackets.sendTo(player, SlideEndPayload(
            session.id, reason.ordinal.toByte(), feet.x.toFloat(), feet.y.toFloat(), feet.z.toFloat(),
            velocity.x.toFloat(), velocity.y.toFloat(), velocity.z.toFloat()))
    }

    private fun inFluid(level: ServerLevel, feet: Vec3): Boolean {
        val pos = BlockPos.containing(feet)
        if (!level.hasChunkAt(pos)) return false
        val fluid = level.getFluidState(pos)
        return !fluid.isEmpty && feet.y <= pos.y + fluid.getHeight(level, pos) + .001
    }

    private fun tickFlights(level: ServerLevel) {
        val iterator = flights.entries.iterator()
        while (iterator.hasNext()) {
            val (uuid, flight) = iterator.next()
            if (flight.dimension != level.dimension()) continue
            val entity = level.getEntity(uuid)
            if (entity == null || entity.id != flight.id || !entity.isAlive || entity.isPassenger ||
                level.gameTime > flight.until || flight.feet.distanceToSqr(entity.position()) > 100.0) {
                iterator.remove()
                continue
            }
            val feet = entity.position()
            if (poolImpact(level, flight.feet, feet, flight.velocity, flight.velocity, flight.source) ||
                entity.onGround() || inFluid(level, feet)) iterator.remove()
            else {
                flight.feet = feet
                flight.velocity = entity.deltaMovement.scale(20.0)
            }
        }
    }

    private fun poolImpact(level: ServerLevel, from: Vec3, to: Vec3, before: Vec3, after: Vec3, id: Long): Boolean {
        if (from.y <= to.y || !level.hasChunksAt(BlockPos.containing(from), BlockPos.containing(to))) return false
        val hit = level.clip(ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY,
            net.minecraft.world.phys.shapes.CollisionContext.empty()))
        if (hit.type != HitResult.Type.BLOCK || hit.direction != Direction.UP) return false
        val pos = hit.blockPos
        val fluid = level.getFluidState(pos)
        if (fluid.isEmpty) return false
        val height = pos.y + fluid.getHeight(level, pos).toDouble()
        if (from.y <= height || to.y > height || abs(hit.location.y - height) > .002) return false
        val fraction = (from.y - height) / (from.y - to.y)
        val velocity = before.lerp(after, fraction)
        if (velocity.y >= .0 || !velocity.lengthSqr().isFinite()) return false
        val source = SlideFxSource(ServerWaterSimulation.spaceKey(MainSlideSpaceAccess(level)), id, level.gameTime,
            level.gameTime, hit.location, velocity, FluidTraits.resolve(FluidStack(fluid.type, 1)),
            (-velocity.y / 16.0).coerceIn(.0, 1.0), normal = Vec3(.0, 1.0, .0))
        ServerFxEvents.offer(SlideFxEvent.Splash(source, SplashKind.POOL_IMPACT))
        return true
    }

    private fun wireOffset(level: ServerLevel, session: Session): Vec3? =
        session.subLevel(level)?.let { Vec3.atLowerCornerOf(it.getPlot().getCenterBlock()) }

    private fun bindToSpace(
        entity: Entity,
        sit: SlideSitEntity?,
        sub: ServerSubLevel?,
        localPos: Vec3
    ) {
        if (sub == null) return
        (entity as? EntityStickExtension)?.`sable$setPlotPosition`(localPos)
        (entity as? EntityMovementExtension)?.`sable$setTrackingSubLevel`(sub)
        if (sit != null) {
            (sit as? EntityStickExtension)?.`sable$setPlotPosition`(localPos)
            (sit as? EntityMovementExtension)?.`sable$setTrackingSubLevel`(sub)
        }
    }

    private fun clearStick(entity: Entity) {
        (entity as? EntityStickExtension)?.`sable$setPlotPosition`(null)
        (entity as? EntityMovementExtension)?.`sable$setTrackingSubLevel`(null)
    }

    private fun restoreEntity(session: Session, forcedPose: Pose? = null) {
        val entity = session.entity
        if (entity is InflatableBoat1x2Entity) entity.slidePose = null
        if (entity is LivingEntity) {
            entity.setNoGravity(session.originalNoGravity)
            val (safePos, safePose) = if (forcedPose != null) entity.position() to forcedPose
                else resolveSafeExitPose(entity.level(), entity, entity.position(), session.originalPose)
            if (safePos !== entity.position()) entity.setPos(safePos)
            entity.pose = safePose
            entity.refreshDimensions()
        }
        entity.fallDistance = 0f
    }

    private fun poseToWorldBox(access: SlideSpaceAccess, local: AABB): AABB {
        var minX = Double.MAX_VALUE
        var minY = Double.MAX_VALUE
        var minZ = Double.MAX_VALUE
        var maxX = -Double.MAX_VALUE
        var maxY = -Double.MAX_VALUE
        var maxZ = -Double.MAX_VALUE
        for (i in 0 until 8) {
            val w = access.toWorld(
                Vec3(
                    if (i and 1 == 0) local.minX else local.maxX,
                    if (i and 2 == 0) local.minY else local.maxY,
                    if (i and 4 == 0) local.minZ else local.maxZ
                )
            )
            minX = minOf(minX, w.x)
            minY = minOf(minY, w.y)
            minZ = minOf(minZ, w.z)
            maxX = maxOf(maxX, w.x)
            maxY = maxOf(maxY, w.y)
            maxZ = maxOf(maxZ, w.z)
        }
        return AABB(minX, minY, minZ, maxX, maxY, maxZ)
    }

    private fun isWearingDivingBoots(entity: Entity): Boolean {
        if (entity !is LivingEntity) return false
        val worn = DivingBootsItem.getWornItem(entity)
        return !worn.isEmpty && worn.item is DivingBootsItem
    }

    private fun isHoldingCreativePhysicsStaff(entity: Entity): Boolean {
        if (entity !is LivingEntity) return false
        return isCreativePhysicsStaff(entity.mainHandItem) ||
            isCreativePhysicsStaff(entity.offhandItem)
    }

    private fun isCreativePhysicsStaff(stack: ItemStack): Boolean {
        if (stack.isEmpty) return false
        return BuiltInRegistries.ITEM.getKey(stack.item) == CREATIVE_PHYSICS_STAFF
    }

    // The solver probes upward from the path point. A seat pivot is already above the feet.
    private fun solverHeight(entity: Entity, dims: EntityDimensions, swimming: Boolean): Double =
        if (entity is Player && !swimming) slideFeetOffset(false) else dims.height.toDouble()

    private fun entityDimensions(entity: Entity): EntityDimensions =
        if (entity is LivingEntity) entity.getDimensions(entity.getPose())
        else entity.getDimensions(Pose.STANDING)

    class SlideMouth(
        val access: SlideSpaceAccess,
        val localPos: Vec3,
        @JvmField val worldPos: Vec3,
        @JvmField val worldTangent: Vec3,
        @JvmField val radius: Float,
        val curve: com.simibubi.create.content.trains.track.BezierConnection,
        val towardSecond: Boolean
    )

    @JvmStatic
    fun allSlideMouths(level: ServerLevel): List<SlideMouth> {
        val out = ArrayList<SlideMouth>()
        for (edge in scanEdges(level, ServerWaterSimulation.accesses(level))) {
            val access = edge.access
            fun add(first: Boolean) {
                val frame = if (first) edge.shape.frames.first() else edge.shape.frames.last()
                val inward = if (first) frame.tangent else frame.tangent.scale(-1.0)
                out += SlideMouth(access, frame.center, access.toWorld(frame.center), access.toWorldNormal(inward),
                    frame.radius * frame.maxMultiplier, edge.curve, first)
            }
            if (edge.shape.openStart) add(true)
            if (edge.shape.openEnd) add(false)
        }
        return out
    }

    @JvmStatic
    fun isRivetOnSlideWall(level: ServerLevel, pos: BlockPos): Boolean {
        val point = Vec3.atCenterOf(pos)
        val spaces = ArrayList<SlideSpaceAccess>()
        spaces += MainSlideSpaceAccess(level)
        SubLevelContainer.getContainer(level)?.allSubLevels?.forEach { raw ->
            val sub = raw as? ServerSubLevel ?: return@forEach
            spaces += SubSlideSpaceAccess(level, sub)
        }
        for (access in spaces) {
            for (anchorPos in ContraptionSlideSpaces.anchorPositions(access)) {
                val be = access.getBlockEntity(anchorPos) as? WaterslideAnchorBlockEntity ?: continue
                for (raw in be.anchorPeerCurvesView.values) {
                    val bc = if (raw.isPrimary) raw else raw.secondary()
                    if (!WaterslideTrackMaterials.isWaterslide(bc)) continue
                    val a = bc.bePositions.getFirst()
                    val b = bc.bePositions.getSecond()
                    val r0 = SlideCurveGeometry.radiusAt(access, a)
                    val r1 = SlideCurveGeometry.radiusAt(access, b)
                    val frames = SlideCurveGeometry.sampleFrames(access, bc, r0, r1, 0.5, false)
                    for (i in 0 until frames.size - 1) {
                        val fa = frames[i]
                        val fb = frames[i + 1]
                        val ab = fb.center.subtract(fa.center)
                        val lenSq = ab.lengthSqr()
                        if (lenSq < 1.0E-9) continue
                        val t = ((point.subtract(fa.center)).dot(ab) / lenSq).coerceIn(0.0, 1.0)
                        val closest = fa.center.add(ab.scale(t))
                        val radius = Mth.lerp(t.toDouble(), fa.radius.toDouble(), fb.radius.toDouble()) *
                            maxOf(fa.maxMultiplier, fb.maxMultiplier)
                        if (point.distanceTo(closest) <= radius + 0.4) return true
                    }
                }
            }
        }
        return false
    }

    private fun holdsEntryLook(level: ServerLevel, session: Session): Boolean =
        session.keepEntryLook && level.gameTime - session.startTick < ENTRY_LOOK_TICKS

    private fun applyRotation(entity: Entity, tangent: Vec3) {
        val horiz = sqrt(tangent.x * tangent.x + tangent.z * tangent.z)
        val yaw = Math.toDegrees(atan2(-tangent.x, tangent.z)).toFloat()
        val pitch = Math.toDegrees(atan2(-tangent.y, horiz)).toFloat()
        entity.setYRot(yaw)
        entity.setXRot(pitch)
        entity.setYHeadRot(yaw)
        if (entity is LivingEntity) entity.setYBodyRot(yaw)
    }
}
