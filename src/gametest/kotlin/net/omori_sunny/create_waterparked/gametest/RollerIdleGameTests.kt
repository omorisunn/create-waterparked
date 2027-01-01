package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import io.netty.buffer.Unpooled
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.ComparatorBlock
import net.minecraft.world.level.block.entity.ComparatorBlockEntity
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.neoforged.neoforge.items.ItemHandlerHelper
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerIdleGameTests {
    private val head = BlockPos(1, 1, 2)
    private val state get() = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
        .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerIdleSnapshots(test: GameTestHelper) {
        repeat(3) { test.setBlock(head.east(it), state) }
        val owner = test.getBlockEntity<RollerConveyorBlockEntity>(head)
        val registry = test.level.registryAccess()
        val comparator = head.north()
        test.setBlock(comparator.below(), Blocks.STONE)
        test.setBlock(comparator, Blocks.COMPARATOR.defaultBlockState().setValue(ComparatorBlock.FACING, Direction.SOUTH))
        fun output() = test.getBlockEntity<ComparatorBlockEntity>(comparator).outputSignal
        fun replica() = (ModBlocks.ROLLER_CONVEYOR.newBlockEntity(owner.blockPos, state) as RollerConveyorBlockEntity)
            .apply { setLevel(test.level) }

        test.runAfterDelay(4) {
            check(owner.isController && owner.deckLength == 3)
            repeat(3) { offset ->
                val segment = test.getBlockEntity<RollerConveyorBlockEntity>(head.east(offset))
                check(segment.deckController() === owner && segment.deckInventory == null)
            }
            val idle = owner.getUpdateTag(registry)
            val idleSave = owner.saveWithFullMetadata(registry)
            check(!idle.contains("Inventory") && !idleSave.contains("Inventory") && owner.deckInventory == null) {
                "An unused controller created cargo during placement, ticking or serialization"
            }
            val mirror = replica()
            mirror.readClient(idle, registry)
            check(mirror.isController && mirror.deckInventory == null)
            val restored = replica()
            restored.loadWithComponents(idleSave, registry)
            check(restored.deckInventory == null)

            // Explicit capability access still materializes the traditional inventory.
            val handler = checkNotNull(owner.handler())
            val legacy = owner.getUpdateTag(registry)
            check(legacy.getCompound("Inventory").contains("Items"))
            mirror.readClient(legacy, registry)
            val loads = checkNotNull(mirror.deckInventory)
            check(!loads.hasCargo())
            check(ItemHandlerHelper.calcRedstoneFromInventory(handler) == 0 && output() == 0)
            check(handler.insertItem(0, ItemStack(Items.COPPER_INGOT, 64), false).isEmpty)
            val full = owner.getUpdateTag(registry)
            val firstId = full.getCompound("Inventory").getIntArray("LoadIds").single()
            mirror.readClient(full, registry)
            check(loads.transportedItems.single().stack.count == 64 && loads.trackedLoadCount == 1)
            check(ItemHandlerHelper.calcRedstoneFromInventory(handler) == 15)

            test.runAfterDelay(3) {
                if (state.hasAnalogOutputSignal()) check(output() > 0)
                check(handler.extractItem(0, 64, false).count == 64)
                check(ItemHandlerHelper.calcRedstoneFromInventory(handler) == 0)
                val used = owner.getUpdateTag(registry)
                check(used.getCompound("Inventory").getInt("NextLoadId") > firstId)
                mirror.readClient(used, registry)
                check(!loads.hasCargo() && loads.trackedLoadCount == 0)

                // A replacement at the same position can send a pristine keyframe.
                mirror.readClient(full, registry)
                loads.lazyClientItem = loads.transportedItems.single().copy()
                val revision = loads.renderRevision
                mirror.readClient(idle, registry)
                check(!loads.hasCargo() && loads.trackedLoadCount == 0 && loads.lazyClientItem == null)
                check(loads.renderRevision > revision)
                test.runAfterDelay(3) {
                    check(output() == 0 && ItemHandlerHelper.calcRedstoneFromInventory(handler) == 0)
                    check(handler.insertItem(0, ItemStack(Items.IRON_INGOT, 4), false).isEmpty)
                    val next = owner.getUpdateTag(registry)
                    check(next.getCompound("Inventory").getIntArray("LoadIds").single() > firstId)
                    mirror.readClient(next, registry)
                    check(loads.transportedItems.single().stack.item == Items.IRON_INGOT)
                    test.succeed()
                }
            }
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerIdleLegacySave(test: GameTestHelper) {
        test.setBlock(head, state)
        val owner = test.getBlockEntity<RollerConveyorBlockEntity>(head)
        val registry = test.level.registryAccess()
        checkNotNull(owner.inventory)
        val legacy = owner.saveWithFullMetadata(registry)
        check(legacy.getCompound("Inventory").size() == 5)

        fun restore(tag: CompoundTag = legacy, eager: Boolean = false) =
            (ModBlocks.ROLLER_CONVEYOR.newBlockEntity(owner.blockPos, state) as RollerConveyorBlockEntity).apply {
                setLevel(test.level)
                if (eager) checkNotNull(inventory)
                loadWithComponents(tag, registry)
            }
        val clean = restore()
        check(clean.deckInventory == null && !clean.saveWithFullMetadata(registry).contains("Inventory"))
        fun retain(edit: CompoundTag.() -> Unit) =
            checkNotNull(restore(legacy.copy().apply { getCompound("Inventory").edit() }).deckInventory)
        check(!retain { putBoolean("PositiveOrder", false) }.positiveOrder)
        check(retain { putInt("NextLoadId", 42) }.write(registry).getInt("NextLoadId") == 42)
        retain { putIntArray("LoadIds", intArrayOf(1)) }
        retain { putLong("Extension", 4L) }
        retain { putLong("NextLoadId", 1L) }
        retain { putByte("PositiveOrder", 2) }
        retain { putInt("SyncTick", 4) }
        retain { put("LoadIds", ListTag()) }
        retain { putIntArray("Items", intArrayOf()) }
        val stack = TransportedItemStack(ItemStack(Items.GOLD_INGOT, 3))
        val cargo = stack.serializeNBT(registry)
        val unassigned = retain { put("Items", ListTag().apply { add(cargo) }) }
        check(unassigned.transportedItems.single().stack.count == 3)
        check(retain { put("LazyItem", cargo) }.lazyClientItem?.stack?.count == 3)

        // An inventory may already be held by an automation capability when data is reapplied.
        val active = checkNotNull(clean.inventory)
        active.lazyClientItem = stack
        clean.loadWithComponents(legacy, registry)
        check(clean.deckInventory === active && active.lazyClientItem == null)
        val handler = checkNotNull(clean.handler())
        check(handler.insertItem(0, ItemStack(Items.GOLD_INGOT, 3), false).isEmpty)
        check(clean.getUpdateTag(registry).getCompound("Inventory").getIntArray("LoadIds").single() == 1)
        check(handler.extractItem(0, 3, false).count == 3)
        val used = clean.saveWithFullMetadata(registry)
        check(used.getCompound("Inventory").getInt("NextLoadId") == 2 && restore(used).deckInventory != null)
        if (System.getenv("WATERPARKED_ROLLER_BENCH") == "1") {
            check(restore(eager = true).deckInventory != null)
            benchmarkRollers("idle legacy load", 128) { optimized ->
                var sum = 0
                repeat(128) { sum += restore(eager = !optimized).deckLength }
                sum
            }
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerIdleFormerHead(test: GameTestHelper) {
        repeat(2) { test.setBlock(head.east(it), state) }
        val registry = test.level.registryAccess()
        val owner = test.getBlockEntity<RollerConveyorBlockEntity>(head)
        val member = test.getBlockEntity<RollerConveyorBlockEntity>(head.east())
        val mirror = ModBlocks.ROLLER_CONVEYOR.newBlockEntity(member.blockPos, state) as RollerConveyorBlockEntity
        mirror.setLevel(test.level)
        mirror.readClient(owner.getUpdateTag(registry).apply {
            putString("HingeSub", "former")
            putFloat("HingeAngle", 30f)
            putBoolean("HingeLocked", false)
        }, registry)
        check(mirror.isController && mirror.deckInventory == null && !mirror.hingeLocked)
        mirror.readClient(member.getUpdateTag(registry), registry)
        check(!mirror.isController && mirror.deckInventory == null)
        check(mirror.hingeSub.isEmpty() && mirror.hingeAngle == 0f && mirror.hingeLocked)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerIdlePackets(test: GameTestHelper) {
        test.setBlock(head, state)
        val owner = test.getBlockEntity<RollerConveyorBlockEntity>(head)
        val registry = test.level.registryAccess()
        val idle = owner.getUpdateTag(registry)
        // The old writer called the inventory getter even on unused rows.
        checkNotNull(owner.inventory)
        val before = owner.getUpdateTag(registry)
        check(before.contains("Inventory") && before.copy().apply { remove("Inventory") } == idle)
        val bytes = wireBytes(before)
        val reduced = wireBytes(idle)
        check(reduced < bytes)
        if (System.getenv("WATERPARKED_ROLLER_BENCH") == "1") {
            fun replica(tag: CompoundTag) = (ModBlocks.ROLLER_CONVEYOR.newBlockEntity(owner.blockPos, state)
                as RollerConveyorBlockEntity).apply {
                setLevel(test.level)
                readClient(tag, registry)
            }
            val cold = replica(idle)
            val warm = replica(before)
            check(cold.deckInventory == null && warm.deckInventory != null)
            println("Roller idle update, uncompressed NBT: $bytes B -> $reduced B")
            for (save in listOf(false, true)) {
                val kind = if (save) "save" else "update"
                benchmarkRollers("idle $kind", 512) { optimized ->
                    val target = if (optimized) cold else warm
                    var sum = 0
                    repeat(512) {
                        val tag = if (save) target.saveWithFullMetadata(registry) else target.getUpdateTag(registry)
                        sum += tag.getInt("Length")
                    }
                    sum
                }
            }
            benchmarkRollers("idle initial read", 128) { optimized ->
                val packet = if (optimized) idle else before
                var sum = 0
                repeat(128) { sum += replica(packet).deckLength }
                sum
            }
        }
        test.succeed()
    }

    private fun wireBytes(tag: CompoundTag): Int {
        val buffer = FriendlyByteBuf(Unpooled.buffer())
        try {
            buffer.writeNbt(tag)
            return buffer.writerIndex()
        } finally {
            buffer.release()
        }
    }
}
