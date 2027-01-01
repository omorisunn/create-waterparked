package net.omori_sunny.create_waterparked.content.dock

import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.FluidTags
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.projectile.ProjectileUtil
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.neoforged.neoforge.common.util.FakePlayer
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.feedback.ParkFeedback
import net.omori_sunny.create_waterparked.game.isRayLoaded

/** Recover an empty floating inflatable from the deck. Ordinary clicks on a nearby hull take
 * the entity interaction path. Distant clicks use the item, with the same sight line and rules. */
internal class BoatHookItem(properties: Properties) : Item(properties) {
    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
        val stack = player.getItemInHand(hand)
        return InteractionResultHolder(retrieve(player), stack)
    }

    fun retrieve(player: Player, clicked: InflatableBoat1x2Entity? = null): InteractionResult {
        val level = player.level()
        if (!player.isAlive || player.isSpectator || player is FakePlayer || player.isPassenger ||
            !player.mayBuild() || player.cooldowns.isOnCooldown(this)) return InteractionResult.FAIL
        if (level !is ServerLevel) return InteractionResult.SUCCESS

        val start = player.eyePosition
        val end = start.add(player.lookAngle.scale(REACH))
        if (!level.isRayLoaded(start, end)) return InteractionResult.FAIL
        val wall = level.clip(ClipContext(start, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player))
        val hit = ProjectileUtil.getEntityHitResult(level, player, start, wall.location,
            AABB(start, wall.location).inflate(1.0), { it.isAlive && !it.isSpectator && it.isPickable }, .08f)
        val hull = hit?.entity as? InflatableBoat1x2Entity ?: return InteractionResult.PASS
        if (clicked != null && hull !== clicked) return InteractionResult.FAIL
        if (wall.type == HitResult.Type.BLOCK && start.distanceToSqr(hit.location) >= start.distanceToSqr(wall.location))
            return InteractionResult.FAIL
        val pos = hull.blockPosition()
        if (!level.isLoaded(pos) || !level.worldBorder.isWithinBounds(pos) || !level.mayInteract(player, pos))
            return InteractionResult.FAIL
        if (!hull.canPack()) return InteractionResult.FAIL
        if (hull.noPhysics || hull.isNoGravity || !level.getFluidState(pos).`is`(FluidTags.WATER)) {
            ParkFeedback.error(player)
            return InteractionResult.FAIL
        }
        val stack = hull.createItemStack()
        // Do not discard a creative player's named raft if their inventory has no room.
        if (player.inventory.freeSlot < 0 && player.inventory.getSlotWithRemainingSpace(stack) < 0 ||
            !player.inventory.add(stack)) {
            ParkFeedback.error(player)
            return InteractionResult.FAIL
        }
        hull.discard()
        player.cooldowns.addCooldown(this, 10)
        level.playSound(null, player.blockPosition(), SoundEvents.FISHING_BOBBER_RETRIEVE, SoundSource.PLAYERS, .7f, 1.2f)
        return InteractionResult.CONSUME
    }

    companion object {
        const val REACH = 9.0
    }
}
