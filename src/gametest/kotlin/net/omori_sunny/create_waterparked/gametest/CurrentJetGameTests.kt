package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.AllItems
import com.simibubi.create.api.stress.BlockStressValues
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.contents.TranslatableContents
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.Pose
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.crafting.CraftingInput
import net.minecraft.world.item.crafting.RecipeType
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.current.BrassCurrentJetBlockEntity
import net.omori_sunny.create_waterparked.content.current.CurrentFlow
import net.omori_sunny.create_waterparked.content.current.CurrentMotion
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import kotlin.math.abs

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object CurrentJetGameTests {
    private val block get() = ModBlocks.BRASS_CURRENT_JET.get()
    private val nozzle = BlockPos(1, 2, 2)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun currentRecipeAndShafts(test: GameTestHelper) {
        val level = test.level
        val tile = ModBlocks.poolArchitecture.single { it.id.path == "cyan_pool_tiles" }.get()
        val grid = CraftingInput.of(3, 3, listOf(
            ItemStack.EMPTY, AllItems.PROPELLER.asStack(), ItemStack.EMPTY,
            AllItems.BRASS_SHEET.asStack(), AllBlocks.MECHANICAL_PUMP.asStack(), AllItems.BRASS_SHEET.asStack(),
            ItemStack(tile), AllBlocks.SHAFT.asStack(), ItemStack(tile)
        ))
        val recipe = level.recipeManager.getRecipeFor(RecipeType.CRAFTING, grid, level).orElseThrow()
        val crafted = recipe.value().assemble(grid, level.registryAccess())
        check(crafted.`is`(block.asItem()) && crafted.count == 1)
        check(BlockStressValues.getImpact(block) == 2.0)
        for (direction in Direction.Plane.HORIZONTAL) {
            val state = block.defaultBlockState().setValue(HORIZONTAL_FACING, direction)
            for (face in Direction.entries)
                check(block.hasShaftTowards(level, test.absolutePos(nozzle), state, face) ==
                    (direction.clockWise.axis == face.axis))
            check(!block.filterStates(null, state.setValue(POWERED, true)).getValue(POWERED))
        }
        test.succeed()
    }

    private fun drive(test: GameTestHelper, pos: BlockPos, direction: Direction, rpm: Int = 32) {
        val side = direction.clockWise
        val motor = pos.relative(side)
        test.setBlock(pos, block.defaultBlockState().setValue(HORIZONTAL_FACING, direction))
        test.setBlock(motor, AllBlocks.CREATIVE_MOTOR.get().defaultBlockState().setValue(FACING, side.opposite))
        val engine = test.getBlockEntity<CreativeMotorBlockEntity>(motor)
        engine.generatedSpeed.setValue(rpm)
    }

    private fun tank(test: GameTestHelper, length: Int) {
        val level = test.level
        val origin = test.absolutePos(BlockPos.ZERO)
        for (x in 1..length + 1) for (z in 0..4) for (y in 1..2) {
            val pos = origin.offset(x, y, z)
            val material = if (y == 1 || z == 0 || z == 4 || x == 1 || x == length + 1) Blocks.PRISMARINE else Blocks.WATER
            level.setBlock(pos, material.defaultBlockState(), Block.UPDATE_CLIENTS)
        }
    }

    private fun drop(test: GameTestHelper, at: BlockPos): ItemEntity {
        val point = Vec3.atCenterOf(test.absolutePos(at)).add(.0, .18, .0)
        return ItemEntity(test.level, point.x, point.y, point.z, ItemStack(Items.PRISMARINE_CRYSTALS)).also {
            it.deltaMovement = Vec3.ZERO
            check(test.level.addFreshEntity(it))
        }
    }

    @JvmStatic
    @GameTest(template = "roller_span", timeoutTicks = 170)
    fun pauseAndRelease(test: GameTestHelper) {
        tank(test, 23)
        drive(test, nozzle, Direction.EAST, -32)
        test.setBlock(nozzle.above(), Blocks.REDSTONE_BLOCK)
        val item = drop(test, nozzle.east(2))
        val start = item.x
        val machine = test.getBlockEntity<BrassCurrentJetBlockEntity>(nozzle)
        test.runAfterDelay(20) {
            check(abs(machine.speed) == 32f) { "Drive is ${machine.speed} RPM" }
            test.assertBlockProperty(nozzle, POWERED, true)
            check(abs(item.x - start) < .001) { "Brake did not hold item" }
            test.setBlock(nozzle.above(), Blocks.AIR)
        }
        test.runAfterDelay(47) {
            test.assertBlockProperty(nozzle, POWERED, false)
            check(item.x > start + 2.5) { "Drop never moved after brake release: ${item.x - start}" }
            check(abs(item.deltaMovement.x) <= CurrentMotion.MAX_SPEED + .001)
            check(abs(item.z - (test.absolutePos(nozzle).z + .5)) < .02)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "roller_span", timeoutTicks = 140)
    fun obstructionAndRange(test: GameTestHelper) {
        tank(test, 27)
        drive(test, nozzle, Direction.EAST, 16)
        val stop = nozzle.east(3)
        test.setBlock(stop, Blocks.GLASS)
        val behind = drop(test, nozzle.east(4))
        val beyond = drop(test, nozzle.east(16))
        val front = drop(test, nozzle.east()).apply { item = ItemStack(Items.AMETHYST_SHARD) }
        val before = front.x
        val near = behind.x
        val far = beyond.x
        test.runAfterDelay(24) {
            check(front.x > before + .5) { "A rider behind a wall suppressed the nearer current" }
            check(abs(behind.x - near) < .001 && abs(beyond.x - far) < .001)
            test.setBlock(stop, Blocks.WATER)
        }
        test.runAfterDelay(46) {
            check(behind.x > near + 1.0 && abs(beyond.x - far) < .001)
            for (x in 1..25) test.assertBlockPresent(Blocks.WATER, nozzle.east(x))
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "roller_span", timeoutTicks = 120)
    fun recheckWaterloggedGateAcrossChunkBoundary(test: GameTestHelper) {
        tank(test, 27)
        // Start four water cells before the seam, independently of the test batch's origin.
        val offset = (11 - test.absolutePos(nozzle).x) and 15
        val jet = nozzle.east(offset)
        val seam = jet.east(5)
        check((test.absolutePos(seam).x and 15) == 0)
        drive(test, jet, Direction.EAST)
        val gate = Blocks.PRISMARINE_SLAB.defaultBlockState().setValue(WATERLOGGED, true)
        test.setBlock(seam, gate)
        val target = jet.east(7)
        var item = drop(test, target)
        val start = item.x
        test.runAfterDelay(18) {
            check(abs(item.x - start) < .001) { "Current passed through a waterlogged slab" }
            test.setBlock(seam, Blocks.WATER)
        }
        test.runAfterDelay(32) {
            check(item.x > start + 1.0) { "Flow did not resume across the seam" }
            item.discard()
            test.setBlock(seam, gate)
            item = drop(test, target)
        }
        test.runAfterDelay(48) {
            check(abs(item.x - start) < .001) { "Source results survived another pulse" }
            test.setBlock(seam, Blocks.WATER)
        }
        test.runAfterDelay(62) {
            check(item.x > start + 1.0)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "roller_span")
    fun gogglesLocateFirstMissingSourceOnDemand(test: GameTestHelper) {
        tank(test, 20)
        drive(test, nozzle, Direction.EAST)
        val jet = test.getBlockEntity<BrassCurrentJetBlockEntity>(nozzle)
        val gap = nozzle.east(6)
        val at = test.absolutePos(gap)
        val prefix = "block.create_waterparked.brass_current_jet."
        fun labels(sneaking: Boolean): List<Component> {
            val lines = mutableListOf<Component>()
            check(jet.addToGoggleTooltip(lines, sneaking))
            return lines.filter { (it.contents as? TranslatableContents)?.key?.startsWith(prefix) == true }
        }
        fun Component.key() = (contents as TranslatableContents).key.removePrefix(prefix)
        test.setBlock(gap, Blocks.GLASS)
        test.runAfterDelay(20) {
            val normal = labels(false).single()
            check(normal.key() == "reach" && (normal.contents as TranslatableContents).args.toList() == listOf(5, 16))
            val hint = labels(true).last()
            check(hint.key() == "gap" && hint.string.contains("[${at.x}, ${at.y}, ${at.z}]"))
            test.setBlock(gap, Blocks.WATER)
            check(labels(true).single().key() == "reach")
            test.setBlock(nozzle.east(), Blocks.GLASS)
            check(labels(false).single().key() == "water")
            check(labels(true).single().string.contains('['))
            test.setBlock(nozzle.above(), Blocks.REDSTONE_BLOCK)
            check(labels(true).single().key() == "paused")
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "roller_span")
    fun serverQueriesAreIndependentAcrossJets(test: GameTestHelper) {
        val flow = CurrentFlow.of(test.level)
        val first = nozzle.east()
        val second = nozzle.east(3)
        val a = drop(test, first)
        val b = drop(test, second)
        val c = drop(test, nozzle.east(5))
        val ray = AABB(test.absolutePos(first)).expandTowards(2.0, .0, .0)
        val local = AABB(test.absolutePos(second))
        val contacts = mutableListOf<ItemEntity>()
        flow.forEachContact(test.level, ray) {
            contacts.add(it as ItemEntity)
            var count = 0
            flow.forEachContact(test.level, local) { other ->
                check(other === b)
                count++
            }
            check(count == 1)
        }
        check(contacts.size == 2 && a in contacts && b in contacts && c !in contacts)
        c.setNoGravity(true)
        flow.forEachContact(test.level, AABB(test.absolutePos(nozzle.east(5)))) {
            error("Stale entity reference or ineligible drop returned by current jet")
        }
        test.succeed()
    }

    private fun launch(test: GameTestHelper, at: BlockPos, large: Boolean): InflatableBoat1x2Entity {
        val type = if (large) ModEntityTypes.INFLATABLE_BOAT_2X2 else ModEntityTypes.INFLATABLE_BOAT_1X2
        val hull = checkNotNull(type.create(test.level))
        hull.yRot = -90f
        hull.setPos(Vec3.atBottomCenterOf(test.absolutePos(at)).add(.0, .8, .0))
        check(test.level.addFreshEntity(hull))
        return hull
    }

    @JvmStatic
    @GameTest(template = "roller_span")
    fun onePushPerVehicle(test: GameTestHelper) {
        tank(test, 24)
        val hull = launch(test, nozzle.east(2), false)
        val guest = test.makeMockPlayer(GameType.SURVIVAL)
        guest.setPos(hull.position())
        check(guest.startRiding(hull))
        check(CurrentFlow.eligible(hull) && !CurrentFlow.eligible(guest))
        check(!CurrentFlow.eligible(checkNotNull(EntityType.COW.create(test.level))))
        hull.setNoGravity(true)
        check(!CurrentFlow.eligible(hull))
        hull.setNoGravity(false)
        hull.pose = Pose.SITTING
        check(!CurrentFlow.eligible(hull))
        hull.pose = Pose.STANDING
        val start = hull.x
        drive(test, nozzle, Direction.EAST)
        test.runAfterDelay(48) {
            check(hull.x > start + 4.0 && guest.vehicle === hull) { "Ridden raft moved ${hull.x - start}" }
            check(!CurrentFlow.eligible(guest))
            guest.stopRiding()
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "current_turn", timeoutTicks = 890)
    fun familyRaftCircuit(test: GameTestHelper) = circuit(test, true)

    @JvmStatic
    @GameTest(template = "current_basin", batch = "current_turn", timeoutTicks = 890)
    fun tandemRaftCircuit(test: GameTestHelper) = circuit(test, false)

    private fun circuit(test: GameTestHelper, large: Boolean) {
        val origin = test.absolutePos(BlockPos.ZERO)
        for (x in 2..16) for (z in 2..16) for (y in 1..2) {
            val shore = x == 2 || x == 16 || z == 2 || z == 16 || (x in 8..10 && z in 8..10)
            val material = if (y == 1 || shore) Blocks.PRISMARINE else Blocks.WATER
            test.level.setBlock(origin.offset(x, y, z), material.defaultBlockState(), Block.UPDATE_CLIENTS)
        }
        val machines = listOf(
            BlockPos(2, 2, 5) to Direction.EAST, BlockPos(13, 2, 2) to Direction.SOUTH,
            BlockPos(16, 2, 13) to Direction.WEST, BlockPos(5, 2, 16) to Direction.NORTH
        )
        for ((pos, dir) in machines) drive(test, pos, dir)
        val hull = launch(test, BlockPos(6, 2, 5), large)
        var count = 0
        // Pre-register every sample. GameTestHelper's callback map can rehash during a nested insert.
        for (tick in 4..840 step 4) test.runAfterDelay(tick.toLong()) {
            val x = hull.x - origin.x
            val z = hull.z - origin.z
            val passed = when (count % 4) {
                0 -> x > 11 && z < 8
                1 -> x > 11 && z > 11
                2 -> x < 8 && z > 11
                else -> x < 8 && z < 8
            }
            if (passed) count++
            check(hull.isAlive && hull.y - origin.y in 2.4..3.25 &&
                hull.deltaMovement.horizontalDistance() <= CurrentMotion.MAX_SPEED + .002) {
                "Desynchronised hull at ${hull.position()} with ${hull.deltaMovement} after $count turns"
            }
            if (tick == 840) {
                check(count >= 12) {
                    "Completed $count turns at $x, $z with ${hull.deltaMovement}, drive RPM " +
                        machines.map { test.getBlockEntity<BrassCurrentJetBlockEntity>(it.first).speed }
                }
                test.succeed()
            }
        }
    }
}
