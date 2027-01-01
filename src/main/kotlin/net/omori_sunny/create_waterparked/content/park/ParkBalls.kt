package net.omori_sunny.create_waterparked.content.park

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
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
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.court.BeachTargetBlock
import net.neoforged.neoforge.common.util.FakePlayer
import net.omori_sunny.create_waterparked.content.parkwork.PoloShot
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.game.isRayLoaded
import java.util.UUID
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

class WaterBalloonItem(props: Properties) : Item(props) {
    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
        val stack = player.getItemInHand(hand)
        if (!canUseParkItem(level, player, stack)) return InteractionResultHolder.fail(stack)
        if (level is ServerLevel) {
            val balloon = WaterBalloonEntity(ModEntityTypes.WATER_BALLOON, level)
            balloon.owner = player
            balloon.setPos(player.x, player.eyeY - .1, player.z)
            balloon.item = stack.copyWithCount(1)
            balloon.shootFromRotation(player, player.xRot, player.yRot, 0f, 1.2f, 1f)
            if (!level.spawnParkThrow(player, hand, stack, balloon)) return InteractionResultHolder.fail(stack)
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
        val level = level()
        if (level is ServerLevel) {
            val start = position()
            val end = start.add(deltaMovement)
            if (!level.worldBorder.isWithinBounds(end) || !level.isRayLoaded(start, end)) {
                discard()
                return
            }
        }
        super.tick()
        if (isInWater || tickCount >= 100) burst(null)
    }

    private fun burst(hit: HitResult?) {
        val world = level() as? ServerLevel ?: return
        if (isRemoved) return
        val player = owner as? Player
        discard()
        if (hit is BlockHitResult) BeachTargetBlock.hit(world, hit.blockPos, hit.direction)
        ParkSplash.burst(world, player, hit?.location ?: position(), hit as? BlockHitResult)
    }
}

class BeachBallItem(props: Properties) : Item(props) {
    /** Set a ball on the centre of a service mark. A normal right click still throws it. */
    override fun useOn(context: UseOnContext): InteractionResult {
        val player = context.player ?: return InteractionResult.PASS
        if (!player.isShiftKeyDown || context.clickedFace != Direction.UP) return InteractionResult.PASS
        val level = context.level
        val tile = context.clickedPos
        val stack = context.itemInHand
        if (!canUseParkItem(level, player, stack) || !player.mayBuild() ||
            !player.canInteractWithBlock(tile, .0) || !level.isLoaded(tile) ||
            !level.mayInteract(player, tile) || !level.mayInteract(player, tile.above()) ||
            !level.getBlockState(tile).isFaceSturdy(level, tile, Direction.UP)) return InteractionResult.FAIL
        if (level is ServerLevel) {
            val center = Vec3.atBottomCenterOf(tile.above()).add(.0, .375, .0)
            if (!launch(level, player, context.hand, stack, center, Vec3.ZERO)) return InteractionResult.FAIL
        }
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
        val stack = player.getItemInHand(hand)
        if (!canUseParkItem(level, player, stack)) return InteractionResultHolder.fail(stack)
        if (level is ServerLevel) {
            val aim = player.lookAngle
            if (!launch(level, player, hand, stack, player.eyePosition.add(aim.scale(.8)), aim.scale(.72).add(player.deltaMovement)))
                return InteractionResultHolder.fail(stack)
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide)
    }

    private fun launch(level: ServerLevel, player: Player, hand: InteractionHand, stack: ItemStack,
                       center: Vec3, velocity: Vec3): Boolean {
        val ball = BeachBallEntity(ModEntityTypes.BEACH_BALL, level)
        ball.setPos(center.subtract(.0, .375, .0))
        val box = ball.boundingBox
        if (!level.worldBorder.isWithinBounds(box) || level.isOutsideBuildHeight(ball.blockPosition()) ||
            !level.hasChunksAt(BlockPos.containing(box.minX, box.minY, box.minZ), BlockPos.containing(box.maxX, box.maxY, box.maxZ)) ||
            !level.isRayLoaded(player.eyePosition, center) || !level.noCollision(ball) ||
            level.clip(ClipContext(player.eyePosition, center, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).type != HitResult.Type.MISS ||
            level.getEntitiesOfClass(BeachBallEntity::class.java, box).isNotEmpty()) return false
        ball.deltaMovement = velocity
        return ball.spawnFrom(player, hand, stack)
    }
}

class BeachBallEntity(type: EntityType<out BeachBallEntity>, level: Level) : Entity(type, level) {
    companion object {
        private val STACK = SynchedEntityData.defineId(BeachBallEntity::class.java, EntityDataSerializers.ITEM_STACK)
    }

    internal val roll = if (level.isClientSide) BeachBallRoll(bbWidth * .5) else null
    private var lastBounce = -6
    private var placing = false
    private val recentHits = mutableMapOf<UUID, Long>()
    internal var poloShot: PoloShot? = null
        private set
    var ballStack: ItemStack
        get() = entityData.get(STACK)
        set(value) { if (value.`is`(ModItems.BEACH_BALL)) entityData.set(STACK, value.copyWithCount(1)) }

    override fun defineSynchedData(builder: SynchedEntityData.Builder) { builder.define(STACK, ItemStack(ModItems.BEACH_BALL)) }
    override fun isPickable() = !isRemoved
    override fun readAdditionalSaveData(tag: CompoundTag) {
        poloShot = null
        ballStack = ItemStack.parseOptional(registryAccess(), tag.getCompound("Ball"))
    }
    override fun addAdditionalSaveData(tag: CompoundTag) { tag.put("Ball", ballStack.save(registryAccess())) }

    /** A join or tracking callback can see the ball before the guest pays.
     * Keep pickup closed through the final check of the surface and holder. */
    internal fun spawnFrom(player: Player, hand: InteractionHand, stack: ItemStack,
                           clear: () -> Boolean = { true }): Boolean {
        val world = level() as? ServerLevel ?: return false
        if (placing || isAddedToLevel || !stack.`is`(ModItems.BEACH_BALL)) return false
        val count = stack.count
        ballStack = stack
        placing = true
        var paid = false
        try {
            if (!world.spawnParkThrow(player, hand, stack, this) || !clear()) return false
            if (!isAlive || !isAddedToLevel || level() !== world || player.getItemInHand(hand) !== stack ||
                stack.count != count || ballStack.count != 1 || !ItemStack.isSameItemSameComponents(stack, ballStack)) return false
            stack.consume(1, player)
            paid = true
            return true
        } finally {
            if (!paid && isAddedToLevel && !isRemoved) discard()
            placing = false
        }
    }

    fun allowHit(player: Player): Boolean {
        recentHits.entries.removeIf { it.value <= level().gameTime }
        if (recentHits.putIfAbsent(player.uuid, level().gameTime + 5) != null) return false
        poloShot = if (player is FakePlayer || player.isSpectator || !player.isAlive || placing ||
            !isAddedToLevel || player.level() !== level()) null else PoloShot(position(),level().gameTime+80)
        return true
    }

    override fun interact(player: Player, hand: InteractionHand): InteractionResult {
        val held = player.getItemInHand(hand)
        if (isRemoved || !player.isAlive || player.isSpectator ||
            !(held.`is`(ModItems.BEACH_PADDLE) || (player.isShiftKeyDown && held.isEmpty))) return InteractionResult.PASS
        if (!level().isClientSide) {
            if (placing || !isAddedToLevel || !player.canInteractWithEntity(this, 0.0) ||
                !player.hasLoadedLineOfSight(this)) return InteractionResult.FAIL
            val stack = ballStack.copy()
            val inventory = player.inventory
            // Inventory.add discards a remainder in creative mode. Keep the ball in the world instead.
            if (inventory.freeSlot < 0 && inventory.getSlotWithRemainingSpace(stack) < 0) return InteractionResult.FAIL
            if (!inventory.add(stack) || !stack.isEmpty) return InteractionResult.FAIL
            discard()
        }
        return InteractionResult.sidedSuccess(level().isClientSide)
    }

    override fun hurt(source: DamageSource, amount: Float): Boolean {
        val player = source.directEntity as? Player ?: return false
        if (!level().isClientSide && player.hasLoadedLineOfSight(this)) ParkSplash.push(player, this, player.lookAngle, .55, .27)
        return false
    }

    override fun playerTouch(player: Player) {
        if (player.isSprinting && !level().isClientSide) ParkSplash.push(player, this, position().subtract(player.position()), .68, .28)
    }

    /** Vanilla has already sampled currents this tick. Only skip a zero-displacement
     * move in ordinary source water under open air, never an entity or block tick.
     * No sleep flag: the next impulse or change of water takes effect immediately. */
    private fun floatAtRest(world: ServerLevel, source: BlockPos, above: BlockPos, depth: Double): Boolean {
        val bob = BeachBallMotion.vertical(.0,true,depth)
        // Entity.move ignores displacements squared <= 1e-7. Our collision
        // response clears those velocities except for sub-epsilon drift.
        if (bob*bob > 1e-7 || (bob != .0 && abs(bob) < 1e-6)) return false
        if (!isInWater || onGround() || horizontalCollision || verticalCollision || noPhysics ||
            isPassenger || isVehicle || stuckSpeedMultiplier.lengthSqr() > .0 || isOnFire) return false
        // Sable resolves moving plots inside Entity.move, even on a still
        // ball. An O(1) count keeps those worlds on their normal path.
        if ((SubLevelContainer.getContainer(world)?.loadedCount ?: 0) != 0) return false
        val box = boundingBox
        if (box.minY < source.y || box.maxY > source.y+2 || box.xsize > 1 || box.zsize > 1 ||
            !world.worldBorder.isWithinBounds(box)) return false
        val water = Blocks.WATER.defaultBlockState()
        val air = Blocks.AIR.defaultBlockState()
        if (world.getBlockState(source) !== water || world.getBlockState(above) !== air) return false
        // At a tile seam also check every neighbouring column touched by the
        // ball. Bubble columns, flowing water and blocks with effects need move().
        if (box.minX < source.x || box.maxX > source.x+1 || box.minZ < source.z || box.maxZ > source.z+1) {
            val pos = BlockPos.MutableBlockPos()
            for (x in floor(box.minX).toInt()..floor(box.maxX).toInt())
                for (z in floor(box.minZ).toInt()..floor(box.maxZ).toInt()) {
                    if (x == source.x && z == source.z) continue
                    pos.set(x,source.y,z)
                    if (!world.isLoaded(pos) || world.getBlockState(pos) !== water ||
                        world.getBlockState(pos.move(Direction.UP)) !== air) return false
                }
        }
        // baseTick cleared fire and fall distance. Keep the bookkeeping
        // Entity.move would have applied even without translating the box.
        wasOnFire = false
        remainingFireTicks = -fireImmuneTicks
        if (bob < .0) fallDistance -= bob.toFloat()
        flyDist = (flyDist+abs(bob)*.6).toFloat()
        return true
    }

    override fun tick() {
        super.tick()
        val world = level() as? ServerLevel ?: run {
            roll?.advance(x, y, z, !onGround() && !isInWater)
            return
        }
        if (isRemoved) return
        if (poloShot?.let { world.gameTime >= it.until } == true) poloShot = null
        val pos = BlockPos.containing(x, y + BeachBallMotion.SAMPLE, z)
        val fluid = level().getFluidState(pos)
        var v = if (fluid.`is`(FluidTags.WATER)) {
            val above = pos.above()
            val surface = if (level().getFluidState(above).`is`(FluidTags.WATER)) pos.y + 1.75 else pos.y + fluid.getHeight(level(), pos).toDouble()
            val depth = surface-y
            if (deltaMovement.lengthSqr() == .0 && fluid.isSource && floatAtRest(world,pos,above,depth)) return
            BeachBallMotion.step(deltaMovement,true,depth)
        } else BeachBallMotion.step(deltaMovement,false)
        if (v.lengthSqr() > 2.25) v = v.normalize().scale(1.5)
        val steps = ceil(v.length() / .2).toInt().coerceIn(1, 8)
        var bounced = false
        var scored = false
        // Keep the collision resolution, but reuse each straight flight segment until impact.
        val fraction = 1.0 / steps
        var step = if (steps == 1) v else v.scale(fraction)
        repeat(steps) { index ->
            val before = position()
            val shot = poloShot
            shot?.from = before
            move(MoverType.SELF, step)
            if (shot != null) {
                shot.from = null
                // entityInside sees the resolved movement of this substep.
                // Leave the gate with its water impulse, never the incoming one.
                shot.rebound?.let {
                    poloShot = null
                    deltaMovement = it
                    hasImpulse = true
                    hurtMarked = true
                    return
                }
                if (horizontalCollision) poloShot = null
            }
            val hitX = abs(x - before.x - step.x) >= 1e-6
            val hitY = abs(y - before.y - step.y) >= 1e-6
            val hitZ = abs(z - before.z - step.z) >= 1e-6
            if (!scored && horizontalCollision)
                scored = BeachTargetBlock.bounce(world, boundingBox, v, hitX, hitZ)
            if (!hitX && !hitY && !hitZ) return@repeat
            fun reflect(speed: Double, factor: Double): Double {
                val reflected = -speed * factor
                if (abs(reflected) < .06) return 0.0
                bounced = true
                return reflected
            }
            v = Vec3(
                if (hitX) reflect(v.x, .72) else v.x,
                if (hitY) reflect(v.y, .64) else v.y,
                if (hitZ) reflect(v.z, .72) else v.z,
            )
            if (index + 1 < steps) step = v.scale(fraction)
        }
        deltaMovement = if (onGround() && v.lengthSqr() < .0036) Vec3.ZERO else v
        if (bounced && tickCount - lastBounce >= 6) {
            lastBounce = tickCount
            playSound(SoundEvents.SLIME_BLOCK_FALL, .5f, 1.2f)
        }
    }
}
