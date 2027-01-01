package net.omori_sunny.create_waterparked.content.park

import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.stats.Stats
import net.minecraft.tags.FluidTags
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.projectile.ThrowableItemProjectile
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.CollisionContext
import net.omori_sunny.create_waterparked.content.pool.ReelLine
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.game.isRayLoaded
import net.omori_sunny.create_waterparked.game.physics.PoolSurfaceClip
import java.util.Optional

class RescueRingItem(props: Properties) : Item(props) {
    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
        val stack = player.getItemInHand(hand)
        if (!canUseParkItem(level, player, stack)) return InteractionResultHolder.fail(stack)
        if (level is ServerLevel) {
            val ring = RescueRingEntity(ModEntityTypes.RESCUE_RING, level)
            ring.owner = player
            ring.setPos(player.x, player.eyeY - .1, player.z)
            val aim = player.lookAngle
            ring.shoot(aim.x, aim.y, aim.z, 1.1f, 0f)
            if (!level.spawnParkThrow(player, hand, stack, ring)) return InteractionResultHolder.fail(stack)
            player.cooldowns.addCooldown(this, RescueAid.COOLDOWN_TICKS)
            player.awardStat(Stats.ITEM_USED.get(this))
            level.playSound(null, player.blockPosition(), SoundEvents.FISHING_BOBBER_THROW, SoundSource.PLAYERS, .8f, .85f)
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide)
    }
}

/** The thrown copy is transient. Never move a player, drop a second item or transfer inventory contents. */
class RescueRingEntity(type: EntityType<out RescueRingEntity>, level: Level) : ThrowableItemProjectile(type, level) {
    internal var line: ReelLine? = null
        private set
    internal val spool: BlockPos? get() = entityData.get(SPOOL).orElse(null)
    internal var held: Boolean
        get() = entityData.get(HELD)
        set(value) = entityData.set(HELD, value)

    override fun defineSynchedData(builder: SynchedEntityData.Builder) {
        super.defineSynchedData(builder)
        builder.define(SPOOL, Optional.empty())
        builder.define(HELD, false)
    }

    internal fun tether(line: ReelLine, pos: BlockPos) {
        this.line = line
        entityData.set(SPOOL, Optional.of(pos))
        held = true
    }

    internal companion object {
        private val SPOOL = SynchedEntityData.defineId(RescueRingEntity::class.java, EntityDataSerializers.OPTIONAL_BLOCK_POS)
        private val HELD = SynchedEntityData.defineId(RescueRingEntity::class.java, EntityDataSerializers.BOOLEAN)
        var observeHand: ((RescueRingEntity) -> Unit)? = null
    }

    override fun getDefaultItem(): Item = ModItems.RESCUE_RING
    override fun canUsePortal(allowPassengers: Boolean) = false

    override fun tick() {
        val level = level()
        if (spool != null) {
            // The reel owns collision and the return trip. Never run the loose item's splash search.
            baseTick()
            if (level is ServerLevel) line?.tick() ?: discard()
            else if (held) {
                (owner as? Player)?.let { setPos(ReelLine.hand(it)) }
                observeHand?.invoke(this)
            } else setPos(position().add(deltaMovement))
            return
        }
        if (level is ServerLevel) {
            val thrower = owner as? Player
            val start = position()
            val end = start.add(deltaMovement)
            if (tickCount >= 30 || thrower == null || !thrower.isAlive || thrower.isSpectator || thrower.level() !== level ||
                !level.worldBorder.isWithinBounds(end) ||
                !level.isRayLoaded(start, end)) {
                discard()
                return
            }
            // A fast throw can cross shallow water and strike the bottom in a single tick.
            val hit = level.clip(PoolSurfaceClip(start, end, CollisionContext.of(this)))
            if (hit.type == HitResult.Type.BLOCK) {
                val state = level.getBlockState(hit.blockPos)
                if (state.fluidState.`is`(FluidTags.WATER) && state.getCollisionShape(level, hit.blockPos).isEmpty) {
                    splash(level, hit.location)
                    return
                }
            }
        }
        super.tick()
    }

    override fun onHit(hit: HitResult) {
        val level = level() as? ServerLevel ?: return
        val swimmer = (hit as? EntityHitResult)?.entity as? Player
        if (swimmer?.isInWater == true) splash(level, hit.location) else discard()
    }

    private fun splash(level: ServerLevel, point: Vec3) {
        if (isRemoved) return
        discard()
        val origin = BlockPos.containing(point)
        level.sendParticles(ParticleTypes.SPLASH, point.x, point.y, point.z, 22, .35, .15, .35, .08)
        level.playSound(null, origin, SoundEvents.FISHING_BOBBER_SPLASH, SoundSource.PLAYERS, .85f, .9f)
        val swimmers = level.getEntitiesOfClass(Player::class.java, AABB(point, point).inflate(RescueAid.RADIUS)) {
            it.isAlive && !it.isSpectator && it.isInWater && level.worldBorder.isWithinBounds(it.blockPosition())
        }
        level.rescueTarget(point, swimmers, RescueAid.RADIUS)?.receiveRescueAid()
    }
}

internal fun ServerLevel.rescueTarget(origin: Vec3, swimmers: List<Player>, reach: Double): Player? =
    RescueAid.chooseInRange(swimmers, reach,
        { it.airSupply.toDouble() / maxOf(1, it.maxAirSupply) },
        { it.boundingBox.center.distanceToSqr(origin) }
    ) {
        val center = it.boundingBox.center
        isRayLoaded(origin, center) &&
            clip(ClipContext(origin, center, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, it)).type == HitResult.Type.MISS
    }

/** Both the handheld ring and a station reel aid one swimmer without moving them. */
internal fun Player.receiveRescueAid() {
    airSupply = RescueAid.airAfterRescue(airSupply, maxAirSupply)
    val active = getEffect(MobEffects.WATER_BREATHING)
    if (active == null || (active.amplifier == 0 && !active.isInfiniteDuration && active.duration < RescueAid.BREATHING_TICKS)) {
        addEffect(MobEffectInstance(MobEffects.WATER_BREATHING, RescueAid.BREATHING_TICKS))
    }
}
