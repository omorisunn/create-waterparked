package net.omori_sunny.create_waterparked.content.attachment.cross_blade

import net.omori_sunny.create_waterparked.content.attachment.SlideSweep
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Mob
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.sit.SlideSitEntity
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.physics.SlideSpace
import net.omori_sunny.create_waterparked.game.physics.SlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.SlideTrajectory
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation

internal object CrossBladePass {
    fun present(level: ServerLevel): Boolean = BladeIndex[level] != null

    fun commitRide(
        level: ServerLevel,
        access: SlideSpaceAccess,
        rider: Entity,
        trajectory: SlideTrajectory,
        oldTime: Double,
        newTime: Double
    ): Boolean {
        val state = BladeIndex[level] ?: return false
        if (newTime <= oldTime || access.level !== level || access.space is SlideSpace.Contraption ||
            rider !is LivingEntity || !eligible(level, rider) ||
            rider.isPassenger && rider.vehicle !is SlideSitEntity || !state.active.add(rider.uuid)) return false
        try {
            val sweep = Sweep(state, level, access, rider)
            SlideSweep.walk(trajectory, oldTime, newTime) { a, b ->
                val first = a.flowEdge ?: return@walk false
                val second = b.flowEdge ?: return@walk false
                sweep.segment(first, a.arc, second, b.arc, a.flowGeneration, b.flowGeneration)
            }
            return sweep.result
        } finally { state.active.remove(rider.uuid) }
    }

    /** Accepted rigid contacts are delivered on the server scan, outside physics iteration. */
    fun commitContact(
        player: ServerPlayer, edge: SlideEdgeKey, blade: BladeIndex.Station, point: Vec3, rpm: Float
    ) {
        val level = player.serverLevel()
        val state = BladeIndex[level] ?: return
        val budget = state.budget
        val id = player.uuid
        if (!point.lengthSqr().isFinite() || !eligible(level,player) || !state.active.add(id)) return
        try {
            if (!budget.candidate(id,level.gameTime) || !blade.valid(level,edge) ||
                !budget.reserve(id,blade.host,blade.revision,level.gameTime)) return
            if (player.hurt(level.damageSources().generic(),BladeRules.damage(rpm)) && budget.effect())
                effects(level,point,false)
        } finally { state.active.remove(id) }
    }

    // No persistent cursor: the caller supplies both ends. Never clear a live re-entry
    // guard or the UUID cooldown from a death callback inside hurt().
    fun forget(rider: Entity) {
        val level = rider.level() as? ServerLevel ?: return
        BladeIndex[level]?.budget?.advance(level.gameTime)
    }

    private fun eligible(level: ServerLevel, rider: LivingEntity): Boolean {
        if (!rider.isAlive || rider.isRemoved || rider.level() !== level || rider.isSpectator ||
            level.getEntity(rider.uuid) !== rider) return false
        return when (rider) {
            is InflatableBoat1x2Entity -> true
            is ServerPlayer -> !rider.isCreative
            is Mob -> !rider.noPhysics
            else -> false // seats, packages, armour stands and other non-mob carriers
        }
    }

    private class Sweep(val state: BladeIndex.State, val level: ServerLevel, val access: SlideSpaceAccess,
                        val rider: LivingEntity) {
        val space = ServerWaterSimulation.spaceKey(access)
        val originalSeat = rider.vehicle
        var result = false

        fun segment(from: SlideEdgeKey, a: Double, to: SlideEdgeKey, b: Double,
                    generationA: Long? = null, generationB: Long? = null): Boolean {
            if (from.space != space || to.space != space || from.branch != 0 || to.branch != 0) return false
            val first = ServerFlowViews.field(from) ?: return false
            val second = if (from == to) first else ServerFlowViews.field(to) ?: return false
            if (first.primaryDirection != from.primaryDirection || second.primaryDirection != to.primaryDirection ||
                generationA != null && generationA != first.generation || generationB != null && generationB != second.generation) return false
            return SlideSweep.spans(first.edge, a, first.length, second.edge, b, second.length) { edge, start, end ->
                cut(if (edge === first.edge) first else second, start, end)
            }
        }

        private fun cut(field: SlideSurfaceField, start: Double, end: Double): Boolean {
            if (start == end) return false
            val edge = field.edge
            val bucket = state.buckets[BladeIndex.PairKey(edge.minPacked, edge.maxPacked)] ?: return false
            val stations = bucket.sorted(level, field)
            val budget = state.budget
            return BladeRules.visit(stations, start, end, { it.s }) { index ->
                if (!budget.candidate(rider.uuid, level.gameTime)) return@visit true
                val blade = stations[index]
                if (!blade.valid(level, edge)) return@visit false
                val center = access.toWorld(blade.center)
                if (!center.lengthSqr().isFinite() || !budget.reserve(rider.uuid, blade.host, blade.revision, level.gameTime)) return@visit false
                val boat = rider is InflatableBoat1x2Entity
                val hit = if (rider is InflatableBoat1x2Entity) BladeBoat.burst(level, rider)
                    else rider.hurt(level.damageSources().generic(), BladeRules.damage(blade.be.speed))
                if (hit && budget.effect()) effects(level, center, boat)
                val invalid = !rider.isAlive || rider.isRemoved || rider.level() !== level || rider.vehicle !== originalSeat ||
                    level.getEntity(rider.uuid) !== rider
                result = invalid || boat && hit
                result || !eligible(level, rider) || invalid || boat || BladeIndex[level] !== state
            }
        }
    }

    private fun effects(level: ServerLevel, at: Vec3, boat: Boolean) {
        level.playSound(null, at.x, at.y, at.z, SoundEvents.TRIDENT_HIT, SoundSource.BLOCKS, .85f, 1.35f)
        level.sendParticles(ParticleTypes.CRIT, at.x, at.y, at.z, 7, .18, .18, .18, .12)
        if (boat) {
            level.playSound(null, at.x, at.y, at.z, SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 1f, .8f)
            level.sendParticles(ParticleTypes.SPLASH, at.x, at.y, at.z, 9, .32, .18, .32, .14)
        }
    }
}
