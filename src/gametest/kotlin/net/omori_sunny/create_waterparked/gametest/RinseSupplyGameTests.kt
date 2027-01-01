package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.InteractionHand.OFF_HAND
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.SIMULATE
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.park.WaterBlasterItem
import net.omori_sunny.create_waterparked.content.pool.BrassRinseShowerBlock.Companion.RINSES
import net.omori_sunny.create_waterparked.content.pool.BrassRinseShowerBlock.Companion.SPRAYING
import net.omori_sunny.create_waterparked.content.pool.BrassRinseShowerBlockEntity
import net.omori_sunny.create_waterparked.content.pool.RinseMeter
import net.omori_sunny.create_waterparked.content.pool.RinseSpray
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.registry.ModItems

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RinseSupplyGameTests {
    private val head = BlockPos(2, 3, 2)
    private val blaster get() = ModItems.BRASS_WATER_BLASTER

    private fun install(test: GameTestHelper): BrassRinseShowerBlockEntity {
        test.setBlock(head.below(3), Blocks.STONE)
        test.setBlock(head.south(), Blocks.STONE)
        test.setBlock(head, ModBlocks.BRASS_RINSE_SHOWER.get().defaultBlockState())
        return test.getBlockEntity(head)
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rinseExtinguishesButNeverRefundsABlockedCycle(test: GameTestHelper) {
        val level = test.level
        val shower = install(test)
        val pos = test.absolutePos(head)
        check(shower.start(level) == "dry")
        check(level.getCapability(Capabilities.FluidHandler.BLOCK, pos, Direction.SOUTH) == null)
        val pipe = checkNotNull(level.getCapability(Capabilities.FluidHandler.BLOCK, pos, Direction.UP))
        check(pipe.fill(FluidStack(Fluids.WATER, 1_000), EXECUTE) == 1_000)
        val pig = test.spawn(EntityType.PIG, head.below(2))
        pig.igniteForSeconds(10f)
        check(pig.isOnFire && shower.start(level) == null && !pig.isOnFire)
        check(shower.blockState.getValue(SPRAYING) && shower.blockState.getValue(RINSES) == 3)
        check(shower.start(level) == null && pipe.getFluidInTank(0).amount == 750)
        test.setBlock(head.below(), Blocks.STONE)
        test.runAfterDelay(6) {
            check(!shower.blockState.getValue(SPRAYING) && shower.start(level) == "blocked")
            check(pipe.getFluidInTank(0).amount == 750)
            test.setBlock(head, Blocks.AIR)
            check(pipe.drain(100, EXECUTE).isEmpty && shower.start(level) == "blocked")
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun unknownPowerNeverSpendsADose(test: GameTestHelper) {
        val level = test.level
        val shower = install(test)
        val pos = test.absolutePos(head)
        val pipe = checkNotNull(level.getCapability(Capabilities.FluidHandler.BLOCK, pos, Direction.UP))
        check(pipe.fill(FluidStack(Fluids.WATER, 500), EXECUTE) == 500)
        // A missing neighbouring chunk has no signal reading. The restored level is not an edge.
        shower.samplePower(level, null)
        test.setBlock(head.east(), Blocks.REDSTONE_BLOCK)
        check(shower.blockState.getValue(POWERED) && !shower.blockState.getValue(SPRAYING))
        check(pipe.getFluidInTank(0).amount == 500)
        test.setBlock(head.east(), Blocks.AIR)
        test.setBlock(head.east(), Blocks.REDSTONE_BLOCK)
        check(shower.blockState.getValue(SPRAYING) && pipe.getFluidInTank(0).amount == 250)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun cachedPipeCannotMoveWaterBetweenSaveAndReattachment(test: GameTestHelper) {
        val world = test.level
        val shower = install(test)
        val pos = test.absolutePos(head)
        val pipe = checkNotNull(world.getCapability(Capabilities.FluidHandler.BLOCK, pos, Direction.UP))
        val water = FluidStack(Fluids.WATER, 500)
        check(pipe.fill(water, EXECUTE) == 500)
        test.runAfterDelay(6) {
            val before = shower.saveCustomOnly(world.registryAccess())
            shower.onChunkUnloaded()
            check(pipe.getFluidInTank(0).isEmpty)
            for (action in listOf(SIMULATE, EXECUTE)) {
                check(pipe.fill(water, action) == 0)
                check(pipe.drain(water, action).isEmpty && pipe.drain(500, action).isEmpty)
            }
            check(shower.start(world) == "blocked")
            check(shower.saveCustomOnly(world.registryAccess()) == before)
            shower.onLoad()
            test.setBlock(head.east(), Blocks.REDSTONE_BLOCK)
            check(pipe.getFluidInTank(0).amount == 500 && !shower.blockState.getValue(SPRAYING))
            test.setBlock(head.east(), Blocks.AIR)
            test.setBlock(head.east(), Blocks.REDSTONE_BLOCK)
            check(shower.blockState.getValue(SPRAYING) && pipe.getFluidInTank(0).amount == 250)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test", batch = "rinse_guest")
    fun adventureGuestCatchesOnlyAStoredDose(test: GameTestHelper) {
        val level = test.level
        val shower = install(test)
        val pos = test.absolutePos(head)
        val access = level.registryAccess()
        val pipe = checkNotNull(level.getCapability(Capabilities.FluidHandler.BLOCK, pos, Direction.UP))
        check(pipe.fill(FluidStack(Fluids.WATER, 1_250), EXECUTE) == 1_250)
        val guest = test.makeMockPlayer(GameType.ADVENTURE).apply {
            abilities.mayBuild = false
            setPos(Vec3.atBottomCenterOf(pos.below(2)))
            isShiftKeyDown = true
            setItemInHand(OFF_HAND, ItemStack(blaster))
        }
        check(level.addFreshEntity(guest))
        try {
            val bucket = ItemStack(Items.BUCKET)
            guest.setItemInHand(MAIN_HAND, bucket)
            val hit = BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false)
            check(!shower.blockState.useItemOn(bucket, level, guest, MAIN_HAND, hit).consumesAction())
            check(pipe.getFluidInTank(0).amount == 1_250 && guest.mainHandItem === bucket)
            guest.setItemInHand(MAIN_HAND, ItemStack.EMPTY)
            test.setBlock(head.east(), Blocks.REDSTONE_BLOCK)
            check(shower.blockState.getValue(SPRAYING) && pipe.getFluidInTank(0).amount == 1_000)
            check(WaterBlasterItem.water(guest.offhandItem) == 25)
            val saved = shower.saveWithFullMetadata(access)
            check(saved.getInt("CaughtSpray") == 1)
            shower.loadWithComponents(saved.copy(), access)
            shower.tick(level)
            check(WaterBlasterItem.water(guest.offhandItem) == 25)
            val safe = saved.copy()
            shower.writeSafe(safe, access)
            check(listOf("WaterMb", "RinseUntil", "CaughtSpray").none(safe::contains))
            check(!shower.getUpdateTag(access).contains("CaughtSpray"))
            val picked = ItemStack(shower.blockState.block)
            shower.saveToItem(picked, access)
            check(!picked.has(DataComponents.BLOCK_ENTITY_DATA))
        } finally {
            guest.discard()
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun oneShotAcrossBothHandsAndAllGuests(test: GameTestHelper) {
        val level = test.level
        val pos = test.absolutePos(head)
        val below = Vec3.atBottomCenterOf(pos.below(2))
        val shower = install(test)
        fun visitor(mode: GameType = GameType.ADVENTURE): Player = test.makeMockPlayer(mode).apply {
            abilities.mayBuild = false
            setPos(below)
            isShiftKeyDown = true
            setItemInHand(MAIN_HAND, ItemStack(blaster))
            setItemInHand(OFF_HAND, ItemStack(blaster))
        }
        val first = visitor()
        val second = visitor(GameType.SURVIVAL)
        val meter = RinseMeter()
        fun prepaid() {
            meter.stop()
            check(meter.fill(250, true) == 250 && meter.start(level.gameTime) && meter.water == 0)
        }
        fun spray(vararg visitors: Player) = RinseSpray.distribute(level, pos, meter, visitors.asList())
        fun Player.main() = WaterBlasterItem.water(mainHandItem)
        fun Player.off() = WaterBlasterItem.water(offhandItem)

        spray(first)
        check(first.main() == 0)
        prepaid()
        spray(first)
        check(first.main() == 25 && first.off() == 0 && !first.mayBuild())
        repeat(3) { spray(first, second) }
        check(first.main() == 25 && second.main() == 0 && second.off() == 0)
        prepaid()
        spray(first, second)
        check(first.main() + second.main() == 50 && first.off() + second.off() == 0)
        first.mainHandItem.set(ModDataComponents.BLASTER_WATER, 998)
        prepaid()
        spray(first)
        check(first.main() == 1000 && first.off() == 0)
        prepaid()
        spray(first)
        check(first.off() == 25)

        prepaid()
        val creative = visitor(GameType.CREATIVE)
        val spectator = visitor(GameType.SPECTATOR)
        val distracted = visitor().apply { isShiftKeyDown = false }
        val outside = visitor().apply { setPos(below.add(.45, .0, .0)) }
        val flying = visitor().apply { abilities.flying = true }
        val cooldown = visitor().apply { cooldowns.addCooldown(blaster, 15) }
        val stacked = visitor().apply { mainHandItem.count = 2; offhandItem.count = 2 }
        spray(creative, spectator, distracted, outside, flying, cooldown, stacked)
        check(meter.caughtThrough == 0)
        spray(first)
        check(first.off() == 50 && shower.dry)
        test.succeed()
    }
}
