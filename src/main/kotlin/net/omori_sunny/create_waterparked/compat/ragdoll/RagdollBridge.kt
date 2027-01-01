package net.omori_sunny.create_waterparked.compat.ragdoll

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.neoforge.event.ForgeSablePostPhysicsTickEvent
import dev.ryanhcode.sable.neoforge.event.ForgeSablePrePhysicsTickEvent
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.bus.api.Event
import net.neoforged.bus.api.EventPriority
import net.neoforged.bus.api.ICancellableEvent
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.EntityMountEvent
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent
import org.joml.Vector3d
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.function.Consumer

/** Both published launch paths scale torso velocity. Convert once before assembly. */
internal enum class LaunchAdapter(private val scale: Double) {
    DEFERRED_075(.4), TAGGED_081(.4), TAGGED(1.0);

    fun input(worldMps: Vec3) = if (scale == 1.0) worldMps else worldMps.scale(1.0 / scale)
    fun allowed(raw: Vec3, limit: Double) = raw.length() * scale <= limit + 1e-6
}

/** Bind the player API before installing hooks. Reactions adds its own
 * targeting, cooldowns and suppressions when present. */
internal class RagdollBridge(version: String?, withReactions: Boolean = true) {
    private val lookup = MethodHandles.publicLookup()
    private fun load(name: String) = Class.forName("dev.leo.$name", false, javaClass.classLoader)
    private fun spr(name: String) = load("sableplayerragdoll.$name")
    private fun method(owner: Class<*>, name: String, result: Class<*>, vararg args: Class<*>) =
        lookup.findVirtual(owner, name, MethodType.methodType(result, args.toList()))
    private fun static(owner: Class<*>, name: String, result: Class<*>, vararg args: Class<*>) =
        lookup.findStatic(owner, name, MethodType.methodType(result, args.toList()))

    private val player = ServerPlayer::class.java
    private val api = spr("api.RagdollAPI")
    private val seat = spr("entity.RagdollSeatEntity").asSubclass(Entity::class.java)
    private val active = static(api, "isRagdolled", Boolean::class.java, player)
    private val settings = spr("config.RagdollSettings")
    private val ragdollsEnabled = static(settings, "enabled", Boolean::class.java)
    private val affectCreative = static(settings, "affectCreative", Boolean::class.java)
    private inner class Reactions {
        val enabled = static(load("ragdollreactions.config.ReactionSettings"), "enabled", Boolean::class.java)
        val eligible = static(load("ragdollreactions.physics.ReactionLauncher"), "canTarget",
            Boolean::class.java, player, Long::class.java)
        private val suppressions = load("ragdollreactions.physics.ReactionSuppressions")
        val suppressed = static(suppressions, "isTemporarilySuppressed", Boolean::class.java,
            ServerLevel::class.java, player, Long::class.java)
        val suppress = static(suppressions, "suppress", Void.TYPE, player, Long::class.java, Int::class.java)
    }

    private val reactions = if (withReactions) Reactions() else null

    @Suppress("UNCHECKED_CAST")
    private fun event(name: String) = spr("api.$name").asSubclass(Event::class.java) as Class<Event>
    private val start = event("RagdollStartEvent").also { require(ICancellableEvent::class.java.isAssignableFrom(it)) }
    private val end = event("RagdollEndEvent")
    private val starter = method(start, "player", player)
    private val velocity = method(start, "velocity", Vec3::class.java)
    private val ended = method(end, "player", player)
    private val bindListener = Consumer<Event> { RagdollSlideCompat.bindStart(this, it) }
    private val startListener = Consumer<Event> { RagdollSlideCompat.onStart(this, it) }
    private val endListener = Consumer<Event> { RagdollSlideCompat.onEnd(this, it) }
    private val physicsListener = Consumer<ForgeSablePrePhysicsTickEvent> {
        RagdollSlideCompat.beforePhysics(this, it.physicsSystem, it.timeStep)
    }
    private val postPhysicsListener = Consumer<ForgeSablePostPhysicsTickEvent> {
        RagdollSlideCompat.afterPhysics(this, it.physicsSystem)
    }
    private val travelListener = Consumer<EntityTravelToDimensionEvent> { event ->
        val passenger = event.entity as? ServerPlayer ?: return@Consumer
        if (!event.isCanceled && passenger.level().dimension() != event.dimension &&
            !RagdollSlideCompat.beforeTravel(this,passenger)) event.isCanceled = true
    }
    private val mountListener = Consumer<EntityMountEvent> {
        // SPR calls startRiding while iterating its launch queue. Never mutate it from that callback.
        if (it.isMounting && !seat.isInstance(it.entityBeingMounted))
            (it.entityMounting as? ServerPlayer)?.let { p -> RagdollSlideCompat.onOtherMount(this, p) }
    }

    // Select by capability first. Never assume an unknown deferred build has the same velocity scale.
    private val binding: Binding = run {
        val owned = try { spr("physics.RagdollOwnedBlock") } catch (_: ClassNotFoundException) { null }
        if (owned != null) Tagged(owned) else {
            require(version == "0.7.5") { "Unsupported deferred Sable Player Ragdoll version: $version" }
            Deferred()
        }
    }
    val adapter = when {
        binding is Deferred -> LaunchAdapter.DEFERRED_075
        // The 0.8.1 session is synchronous, but launchLinkedParts still applies 0.4
        // to the head and torso. Preserve its lower arm and leg speeds at assembly.
        version == "0.8.1" -> LaunchAdapter.TAGGED_081
        else -> LaunchAdapter.TAGGED
    }

    // SPR 0.7.5 and 0.8.1 compare world-axis velocity vectors to detect
    // impacts. Their public API has no coordinate-frame change event. Touch
    // only a matching, already-recorded sample on these two known layouts.
    // Losing this optional adapter must not disable ordinary ragdolls.
    @Suppress("UNCHECKED_CAST")
    private val impacts by lazy {
        if (adapter == LaunchAdapter.TAGGED) return@lazy null
        runCatching {
            val field = spr("physics.RagdollSessionManager").getDeclaredField("LAST_VELOCITIES")
            check(field.type == ConcurrentHashMap::class.java && field.trySetAccessible())
            field.get(null) as ConcurrentHashMap<UUID,Any>
        }.onFailure {
            net.omori_sunny.create_waterparked.CreateWaterparked.LOGGER.warn(
                "Could not rotate Sable Player Ragdoll impact history at slide portals",it)
        }.getOrNull()
    }

    fun rotateImpact(id: UUID, rotation: org.joml.Quaterniond, before: Vector3d, after: Vector3d) {
        impacts?.computeIfPresent(id) { _, old ->
            if (old is Vector3d) RagdollPass.impact(rotation,old,before,after) else old
        }
    }

    private interface Binding {
        fun partIds(root: ServerSubLevel): List<*>
        fun linked(body: ServerSubLevel, root: ServerSubLevel, be: Any): Boolean
        fun launch(p: ServerPlayer, velocity: Vec3): Any?
        fun root(result: Any, p: ServerPlayer): ServerSubLevel?
        fun registration(root: ServerSubLevel, p: ServerPlayer, be: Any): Mount
        fun anchored(entity: Entity, root: ServerSubLevel): Boolean
        fun release(result: Any, root: ServerSubLevel)
    }

    /** Newer builds return a session and tag the seat synchronously. */
    private inner class Tagged(private val owned: Class<*>) : Binding {
        private val session = spr("api.RagdollSession")
        private val optionsType = spr("api.RagdollLaunchOptions")
        private val builder = spr("api.RagdollLaunchOptions\$Builder")
        private val sync = SynchronousLaunch(api, player, Vec3::class.java, optionsType,
            spr("api.RagdollPoseSnapshot"), spr("api.RagdollLimbOptions"), session)
        private val identity = spr("physics.RagdollBlockIdentity")
        private val readIdentity = method(owned, "ragdollIdentity", identity)
        private val owner = method(identity, "owner", UUID::class.java)
        private val source = method(identity, "source", UUID::class.java)
        private val limb = method(identity, "limb", UUID::class.java)
        private val severed = method(identity, "severed", Boolean::class.java)
        private val parts = static(spr("physics.RagdollAssemblyHelper"), "linkedParts", List::class.java,
            ServerLevel::class.java, UUID::class.java)
        private val sessionPlayer = method(session, "player", player)
        private val releaseSession = method(session, "release", Void.TYPE)
        private val options: Any = run {
            val b = static(optionsType, "builder", builder).invoke()
            val seated = method(builder, "autoSeat", builder, Boolean::class.java).invoke(b, true)
            val unlocked = method(builder, "lockDismount", builder, Boolean::class.java).invoke(seated, false)
            checkNotNull(method(builder, "build", optionsType).invoke(unlocked))
        }

        override fun launch(p: ServerPlayer, velocity: Vec3) = sync.call(p, velocity, options, p.yBodyRot)
        private fun tag(entity: Entity): UUID? {
            val key = "sable_player_ragdoll_session"
            return entity.persistentData.takeIf { it.hasUUID(key) }?.getUUID(key)
        }
        override fun root(result: Any, p: ServerPlayer): ServerSubLevel? {
            if (sessionPlayer.invoke(result) !== p) return null
            val vehicle = p.vehicle?.takeIf(seat::isInstance) ?: return null
            val id = tag(vehicle) ?: return null
            return SubLevelContainer.getContainer(p.serverLevel())?.getSubLevel(id) as? ServerSubLevel
        }
        override fun partIds(root: ServerSubLevel) = parts.invoke(root.level, root.uniqueId) as List<*>

        // linkedRoot(level, limb) walks every loaded plot on 0.8.1. Check the block's own
        // identity on each substep, including detachment between two physics callbacks.
        override fun linked(body: ServerSubLevel, root: ServerSubLevel, be: Any): Boolean {
            if (!owned.isInstance(be)) return false
            val tag = readIdentity.invoke(be) ?: return false
            return owner.invoke(tag) == root.uniqueId && limb.invoke(tag) == body.uniqueId &&
                severed.invoke(tag) == false
        }

        override fun registration(root: ServerSubLevel, p: ServerPlayer, be: Any): Mount {
            if (!owned.isInstance(be)) return Mount.LOST
            val identity = readIdentity.invoke(be) ?: return Mount.LOST
            return if (owner.invoke(identity) == root.uniqueId && source.invoke(identity) == p.uuid) Mount.SEATED else Mount.LOST
        }
        override fun anchored(entity: Entity, root: ServerSubLevel) = tag(entity) == root.uniqueId
        override fun release(result: Any, root: ServerSubLevel) { releaseSession.invoke(result) }
    }

    /** 0.7.5 queues the launch. API.activeSession() creates new wrappers, so retain the returned torso instead. */
    private inner class Deferred : Binding {
        private val sub = ServerSubLevel::class.java
        private val level = ServerLevel::class.java
        private val vec = Vector3d::class.java
        private val manager = spr("physics.RagdollSessionManager")
        private val launch = static(spr("physics.RagdollRegistry"), "launch", sub, level, player, vec, vec,
            Boolean::class.java, Boolean::class.java)
        private val part = spr("block.entity.RagdollPartBlockEntity")
        private val kind = spr("block.entity.RagdollPartBlockEntity\$BodyPart")
        private val torso = lookup.findStaticGetter(kind, "TORSO", kind)
        private val bodyPart = method(part, "bodyPart", kind)
        private val assembly = spr("physics.RagdollAssemblyHelper")
        private val linked = static(assembly, "linkedRoot", UUID::class.java, UUID::class.java)
        private val parts = static(assembly, "linkedParts", List::class.java, UUID::class.java)
        override fun partIds(root: ServerSubLevel) = parts.invoke(root.uniqueId) as List<*>
        override fun linked(body: ServerSubLevel, root: ServerSubLevel, be: Any) =
            part.isInstance(be) && linked.invoke(body.uniqueId) == root.uniqueId
        private val registered = static(manager, "activeRagdollForPlayer", sub, level, UUID::class.java)
        private val playerId = static(manager, "getPlayerId", UUID::class.java, sub)
        private val marked = static(manager, "isMarkedRagdoll", Boolean::class.java, sub)
        private val expiring = static(manager, "isExpiring", Boolean::class.java, sub)
        private val expire = static(spr("physics.RagdollExpireHelper"), "expireImmediate", Void.TYPE,
            SubLevelPhysicsSystem::class.java, level, sub, String::class.java)

        override fun launch(p: ServerPlayer, velocity: Vec3): Any? = launch.invoke(p.serverLevel(), p,
            Vector3d(velocity.x, velocity.y, velocity.z), Vector3d(), p.isFallFlying, true)
        override fun root(result: Any, p: ServerPlayer) = result as ServerSubLevel
        override fun registration(root: ServerSubLevel, p: ServerPlayer, be: Any) = registryMount(
            root, root.uniqueId, p.uuid, registered.invoke(root.level, p.uuid), playerId.invoke(root) as UUID?,
            linked.invoke(root.uniqueId) as UUID?, marked.invoke(root) as Boolean, expiring.invoke(root) as Boolean,
            part.isInstance(be) && bodyPart.invoke(be) === torso.invoke())
        override fun anchored(entity: Entity, root: ServerSubLevel) =
            entity.position().distanceToSqr(Vec3.atBottomCenterOf(root.plot.centerBlock)) <= 1e-6
        override fun release(result: Any, root: ServerSubLevel) {
            val system = SubLevelPhysicsSystem.get(root.level) ?: return
            expire.invoke(system, root.level, root, "api release")
        }
    }

    fun install() {
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, true, start, bindListener)
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, true, start, startListener)
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, end, endListener)
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, EntityMountEvent::class.java, mountListener)
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, EntityTravelToDimensionEvent::class.java, travelListener)
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, ForgeSablePostPhysicsTickEvent::class.java, postPhysicsListener)
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ForgeSablePrePhysicsTickEvent::class.java, physicsListener)
    }

    fun uninstall() {
        val listeners = arrayOf(physicsListener, postPhysicsListener, travelListener,
            mountListener, endListener, startListener, bindListener)
        // Keep removing the remaining callbacks even after a partially installed bridge.
        fun remove(i: Int) {
            if (i == listeners.size) return
            try { NeoForge.EVENT_BUS.unregister(listeners[i]) }
            finally { remove(i+1) }
        }
        remove(0)
    }

    fun startPlayer(event: Event) = starter.invoke(event) as ServerPlayer
    fun startVelocity(event: Event) = velocity.invoke(event) as Vec3?
    fun endPlayer(event: Event) = ended.invoke(event) as ServerPlayer
    // A configured slide is an explicit launch, not a random impact reaction.
    // Keep the SPR master switch and event vetoes. Exit reactions retain their own policy.
    fun enabledFor(p: ServerPlayer, inSlide: Boolean) = permitsLaunch(inSlide,
        ragdollsEnabled.invoke() as Boolean, p.isCreative,
        { reactions?.let { it.enabled.invoke() as Boolean } ?: true }, { affectCreative.invoke() as Boolean })
    fun canTarget(p: ServerPlayer, time: Long, inSlide: Boolean): Boolean {
        val hooks = reactions
        if (inSlide || hooks == null) return !p.isDeadOrDying && !p.isSleeping && !p.isPassenger &&
            !p.isSpectator && !p.abilities.flying && !hasBody(p)
        return hooks.eligible.invoke(p, time) as Boolean &&
            !(hooks.suppressed.invoke(p.serverLevel(), p, time) as Boolean)
    }
    fun hasBody(p: ServerPlayer) = active.invoke(p) as Boolean
    fun launch(p: ServerPlayer, worldMps: Vec3) = binding.launch(p, adapter.input(worldMps))
    fun root(result: Any, p: ServerPlayer) = binding.root(result, p)
    // Retain this launch's plots and block entities. A lost limb must never be replaced
    // by a new plot that happens to be registered under the same player or part UUID.
    fun bodies(root: ServerSubLevel): List<RagdollBody> {
        val container = SubLevelContainer.getContainer(root.level) ?: return emptyList()
        val torso = RagdollBody.capture(root) ?: return emptyList()
        val parts = mutableListOf(torso)
        for (id in binding.partIds(root)) {
            if (id !is UUID || id == root.uniqueId) continue
            val body = container.getSubLevel(id) as? ServerSubLevel ?: continue
            if (body.level !== root.level || body.isRemoved || body.uniqueId != id || parts.any { it.body === body }) continue
            val part = RagdollBody.capture(body) ?: continue
            if (binding.linked(body, root, part.block)) parts.add(part)
        }
        return parts
    }

    fun belongs(part: RagdollBody, root: ServerSubLevel) =
        part.current() && (part.body === root || binding.linked(part.body, root, part.block))
    fun registration(root: ServerSubLevel, p: ServerPlayer, be: Any) = binding.registration(root, p, be)
    fun isSeat(vehicle: Entity, root: ServerSubLevel) = seat.isInstance(vehicle) && binding.anchored(vehicle, root)
    fun seatPresent(root: ServerSubLevel) = root.level.getEntitiesOfClass(seat, AABB(root.plot.centerBlock)).isNotEmpty()
    fun release(result: Any, root: ServerSubLevel) = binding.release(result, root)
    fun grace(p: ServerPlayer, ticks: Int) {
        val hooks = reactions ?: return
        val level = p.serverLevel()
        val time = level.gameTime
        if (!(hooks.suppressed.invoke(level, p, time) as Boolean)) hooks.suppress.invoke(p, time, ticks)
    }
}
