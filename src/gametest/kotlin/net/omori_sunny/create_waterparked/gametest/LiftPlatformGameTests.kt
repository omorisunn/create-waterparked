package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.entity.EntityType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.game.water.micro.MicroWaterWorld
import net.omori_sunny.create_waterparked.gametest.FixtureGameTests.place
import kotlin.math.abs

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object LiftPlatformGameTests {
    private val origin = BlockPos(9,2,9)

    private fun GameTestHelper.rider(foot: Vec3) = checkNotNull(EntityType.ARMOR_STAND.create(level)).also {
        it.setPos(foot)
        check(level.addFreshEntity(it))
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "floats", skyAccess = true)
    fun drainEachFloatSize(test: GameTestHelper) {
        val level = test.level
        val checks = WorkSize.entries.map { size ->
            val pos = origin.east(5*(size.span-2))
            val root = test.absolutePos(pos)
            val face = listOf(Direction.SOUTH,Direction.EAST,Direction.NORTH)[size.ordinal]
            val deck = test.place(pos,WorkKind.LIFT_PLATFORM,size,face)
            val next = pos.relative(face,size.span/2+1)
            val drain = test.place(next,WorkKind.RETURN_DRAIN)
            // A Jumbo releases 4500 mB. The medium drain can hold only 4000.
            test.setBlock(next.below(),AllBlocks.FLUID_TANK.get())
            val tank = level.getBlockEntity(test.absolutePos(next.below())) as FluidTankBlockEntity
            val port = checkNotNull(level.getCapability(Capabilities.FluidHandler.BLOCK,root,Direction.DOWN))
            val charge = deck.cycle.capacity
            val short = charge-1
            check(port.fill(FluidStack(Fluids.WATER,short),FluidAction.EXECUTE) == short)
            var high = 0
            var spraying = 0
            fun checkTick(t: Int) {
                val cycle = deck.cycle
                if (t == 5) check(port.fill(FluidStack(Fluids.WATER,20),FluidAction.EXECUTE) == 1)
                val received = drain.cycle.water + tank.tankInventory.fluidAmount
                fun detail() = "$size at $t, lift=${cycle.lift}, water=${cycle.water}, received=$received"
                check(cycle.water+received == (if (t < 5) short else charge)) { detail() }
                if (t <= 5) check(cycle.lift == 0 && received == 0) { detail() }
                for (cell in deck.spec.cells) {
                    val p = root.plusCell(cell)
                    val top = level.getBlockState(p).getCollisionShape(level,p).max(Direction.Axis.Y)
                    check(abs(top - (6+cycle.lift)/16.0) < 1e-6) { "$p physical top=$top, ${detail()}" }
                }
                if (cycle.lift == 10) {
                    high++
                    check(deck.analog == 15 && deck.signal == 0) { detail() }
                }
                if (deck.signal == 15) {
                    spraying++
                    check(deck.ends.single() < 0 && 10*cycle.water == cycle.lift*charge) { detail() }
                }
                if (t == 65) check(high >= 20 && spraying == 10 && cycle.lift == 0 && received == charge) {
                    "High $high ticks, sprayed $spraying ticks, ${detail()}"
                }
            }
            ::checkTick
        }
        fun sample(t: Int) {
            for (observe in checks) observe(t)
            if (t < 65) test.runAfterDelay(1) { sample(t+1) } else test.succeed()
        }
        test.runAfterDelay(1) { sample(1) }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "floats", skyAccess = true)
    fun floatChecksAllRidersBeforeMoving(test: GameTestHelper) {
        val world = test.level
        val root = test.absolutePos(origin)
        val deck = test.place(origin,WorkKind.LIFT_PLATFORM,WorkSize.LARGE)
        val drain = test.place(origin.north(2),WorkKind.RETURN_DRAIN)
        val foot = Vec3.atBottomCenterOf(root).add(.0,.375,.0)
        val stand = test.rider(foot.add(-.55,.0,-.55))
        val cow = checkNotNull(EntityType.COW.create(world)).apply {
            isNoAi = true
            setPos(foot.add(.82,.0,.82))
            check(world.addFreshEntity(this))
        }
        // Only the second rider's overhanging corner would hit this ceiling.
        val roof = origin.offset(1,2,1)
        test.setBlock(roof,Blocks.STONE)
        check(world.noCollision(cow,cow.boundingBox.deflate(1e-6)))
        val cycle = deck.cycle
        check(deck.fill(FluidStack(Fluids.WATER,2000),FluidAction.EXECUTE) == 2000)
        fun checkStand(y: Double) {
            check(abs(stand.y-y) < 1e-6 && abs(stand.x-foot.x+.55) < 1e-6 &&
                abs(stand.z-foot.z+.55) < 1e-6 && stand.deltaMovement.y <= .001) {
                "Expected feet at $y, found ${stand.position()} velocity ${stand.deltaMovement}"
            }
        }
        fun sample(t: Int) {
            check(cycle.water+drain.cycle.water == 2000)
            if (t <= 8) {
                check(cycle.lift == 0 && cycle.water == 2000 && abs(cow.y-foot.y) < 1e-6)
                checkStand(foot.y)
                if (t == 8) test.setBlock(roof,Blocks.AIR)
            }
            if (t in 9..35) {
                val y = foot.y+cycle.lift/16.0
                checkStand(y)
                check(abs(cow.y-y) < 1e-6) { "The rider on the corner was left behind at ${cow.position()}" }
                if (t >= 21) check(cycle.lift == 10)
            }
            if (t == 65) {
                check(cycle.lift == 0 && drain.cycle.water == 2000)
                checkStand(foot.y)
                cow.discard()
                stand.discard()
                test.succeed()
            } else test.runAfterDelay(1) { sample(t+1) }
        }
        test.runAfterDelay(1) { sample(1) }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "floats", skyAccess = true, timeoutTicks = 190)
    fun singleBlockFloatLoop(test: GameTestHelper) {
        val world = test.level
        val root = test.absolutePos(origin)
        test.setBlock(origin,MicroRegistry.block.get())
        val host = world.getBlockEntity(root) as MicroWaterparkBlockEntity
        check(host.install(buildMap {
            put(25,MicroPartDef.LIFT_PLATFORM.word(MicroFace.N))
            put(16,MicroPartDef.BRASS_PUMP.word(MicroFace.U))
            put(13,MicroPartDef.RETURN_DRAIN.word(MicroFace.E))
            for (i in intArrayOf(14,5,8,7)) put(i,MicroPartDef.COPPER_PIPE.word(MicroFace.D))
        }))
        val plate = checkNotNull(host.grid[25])
        val rest = Vec3.atLowerCornerOf(root).add(.5,2.0/3+.125,5.0/6)
        val stand = test.rider(rest)
        val hit = Vec3.atLowerCornerOf(root).add(.5,2.0/3,.5)
        check(MicroWaterWorld.offerExternalSplash(world,BlockHitResult(hit,Direction.UP,root,false),125) == 125)
        var max = 0
        fun sample(t: Int) {
            val actual = host.collisionShape().max(Direction.Axis.Y)
            val expected = 2.0/3+(6+plate.lift)/48.0
            fun info() = "Tick $t, lift=${plate.lift}, physical=$actual, expected=$expected, paid=${plate.throughput}"
            check(abs(actual-expected) < 1e-6 && host.grid.water().sum() == 125 && plate.spilled == 0L) { info() }
            if (t == 6) {
                check(host.grid[13]?.water == 125 && host.grid[16]?.power == 0)
                test.setBlock(origin.north(),Blocks.REDSTONE_BLOCK)
            }
            if (plate.lift == 10) {
                max++
                check(abs(stand.y-root.y-1) < 1e-6 && host.analog() == 15) { info() }
            }
            if (t == 168) {
                check(max >= 40 && plate.throughput >= 250) { info() }
                stand.discard()
                test.succeed()
            } else test.runAfterDelay(1) { sample(t+1) }
        }
        test.runAfterDelay(1) { sample(1) }
    }
}
