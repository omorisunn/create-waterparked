package net.omori_sunny.create_waterparked.gametest

import io.netty.buffer.Unpooled
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWER
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.util.FakePlayerFactory
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.neoforged.neoforge.network.connection.ConnectionType
import net.omori_sunny.create_waterparked.content.court.ScoreCabinetBlock.Companion.POINTS
import net.omori_sunny.create_waterparked.content.gallery.BrassSplashTargetBlock.Companion.RING
import net.omori_sunny.create_waterparked.content.park.ParkSplash
import net.omori_sunny.create_waterparked.content.park.WaterBalloonEntity
import net.omori_sunny.create_waterparked.content.park.WaterBlasterItem
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.registry.ModParticles

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object GalleryGameTests {
    private fun state(name: String) = BuiltInRegistries.BLOCK.getOptional(
        ResourceLocation.fromNamespaceAndPath("create_waterparked", name)).orElseThrow().defaultBlockState()

    private fun front(pos: BlockPos, face: Direction, u: Double, v: Double): Vec3 =
        Vec3.atCenterOf(pos).relative(face, .5).relative(face.counterClockWise, u - .5).add(.0, .5 - v, .0)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun jetParticleWireFormat(test: GameTestHelper) {
        for (type in listOf(ModParticles.BLASTER_JET, ModParticles.BLASTER_HIT)) {
            val buf = RegistryFriendlyByteBuf(Unpooled.buffer(), test.level.registryAccess(), ConnectionType.NEOFORGE)
            try {
                val particle = ClientboundLevelParticlesPacket(type, false,
                    -12.55, 76.24, 15.25, -3.4f, -.1f, 8.44f, 1f, 0)
                ClientboundLevelParticlesPacket.STREAM_CODEC.encode(buf, particle)
                val decoded = ClientboundLevelParticlesPacket.STREAM_CODEC.decode(buf)
                check(!buf.isReadable && decoded.particle === type && !decoded.isOverrideLimiter)
                check(decoded.count == 0 && decoded.maxSpeed == 1f)
                check(decoded.x == -12.55 && decoded.y == 76.24 && decoded.z == 15.25)
                check(decoded.getXDist() == -3.4f && decoded.getYDist() == -.1f && decoded.getZDist() == 8.44f)
            } finally {
                buf.release()
            }
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun aimedShotsAndObstructions(test: GameTestHelper) {
        val level = test.level
        val target = BlockPos(9, 2, 9)
        val pos = test.absolutePos(target)
        val player = test.makeMockPlayer(GameType.ADVENTURE)
        val blaster = ModItems.BRASS_WATER_BLASTER
        val stack = ItemStack(blaster).apply { set(ModDataComponents.BLASTER_WATER, 1000) }
        player.setItemInHand(MAIN_HAND, stack)
        var left = 1000
        fun fire(face: Direction, u: Double, power: Int) {
            val eye = front(pos, face, u, .5).relative(face, 6.0)
            player.setPos(eye.add(.0, -player.eyeHeight.toDouble(), .0))
            player.yRot = face.opposite.toYRot()
            player.xRot = .0f
            player.cooldowns.removeCooldown(blaster)
            blaster.use(level, player, MAIN_HAND)
            blaster.releaseUsing(stack, level, player, blaster.getUseDuration(stack, player) - 20)
            player.stopUsingItem()
            left -= 25
            check(WaterBlasterItem.water(stack) == left)
            test.assertBlockProperty(target, RING, power / 5)
            check(level.getBlockState(pos).getSignal(level, pos, face) == power)
        }
        for (side in Direction.Plane.HORIZONTAL) {
            val cabinet = state("brass_splash_target").setValue(FACING, side)
            test.setBlock(target, cabinet)
            fire(side.opposite, .5, 0)
            fire(side, .02, 0)
            test.setBlock(target.relative(side, 2), Blocks.GLASS)
            fire(side, .5, 0)
            test.setBlock(target.relative(side, 2), Blocks.AIR)
            fire(side, .16, 5)
            fire(side, .5, 5)
            test.setBlock(target, cabinet)
            fire(side, .3, 10)
            test.setBlock(target, cabinet)
            fire(side, .5, 15)
        }
        check(left == 300)
        test.runAfterDelay(10) {
            test.assertBlockProperty(target, RING, 0)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun balloonMustHitDirectly(test: GameTestHelper) {
        val level = test.level
        val pos = BlockPos(2, 2, 2)
        val target = test.absolutePos(pos)
        val player = test.makeMockPlayer(GameType.ADVENTURE).apply { abilities.mayBuild = false }
        player.setPos(Vec3.atBottomCenterOf(target.north(2)))
        test.setBlock(pos, state("brass_splash_target"))
        test.setBlock(pos.east(), state("brass_rally_counter"))
        test.setBlock(pos.above(), state("brass_tide_lamp"))
        fun launch(owned: Boolean) {
            val balloon = WaterBalloonEntity(ModEntityTypes.WATER_BALLOON, level)
            if (owned) balloon.owner = player
            balloon.setPos(Vec3.atCenterOf(target).relative(Direction.NORTH, 1.25))
            balloon.deltaMovement = Vec3(.0, .0, 1.0)
            check(level.addFreshEntity(balloon))
            balloon.tick()
            check(balloon.isRemoved)
        }
        val centre = front(target, Direction.NORTH, .5, .5)
        val direct = BlockHitResult(centre, Direction.NORTH, target, false)
        ParkSplash.burst(level, player, centre, null)
        ParkSplash.burst(level, player, centre, BlockHitResult.miss(centre, Direction.NORTH, target))
        ParkSplash.burst(level, player, centre, BlockHitResult(centre, Direction.NORTH, target, true))
        ParkSplash.burst(level, FakePlayerFactory.getMinecraft(level), centre, direct)
        launch(false)
        test.assertBlockProperty(pos, RING, 0)
        launch(true)
        test.assertBlockProperty(pos, RING, 3)
        test.assertBlockProperty(pos.east(), POINTS, 1)
        test.assertBlockProperty(pos.above(), POWER, 15)
        test.runAfterDelay(10) {
            test.assertBlockProperty(pos.above(), POWER, 0)
            launch(true)
            test.assertBlockProperty(pos.east(), POINTS, 2)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun movingDuckFollowsAllFourFaces(test: GameTestHelper) {
        val level = test.level
        val pos = BlockPos(2, 2, 2)
        val target = test.absolutePos(pos)
        val player = test.makeMockPlayer(GameType.SURVIVAL)
        player.setPos(Vec3.atBottomCenterOf(target.north(2)))
        val lamp = pos.below()
        test.setBlock(lamp, Blocks.REDSTONE_LAMP)
        for (side in Direction.Plane.HORIZONTAL) {
            test.setBlock(pos, state("brass_duck_race").setValue(FACING, side))
            fun shoot(x: Int, y: Int, expected: Int, inside: Boolean = false) {
                val at = front(target, side, (x + .5) / 16, (y + .5) / 16)
                ParkSplash.burst(level, player, at, BlockHitResult(at, side, target, inside))
                test.assertBlockProperty(pos, POINTS, expected)
                val current = level.getBlockState(target)
                check(current.getAnalogOutputSignal(level, target) == expected)
                check(current.getSignal(level, target, Direction.UP) == if (expected == 15) 15 else 0)
            }
            shoot(4, 12, 0, inside = true)
            shoot(10, 12, 0)
            shoot(4, 12, 3)
            shoot(4, 12, 3)
            shoot(7, 11, 6)
            shoot(6, 9, 9)
            shoot(5, 8, 12)
            shoot(8, 6, 15)
            test.assertBlockProperty(lamp, LIT, true)
            val at = front(target, side, .5, .5)
            val hit = BlockHitResult(at, side, target, false)
            player.isShiftKeyDown = true
            player.abilities.mayBuild = false
            check(test.getBlockState(pos).useWithoutItem(level, player, hit).consumesAction())
            test.assertBlockProperty(pos, POINTS, 0)
            shoot(7, 9, 1)
            test.getBlockState(pos).useWithoutItem(level, player, hit)
            test.assertBlockProperty(pos, POINTS, 1)
            player.abilities.mayBuild = true
            test.getBlockState(pos).useWithoutItem(level, player, hit)
            test.assertBlockProperty(pos, POINTS, 0)
        }
        test.runAfterDelay(7) {
            test.assertBlockProperty(lamp, LIT, false)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun lampColumnRebuildsAndClears(test: GameTestHelper) {
        val base = BlockPos(7, 1, 7)
        val lamp = state("brass_tide_lamp")
        for (i in 5 downTo 1) test.setBlock(base.above(i), lamp.setValue(POWER, 15))
        fun checkLevel(value: Int) {
            for (i in 1..5) {
                val pos = base.above(i)
                val power = (value - 3 * (i - 1)).coerceAtLeast(0)
                test.assertBlockProperty(pos, POWER, power)
                check(test.getBlockState(pos).getLightEmission(test.level, test.absolutePos(pos)) == minOf(3, power) * 5)
            }
        }
        checkLevel(0)
        for (points in 0..15) {
            test.setBlock(base, state("brass_duck_race").setValue(POINTS, points))
            checkLevel(points)
        }
        test.setBlock(base.above(2), Blocks.WATER)
        test.assertBlockProperty(base.above(3), POWER, 0)
        test.setBlock(base.above(2), lamp)
        test.assertBlockProperty(base.above(2), WATERLOGGED, true)
        checkLevel(15)
        test.setBlock(base, state("brass_rally_counter").setValue(POINTS, 7))
        checkLevel(7)
        test.setBlock(base, Blocks.AIR)
        checkLevel(0)
        test.setBlock(base, Blocks.REDSTONE_BLOCK)
        checkLevel(15)
        test.succeed()
    }
}
