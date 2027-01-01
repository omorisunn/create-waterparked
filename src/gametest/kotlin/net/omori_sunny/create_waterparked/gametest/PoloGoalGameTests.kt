package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.DyedItemColor
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.court.BrassRallyCounterBlock.Companion.POINTS
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.park.ParkSplash
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.game.water.micro.MicroWaterWorld
import net.omori_sunny.create_waterparked.gametest.FixtureGameTests.place
import kotlin.math.abs

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object PoloGoalGameTests {
    private val post = BlockPos(9,3,4)
    private const val FLAGS = Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE

    private class Pool(val test: GameTestHelper) {
        val level = test.level
        val origin = test.absolutePos(post)
        val floating = Vec3.atBottomCenterOf(origin.below()).add(.0,(8f/9f).toDouble()-.375,.0)
        val guest = test.makeMockPlayer(GameType.ADVENTURE).apply { abilities.mayBuild = false }
        val stack = ItemStack(ModItems.BEACH_BALL).apply {
            set(DataComponents.DYED_COLOR,DyedItemColor(0xe37946,true))
            set(DataComponents.CUSTOM_NAME,Component.literal("Tangerine"))
        }

        init {
            for (x in -3..3) for (z in -3..12) {
                val p = origin.offset(x,-1,z)
                val pool = abs(x) < 3 && z in -2..11
                level.setBlock(p.below(),Blocks.STONE.defaultBlockState(),FLAGS)
                level.setBlock(p,(if (pool) Blocks.WATER else Blocks.STONE).defaultBlockState(),FLAGS)
                level.setBlock(p.above(),Blocks.AIR.defaultBlockState(),FLAGS)
            }
        }

        inner class Gate(val span: Int, rear: Boolean = false, slot: Int = 22, underfill: Int = 0) {
            val face = if (rear) Direction.NORTH else Direction.SOUTH
            val pos = if (rear) post.south(6) else post
            val root = test.absolutePos(pos)
            val machine = if (span == 0) null else test.place(pos,WorkKind.POLO_GOAL,WorkSize.entries[span-1],face)
            val host = if (span != 0) null else {
                test.setBlock(pos,MicroRegistry.block.get())
                (level.getBlockEntity(root) as MicroWaterparkBlockEntity).also {
                    check(it.grid.put(slot,MicroPartDef.POLO_GOAL.word(face.micro)))
                    it.structureChanged()
                }
            }
            val cell = host?.grid?.get(slot)
            val signal get() = machine?.signal ?: host!!.signal()
            val water get() = machine?.cycle?.water ?: cell!!.water
            val scoring get() = machine?.cycle?.phase == Phase.DUMP || cell?.phase == BucketPhase.DUMP
            val capacity = if (span == 0) 100 else 250*span*span
            val points get() = level.getBlockState(root.above()).getValue(POINTS)

            init {
                val amount = capacity-underfill
                if (machine != null) {
                    check(machine.fill(FluidStack(Fluids.WATER,amount),EXECUTE) == amount)
                } else {
                    cell!!.water = amount
                    MicroWaterWorld.wake(level,root)
                }
                val id = ResourceLocation.fromNamespaceAndPath("create_waterparked","brass_rally_counter")
                test.setBlock(pos.above(),BuiltInRegistries.BLOCK.getOptional(id).orElseThrow())
                check(points == 0 && !scoring && signal == 0 && water == amount)
            }
        }

        fun ball(side: Double = .0, distance: Double = 3.0) = BeachBallEntity(ModEntityTypes.BEACH_BALL,level).also {
            it.setPos(floating.add(side,.0,distance))
            it.ballStack = stack
            check(level.addFreshEntity(it))
        }

        /** An ordinary Adventure player aims through a real ray cast.
         * The test never writes to the served ball's velocity. */
        fun shoot(ball: BeachBallEntity, reverse: Boolean = false) {
            val sign = if (reverse) -1 else 1
            guest.setPos(ball.x,origin.y-1.0,ball.z+sign*1.9)
            repeat(60) { guest.cooldowns.tick() }
            guest.setItemInHand(MAIN_HAND,ItemStack(ModItems.BRASS_WATER_BLASTER).apply {
                set(ModDataComponents.BLASTER_WATER,25)
            })
            RiverSprintGameTests.fire(guest,ball.boundingBox.center,MAIN_HAND)
            check(ball.poloShot != null && ball.deltaMovement.z*sign < -.32) { "Blaster missed: ${ball.position()} ${ball.deltaMovement}" }
        }

        fun owned(vararg original: BeachBallEntity) {
            val box = AABB.encapsulatingFullBlocks(origin.offset(-3,-1,-3),origin.offset(3,2,12))
            val live = level.getEntitiesOfClass(BeachBallEntity::class.java,box)
            check(live.size == original.size && original.all { it in live && it.isAlive && ItemStack.matches(it.ballStack,stack) })
        }
    }

    private fun rally(test: GameTestHelper, span: Int, side: Double, slot: Int = 22) = with(Pool(test)) {
        val goal = Gate(span,slot=slot)
        val lane = (slot%3-1)/3.0
        val ball = ball(lane+side)
        shoot(ball)
        var pulses = 0
        var release = Double.NaN
        fun sample(t: Int) {
            owned(ball)
            if (goal.signal > 0) pulses++
            val offset = ball.x-floating.x-lane
            if (release.isNaN()) {
                // The strike is never steered, even as it enters the net.
                check(abs(offset-side) < .0001)
                if (ball.deltaMovement.z > 0 && ball.poloShot == null) {
                    check(side*ball.deltaMovement.x < .0)
                    release = ball.z-floating.z
                }
            } else check(abs(offset) <= abs(side)+.0001 && offset*side >= -.0001)
            val distance = ball.z-floating.z-release
            if (t < 90) return test.runAfterDelay(1) { sample(t+1) }
            check(goal.points == 1 && !goal.scoring && goal.water == 0 && pulses == 10 &&
                abs(distance-3-2*span) < .16 && abs(offset) < .01) {
                "span $span, side $side, lane $lane, offset $offset, release $release, returned $distance, ${goal.points} points, ${goal.water} mB, pulse $pulses"
            }
            test.succeed()
        }
        test.runAfterDelay(1) { sample(1) }
    }

    @JvmStatic @GameTest(template = "current_basin", batch = "polo", timeoutTicks = 140)
    fun microPolo(test: GameTestHelper) = rally(test,0,.04)
    @JvmStatic @GameTest(template = "current_basin", batch = "polo", timeoutTicks = 140)
    fun leftMicroPolo(test: GameTestHelper) = rally(test,0,-.04,slot=21)
    @JvmStatic @GameTest(template = "current_basin", batch = "polo", timeoutTicks = 140)
    fun mediumPolo(test: GameTestHelper) = rally(test,1,-.10)
    @JvmStatic @GameTest(template = "current_basin", batch = "polo", timeoutTicks = 140)
    fun largePolo(test: GameTestHelper) = rally(test,2,.47)
    @JvmStatic @GameTest(template = "current_basin", batch = "polo", timeoutTicks = 140)
    fun jumboPolo(test: GameTestHelper) = rally(test,3,-.96)

    @JvmStatic @GameTest(template = "current_basin", batch = "polo", timeoutTicks = 160)
    fun returnNeedsNewShot(test: GameTestHelper) = with(Pool(test)) {
        val near = Gate(3)
        val far = Gate(3,true)
        val ball = ball()
        shoot(ball)
        var crossed = false
        fun sample(t: Int) {
            owned(ball)
            if (ball.z-floating.z > 5.76) crossed = true
            if (t == 62) {
                check(crossed && near.points == 1 && near.water == 0)
                check(far.points == 0 && far.water == far.capacity && ball.poloShot == null)
                shoot(ball,true)
            }
            if (t < 122) return test.runAfterDelay(1) { sample(t+1) }
            check(near.points == 1 && far.points == 1 && far.water == 0 && ball.poloShot == null)
            test.succeed()
        }
        test.runAfterDelay(1) { sample(1) }
    }

    @JvmStatic @GameTest(template = "current_basin", batch = "polo")
    fun volley(test: GameTestHelper) = with(Pool(test)) {
        val goal = Gate(3)
        val left = ball(-.75)
        val right = ball(.75)
        shoot(left)
        shoot(right)
        test.runAfterDelay(41) {
            owned(left,right)
            check(goal.points == 1 && goal.water == 0 && !goal.scoring)
            check(listOf(left,right).count { it.z > floating.z+5.0 } == 1)
            test.succeed()
        }
    }

    @JvmStatic @GameTest(template = "current_basin", batch = "polo")
    fun whistleRejectsBackwardsAndPartialCrossings(test: GameTestHelper) = with(Pool(test)) {
        val goal = Gate(0)
        fun stillLoaded() = check(!goal.scoring && goal.water == goal.capacity && goal.points == 0)
        val backwards = ball(distance=-.75)
        check(ParkSplash.push(guest,backwards,Vec3(.0,.0,1.0),1.1,.0))
        repeat(2) { backwards.tick(); stillLoaded() }
        check(backwards.z > floating.z+.6)
        backwards.discard()

        val b = ball(distance=.75)
        check(ParkSplash.push(guest,b,Vec3(.0,.0,-1.0),.74,.0))
        b.tick()
        // Centre past the line, trailing edge still in front.
        check(b.z-floating.z in -0.1..0.15)
        stillLoaded()
        repeat(6) {
            b.deltaMovement = Vec3(.0,.0,if (it%2 == 0) .09 else -.09)
            b.tick()
            stillLoaded()
        }
        b.deltaMovement = Vec3(.0,.0,-.49)
        b.tick()
        stillLoaded()
        check(b.z-floating.z < -.375)
        test.succeed()
    }

    @JvmStatic @GameTest(template = "current_basin", batch = "polo")
    fun insufficientPressure(test: GameTestHelper) = with(Pool(test)) {
        val goal = Gate(1,underfill=1)
        val b = ball(.09)
        shoot(b)
        test.runAfterDelay(34) {
            owned(b)
            check(goal.points == 0 && goal.water == 249 && !goal.scoring && goal.signal == 0)
            check(abs(b.x-floating.x-.09) < .0001 && abs(b.deltaMovement.x) < .0001)
            test.succeed()
        }
    }

    /** From four blocks a fully charged shot clears the line at 3.875 and
     * meets the recessed support at 3.9375 in the same resolved substep. */
    @JvmStatic @GameTest(template = "current_basin", batch = "polo")
    fun rearContactAfterCrossing(test: GameTestHelper) = with(Pool(test)) {
        val goal = Gate(1)
        val rear = ball(.0625,-1.8)
        shoot(rear,true)
        repeat(8) { rear.tick() }
        check(!goal.scoring && goal.water == goal.capacity && rear.z < floating.z-.875 &&
            rear.deltaMovement.z < .0 && rear.poloShot == null)
        rear.discard()
        for (offset in listOf(-.125,.125,.0625)) {
            val b = ball(offset,4.0)
            shoot(b)
            repeat(14) { b.tick() }
            check(!goal.scoring && b.z-floating.z > .125)
            b.tick()
            check(b.horizontalCollision && abs(b.z-floating.z-.0625) < .0001) {
                "Expected rear contact from x=$offset, at z=${b.z-floating.z}, v=${b.deltaMovement}"
            }
            if (offset == .0625) check(goal.scoring && b.deltaMovement.x < .0 && b.deltaMovement.z > .3)
            else check(!goal.scoring && goal.water == goal.capacity && abs(b.deltaMovement.x) < .0001)
            b.discard()
        }
        test.succeed()
    }

    @JvmStatic @GameTest(template = "current_basin", batch = "polo")
    fun noAssistForRestingBallOrWideShot(test: GameTestHelper) = with(Pool(test)) {
        val goal = Gate(1)
        val quiet = ball(.08,.55)
        val wide = ball(-.24)
        shoot(wide)
        test.runAfterDelay(32) {
            owned(quiet,wide)
            check(goal.points == 0 && goal.water == goal.capacity && !goal.scoring && goal.signal == 0)
            check(abs(quiet.x-floating.x-.08) < .0001 && abs(quiet.z-floating.z-.55) < .0001)
            check(abs(wide.x-floating.x+.24) < .0001 && abs(wide.deltaMovement.x) < .0001)
            test.succeed()
        }
    }

    /** Probe one resolved tick before any neighbouring source can heal a gap. */
    @JvmStatic @GameTest(template = "current_basin", batch = "polo")
    fun blockedShots(test: GameTestHelper) = with(Pool(test)) {
        val goal = Gate(2)
        fun miss(side: Double = .0, dry: Boolean = false, struck: Boolean = true, saved: Boolean = false) {
            val b = ball(side,.96)
            if (dry) b.setPos(b.position().add(.0,.45,.0))
            if (struck) check(ParkSplash.push(guest,b,Vec3(.0,.0,-1.0),1.10,.0))
            else b.deltaMovement = Vec3(.0,.0,-1.10)
            if (saved) {
                val state = b.saveWithoutId(CompoundTag())
                b.load(state)
                check(b.poloShot == null)
            }
            b.tick()
            check(!goal.scoring && goal.water == goal.capacity && goal.points == 0) {
                "Illegal crossing scored at ${b.position()}, side $side, dry $dry, saved $saved"
            }
            b.discard()
        }
        miss(struck=false)
        miss(saved=true)
        miss(side=.5)
        miss(side=-.56)
        miss(dry=true)
        miss(side=-.27,dry=true)
        for (p in listOf(origin.below(),origin.south().below())) {
            level.setBlock(p,Blocks.AIR.defaultBlockState(),FLAGS)
            miss()
            level.setBlock(p,Blocks.WATER.defaultBlockState(),FLAGS)
        }
        // Exactly the same line, now clear and wet.
        val good = ball(.0,.96)
        check(ParkSplash.push(guest,good,Vec3(.0,.0,-1.0),1.10,.0))
        good.tick()
        check(goal.scoring && good.deltaMovement.z > .0)
        test.succeed()
    }
}
