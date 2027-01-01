package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.kinetics.base.KineticBlockEntity
import com.simibubi.create.content.schematics.requirement.ItemRequirement
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.DyedItemColor
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LeverBlock
import net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.court.BrassRallyCounterBlock
import net.omori_sunny.create_waterparked.content.current.CurrentFlow
import net.omori_sunny.create_waterparked.content.current.CurrentMotion
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.parkwork.machine
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.registry.ModItems
import kotlin.math.abs

/** Print the downloadable lane. Both wheels, the pump, two gearboxes,
 * the jet and the spout work without external rotation or fluid injection. */
@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object BallReturnGameTests {
    @JvmStatic
    @GameTest(template = "ball_return",batch = "oxbow",timeoutTicks = 490,skyAccess = true)
    fun wheelhouseReturnsOneBall(test: GameTestHelper) {
        val world = test.level
        fun at(x: Int,y: Int,z: Int) = test.absolutePos(BlockPos(x,y+1,z))
        val jet = at(13,3,8)
        val lever = jet.above()
        val root = at(4,4,8)
        val mark = at(5,3,8)
        val gap = at(11,3,8)
        val lower = at(0,0,0)
        val upper = at(17,6,13)
        val court = AABB.encapsulatingFullBlocks(lower,upper)
        val drop = Vec3.atBottomCenterOf(at(9,3,8)).add(.0,(8f/9f).toDouble()-.375,.0)
        val stack = ItemStack(ModItems.BEACH_BALL).apply {
            set(DataComponents.DYED_COLOR,DyedItemColor(0xb44fa7,true))
            set(DataComponents.CUSTOM_NAME,Component.literal("Skipjack"))
        }
        val guest = test.makeMockPlayer(GameType.ADVENTURE).apply {
            abilities.mayBuild = false
            setPos(Vec3.atBottomCenterOf(at(2,3,8)))
            setOnGround(true)
        }
        val ball = BeachBallEntity(ModEntityTypes.BEACH_BALL,world)
        fun owned() {
            check(ball.isAlive && ItemStack.matches(stack,ball.ballStack))
            check(world.getEntitiesOfClass(BeachBallEntity::class.java,court).single() === ball)
        }
        fun speed(pos: BlockPos) = abs((world.getBlockEntity(pos) as KineticBlockEntity).speed)
        fun brake(paused: Boolean) {
            val state = world.getBlockState(lever)
            (state.block as LeverBlock).pull(state,world,lever,null)
            check(world.getBlockState(jet).getValue(POWERED) == paused)
            check(speed(jet) == 16f)
        }
        fun score() = world.getBlockState(at(11,5,7)).getValue(BrassRallyCounterBlock.POINTS)
        fun arrived() {
            owned()
            check(ball.blockPosition() == mark && abs(ball.y-drop.y) < .15) {
                "Expected $mark, got ${ball.position()} moving ${ball.deltaMovement}"
            }
        }
        fun serve(high: Boolean) {
            arrived()
            val machine = checkNotNull(world.machine(root))
            check(machine.analog == 15 && machine.signal == 0) { "Spout has ${machine.cycle.water} mB" }
            repeat(90) { guest.cooldowns.tick() }
            guest.setItemInHand(MAIN_HAND,ItemStack(ModItems.BRASS_WATER_BLASTER).apply {
                set(ModDataComponents.BLASTER_WATER,25)
            })
            // Exercise the race where a jet has already collected this ball
            // and the player fires before the current is applied at tick end.
            CurrentFlow.of(world).offer(ball,jet.asLong(),-1,0,7.0,.0,CurrentMotion.target(16f))
            val target = Vec3.atCenterOf(root).add(-7.0/16,1.0/16,if (high) 3.5/16 else -3.5/16)
            RiverSprintGameTests.fire(guest,target,MAIN_HAND)
            check(ball.deltaMovement.x > .15 && ball.deltaMovement.y > .3)
        }
        test.runAfterDelay(185) {
            val rpm = listOf(at(14,2,1),at(14,2,2),at(14,2,4),at(13,3,4),jet,at(4,3,9)).map(::speed)
            check(rpm == listOf(8f,8f,8f,16f,16f,16f)) { "Drive speeds $rpm" }
            check(world.machine(root)?.analog == 15) { "No natural supply from the pump" }
            var cost = 0
            var water = 0
            for (pos in BlockPos.betweenClosed(lower,upper)) {
                val state = world.getBlockState(pos)
                if (state.isAir) continue
                if (state.`is`(Blocks.WATER)) {
                    if (state.fluidState.isSource) water++
                    continue
                }
                check(state.canSurvive(world,pos)) { "Unstable $state at $pos" }
                val requirement = ItemRequirement.of(state,world.getBlockEntity(pos))
                check(!requirement.isInvalid && !requirement.isEmpty && requirement.requiredItems.size == 1) {
                    "No single-item bill for $state at $pos"
                }
                cost += requirement.requiredItems.single().stack.count
            }
            check(cost == 574 && water == 44) { "Lane used $cost items and $water sources" }
            brake(true)
            ball.ballStack = stack
            ball.setPos(drop)
            check(world.addFreshEntity(ball))
        }
        test.runAfterDelay(201) {
            check(ball.position() == drop && CurrentFlow.eligible(ball))
            world.setBlockAndUpdate(gap,Blocks.GLASS.defaultBlockState())
            brake(false)
        }
        test.runAfterDelay(211) {
            check(ball.position() == drop) { "Jet pushed a ball through a wall" }
            world.setBlockAndUpdate(gap,Blocks.WATER.defaultBlockState())
        }
        test.runAfterDelay(220) { check(ball.deltaMovement.x < -.05 && ball.x < drop.x) }
        test.runAfterDelay(275) { serve(true) }
        test.runAfterDelay(295) {
            check(score() == 1 && world.getBlockState(at(11,5,9)).getValue(LIT)) {
                "Missed high target at ${ball.position()} with ${ball.deltaMovement}"
            }
        }
        test.runAfterDelay(365) {
            check(score() == 1 && !world.getBlockState(at(11,5,9)).getValue(LIT))
            serve(false)
        }
        test.runAfterDelay(381) { check(ball.x > drop.x && ball.y < drop.y+.4) }
        test.runAfterDelay(465) {
            arrived()
            check(score() == 1 && world.machine(root)?.analog == 15)
            check(world.getBlockState(at(4,3,10)).fluidState.isSource)
            guest.setPos(ball.position().add(1.0,.0,.0))
            guest.setItemInHand(MAIN_HAND,ItemStack(ModItems.BEACH_PADDLE))
            check(ball.interact(guest,MAIN_HAND).consumesAction())
            check(ball.isRemoved && guest.inventory.items.count { ItemStack.matches(stack,it) } == 1)
            test.succeed()
        }
    }
}
