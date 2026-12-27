package net.omori_sunny.create_waterparked.content.parkwork

import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.gameevent.GameEvent
import net.minecraft.world.phys.AABB
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Virtual water never becomes a world fluid source. Both sides sample the synced tank, not a timer. */
object FlumeWater {
    @JvmStatic fun contact(entity: Entity): AABB? {
        if (entity.isSpectator || entity.isRemoved) return null
        val level = entity.level()
        // The continuous floor and four solid walls keep the feet in the same cell as the liquid.
        val p = entity.blockPosition()
        if (!level.isLoaded(p)) return null
        val state = level.getBlockState(p)
        val tank = level.flumeAt(p,state) ?: return null
        val root = tank.spill ?: return null
        val bounds = root.layout.waterBox(root.face,root.joins,tank.cycle.water) ?: return null
        return bounds.move(root.pos).takeIf { it.intersects(entity.boundingBox) }
    }

    internal fun entryVelocity(y: Double) = maxOf(-.24, y)
    internal fun splashCount(speed: Double) = 12 + (speed*24).roundToInt().coerceIn(0,72)

    // An upright player's eyes cannot reach the surface in a one-block trough. Permit sprint-to-dive
    // only if the entire swimming pose fits; actual eye immersion still follows the real eye position.
    internal fun canDive(water: AABB, feet: Double) = water.maxY - feet >= .6
    @JvmStatic fun canStartSwimming(entity: Entity) = entity is Player && entity.isInWater &&
        !entity.abilities.flying && contact(entity)?.let { canDive(it,entity.boundingBox.minY) } == true

    @JvmStatic fun touch(entity: Entity, water: AABB, entering: Boolean, movementY: Double) {
        val v = entity.deltaMovement
        // Server player velocity may already be clipped by the movement packet at the floor.
        val speed = if (entering) maxOf(-movementY, -v.y, sqrt(.12 * entity.fallDistance.coerceAtLeast(0f))) else 0.0
        entity.resetFallDistance()
        entity.clearFire()
        if (entering && v.y < -.24) entity.setDeltaMovement(v.x,entryVelocity(v.y),v.z)
        val level = entity.level() as? ServerLevel ?: return
        if (entering) splash(level,entity,water.maxY,speed)
        else if (entity.tickCount % 5 == 0 && (v.horizontalDistanceSqr() > .001 ||
                (entity.x-entity.xo)*(entity.x-entity.xo)+(entity.z-entity.zo)*(entity.z-entity.zo) > .001)) {
            level.sendParticles(ParticleTypes.SPLASH,entity.x,water.maxY,entity.z,3,.16,.015,.16,.025)
            if (!entity.isSilent && entity.tickCount % 15 == 0)
                level.playSound(null,entity.x,water.maxY,entity.z,SoundEvents.PLAYER_SWIM,entity.soundSource,.14f,1.1f)
        }
    }

    private fun splash(level: ServerLevel,entity: Entity,top: Double,speed: Double) {
        val intensity = (speed/3.0).coerceIn(.0,1.0)
        val x = entity.x; val z = entity.z
        val count = splashCount(speed)
        val spread = .16 + .26*intensity
        level.sendParticles(ParticleTypes.SPLASH,x,top,z,count,spread,.05,spread,.07+.14*intensity)
        level.sendParticles(ParticleTypes.BUBBLE,x,top-.045,z,count/3,.12,.02,.12,.05)
        if (speed > .4) level.sendParticles(ParticleTypes.FALLING_WATER,x,top+.18+.48*intensity,z,
            count/3,spread,.11+.16*intensity,spread,.04)
        if (!entity.isSilent) level.playSound(null,x,top,z,
            if (speed >= 1.25) SoundEvents.PLAYER_SPLASH_HIGH_SPEED else SoundEvents.PLAYER_SPLASH,
            entity.soundSource,(.28+.72*intensity).toFloat(),(1.18-.4*intensity).toFloat())
        entity.gameEvent(GameEvent.SPLASH)
    }
}
