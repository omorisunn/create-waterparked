package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.logistics.box.PackageStyles
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.border.WorldBorder
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.roller.RollerOutlet

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerBorderGameTests {
    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerBorderFootprints(test: GameTestHelper) {
        // A private border keeps the other tests and any connected clients untouched.
        val border = WorldBorder()
        val loads = PackageStyles.STANDARD_BOXES.map { ItemStack(it) to it.style.width() / 32.0 } +
            (ItemStack(Items.COPPER_INGOT) to .125)
        border.setSize(32.0)
        for (coordinate in listOf(.0, 12_345_678.25, -12_345_678.25)) {
            val center = Vec3(coordinate, .875, -coordinate)
            border.setCenter(center.x, center.z)
            for (side in Direction.Plane.HORIZONTAL) for ((stack, radius) in loads) {
                fun accepts(distance: Double) =
                    RollerOutlet.insideBorder(border, center.relative(side, distance), stack)
                check(accepts(16 - radius))
                check(!accepts(16 - radius + 1.0 / 64))
                check(!accepts(16 + RollerOutlet.NUDGE))
            }
        }
        test.succeed()
    }
}
