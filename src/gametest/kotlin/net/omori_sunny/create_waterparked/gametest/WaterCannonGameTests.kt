package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllItems
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.InteractionHand.OFF_HAND
import net.minecraft.world.InteractionResult
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.DyedItemColor
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.util.FakePlayerFactory
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.gallery.BrassSplashTargetBlock.Companion.RING
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.game.water.micro.MicroWaterWorld
import net.omori_sunny.create_waterparked.gametest.FixtureGameTests.place

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object WaterCannonGameTests {
    private const val FLAGS = Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE
    private val target = ResourceLocation.fromNamespaceAndPath("create_waterparked","brass_splash_target")

    /** Parallel three-wide pool lanes. Aim at each real housing from the
     * operator's end, including the outer frame on a long cannon. */
    private class Lane(val test: GameTestHelper, val n: Int) {
        val level = test.level
        val pos = BlockPos(3+6*n,3,4)
        val root = test.absolutePos(pos)
        val mark = pos.south(3+2*n).above(1+n)
        val support = root.east(if (n < 2) 1 else 2)
        val capacity = if (n == 0) 100 else 250*n*n
        val player = test.makeMockPlayer(GameType.ADVENTURE).apply {
            abilities.mayBuild = false
            setPos(Vec3.atBottomCenterOf(root.north(if (n < 2) 2 else 3)))
            setOnGround(true)
        }

        init {
            for (x in -2..2) for (z in -1..13) {
                val p = root.offset(x,-1,z)
                val pool = x in -1..1 && z in 0..12
                level.setBlock(p.below(),Blocks.STONE.defaultBlockState(),FLAGS)
                level.setBlock(p,(if (pool) Blocks.WATER else Blocks.STONE).defaultBlockState(),FLAGS)
            }
        }

        val host = if (n != 0) null else {
            test.setBlock(pos,MicroRegistry.block.get())
            (level.getBlockEntity(root) as MicroWaterparkBlockEntity).also {
                check(it.install(mapOf(22 to MicroPartDef.WATER_CANNON.word(MicroFace.S))))
            }
        }
        val cell = host?.grid?.get(22)
        val work = if (n == 0) null else test.place(pos,WorkKind.WATER_CANNON,WorkSize.entries[n-1],Direction.SOUTH)
        val signal get() = work?.signal ?: host!!.signal()
        val analog get() = work?.analog ?: host!!.analog()
        val water get() = work?.cycle?.water ?: cell!!.water
        val firing get() = work?.cycle?.phase == Phase.DUMP || cell?.phase == BucketPhase.DUMP
        val slot get() = work?.cycle?.driveCode ?: cell!!.control
        val ring get() = test.getBlockState(mark).getValue(RING)

        fun fill(amount: Int = capacity) {
            if (work != null) check(work.fill(FluidStack(Fluids.WATER,amount),EXECUTE) == amount)
            else {
                cell!!.water += amount
                host!!.setChanged()
                MicroWaterWorld.wake(level,root)
            }
        }

        fun powered(value: Boolean) {
            level.setBlockAndUpdate(support,(if (value) Blocks.REDSTONE_BLOCK else Blocks.AIR).defaultBlockState())
        }

        fun target(face: Direction = Direction.NORTH) = test.setBlock(mark,
            BuiltInRegistries.BLOCK.getOptional(target).orElseThrow().defaultBlockState().setValue(HORIZONTAL_FACING,face))

        fun aim(): BlockHitResult {
            val point = Vec3.atBottomCenterOf(root).add(.0,if (n == 0) .79 else .35,.0)
            val hit = level.clip(ClipContext(player.eyePosition,point,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player))
            check(hit.type == HitResult.Type.BLOCK) { "Missed controls on cannon $n" }
            check(hit.blockPos == root || n > 1 && hit.blockPos == root.north())
            return hit
        }

        fun press(hit: BlockHitResult = aim(), guest: Player = player): InteractionResult {
            val state = level.getBlockState(hit.blockPos)
            val with = state.useItemOn(guest.mainHandItem,level,guest,MAIN_HAND,hit)
            return if (with == ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION)
                state.useWithoutItem(level,guest,hit) else with.result()
        }

        fun fire(high: Boolean) {
            check(!firing && water == capacity && analog == 15) { "$n before: $water, $analog, $firing" }
            val result = press()
            check(result.consumesAction() && firing && slot == (if (high) 1 else 0)) {
                "$n: $result, firing $firing, mode $slot, hit ${aim().location}"
            }
        }

        val stack = ItemStack(ModItems.BEACH_BALL).apply {
            set(DataComponents.DYED_COLOR,DyedItemColor(0x2fa4b9,true))
            set(DataComponents.CUSTOM_NAME,Component.literal("Splash"))
        }

        fun ball(d: Int = 2+n) = BeachBallEntity(ModEntityTypes.BEACH_BALL,level).also {
            it.setPos(Vec3.atBottomCenterOf(root.south(d).below()).add(.0,(8f/9f).toDouble()-.375,.0))
            it.ballStack = stack
            check(level.addFreshEntity(it))
        }
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "cannons",skyAccess = true,timeoutTicks = 110)
    fun fourPoolPasses(test: GameTestHelper) {
        for (n in 0..3) with(Lane(test,n)) {
            val goal = test.place(pos.south(5+n),WorkKind.POLO_GOAL,face=Direction.NORTH)
            check(goal.fill(FluidStack(Fluids.WATER,250),EXECUTE) == 250)
            val ball = ball()
            fill(capacity-1)
            check(press().consumesAction() && !firing && ball.poloShot == null)
            fill(1)
            val held = ItemStack(Items.STICK)
            player.setItemInHand(if (n%2 == 0) MAIN_HAND else OFF_HAND,held)
            fire(false)
            val shot = ball.poloShot
            check(shot != null && ball.deltaMovement == Vec3(.0,.08,.42)) { "No pass $n: ${ball.deltaMovement}" }
            powered(true)
            check(press().consumesAction() && slot == 0 && ball.poloShot === shot && held.count == 1)
            test.runAfterDelay(45) {
                check(water == 0 && !firing && analog == 0 && goal.cycle.water == 0 && ball.poloShot == null) {
                    "$n cannon $water, goal ${goal.cycle.water}, at ${ball.position()}"
                }
                val lane = AABB.encapsulatingFullBlocks(root.offset(-2,-1,-1),root.offset(2,1,13))
                check(level.getEntitiesOfClass(BeachBallEntity::class.java,lane).single() === ball)
                check(ball.isAlive && ItemStack.matches(ball.ballStack,stack) && ball.deltaMovement.z < 0)
            }
        }
        test.runAfterDelay(46) { test.succeed() }
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "cannons",skyAccess = true)
    fun raisedShotsAndHatches(test: GameTestHelper) {
        for (n in 0..3) with(Lane(test,n)) {
            target()
            fill()
            powered(true)
            test.runAfterDelay(6) {
                check(!firing && ring == 0)
                fire(true)
                check(ring == 3) { "Cannon $n hit ring $ring" }
                powered(false)
                check(press().consumesAction() && slot == 1)
            }
            var paid = false
            for (t in 7L..23L) test.runAfterDelay(t) {
                if (water in 1 until capacity) {
                    check(signal == 0 && slot == 1 && firing) { "$n powered its own control wire" }
                    paid = true
                }
            }
            test.runAfterDelay(24) {
                check(paid)
                check(water == 0 && !firing && slot == 0 && ring == 0)
                level.removeBlock(test.absolutePos(mark),false)
                val hatch = test.place(mark,WorkKind.DRENCH_TANK,face=Direction.NORTH)
                check(hatch.fill(FluidStack(Fluids.WATER,1000),EXECUTE) == 1000)
                fill()
                powered(true)
                fire(true)
                check(hatch.cycle.phase == Phase.DUMP && hatch.cycle.water == 1000) { "Missed tank $n" }
            }
            test.runAfterDelay(50) {
                check(water == 0 && !firing)
                check(level.machine(test.absolutePos(mark))!!.cycle.water == 0)
            }
        }
        test.runAfterDelay(51) { test.succeed() }
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "cannons",skyAccess = true)
    fun blockedShots(test: GameTestHelper) {
        with(Lane(test,0)) {
            val ball = ball()
            check(host!!.install(mapOf(25 to MicroPartDef.COPPER_PIPE.word(MicroFace.S))))
            fill()
            fire(false)
            check(ball.poloShot == null && ball.deltaMovement == Vec3.ZERO)
        }
        with(Lane(test,1)) {
            val ball = ball()
            val visitor = test.makeMockPlayer(GameType.ADVENTURE).apply {
                setPos(Vec3.atBottomCenterOf(root.south(2).below()))
                remainingFireTicks = 120
            }
            check(level.addFreshEntity(visitor))
            try {
                fill()
                fire(false)
                check(ball.poloShot == null && visitor.deltaMovement == Vec3.ZERO && visitor.health == visitor.maxHealth)
                check(visitor.remainingFireTicks == 120)
            } finally { visitor.discard() }
        }
        with(Lane(test,2)) {
            target()
            fill()
            powered(true)
            for (i in 0..4) level.setBlockAndUpdate(root.south(3).above(i),Blocks.GLASS.defaultBlockState())
            fire(true)
            check(ring == 0)
        }
        with(Lane(test,3)) {
            target(Direction.SOUTH)
            fill()
            powered(true)
            fire(true)
            check(ring == 0)
        }
        test.runAfterDelay(18) { test.succeed() }
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "cannons",skyAccess = true)
    fun operatorControls(test: GameTestHelper) {
        for (n in 0..3) with(Lane(test,n)) {
            val hit = aim()
            fill()
            player.isShiftKeyDown = true
            press(hit)
            player.isShiftKeyDown = false
            player.setItemInHand(OFF_HAND,AllItems.WRENCH.asStack())
            press(hit)
            player.setItemInHand(MAIN_HAND,ItemStack(Items.STICK))
            player.setItemInHand(OFF_HAND,ItemStack(Items.STICK))
            press(hit)
            player.setItemInHand(MAIN_HAND,ItemStack.EMPTY)
            player.setItemInHand(OFF_HAND,ItemStack.EMPTY)
            check(!press(hit,FakePlayerFactory.getMinecraft(level)).consumesAction())
            check(!firing && water == capacity)
            val eye = player.position()
            player.setPos(Vec3.atBottomCenterOf(root.north(7)))
            check(press(hit) == InteractionResult.FAIL && !firing)
            player.setPos(eye)
            val screen = root.north(if (n < 2) 1 else 2).above()
            level.setBlockAndUpdate(screen,Blocks.GLASS.defaultBlockState())
            check(press(hit) == InteractionResult.FAIL && !firing && water == capacity)
            level.removeBlock(screen,false)
            fire(false)
        }
        test.succeed()
    }
}
