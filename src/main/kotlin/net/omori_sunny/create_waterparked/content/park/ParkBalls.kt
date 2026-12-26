package net.omori_sunny.create_waterparked.content.park

import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.FluidTags
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.MoverType
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.projectile.ThrowableItemProjectile
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.registry.ModItems
import java.util.UUID
import kotlin.math.abs
import kotlin.math.ceil

class WaterBalloonItem(props: Properties) : Item(props) {
    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
        val stack = player.getItemInHand(hand)
        if (level is ServerLevel) {
            val balloon = WaterBalloonEntity(ModEntityTypes.WATER_BALLOON, level)
            balloon.owner = player
            balloon.setPos(player.x, player.eyeY - .1, player.z)
            balloon.item = stack.copyWithCount(1)
            balloon.shootFromRotation(player, player.xRot, player.yRot, 0f, 1.2f, 1f)
            if (!level.addFreshEntity(balloon)) return InteractionResultHolder.fail(stack)
            player.cooldowns.addCooldown(this, 8)
            stack.consume(1, player)
            level.playSound(null, player.blockPosition(), SoundEvents.SPLASH_POTION_THROW, SoundSource.PLAYERS, .6f, 1.1f)
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide)
    }
}

class WaterBalloonEntity(type: EntityType<out WaterBalloonEntity>, level: Level) : ThrowableItemProjectile(type, level) {
    override fun getDefaultItem(): Item = ModItems.WATER_BALLOON
    override fun onHit(hit: HitResult) = burst(hit)
    override fun tick() {
        super.tick()
        if (isInWater || tickCount >= 100) burst(null)
    }

    private fun burst(hit: HitResult?) {
        val world = level() as? ServerLevel ?: return
        if (isRemoved) return
        val player = owner as? Player
        discard()
        ParkSplash.burst(world, player, hit?.location ?: position(), hit as? BlockHitResult)
    }
}

class BeachBallItem(props: Properties) : Item(props) {
    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
        val stack = player.getItemInHand(hand)
        if (level is ServerLevel) {
            val ball = BeachBallEntity(ModEntityTypes.BEACH_BALL, level)
            val center = player.eyePosition.add(player.lookAngle.scale(.8))
            ball.setPos(center.subtract(0.0, .375, 0.0))
            val box = ball.boundingBox
            if (!level.worldBorder.isWithinBounds(box) || !level.hasChunksAt(BlockPos.containing(box.minX, box.minY, box.minZ), BlockPos.containing(box.maxX, box.maxY, box.maxZ)) ||
                !level.noCollision(ball) || level.clip(ClipContext(player.eyePosition, center, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).type != HitResult.Type.MISS) return InteractionResultHolder.fail(stack)
            ball.ballStack = stack
            ball.deltaMovement = player.lookAngle.scale(.72).add(player.deltaMovement)
            if (!level.addFreshEntity(ball)) return InteractionResultHolder.fail(stack)
            stack.consume(1, player)
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide)
    }
}

class BeachBallEntity(type: EntityType<out BeachBallEntity>, level: Level) : Entity(type, level) {
    companion object {
        private val STACK = SynchedEntityData.defineId(BeachBallEntity::class.java, EntityDataSerializers.ITEM_STACK)
    }

    private var lastBounce = -6
    private val recentHits = mutableMapOf<UUID, Long>()
    var ballStack: ItemStack
        get() = entityData.get(STACK)
        set(value) { if (value.`is`(ModItems.BEACH_BALL)) entityData.set(STACK, value.copyWithCount(1)) }

    override fun defineSynchedData(builder: SynchedEntityData.Builder) { builder.define(STACK, ItemStack(ModItems.BEACH_BALL)) }
    override fun isPickable() = !isRemoved
    override fun readAdditionalSaveData(tag: CompoundTag) {
        ballStack = ItemStack.parseOptional(registryAccess(), tag.getCompound("Ball"))
    }
    override fun addAdditionalSaveData(tag: CompoundTag) { tag.put("Ball", ballStack.save(registryAccess())) }

    fun allowHit(player: Player): Boolean {
        recentHits.entries.removeIf { it.value <= level().gameTime }
        return recentHits.putIfAbsent(player.uuid, level().gameTime + 5) == null
    }

    override fun interact(player: Player, hand: InteractionHand): InteractionResult {
        if (isRemoved || player.isSpectator || !player.isShiftKeyDown || !player.getItemInHand(hand).isEmpty) return InteractionResult.PASS
        if (!level().isClientSide) {
            val stack = ballStack.copy()
            if (!player.inventory.add(stack) || !stack.isEmpty) return InteractionResult.FAIL
            discard()
        }
        return InteractionResult.sidedSuccess(level().isClientSide)
    }

    override fun hurt(source: DamageSource, amount: Float): Boolean {
        val player = source.directEntity as? Player ?: return false
        if (!level().isClientSide && player.hasLineOfSight(this)) ParkSplash.push(player, this, player.lookAngle, .55, .27)
        return false
    }

    override fun playerTouch(player: Player) {
        if (player.isSprinting && !level().isClientSide) ParkSplash.push(player, this, position().subtract(player.position()), .68, .28)
    }

    override fun tick() {
        super.tick()
        if (level().isClientSide || isRemoved) return
        val pos = BlockPos.containing(x, y + .01, z)
        val fluid = level().getFluidState(pos)
        var v = if (fluid.`is`(FluidTags.WATER)) {
            val above = pos.above()
            val surface = if (level().getFluidState(above).`is`(FluidTags.WATER)) pos.y + 1.75 else pos.y + fluid.getHeight(level(), pos).toDouble()
            deltaMovement.multiply(.94, .85, .94).add(0.0, ((surface - y - .375) * .13).coerceIn(-.035, .09), 0.0)
        } else deltaMovement.add(0.0, -.035, 0.0).scale(.99)
        if (v.lengthSqr() > 2.25) v = v.normalize().scale(1.5)
        val steps = ceil(v.length() / .2).toInt().coerceIn(1, 8)
        var bounced = false
        repeat(steps) {
            val before = position()
            val step = v.scale(1.0 / steps)
            move(MoverType.SELF, step)
            val moved = position().subtract(before)
            fun reflect(speed: Double, difference: Double, factor: Double): Double {
                if (abs(difference) < 1e-6) return speed
                if (abs(speed * factor) < .06) return 0.0
                bounced = true
                return -speed * factor
            }
            v = Vec3(reflect(v.x, moved.x - step.x, .72), reflect(v.y, moved.y - step.y, .64), reflect(v.z, moved.z - step.z, .72))
        }
        deltaMovement = if (onGround() && v.lengthSqr() < .0036) Vec3.ZERO else v
        if (bounced && tickCount - lastBounce >= 6) {
            lastBounce = tickCount
            playSound(SoundEvents.SLIME_BLOCK_FALL, .5f, 1.2f)
        }
    }
}
