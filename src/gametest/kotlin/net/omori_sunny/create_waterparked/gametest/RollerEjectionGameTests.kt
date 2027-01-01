package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import com.simibubi.create.content.logistics.box.PackageEntity
import com.simibubi.create.content.logistics.box.PackageItem
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.phys.AABB
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity
import net.omori_sunny.create_waterparked.content.roller.RollerMomentumAccess
import java.util.function.Consumer

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerEjectionGameTests {
    @JvmStatic
    @GameTest(template = "pool_test")
    fun rejectedEjectionRetriesOnce(test: GameTestHelper) {
        val pos = BlockPos(2, 1, 2)
        test.setBlock(pos, ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST))
        val head = test.getBlockEntity<RollerConveyorBlockEntity>(pos)
        val inventory = checkNotNull(head.inventory)
        val marker = Component.literal("Rejected roller ejection at ${head.blockPos}")
        val expected = ItemStack(Items.GLOW_INK_SAC, 11)
        expected.set(DataComponents.CUSTOM_NAME, marker)
        val load = TransportedItemStack(expected.copy())
        load.beltPosition = .995f
        (load as RollerMomentumAccess).`waterparked$setRollerSpeed`(.125f)
        inventory.addItem(load)

        fun ejected() = test.level.getEntitiesOfClass(ItemEntity::class.java, AABB(head.blockPos).inflate(3.0)) {
            it.item.get(DataComponents.CUSTOM_NAME) == marker
        }
        var attempts = 0
        val veto = Consumer<EntityJoinLevelEvent> { event ->
            val entity = event.entity as? ItemEntity ?: return@Consumer
            if (event.level === test.level && entity.item.get(DataComponents.CUSTOM_NAME) == marker) {
                attempts++
                // A cancelled proposal cannot give another mod ownership of the live deck stack.
                entity.item.shrink(3)
                event.isCanceled = true
            }
        }
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent::class.java, veto)
        try {
            inventory.tick()
        } finally {
            NeoForge.EVENT_BUS.unregister(veto)
        }
        check(attempts == 1 && ejected().isEmpty())
        check(inventory.transportedItems.singleOrNull() === load && ItemStack.matches(expected, load.stack)) {
            "Rejected item spawn lost or mutated the deck's cargo"
        }
        test.runAfterDelay(3) {
            check(inventory.transportedItems.isEmpty())
            check(ItemStack.matches(expected, ejected().single().item))
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerEjectsOneParcel(test: GameTestHelper) = parcel(test, reject = false)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerRetriesRejectedParcel(test: GameTestHelper) = parcel(test, reject = true)

    private fun parcel(test: GameTestHelper, reject: Boolean) {
        val pos = BlockPos(2, 1, 2)
        test.setBlock(pos, ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST))
        val head = test.getBlockEntity<RollerConveyorBlockEntity>(pos)
        val inventory = checkNotNull(head.inventory)
        val marker = "Parcel at ${head.blockPos}"
        val expected = PackageItem.containing(mutableListOf(ItemStack(Items.COPPER_INGOT, 13)))
        PackageItem.addAddress(expected, marker)
        val load = TransportedItemStack(expected.copy())
        load.beltPosition = .995f
        (load as RollerMomentumAccess).`waterparked$setRollerSpeed`(.125f)
        inventory.addItem(load)
        fun delivered() = test.level.getEntitiesOfClass(PackageEntity::class.java, AABB(head.blockPos).inflate(4.0)) {
            PackageItem.getAddress(it.box) == marker
        }
        if (reject) {
            var attempts = 0
            val veto = Consumer<EntityJoinLevelEvent> { event ->
                val parcel = event.entity as? PackageEntity ?: return@Consumer
                if (event.level === test.level && PackageItem.getAddress(parcel.box) == marker) {
                    attempts++
                    PackageItem.clearAddress(parcel.box)
                    event.isCanceled = true
                }
            }
            NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent::class.java, veto)
            try {
                inventory.tick()
            } finally {
                NeoForge.EVENT_BUS.unregister(veto)
            }
            check(attempts == 1 && delivered().isEmpty()) { "Rejected $attempts package spawns" }
            check(inventory.transportedItems.singleOrNull() === load && ItemStack.matches(expected, load.stack))
        } else inventory.tick()

        test.runAfterDelay(3) {
            val parcels = delivered()
            check(inventory.transportedItems.isEmpty() && parcels.size == 1) {
                "One input became ${parcels.size} parcels and ${inventory.transportedItems.size} roller loads"
            }
            check(ItemStack.matches(expected, parcels.single().box))
            test.succeed()
        }
    }
}
