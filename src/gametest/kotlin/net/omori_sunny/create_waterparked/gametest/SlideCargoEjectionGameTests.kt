package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.logistics.box.PackageEntity
import com.simibubi.create.content.logistics.box.PackageItem
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.game.cargo.Parcel
import net.omori_sunny.create_waterparked.game.cargo.SlideCargoData
import net.omori_sunny.create_waterparked.game.flow.api.CargoPort
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object SlideCargoEjectionGameTests {
    @JvmStatic
    @GameTest(template = "pool_test")
    fun orphanSlideParcelDropsOnce(test: GameTestHelper) {
        val level = test.level
        val space = FlowSpaceKey.Main(ServerWaterSimulation.epochFor(level), level.dimension().location())
        val data = SlideCargoData.get(level, space)
        val pos = test.absolutePos(BlockPos(2, 2, 2))
        val marker = "Slide at $pos"
        val box = PackageItem.containing(mutableListOf(ItemStack(Items.BRICK, 6)))
        PackageItem.addAddress(box, marker)

        // A broken connection leaves a stored load and no input inventory to return it to.
        val edge = SlideEdgeKey(space, pos.west(), pos.east())
        val port = CargoPort(edge, 1.0, pos.asLong(), 1, 1)
        val parcel = Parcel(data.nextId++, port, edge, 1.0, .0, box.copy(), Vec3.atCenterOf(pos))
        check(data.parcels.putIfAbsent(parcel.id, parcel) == null)
        test.runAfterDelay(3) {
            try {
                val deliveries = level.getEntitiesOfClass(PackageEntity::class.java, test.bounds) {
                    PackageItem.getAddress(it.box) == marker
                }
                check(deliveries.size == 1 && parcel.id !in data.parcels) {
                    "One orphan produced ${deliveries.size} parcels, retained=${parcel.id in data.parcels}"
                }
                check(ItemStack.matches(box, deliveries.single().box))
                test.succeed()
            } finally {
                if (data.parcels.remove(parcel.id, parcel)) data.setDirty()
            }
        }
    }
}
