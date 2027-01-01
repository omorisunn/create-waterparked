package net.omori_sunny.create_waterparked.content.park

import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.BlockTags
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.projectile.ProjectileUtil
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.block.AbstractCandleBlock
import net.minecraft.world.level.block.CampfireBlock
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.level.BlockEvent
import net.neoforged.neoforge.common.util.FakePlayer
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.game.isRayLoaded

object ParkSplash {
    var microWaterOfferHook: ((ServerLevel, BlockHitResult, Int) -> Int)? = null

    fun canEdit(level: ServerLevel, pos: BlockPos, player: Player): Boolean =
        player.mayBuild() && !player.isSpectator && level.isLoaded(pos) && level.worldBorder.isWithinBounds(pos) &&
            level.mayInteract(player, pos) && !NeoForge.EVENT_BUS.post(BlockEvent.BreakEvent(level, pos, level.getBlockState(pos), player)).isCanceled

    private fun offerWater(serverLevel: ServerLevel, blockHit: BlockHitResult, amount: Int, player: Player?): Int {
        val pos = blockHit.blockPos
        if (amount <= 0 || player == null || player.isSpectator || !serverLevel.isLoaded(pos) ||
            !serverLevel.worldBorder.isWithinBounds(pos) || !serverLevel.mayInteract(player, pos)) return 0
        val struck = serverLevel.getBlockState(pos)
        // Visitors may play in adventure mode. Editing the world still requires build permission.
        val impact = struck.block as? WaterImpact
        if (impact != null && blockHit.type == HitResult.Type.BLOCK && !blockHit.isInside &&
            player !is FakePlayer && player.isAlive && player.level() === serverLevel)
            impact.splash(serverLevel, struck, blockHit, player)
        if (!player.mayBuild()) return 0
        val accepted = if (struck.hasBlockEntity() && canEdit(serverLevel, pos, player)) {
            (microWaterOfferHook?.invoke(serverLevel, blockHit, amount) ?: 0).coerceIn(0, amount)
        } else 0
        if (accepted > 0) return accepted
        for (target in listOf(pos.relative(blockHit.direction), pos)) {
            if (!serverLevel.isLoaded(target)) continue
            val state = serverLevel.getBlockState(target)
            if (!state.`is`(BlockTags.FIRE) && !CampfireBlock.isLitCampfire(state) && !AbstractCandleBlock.isLit(state)) continue
            if (!canEdit(serverLevel, target, player)) continue
            when {
                state.`is`(BlockTags.FIRE) -> serverLevel.removeBlock(target, false)
                CampfireBlock.isLitCampfire(state) -> {
                    CampfireBlock.dowse(player, serverLevel, target, state)
                    serverLevel.setBlockAndUpdate(target, state.setValue(CampfireBlock.LIT, false))
                }
                else -> AbstractCandleBlock.extinguish(player, state, serverLevel, target)
            }
            break
        }
        return 0
    }

    fun push(player: Player, target: Entity, direction: Vec3, force: Double, lift: Double): Boolean {
        if (!target.isAlive || player.isSpectator || target.isSpectator || target.isPassenger || target.isVehicle ||
            target is InflatableBoat1x2Entity || player === target || player.isPassenger || player.isVehicle) return false
        if (target is Player && (target.isCreative || player.server?.isPvpAllowed != true || !player.canHarmPlayer(target))) return false
        if (target !is LivingEntity && target !is BeachBallEntity) return false
        if (target is BeachBallEntity && !target.allowHit(player)) return false
        val velocity = direction.multiply(1.0, 0.0, 1.0).normalize().scale(force)
        target.push(velocity.x, lift, velocity.z)
        target.hurtMarked = true
        return true
    }

    fun shoot(level: ServerLevel, player: Player, power: Double, amount: Int) {
        val start = player.eyePosition
        val direction = player.lookAngle
        val end = start.add(direction.scale(4.0 + 6.0 * power))
        if (!level.isRayLoaded(start, end)) return
        val wall = level.clip(ClipContext(start, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player))
        val hit = ProjectileUtil.getEntityHitResult(level, player, start, wall.location, AABB(start, wall.location).inflate(1.0),
            { !it.isSpectator && it.isPickable && !it.isPassengerOfSameVehicle(player) }, .05f)
        val struck = hit?.takeIf { start.distanceToSqr(it.location) < start.distanceToSqr(wall.location) }
        val point = if (struck != null) {
            struck.entity.clearFire()
            push(player, struck.entity, direction, .12 + .30 * power, .08)
            struck.location
        } else {
            if (wall.type == HitResult.Type.BLOCK) offerWater(level, wall, amount, player)
            wall.location
        }
        BlasterJet.send(level, player, start, direction, point, struck != null || wall.type == HitResult.Type.BLOCK)
        level.playSound(null, player.blockPosition(), SoundEvents.FISHING_BOBBER_SPLASH, SoundSource.PLAYERS, .65f, 1.3f)
    }

    fun burst(level: ServerLevel, player: Player?, point: Vec3, hit: BlockHitResult?) {
        if (hit != null) offerWater(level, hit, 125, player)
        val origin = if (hit == null) point else point.add(Vec3.atLowerCornerOf(hit.direction.normal).scale(.01))
        for (target in level.getEntities(null, AABB.ofSize(origin, 3.5, 3.5, 3.5)) { !it.isSpectator && (it is LivingEntity || it is BeachBallEntity) }) {
            val to = target.boundingBox.center
            if (origin.distanceToSqr(to) > 1.75 * 1.75 || !level.isRayLoaded(origin, to) ||
                level.clip(ClipContext(origin, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, target)).type != HitResult.Type.MISS) continue
            target.clearFire()
            if (player != null) push(player, target, to.subtract(point), .18, .08)
        }
        level.sendParticles(ParticleTypes.SPLASH, point.x, point.y, point.z, 54, .55, .35, .55, .16)
        level.playSound(null, BlockPos.containing(point), SoundEvents.GENERIC_SPLASH, SoundSource.PLAYERS, .85f, 1.2f)
    }
}
