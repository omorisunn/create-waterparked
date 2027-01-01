package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import com.sun.management.ThreadMXBean
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity
import net.omori_sunny.create_waterparked.content.roller.RollerDeckInventory
import java.lang.management.ManagementFactory

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerSlotLookupGameTests {
    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerPendingSlotReads(test: GameTestHelper) {
        val cell = BlockPos(2, 1, 2)
        test.setBlock(cell, ModBlocks.ROLLER_CONVEYOR)
        val deck = test.getBlockEntity<RollerConveyorBlockEntity>(cell)
        for (length in listOf(4, 16, 64)) {
            val inventory = RollerDeckInventory(deck)
            val pending = ArrayList<TransportedItemStack>()
            val loads = inventory.transportedItems
            repeat(length) { index ->
                val load = TransportedItemStack(ItemStack(Items.COPPER_INGOT, index + 1))
                load.beltPosition = index + .5f
                loads.add(load)
            }
            // The controller has not ticked yet. Every extraction must be visible to
            // the next hopper immediately, even in the middle of a batch.
            for (removed in 0..length) {
                for (i in loads.indices) {
                    val expected = loads[i].takeUnless { it in pending }
                    check(inventory.getStackAtOffset(i) === expected)
                    var visited: TransportedItemStack? = null
                    inventory.applyToEachWithin(i + .5f, .5f) {
                        check(visited == null)
                        visited = it
                        null
                    }
                    check(visited === expected)
                }
                if (removed == 0 || removed == 1 || removed == length / 2) {
                    benchmarkRollers("slot, $length loads, $removed pending", 8192) { optimized ->
                        var sum = 0
                        repeat(8192 / length) {
                            for (i in loads.indices) {
                                val load = if (optimized) inventory.getStackAtOffset(i) else previous(loads, pending, i)
                                sum += load?.stack?.count ?: 0
                            }
                        }
                        sum
                    }
                }
                if (removed < length) {
                    val next = loads[(2 * removed) % length + if (removed < length / 2) 0 else 1]
                    pending.add(next)
                    inventory.removeItem(next)
                }
            }
        }
        test.succeed()
    }

    private fun previous(loads: List<TransportedItemStack>, pending: List<TransportedItemStack>,
                         slot: Int): TransportedItemStack? {
        val min = slot.toFloat()
        val max = slot + 1f
        for (load in loads) {
            if (load in pending) continue
            val at = load.beltPosition
            if (at > max) continue
            if (at > min || slot == 0 && at == 0f) return load
        }
        return null
    }
}

/** Optional developer measurements. Keep timing thresholds out of the regression suite. */
internal fun benchmarkRollers(name: String, calls: Int, run: (Boolean) -> Int) {
    if (System.getenv("WATERPARKED_ROLLER_BENCH") != "1") return
    val bean = ManagementFactory.getThreadMXBean() as ThreadMXBean
    check(bean.isThreadCpuTimeEnabled && bean.isThreadAllocatedMemoryEnabled)
    val expected = run(false)
    repeat(16) { check(run(true) == expected && run(false) == expected) }
    val cpu = Array(2) { LongArray(11) }
    val bytes = Array(2) { LongArray(11) }
    for (round in 0..10) for (turn in 0..1) {
        val mode = (round + turn) % 2
        val allocated = bean.currentThreadAllocatedBytes
        val start = bean.currentThreadCpuTime
        val result = run(mode == 1)
        cpu[mode][round] = (bean.currentThreadCpuTime - start) / calls
        bytes[mode][round] = (bean.currentThreadAllocatedBytes - allocated) / calls
        check(result == expected)
    }
    val medians = cpu.indices.joinToString(" -> ") { "${cpu[it].sorted()[5]} ns, ${bytes[it].sorted()[5]} B" }
    println("Roller $name, reference -> optimized, $medians")
}
