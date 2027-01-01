package net.omori_sunny.create_waterparked.compat.ragdoll

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.Pose
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import net.neoforged.bus.api.Event
import net.neoforged.bus.api.ICancellableEvent
import net.neoforged.fml.ModList
import net.neoforged.neoforge.network.PacketDistributor
import net.omori_sunny.create_waterparked.network.SlideBodySeatPayload
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.CrossBladePass
import net.omori_sunny.create_waterparked.game.flow.api.ServerFlowViews
import net.omori_sunny.create_waterparked.game.flow.solver.FrozenEdge
import net.omori_sunny.create_waterparked.game.physics.ContraptionSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.PlayerSlideController
import net.omori_sunny.create_waterparked.game.physics.SlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.SubSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.slideFeetOffset
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation
import java.util.UUID
import kotlin.math.cos
import kotlin.math.sin

/** Logical server thread only. Disabled hot paths read one nullable reference, never the config or mod list. */
internal object RagdollSlideCompat {
    private class State(val bridge: RagdollBridge, val part: Block, val mobPart: Block?, var limit: Int,
                        var beta: Boolean, var exit: Boolean) {
        val rides = LinkedHashMap<UUID, Ride>() // the same slot covers queued and mounted bodies
        val departed = HashMap<UUID, Departure>()
        val index = RagdollGuideIndex()
        val budget = LaunchBudget()
        val reservations = LaunchReservations()
        val constraints = RagdollConstraints()
        var launching: Launch? = null
        var physicsFault: Throwable? = null
        var lastAttempt: Pair<UUID, Int>? = null
        var attempts = 0L
        var accepted = 0L
        var limited = 0L
        var rejected = 0L
        var projections = 0L
    }

    // A free exit has no guide. It still owns its queue slot up to the confirmed seat.
    private class Launch(val player: ServerPlayer, val edge: GuideEdge?, val feet: Vec3, val entryFeet: Vec3,
                         val speedLimit: Double) {
        val level = player.serverLevel()
        val container = SubLevelContainer.getContainer(level)
        val tick = level.server.tickCount
        val id = player.uuid
        val protection = LaunchProtection(player)
        var start: ICancellableEvent? = null
        fun connected() = player.uuid == id && player.level() === level && player.isAlive && !player.isRemoved &&
            level.server.playerList.getPlayer(id) === player && !player.hasDisconnected()
        fun unchanged() = connected() && level.server.tickCount == tick && player.position() == feet &&
            PlayerSlideController.canLaunchRagdoll(player)
        fun sameSpace() = container != null && SubLevelContainer.getContainer(level) === container &&
            when (val access = edge?.access) {
                is SubSlideSpaceAccess -> !access.sub.isRemoved && container.getSubLevel(access.sub.uniqueId) === access.sub
                is ContraptionSlideSpaceAccess -> !access.entity.isRemoved && level.getEntity(access.entity.id) === access.entity
                else -> true
            }
    }

    private class Ride(val launch: Launch, val result: Any, root: ServerSubLevel, val arc: Double) {
        val claim = RagdollClaim<ServerSubLevel, Entity>(root, root.uniqueId, launch.tick)
        var clock: GuideClock? = null
        var guide: RagdollSlideGuide? = null
        var support: RagdollSlideSupport? = null
        val key get() = guide?.key ?: checkNotNull(launch.edge).shape.key
    }

    // A rider can leave the slide before SPR allows dismount. Keep just the
    // original seat identity and release handle, never a wall, guide or queue slot.
    private class Departure(val player: ServerPlayer, val seat: Entity, val root: ServerSubLevel, val result: Any) {
        val id = root.uniqueId
        fun attached() = player.isAlive && !player.isRemoved && !seat.isRemoved && !root.isRemoved &&
            player.level() === root.level && seat.level() === root.level && player.vehicle === seat &&
            seat.passengers.singleOrNull() === player
    }

    private var server: MinecraftServer? = null
    private var state: State? = null
    private var configuredBeta = false
    private var configuredExit = false
    private var configuredLimit = 0
    private var failed = false
    val enabled get() = state?.beta == true
    val exitEnabled get() = state?.exit == true

    fun start(server: MinecraftServer) {
        if (this.server === server) return
        this.server?.let(::stop)
        this.server = server
        reload(server)
    }

    // Config screens may update the live spec without posting Reloading.
    // Compare on the server thread, before grab bars and direct entry scans.
    // Remember unsuccessful configurations too, so an absent mod or ABI
    // fault cannot cause repeated installation attempts every tick.
    fun refresh(server: MinecraftServer) {
        if (server !== this.server || !ModConfig.SERVER_SPEC.isLoaded) return
        if (configuredBeta != ModConfig.enableRagdollReactionsCompat() ||
            configuredExit != ModConfig.ragdollOnSlideExit() || configuredLimit != ModConfig.ragdollMaxActive())
            reload(server)
    }

    fun reload(server: MinecraftServer) {
        if (server !== this.server) return // early Loading is covered by start
        val beta = ModConfig.enableRagdollReactionsCompat()
        val limit = ModConfig.ragdollMaxActive()
        configuredBeta = beta
        configuredExit = ModConfig.ragdollOnSlideExit()
        configuredLimit = limit
        val mods = ModList.get()
        val playerMod = mods.isLoaded("sable_player_ragdoll")
        val reactions = mods.isLoaded("ragdoll_reactions")
        val exit = configuredExit && reactions
        if (!CompatRules.enabled(beta,configuredExit,playerMod,reactions)) {
            disable()
            return
        }
        state?.let { current ->
            current.limit = limit
            current.beta = beta
            current.exit = exit
            current.rides.values.filter { if (it.launch.edge == null) !exit else !beta }
                .forEach { finish(current, it, release = true) }
            current.rides.values.drop(limit).forEach { finish(current, it, release = true) }
            return
        }
        guarded {
            fun block(path: String) = BuiltInRegistries.BLOCK.getOptional(
                ResourceLocation.fromNamespaceAndPath("sable_player_ragdoll", path)).orElse(null)?.takeUnless { it === Blocks.AIR }
            val version = ModList.get().getModContainerById("sable_player_ragdoll").orElseThrow().modInfo.version.toString()
            val current = State(RagdollBridge(version,reactions), checkNotNull(block("ragdoll_part")), block("mob_ragdoll_part"), limit, beta, exit)
            state = current
            current.bridge.install()
        }
    }

    fun stop(server: MinecraftServer) {
        if (server !== this.server) return
        this.server = null
        disable()
        failed = false
        configuredBeta = false
        configuredExit = false
        configuredLimit = 0
    }

    private fun disable() {
        val current = state ?: return
        state = null // release can synchronously fire End; never release twice
        current.launching = null
        current.index.clear()
        guarded { current.constraints.clear() }
        guarded { current.bridge.uninstall() }
        for (ride in current.rides.values.toList()) finish(current, ride, grace = false, release = true)
        CreateWaterparked.LOGGER.debug("Ragdoll guides: attempts={}, accepted={}, limited={}, unsafe={}, projections={}",
            current.attempts, current.accepted, current.limited, current.rejected, current.projections)
    }

    private inline fun <T> guarded(call: () -> T): T? = try { call() }
    catch (ex: Exception) { fault(ex); null }
    catch (ex: LinkageError) { fault(ex); null }

    private fun fault(ex: Throwable) {
        if (!failed) {
            failed = true
            CreateWaterparked.LOGGER.warn("Slide ragdolls disabled until reload: incompatible API or call failure", ex)
        }
        disable()
    }

    fun forget(player: ServerPlayer) {
        val current = state ?: return
        current.departed[player.uuid]?.takeIf { it.player === player }?.let { current.departed.remove(player.uuid,it) }
        current.rides[player.uuid]?.takeIf { it.launch.player === player }?.let { finish(current, it, grace = false) }
    }

    fun blocksMotion(player: ServerPlayer): Boolean {
        val current = state ?: return false
        return current.launching?.player === player || current.rides[player.uuid]?.launch?.player === player ||
            current.reservations.blocks(player.uuid, player.serverLevel().server.tickCount)
    }

    fun blocksEntry(player: ServerPlayer): Boolean {
        val current = state ?: return false
        return blocksMotion(player) || guarded { current.bridge.hasBody(player) } != false
    }

    /** Check master switches before dismounting a bar. Null means a failed call, not an explicit opt-out. */
    fun launchEnabled(player: ServerPlayer): Boolean? {
        val current = state?.takeIf { it.beta } ?: return false
        return guarded { current.bridge.enabledFor(player, inSlide = true) }
    }

    fun onOtherMount(bridge: RagdollBridge, player: ServerPlayer) {
        val current = state ?: return
        if (bridge !== current.bridge || server?.isSameThread != true) return
        val ride = current.rides[player.uuid] ?: return
        if (ride.launch.player === player && ride.claim.seat == null && bridge.adapter == LaunchAdapter.DEFERRED_075)
            finish(current, ride, grace = false)
    }

    /**
     * ServerPlayer.teleportTo attempts a normal dismount before changing dimensions.
     * SPR can veto that attempt during its cooldown. Release our confirmed mount in
     * the old world, while its seat and plot are still addressable. A later player
     * dimension event is too late to keep an old seat from positioning that player.
     */
    fun beforeTravel(bridge: RagdollBridge, player: ServerPlayer): Boolean {
        val current = state ?: return true
        if (bridge !== current.bridge || server?.isSameThread != true) return true
        val ride = current.rides[player.uuid]
        if (ride != null && ride.launch.player === player) {
            val seated = guarded { mount(current,ride) } == Mount.SEATED
            val seat = ride.claim.seat
            finish(current,ride,grace = false,release = true)
            return !seated || player.vehicle !== seat
        }
        val old = current.departed[player.uuid] ?: return true
        if (old.player !== player || !old.attached()) return true
        if (guarded { registered(current,old.root,old.id,player) == Mount.SEATED &&
                bridge.isSeat(old.seat,old.root) } != true) return true
        current.departed.remove(player.uuid,old)
        guarded { bridge.release(old.result,old.root) }
        return player.vehicle !== old.seat
    }

    fun tracks(guide: RagdollSlideGuide) = state?.rides?.get(guide.player.uuid)?.guide === guide

    fun stillOwnsRoot(guide: RagdollSlideGuide) = tracks(guide) && guide.valid()

    /** SPR 0.7.5 temporarily exposes a world-space seat during flush. Only the server scan claims it. */
    fun beforePhysics(bridge: RagdollBridge, system: SubLevelPhysicsSystem, dt: Double) {
        val current = state ?: return
        if (current.bridge === bridge && current.constraints.owner === system && server?.isSameThread == true) {
            try { current.constraints.clear() }
            catch (ex: Exception) { current.physicsFault = ex }
            catch (ex: LinkageError) { current.physicsFault = ex }
        }
        if (!current.beta || current.bridge !== bridge || current.rides.isEmpty() || current.physicsFault != null ||
            server?.isSameThread != true || system.level.server !== server || system.paused ||
            SubLevelPhysicsSystem.get(system.level) !== system || !dt.isFinite() || dt <= .0 || dt > CompatRules.DT) return
        // Releasing or expiring a body inside Sable's iteration is unsafe. Defer fault cleanup to prune.
        try {
            for (ride in current.rides.values) {
                val entry = ride.launch.edge ?: continue
                val token = ride.launch
                val seat = ride.claim.seat ?: continue
                if (token.level !== system.level || token.player.vehicle !== seat || seat.isRemoved ||
                    seat.level() !== system.level || seat.passengers.singleOrNull() !== token.player ||
                    !token.connected() || !token.sameSpace() || registration(current, ride) != Mount.SEATED) continue
                val guide = ride.guide
                ride.support?.step(bridge, system, dt, guide?.supportEdge ?: entry,
                    guide?.cursor ?: entry.shape.cursor(ride.arc), guide, current.constraints)
            }
        } catch (ex: Exception) { current.physicsFault = ex }
        catch (ex: LinkageError) { current.physicsFault = ex }
    }

    fun afterPhysics(bridge: RagdollBridge, system: SubLevelPhysicsSystem) {
        val current = state ?: return
        if (current.bridge !== bridge || current.constraints.owner !== system || server?.isSameThread != true) return
        try {
            if (current.physicsFault != null) current.constraints.clear()
            else current.constraints.finish(system,bridge)
        }
        catch (ex: Exception) { current.physicsFault = ex }
        catch (ex: LinkageError) { current.physicsFault = ex }
    }

    internal fun unload(level: ServerLevel) {
        val current = state ?: return
        if (current.constraints.owner?.level === level) guarded { current.constraints.clear() }
        current.departed.values.removeIf { it.root.level === level }
        current.rides.values.filter { it.launch.level === level }.forEach { finish(current, it, grace = false) }
    }

    fun prune(levels: Iterable<ServerLevel>) {
        val current = state ?: return
        current.physicsFault?.let { return fault(it) }
        current.reservations.prune(server?.tickCount ?: return)
        if (current.departed.isNotEmpty()) current.departed.values.removeIf { !it.attached() }
        if (current.rides.isEmpty()) return
        for (ride in current.rides.values.toList()) {
            if (ride.launch.level !in levels || !ride.launch.connected() ||
                guarded { ride.guide?.valid() } == false) finish(current, ride, grace = false)
            else if (ride.launch.edge == null) {
                val mounted = guarded { mount(current, ride) }
                if (mounted != Mount.PENDING) finish(current, ride, grace = mounted == Mount.SEATED)
            }
        }
    }

    fun beginScan(level: ServerLevel): RagdollGuideIndex? {
        val current = state ?: return null
        if (current.rides.isEmpty()) return null
        var needed = false
        for (ride in current.rides.values) if (ride.launch.level === level && ride.launch.edge != null) {
            needed = true
            current.index.request(ride.key)
            ride.guide?.let { current.index.requestExits(it.supportEdge) }
        }
        return if (needed) current.index else null
    }

    fun tick(level: ServerLevel, index: RagdollGuideIndex) {
        val current = state ?: return
        if (index !== current.index) return
        try {
            // Hurt and upstream End callbacks can remove any of the at most eight guides.
            for (ride in current.rides.values.toList()) {
                if (ride.launch.level !== level || ride.launch.edge == null || current.rides[ride.launch.id] !== ride) continue
                val guide = ride.guide
                if (guide == null) guarded { attach(current, ride, index[ride.key], index) }
                else if (guarded { ride.support?.commit(guide) != false && guide.tick(index) } == false) finish(current, ride)
            }
        } finally { index.clear() }
    }

    private fun attach(current: State, ride: Ride, edge: GuideEdge?, index: RagdollGuideIndex?) {
        val token = ride.launch
        val entry = token.edge ?: return
        when (mount(current, ride)) {
            Mount.PENDING -> return
            Mount.LOST -> return finish(current, ride, grace = false)
            Mount.SEATED -> Unit
        }
        val root = ride.claim.root
        val now = token.level.gameTime
        val clock = ride.clock ?: GuideClock(now).also { ride.clock = it }
        if (edge == null && clock.step(now, false) {
                ServerWaterSimulation.spaceKey(entry.access) == ride.key.space &&
                    ServerWaterSimulation.pendingEdge(ride.key, now, entry.rev) &&
                    validGuideBodies(entry.access, root)
            } == GuideStep.WAIT) return
        if (edge == null || edge.rev != entry.rev || edge.shape.key.primaryDirection != ride.key.primaryDirection ||
            edge.field() == null || SubLevelPhysicsSystem.get(token.level)?.getPhysicsHandle(root)?.isValid() != true) {
            finish(current, ride, release = true)
            return
        }
        val guide = RagdollSlideGuide(token.player, checkNotNull(ride.claim.seat), root, edge, ride.arc, clock, { dest, tx, tail ->
            ride.support?.transfer(current.bridge,dest,tx,tail) == true
        }) {
            mount(current, ride) == Mount.SEATED
        }
        ride.guide = guide
        current.accepted++
        if (!guide.sample(edge, index)) finish(current, ride)
        else if (tracks(guide)) current.bridge.grace(token.player, 3)
    }

    private fun finish(current: State, ride: Ride, grace: Boolean = true, release: Boolean = false) {
        val token = ride.launch
        val player = token.player
        if (!current.rides.remove(token.id, ride)) return
        ride.guide?.let {
            current.projections += it.projections
            CrossBladePass.forget(player)
            it.endPass()
        }
        // Expire only this launch's unclaimed queue entry, or a positively identified mounted session.
        if (release && guarded { mount(current, ride) } == Mount.SEATED) {
            ride.claim.close { guarded { current.bridge.release(ride.result, ride.claim.root) } }
        } else {
            val seat = ride.claim.seat
            if (grace && seat != null && state === current && guarded { mount(current,ride) } == Mount.SEATED)
                current.departed[token.id] = Departure(player,seat,ride.claim.root,ride.result)
            abandonPending(current, ride)
        }
        if (token.level.server.playerList.getPlayer(token.id) !== player) return
        PlayerSlideController.ragdollTransition(player, if (server == null) 0 else 12)
        if (grace && token.connected())
            guarded { current.bridge.grace(player, 5) }
    }

    /** Also skip an unresolved plot for this pass: never force its chunk or cache a negative result. */
    fun isRagdollPartSubLevel(sub: ServerSubLevel): Boolean {
        val current = state ?: return false
        if (sub.isRemoved) return true
        val plot = sub.plot ?: return true
        // LevelPlot.getChunk indexes the local holder array. It never requests a chunk ticket.
        val chunk = plot.getChunk(plot.toLocal(plot.centerChunk)) ?: return true
        val block = chunk.getBlockState(plot.centerBlock).block
        return block === current.part || block === current.mobPart
    }

    private fun registration(current: State, ride: Ride): Mount {
        val token = ride.launch
        if (token.container == null || SubLevelContainer.getContainer(token.level) !== token.container) return Mount.LOST
        return registered(current,ride.claim.root,ride.claim.id,token.player)
    }

    private fun registered(current: State, root: ServerSubLevel, id: UUID, player: ServerPlayer): Mount {
        val level = player.serverLevel()
        if (root.isRemoved || root.level !== level || root.uniqueId != id ||
            SubLevelContainer.getContainer(level)?.getSubLevel(id) !== root) return Mount.LOST
        val plot = root.plot ?: return Mount.LOST
        val chunk = plot.getChunk(plot.toLocal(plot.centerChunk)) ?: return Mount.LOST
        val center = plot.centerBlock
        if (chunk.getBlockState(center).block !== current.part) return Mount.LOST
        val be = chunk.blockEntities[center] ?: return Mount.LOST
        if (be.isRemoved || be.blockPos != center || be.level !== level) return Mount.LOST
        return current.bridge.registration(root, player, be)
    }

    private fun abandonPending(current: State, ride: Ride) {
        val expire = ride.claim.seat == null && current.bridge.adapter == LaunchAdapter.DEFERRED_075 &&
            guarded { untouched(current, ride) } == true
        ride.claim.close()
        if (expire) guarded { current.bridge.release(ride.result, ride.claim.root) }
    }

    private fun untouched(current: State, ride: Ride): Boolean {
        val status = registration(current, ride)
        if (status != Mount.PENDING) return false
        val root = ride.claim.root
        val occupied = ride.launch.player.vehicle?.let { current.bridge.isSeat(it, root) } == true ||
            current.bridge.seatPresent(root)
        return ride.claim.mayAbandon(ride.launch.container?.getSubLevel(ride.claim.id), root.uniqueId, status, occupied)
    }

    private fun mount(current: State, ride: Ride): Mount {
        val token = ride.launch
        val root = ride.claim.root
        if (!token.connected() || !token.sameSpace()) return Mount.LOST
        val status = registration(current, ride)
        val previous = ride.claim.seat
        val mounted = ride.claim.update(token.level.server.tickCount, token.container?.getSubLevel(ride.claim.id), root.uniqueId,
            token.player.vehicle, status) { seat ->
            !seat.isRemoved && seat.level() === token.level && seat.passengers.singleOrNull() === token.player &&
                current.bridge.isSeat(seat, root)
        }
        if (previous == null && mounted == Mount.SEATED) {
            val seat = checkNotNull(ride.claim.seat)
            val positions = ride.support?.partPositions() ?: longArrayOf()
            PacketDistributor.sendToPlayer(token.player, SlideBodySeatPayload(seat.uuid, positions))
        }
        return mounted
    }

    private fun safe(token: Launch): Boolean {
        val p = token.player
        val level = token.level
        if (!p.mayBuild() || !p.yBodyRot.isFinite() || token.edge != null && token.edge.field() == null ||
            !token.sameSpace() || SubLevelPhysicsSystem.get(level) == null) return false
        fun room(feet: Vec3, pose: Pose): Boolean {
            val box = p.getDimensions(pose).makeBoundingBox(feet).deflate(.001)
            val lo = BlockPos.containing(box.minX, box.minY, box.minZ)
            val hi = BlockPos.containing(box.maxX, box.maxY, box.maxZ)
            return !level.isOutsideBuildHeight(lo) && !level.isOutsideBuildHeight(hi) &&
                level.worldBorder.isWithinBounds(lo) && level.worldBorder.isWithinBounds(hi) &&
                level.hasChunksAt(lo, hi) && level.noCollision(p, box)
        }
        if (!room(token.feet, Pose.STANDING) || token.edge != null &&
            !room(token.entryFeet, if (p.pose == Pose.SWIMMING) Pose.SWIMMING else Pose.SITTING)) return false
        // SPR temporarily places six blocks at the build ceiling, NOT just above the player's head.
        val base = BlockPos.containing(token.feet)
        return CompatRules.assemblyClear(level.maxBuildHeight) { y ->
            val pos = BlockPos(base.x, y, base.z)
            level.hasChunkAt(pos) && level.worldBorder.isWithinBounds(pos) && level.mayInteract(p, pos) &&
                p.mayInteract(level, pos) && level.getBlockState(pos).block === Blocks.AIR &&
                level.getFluidState(pos).isEmpty && level.getBlockEntity(pos) == null
        }
    }

    fun bindStart(bridge: RagdollBridge, event: Event) {
        val current = state ?: return
        val host = server ?: return
        if (bridge !== current.bridge || !host.isSameThread) return
        val token = current.launching
        // For our launch, propagate accessor errors to the guarded caller before SPR assembles anything.
        val player = if (token != null) bridge.startPlayer(event) else guarded { bridge.startPlayer(event) } ?: return
        val start = event as ICancellableEvent
        if (token != null && token.player === player && token.start == null) {
            token.start = start
            token.protection.bind(player, event)
        } else if (bridge.adapter == LaunchAdapter.DEFERRED_075) {
            current.reservations.observe(player.uuid, host.tickCount) { start.isCanceled }
        }
    }

    fun onStart(bridge: RagdollBridge, event: Event) {
        val current = state ?: return
        val token = current.launching ?: return
        if (bridge !== current.bridge || !token.level.server.isSameThread || !token.protection.matches(event)) return
        if ((event as ICancellableEvent).isCanceled) return
        token.protection.approved = guarded {
            val raw = bridge.startVelocity(event)
            bridge.startPlayer(event) === token.player && raw != null &&
                bridge.adapter.allowed(raw, token.speedLimit) &&
                !current.reservations.blocks(token.id, token.tick) && bridge.enabledFor(token.player, token.edge != null) &&
                token.unchanged() && safe(token)
        } == true
        if (!token.protection.approved) event.isCanceled = true
    }

    fun onEnd(bridge: RagdollBridge, event: Event) {
        val current = state ?: return
        if (bridge !== current.bridge || current.rides.isEmpty() || server?.isSameThread != true) return
        val p = guarded { bridge.endPlayer(event) } ?: return
        // End identifies a player, not a body. An old End must not stop a new ride.
        val ride = current.rides[p.uuid]?.takeIf { it.launch.player === p } ?: return
        if (guarded { mount(current, ride) } == Mount.LOST) finish(current, ride)
    }

    private fun unsafe(current: State): Boolean {
        current.rejected++
        return false
    }

    // A vetoed Start is final for this ride. A busy slot, a missing field
    // or an obstructed assembly column may clear as the normal seat moves.
    fun mayRetry(p: ServerPlayer): Boolean {
        val current = state?.takeIf { it.beta } ?: return false
        val last = current.lastAttempt
        return !(last != null && last.first == p.uuid && last.second == p.serverLevel().server.tickCount) &&
            launchEnabled(p) == true
    }

    fun slotAvailable(p: ServerPlayer): Boolean {
        val current = state?.takeIf { it.beta } ?: return false
        return current.launching == null && current.budget.available(p.serverLevel().server.tickCount,
            current.rides.size, current.limit) && !blocksEntry(p)
    }

    /** True consumes this entrance, including partial launches. False is safe to continue ordinary riding. */
    fun tryLaunch(p: ServerPlayer, access: SlideSpaceAccess, shape: FrozenEdge, point: Vec3,
                  arc: Double, start: Vec3, velocityLocal: Vec3, handoff: (() -> Boolean)? = null): Boolean {
        val current = state?.takeIf { it.beta } ?: return false
        if (p.level() !== access.level) return false
        val field = ServerFlowViews.field(shape.key) ?: return false
        val edge = GuideEdge(access, shape, field.geometryRev)
        val feet = p.position()
        val worldStart = access.toWorld(start)
        val limit = minOf(ModConfig.slideMaxEntrySpeed(), 30.0)
        val token = Launch(p, edge, feet, worldStart.subtract(.0, slideFeetOffset(p.pose == Pose.SWIMMING), .0), limit)
        val velocity = access.worldVector(start, velocityLocal).add(access.worldVelocityAt(start))
        val speed = velocity.length()
        if (!speed.isFinite() || !worldStart.lengthSqr().isFinite() || !p.yBodyRot.isFinite() || arc !in .0..shape.length ||
            feet.distanceToSqr(access.toWorld(point)) !in .0..16.0) return unsafe(current)
        val yaw = Math.toRadians(p.yBodyRot.toDouble())
        val tilt = Math.toRadians(p.getSwimAmount(1f) * (if (p.isInWater) 90.0 + p.xRot else 90.0))
        val torso = feet.add(-sin(yaw) * sin(tilt) * 1.05, cos(tilt) * 1.05, cos(yaw) * sin(tilt) * 1.05)
        if (!RagdollSlideGuide.reachable(shape, arc, access.worldToLocal(torso), velocityLocal)) return unsafe(current)
        // Do not dismantle a moving seat just to probe a busy slot or a blocked site.
        if (handoff != null && (!token.connected() || !safe(token) || !slotAvailable(p) ||
                launchEnabled(p) != true || !handoff())) return false
        return request(current, token, arc, if (speed > limit) velocity.scale(limit / speed) else velocity)
    }

    /** Called only after the ordinary ride and its seat are gone. No entrance boost or entry cap. */
    fun tryStartAtExit(p: ServerPlayer, worldVelocityPerTick: Vec3): Boolean {
        val current = state?.takeIf { it.exit } ?: return false
        val velocity = worldVelocityPerTick.scale(1.0 / CompatRules.DT)
        val speed = velocity.length()
        if (!speed.isFinite() || !p.position().lengthSqr().isFinite()) return false
        return request(current, Launch(p, null, p.position(), p.position(), speed), .0, velocity)
    }

    private fun request(current: State, token: Launch, arc: Double, velocity: Vec3): Boolean {
        val p = token.player
        val level = token.level
        if (blocksEntry(p)) return true
        if (level.server !== server || current.launching != null) return false
        if (state !== current || !PlayerSlideController.canLaunchRagdoll(p)) return false
        val bridge = current.bridge
        // hasBody and the reservation check above have already excluded an outside owner.
        // A failed read before launch cannot itself have assembled a body.
        fun preflightFailed() = !token.unchanged() || current.reservations.blocks(token.id, token.tick)
        val enabled = guarded { bridge.enabledFor(p, token.edge != null) } ?: return preflightFailed()
        if (!enabled) return false
        if (!current.budget.available(level.server.tickCount, current.rides.size, current.limit)) {
            current.limited++
            return false
        }
        fun consume(): Boolean {
            PlayerSlideController.ragdollTransition(p, 12)
            return true
        }
        val eligible = guarded { bridge.canTarget(p, level.gameTime, token.edge != null) } ?: return preflightFailed()
        if (!eligible) return if (!token.unchanged() || blocksEntry(p)) consume() else false
        if (!token.unchanged()) return consume()
        if (!safe(token)) return unsafe(current)
        if (!current.budget.reserve(token.tick, current.rides.size, current.limit)) {
            current.limited++
            return false
        }
        current.lastAttempt = token.id to token.tick
        current.attempts++
        current.launching = token
        val result = try {
            guarded { bridge.launch(p, velocity) }
        } finally { current.launching = null }
        if (result == null) {
            // An unobserved null may be SPR rejecting an in-flight reservation, not a safe refusal.
            val ordinary = ordinaryAfterRefusal(enabled, token.start?.isCanceled == true, blocksEntry(p),
                state !== current || !token.unchanged())
            return if (ordinary) false else consume()
        }
        // A non-null return is never a reason to start a second motion owner, even if seating failed.
        val root = guarded { bridge.root(result, p) }
        if (root == null || token.container?.getSubLevel(root.uniqueId) !== root) {
            unsafe(current)
            return consume()
        }
        val ride = Ride(token, result, root, arc)
        if (token.edge != null) ride.support = guarded { RagdollSlideSupport(bridge.bodies(root)) }
        if (state !== current || !token.protection.approved || !token.connected() || !token.sameSpace()) {
            abandonPending(current, ride)
            return consume()
        }
        current.departed.remove(token.id)
        current.rides[token.id] = ride
        PlayerSlideController.ragdollTransition(p, 0)
        if (p.vehicle != null && token.edge != null) guarded { attach(current, ride, token.edge, null) }
        return true
    }
}
