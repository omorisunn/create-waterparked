package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.kinetics.base.KineticBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.BucketItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.DyedItemColor
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.court.BrassRallyCounterBlock.Companion.POINTS
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.parkwork.Phase
import net.omori_sunny.create_waterparked.content.parkwork.machine
import net.omori_sunny.create_waterparked.content.registry.ModItems
import kotlin.math.abs

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object CannonPoolGameTests {
    /** Print from barrels, prime a well by hand, crank until the three
     * lights turn on. An Adventure guest keeps one ball through both
     * passes and the intervening overhead splash. */
    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "print_attractions",skyAccess = true,timeoutTicks = 1350)
    fun printCannonPool(test: GameTestHelper) {
        val world = test.level
        fun at(x: Int,y: Int,z: Int) = test.absolutePos(BlockPos(x,y+1,z))
        test.printFromBarrels("cannon_pool.nbt",at(0,0,0),test.absolutePos(BlockPos(24,1,19)),396)
        val area = AABB.encapsulatingFullBlocks(at(0,0,0),at(10,8,15))
        val staff = test.makeMockPlayer(GameType.SURVIVAL)
        val visitor = test.makeMockPlayer(GameType.ADVENTURE).apply { abilities.mayBuild = false }
        val cannon = at(5,4,5)
        val crank = at(4,5,5)
        val lever = at(5,4,4)
        val goal = at(5,4,13)
        val tank = at(5,6,10)
        val ports = listOf(cannon,goal,tank)
        fun storage() = ports.map { world.machine(it)!!.cycle.water }
        fun lights() = ports.map { world.getBlockState(it.east(2)).getValue(LIT) }
        fun score() = world.getBlockState(goal.west()).getValue(POINTS)
        fun speeds() = listOf(3,5).map { abs((world.getBlockEntity(at(it,2,5)) as KineticBlockEntity).speed) }
        fun report() = "pumps ${speeds()}, contents ${storage()}, lights ${lights()}, score ${score()}"
        val playerMark = Vec3.atBottomCenterOf(at(5,4,3))
        val ballMark = Vec3.atBottomCenterOf(at(5,3,8))
        val gear = ItemStack(ModItems.BEACH_BALL).apply {
            set(DataComponents.DYED_COLOR,DyedItemColor(0xff6226,true))
            set(DataComponents.CUSTOM_NAME,Component.literal("Marmalade"))
        }
        lateinit var original: BeachBallEntity
        fun ball() = world.getEntitiesOfClass(BeachBallEntity::class.java,area).single()
        fun settled(points: Int) {
            val entity = ball()
            check(entity === original && ItemStack.matches(entity.ballStack,gear))
            check(score() == points && entity.poloShot == null && abs(entity.z-ballMark.z) < .2 &&
                abs(entity.x-ballMark.x) < .01 && entity.deltaMovement.lengthSqr() < .0001) {
                "Ball ${entity.position().subtract(ballMark)}, speed ${entity.deltaMovement}, ${report()}"
            }
        }

        fun press(pos: BlockPos) {
            val state = world.getBlockState(pos)
            val target = state.getShape(world,pos).bounds().move(pos).center
            val hit = world.clip(ClipContext(visitor.eyePosition,target,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,visitor))
            check(hit.type == HitResult.Type.BLOCK && hit.blockPos == pos && visitor.eyePosition.distanceTo(hit.location) <= 4.5) {
                "Cannot use $pos from ${visitor.position()}. Hit ${hit.blockPos}"
            }
            val with = state.useItemOn(visitor.mainHandItem,world,visitor,MAIN_HAND,hit)
            if (with == ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION) {
                check(state.useWithoutItem(world,visitor,hit).consumesAction())
            } else check(with.consumesAction()) { "Cannot use $state" }
        }

        fun ready(turns: Int, done: () -> Unit) {
            check(turns < 82) { "Supply stalled after $turns turns. ${report()}" }
            if (lights().all { it }) {
                test.runAfterDelay(14) {
                    check(speeds() == listOf(0f,0f) && storage() == listOf(250,250,1000)) { report() }
                    done()
                }
                return
            }
            press(crank)
            test.runAfterDelay(4) {
                check(speeds() == listOf(32f,32f)) { report() }
                ready(turns+1,done)
            }
        }

        fun serve(points: Int) {
            settled(points)
            check(!world.getBlockState(lever).getValue(POWERED))
            press(cannon)
            check(original.poloShot != null && original.deltaMovement.z > .41) { report() }
            test.runAfterDelay(90) {
                settled(points+1)
                check(storage() == listOf(0,0,1000) && lights() == listOf(false,false,true)) { report() }
                if (points == 1) {
                    check(world.getEntitiesOfClass(ItemEntity::class.java,area).isEmpty())
                    test.succeed()
                } else ready(0) {
                    press(lever)
                    check(world.getBlockState(lever).getValue(POWERED))
                    press(cannon)
                    check(world.machine(tank)!!.cycle.phase == Phase.DUMP)
                    test.runAfterDelay(24) {
                        settled(1)
                        check(storage() == listOf(0,250,0) && lights() == listOf(false,true,false)) { report() }
                        press(lever)
                        ready(0) { serve(1) }
                    }
                }
            }
        }

        val bucket = Items.WATER_BUCKET as BucketItem
        fun pour(pos: BlockPos, hit: BlockHitResult) {
            check(hit.blockPos.relative(hit.direction) == pos && hit.direction == Direction.UP) { "Obstructed well at $pos: $hit" }
            check(bucket.emptyContents(staff,world,pos,hit,ItemStack(bucket)))
        }
        for (x in 4..6) for (z in 6..13) if (x == 5 || z < 13) {
            val pos = at(x,3,z)
            pour(pos,BlockHitResult(Vec3.atBottomCenterOf(pos),Direction.UP,pos.below(),false))
        }

        // Three diagonal buckets renew the 3 x 2 well under the intake pumps.
        for (x in 3..5) {
            staff.setPos(Vec3.atBottomCenterOf(at(x,2,2)))
            val pos = at(x,1,if (x == 4) 4 else 5)
            val hit = world.clip(ClipContext(staff.eyePosition,Vec3.atBottomCenterOf(pos).add(.0,-.01,.0),
                ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,staff))
            check(hit.type == HitResult.Type.BLOCK && hit.location.distanceTo(staff.eyePosition) <= 4.5)
            pour(pos,hit)
        }
        test.runAfterDelay(38) {
            check(lights().none { it } && storage().all { it == 0 } && speeds().all { it == 0f }) { report() }
            for (x in 3..5) for (z in 4..5) check(world.getFluidState(at(x,1,z)).isSource)
            for (x in 4..6) for (z in 6..13) if (x == 5 || z < 13) {
                val pos = at(x,3,z)
                check(world.getBlockState(pos).`is`(Blocks.WATER) && world.getFluidState(pos).isSource)
            }
            visitor.setPos(ballMark)
            visitor.xRot = 90f
            visitor.setItemInHand(MAIN_HAND,gear.copy())
            check(ModItems.BEACH_BALL.use(world,visitor,MAIN_HAND).result.consumesAction() && visitor.mainHandItem.isEmpty)
            original = ball()
            visitor.setPos(playerMark)
            test.runAfterDelay(70) { ready(0) { serve(0) } }
        }
    }
}
