package net.omori_sunny.create_waterparked.compat.ragdoll

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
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
import org.joml.Vector3d
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType
import java.util.UUID
import java.util.function.Consumer

/** 0.7.5 sets the torso to 40% of Start velocity. Convert once, never kick again after seating. */
internal enum class LaunchAdapter(private val scale: Double) {
    DEFERRED_075(.4), TAGGED(1.0);

    fun input(worldMps: Vec3) = if (this == TAGGED) worldMps else worldMps.scale(1.0 / scale)
    fun allowed(raw: Vec3, limit: Double) = raw.length() * scale <= limit + 1e-6
}

/** Construct only after both mod checks. Resolve the entire public ABI before installing hooks. */
internal class RagdollBridge(version: String?) {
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
    private val reactionsEnabled = static(load("ragdollreactions.config.ReactionSettings"), "enabled", Boolean::class.java)
    private val settings = spr("config.RagdollSettings")
    private val ragdollsEnabled = static(settings, "enabled", Boolean::class.java)
    private val affectCreative = static(settings, "affectCreative", Boolean::class.java)
    private val eligible = static(load("ragdollreactions.physics.ReactionLauncher"), "canTarget",
        Boolean::class.java, player, Long::class.java)
    private val suppressions = load("ragdollreactions.physics.ReactionSuppressions")
    private val suppressed = static(suppressions, "isTemporarilySuppressed", Boolean::class.java,
        ServerLevel::class.java, player, Long::class.java)
    private val suppress = static(suppressions, "suppress", Void.TYPE, player, Long::class.java, Int::class.java)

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
    val adapter = if (binding is Deferred) LaunchAdapter.DEFERRED_075 else LaunchAdapter.TAGGED

    private interface Binding {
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
        fun partIds(id: UUID) = parts.invoke(id) as List<*>
        fun belongs(id: UUID, root: UUID) = linked.invoke(id) == root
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
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ForgeSablePrePhysicsTickEvent::class.java, physicsListener)
    }

    fun uninstall() {
        try { NeoForge.EVENT_BUS.unregister(bindListener) }
        finally {
            try { NeoForge.EVENT_BUS.unregister(startListener) }
            finally {
                try { NeoForge.EVENT_BUS.unregister(endListener) }
                finally {
                    try { NeoForge.EVENT_BUS.unregister(mountListener) }
                    finally { NeoForge.EVENT_BUS.unregister(physicsListener) }
                }
            }
        }
    }

    fun startPlayer(event: Event) = starter.invoke(event) as ServerPlayer
    fun startVelocity(event: Event) = velocity.invoke(event) as Vec3?
    fun endPlayer(event: Event) = ended.invoke(event) as ServerPlayer
    fun enabledFor(p: ServerPlayer) = permitsLaunch(reactionsEnabled.invoke() as Boolean,
        ragdollsEnabled.invoke() as Boolean, p.isCreative, affectCreative.invoke() as Boolean)
    fun canTarget(p: ServerPlayer, time: Long) = eligible.invoke(p, time) as Boolean &&
        !(suppressed.invoke(p.serverLevel(), p, time) as Boolean)
    fun hasBody(p: ServerPlayer) = active.invoke(p) as Boolean
    fun launch(p: ServerPlayer, worldMps: Vec3) = binding.launch(p, adapter.input(worldMps))
    fun root(result: Any, p: ServerPlayer) = binding.root(result, p)
    // Snapshot object identities from this launch, not a later player/session lookup. Tagged
    // builds do not guarantee the 0.7.5 assembly ABI; only their tagged torso is addressable.
    fun bodies(root: ServerSubLevel): List<ServerSubLevel> {
        if (binding !is Deferred) return listOf(root)
        val container = SubLevelContainer.getContainer(root.level) ?: return emptyList()
        val parts = mutableListOf(root)
        for (id in binding.partIds(root.uniqueId)) {
            if (id !is UUID || id == root.uniqueId || !binding.belongs(id, root.uniqueId)) continue
            val part = container.getSubLevel(id) as? ServerSubLevel ?: continue
            if (part.level === root.level && !part.isRemoved && parts.none { it === part }) parts.add(part)
        }
        return parts
    }

    fun belongs(body: ServerSubLevel, root: ServerSubLevel) = body === root ||
        binding is Deferred && binding.belongs(body.uniqueId, root.uniqueId)
    fun registration(root: ServerSubLevel, p: ServerPlayer, be: Any) = binding.registration(root, p, be)
    fun isSeat(vehicle: Entity, root: ServerSubLevel) = seat.isInstance(vehicle) && binding.anchored(vehicle, root)
    fun seatPresent(root: ServerSubLevel) = root.level.getEntitiesOfClass(seat, AABB(root.plot.centerBlock)).isNotEmpty()
    fun release(result: Any, root: ServerSubLevel) = binding.release(result, root)
    fun grace(p: ServerPlayer, ticks: Int) {
        val level = p.serverLevel()
        val time = level.gameTime
        if (!(suppressed.invoke(level, p, time) as Boolean)) suppress.invoke(p, time, ticks)
    }
}
