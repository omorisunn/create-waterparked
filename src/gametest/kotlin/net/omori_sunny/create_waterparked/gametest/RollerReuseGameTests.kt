package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.*

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerReuseGameTests {
    private val roller get() = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
        .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)

    private fun load(offset: Float, stack: ItemStack) = TransportedItemStack(stack).apply {
        beltPosition = offset
        prevBeltPosition = offset
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerPlotReused(test: GameTestHelper) = cycle(test, BlockPos(1, 2, 2), 3)

    @JvmStatic
    @GameTest(template = "roller_span")
    fun rollerPlotReusedAcrossChunks(test: GameTestHelper) {
        val start = test.absolutePos(BlockPos.ZERO)
        val head = BlockPos((15 - start.x) and 15, 2, 2)
        check(ChunkPos(test.absolutePos(head)) != ChunkPos(test.absolutePos(head.east())))
        cycle(test, head, 12)
    }

    private fun cycle(test: GameTestHelper, head: BlockPos, length: Int) {
        val level = test.level
        val container = checkNotNull(SubLevelContainer.getContainer(level))
        repeat(length) { test.setBlock(head.east(it), roller) }
        var previous: BlockPos? = null
        for ((round, index) in listOf(1, length - 1, 0, 0, 1).withIndex()) {
            val source = test.getBlockEntity(head) as RollerConveyorBlockEntity
            val pivot = head.east(index)
            val id = test.absolutePos(pivot)
            val fee = ItemStack(AllBlocks.SHAFT.get().asItem())
            check(RollerHinge.install(level, id, roller, test.makeMockPlayer(GameType.SURVIVAL), fee, Direction.NORTH))
            val incoming = checkNotNull(source.inventory)
            if (round == 0) {
                incoming.addItem(load(.375f, ItemStack(Items.IRON_INGOT, 3)))
                incoming.addItem(load(1.375f, ItemStack(Items.GOLD_INGOT, 2)).apply {
                    (this as RollerMomentumAccess).`waterparked$setDeckLane`(1)
                })
            }
            RollerHingeTilt.tryAssemble(level, source)
            val shaft = test.getBlockEntity(pivot) as? RollerWorldShaftBlockEntity
                ?: error("Assembly failed at $id, round=$round, length=$length")
            val sub = container.getSubLevel(checkNotNull(shaft.runId)) as ServerSubLevel
            val start = test.absolutePos(head)
            val bounds = sub.boundingBox()
            check(kotlin.math.abs(bounds.minX() - start.x) < 1e-5 &&
                kotlin.math.abs(bounds.maxX() - start.x - length) < 1e-5
            ) { "Reused plot kept stale bounds $bounds at $start, round=$round" }
            val centre = sub.plot.centerBlock
            val first = centre.west(index)
            val view = level.getChunkAt(first)
            val actual = container.getChunk(ChunkPos(first))
            if (previous != null) check(previous == centre) { "Expected the same plot to be reused" }
            check(view === actual) { "Stale plot chunk at $first, round=$round" }
            val deck = level.getBlockEntity(first) as RollerConveyorBlockEntity
            check(deck.deckLength == length && deck.hingeSub == sub.uniqueId.toString())
            if (length > 9 && (index == 0 || index == length - 1)) {
                check(ChunkPos(first) != ChunkPos(first.east(length - 1)))
                val last = first.east(length - 1)
                check(level.getChunkAt(last) === container.getChunk(ChunkPos(last)))
            }
            val cargo = checkNotNull(deck.inventory)
            cargo.write(level.registryAccess())
            check(cargo.transportedItems.size == 2)
            val iron = cargo.transportedItems.single { it.stack.`is`(Items.IRON_INGOT) }
            check(iron.stack.count == round + 3)
            iron.stack.grow(1)
            test.setBlock(pivot, Blocks.AIR)
            check(sub.isRemoved)
            val restored = test.getBlockEntity(head) as RollerConveyorBlockEntity
            check(restored.deckLength == length && !restored.hingeAssembled())
            val inventory = checkNotNull(restored.inventory)
            inventory.write(level.registryAccess())
            val items = inventory.transportedItems
            check(items.size == 2 && items.any { it.stack.`is`(Items.IRON_INGOT) && it.stack.count == round + 4 })
            check(items.any { it.stack.`is`(Items.GOLD_INGOT) && inventory.faceOf(it) == RollerDeckFace.LOWER })
            check(level.getEntitiesOfClass(ItemEntity::class.java, test.bounds).isEmpty())
            previous = centre
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerIncompleteAssembly(test: GameTestHelper) {
        val head = BlockPos(1, 2, 2)
        val level = test.level
        repeat(3) { test.setBlock(head.east(it), roller) }
        val source = test.getBlockEntity(head) as RollerConveyorBlockEntity
        val run = List(3) { source.blockPos.east(it) }
        val pivot = run.last()
        val fee = ItemStack(AllBlocks.SHAFT.get().asItem())
        check(RollerHinge.install(level, pivot, roller, test.makeMockPlayer(GameType.SURVIVAL), fee, Direction.NORTH))
        val state = level.getBlockState(pivot)
        val inventory = checkNotNull(source.inventory)
        inventory.addItem(load(.375f, ItemStack(Items.IRON_INGOT, 3)))
        inventory.addItem(load(1.375f, ItemStack(Items.GOLD_INGOT, 2)).apply {
            (this as RollerMomentumAccess).`waterparked$setDeckLane`(1)
        })
        val gathered = SubLevelAssemblyHelper.gatherConnectedBlocks(
            source.blockPos, level, 8
        ) { _, _, _, block, _ -> block.block is RollerConveyorBlock }
        // Simulate a stale plot whose previous hinge sat one cell nearer the head.
        val sub = RollerSubLevelScope.around {
            SubLevelAssemblyHelper.assembleBlocks(level, run[1], run, checkNotNull(gathered.boundingBox()))
        }
        val chain = RollerHingeTilt.plotChain(run, sub.plot.centerBlock, pivot)
        check(RollerHingeTilt.claimPlot(level, sub, source, chain, pivot, state, 2) == null)
        check(sub.isRemoved)
        val restored = test.getBlockEntity(head) as RollerConveyorBlockEntity
        check(restored !== source && restored.deckLength == 3 && !restored.hingeAssembled())
        check(restored.hingeRetryAt > level.gameTime && restored.hingePivot == pivot)
        val cargo = checkNotNull(restored.inventory)
        cargo.write(level.registryAccess())
        check(cargo.transportedItems.size == 2)
        check(cargo.transportedItems.any { it.stack.`is`(Items.IRON_INGOT) && it.stack.count == 3 })
        check(cargo.transportedItems.any { it.stack.`is`(Items.GOLD_INGOT) && it.stack.count == 2 &&
            cargo.faceOf(it) == RollerDeckFace.LOWER })
        RollerHingeTilt.tryAssemble(level, restored)
        check(test.getBlockEntity<RollerConveyorBlockEntity>(head) === restored)
        check(level.getEntitiesOfClass(ItemEntity::class.java, test.bounds).isEmpty())
        test.succeed()
    }
}
