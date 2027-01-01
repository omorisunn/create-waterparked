package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.neoforged.neoforge.common.util.FakePlayer
import net.omori_sunny.create_waterparked.content.park.WaterBlasterItem
import net.omori_sunny.create_waterparked.content.park.canUseParkItem
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.registry.ModItems
import java.util.function.Predicate
import kotlin.math.abs

/** Server contact and client droplets share the centre of the strainer. */
internal object RinseSpray {
    private val CONTACT = Predicate<LivingEntity> {
        it.isAlive && !it.isSpectator && (it.isOnFire || it is Player && it.isShiftKeyDown)
    }

    fun apply(world: ServerLevel, pos: BlockPos, meter: RinseMeter) {
        val x = pos.x + .5
        val z = pos.z + .5
        val bounds = AABB(x - .25, pos.y - 2.0, z - .25, x + .25, pos.y + .25, z + .25)
        distribute(world, pos, meter, world.getEntitiesOfClass(LivingEntity::class.java, bounds, CONTACT))
    }

    internal fun distribute(world: ServerLevel, pos: BlockPos, meter: RinseMeter, visitors: List<LivingEntity>) {
        var receiver: Player? = null
        var candidates = 0
        for (entity in visitors) {
            if (entity.isOnFire) entity.extinguishFire()
            if (entity !is Player || heldBlaster(world, pos, entity) == null) continue
            // Reservoir sampling gives every visitor a chance, independent of entity order.
            if (++candidates == 1 || world.random.nextInt(candidates) == 0) receiver = entity
        }
        val stack = heldBlaster(world, pos, receiver ?: return) ?: return
        if (!meter.claimSpray(world.gameTime)) return
        val amount = minOf(WaterBlasterItem.CAPACITY, WaterBlasterItem.water(stack) + WaterBlasterItem.SHOT)
        stack.set(ModDataComponents.BLASTER_WATER, amount)
        world.blockEntityChanged(pos)
    }

    /** Catching a prepaid spray grants no access to the pipe, tank or surrounding blocks. */
    private fun heldBlaster(world: ServerLevel, pos: BlockPos, player: Player): ItemStack? {
        if (player is FakePlayer || player.isCreative || player.hasInfiniteMaterials() || player.isPassenger ||
            !player.isShiftKeyDown || player.isUsingItem || player.abilities.flying ||
            abs(player.x - pos.x - .5) > .375 || abs(player.z - pos.z - .5) > .375 ||
            player.y < pos.y - 2.0 || player.eyeY > pos.y + .25 || !world.mayInteract(player, pos)) return null
        val gun = ModItems.BRASS_WATER_BLASTER
        fun eligible(stack: ItemStack) = stack.count == 1 && gun.canUseParkItem(world, player, stack) &&
            WaterBlasterItem.water(stack) < WaterBlasterItem.CAPACITY
        return player.mainHandItem.takeIf(::eligible) ?: player.offhandItem.takeIf(::eligible)
    }

    /** Vanilla particles honour client distance and particle preferences. No server particle packets. */
    fun droplets(level: Level, pos: BlockPos) {
        val x = pos.x + .5
        val z = pos.z + .5
        val y = pos.y + 4.9 / 16
        val gap = 2.5 / 16
        fun drop(dx: Double, dz: Double) =
            level.addParticle(ParticleTypes.FALLING_WATER, x + dx, y, z + dz, .0, .0, .0)
        when ((level.gameTime.toInt() + pos.x + pos.z) and 3) {
            0 -> { drop(-gap, -gap); drop(gap, gap) }
            1 -> drop(.0, .0)
            2 -> { drop(-gap, gap); drop(gap, -gap) }
        }
    }
}
