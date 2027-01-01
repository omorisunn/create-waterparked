package net.omori_sunny.create_waterparked.content.park

import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Pose
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Equipable
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.UseAnim
import net.minecraft.world.level.Level
import net.neoforged.neoforge.common.NeoForgeMod
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent
import net.neoforged.neoforge.event.tick.PlayerTickEvent
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.game.isRayLoaded
import net.omori_sunny.create_waterparked.game.physics.PlayerSlideController
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

class ParkWearable(props: Properties, private val slot: EquipmentSlot) : Item(props), Equipable {
    override fun getEquipmentSlot() = slot
    override fun getEquipmentSlot(stack: ItemStack) = slot
    override fun getEquipSound() = SoundEvents.ARMOR_EQUIP_LEATHER
    override fun use(level: Level, player: Player, hand: InteractionHand) = swapWithEquipmentSlot(this, level, player, hand)
}

internal fun Item.canUseParkItem(level: Level, player: Player, stack: ItemStack): Boolean =
    stack.`is`(this) && player.level() === level && player.isAlive && !player.isSpectator && !player.cooldowns.isOnCooldown(this)

// Joining a level posts a synchronous event before the entity is visible and before
// the caller consumes the stack or starts the cooldown. Keep only active calls.
private val pendingThrows = ConcurrentHashMap.newKeySet<Pair<Player, Item>>()

internal fun ServerLevel.spawnParkThrow(player: Player, hand: InteractionHand, stack: ItemStack, entity: Entity): Boolean {
    val key = player to stack.item
    if (!pendingThrows.add(key)) return false
    try {
        if (!addFreshEntity(entity)) return false
        if (entity.isAlive && entity.level() === this && player.getItemInHand(hand) === stack &&
            key.second.canUseParkItem(this, player, stack)) return true
        // A listener exchanged the held stack or invalidated this throw before it returned.
        entity.discard()
        return false
    } finally {
        pendingThrows.remove(key)
    }
}

private fun Player.freeToFloat() = !isPassenger && !isSpectator && !abilities.flying && !isFallFlying && pose != Pose.SITTING &&
    (level().isClientSide || !PlayerSlideController.isSliding(this))

internal fun Player.hasLoadedLineOfSight(target: Entity): Boolean {
    if (level() !== target.level()) return false
    val from = eyePosition
    val to = target.eyePosition
    // Match vanilla's distance guard before checking any chunks between the entities.
    return from.distanceToSqr(to) <= 128.0 * 128.0 && level().isRayLoaded(from, to) && hasLineOfSight(target)
}

object ParkGearEvents {
    private val floating = WeakHashMap<Player, Boolean>()

    fun tick(event: PlayerTickEvent.Post) {
        val player = event.entity
        val server = player.level() as? ServerLevel
        if (server == null && !player.isLocalPlayer) return
        val ring = player.isInWater && player.getItemBySlot(EquipmentSlot.CHEST).`is`(ModItems.STRIPED_SWIM_RING)
        if (server != null) {
            if (!ring) {
                if (floating.isNotEmpty()) floating.remove(player)
            } else if (floating.put(player, true) == null) {
                server.playSound(null, player.blockPosition(), SoundEvents.PLAYER_SPLASH, SoundSource.PLAYERS, .4f, 1.2f)
            }
        }
        val snorkel = server != null && player.tickCount % 10 == 0 && player.getItemBySlot(EquipmentSlot.HEAD).`is`(ModItems.SNORKEL_GOGGLES)
        if (!ring && !snorkel) return
        val submerged = player.isEyeInFluidType(NeoForgeMod.WATER_TYPE.value())
        if (snorkel && submerged) player.airSupply = minOf(player.maxAirSupply, player.airSupply + 7)
        if (!ring || player.isShiftKeyDown || !player.freeToFloat()) return
        val v = player.deltaMovement
        val limit = if (submerged) .09 else 0.0
        if (v.y < limit) player.setDeltaMovement(v.x, minOf(v.y + .025, limit), v.z)
    }

    fun attack(event: AttackEntityEvent) {
        val player = event.entity
        val target = event.target
        if (target is BeachBallEntity && player.mainHandItem.`is`(ModItems.BEACH_PADDLE)) {
            event.isCanceled = true
            ModItems.BEACH_PADDLE.volley(player, target)
            return
        }
        if (!player.mainHandItem.`is`(ModItems.FOAM_NOODLE) || (target !is LivingEntity && target !is BeachBallEntity)) return
        event.isCanceled = true
        if (player.level().isClientSide || player.cooldowns.isOnCooldown(ModItems.FOAM_NOODLE) || !player.hasLoadedLineOfSight(target)) return
        if (!ParkSplash.push(player, target, player.lookAngle, if (target is BeachBallEntity) .63 else .42, .13)) return
        player.cooldowns.addCooldown(ModItems.FOAM_NOODLE, 10)
        target.playSound(SoundEvents.SLIME_BLOCK_HIT, .6f, 1.2f)
    }
}

class FoamNoodleItem(props: Properties) : Item(props) {
    override fun getUseDuration(stack: ItemStack, entity: LivingEntity) = 40
    override fun getUseAnimation(stack: ItemStack) = UseAnim.BLOCK
    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
        if (!player.isInWater) return InteractionResultHolder.pass(player.getItemInHand(hand))
        player.startUsingItem(hand)
        return InteractionResultHolder.consume(player.getItemInHand(hand))
    }

    override fun onUseTick(level: Level, entity: LivingEntity, stack: ItemStack, remaining: Int) {
        if (entity !is Player || !entity.isInWater || !entity.freeToFloat()) return
        val v = entity.deltaMovement
        if (v.y < -.025) entity.setDeltaMovement(v.x, -.025, v.z)
    }
}

class ParasolItem(props: Properties) : Item(props) {
    override fun getUseDuration(stack: ItemStack, entity: LivingEntity) = 72000
    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
        player.startUsingItem(hand)
        if (!level.isClientSide) level.playSound(null, player.blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, .7f, 1.1f)
        return InteractionResultHolder.consume(player.getItemInHand(hand))
    }

    override fun onUseTick(level: Level, entity: LivingEntity, stack: ItemStack, remaining: Int) {
        if (entity !is Player || !entity.freeToFloat() || entity.isInWater || entity.isInLava) return
        val v = entity.deltaMovement
        if (v.y >= 0) return
        entity.setDeltaMovement(v.x, maxOf(-.16, v.y), v.z)
        entity.fallDistance = minOf(entity.fallDistance, 1f)
    }
}

class WhistleItem(props: Properties) : Item(props) {
    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
        val stack = player.getItemInHand(hand)
        if (!canUseParkItem(level, player, stack)) return InteractionResultHolder.fail(stack)
        if (level is ServerLevel) {
            player.cooldowns.addCooldown(this, 100)
            level.playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_FLUTE.value(), SoundSource.PLAYERS, 1f, 1.6f)
            val targets = level.getEntitiesOfClass(Player::class.java, player.boundingBox.inflate(12.0)) {
                it.isAlive && !it.isSpectator && it.isInWater && it.distanceToSqr(player) <= 144.0
            }
            // Sort only crowded pools and stop casting rays after the first 16 visible swimmers.
            if (targets.size > 16) targets.sortBy { it.distanceToSqr(player) }
            var visible = 0
            for (target in targets) {
                if (visible == 16) break
                if (target !== player && !player.hasLoadedLineOfSight(target)) continue
                visible++
                val active = target.getEffect(MobEffects.DOLPHINS_GRACE)
                if (active != null && (active.amplifier > 0 || active.isInfiniteDuration || active.duration >= 60)) continue
                target.addEffect(MobEffectInstance(MobEffects.DOLPHINS_GRACE, 60))
                level.sendParticles(ParticleTypes.BUBBLE, target.x, target.y + .5, target.z, 4, .25, .3, .25, .05)
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide)
    }
}

class MelonIcePopItem(props: Properties) : Item(props) {
    override fun finishUsingItem(stack: ItemStack, level: Level, entity: LivingEntity): ItemStack {
        val result = super.finishUsingItem(stack, level, entity)
        if (!level.isClientSide) entity.addEffect(MobEffectInstance(MobEffects.DOLPHINS_GRACE, 100))
        return result
    }
}
