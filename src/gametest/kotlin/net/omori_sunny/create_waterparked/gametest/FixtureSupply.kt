package net.omori_sunny.create_waterparked.gametest

import com.mojang.authlib.GameProfile
import com.simibubi.create.AllBlocks
import com.simibubi.create.content.schematics.requirement.ItemRequirement
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.GameType
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.common.util.FakePlayerFactory
import net.omori_sunny.create_waterparked.content.micro.*
import java.util.UUID

/** The service opening must work for a Survival player with a water
 * bucket. Filling a tank through a capability bypasses that interaction. */
internal object FixtureSupply {
    fun cost(level: ServerLevel, pos: BlockPos): Int {
        val state = level.getBlockState(pos)
        check(state.canSurvive(level,pos)) { "Unsupported $state at $pos" }
        val be = level.getBlockEntity(pos)
        val cost = ItemRequirement.of(state,be)
        check(!cost.isInvalid && !cost.isEmpty) { "Invalid bill for $state at $pos" }
        if (be is MicroWaterparkBlockEntity) {
            val parts = mutableListOf<MicroPartDef>()
            be.grid.each { _,c ->
                check(c.water == 0 && c.part != MicroPartDef.CREATIVE_PUMP)
                parts.add(c.part)
            }
            val bill = cost.requiredItems.associate { it.stack.item to it.stack.count }
            val expected = parts.groupingBy { MicroRegistry.itemsByPart.getValue(it).get() }.eachCount()
            check(bill == expected) { "Micro bill $bill, expected $expected at $pos" }
            return parts.size
        }
        val supply = cost.requiredItems.single().stack
        check(supply.count == 1 && supply.`is`(state.block.asItem())) { "$state requests $supply at $pos" }
        return 1
    }

    fun stored(level: ServerLevel, pos: BlockPos): Int =
        checkNotNull(level.getCapability(Capabilities.FluidHandler.BLOCK,pos,Direction.DOWN)).getFluidInTank(0).amount

    fun incoming(level: ServerLevel, tank: BlockPos, side: Direction): Int {
        val drain = tank.relative(side)
        fun micro(pos: BlockPos) = (level.getBlockEntity(pos.below()) as MicroWaterparkBlockEntity).grid.water().sum()
        return stored(level,drain) + micro(drain) + micro(tank)
    }

    fun fill(test: GameTestHelper, drain: BlockPos, foot: BlockPos) {
        val level = test.level
        val worker = FakePlayerFactory.get(level,GameProfile(UUID(713,852),"PoolFiller")).apply {
            setGameMode(GameType.SURVIVAL)
            setPos(Vec3.atBottomCenterOf(foot))
            setOnGround(true)
            setItemInHand(MAIN_HAND,ItemStack(Items.WATER_BUCKET))
        }
        val target = Vec3.atCenterOf(drain)
        check(worker.gameMode.gameModeForPlayer == GameType.SURVIVAL && !worker.isCreative && worker.eyePosition.distanceTo(target) < 4.5 &&
            level.noCollision(worker,worker.boundingBox.deflate(1e-6))) { "Blocked service position at $foot" }
        val hit = level.clip(ClipContext(worker.eyePosition,target,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,worker))
        check(hit.type == HitResult.Type.BLOCK && hit.blockPos == drain) { "Hit ${hit.blockPos}, expected $drain" }
        check(level.getBlockState(drain).`is`(AllBlocks.ITEM_DRAIN.get()))
        val before = stored(level,drain)
        val nearby = Direction.entries.map { drain.relative(it) } + drain
        val fluids = nearby.map(level::getFluidState)
        check(worker.gameMode.useItemOn(worker,level,worker.mainHandItem,MAIN_HAND,hit).consumesAction())
        check(nearby.map(level::getFluidState) == fluids) { "Bucket leaked a source beside $drain" }
        check(worker.mainHandItem.`is`(Items.BUCKET) && stored(level,drain) == before+1000) {
            "Could not empty a water bucket into $drain with $before mB"
        }
    }
}
