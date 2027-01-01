package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.kinetics.base.KineticBlockEntity
import com.simibubi.create.content.schematics.requirement.ItemRequirement
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.current.BrassCurrentJetBlockEntity
import net.omori_sunny.create_waterparked.content.current.CurrentMotion
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import kotlin.math.abs

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object OxbowGameTests {
    // GameTest puts a structure block one below the template. Keep coordinates aligned with the guide.
    private fun at(x: Int, y: Int, z: Int) = BlockPos(x, y + 1, z)

    private val jets = listOf(at(4, 2, 12), at(17, 2, 9), at(20, 2, 22), at(7, 2, 25))
    private val drive = listOf(at(6, 2, 2), at(6, 2, 3), at(6, 2, 4), at(6, 2, 5),
        at(5, 3, 5), at(5, 3, 6), at(4, 2, 6), at(4, 2, 7), at(4, 2, 9))

    private fun materials(test: GameTestHelper) {
        val level = test.level
        var cost = 0
        var water = 0
        var wetSteps = 0
        var shafts = 0
        for (pos in BlockPos.betweenClosed(at(0, 0, 0), at(24, 12, 29))) {
            val real = test.absolutePos(pos)
            val state = level.getBlockState(real)
            if (state.isAir) continue
            if (state.`is`(Blocks.WATER)) {
                if (state.fluidState.isSource) water++
                continue
            }
            if (state.fluidState.isSource) wetSteps++
            check(state.canSurvive(level, real)) { "Unsupported $state at $pos" }
            val inventory = if (state.hasBlockEntity()) level.getBlockEntity(real) else null
            val requirement = ItemRequirement.of(state, inventory)
            check(!requirement.isInvalid && !requirement.isEmpty && requirement.requiredItems.size == 1) {
                "No single-item bill for $state at $pos"
            }
            val stack = requirement.requiredItems.single().stack
            val expected = if (state.`is`(AllBlocks.ANDESITE_ENCASED_SHAFT.get())) AllBlocks.SHAFT.get() else state.block
            check(stack.`is`(expected.asItem()) && stack.count == 1) { "Unexpected bill $stack for $state at $pos" }
            if (expected == AllBlocks.SHAFT.get()) shafts++
            cost += stack.count
        }
        check(cost == 1581 && water == 394 && wetSteps == 8 && shafts == 45) {
            "Oxbow used $cost items, $shafts shafts, $water sources and $wetSteps waterlogged blocks"
        }
    }

    @JvmStatic
    @GameTest(template = "oxbow", batch = "oxbow_print", timeoutTicks = 220)
    fun printTheWaterwheels(test: GameTestHelper) {
        test.runAfterDelay(115) {
            materials(test)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "oxbow", batch = "oxbow", timeoutTicks = 1120)
    fun rideTheWaterwheels(test: GameTestHelper) {
        val origin = test.absolutePos(at(0, 0, 0))
        val level = test.level
        val hull = checkNotNull(ModEntityTypes.INFLATABLE_BOAT_2X2.create(level))
        val entry = test.absolutePos(at(8, 2, 12))
        var turns = 0
        test.runAfterDelay(112) {
            val speeds = (drive + jets).map { p ->
                val part = level.getBlockEntity(test.absolutePos(p)) as? KineticBlockEntity
                part?.speed
            }
            val flows = listOf(2, 3).map {
                val p = origin.offset(7, 2, it)
                level.getFluidState(p).getFlow(level, p)
            }
            check(flows.all { it.y < 0 }) { "Water must fall past both wheels ($flows)" }
            check(speeds.take(4).all { it != null && abs(it) == 8f } &&
                speeds.drop(4).take(2).all { it != null && abs(it) == 16f } &&
                speeds.drop(6).all { it != null && abs(it) == 32f }) { "Drive $speeds with $flows" }
            for (pos in drive.take(2)) test.assertBlockPresent(AllBlocks.WATER_WHEEL.get(), pos)
            for (pos in jets) check(abs(test.getBlockEntity<BrassCurrentJetBlockEntity>(pos).speed) == 32f)
            hull.yRot = -90f
            hull.setPos(Vec3.atBottomCenterOf(entry).add(.0, .8, .0))
            check(level.addFreshEntity(hull))
        }
        for (tick in 120..1080 step 4) test.runAfterDelay(tick.toLong()) {
            val x = hull.x - origin.x
            val z = hull.z - origin.z
            if (when (turns % 4) {
                    0 -> x > 15 && z < 15
                    1 -> x > 15 && z > 20
                    2 -> x < 10 && z > 20
                    else -> x < 10 && z < 15
                }) turns++
            check(hull.isAlive && hull.y - origin.y in 2.4..3.25 &&
                hull.deltaMovement.horizontalDistance() <= CurrentMotion.MAX_SPEED + .002) {
                "Raft left course at $x,$z after $turns corners"
            }
            if (tick == 1080) {
                check(turns >= 12) { "Only $turns turns before $x,$z" }
                for (pos in jets) check(abs(test.getBlockEntity<BrassCurrentJetBlockEntity>(pos).speed) == 32f)
                for (p in listOf(at(7, 4, 2), at(7, 4, 3))) test.assertBlockPresent(Blocks.WATER, p)
                test.succeed()
            }
        }
    }
}
