package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.court.BrassRallyCounterBlock.Companion.POINTS
import net.omori_sunny.create_waterparked.content.pool.BrassRinseShowerBlock.Companion.RINSES
import net.omori_sunny.create_waterparked.content.pool.BrassRinseShowerBlock.Companion.SPRAYING
import net.omori_sunny.create_waterparked.content.pool.BrassScoreboardBlockEntity

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object GrandStrandGameTests {
    // The structure sits one block above the test origin.
    private fun at(x: Int, y: Int, z: Int) = BlockPos(x, y + 1, z)

    /** Flood the actual dry floor, sweeping a 0.60 × 1.80 player between adjacent tile centres. */
    private fun walk(test: GameTestHelper): Set<BlockPos> {
        val level = test.level
        val queue = ArrayDeque<BlockPos>()
        val visited = mutableSetOf<BlockPos>()
        val entrance = at(55, 1, 26)
        queue.add(entrance)
        visited.add(entrance)
        while (queue.isNotEmpty()) {
            val feet = queue.removeFirst()
            val start = Vec3.atBottomCenterOf(test.absolutePos(feet))
            val player = AABB(start.x - .3, start.y, start.z - .3, start.x + .3, start.y + 1.8, start.z + .3)
            for (direction in Direction.Plane.HORIZONTAL) {
                val to = feet.relative(direction)
                if (to.x !in 0..94 || to.z !in 0..35 || to in visited) continue
                val floor = test.absolutePos(to.below())
                val state = level.getBlockState(floor)
                if (state.isAir || !state.fluidState.isEmpty || !level.getFluidState(floor.above()).isEmpty) continue
                val support = state.getCollisionShape(level, floor)
                if (support.isEmpty || support.max(Direction.Axis.Y) < .5) continue
                val sweep = player.expandTowards(direction.stepX.toDouble(), .0, direction.stepZ.toDouble())
                if (level.getBlockCollisions(null, sweep).iterator().hasNext()) continue
                visited.add(to)
                queue.add(to)
            }
        }
        return visited
    }

    @JvmStatic
    @GameTest(template = "strand", batch = "strand", timeoutTicks = 180)
    fun grandStrand(test: GameTestHelper) {
        val west = at(87, 3, 28)
        val east = at(91, 3, 28)
        test.runAfterDelay(20) {
            test.pullLever(at(56, 2, 25))
            fun fixture(pos: BlockPos, id: String, facing: Direction) {
                val block = test.getBlockState(pos).block
                test.assertTrue(BuiltInRegistries.BLOCK.getKey(block).toString() == "create_waterparked:$id",
                    "Missing $id at $pos")
                test.assertBlockProperty(pos, HORIZONTAL_FACING, facing)
            }
            fixture(at(62, 6, 21), "brass_lifeguard_chair", Direction.NORTH)
            fixture(at(62, 7, 19), "brass_rescue_reel", Direction.NORTH)
            for (x in listOf(76, 78)) {
                test.assertTrue((1..2).all { test.getBlockState(at(x, it, 30)).isAir }, "Obstructed booth at x=$x")
            }
            val dry = walk(test)
            for ((x, z) in listOf(55 to 24, 74 to 30, 80 to 30, 87 to 28, 91 to 28,
                8 to 22, 8 to 24, 9 to 23, 16 to 22, 16 to 24, 15 to 23)) {
                test.assertTrue(at(x, 1, z) in dry, "No dry path from the gate to $x, $z")
            }
            for (shower in listOf(west, east)) {
                fixture(shower, "brass_rinse_shower", Direction.NORTH)
                test.assertBlockProperty(shower, RINSES, 0)
            }
            val visitor = test.makeMockPlayer(GameType.SURVIVAL)
            visitor.setPos(Vec3.atBottomCenterOf(test.absolutePos(east.below(2))))
            visitor.setItemInHand(InteractionHand.MAIN_HAND, ItemStack(Items.WATER_BUCKET))
            test.useBlock(east, visitor)
            test.useBlock(east.east(), visitor)
            test.assertBlockProperty(east, SPRAYING, true)
            test.assertBlockProperty(west, SPRAYING, false)
        }
        test.runAfterDelay(100) {
            test.assertBlockProperty(east, SPRAYING, false)
            test.assertBlockProperty(east, RINSES, 3)
            test.assertBlockProperty(west, RINSES, 0)
            for (x in listOf(3, 21)) test.assertBlockProperty(at(x, 1, 23), POINTS, 0)
            for (z in listOf(9, 13)) {
                val display = test.level.getBlockEntity(test.absolutePos(at(64, 4, z)))
                test.assertTrue(display is BrassScoreboardBlockEntity && display.card == null, "Unexpected swim result")
            }
            var built = 0
            var sources = 0
            for (pos in BlockPos.betweenClosed(at(0, 0, 0), at(94, 13, 35))) {
                val state = test.getBlockState(pos)
                if (!state.isAir && !state.`is`(Blocks.WATER)) built++
                if (state.fluidState.isSourceOfType(Fluids.WATER)) sources++
            }
            test.assertTrue(built == 4759 && sources == 444, "Grand Strand contains $built blocks and $sources sources")
            test.succeed()
        }
    }
}
