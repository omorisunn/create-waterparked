package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.fluids.drain.ItemDrainBlockEntity
import com.simibubi.create.foundation.blockEntity.behaviour.fluid.SmartFluidTankBehaviour
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.park.ParkSplash
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.content.parkwork.WorkKind.*
import net.omori_sunny.create_waterparked.gametest.FixtureGameTests.place

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object FixtureIntakeGameTests {
    private val hatch = BlockPos(9,4,9)

    private fun GameTestHelper.drain(pos: BlockPos): BlockPos {
        setBlock(pos,AllBlocks.ITEM_DRAIN.get())
        return absolutePos(pos)
    }

    @JvmStatic
    @GameTest(template = "current_basin",batch = "fixture_intake")
    fun bucketFeedsHatchFromAbove(test: GameTestHelper) {
        val level = test.level
        val box = test.place(hatch,DRENCH_TANK)
        val receiver = test.place(hatch.below(3),RETURN_DRAIN)
        val inlet = test.drain(hatch.above())
        test.setBlock(hatch.south(2).below(),Blocks.STONE)
        val guest = test.makeMockPlayer(GameType.ADVENTURE).apply { abilities.mayBuild = false }
        fun shot() {
            val aim = Vec3.atCenterOf(inlet.below()).add(.0,1.25/16,.0)
            val hit = level.clip(ClipContext(aim.add(.0,.0,-3.0),aim,
                ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,guest))
            check(hit.type == HitResult.Type.BLOCK && hit.blockPos == inlet.below())
            ParkSplash.burst(level,guest,hit.location,hit)
        }
        for (t in 1L..94L) test.runAfterDelay(t) {
            when (t) {
                1L, 51L -> FixtureSupply.fill(test,inlet,inlet.south(2).below())
                23L, 73L -> {
                    check(box.analog == 15 && box.cycle.water == 1000 && box.signal == 0)
                    shot()
                    check(box.cycle.phase == Phase.DUMP)
                }
                28L, 78L -> check(box.signal == 15 && box.ends.all { it < 0 })
                44L, 94L -> {
                    shot()
                    check(box.cycle.water == 0 && box.signal == 0 && box.cycle.phase == Phase.FILL)
                    check(receiver.cycle.water == if (t == 44L) 1000 else 2000)
                }
            }
            val total = FixtureSupply.stored(level,inlet)+box.cycle.water+receiver.cycle.water
            check(total == if (t < 51) 1000 else 2000) { "Water at $t was $total mB" }
            if (t == 94L) test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin",batch = "fixture_intake")
    fun itemDrainProcessesItsOwnBucket(test: GameTestHelper) {
        val level = test.level
        val box = test.place(hatch,DRENCH_TANK)
        val inlet = test.drain(hatch.above())
        val items = checkNotNull(level.getCapability(Capabilities.ItemHandler.BLOCK,inlet,Direction.WEST))
        check(items.insertItem(0,ItemStack(Items.WATER_BUCKET),false).isEmpty)
        var empty = false
        for (t in 1L..60L) test.runAfterDelay(t) {
            if (!empty && items.getStackInSlot(0).`is`(Items.BUCKET)) {
                val bucket = items.extractItem(0,1,false)
                check(bucket.`is`(Items.BUCKET) && bucket.count == 1)
                empty = true
            }
            val total = box.cycle.water + FixtureSupply.stored(level,inlet)
            check(total == if (empty) 1000 else 0) { "Premature or duplicated water at $t" }
            if (t == 60L) {
                check(empty && box.cycle.water == 1000 && items.getStackInSlot(0).isEmpty)
                test.succeed()
            }
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin",batch = "fixture_intake")
    fun passiveDrainRejectsSidesAndOtherFluids(test: GameTestHelper) {
        val level = test.level
        data class Mount(
            val kind: WorkKind, val face: Direction, val fluid: FluidStack = FluidStack(Fluids.WATER,1000),
            val stored: Int = 0, val expected: Int = 0
        )
        val labelled = FluidStack(Fluids.WATER,1000).apply {
            set(DataComponents.CUSTOM_NAME,Component.literal("Pool sample"))
        }
        val setups = listOf(
            Mount(DRENCH_TANK,Direction.UP,FluidStack(Fluids.LAVA,1000)),
            Mount(DRENCH_TANK,Direction.UP,labelled),
            Mount(DRENCH_TANK,Direction.EAST), Mount(DRENCH_TANK,Direction.DOWN),
            Mount(SURF_PAD,Direction.UP), Mount(SURF_PAD,Direction.DOWN),
            Mount(TIMED_CURTAIN,Direction.UP,expected = 1000),
            Mount(DRENCH_TANK,Direction.UP,stored = 999,expected = 1),
            Mount(SPRAY_RING,Direction.UP,expected = 1000))
        val checks = setups.mapIndexed { i,setup ->
            val pos = BlockPos(3 + i%4*4,3,3 + i/4*5)
            val machine = test.place(pos,setup.kind)
            val inlet = test.drain(pos.relative(setup.face))
            val be = level.getBlockEntity(inlet) as ItemDrainBlockEntity
            val tank = be.getBehaviour(SmartFluidTankBehaviour.TYPE).primaryHandler
            tank.setFluid(setup.fluid.copy())
            check(machine.cycle.fill(setup.stored,true) == setup.stored)
            val verify = {
                check(tank.fluidAmount == 1000-setup.expected &&
                    machine.cycle.water == setup.stored+setup.expected) {
                    "$setup now holds ${machine.cycle.water} mB and left ${tank.fluidAmount} mB"
                }
                if (setup.expected == 0) check(FluidStack.matches(tank.fluid,setup.fluid))
            }
            verify
        }
        test.runAfterDelay(28) {
            checks.forEach { it() }
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin",batch = "fixture_intake")
    fun handFedShowerStopsWhenDry(test: GameTestHelper) {
        val shower = test.place(hatch,SHOWERHEAD)
        val receiver = test.place(hatch.below(3),RETURN_DRAIN)
        val inlet = test.drain(hatch.above())
        test.setBlock(hatch.south(2).below(),Blocks.STONE)
        test.runAfterDelay(2) { FixtureSupply.fill(test,inlet,inlet.south(2).below()) }
        for (t in 3L..65L) test.runAfterDelay(t) {
            check(FixtureSupply.stored(test.level,inlet)+shower.cycle.water+receiver.cycle.water == 1000)
            if (t == 15L) check(shower.ends.size == 5 && shower.ends.all { it < 0 })
            if (t == 65L) {
                check(receiver.cycle.water == 1000 && shower.ends.isEmpty())
                test.succeed()
            }
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test",batch = "fixture_intake")
    fun unloadedIntakeStaysUnloaded(test: GameTestHelper) {
        val level = test.level
        val centre = test.absolutePos(BlockPos(2,2,2))
        val z = centre.z shr 4
        val x = (centre.x shr 4 until (centre.x shr 4)+256).first { !level.chunkSource.hasChunk(it,z) }
        val base = BlockPos(x shl 4,centre.y,centre.z)
        check(level.passiveContainer(base,Direction.UP) == null && !level.chunkSource.hasChunk(x,z))
        test.succeed()
    }
}
