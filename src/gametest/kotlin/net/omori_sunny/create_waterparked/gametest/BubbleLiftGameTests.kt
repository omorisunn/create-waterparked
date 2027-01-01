package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS
import net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.game.water.micro.MicroWaterWorld
import net.omori_sunny.create_waterparked.gametest.FixtureGameTests.place
import net.omori_sunny.create_waterparked.gametest.SweeperGameTests.guest

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object BubbleLiftGameTests {
    private val centre = BlockPos(9,1,9)
    private val kind = WorkKind.BUBBLE_LIFT
    private val face = Direction.EAST

    private class Pool(val test: GameTestHelper, val depth: Int) {
        val world = test.level
        val root = test.absolutePos(centre)
        val foot = Vec3.atBottomCenterOf(root.above())
        val water = Blocks.WATER.defaultBlockState()

        init {
            for (x in -4..4) for (z in -4..4) for (y in 0..depth) {
                val floor = x == 4 || z == 4 || x == -4 || z == -4 || y == 0
                set(root.offset(x,y,z),if (floor) Blocks.STONE.defaultBlockState() else water)
            }
        }

        fun set(p: BlockPos, state: BlockState) {
            world.setBlock(p,state,Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE)
        }

        fun ball(bottom: Boolean) = BeachBallEntity(ModEntityTypes.BEACH_BALL,world).also {
            it.setPos(if (bottom) foot else foot.add(.0,depth-1.0/9-.375,.0))
            check(world.addFreshEntity(it))
        }

        fun mount(size: WorkSize): ParkworkMachine {
            // The large frames displace water, never the existing stone floor.
            if (size != WorkSize.MEDIUM)
                for (x in -1..1) for (z in -1..1) set(root.offset(x,0,z),water)
            return test.place(centre,kind,size,face)
        }

        fun micro(): MicroWaterparkBlockEntity {
            test.setBlock(centre,MicroRegistry.block.get())
            val host = world.getBlockEntity(root) as MicroWaterparkBlockEntity
            check(host.install(mapOf(22 to MicroPartDef.BUBBLE_LIFT.word(MicroFace.E))))
            return host
        }

        fun drive(span: Int, cog: Boolean = false): CreativeMotorBlockEntity {
            val input = centre.north(BubbleDrive.side(span))
            val motor = if (cog) input.below() else input.north()
            val facing = if (cog) Direction.UP else Direction.SOUTH
            test.setBlock(input,if (cog) AllBlocks.COGWHEEL.getDefaultState().setValue(AXIS,Direction.Axis.Y)
                else AllBlocks.SHAFT.getDefaultState().setValue(AXIS,Direction.Axis.Z))
            test.setBlock(motor,AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(FACING,facing))
            val drive = test.getBlockEntity<CreativeMotorBlockEntity>(motor)
            drive.generatedSpeed.setValue(if (cog) -32 else 32)
            drive.updateGeneratedRotation()
            check(BubbleDrive.read(world,root,span) == 32f) { "Drive failed to reach span=$span, cog=$cog" }
            return drive
        }

        fun protectedStates() = listOf(
            Blocks.SEAGRASS.defaultBlockState(),Blocks.KELP_PLANT.defaultBlockState(),
            Blocks.BUBBLE_COLUMN.defaultBlockState(),Blocks.OAK_SLAB.defaultBlockState().setValue(WATERLOGGED,true),
            Blocks.WATER.defaultBlockState().setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL,3)
        )
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "bubbles",skyAccess = true)
    fun diffuserPlacement(test: GameTestHelper) = with(Pool(test,4)) {
        val builder = test.makeMockPlayer(GameType.SURVIVAL)
        builder.yRot = 90f
        builder.setPos(foot.add(3.0,.0,.0))
        val spec = WorkSpec(kind,WorkSize.LARGE)
        fun place(valid: Boolean) {
            val stack = ItemStack(ParkworkRegistry.itemsBySpec.getValue(spec).get())
            builder.setItemInHand(MAIN_HAND,stack)
            val hit = BlockHitResult(Vec3.atBottomCenterOf(root),Direction.UP,root.below(),false)
            stack.item.useOn(UseOnContext(builder,MAIN_HAND,hit))
            check(stack.isEmpty == valid && (world.machine(root) != null) == valid)
        }
        set(root.below(),Blocks.STONE.defaultBlockState())
        for (x in -1..1) for (z in -1..1) set(root.offset(x,0,z),water)
        val side = root.east()
        for (state in protectedStates()+Blocks.SHORT_GRASS.defaultBlockState()) for (pos in listOf(side,root)) {
            set(pos,state)
            place(false)
            check(world.getBlockState(pos) == state) { "Cleared $state at $pos" }
            set(pos,water)
        }
        place(true)
        val machine = checkNotNull(world.machine(root))
        check(machine.facing == face && machine.port == Direction.DOWN)
        check(machine.fill(FluidStack(Fluids.LAVA,1000),EXECUTE) == 0)
        check(machine.cycle.water == 0 && world.getBlockState(root.above()) == water)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "bubbles",skyAccess = true)
    fun openDiverShaft(test: GameTestHelper) = with(Pool(test,1)) {
        val machine = mount(WorkSize.MEDIUM)
        val cycle = machine.cycle
        val rate = cycle.spec.rate
        fun pulse() = FixtureFlow.discharge(world,root,face,cycle,machine.bubble)
        check(machine.fill(FluidStack(Fluids.WATER,rate*8),EXECUTE) == rate*8)
        check(pulse() == null && cycle.water == rate*8) // stored water, no power
        test.setBlock(centre.north(),AllBlocks.COGWHEEL.getDefaultState().setValue(AXIS,Direction.Axis.Y))
        check(pulse() == null && cycle.water == rate*8) // idle wheel
        val motor = drive(1,cog = true)
        for (obstacle in protectedStates()+Blocks.GLASS.defaultBlockState()) {
            set(root.above(),obstacle)
            check(pulse() == null && cycle.water == rate*8 && world.getBlockState(root.above()) == obstacle)
        }
        set(root.above(),water)
        // A glass roof immediately above the surface cannot stop an empty, paid current.
        set(root.above(2),Blocks.GLASS.defaultBlockState())
        check(checkNotNull(pulse())[0] < 0 && cycle.water == rate*7)
        set(root.above(2),Blocks.AIR.defaultBlockState())
        test.guest { diver ->
            diver.setPos(foot)
            diver.baseTick()
            diver.deltaMovement = Vec3.ZERO
            check(diver.isInWater && diver.eyeY > foot.y+1)
            diver.isShiftKeyDown = true
            check(pulse() != null && diver.deltaMovement == Vec3.ZERO)
            diver.isShiftKeyDown = false
            diver.abilities.flying = true
            check(pulse() != null && diver.deltaMovement == Vec3.ZERO)
            diver.abilities.flying = false
            check(checkNotNull(pulse())[0] < 0 && diver.deltaMovement.y == BubbleRise.speed(1))
            motor.generatedSpeed.setValue(32)
            motor.updateGeneratedRotation()
            check(checkNotNull(pulse())[1] < 0 && diver.deltaMovement.y == BubbleRise.speed(1))
            set(root.west(),Blocks.REDSTONE_BLOCK.defaultBlockState())
            check(checkNotNull(pulse())[0] < 0 && cycle.water == rate*2)
            test.setBlock(centre.north().below(),Blocks.STONE)
            check(pulse() == null && cycle.water == rate*2)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "bubbles",skyAccess = true)
    fun sharedDiverCharge(test: GameTestHelper) = with(Pool(test,6)) {
        val machine = mount(WorkSize.LARGE)
        val cycle = machine.cycle
        val rate = cycle.spec.rate
        drive(2)
        fun pulse() = FixtureFlow.discharge(world,root,face,cycle,machine.bubble)
        cycle.fill(rate-1,true)
        check(pulse() == null && cycle.water == rate-1)
        cycle.fill(2*rate+1,true)
        test.guest { a ->
            test.guest { b ->
                a.setPos(foot.add(-.5,.0,.0))
                b.setPos(foot.add(.5,.0,.0))
                for (guest in listOf(a,b)) {
                    guest.baseTick()
                    guest.deltaMovement = Vec3.ZERO
                    check(guest.isInWater)
                }
                check(pulse() != null && cycle.water == 2*rate)
                check(a.deltaMovement.y == BubbleRise.speed(2) && a.deltaMovement == b.deltaMovement) {
                    "Diver motion ${a.deltaMovement} and ${b.deltaMovement}"
                }
                a.isShiftKeyDown = true
                b.deltaMovement = Vec3.ZERO
                val side = root.east().above(5)
                set(side,Blocks.GLASS.defaultBlockState())
                check(pulse() != null && b.deltaMovement == Vec3.ZERO) { "Lift reached through a blocked column" }
                set(side,water)
                check(pulse() != null && b.deltaMovement.y == BubbleRise.speed(2))
                check(cycle.water == 0 && pulse() == null)
            }
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "bubbles",skyAccess = true,timeoutTicks = 160)
    fun microBallExit(test: GameTestHelper) = with(Pool(test,3)) {
        val host = micro()
        val cell = checkNotNull(host.grid[22])
        cell.water = 100
        MicroWaterWorld.wake(world,root)
        lateinit var returning: BeachBallEntity
        test.runAfterDelay(8) {
            check(cell.water == 100 && cell.flow == 0)
            drive(0,cog = true)
        }
        test.runAfterDelay(18) {
            check(cell.flow == 2 && cell.water in 84..98 && cell.path.isNotEmpty())
            test.setBlock(centre.west(),Blocks.REDSTONE_BLOCK)
            returning = ball(true)
        }
        test.runAfterDelay(84) {
            check(returning.x < foot.x-.45) { "Micro lift did not return the ball: ${returning.position()}" }
            check(cell.flow == 2 && cell.power > 0 && host.signal() == 0)
            check(cell.water+cell.spilled == 100L && cell.spilled == cell.throughput)
            test.setBlock(centre.north(),Blocks.STONE)
        }
        test.runAfterDelay(90) {
            check(cell.flow == 0 && cell.path.isEmpty() && cell.water > 0)
            check(cell.water+cell.spilled == 100L && cell.spilled == cell.throughput)
            for (h in 1..depth) check(world.getBlockState(root.above(h)) == water)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "bubbles",skyAccess = true,timeoutTicks = 160)
    fun jumboBallExit(test: GameTestHelper) = with(Pool(test,7)) {
        val machine = mount(WorkSize.JUMBO)
        drive(3)
        check(machine.fill(FluidStack(Fluids.WATER,2400),EXECUTE) == 2400)
        lateinit var returning: BeachBallEntity
        var reach = .0
        test.runAfterDelay(10) {
            check(machine.cycle.water < 2400 && machine.ends[0] < 0) { "Empty lift did not start" }
            returning = ball(true)
        }
        for (t in 11L..120) test.runAfterDelay(t) {
            reach = maxOf(reach,returning.x-foot.x)
            val ends = machine.ends
            if (ends.isNotEmpty()) check(ends.size == 2 && ends[0] < 0 && ends[1] == 0)
            if (t == 18L) {
                check(returning.y > foot.y+1.1 && machine.cycle.water < 2400) {
                    "Ball at ${returning.position().subtract(foot)} after 8 ticks, remaining ${machine.cycle.water}"
                }
            }
        }
        test.runAfterDelay(122) {
            check(reach > 1.5 && returning.y > foot.y+6) {
                "Ball at ${returning.position().subtract(foot)}, reach $reach, remaining ${machine.cycle.water}"
            }
            check(machine.cycle.water == 0 && machine.ends.isEmpty()) { "Dry lift failed to stop" }
            test.succeed()
        }
    }
}
