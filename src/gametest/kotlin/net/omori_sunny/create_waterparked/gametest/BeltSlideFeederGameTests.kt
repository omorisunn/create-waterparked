package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import com.simibubi.create.content.logistics.box.PackageEntity
import com.simibubi.create.content.logistics.box.PackageItem
import com.simibubi.create.content.trains.track.BezierConnection
import net.createmod.catnip.data.Couple
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.game.physics.BeltSlideFeeder
import net.omori_sunny.create_waterparked.game.physics.MainSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.PlayerSlideController

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object BeltSlideFeederGameTests {
    @JvmStatic
    @GameTest(template = "pool_test")
    fun feederTransfersOneParcel(test: GameTestHelper) {
        val level = test.level
        val pos = BlockPos(1, 1, 2)
        test.setBlock(pos, ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST))
        val deck = test.getBlockEntity<RollerConveyorBlockEntity>(pos)
        deck.setSpeed(-64f)
        val inventory = checkNotNull(deck.inventory)
        val marker = "Feeder at ${deck.blockPos}"
        val box = PackageItem.containing(mutableListOf(ItemStack(Items.SLIME_BALL, 5)))
        PackageItem.addAddress(box, marker)
        inventory.transportedItems.add(TransportedItemStack(box.copy()).also { it.beltPosition = .875f })

        val a = deck.blockPos.east()
        val b = a.east(2)
        val entry = Vec3.atCenterOf(a)
        val axis = Vec3(1.0, .0, .0)
        val up = Vec3(.0, 1.0, .0)
        val curve = BezierConnection(Couple.create(a, b), Couple.create(entry, Vec3.atCenterOf(b)),
            Couple.create(axis, axis.reverse()), Couple.create(up, up), true, false, WaterslideTrackMaterials.WATERSLIDE)
        val mouth = PlayerSlideController.SlideMouth(MainSlideSpaceAccess(level), entry, entry, axis, 1f, curve, true)

        // Seed just this inlet, then release the snapshot before the next global feeder scan.
        BeltSlideFeeder.unload(level)
        try {
            repeat(2) { BeltSlideFeeder.tick(level) { listOf(mouth) } }
        } finally {
            BeltSlideFeeder.unload(level)
        }
        val parcels = level.getEntitiesOfClass(PackageEntity::class.java, test.bounds) {
            PackageItem.getAddress(it.box) == marker
        }
        check(inventory.transportedItems.isEmpty() && parcels.size == 1) {
            "Two feeder scans left ${inventory.transportedItems.size} loads and ${parcels.size} deliveries"
        }
        check(ItemStack.matches(box, parcels.single().box))
        test.succeed()
    }
}
