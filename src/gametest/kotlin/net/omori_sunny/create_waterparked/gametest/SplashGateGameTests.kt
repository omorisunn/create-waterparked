package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.kinetics.base.KineticBlockEntity
import com.simibubi.create.content.redstone.analogLever.AnalogLeverBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWER
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.parkwork.ParkworkBlockEntity
import kotlin.math.abs

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object SplashGateGameTests {
    private fun at(x: Int,y: Int,z: Int) = BlockPos(x,y+1,z)
    private val pad = at(4,3,4)
    private val timer = at(4,6,7)
    private val ring = at(4,6,10)
    private val tap = at(3,2,10)
    private val lever = ring.west()
    private val drains = buildList {
        add(timer.below(3))
        for (x in -1..1) for (z in -1..1) if (x != 0 || z != 0) add(ring.offset(x,-3,z))
    }
    private val gears = listOf(at(12,2,10),at(13,2,10),at(11,2,10),at(10,2,10),at(10,3,11),
        at(9,3,11),at(9,4,10),at(8,4,10),at(8,3,9),at(7,3,9),at(7,2,8))

    @JvmStatic
    @GameTest(template="splashgate",batch="splash_gate_print",timeoutTicks=185)
    fun printSplashGate(test: GameTestHelper) {
        test.runAfterDelay(130) {
            val level = test.level
            var items = 0
            var water = 0
            for (pos in BlockPos.betweenClosed(at(0,0,0),at(14,7,16))) {
                val real = test.absolutePos(pos)
                val state = level.getBlockState(real)
                if (state.isAir) continue
                if (state.`is`(Blocks.WATER)) {
                    if (state.fluidState.isSource) water++
                    continue
                }
                items += FixtureSupply.cost(level,real)
            }
            check(items == 603 && water == 2) { "Splash Gate uses $items items and $water sources" }
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template="splashgate",batch="splash_gate",timeoutTicks=2030)
    fun runSplashGate(test: GameTestHelper) {
        val level = test.level
        fun state(p: BlockPos) = level.getBlockState(test.absolutePos(p))
        fun speeds() = gears.map { abs((level.getBlockEntity(test.absolutePos(it)) as? KineticBlockEntity)?.speed ?: 0f) }
        val parts = (listOf(pad,timer,ring)+drains).map { test.getBlockEntity<ParkworkBlockEntity>(it).work }
        val (board,curtain,bank) = parts
        val control = test.getBlockEntity<AnalogLeverBlockEntity>(lever)
        val reservoir = checkNotNull(level.getCapability(Capabilities.FluidHandler.BLOCK,test.absolutePos(tap),Direction.WEST))
        val foot = Vec3.atBottomCenterOf(test.absolutePos(pad.above()))
        fun ready() = state(pad.east(2)).getValue(LIT)
        fun lights() = (2..7).count { state(at(6,5,it)).getValue(LIT) }
        fun storage() = parts.map { it.cycle.water } + reservoir.getFluidInTank(0).amount
        fun filled(tick: Int) {
            check(board.cycle.water == 500 && board.analog == 15 && ready()) { "Pad at $tick: ${storage()}" }
            check(curtain.cycle.water == 1000 && curtain.analog == 0 && curtain.cycle.driveCode == 1) {
                "Curtain at $tick: ${storage()}"
            }
            check(bank.cycle.water == 1000 && parts.drop(4).all { it.cycle.water == 0 }) { "Ring at $tick: ${storage()}" }
            // If all three outputs fill, the pump has nowhere to send
            // water still in the shared drain until the next demand.
            val waiting = parts[3].cycle.water
            check(waiting + reservoir.getFluidInTank(0).amount == 2500) {
                "Return at $tick: ${storage()}"
            }
        }

        // Let the two real wheels start. Their four stages of gearing
        // drive the circulation pump. A small pump primes the tank.
        test.runAfterDelay(100) {
            val rpm = speeds()
            check(rpm == listOf(8f,8f,8f,8f,16f,16f,32f,32f,64f,64f,128f)) { "Splash Gate gear train $rpm" }
            check(reservoir.getTankCapacity(0) == 72000 && !ready())
            val body = AABB(foot.x-.3,foot.y,foot.z-.3,foot.x+.3,foot.y+1.8,foot.z+.3)
            check(level.noCollision(body.expandTowards(.0,.0,8.0))) { "Blocked course" }
            check(level.noCollision(body.expandTowards(.0,.35,1.0))) { "Blocked launch" }
        }
        // Five actual water buckets. Allow 96 ticks for each to pass through
        // the micro pump and retain the original phase of the rotating ring.
        val tank = test.absolutePos(tap)
        for (t in 0..<480) test.runAfterDelay(100L+t) {
            if (t%96 == 0) FixtureSupply.fill(test,tank.west(),tank.west(2).below())
            val circuit = FixtureSupply.incoming(level,tank,Direction.WEST)
            val stored = storage().sum()
            check(stored+circuit == 1000*(1+t/96) && (t%96 < 95 || circuit == 0)) {
                "Service line at $t: $stored + $circuit"
            }
        }
        fun later(tick: Long, step: Runnable) = test.runAfterDelay(480+tick,step)
        later(255) {
            filled(255)
            repeat(11) { control.changeState(false) }
        }
        var dry = 0
        var crossings = 0
        var waves = 0
        var showers = 0
        val readings = sortedSetOf<Int>()
        val lit = sortedSetOf<Int>()
        for (start in listOf(300L,440L,720L,1100L)) {
            val rider = checkNotNull(EntityType.PIG.create(level))
            // Suppress wandering without disabling normal movement physics.
            checkNotNull(rider.getAttribute(Attributes.MOVEMENT_SPEED)).baseValue = 0.0
            later(start) {
                check(ready() && curtain.cycle.driveCode == 1 && lights() == 0) { "Before crossing at $start: ${storage()}" }
                rider.setPos(foot.add(.0,.08,.0))
                rider.deltaMovement = Vec3(.0,-.12,.0)
                check(level.addFreshEntity(rider))
            }
            val history = mutableListOf<String>()
            for (i in 1..5) later(start+i) {
                history += "$i offset ${rider.position().subtract(foot)}, motion ${rider.deltaMovement}, ground ${rider.onGround()}, pad ${board.signal}, curtain ${curtain.cycle.countdown}"
            }
            later(start+6) {
                check(rider.z > foot.z+.45) { "Surf Pad did not launch rider at $start: $history" }
                check(board.signal == 15 && state(timer.west()).getValue(POWER) == 6) { "Pad pulse at $start: $history" }
                check(curtain.cycle.countdown in 17..23 && lights() > 0) { "Curtain at $start: $history" }
                rider.discard()
            }
        }
        later(550) { repeat(4) { control.changeState(false) } }
        // Cut the transmission under load. The open ring empties, the
        // next rider spends the remaining charge, and a dry pad cannot fire.
        val shaft = at(11,2,10)
        val spindle = state(shaft)
        later(655) { test.setBlock(shaft,Blocks.AIR) }
        var held = 0
        later(710) {
            held = parts[3].cycle.water
            check(speeds().last() == 0f && bank.cycle.water == 0 && bank.ends.isEmpty()) { "Stopped drive: ${storage()}" }
        }
        val visitor = checkNotNull(EntityType.PIG.create(level)).apply { isNoAi = true }
        later(775) {
            check(!ready() && parts.take(3).all { it.cycle.water == 0 && it.ends.isEmpty() }) { "Residual power: ${storage()}" }
            check(parts[3].cycle.water == held+1500) { "Shared drain held $held before outage: ${storage()}" }
            visitor.setPos(foot)
            visitor.setOnGround(true)
            check(level.addFreshEntity(visitor))
            val s = state(pad)
            s.block.stepOn(level,test.absolutePos(pad),s,visitor)
        }
        later(790) {
            check(visitor.deltaMovement.horizontalDistanceSqr() == 0.0 && visitor.z == foot.z)
            check(parts.take(3).all { it.cycle.water == 0 && it.ends.isEmpty() }) { "Dry launch: ${storage()}" }
            visitor.discard()
            test.setBlock(shaft,spindle)
        }
        later(1020) {
            check(speeds().last() == 128f && ready() && bank.ends.count { it < 0 } == 8) { "Restarted pump: ${speeds()} ${storage()}" }
            check(parts[3].cycle.water < held+1500) { "Trapped return after restart: ${storage()}" }
            repeat(15) { control.changeState(true) }
        }
        later(1080) { filled(1080) }
        later(1205) {
            filled(1205)
            repeat(11) { control.changeState(false) }
        }
        later(1390) { repeat(11) { control.changeState(true) } }

        for (tick in 105..1490) later(tick.toLong()) {
            val amount = parts.sumOf { it.cycle.water } + reservoir.getFluidInTank(0).amount
            check(amount == 5000) { "Splash Gate holds $amount mB at $tick" }
            if (tick in 260..549 || tick in 1210..1389) {
                check(bank.ends.count { it < 0 } == 6) { "Gap at $tick: ${storage()}" }
                // The south-facing ring leaves its north approach dry for
                // exactly two of eight steps in a complete revolution.
                if (tick in 270..365 && bank.ends[4] == 0) dry++
            }
            if (tick in 555..654) check(bank.ends.size == 8 && bank.ends.all { it < 0 }) { "Full ring at $tick: ${storage()}" }
            if (tick in 710..789 || tick in 1030..1204 || tick >= 1400) check(bank.ends.isEmpty()) { "Dry ring at $tick: ${storage()}" }
            if (board.signal == 15) {
                check(board.ends.single() < 0)
                waves++
            }
            if (curtain.analog > 0) {
                check(curtain.analog == (curtain.cycle.countdown+3)/4 && curtain.signal == 0)
                readings.add(curtain.analog)
                crossings++
            }
            if (curtain.ends.isNotEmpty()) {
                check(curtain.ends.size == 3 && curtain.ends.all { it < 0 })
                check(curtain.signal == 0 && curtain.analog == 0)
                showers++
            }
            if (tick in 300..350) lit.add(lights())
        }
        later(1495) {
            check(dry == 24 && waves == 40 && showers == 40 && crossings == 96) {
                "Dry $dry, wave $waves, curtain $showers, countdown $crossings"
            }
            check(readings.toList() == (1..6).toList()) { "Timer levels $readings" }
            check(0 in lit && 6 in lit && lit.size >= 4) { "Countdown lamps $lit" }
            filled(1495)
            test.succeed()
        }
    }
}
