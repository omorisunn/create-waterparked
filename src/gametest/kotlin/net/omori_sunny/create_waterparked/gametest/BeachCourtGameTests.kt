package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.InteractionResult
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.PipeBlock
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.level.block.state.properties.BlockStateProperties.TRIGGERED
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.court.BrassRallyCounterBlock.Companion.POINTS
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.park.WaterBalloonEntity
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.registry.ModItems
import kotlin.math.abs

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object BeachCourtGameTests {
    private val center = BlockPos(2, 2, 2)

    private fun state(path: String) = BuiltInRegistries.BLOCK.getOptional(
        ResourceLocation.fromNamespaceAndPath("create_waterparked", path)).orElseThrow().defaultBlockState()

    private fun ball(test: GameTestHelper, mid: Vec3, velocity: Vec3 = Vec3.ZERO): BeachBallEntity =
        BeachBallEntity(ModEntityTypes.BEACH_BALL, test.level).apply {
            setPos(mid.add(.0, -.375, .0))
            deltaMovement = velocity
            check(test.level.addFreshEntity(this))
        }

    private fun impact(test: GameTestHelper, from: Direction, speed: Double, pos: BlockPos = center): Vec3 {
        val normal = Vec3.atLowerCornerOf(from.normal)
        val point = Vec3.atCenterOf(test.absolutePos(pos)).add(normal.scale(.91))
        val ball = ball(test, point, normal.scale(-speed))
        return try {
            ball.tick()
            ball.deltaMovement
        } finally {
            ball.discard()
        }
    }

    @JvmStatic
    @GameTest(template = "crosswind", batch = "crosswind", timeoutTicks = 300)
    fun playBothEndsOfCrosswind(test: GameTestHelper) {
        // GameTest places a schematic one block above the structure block.
        fun at(x: Int, y: Int, z: Int) = BlockPos(x, y + 1, z)
        val level = test.level
        for (round in 0..5) {
            val east = round < 3
            val side = if (east) 1 else -1
            val z = 8 + round % 3
            val x = 12 - side * (if (z == 9) 3 else 4)
            val tile = at(x, 0, z)
            val goalX = 12 + side * 9
            val target = at(goalX, if (z == 9) 2 else 1, z)
            val score = at(goalX, 1, 9)
            val points = 1 + round % 3
            val delay = 5L + round * 44L
            val color = if (z == 9) "yellow" else if (east) "cyan" else "red"
            lateinit var ball: BeachBallEntity
            test.runAfterDelay(delay) {
                test.assertBlockPresent(state("${color}_pool_tiles").block, tile)
                test.assertBlockPresent(state("${color}_beach_target").block, target)
                test.assertBlockPresent(state("beach_net").block, at(12, 1, z))
                test.assertBlockProperty(score, POINTS, points - 1)
                val origin = test.absolutePos(tile)
                val player = test.makeMockPlayer(GameType.SURVIVAL)
                player.setPos(Vec3.atBottomCenterOf(origin.above().offset(-2 * side, 0, 0)))
                player.yRot = -90f * side
                player.isShiftKeyDown = true
                val stack = ItemStack(ModItems.BEACH_BALL, 2)
                player.setItemInHand(MAIN_HAND, stack)
                val mark = Vec3.atBottomCenterOf(origin.above())
                val click = UseOnContext(player, MAIN_HAND, BlockHitResult(mark, Direction.UP, origin, false))
                check(ModItems.BEACH_BALL.useOn(click).consumesAction()) { "Serve setup failed at $tile" }
                check(ModItems.BEACH_BALL.useOn(click) == InteractionResult.FAIL && stack.count == 1)
                ball = level.getEntitiesOfClass(BeachBallEntity::class.java, AABB(origin.above())).single()
                check(ball.position() == mark && ball.deltaMovement == Vec3.ZERO)
                player.setItemInHand(MAIN_HAND, ItemStack(ModItems.BEACH_PADDLE))
                player.attack(ball)
                check(ball.deltaMovement.x * side > .5 && ball.deltaMovement.y > .4)
            }
            test.runAfterDelay(delay + 28) {
                test.assertBlockProperty(target, TRIGGERED, true)
                test.assertBlockProperty(score, POINTS, points)
                test.assertBlockProperty(score, POWERED, true)
                if (z != 9) test.assertBlockProperty(target.above(), LIT, true)
                ball.discard()
            }
            test.runAfterDelay(delay + 41) {
                test.assertBlockProperty(target, TRIGGERED, false)
                test.assertBlockProperty(score, POINTS, points)
                test.assertBlockProperty(score, POWERED, false)
                if (z != 9) test.assertBlockProperty(target.above(), LIT, false)
                if (round == 5) test.succeed()
            }
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rallyFromFrontOnly(test: GameTestHelper) {
        val score = center.south()
        val reader = score.east()
        test.setBlock(center, state("red_beach_target").setValue(FACING, Direction.EAST))
        test.setBlock(score, state("brass_rally_counter"))
        test.setBlock(reader.below(), Blocks.STONE)
        test.setBlock(reader, Blocks.COMPARATOR.defaultBlockState().setValue(FACING, Direction.WEST))
        for (side in listOf(Direction.UP, Direction.DOWN, Direction.WEST, Direction.NORTH)) {
            impact(test, side, .8)
            test.assertBlockProperty(center, TRIGGERED, false)
        }
        impact(test, Direction.EAST, .14)
        test.assertBlockProperty(center, TRIGGERED, false)
        check(impact(test, Direction.EAST, .8).x > .0) { "Target absorbed the return" }
        test.assertBlockProperty(center, TRIGGERED, true)
        test.assertBlockProperty(score, POINTS, 1)
        impact(test, Direction.EAST, .8)
        test.assertBlockProperty(score, POINTS, 1)
        test.runAfterDelay(5) {
            test.assertBlockProperty(center, TRIGGERED, true)
            test.assertBlockProperty(reader, POWERED, true)
        }
        test.runAfterDelay(12) {
            test.assertBlockProperty(center, TRIGGERED, false)
            test.assertBlockProperty(score, POWERED, false)
            test.assertBlockProperty(score, POINTS, 1)
            impact(test, Direction.EAST, 1.45)
            test.assertBlockProperty(score, POINTS, 2)
        }
        test.runAfterDelay(16) {
            val absolute = test.absolutePos(reader)
            val signal = test.getBlockState(reader).getSignal(test.level, absolute, Direction.WEST)
            check(signal == 2) { "Expected comparator 2, got $signal" }
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun allFourServingDirections(test: GameTestHelper) {
        for ((n, side) in listOf(Direction.WEST, Direction.NORTH, Direction.EAST, Direction.SOUTH).withIndex()) {
            val color = listOf("yellow", "cyan", "red", "yellow")[n]
            test.setBlock(center, state("${color}_beach_target").setValue(FACING, side))
            val after = impact(test, side, 1.5)
            check(after.dot(Vec3.atLowerCornerOf(side.normal)) > .5)
            test.assertBlockProperty(center, TRIGGERED, true)
            test.setBlock(center, Blocks.AIR)
        }
        // A ball centred on the seam of two targets awards just one point.
        val board = state("cyan_beach_target").setValue(FACING, Direction.NORTH)
        test.setBlock(center, board)
        test.setBlock(center.east(), board)
        val seam = Vec3.atCenterOf(test.absolutePos(center)).add(.5, .0, -1.1)
        val volley = ball(test, seam, Vec3(.0, .0, .95))
        volley.tick()
        volley.discard()
        test.assertBlockProperty(center, TRIGGERED, false)
        test.assertBlockProperty(center.east(), TRIGGERED, true)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun balloonAndCopiedPulse(test: GameTestHelper) {
        val score = center.east()
        test.setBlock(center, state("cyan_beach_target").setValue(FACING, Direction.SOUTH).setValue(TRIGGERED, true))
        test.setBlock(score, state("brass_rally_counter").setValue(POINTS, 6))
        test.assertBlockProperty(score, POWERED, true)
        test.assertBlockProperty(score, POINTS, 6)
        fun launch(from: Direction) {
            val normal = Vec3.atLowerCornerOf(from.normal)
            val balloon = WaterBalloonEntity(ModEntityTypes.WATER_BALLOON, test.level)
            balloon.setPos(Vec3.atCenterOf(test.absolutePos(center)).add(normal.scale(1.25)))
            balloon.deltaMovement = normal.scale(-1.0)
            check(test.level.addFreshEntity(balloon))
            balloon.tick()
            check(balloon.isRemoved)
        }
        test.runAfterDelay(12) {
            test.assertBlockProperty(center, TRIGGERED, false)
            launch(Direction.NORTH)
            test.assertBlockProperty(score, POINTS, 6)
            launch(Direction.SOUTH)
            test.assertBlockProperty(score, POINTS, 7)
            test.assertBlockProperty(center, TRIGGERED, true)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun counterSaturatesAndRearms(test: GameTestHelper) {
        val source = center.west()
        val level = test.level
        val pos = test.absolutePos(center)
        val guest = test.makeMockPlayer(GameType.SURVIVAL)
        guest.setPos(Vec3.atBottomCenterOf(pos.north()))
        guest.isShiftKeyDown = true
        val hit = BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false)
        test.setBlock(center, state("brass_rally_counter"))
        for (round in 1..20) {
            test.setBlock(source, Blocks.REDSTONE_BLOCK)
            test.setBlock(center.above(), Blocks.STONE)
            test.setBlock(center.above(), Blocks.AIR)
            test.assertBlockProperty(center, POINTS, minOf(15, round))
            if (round < 20) test.setBlock(source, Blocks.AIR)
        }
        fun reset() = test.getBlockState(center).useWithoutItem(level, guest, hit)
        guest.abilities.mayBuild = false
        reset()
        test.assertBlockProperty(center, POINTS, 15)
        guest.abilities.mayBuild = true
        check(reset().consumesAction())
        test.assertBlockProperty(center, POINTS, 0)
        test.assertBlockProperty(center, POWERED, true)
        test.setBlock(center.above(), Blocks.STONE)
        test.assertBlockProperty(center, POINTS, 0)
        test.setBlock(source, Blocks.AIR)
        test.setBlock(source, Blocks.REDSTONE_BLOCK)
        test.assertBlockProperty(center, POINTS, 1)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun paddleVolleyAndLob(test: GameTestHelper) {
        val pos = test.absolutePos(center)
        val player = test.makeMockPlayer(GameType.SURVIVAL)
        player.setItemInHand(MAIN_HAND, ItemStack(ModItems.BEACH_PADDLE))
        player.setPos(Vec3.atBottomCenterOf(pos.north(2).below()))
        player.yRot = .0f
        player.xRot = 89.99f
        val ball = ball(test, Vec3.atCenterOf(pos), Vec3(.0, .0, -1.0))
        player.attack(ball)
        val drive = ball.deltaMovement
        check(abs(drive.z - .88) < 1e-6 && drive.y > 0 && ball.hurtMarked) { "Unexpected drive $drive" }
        player.isShiftKeyDown = true
        player.attack(ball)
        check(ball.deltaMovement == drive)
        player.cooldowns.removeCooldown(ModItems.BEACH_PADDLE)
        player.attack(ball)
        check(ball.deltaMovement == drive) { "Per-ball hit cooldown bypassed" }
        ball.discard()
        val lob = ball(test, Vec3.atCenterOf(pos))
        player.attack(lob)
        check(lob.deltaMovement.y > drive.y && lob.deltaMovement.z in .1..drive.z)
        lob.discard()
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun recoverNamedBall(test: GameTestHelper) {
        val pos = test.absolutePos(center)
        val player = test.makeMockPlayer(GameType.SURVIVAL)
        player.setPos(Vec3.atBottomCenterOf(pos.north(2).below()))
        val ball = ball(test, Vec3.atCenterOf(pos))
        val name = Component.literal("Lagoon 2")
        ball.ballStack = ItemStack(ModItems.BEACH_BALL, 4).apply { set(DataComponents.CUSTOM_NAME, name) }
        player.setItemInHand(MAIN_HAND, ItemStack(ModItems.BEACH_PADDLE))
        test.setBlock(center.north(), Blocks.GLASS)
        player.attack(ball)
        check(ball.deltaMovement == Vec3.ZERO)
        check(ball.interact(player, MAIN_HAND) == InteractionResult.FAIL && ball.isAlive)
        test.setBlock(center.north(), Blocks.AIR)
        for (i in 1 until player.inventory.items.size) player.inventory.setItem(i, ItemStack(Items.STONE, 64))
        for (creative in listOf(false, true)) {
            player.abilities.instabuild = creative
            check(ball.interact(player, MAIN_HAND) == InteractionResult.FAIL && ball.isAlive)
        }
        player.abilities.instabuild = false
        player.inventory.setItem(12, ItemStack.EMPTY)
        player.setPos(Vec3.atCenterOf(pos.north(10)))
        check(ball.interact(player, MAIN_HAND) == InteractionResult.FAIL && ball.isAlive)
        player.setPos(Vec3.atBottomCenterOf(pos.north(2).below()))
        check(ball.interact(player, MAIN_HAND).consumesAction() && ball.isRemoved)
        val recovered = player.inventory.getItem(12)
        check(recovered.`is`(ModItems.BEACH_BALL) && recovered.count == 1 && recovered.get(DataComponents.CUSTOM_NAME) == name)
        check(ball.interact(player, MAIN_HAND) == InteractionResult.PASS && recovered.count == 1)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun netJoinsAndReleases(test: GameTestHelper) {
        val net = state("beach_net").setValue(WATERLOGGED, true)
        test.setBlock(center, net)
        test.setBlock(center.east(), net.setValue(PipeBlock.WEST, true))
        test.assertBlockProperty(center, PipeBlock.EAST, true)
        test.setBlock(center.west(), Blocks.STONE)
        test.assertBlockProperty(center, PipeBlock.WEST, true)
        test.assertBlockProperty(center, PipeBlock.NORTH, false)
        test.assertBlockProperty(center, WATERLOGGED, true)
        val mid = Vec3.atCenterOf(test.absolutePos(center)).add(.64, .0, -.97)
        val ball = ball(test, mid, Vec3(.0, .0, 1.2))
        ball.tick()
        check(ball.deltaMovement.z < .0) { "Ball passed through a connected net" }
        ball.discard()
        test.setBlock(center.east(), Blocks.AIR)
        test.assertBlockProperty(center, PipeBlock.EAST, false)
        test.assertBlockProperty(center, WATERLOGGED, true)
        test.succeed()
    }
}
