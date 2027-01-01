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
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.util.FakePlayerFactory
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.micro.MicroWaterparkBlockEntity
import net.omori_sunny.create_waterparked.content.parkwork.ParkworkFlow
import net.omori_sunny.create_waterparked.content.parkwork.SweeperJet
import net.omori_sunny.create_waterparked.content.parkwork.machine
import net.omori_sunny.create_waterparked.gametest.FixturePrintGameTests.build
import java.util.UUID

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object SweeperPoolGameTests {
    /** Start on the first spray. Use player collision and a normal jump
     * impulse, with a two-tick landing and no warps between stones. */
    private class Runner(val test: GameTestHelper) {
        fun foot(x: Int,z: Int,y: Int = 4) = Vec3.atBottomCenterOf(test.absolutePos(BlockPos(x,y+1,z)))
        val path = listOf(foot(2,8),foot(4,8),foot(5,9),foot(6,10),foot(7,9),foot(8,8),foot(7,7),
            foot(6,6,5),foot(4,6,6))
        val guest = test.makeMockPlayer(GameType.ADVENTURE).apply {
            setPos(path.first())
            setOnGround(true)
        }
        var vertical = 0.0
        var liftStart = -1
        var finished = false

        fun advance(t: Int, high: Boolean) {
            if (finished) return
            if (t >= 82 && liftStart == -1) {
                if (!high) return
                liftStart = t
            }
            val step = if (t < 82) t else t-liftStart+84
            val hop = step/14
            val frame = step%14
            if (frame >= 12) return
            val delta = path[hop+1].subtract(path[hop]).scale(1.0/12)
            if (frame == 0) vertical = .42
            guest.move(MoverType.SELF,Vec3(delta.x,vertical,delta.z))
            vertical = (vertical-.08)*.98
            check(test.level.noCollision(guest,guest.boundingBox.deflate(1e-6))) { "Obstructed jump $hop, frame $frame" }
            if (frame == 11) {
                check(guest.onGround() && guest.position().distanceToSqr(path[hop+1]) < 1e-8) {
                    "Jump $hop to ${path[hop+1]} stopped at ${guest.position()}"
                }
                finished = hop == 7
            }
        }

        // Compare the actual paid stream to the player's feet during jump 3→4.
        fun clears(bearing: Int, stop: Int) {
            val jet = SweeperJet.jets(1,bearing).single()
            val origin = foot(6,8).add(-.5,.0,-.5)
            val limit = kotlin.math.abs(stop)/ParkworkFlow.STEPS
            check((0..32).any { i ->
                val p = origin.add(ParkworkFlow.point(jet,i*limit/32,Direction.NORTH))
                p.subtract(guest.position()).horizontalDistanceSqr() < .04 &&
                    p.y > origin.y && guest.y > p.y+.25
            }) { "The paid stream should pass under the jumper" }
        }
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "print_attractions",timeoutTicks = 875,skyAccess = true)
    fun printSweeperPool(test: GameTestHelper) {
        val level = test.level
        test.build("sweeper_pool.nbt",354,38)
        fun pos(x: Int,y: Int,z: Int) = test.absolutePos(BlockPos(x,y+1,z))
        fun grid(x: Int,y: Int,z: Int) = (level.getBlockEntity(pos(x,y,z)) as MicroWaterparkBlockEntity).grid
        val west = pos(6,3,4)
        val east = pos(7,3,4)
        val lift = checkNotNull(level.machine(pos(6,4,6)))
        val drain = checkNotNull(level.machine(pos(6,4,5)))
        val arm = checkNotNull(level.machine(pos(6,4,8)))
        val looping = listOf(grid(6,3,5),grid(6,3,6))
        val feed = (4..8).map { grid(7,2,it) } + listOf(grid(6,2,8),grid(6,3,8))
        val liftPump = checkNotNull(looping.first()[16])
        val armPump = checkNotNull(feed.first()[13])
        check(liftPump.rate == 0 && armPump.rate == 0)
        fun switch(x: Int, stand: Int, powered: Boolean) {
            val lever = pos(x,4,8)
            val staff = FakePlayerFactory.get(level,GameProfile(UUID(152,13),"SweepStaff")).apply {
                setGameMode(GameType.SURVIVAL)
                setPos(Vec3.atBottomCenterOf(pos(stand,4,8)))
                setOnGround(true)
                setItemInHand(MAIN_HAND,ItemStack.EMPTY)
            }
            val target = Vec3.atBottomCenterOf(lever).add(.0,.15,.0)
            val hit = level.clip(ClipContext(staff.eyePosition,target,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,staff))
            check(hit.type == HitResult.Type.BLOCK && hit.blockPos == lever && level.noCollision(staff,staff.boundingBox.deflate(1e-6)))
            check(staff.gameMode.useItemOn(staff,level,staff.mainHandItem,MAIN_HAND,hit).consumesAction())
            check(level.getBlockState(lever).getValue(POWERED) == powered)
        }
        fun fill(inlet: BlockPos) = FixtureSupply.fill(test,inlet,inlet.north().above())
        val runner = Runner(test)
        var budget = 1000
        var bearing = 0
        var paid = 0
        var raised = false
        val strokes = mutableListOf<Int>()
        val sprays = mutableListOf<Int>()
        var stopped = -1
        fun observe(t: Int) {
            val high = lift.cycle.lift == 10
            if (high && !raised) strokes.add(t)
            raised = high
            if (arm.ends.isNotEmpty()) {
                bearing = SweeperJet.advance(bearing,t >= 280,1)
                paid += 10
                sprays.add(t)
            }
            val refill = FixtureSupply.stored(level,west)
            val source = FixtureSupply.stored(level,east)
            val circuit = refill+looping.sumOf { it.water().sum() }+drain.cycle.water+lift.cycle.water
            val supply = source+feed.sumOf { it.water().sum() }+arm.cycle.water
            fun report() = "t=$t, pumps ${liftPump.power}/${armPump.power}, circuit $circuit (refill $refill), " +
                "arm $supply (source $source), used $paid, bearing ${arm.cycle.driveCode} vs $bearing, lifts $strokes, " +
                "sprays ${sprays.firstOrNull()}..${sprays.lastOrNull()}"
            sprays.firstOrNull()?.let { start ->
                val elapsed = t-start
                runner.advance(elapsed,strokes.lastOrNull() == t)
                if (elapsed == 44) runner.clears(bearing,arm.ends.single())
            }
            check(circuit == 1000 && paid+supply == budget && arm.cycle.driveCode == bearing) { report() }
            if (t <= 55) check(refill == 1000 && source == 1000 && armPump.power == 0 && liftPump.power == 0) { report() }
            if (t in 245..280) check(paid == 1000 && arm.ends.isEmpty() && bearing == 4) { report() }
            if (t == 280) check(runner.finished && sprays.first()-20 in 82..92 &&
                sprays.size == 100 && sprays.last()-sprays.first() == 99) { report() }
            if (t == 415) stopped = paid
            if (t in 415..460) check(stopped in 1010..1990 && stopped == paid && source > 0 &&
                armPump.power == 0 && liftPump.power == 0 && arm.ends.isEmpty()) { report() }
            if (t == 790) check(paid == 2000 && bearing == 0 && strokes.size >= 4 && arm.ends.isEmpty()) { report() }
        }
        fun tick(t: Int) {
            when (t) {
                20,460 -> switch(1,2,true)
                280 -> {
                    switch(7,8,true)
                    fill(east)
                    budget += 1000
                }
                300 -> switch(1,2,false)
            }
            observe(t)
            if (t < 790) test.runAfterDelay(1) { tick(t+1) }
            else {
                switch(1,2,false)
                test.succeed()
            }
        }
        test.runAfterDelay(24) {
            fill(west)
            fill(east)
            tick(1)
        }
    }
}
