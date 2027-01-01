package net.omori_sunny.create_waterparked.gametest

import com.mojang.authlib.GameProfile
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.InteractionHand.OFF_HAND
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.DyedItemColor
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LiquidBlock
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.common.util.FakePlayer
import net.neoforged.neoforge.common.util.TriState
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.micro.MicroFace
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.gametest.BallSpoutGameTests.Lane
import java.util.UUID
import java.util.function.Consumer

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object BallFeederGameTests {
    private class Feed(test: GameTestHelper, span: Int = 1) {
        val lane = Lane(test,span,BlockPos(6,3,3+span*4))
        val level = lane.world
        val guest = lane.guest
        val source = lane.source
        val reserve get() = level.getEntitiesOfClass(BeachBallEntity::class.java,AABB(source).inflate(.6))
        val other = test.makeMockPlayer(GameType.ADVENTURE).apply {
            abilities.mayBuild = false
            setPos(guest.position())
        }
        val catcher = test.makeMockPlayer(GameType.ADVENTURE).apply {
            abilities.mayBuild = false
            setPos(Vec3.atBottomCenterOf(source.south().above()))
            setItemInHand(MAIN_HAND,ItemStack(ModItems.BEACH_PADDLE))
        }
        val hit: BlockHitResult
        init {
            lane.fill()
            water()
            for (player in listOf(guest,other)) for (hand in InteractionHand.entries) {
                val stack = ItemStack(ModItems.BEACH_BALL,2)
                stack.set(DataComponents.CUSTOM_NAME,Component.literal("Lagoon ${hand.name}"))
                stack.set(DataComponents.DYED_COLOR,DyedItemColor(0x09526d+span,true))
                player.setItemInHand(hand,stack)
            }
            hit = level.clip(ClipContext(guest.eyePosition,lane.valve(true).relative(lane.face,.15),
                ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,guest))
            check(hit.type == HitResult.Type.BLOCK)
        }
        fun water() { level.setBlockAndUpdate(source,Blocks.WATER.defaultBlockState()) }
        fun drain() {
            // removeBlock restores the existing fluid, even on a plain source.
            check(level.setBlockAndUpdate(source,Blocks.AIR.defaultBlockState()) && level.isEmptyBlock(source))
        }
        fun load(hand: InteractionHand = MAIN_HAND, player: Player = guest, actual: BlockHitResult = hit) {
            val block = level.getBlockState(actual.blockPos)
            check(block.useItemOn(player.getItemInHand(hand),level,player,hand,actual).consumesAction())
            check(lane.water == lane.capacity && !lane.spraying)
        }
        fun unchanged() {
            check(reserve.isEmpty()) { "Rejected feed left a ball at $source" }
            for (player in listOf(guest,other)) for (hand in InteractionHand.entries)
                check(player.getItemInHand(hand).count == 2) { "Rejected feed spent an item at $source" }
        }
        fun onJoin(event: (BeachBallEntity,EntityJoinLevelEvent) -> Unit) {
            var calls = 0
            val listener = Consumer<EntityJoinLevelEvent> {
                val ball = it.entity as? BeachBallEntity ?: return@Consumer
                if (it.level === level && ball.blockPosition() == source) {
                    check(++calls == 1)
                    event(ball,it)
                }
            }
            NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent::class.java,listener)
            try { load() } finally { NeoForge.EVENT_BUS.unregister(listener) }
            check(calls == 1) { "Expected one hook at $source but got $calls" }
        }
        fun onCheck(event: (RightClickBlock) -> Unit) {
            var calls = 0
            val listener = Consumer<RightClickBlock> {
                if (it.level === level && it.entity === guest && it.pos == source) {
                    check(++calls == 1 && it.hand == MAIN_HAND)
                    event(it)
                }
            }
            NeoForge.EVENT_BUS.addListener(RightClickBlock::class.java,listener)
            try { load() } finally { NeoForge.EVENT_BUS.unregister(listener) }
            check(calls == 1) { "Expected one hook at $source but got $calls" }
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "ball_loading")
    fun adventureGuestsUseEitherHandAndKeepTheirBall(test: GameTestHelper) {
        for (span in 0..3) with(Feed(test,span)) {
            for (hand in InteractionHand.entries) {
                val stack = guest.getItemInHand(hand)
                val one = stack.copyWithCount(1)
                load(hand)
                val ball = checkNotNull(reserve.singleOrNull()) { "Missing ball for size $span, hand $hand, $hit" }
                check(ball.deltaMovement == Vec3.ZERO && ball.position().distanceToSqr(lane.mark.add(.0,-.375,.0)) < 1e-10)
                check(ItemStack.matches(one,stack) && ItemStack.matches(one,ball.ballStack))
                val saved = ball.saveWithoutId(CompoundTag())
                val copy = BeachBallEntity(ModEntityTypes.BEACH_BALL,level)
                copy.load(saved)
                check(ItemStack.matches(one,copy.ballStack))
                load(hand)
                load(hand,other)
                check(reserve.single() === ball && stack.count == 1 && other.getItemInHand(hand).count == 2)
                check(ball.interact(catcher,MAIN_HAND).consumesAction() && ball.isRemoved)
                check(!ball.interact(catcher,MAIN_HAND).consumesAction() && reserve.isEmpty())
                check(catcher.inventory.items.count { ItemStack.matches(one,it) } == 1)
            }
            check(catcher.inventory.countItem(ModItems.BEACH_BALL) == 2)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "ball_loading")
    fun surfaceVetoAndStaleClicksKeepTheBall(test: GameTestHelper) {
        for (span in 0..1) with(Feed(test,span)) {
            val fake = FakePlayer(level,GameProfile(UUID.randomUUID(),"SpoutTest"))
            fake.setPos(guest.position())
            fake.setItemInHand(MAIN_HAND,guest.mainHandItem.copy())
            load(MAIN_HAND,fake)
            check(ItemStack.matches(fake.mainHandItem,guest.mainHandItem))
            unchanged()
            onCheck { it.isCanceled = true }
            unchanged()
            onCheck { it.useItem = TriState.FALSE }
            unchanged()
            onCheck { it.useBlock = TriState.FALSE }
            unchanged()
            onCheck { drain() }
            unchanged()
            water()
            lane.host?.let { host ->
                onCheck {
                    check(host.grid.put(14,MicroPartDef.COPPER_PIPE.word(MicroFace.E)))
                    host.structureChanged()
                }
                unchanged()
                host.grid.remove(14)
                host.structureChanged()
            }
            val wall = lane.root.west(2)
            level.setBlockAndUpdate(wall,Blocks.STONE.defaultBlockState())
            level.setBlockAndUpdate(wall.above(),Blocks.STONE.defaultBlockState())
            load()
            unchanged()
            level.removeBlock(wall,false)
            level.removeBlock(wall.above(),false)
            val initial = guest.position()
            guest.setPos(initial.add(-6.0,.0,.0))
            load()
            unchanged()
            guest.setPos(initial)
            load(actual = BlockHitResult(hit.location,hit.direction,hit.blockPos,true))
            unchanged()
            onCheck { load(OFF_HAND); load(MAIN_HAND,other) }
            check(reserve.size == 1 && guest.mainHandItem.count == 1 && guest.offhandItem.count == 2 && other.mainHandItem.count == 2)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "ball_loading")
    fun blockedOrOccupiedMarksStayEmpty(test: GameTestHelper) {
        with(Feed(test)) {
            for (surface in listOf(Blocks.AIR.defaultBlockState(),Blocks.STONE.defaultBlockState(),
                Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL,1))) {
                level.setBlockAndUpdate(source,surface)
                load()
                unchanged()
            }
            water()
            level.setBlockAndUpdate(source.above(),Blocks.GLASS.defaultBlockState())
            load()
            unchanged()
            level.removeBlock(source.above(),false)
            val stand = ArmorStand(EntityType.ARMOR_STAND,level)
            stand.setPos(lane.mark)
            check(level.addFreshEntity(stand))
            load()
            unchanged()
            stand.discard()
            load()
            check(reserve.size == 1 && guest.mainHandItem.count == 1)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "ball_loading")
    fun rejectedAndNestedJoinsCannotDuplicate(test: GameTestHelper) {
        with(Feed(test)) {
            onJoin { ball,event ->
                check(ball.interact(catcher,MAIN_HAND) == InteractionResult.FAIL)
                event.isCanceled = true
            }
            unchanged()
            check(catcher.inventory.countItem(ModItems.BEACH_BALL) == 0)
            val original = guest.mainHandItem
            val pending = BeachBallEntity(ModEntityTypes.BEACH_BALL,level)
            pending.setPos(lane.mark.add(.0,-.375,.0))
            check(!pending.spawnFrom(guest,MAIN_HAND,original) {
                check(pending.isAddedToLevel && level.getEntity(pending.uuid) === pending)
                check(pending.interact(catcher,MAIN_HAND) == InteractionResult.FAIL)
                false
            })
            check(pending.isRemoved && catcher.inventory.countItem(ModItems.BEACH_BALL) == 0)
            unchanged()
            onJoin { _,_ -> guest.setItemInHand(MAIN_HAND,original.copy()) }
            unchanged()
            check(original.count == 2)
            onJoin { _,_ -> drain() }
            unchanged()
            water()
            onJoin { ball,_ -> ball.ballStack = ItemStack(ModItems.BEACH_BALL) }
            unchanged()
            onJoin { ball,_ -> ball.setPos(lane.mark.add(.1,.0,.0)) }
            unchanged()
            onJoin { _,_ -> load(); load(OFF_HAND); load(MAIN_HAND,other) }
            check(reserve.size == 1 && guest.mainHandItem.count == 1 && guest.offhandItem.count == 2 && other.mainHandItem.count == 2)
        }
        test.succeed()
    }
}
