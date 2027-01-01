package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.DyedItemColor
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.registry.ModItems
import java.util.function.Consumer

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object ParkThrowGameTests {
    private class Launch(val test: GameTestHelper, val item: Item, val type: EntityType<*>, val place: Boolean = false) {
        val guest = player(5)
        val other = player(12)
        val joins = mutableListOf<Entity>()

        private fun player(x: Int) = test.makeMockPlayer(GameType.SURVIVAL).apply {
            val pos = test.absolutePos(BlockPos(x, 1, 8))
            setPos(Vec3.atBottomCenterOf(pos.above()))
            yRot = 0f
            isShiftKeyDown = place
            if (place) test.level.setBlockAndUpdate(pos.south(2), Blocks.STONE.defaultBlockState())
            for (hand in InteractionHand.values()) {
                val stack = ItemStack(item)
                stack.set(DataComponents.CUSTOM_NAME, Component.literal("Pool ${hand.name}"))
                if (item == ModItems.BEACH_BALL) stack.set(DataComponents.DYED_COLOR, DyedItemColor(0x236fa0, false))
                setItemInHand(hand, stack)
            }
        }

        fun fire(player: Player = guest, hand: InteractionHand = InteractionHand.OFF_HAND): InteractionResult {
            if (!place) return item.use(test.level, player, hand).result
            val tile = player.blockPosition().below().south(2)
            val hit = BlockHitResult(Vec3.atBottomCenterOf(tile.above()), Direction.UP, tile, false)
            return item.useOn(UseOnContext(player, hand, hit))
        }

        fun duringFirstJoin(action: (EntityJoinLevelEvent) -> Unit): InteractionResult {
            joins.clear()
            val listener = Consumer<EntityJoinLevelEvent> { event ->
                if (event.level !== test.level || event.entity.type !== type) return@Consumer
                joins.add(event.entity)
                if (joins.size == 1) action(event)
            }
            NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent::class.java, listener)
            return try {
                fire()
            } finally {
                NeoForge.EVENT_BUS.unregister(listener)
            }
        }
    }

    private fun launches(test: GameTestHelper) = listOf(
        Launch(test, ModItems.BEACH_BALL, ModEntityTypes.BEACH_BALL),
        Launch(test, ModItems.WATER_BALLOON, ModEntityTypes.WATER_BALLOON),
        Launch(test, ModItems.RESCUE_RING, ModEntityTypes.RESCUE_RING),
        Launch(test, ModItems.BEACH_BALL, ModEntityTypes.BEACH_BALL, place = true),
    )

    @JvmStatic
    @GameTest(template = "current_basin", batch = "river_rescue")
    fun nestedThrowsCannotSpendOneItemTwice(test: GameTestHelper) {
        for (launch in launches(test)) with(launch) {
            val original = guest.offhandItem.copy()
            var repeated = InteractionResult.PASS
            var alternate = InteractionResult.PASS
            var independent = InteractionResult.PASS
            val result = duringFirstJoin {
                repeated = fire()
                alternate = fire(guest, InteractionHand.MAIN_HAND)
                independent = fire(other)
            }
            check(result.consumesAction() && independent.consumesAction()) { "Lost throw for $item" }
            check(repeated == InteractionResult.FAIL && alternate == InteractionResult.FAIL && joins.size == 2)
            check(guest.mainHandItem.count == 1 && guest.offhandItem.isEmpty == (item !== ModItems.RESCUE_RING))
            check(guest.cooldowns.isOnCooldown(item) == (item !== ModItems.BEACH_BALL))
            val ball = joins.first() as? BeachBallEntity
            if (ball != null) {
                check(ball.roll == null && ItemStack.isSameItemSameComponents(original, ball.ballStack))
                check((ball.deltaMovement == Vec3.ZERO) == place)
            }
            joins.forEach { it.discard() }
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "river_rescue")
    fun canceledOrSwappedThrowsLeaveNoBallAndCanRetry(test: GameTestHelper) {
        for (launch in launches(test)) with(launch) {
            val first = guest.offhandItem
            val replacement = first.copy()
            check(duringFirstJoin { it.isCanceled = true } == InteractionResult.FAIL)
            check(joins.size == 1 && guest.offhandItem === first && first.count == 1 && !guest.cooldowns.isOnCooldown(item))
            check(duringFirstJoin { guest.setItemInHand(InteractionHand.OFF_HAND, replacement) } == InteractionResult.FAIL)
            check(joins.single().isRemoved && guest.offhandItem === replacement && replacement.count == 1)
            check(first.count == 1 && !guest.cooldowns.isOnCooldown(item))
            check(duringFirstJoin {}.consumesAction() && joins.size == 1)
            joins.single().discard()
        }
        test.succeed()
    }
}
