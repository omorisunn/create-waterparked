package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.current.CurrentFlow
import net.omori_sunny.create_waterparked.content.current.CurrentMotion
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.game.water.micro.MicroWaterWorld
import net.omori_sunny.create_waterparked.gametest.FixtureGameTests.place
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object WhirlpoolGameTests {
    private val centre = BlockPos(9,3,9)

    private class Pool(val test: GameTestHelper, span: Int) {
        val world = test.level
        val root = test.absolutePos(centre)
        val water = Vec3.atBottomCenterOf(root.below()).add(.0,(8f/9f).toDouble(),.0)
        val lane = CurrentMotion.Orbit.entries[span]
        init {
            val radius = span+4
            for (x in -radius..radius) for (z in -radius..radius) {
                val p = root.offset(x,-1,z)
                val pool = abs(x) < radius && abs(z) < radius && (x != 0 || z != 0)
                val flags = Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE
                world.setBlock(p.below(),Blocks.STONE.defaultBlockState(),flags)
                world.setBlock(p,(if (pool) Blocks.WATER else Blocks.STONE).defaultBlockState(),flags)
                world.setBlock(p.above(),Blocks.AIR.defaultBlockState(),flags)
            }
        }

        fun ball(dx: Double = lane.radius, dz: Double = .0) = BeachBallEntity(ModEntityTypes.BEACH_BALL,world).also {
            it.setPos(water.add(dx,-.375,dz))
            check(world.addFreshEntity(it))
        }

        /** Measure the real orbit, including collisions, fluid drag and the
         * reversal interval. Do not replace the entity's movement in this test. */
        fun lap(entity: Entity, flip: Int, reverse: () -> Unit, result: () -> Unit) {
            var dx = entity.x-water.x
            var dz = entity.z-water.z
            var turn = .0
            fun sample(t: Int) {
                val x = entity.x-water.x
                val z = entity.z-water.z
                turn += atan2(dx*z-dz*x,dx*x+dz*z)
                dx = x
                dz = z
                fun report() = "${lane.name} t=$t, angle=$turn, radius=${hypot(x,z)}, depth=${water.y-entity.y}, v=${entity.deltaMovement}"
                check(entity.isAlive && abs(hypot(x,z)-lane.radius) < .22) { report() }
                check(water.y-entity.y in -.025..0.47) { report() }
                if (t == flip) {
                    check(turn > 2*PI) { "Missing clockwise lap. "+report() }
                    turn = .0
                    reverse()
                }
                if (t == flip+50) {
                    check(turn < -1.45) { "No counterclockwise turn. "+report() }
                    result()
                    test.succeed()
                } else test.runAfterDelay(1) { sample(t+1) }
            }
            test.runAfterDelay(1) { sample(1) }
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin",batch = "whirlpool",timeoutTicks = 230,skyAccess = true)
    fun microBall(test: GameTestHelper) = with(Pool(test,0)) {
        test.setBlock(centre,MicroRegistry.block.get())
        val host = world.getBlockEntity(root) as MicroWaterparkBlockEntity
        check(host.install(mapOf(13 to MicroPartDef.WHIRLPOOL_JET.word(MicroFace.E))))
        val cell = checkNotNull(host.grid[13])
        val site = host.whirlpool(13)
        cell.water = cell.part.capacity
        MicroWaterWorld.wake(world,root)
        val ball = ball()
        fun checkFlow(reverse: Boolean) {
            check(site === host.whirlpool(13))
            check(host.signal() == 0 && cell.flow == 1 && cell.power > 0 == reverse)
            check(abs(cell.path.last().y/3-water.y) < .001)
            check(cell.spilled == cell.throughput && cell.water+cell.spilled == 100L)
            check((cell.path.last().z < cell.path.first().z) == reverse)
        }
        lap(ball,126,{
            checkFlow(false)
            test.setBlock(centre.above(),Blocks.REDSTONE_BLOCK)
        }) { checkFlow(true) }
    }

    @JvmStatic
    @GameTest(template = "current_basin",batch = "whirlpool",skyAccess = true)
    fun microSpokes(test: GameTestHelper) = with(Pool(test,0)) {
        test.setBlock(centre,MicroRegistry.block.get())
        val host = world.getBlockEntity(root) as MicroWaterparkBlockEntity
        val part = MicroPartDef.WHIRLPOOL_JET.word(MicroFace.E)
        check(host.install(mapOf(12 to part,14 to part)))
        val west = host.whirlpool(12)
        val east = host.whirlpool(14)
        // The same offset reaches a different column from each local origin.
        check(!west.connected(world,.7,.0) && east.connected(world,.7,.0))
        test.setBlock(centre.east(),Blocks.GLASS)
        check(!east.connected(world,.7,.0))
        test.setBlock(centre.east(),Blocks.AIR)
        check(east.connected(world,.7,.0))
        host.clearSilently()
        check(host.install(mapOf(14 to part)) && host.whirlpool(14) !== east)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin",batch = "whirlpool",timeoutTicks = 270,skyAccess = true)
    fun mediumBall(test: GameTestHelper) = full(test,WorkSize.MEDIUM,Direction.SOUTH)

    @JvmStatic
    @GameTest(template = "current_basin",batch = "whirlpool",timeoutTicks = 270,skyAccess = true)
    fun narrowBoat(test: GameTestHelper) = full(test,WorkSize.LARGE,Direction.WEST)

    @JvmStatic
    @GameTest(template = "current_basin",batch = "whirlpool",timeoutTicks = 270,skyAccess = true)
    fun familyBoat(test: GameTestHelper) = full(test,WorkSize.JUMBO,Direction.NORTH)

    private fun full(test: GameTestHelper, size: WorkSize, face: Direction) = with(Pool(test,size.span)) {
        val jet = test.place(centre,WorkKind.WHIRLPOOL_JET,size,face)
        val device = checkNotNull(jet.whirlpool)
        val total = jet.cycle.capacity
        check(jet.fill(FluidStack(Fluids.LAVA,total),EXECUTE) == 0)
        check(jet.fill(FluidStack(Fluids.WATER,total),EXECUTE) == total)
        val traveller = when (size) {
            WorkSize.MEDIUM -> ball()
            else -> {
                val type = if (size == WorkSize.LARGE) ModEntityTypes.INFLATABLE_BOAT_1X2 else ModEntityTypes.INFLATABLE_BOAT_2X2
                val hull = checkNotNull(type.create(world))
                hull.setPos(water.add(lane.radius,-1.0/16,.0))
                check(world.addFreshEntity(hull))
                val guest = test.makeMockPlayer(GameType.ADVENTURE)
                guest.setPos(hull.position())
                check(guest.startRiding(hull) && !CurrentFlow.eligible(guest))
                for (input in listOf(-1f,1f)) {
                    guest.zza = input
                    check(!device.carries(hull))
                }
                guest.zza = 0f
                hull
            }
        }
        check(device.carries(traveller))
        var start = 0
        val flip = if (size == WorkSize.MEDIUM) 140 else 188
        lap(traveller,flip,{
            if (size != WorkSize.MEDIUM) check(traveller.isVehicle)
            check(jet.signal == 0 && jet.ends[0] < 0 && jet.ends[1] == 0)
            start = jet.cycle.water
            check(abs(total-start-flip*jet.spec.rate) <= jet.spec.rate)
            test.setBlock(centre.above(),Blocks.REDSTONE_BLOCK)
        }) {
            check(jet.signal == 0 && jet.ends[0] == 0 && jet.ends[1] < 0)
            check(start-jet.cycle.water == 50*jet.spec.rate)
            traveller.firstPassenger?.stopRiding()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin",batch = "whirlpool",skyAccess = true)
    fun sourceAndClearance(test: GameTestHelper) = with(Pool(test,1)) {
        val jet = test.place(centre,WorkKind.WHIRLPOOL_JET)
        val device = checkNotNull(jet.whirlpool)
        val guest = test.makeMockPlayer(GameType.ADVENTURE).apply {
            setPos(water.add(lane.radius,-.7,.0))
            baseTick()
        }
        check(guest.isInWater && !device.carries(guest))
        guest.setItemSlot(EquipmentSlot.CHEST,ItemStack(ModItems.STRIPED_SWIM_RING))
        check(device.carries(guest) && !CurrentFlow.eligible(guest)) // Only the steering client pushes.
        check(!WhirlpoolJet(root,0,13).carries(guest))
        guest.isShiftKeyDown = true
        check(!device.carries(guest))
        val wide = checkNotNull(ModEntityTypes.INFLATABLE_BOAT_2X2.create(world))
        check(!device.carries(wide) && !WhirlpoolJet(root,2).carries(wide))
        check(!device.carries(checkNotNull(ModEntityTypes.INFLATABLE_BOAT_1X2.create(world))))
        val drop = centre.east(2).below()
        val drain = test.place(drop,WorkKind.RETURN_DRAIN)
        val ball = ball(.0,-lane.radius)
        val start = ball.position()
        check(jet.fill(FluidStack(Fluids.WATER,4),EXECUTE) == 4)
        test.runAfterDelay(6) {
            check(jet.ends.isEmpty() && jet.cycle.water == 4)
            check(jet.fill(FluidStack(Fluids.WATER,296),EXECUTE) == 296)
        }
        test.runAfterDelay(16) {
            check(ball.position() == start)
            check(drain.cycle.water > 0 && drain.cycle.water+jet.cycle.water == 300)
            test.setBlock(drop,Blocks.WATER)
            test.setBlock(centre.east(),Blocks.GLASS)
        }
        test.runAfterDelay(25) {
            check(ball.position() == start)
            test.setBlock(centre.east(),Blocks.AIR)
            test.setBlock(centre.north().below(),Blocks.GLASS)
            check(!device.connected(world,.0,-lane.radius) && !device.connected(world,1.5,-1.5))
            check(device.connected(world,-1.5,1.5) && !device.connected(world,Double.NaN,.0))
        }
        test.runAfterDelay(36) {
            check(ball.position() == start)
            test.setBlock(centre.north().below(),Blocks.WATER)
        }
        test.runAfterDelay(48) {
            check(ball.x > start.x+.2 && ball.deltaMovement.x > .0)
            test.succeed()
        }
    }
}
