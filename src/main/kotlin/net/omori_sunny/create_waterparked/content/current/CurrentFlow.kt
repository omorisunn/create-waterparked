package net.omori_sunny.create_waterparked.content.current

import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.Pose
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.vehicle.Boat
import net.minecraft.world.level.Level
import net.minecraft.world.level.entity.EntityTypeTest
import net.minecraft.world.phys.AABB
import net.neoforged.neoforge.attachment.AttachmentType
import net.neoforged.neoforge.event.tick.LevelTickEvent
import net.neoforged.neoforge.registries.DeferredRegister
import net.neoforged.neoforge.registries.NeoForgeRegistries
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.parkwork.Mooring
import net.omori_sunny.create_waterparked.content.parkwork.MooringJet
import java.util.IdentityHashMap
import java.util.function.Predicate
import java.util.function.Supplier
import kotlin.math.abs

/** Transient level attachment. No world references escape the tick and no particle or impulse packets are needed. */
internal class CurrentFlow private constructor() {
    private val pending = IdentityHashMap<Entity, CurrentMotion.Pulse>()
    private val spare = ArrayDeque<CurrentMotion.Pulse>()

    private val moorings = ArrayList<MooringJet>(0)
    private var contacts: ArrayList<Entity>? = null
    private var localTick = Long.MIN_VALUE
    private var local: Entity? = null

    /** Shared by every nozzle. Only a local swimmer or the boat they steer can move on this client. */
    fun localMover(level: Level): Entity? {
        if (localTick != level.gameTime) {
            val player = level.players().firstOrNull { it.isLocalPlayer }
            local = (player?.vehicle ?: player)?.takeIf(::eligible)
            localTick = level.gameTime
        }
        return local
    }

    /** Server results stay local to this call, even if an entity callback triggers a nested query. */
    inline fun forEachContact(level: Level, area: AABB, berth: Boolean = false, action: (Entity) -> Unit) {
        val found = contacts ?: ArrayList(4)
        contacts = null
        try {
            level.getEntities(ANY, area, if (berth) BERTH_CONTACT else CONTACT, found)
            for (i in found.indices) action(found[i])
        } finally {
            if (found.size <= 64) {
                found.clear()
                contacts = found
            }
        }
    }

    private fun pulse(entity: Entity) = pending.getOrPut(entity) { spare.removeLastOrNull() ?: CurrentMotion.Pulse() }

    fun offer(entity: Entity, source: Long, dx: Int, dz: Int, along: Double, across: Double, speed: Double) {
        pulse(entity).offer(source, dx, dz, along, across, speed)
    }

    fun orbit(entity: Entity, source: Long, lane: CurrentMotion.Orbit, dx: Double, dz: Double, reverse: Boolean) {
        if (lane.contains(dx*dx+dz*dz)) pulse(entity).orbit(source,lane,dx,dz,reverse)
    }

    /** Only paid moorings are visited after entity motion. A dismount, a
     * paddle input or a new obstruction can still cancel a pending stop. */
    fun paid(station: MooringJet) { moorings.add(station) }

    fun berth(entity: Entity, source: Long, distance: Double, x: Double, z: Double) =
        pulse(entity).berth(source,distance,x,z)

    private fun finish(level: Level) {
        if (moorings.isNotEmpty()) {
            if (level is ServerLevel) for (i in moorings.indices) moorings[i].settle(level,this)
            moorings.clear()
        }
        local = null
        localTick = Long.MIN_VALUE
        if (pending.isEmpty()) return
        // IdentityHashMap.forEach visits the backing table without an entry object per rider.
        pending.forEach { entity, pulse ->
            if (entity.level() === level && (if (pulse.moored) mooringCandidate(entity) else eligible(entity))) {
                val velocity = entity.deltaMovement
                entity.setDeltaMovement(
                    pulse.approach(velocity.x, pulse.x), velocity.y,
                    pulse.approach(velocity.z, pulse.z)
                )
                entity.hasImpulse = true
            }
            pulse.clear()
            if (spare.size < 64) spare.addLast(pulse)
        }
        pending.clear()
    }

    companion object {
        private val ANY = EntityTypeTest.forClass(Entity::class.java)
        private val CONTACT = Predicate<Entity> { eligible(it) }
        private val BERTH_CONTACT = Predicate<Entity> { mooringCandidate(it) }
        val REGISTRY: DeferredRegister<AttachmentType<*>> =
            DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, CreateWaterparked.ID)
        private val FLOW = REGISTRY.register("current_pulse") { ->
            AttachmentType.builder(Supplier { CurrentFlow() }).build()
        }

        fun of(level: Level): CurrentFlow = level.getData(FLOW)

        fun onTick(event: LevelTickEvent.Post) {
            val level = event.level
            level.getExistingDataOrNull(FLOW)?.finish(level)
        }

        fun swimmer(player: Player) = player.isInWater && !player.isShiftKeyDown && !player.isFallFlying && !player.abilities.flying

        // Vanilla players and ridden boats are locally steered. Waterparked rafts, loose
        // balls and drops are server owned. Passengers move with the vehicle.
        fun eligible(entity: Entity) = eligible(entity, CurrentMotion.MAX_SPEED)

        // A berth brakes passengers. It must be able to catch faster craft
        // without making ordinary current jets steal a freshly struck ball.
        fun mooringCandidate(entity: Entity): Boolean =
            (entity is InflatableBoat1x2Entity || entity is BeachBallEntity && entity.poloShot == null) &&
                entity.deltaMovement.horizontalDistanceSqr() <= Mooring.MAX_APPROACH * Mooring.MAX_APPROACH &&
                eligible(entity, Mooring.MAX_APPROACH)

        private fun eligible(entity: Entity, ballLimit: Double): Boolean {
            val client = entity.level().isClientSide
            val driven = when (entity) {
                is InflatableBoat1x2Entity -> !client && entity.slidePose == null
                is ItemEntity -> !client && !entity.item.isEmpty
                // A pending current must not steal the first stroke from a paddle,
                // water blaster or spout. Check again when applying it at tick end.
                is BeachBallEntity -> !client && entity.isInWater && abs(entity.deltaMovement.y) <= .04 &&
                    entity.deltaMovement.horizontalDistanceSqr() <= ballLimit * ballLimit
                is Player -> client && entity.isLocalPlayer && swimmer(entity)
                is Boat -> entity.isControlledByLocalInstance
                else -> false
            }
            return driven && entity.isAlive && !entity.isPassenger && !entity.isSpectator && !entity.noPhysics &&
                !entity.isNoGravity && entity.pose != Pose.SITTING
        }
    }
}
