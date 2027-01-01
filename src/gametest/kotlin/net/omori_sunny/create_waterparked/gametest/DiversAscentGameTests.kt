package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.MoverType
import net.minecraft.world.entity.Pose
import net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT
import net.minecraft.world.level.block.state.properties.BlockStateProperties.TRIGGERED
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.micro.MicroWaterparkBlockEntity
import net.omori_sunny.create_waterparked.content.parkwork.BubbleDrive
import net.omori_sunny.create_waterparked.content.parkwork.BubbleRise
import net.omori_sunny.create_waterparked.content.parkwork.machine
import net.omori_sunny.create_waterparked.content.pool.HoopFrame
import net.omori_sunny.create_waterparked.gametest.FixturePrintGameTests.build
import net.omori_sunny.create_waterparked.gametest.SweeperGameTests.registerGuest
import kotlin.math.abs

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object DiversAscentGameTests {
    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "divers_ascent",skyAccess = true,timeoutTicks = 260)
    fun printDiversAscent(test: GameTestHelper) {
        val level = test.level
        fun at(x: Int,y: Int,z: Int) = test.absolutePos(BlockPos(x,y+1,z))
        test.build("divers_ascent.nbt",396,133)
        val root = at(11,2,4)
        val hoop = at(5,3,4)
        val drain = at(11,1,1)
        val lane = (2..4).map { (level.getBlockEntity(at(11,1,it)) as MicroWaterparkBlockEntity).grid }
        val pump = checkNotNull(lane.first()[13])
        val lift = checkNotNull(level.machine(root))
        val cycle = lift.cycle
        val start = Vec3.atBottomCenterOf(at(4,4,4)).add(.0,.2,.0)
        val surface = root.y+5-1.0/9
        fun total() = FixtureSupply.stored(level,drain)+lane.sumOf { it.water().sum() }+cycle.water
        check(total() == 0 && lift.facing == Direction.EAST)
        check(HoopFrame.complete(level,hoop,Direction.EAST,wet = true))
        for (x in 3..13) for (z in 3..5) {
            for (y in 3..6) check(level.getFluidState(at(x,y,z)).isSource)
        }
        var diver: ServerPlayer? = null
        var paid = 0
        var active = 0
        var first = -1
        var surfaced = -1
        fun leave() {
            diver?.let { level.removePlayerImmediately(it,Entity.RemovalReason.DISCARDED) }
            diver = null
        }
        fun tick(t: Int) {
            try {
                val p = diver
                fun status() = "t=$t pressure=${pump.power} total=${total()} reservoir=${cycle.water} " +
                    "pumpTicks=$active paid=$paid first=$first surface=$surfaced rpm=${BubbleDrive.read(level,root,1)} " +
                    "diver=${p?.position()?.subtract(start)}"
                if (t == 8) FixtureSupply.fill(test,drain,drain.north())
                if (t == 22) {
                    check(FixtureSupply.stored(level,drain) == 1000 && cycle.water == 0 && pump.power == 0) { status() }
                    val swimmer = test.registerGuest(start)
                    diver = swimmer
                    swimmer.pose = Pose.SWIMMING
                    swimmer.isSprinting = true
                    swimmer.baseTick()
                    swimmer.baseTick()
                    swimmer.deltaMovement = Vec3.ZERO
                    check(swimmer.isSwimming && swimmer.isUnderWater) { "Could not dive" }
                }
                if (lift.ends.isNotEmpty()) {
                    check(BubbleDrive.read(level,root,1) == 8f && lift.ends[0] < 0 && lift.ends[1] == 0) { status() }
                    paid += cycle.spec.rate
                }
                if (pump.power > 0) active++
                if (cycle.water > 0 && first < 0) first = t
                check(total()+paid == if (t < 8) 0 else 1000) { status() }
                if (p != null) {
                    // Move at four blocks per second. The return uses the machine's
                    // actual velocity each tick, with no scripted vertical input.
                    p.baseTick()
                    val x = if (t <= 57) .2 else .0
                    val y = p.deltaMovement.y
                    check(y == .0 || abs(y-BubbleRise.speed(1,8f)) < 1e-6) { status() }
                    p.move(MoverType.PLAYER,Vec3(x,y,.0))
                    p.deltaMovement = Vec3.ZERO
                    check(abs(p.x-start.x-minOf(t-22,35)*.2) < .001) { "Blocked approach ${status()}" }
                    if (t == 30) {
                        check(level.getBlockState(hoop).getValue(TRIGGERED)) { "Ring did not fire ${status()}" }
                        check(level.getBlockState(hoop.below()).getValue(LIT)) { "Missing checkpoint lamp" }
                    }
                    if (p.eyeY >= surface) {
                        surfaced = t
                        leave()
                    }
                    check(t < 95) { "Diver still underwater ${status()}" }
                }
                if (t == 210) {
                    check(first in 32..62 && surfaced in 58..83 && active in 100..116) { status() }
                    check(pump.power == 0 && paid == 1000 && cycle.water == 0) { status() }
                    check(lift.ends.isEmpty() && !level.getBlockState(hoop.below()).getValue(LIT))
                    test.succeed()
                } else test.runAfterDelay(1) { tick(t+1) }
            } catch (error: Throwable) {
                leave()
                throw error
            }
        }
        tick(0)
    }
}
