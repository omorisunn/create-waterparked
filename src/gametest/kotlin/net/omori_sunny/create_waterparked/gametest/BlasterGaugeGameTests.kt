package net.omori_sunny.create_waterparked.gametest

import io.netty.buffer.Unpooled
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.UseAnim
import net.minecraft.world.level.GameType
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.neoforged.neoforge.network.connection.ConnectionType
import net.omori_sunny.create_waterparked.content.park.WaterBlasterItem
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents.BLASTER_WATER
import net.omori_sunny.create_waterparked.content.registry.ModItems

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object BlasterGaugeGameTests {
    @JvmStatic
    @GameTest(template = "current_basin", batch = "river_rescue")
    fun theWindowUsesTheHandThatActuallyFired(test: GameTestHelper) {
        val world = test.level
        val gun = ModItems.BRASS_WATER_BLASTER
        val bytes = RegistryFriendlyByteBuf(Unpooled.buffer(), world.registryAccess(), ConnectionType.NEOFORGE)
        fun visible(stack: ItemStack, amount: Int) {
            bytes.clear()
            ItemStack.STREAM_CODEC.encode(bytes, stack)
            val received = ItemStack.STREAM_CODEC.decode(bytes)
            check(!bytes.isReadable && received.`is`(gun))
            check(WaterBlasterItem.fillRatio(received) == amount / WaterBlasterItem.CAPACITY.toFloat())
        }
        try {
            for (hand in InteractionHand.values()) {
                val guest = test.makeMockPlayer(GameType.ADVENTURE)
                guest.setPos(Vec3.atBottomCenterOf(test.absolutePos(BlockPos(9, 2, 3))))
                val active = ItemStack(gun)
                val spare = ItemStack(gun).apply { set(BLASTER_WATER, 501) }
                guest.setItemInHand(hand, active)
                guest.setItemInHand(if (hand == InteractionHand.MAIN_HAND) InteractionHand.OFF_HAND else InteractionHand.MAIN_HAND, spare)
                for (amount in listOf(0, 1, 24, 25, 250, 251, 500, 501, 750, 751, 999, 1000)) {
                    guest.cooldowns.removeCooldown(gun)
                    active.set(BLASTER_WATER, amount)
                    visible(active, amount)
                    val canFire = amount >= WaterBlasterItem.SHOT
                    check(gun.use(world, guest, hand).result.consumesAction() == canFire)
                    check(guest.isUsingItem == canFire)
                    if (canFire) {
                        check(guest.usedItemHand == hand && guest.useItem === active && active.useAnimation == UseAnim.BOW)
                        val remaining = gun.getUseDuration(active, guest) - WaterBlasterItem.FULL_PRESSURE
                        gun.releaseUsing(active, world, guest, remaining)
                        guest.stopUsingItem()
                    }
                    visible(active, if (canFire) amount - WaterBlasterItem.SHOT else amount)
                    visible(spare, 501)
                }
            }
        } finally {
            bytes.release()
        }
        test.succeed()
    }
}
