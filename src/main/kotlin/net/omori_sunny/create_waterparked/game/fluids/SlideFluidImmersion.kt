package net.omori_sunny.create_waterparked.game.fluids

import net.minecraft.core.component.DataComponents
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.EffectCures
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat2x2Entity
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.flow.solver.FlowMath
import net.omori_sunny.create_waterparked.game.flow.solver.FilmContact
import net.omori_sunny.create_waterparked.game.flow.solver.ContactIndex
import net.omori_sunny.create_waterparked.game.flow.solver.JetIndex
import net.omori_sunny.create_waterparked.game.physics.MainSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.SlideSpaceAccess
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation as Water
import java.util.WeakHashMap
import kotlin.math.*

/** Capture on the server thread before passing a prepared ride to a worker. */
data class FlowResponse(val k: Double = ModConfig.flowResponse(), val kMax: Double = ModConfig.flowMaxResponse(),
                        val cap: Double = ModConfig.flowMaxAcceleration(), val target: Double = ModConfig.flowTargetSpeedLimit(),
                        val safety: Double = ModConfig.flowSafetySpeedLimit(), val mass: Double = 1.0) {
    fun apply(v: Vec3,axis: Vec3,u: Double,gravity: Vec3,dt: Double,wet: Double,mu: Double): Vec3 {
        val old = v.dot(axis)
        val slope = gravity.dot(axis)
        val response = (k*wet*sqrt(mu)/mass).coerceIn(.0,kMax)
        val next = FlowMath.advance(old,u.coerceIn(-target,target),response,slope,dt,cap)
        return limit(v.add(gravity.scale(dt)).add(axis.scale(next-old-slope*dt)))
    }
    fun limit(v: Vec3) = when {
        !v.lengthSqr().isFinite() -> Vec3.ZERO
        v.lengthSqr() > safety*safety -> v.normalize().scale(safety)
        else -> v
    }
    companion object {
        fun forEntity(entity: Entity): FlowResponse {
            val mass = when (entity) {
                is InflatableBoat2x2Entity -> 2.6+.3*entity.passengers.size
                is InflatableBoat1x2Entity -> 1.6+.3*entity.passengers.size
                is ItemEntity -> .4+.4*entity.item.count/max(1,entity.item.maxStackSize)
                is Player -> 1.0
                else -> (entity.bbWidth*entity.bbWidth*entity.bbHeight/.65).coerceIn(.5,4.0)
            }
            return FlowResponse(mass=mass)
        }
    }
}

/** Read-only view of a single published space, valid for the current server tick. */
internal class ImmersionSpace(val access: SlideSpaceAccess, val contacts: ContactIndex, val jets: JetIndex)

/** Effects never advance inventory, sessions or position. An actual contact is required on every application. */
object SlideFluidImmersion {
    private class History(val level: ServerLevel,var position: Vec3,var tick: Long) {
        val next = LongArray(FluidCategory.entries.size) { Long.MIN_VALUE }
        var wetThrough = Long.MIN_VALUE
        var lastPotion = Long.MIN_VALUE
    }
    private val history = WeakHashMap<Entity,History>()
    fun clear() = history.clear()
    internal fun unload(level: ServerLevel) {
        history.values.removeIf { it.level === level }
    }
    fun wet(entity: Entity) = history[entity]?.let { it.level === entity.level() && it.wetThrough >= it.level.gameTime } == true
    private fun exempt(e: Entity) = e.isRemoved || e.isSpectator || !e.isAlive
    private inline fun body(e: Entity,p: Vec3,visit: (Vec3,Double)->Unit) {
        val h = e.bbHeight.toDouble(); val r = minOf(1.0,e.bbWidth*.5,h*.5)
        // Keep the extra sphere tangent to the feet; a full-width sphere here reaches below the player.
        if (r > .08) visit(p.add(.0,.08,.0),.08)
        for (i in 0 until if (h-2*r < .001) 1 else 3) {
            visit(p.add(.0,r+(h-2*r)*i*.5,.0),r)
        }
    }
    private fun probe(e: Entity, p: Vec3, space: ImmersionSpace): FilmContact? {
        if (space.contacts.isEmpty) return null
        val a = space.access
        var best: FilmContact? = null
        body(e,p) { center,r ->
            val radius = if (a is MainSlideSpaceAccess) r else a.localVector(p,Vec3(.0,r,.0)).length()
            val hit = space.contacts.at(a.worldToLocal(center),radius) ?: return@body
            if (hit.depth > (best?.depth ?: -1.0)) best = hit
        }
        return best
    }
    private fun jet(e: Entity, p: Vec3, space: ImmersionSpace): SlideFluidSpec? {
        if (space.jets.isEmpty) return null
        body(e,p) { center,r -> space.jets.at(center,r)?.let { return it } }
        return null
    }
    fun tick(level: ServerLevel) = tick(level, Water.accesses(level).mapNotNull(Water::immersion))

    internal fun tick(level: ServerLevel, accesses: List<ImmersionSpace>) {
        if (accesses.isEmpty() || !ModConfig.slideImmersion()) return
        val now = level.gameTime
        val candidates = LinkedHashSet<Entity>()
        val collect = { box: net.minecraft.world.phys.AABB ->
            candidates.addAll(level.getEntities(null,box) { (it is LivingEntity || it is ItemEntity) && !exempt(it) })
            Unit
        }
        for (space in accesses) {
            space.contacts.nearby(space.access, collect)
            space.jets.nearby(collect)
        }
        for (entity in candidates) {
            val p = entity.position()
            val old = history[entity]?.takeIf { it.level === level } ?: History(level,p,now-1).also { history[entity] = it }
            if (old.tick == now) continue
            val from = if (old.tick == now-1 && old.position.distanceToSqr(p) <= 36) old.position else p
            old.tick = now; old.position = p
            val count = ceil(from.distanceTo(p)/.2).toInt().coerceIn(1,30)
            var fluid: SlideFluidSpec? = null
            // Prefer the most recent contact when crossing from lava into water.
            for (i in count downTo 1) {
                val point = from.lerp(p,i.toDouble()/count)
                var depth = -1.0
                for (a in accesses) {
                    val hit = probe(entity,point,a)
                    if (hit != null && hit.depth > depth) { fluid = hit.fluid; depth = hit.depth }
                    if (fluid == null) fluid = jet(entity,point,a)
                }
                if (fluid != null) break
            }
            val f = fluid ?: continue
            if (f.category == FluidCategory.WATER) old.wetThrough = now+2
            val index = f.category.ordinal
            val entering = old.lastPotion < now-2
            if (f.category == FluidCategory.POTION) old.lastPotion = now
            val ready = old.next[index] <= now
            if (ready || f.category == FluidCategory.LAVA && !entity.isOnFire) {
                val delay = apply(entity,f,entering,ready)
                if (ready) old.next[index] = now+delay
            }
        }
    }

    /** Call only for the FREE motion owner; gravity and wall response have already run in vanilla. */
    fun pushFree(entity: Entity) {
        val level = entity.level() as? ServerLevel ?: return
        pushFree(entity, Water.accesses(level).mapNotNull(Water::immersion))
    }

    internal fun pushFree(entity: Entity, spaces: List<ImmersionSpace>) {
        if (spaces.isEmpty() || exempt(entity) || entity.isPassenger || entity is LivingEntity && entity.isFallFlying ||
            entity is Player && entity.abilities.flying) return
        for (space in spaces) {
            val hit = probe(entity,entity.position(),space) ?: continue
            val a = space.access
            val carrier = a.worldVelocityAt(hit.point)
            val local = a.localVector(a.toWorld(hit.point),entity.deltaMovement.scale(20.0).subtract(carrier))
            val wet = (hit.depth/.035).coerceIn(.0,1.0)
            val next = FlowResponse.forEntity(entity).apply(local,hit.tangent,hit.speed,Vec3.ZERO,.05,wet,hit.fluid.relativeViscosity)
            entity.addDeltaMovement(a.worldVector(hit.point,next.subtract(local)).scale(.05))
            return
        }
    }
    private fun apply(e: Entity,f: SlideFluidSpec,entering: Boolean,ready: Boolean): Long {
        if (e is InflatableBoat1x2Entity) return 10
        val living = e as? LivingEntity
        val creative = e is Player && e.isCreative
        when (f.category) {
            FluidCategory.WATER -> {
                if (e.isOnFire) { e.clearFire(); e.setSharedFlagOnFire(false) }
                return 1
            }
            FluidCategory.LAVA -> {
                if (e.fireImmune() || !ModConfig.slideFluidDamage()) return 10
                val source = e.damageSources().lava()
                // lavaHurt already ignites for 15 s. Keep the visual even when damage is suppressed.
                if (ready && !creative && !e.isInLava && living?.hasEffect(MobEffects.FIRE_RESISTANCE) != true &&
                    !e.isInvulnerableTo(source) && !(e is ItemEntity && !e.item.canBeHurtBy(source))) {
                    e.lavaHurt()
                } else if (!e.isInLava || e.remainingFireTicks < 20) e.igniteForSeconds(15f)
                if (e.isOnFire) e.setSharedFlagOnFire(true)
                return 10
            }
            FluidCategory.TEA -> {
                if (living != null) living.addEffect(MobEffectInstance(MobEffects.DIG_SPEED,60,0))
                return 20
            }
            FluidCategory.HONEY -> {
                living?.removeEffectsCuredBy(EffectCures.HONEY)
                e.fallDistance = 0f
                return 10
            }
            FluidCategory.MILK -> { living?.removeEffectsCuredBy(EffectCures.MILK); return 20 }
            FluidCategory.POTION -> {
                if (!ModConfig.slidePotionEffects() || living == null || creative) return 20
                val contents = f.stack.get(DataComponents.POTION_CONTENTS) ?: return 20
                for (effect in contents.allEffects.take(16)) {
                    val type = effect.effect.value()
                    val amp = effect.amplifier.coerceIn(0,4)
                    if (type.isInstantenous) {
                        if (entering && ModConfig.slideFluidDamage()) type.applyInstantenousEffect(null,null,living,amp,.25)
                    } else if (ModConfig.slideFluidDamage() || type.isBeneficial) {
                        val duration = if (effect.isInfiniteDuration) 60 else effect.duration.coerceIn(1,60)
                        living.addEffect(MobEffectInstance(effect.effect,duration,amp))
                    }
                }
                return 40
            }
            else -> return 20
        }
    }
}
