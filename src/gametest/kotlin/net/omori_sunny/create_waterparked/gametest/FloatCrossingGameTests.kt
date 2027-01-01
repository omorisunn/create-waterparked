package net.omori_sunny.create_waterparked.gametest

import com.mojang.authlib.GameProfile
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.entity.MoverType
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.util.FakePlayerFactory
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.content.parkwork.machine
import java.util.UUID
import kotlin.math.abs

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object FloatCrossingGameTests {
    @JvmStatic
    @GameTest(template = "current_basin",batch = "float_crossing",timeoutTicks = 810,skyAccess = true)
    fun crossingFromDryPrint(test: GameTestHelper) {
        val crossing = Crossing(test)
        crossing.print()
        test.runAfterDelay(14) { crossing.start() }
    }

    @JvmStatic
    @GameTest(template = "float_crossing",batch = "float_crossing",timeoutTicks = 310,skyAccess = true)
    fun poolWaterCannotPrimeAMissingBranch(test: GameTestHelper) {
        val crossing = Crossing(test, test.absolutePos(BlockPos(0,1,0)))
        test.runAfterDelay(14) { crossing.isolatedLoop() }
    }

    private class Crossing(val test: GameTestHelper, val origin: BlockPos = test.absolutePos(BlockPos(2,1,2))) {
        val level = test.level
        fun pos(x: Int,y: Int,z: Int) = origin.offset(x,y,z)

        fun print() {
            test.printFromBarrels("float_crossing.nbt",origin,test.absolutePos(BlockPos(18,1,18)),351) { cannon ->
                fun cost(part: MicroPartDef) = cannon.checklist.getRequiredAmount(MicroRegistry.itemsByPart.getValue(part).get())
                check(cost(COPPER_PIPE) == 9 && cost(FLUID_PORT) == 9 && cost(BRASS_PUMP) == 3 && cost(CREATIVE_PUMP) == 0) {
                    "Float Crossing bill ${cannon.checklist.required}"
                }
            }
            // A cannon skips source blocks. Fill the pool separately.
            for (x in 2..8) for (z in 8..11) {
                if (z <= 9 && x in listOf(3,5,7)) continue
                val p = pos(x,2,z)
                check(level.isEmptyBlock(p))
                level.setBlockAndUpdate(p,Blocks.WATER.defaultBlockState())
            }
        }

        private fun switch(powered: Boolean) {
            val lever = pos(2,2,3)
            val staff = FakePlayerFactory.get(level,GameProfile(UUID(784,51),"FloatStaff")).apply {
                setGameMode(GameType.SURVIVAL)
                setPos(Vec3.atBottomCenterOf(lever.south().above()))
                setOnGround(true)
                setItemInHand(MAIN_HAND,ItemStack.EMPTY)
            }
            val target = Vec3.atBottomCenterOf(lever).add(.0,.15,.0)
            val hit = level.clip(ClipContext(staff.eyePosition,target,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,staff))
            check(hit.type == HitResult.Type.BLOCK && hit.blockPos == lever) { "Hit ${hit.blockPos} instead of $lever" }
            check(staff.gameMode.useItemOn(staff,level,staff.mainHandItem,MAIN_HAND,hit).consumesAction())
            check(level.getBlockState(lever).getValue(POWERED) == powered)
        }

        private inner class Station(val x: Int) {
            val tap = pos(x,2,7)
            val receiver = checkNotNull(level.machine(pos(x,3,8)))
            val deck = checkNotNull(level.machine(pos(x,3,9)))
            val suction = (level.getBlockEntity(pos(x,2,8)) as MicroWaterparkBlockEntity).grid
            val discharge = (level.getBlockEntity(pos(x,2,9)) as MicroWaterparkBlockEntity).grid
            val pump = checkNotNull(suction[16])
            val lifts = mutableListOf<Int>()
            val pulses = mutableListOf<Int>()
            val starts = mutableListOf<Int>()
            val stops = mutableListOf<Int>()
            var lastPower = false
            var spraying = false
            var raised = false
            fun observe(t: Int, budget: Int = 1000) {
                val source = FixtureSupply.stored(level,tap)
                val total = source+suction.water().sum()+discharge.water().sum()+receiver.cycle.water+deck.cycle.water
                check(total == budget) { "Station $x lost water at $t, $total mB left" }
                val powered = pump.power > 0
                if (powered != lastPower) (if (powered) starts else stops).add(t)
                lastPower = powered
                if (powered) check(pump.power == 15)
                if (deck.cycle.lift == 10 && !raised) lifts.add(t)
                raised = deck.cycle.lift == 10
                if (deck.signal > 0) {
                    if (!spraying) pulses.add(t)
                    check(deck.ends.single() < 0) { "Missed return on $x at $t" }
                }
                spraying = deck.signal > 0
                if (t <= 20) check(source == budget && !powered && !raised && !spraying)
                if (t in 485..510) check(!powered && deck.cycle.lift == 0 && !spraying)
                val p = pos(x,3,9)
                val height = level.getBlockState(p).getCollisionShape(level,p).max(Direction.Axis.Y)
                check(abs(height-(6+deck.cycle.lift)/16.0) < 1e-6)
            }
            fun trace() = "$x pump on $starts off $stops, high $lifts, pulses $pulses"
        }

        fun isolatedLoop() {
            val stations = listOf(3,5,7).map { Station(it) }
            var sources = 0
            var materials = 0
            for (point in BlockPos.betweenClosed(origin,pos(10,3,12))) {
                val at = point.immutable()
                val state = level.getBlockState(at)
                if (state.isAir) continue
                if (state.`is`(Blocks.WATER)) {
                    check(state.fluidState.isSource)
                    sources++
                } else materials += FixtureSupply.cost(level,at)
            }
            check(sources == 22 && materials == 351) { "Unexpected pool: $sources sources, $materials items" }
            val middle = stations[1]
            FixtureSupply.fill(test,middle.tap,middle.tap.north().above())
            fun tick(t: Int) {
                if (t == 20) switch(true)
                for (station in stations) station.observe(t,if (station === middle) 1000 else 0)
                if (t < 260) test.runAfterDelay(1) { tick(t+1) }
                else {
                    check(stations.all { it.pump.power == 15 && it.pulses.isEmpty() == (it !== middle) })
                    switch(false)
                    test.succeed()
                }
            }
            tick(1)
        }

        /** Use the player-sized collision box and a normal jump impulse. Keep
         * walking speed below 0.2 blocks per tick. No warps between plates. */
        private inner class Jumper {
            val foot = Vec3.atBottomCenterOf(pos(1,4,9))
            val rider = test.makeMockPlayer(GameType.ADVENTURE).apply {
                setPos(foot)
                setOnGround(true)
            }
            var vertical = .0
            fun step(elapsed: Int) {
                // Leave the first deck four ticks before it starts descending.
                val phase = if (elapsed < 16) elapsed else elapsed+4
                val hop = phase / 20
                val tick = phase % 20
                if (hop >= 4) return
                if (tick == 0) vertical = .42
                if (tick < 12) {
                    rider.move(MoverType.SELF,Vec3(1.0/6,vertical,.0))
                    vertical = (vertical-.08)*.98
                    check(level.noCollision(rider,rider.boundingBox.deflate(1e-6)))
                }
                if (tick == 11) {
                    val landing = foot.add(2.0*(hop+1),.0,.0)
                    check(rider.onGround() && rider.position().distanceToSqr(landing) < 1e-8) {
                        "Jump $hop expected $landing, got ${rider.position()}"
                    }
                }
            }
        }

        fun start() {
            val stations = listOf(3,5,7).map { Station(it) }
            for (station in stations) FixtureSupply.fill(test,station.tap,station.tap.north().above())
            val jumper = Jumper()
            fun tick(t: Int) {
                when (t) {
                    20,510 -> switch(true)
                    380 -> switch(false)
                }
                stations.forEach { it.observe(t) }
                stations.first().lifts.firstOrNull()?.let { jumper.step(t-it) }
                if (t < 745) test.runAfterDelay(1) { tick(t+1) }
                else {
                    val trace = stations.joinToString { it.trace() }
                    check(stations.all { it.starts.size == 2 && it.stops.size == 1 && it.lifts.size >= 4 &&
                        it.pulses.count { at -> at < 485 } >= 3 && it.pulses.last() > 510 }) { trace }
                    for ((a,b) in stations.zipWithNext()) {
                        check(b.starts.first()-a.starts.first() in 18..22) { trace }
                        check(b.lifts.first()-a.lifts.first() in 16..24) { trace }
                    }
                    switch(false)
                    test.succeed()
                }
            }
            tick(1)
        }
    }
}
