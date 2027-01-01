package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.InteractionHand.OFF_HAND
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LiquidBlock
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.current.CurrentFlow
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.gametest.BallSpoutGameTests.Lane

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object BeachBallRestGameTests {
    private const val FLAGS = Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE

    private fun ServerLevel.pool(source: BlockPos, inside: IntRange) {
        val outer = (inside.first-1)..(inside.last+1)
        for (x in outer) for (z in outer) {
            val pos = source.offset(x,0,z)
            setBlock(pos.below(),Blocks.STONE.defaultBlockState(),FLAGS)
            setBlock(pos,(if (x in inside && z in inside) Blocks.WATER else Blocks.STONE).defaultBlockState(),FLAGS)
            setBlock(pos.above(),Blocks.AIR.defaultBlockState(),FLAGS)
        }
    }

    private fun ServerLevel.ball(source: BlockPos, offset: Double = .0, bob: Double = .0) =
        BeachBallEntity(ModEntityTypes.BEACH_BALL,this).apply {
            val height = getFluidState(source).getHeight(this@ball,source).toDouble()
            setPos(Vec3.atBottomCenterOf(source).add(offset,height-.375+bob,offset))
            check(addFreshEntity(this))
        }

    private fun BeachBallEntity.rest() {
        val at = position()
        repeat(8) {
            tickCount++
            tick()
            check(isAlive && isInWater && !onGround() && position() == at && deltaMovement.lengthSqr() == .0)
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "ball_loading")
    fun currentsAndWaterLevelResumeImmediately(test: GameTestHelper) {
        val level = test.level
        val source = test.absolutePos(BlockPos(9,2,9))
        val water = Blocks.WATER.defaultBlockState()
        level.pool(source,-2..2)
        val ball = level.ball(source)
        ball.rest()
        val at = ball.position()
        level.setBlock(source.east(),water.setValue(LiquidBlock.LEVEL,3),FLAGS)
        ball.tick()
        check(ball.x > at.x && ball.deltaMovement.x > .0) { "Current ignored on first flowing tick" }
        ball.discard()
        level.setBlock(source.east(),water,FLAGS)
        for (flood in listOf(true,false)) {
            val floating = level.ball(source)
            floating.rest()
            if (flood) level.setBlock(source.above(),water,FLAGS)
            else level.setBlock(source,Blocks.AIR.defaultBlockState(),FLAGS)
            floating.tick()
            check(if (flood) floating.y > at.y else floating.y < at.y)
            floating.discard()
            level.setBlock(source.above(),Blocks.AIR.defaultBlockState(),FLAGS)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "ball_loading")
    fun fourChunkCornerAndBlockEffects(test: GameTestHelper) {
        val level = test.level
        val origin = test.absolutePos(BlockPos(0,2,0))
        val source = origin.offset((1..16).first { (origin.x+it).mod(16) == 15 },0,
            (1..16).first { (origin.z+it).mod(16) == 15 })
        level.pool(source,0..1)
        // The box occupies four loaded chunks. Compare the rest path to
        // Entity.move, including residual buoyancy on both sides of level.
        for (offset in listOf(.0,.0005,-.0005,.0000003)) {
            val ball = level.ball(source,.375,offset)
            val control = level.ball(source,.375,offset)
            control.makeStuckInBlock(Blocks.WATER.defaultBlockState(),Vec3(1e-9,.0,.0))
            repeat(8) {
                ball.tick()
                control.tick()
                check(ball.position() == control.position() && ball.deltaMovement == control.deltaMovement)
                check(ball.fallDistance == control.fallDistance && ball.flyDist == control.flyDist)
                check(ball.remainingFireTicks == control.remainingFireTicks && ball.isInWater)
            }
            ball.discard()
            control.discard()
        }
        val ball = level.ball(source,.375)
        ball.rest()
        val web = source.east().south().above()
        level.setBlock(web,Blocks.COBWEB.defaultBlockState(),FLAGS)
        ball.tick()
        level.setBlock(web,Blocks.AIR.defaultBlockState(),FLAGS)
        val x = ball.x
        ball.deltaMovement = Vec3(.2,.0,.0)
        ball.tick()
        check(ball.x-x in .01..0.1) { "Missed the neighbouring web at $web" }
        ball.discard()
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "ball_loading")
    fun guestsAndWaterSpoutsWakeFloatingBalls(test: GameTestHelper) {
        val level = test.level
        val source = test.absolutePos(BlockPos(9,2,4))
        level.pool(source,-2..2)
        repeat(3) { mode ->
            val ball = level.ball(source)
            ball.rest()
            check(CurrentFlow.eligible(ball))
            val guest = test.makeMockPlayer(GameType.ADVENTURE)
            guest.abilities.mayBuild = false
            guest.setPos(Vec3.atBottomCenterOf(source.north(2)))
            val before = ball.position()
            when (mode) {
                0 -> {
                    guest.setItemInHand(MAIN_HAND,ItemStack(ModItems.BEACH_PADDLE))
                    guest.yRot = .0f
                    guest.attack(ball)
                }
                1 -> {
                    guest.setItemInHand(OFF_HAND,ItemStack(ModItems.BRASS_WATER_BLASTER).apply {
                        set(ModDataComponents.BLASTER_WATER,25)
                    })
                    RiverSprintGameTests.fire(guest,ball.boundingBox.center,OFF_HAND)
                }
                else -> {
                    guest.setPos(before.add(.0,.0,-.4))
                    guest.isSprinting = true
                    ball.playerTouch(guest)
                }
            }
            check(!CurrentFlow.eligible(ball)) { "Guest $mode lost the first stroke" }
            ball.tick()
            check(ball.hurtMarked && ball.z > before.z && ball.y > before.y) { "Guest $mode missed a floating ball" }
            ball.discard()
        }
        for (span in 0..3) {
            val lane = Lane(test,span,BlockPos(4,3,8+span*3))
            lane.pool()
            lane.fill()
            val ball = lane.ball()
            ball.rest()
            val before = ball.position()
            val high = span%2 == 1
            check(CurrentFlow.eligible(ball))
            lane.fire(high)
            lane.checkLaunch(ball,high)
            check(!CurrentFlow.eligible(ball))
            ball.tick()
            check(ball.x > before.x && ball.y > before.y)
            ball.discard()
        }
        test.succeed()
    }
}
