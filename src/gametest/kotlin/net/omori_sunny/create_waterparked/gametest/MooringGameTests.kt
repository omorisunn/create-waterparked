package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.Entity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.content.current.CurrentMotion
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.game.water.micro.MicroWaterWorld
import net.omori_sunny.create_waterparked.gametest.FixtureGameTests.place
import kotlin.math.abs

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object MooringGameTests {
    private val bank = BlockPos(12,3,4)

    private class Pool(val test: GameTestHelper, val span: Int, val reserve: Int = if (span == 0) 100 else 250*span*span) {
        val world = test.level
        val root = test.absolutePos(bank)
        val surface = Vec3.atBottomCenterOf(root).add(.0,Mooring.WATERLINE,.0)
        val distance = Mooring.distance(span,0)

        init {
            for (x in -10..10) for (z in 0..9) {
                val p = root.offset(x,-1,z)
                val wet = abs(x) < 10 && z in 1..8
                val flags = Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE
                world.setBlock(p.below(),Blocks.STONE.defaultBlockState(),flags)
                world.setBlock(p,(if (wet) Blocks.WATER else Blocks.STONE).defaultBlockState(),flags)
            }
        }

        val host = if (span != 0) null else {
            test.setBlock(bank,MicroRegistry.block.get())
            (world.getBlockEntity(root) as MicroWaterparkBlockEntity).also {
                check(it.install(mapOf(22 to MicroPartDef.MOORING_JET.word(MicroFace.S))))
                it.grid[22]!!.water = reserve
                MicroWaterWorld.wake(world,root)
            }
        }
        val work = if (span == 0) null else test.place(bank,WorkKind.MOORING_JET,WorkSize.entries[span-1],Direction.SOUTH).also {
            check(it.fill(FluidStack(Fluids.LAVA,reserve),EXECUTE) == 0)
            check(it.fill(FluidStack(Fluids.WATER,reserve),EXECUTE) == reserve)
        }
        val used get() = reserve - (work?.cycle?.water ?: host!!.grid[22]!!.water)

        fun river() {
            val pos = bank.south(distance).below().west(7)
            test.setBlock(pos,ModBlocks.BRASS_CURRENT_JET.get().defaultBlockState().setValue(HORIZONTAL_FACING,Direction.EAST))
            test.setBlock(pos.south(),AllBlocks.CREATIVE_MOTOR.get().defaultBlockState().setValue(FACING,Direction.NORTH))
            test.getBlockEntity<CreativeMotorBlockEntity>(pos.south()).generatedSpeed.setValue(32)
        }

        fun ball(x: Double = -1.6, speed: Double = .18) = BeachBallEntity(ModEntityTypes.BEACH_BALL,world).also {
            it.setPos(surface.add(x,-.375,distance.toDouble()))
            it.setDeltaMovement(speed,.0,.0)
            check(world.addFreshEntity(it))
        }

        fun boat(wide: Boolean = span > 1, lane: Int = 0, x: Double = if (lane == 0) -1.65 else 1.65,
                 speed: Double = if (lane == 0) .18 else -.18) =
            checkNotNull((if (wide) ModEntityTypes.INFLATABLE_BOAT_2X2 else ModEntityTypes.INFLATABLE_BOAT_1X2).create(world)).also {
                it.setPos(surface.add(x,-1.0/16,Mooring.distance(span,lane).toDouble()))
                it.yRot = if (speed >= 0) -90f else 90f
                it.setDeltaMovement(speed,.0,.0)
                check(world.addFreshEntity(it))
            }

        fun release() {
            val player = test.makeMockPlayer(GameType.ADVENTURE).apply {
                abilities.mayBuild = false
                setPos(Vec3.atBottomCenterOf(root.north(2)))
                setItemInHand(MAIN_HAND,ItemStack(Items.STICK))
            }
            val point = Vec3.atBottomCenterOf(root).add(.0,if (span == 0) .79 else .35,.0)
            val hit = world.clip(ClipContext(player.eyePosition,point,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player))
            check(hit.type == HitResult.Type.BLOCK)
            val state = world.getBlockState(hit.blockPos)
            val with = state.useItemOn(player.mainHandItem,world,player,MAIN_HAND,hit)
            val result = if (with == ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION)
                state.useWithoutItem(world,player,hit) else with.result()
            check(result.consumesAction()) { "Held a stick and left the other hand free, got $result" }
        }

        fun Entity.xOffset() = x-surface.x
        fun Entity.report() = "span $span, used $used, at ${position().subtract(surface)}, v=$deltaMovement"
        fun Entity.held() = check(used > 0 && abs(xOffset()) < .13 && abs(deltaMovement.x) < .025) { report() }

        fun run(entity: Entity, other: Entity? = null, fromCurrent: Boolean = false) {
            test.runAfterDelay(25) {
                entity.held()
                other?.held()
                if (host != null) check(abs(host.grid[22]!!.path.last().y/3-surface.y) < .001)
                if (other != null) check(work!!.ends.all { it < 0 }) { work.ends.contentToString() }
                // A boat starting at rest first waits for a current pulse and the berth's
                // position-dependent scan. Count paid ticks from the actual capture.
                val afterHold = if (fromCurrent) {
                    val paidTicks = used / Mooring.rate(span)
                    Mooring.dwell(span) + Mooring.RELEASE - paidTicks + CurrentMotion.PERIOD
                } else Mooring.dwell(span) + 1
                test.runAfterDelay(afterHold.toLong()) {
                    val charge = Mooring.charge(span)*(if (other == null) 1 else 2)
                    check(used == charge && (work?.signal ?: host!!.signal()) == 0) { entity.report() }
                    fun cleared() {
                        check(used == charge && entity.xOffset() > 1.85) { entity.report() }
                        if (other != null) check(other.xOffset() < -1.85) { other.report() }
                        test.succeed()
                    }
                    if (fromCurrent) {
                        // MooringJet.settle writes velocity after entity motion. On
                        // alternate pulse phases the last impulse has not moved
                        // the boat yet. Check departure now, then its run-out.
                        check(entity.xOffset() > .0 && entity.deltaMovement.x > .0) { entity.report() }
                        test.runAfterDelay(CurrentMotion.PERIOD.toLong()) { cleared() }
                    } else cleared()
                }
            }
        }
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "mooring",skyAccess = true)
    fun microBall(test: GameTestHelper) = with(Pool(test,0)) { run(ball()) }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "mooring",skyAccess = true)
    fun riverStop(test: GameTestHelper) = with(Pool(test,1)) {
        river()
        val hull = boat(x = -3.1,speed = .0)
        run(hull, fromCurrent = true)
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "mooring",skyAccess = true)
    fun familyStop(test: GameTestHelper) = with(Pool(test,2)) {
        val hull = boat()
        val guest = test.rollerDriver()
        guest.setPos(hull.position())
        check(guest.startRiding(hull,true))
        run(hull)
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "mooring",skyAccess = true)
    fun oppositeDepartures(test: GameTestHelper) = with(Pool(test,3)) {
        run(boat(),boat(lane = 1))
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "mooring",skyAccess = true)
    fun paddleWins(test: GameTestHelper) = with(Pool(test,1)) {
        val hull = boat()
        val guest = test.rollerDriver()
        var consumed = 0
        test.runAfterDelay(24) {
            hull.held()
            guest.setPos(hull.position())
            check(guest.startRiding(hull,true))
            guest.zza = 1f
            consumed = used
        }
        test.runAfterDelay(39) {
            check(used == consumed && hull.xOffset() > 1.2 && guest.vehicle === hull) { hull.report() }
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "mooring",skyAccess = true)
    fun turnWins(test: GameTestHelper) = with(Pool(test,2)) {
        val hull = boat()
        val guest = test.rollerDriver()
        guest.setPos(hull.position())
        check(guest.startRiding(hull,true))
        var consumed = 0
        val initial = hull.yRot
        test.runAfterDelay(22) {
            hull.held()
            guest.xxa = -1f
            consumed = used
        }
        test.runAfterDelay(35) {
            check(used == consumed && abs(hull.yRot-initial) > 8 && guest.vehicle === hull) { hull.report() }
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "mooring",skyAccess = true)
    fun changeBoat(test: GameTestHelper) = with(Pool(test,1)) {
        val hull = boat()
        val other = boat(x = 4.5,speed = .0)
        val guest = test.rollerDriver()
        guest.setPos(hull.position())
        check(guest.startRiding(hull,true))
        var consumed = 0
        test.runAfterDelay(22) {
            hull.held()
            guest.stopRiding()
            guest.setPos(other.position())
            check(guest.startRiding(other,true))
            consumed = used
        }
        test.runAfterDelay(50) {
            check(used == consumed && guest.vehicle === other && abs(other.xOffset()-4.5) < .02) { other.report() }
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "mooring",skyAccess = true)
    fun brokenChannel(test: GameTestHelper) = with(Pool(test,3)) {
        val hull = boat(lane = 1)
        var consumed = 0
        test.runAfterDelay(24) {
            hull.held()
            consumed = used
            // The upper stream can still pass over this dry strip.
            // Losing the continuous river must independently break the hold.
            test.setBlock(bank.south(3).below(),Blocks.STONE)
        }
        test.runAfterDelay(78) {
            check(used == consumed && abs(hull.xOffset()) < .25) { hull.report() }
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "mooring",skyAccess = true)
    fun microObstruction(test: GameTestHelper) = with(Pool(test,0)) {
        check(host!!.install(mapOf(25 to MicroPartDef.COPPER_PIPE.word(MicroFace.S))))
        val vessel = ball()
        test.runAfterDelay(21) {
            check(used == 0 && host.analog() == 15 && vessel.xOffset() > .35) { vessel.report() }
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "mooring",skyAccess = true)
    fun replaceMicroGrid(test: GameTestHelper) = with(Pool(test,0)) {
        val vessel = ball()
        test.runAfterDelay(21) {
            vessel.held()
            val jet = host!!.mooring(22)
            host.clearSilently()
            check(host.install(mapOf(22 to MicroPartDef.MOORING_JET.word(MicroFace.S))))
            check(host.mooring(22) !== jet)
            host.grid[22]!!.water = 39
            MicroWaterWorld.wake(world,root)
        }
        test.runAfterDelay(32) {
            val chamber = host!!.grid[22]!!
            check(chamber.water == 39 && chamber.flow == 0 && abs(vessel.xOffset()) < .25) { vessel.report() }
            // The old visit is gone. A fresh, fully funded berth now
            // catches the still ball without having to nudge it first.
            chamber.water = 40
            MicroWaterWorld.wake(world,root)
        }
        test.runAfterDelay(44) {
            check(host!!.grid[22]!!.water in 1..39 && abs(vessel.xOffset()) < .25) { vessel.report() }
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "mooring",skyAccess = true)
    fun tooWide(test: GameTestHelper) = with(Pool(test,1)) {
        val hull = boat(wide = true)
        test.runAfterDelay(28) {
            check(used == 0 && work!!.analog == 15 && work.ends.isEmpty()) { hull.report() }
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "mooring",skyAccess = true)
    fun shortSupply(test: GameTestHelper) = with(Pool(test,2,699)) {
        val hull = boat()
        test.runAfterDelay(28) {
            check(used == 0 && work!!.ends.isEmpty()) { hull.report() }
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "mooring",skyAccess = true)
    fun freePass(test: GameTestHelper) = with(Pool(test,1)) {
        test.setBlock(bank.north(),Blocks.REDSTONE_BLOCK)
        river()
        val hull = boat(x = -3.1,speed = .0)
        test.runAfterDelay(34) {
            check(used == 0 && hull.xOffset() > 1.2 && work!!.ends.isEmpty()) { hull.report() }
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "mooring",skyAccess = true)
    fun berthOnRefill(test: GameTestHelper) = with(Pool(test,1,249)) {
        val hull = boat(x = .45,speed = .0)
        val machine = checkNotNull(work)
        test.runAfterDelay(8) {
            check(machine.cycle.water == 249 && machine.ends.isEmpty()) { hull.report() }
            check(machine.fill(FluidStack(Fluids.WATER,1),EXECUTE) == 1)
        }
        test.runAfterDelay(30) {
            hull.held()
            release()
        }
        // Hold the hull inside the sensor through the early release. A
        // replenished chamber must wait for a genuine exit and return.
        for (tick in 31L..48L) test.runAfterDelay(tick) {
            hull.setPos(surface.add(.0,-1.0/16,distance.toDouble()))
            hull.deltaMovement = Vec3.ZERO
        }
        test.runAfterDelay(43) {
            check(machine.ends.isEmpty() && machine.cycle.water in 1..249) { hull.report() }
            check(machine.fill(FluidStack(Fluids.WATER,250),EXECUTE) > 0)
        }
        test.runAfterDelay(51) {
            check(machine.cycle.water == 250 && machine.ends.isEmpty()) { hull.report() }
            hull.setPos(surface.add(4.5,-1.0/16,distance.toDouble()))
        }
        test.runAfterDelay(56) { hull.setPos(surface.add(.0,-1.0/16,distance.toDouble())) }
        test.runAfterDelay(63) {
            check(machine.cycle.water in 1..249 && machine.ends.isNotEmpty()) { hull.report() }
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "mooring",skyAccess = true)
    fun chargedDualBerths(test: GameTestHelper) = with(Pool(test,3,2099)) {
        val first = boat(x = .0,speed = .0)
        val second = boat(lane = 1,x = .0,speed = .0)
        val machine = checkNotNull(work)
        test.runAfterDelay(12) {
            check(machine.ends.size == 2 && machine.ends[0] < 0 && machine.ends[1] == 0) { first.report() }
            check(machine.fill(FluidStack(Fluids.WATER,1),EXECUTE) == 1)
        }
        test.runAfterDelay(26) {
            check(machine.ends.size == 2 && machine.ends.all { it < 0 }) { second.report() }
        }
        test.runAfterDelay(90) {
            check(machine.cycle.water == 0 && machine.ends.isEmpty()) { second.report() }
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "mooring",skyAccess = true)
    fun fastBerth(test: GameTestHelper) = with(Pool(test,2)) {
        val hull = boat(x = -2.55,speed = .92)
        test.runAfterDelay(8) {
            check(used > 0 && abs(hull.xOffset()) < 1.1) { hull.report() }
        }
        test.runAfterDelay(27) {
            hull.held()
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "mooring",skyAccess = true)
    fun fastMicroBerth(test: GameTestHelper) = with(Pool(test,0)) {
        val vessel = ball(x = -2.45,speed = .89)
        test.runAfterDelay(8) { check(used > 0 && abs(vessel.xOffset()) < 1.1) { vessel.report() } }
        test.runAfterDelay(26) {
            vessel.held()
            test.succeed()
        }
    }

    private fun early(test: GameTestHelper, span: Int, signal: Boolean) = with(Pool(test,span)) {
        val vessel = if (span == 0) ball() else boat()
        test.runAfterDelay(21) {
            vessel.held()
            if (signal) test.setBlock(bank.north(2),Blocks.REDSTONE_BLOCK) else release()
        }
        test.runAfterDelay(39) {
            check(used in 1 until Mooring.charge(span) && vessel.xOffset() > 1.5) { vessel.report() }
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "mooring",skyAccess = true)
    fun redstone(test: GameTestHelper) = early(test,2,true)

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "mooring",skyAccess = true)
    fun adventure(test: GameTestHelper) = early(test,1,false)

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "mooring",skyAccess = true)
    fun microRelease(test: GameTestHelper) = early(test,0,false)
}
