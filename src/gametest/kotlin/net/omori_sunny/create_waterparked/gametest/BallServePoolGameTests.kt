package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.InteractionHand.OFF_HAND
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.DyedItemColor
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.court.BrassRallyCounterBlock
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.parkwork.machine
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.registry.ModItems
import kotlin.math.abs

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object BallServePoolGameTests {
    @JvmStatic
    @GameTest(template = "ball_serve",batch = "ball_loading",timeoutTicks = 340,skyAccess = true)
    fun serveAndReturnOneBallThroughThePrintedNet(test: GameTestHelper) {
        val world = test.level
        // The origin of the GameTest structure is one block above the structure block.
        fun at(x: Int,y: Int,z: Int) = test.absolutePos(BlockPos(x,y+1,z))
        val lower = at(0,0,0)
        val upper = at(21,6,10)
        val court = AABB.encapsulatingFullBlocks(lower,upper)
        fun balls() = world.getEntitiesOfClass(BeachBallEntity::class.java,court)
        val original = ItemStack(ModItems.BEACH_BALL).apply {
            set(DataComponents.DYED_COLOR,DyedItemColor(0x597cf5,true))
            set(DataComponents.CUSTOM_NAME,Component.literal("Marlin"))
        }
        lateinit var ball: BeachBallEntity

        class Bank(x: Int, val face: Direction) {
            val root = at(x,2,5)
            val mark = root.relative(face).below()
            val guest = test.makeMockPlayer(GameType.ADVENTURE).apply {
                abilities.mayBuild = false
                setPos(Vec3.atBottomCenterOf(root.relative(face.opposite,2).below()))
                setOnGround(true)
            }
            val machine get() = checkNotNull(world.machine(root))
            fun checkBank(count: Int, bright: Boolean) {
                val points = world.getBlockState(root.relative(face.counterClockWise)).getValue(BrassRallyCounterBlock.POINTS)
                check(points == count) { "Serve counter by $root shows $points, expected $count" }
                check(world.getBlockState(root.relative(face.clockWise)).getValue(LIT) == bright)
            }
            fun charge() {
                check(world.isEmptyBlock(mark.above()) && world.getBlockState(mark).fluidState.isSource)
                val tap = root.below().relative(face.opposite)
                FixtureSupply.fill(test,tap,tap.relative(face.opposite))
            }
            fun plate(high: Boolean) = Vec3.atCenterOf(root).relative(face.opposite,7.0/16)
                .relative(face.clockWise,if (high) 3.5/16 else -3.5/16).add(.0,1.0/16,.0)
            fun serve(high: Boolean) {
                check(machine.analog == 15 && machine.signal == 0 && guest.inventory.countItem(ModItems.BEACH_BALL) == 0)
                check(balls().single() === ball && ItemStack.matches(original,ball.ballStack))
                check(ball.blockPosition() == mark) { "Expected $mark, received ${ball.position()} at ${ball.deltaMovement}" }
                repeat(70) { guest.cooldowns.tick() } // GameTest mock players do not tick.
                guest.setItemInHand(MAIN_HAND,ItemStack(ModItems.BRASS_WATER_BLASTER).apply {
                    set(ModDataComponents.BLASTER_WATER,25)
                })
                RiverSprintGameTests.fire(guest,plate(high),MAIN_HAND)
                check(ball.deltaMovement.x*face.stepX > .15 && ball.deltaMovement.y > .3)
            }
        }
        val west = Bank(4,Direction.EAST)
        val east = Bank(17,Direction.WEST)
        test.runAfterDelay(14) {
            var solids = 0
            var sources = 0
            for (p in BlockPos.betweenClosed(lower,upper)) {
                val state = world.getBlockState(p)
                if (state.isAir) continue
                if (state.fluidState.isSource) sources++
                if (state.`is`(Blocks.WATER)) continue
                solids += FixtureSupply.cost(world,p)
            }
            check(solids == 495 && sources == 60) { "Printed $solids items and $sources sources" }
            for (bank in listOf(west,east)) {
                bank.checkBank(0,false)
                bank.charge()
            }
        }
        for (tick in 15L..119L) test.runAfterDelay(tick) {
            for (bank in listOf(west,east)) {
                val tank = bank.root.below()
                val circuit = FixtureSupply.incoming(world,tank,bank.face.opposite)
                val stored = FixtureSupply.stored(world,tank)+bank.machine.cycle.water
                check(stored+circuit == 1000 && (tick < 119 || circuit == 0)) { "$tank at $tick: $stored + $circuit" }
            }
        }
        val prime = 100L
        test.runAfterDelay(prime+30) {
            val guest = west.guest
            guest.setItemInHand(OFF_HAND,original.copy())
            val end = west.plate(false).relative(west.face,.18)
            val hit = world.clip(ClipContext(guest.eyePosition,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,guest))
            check(hit.type == HitResult.Type.BLOCK && hit.blockPos == west.root)
            check(world.getBlockState(west.root).useItemOn(guest.offhandItem,world,guest,OFF_HAND,hit).consumesAction())
            check(guest.offhandItem.isEmpty)
            ball = balls().single()
            west.serve(true)
        }
        test.runAfterDelay(prime+35) { west.checkBank(1,true); east.checkBank(0,false) }
        test.runAfterDelay(prime+100) {
            west.checkBank(1,false)
            east.serve(true)
        }
        test.runAfterDelay(prime+105) { east.checkBank(1,true) }
        test.runAfterDelay(prime+170) {
            east.checkBank(1,false)
            west.serve(false)
        }
        test.runAfterDelay(prime+175) { west.checkBank(2,true) }
        test.runAfterDelay(prime+199) {
            // A low pass drops onto the near side of the submerged mesh.
            check(ball.x < at(10,1,5).x && ball.deltaMovement.x < .0) { "Missed net at ${ball.position()}" }
            check(abs(ball.z-west.mark.z-.5) < .001)
        }
        test.runAfterDelay(prime+212) {
            west.checkBank(2,false)
            east.checkBank(1,false)
            check(west.machine.analog == 0 && east.machine.analog == 15)
            check(balls().single() === ball)
            val guest = west.guest
            guest.setPos(ball.position().add(-1.0,.0,.0))
            guest.setItemInHand(MAIN_HAND,ItemStack(ModItems.BEACH_PADDLE))
            check(ball.interact(guest,MAIN_HAND).consumesAction())
            check(balls().isEmpty() && guest.inventory.items.count { ItemStack.matches(it,original) } == 1)
            test.succeed()
        }
    }
}
