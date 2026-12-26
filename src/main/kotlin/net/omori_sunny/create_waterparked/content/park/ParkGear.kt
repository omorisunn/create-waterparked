package net.omori_sunny.create_waterparked.content.park

import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.FluidTags
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Pose
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Equipable
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.UseAnim
import net.minecraft.world.level.Level
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent
import net.neoforged.neoforge.event.tick.PlayerTickEvent
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.game.physics.PlayerSlideController
import java.util.WeakHashMap

class ParkWearable(props: Properties, private val slot: EquipmentSlot) : Item(props), Equipable {
    override fun getEquipmentSlot() = slot
    override fun getEquipmentSlot(stack: ItemStack) = slot
    override fun getEquipSound() = SoundEvents.ARMOR_EQUIP_LEATHER
    override fun use(level: Level, player: Player, hand: InteractionHand) = swapWithEquipmentSlot(this, level, player, hand)
}

private fun Player.freeToFloat() = !isPassenger && !isSpectator && !abilities.flying && !isFallFlying && pose != Pose.SITTING &&
    (level().isClientSide || !PlayerSlideController.isSliding(this))

object ParkGearEvents {
    private val floating = WeakHashMap<Player, Boolean>()

    fun tick(event: PlayerTickEvent.Post) {
        val player = event.entity
        val server = player.level() as? ServerLevel
        if (server == null && !player.isLocalPlayer) return
        val submerged = player.isEyeInFluid(FluidTags.WATER)
        if (server != null && submerged && player.tickCount % 10 == 0 && player.getItemBySlot(EquipmentSlot.HEAD).`is`(ModItems.SNORKEL_GOGGLES)) {
            player.airSupply = minOf(player.maxAirSupply, player.airSupply + 7)
        }
        val ring = player.isInWater && player.getItemBySlot(EquipmentSlot.CHEST).`is`(ModItems.STRIPED_SWIM_RING)
        if (server != null) {
            if (!ring) floating.remove(player)
            else if (floating.put(player, true) == null) server.playSound(null, player.blockPosition(), SoundEvents.PLAYER_SPLASH, SoundSource.PLAYERS, .4f, 1.2f)
        }
        if (!ring || player.isShiftKeyDown || !player.freeToFloat()) return
        val v = player.deltaMovement
        val limit = if (submerged) .09 else 0.0
        if (v.y < limit) player.setDeltaMovement(v.x, minOf(v.y + .025, limit), v.z)
    }

    fun attack(event: AttackEntityEvent) {
        val player = event.entity
        val target = event.target
        if (!player.mainHandItem.`is`(ModItems.FOAM_NOODLE) || (target !is LivingEntity && target !is BeachBallEntity)) return
        event.isCanceled = true
        if (player.level().isClientSide || player.cooldowns.isOnCooldown(ModItems.FOAM_NOODLE) || !player.hasLineOfSight(target)) return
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
        if (level is ServerLevel) {
            player.cooldowns.addCooldown(this, 100)
            level.playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_FLUTE.value(), SoundSource.PLAYERS, 1f, 1.6f)
            val targets = level.players().asSequence().filter {
                it.isAlive && !it.isSpectator && it.isInWater && it.distanceToSqr(player) <= 144.0 && (it === player || player.hasLineOfSight(it))
            }.sortedBy { it.distanceToSqr(player) }.take(16)
            for (target in targets) {
                val active = target.getEffect(MobEffects.DOLPHINS_GRACE)
                if (active != null && (active.amplifier > 0 || active.isInfiniteDuration || active.duration >= 60)) continue
                target.addEffect(MobEffectInstance(MobEffects.DOLPHINS_GRACE, 60))
                level.sendParticles(ParticleTypes.BUBBLE, target.x, target.y + .5, target.z, 4, .25, .3, .25, .05)
            }
        }
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide)
    }
}

class MelonIcePopItem(props: Properties) : Item(props) {
    override fun finishUsingItem(stack: ItemStack, level: Level, entity: LivingEntity): ItemStack {
        val result = super.finishUsingItem(stack, level, entity)
        if (!level.isClientSide) entity.addEffect(MobEffectInstance(MobEffects.DOLPHINS_GRACE, 100))
        return result
    }
}
