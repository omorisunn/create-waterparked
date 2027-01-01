package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.trains.track.BezierConnection
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelSerializer
import net.createmod.catnip.data.Couple
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.util.FakePlayerFactory
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideRivetSpawner
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.game.contraption.AnchorPeerCurveDataAccess

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RivetBoundsGameTests {
    @JvmStatic
    @GameTest(template = "pool_test")
    fun rivetFirstSave(test: GameTestHelper) {
        val level = test.level
        val left = BlockPos(0, 1, 2)
        val right = BlockPos(4, 1, 2)
        for (pos in listOf(left, right)) {
            test.setBlock(pos.below(), Blocks.STONE)
            test.setBlock(pos, ModBlocks.WATERSLIDE_ANCHOR)
        }
        val a = test.absolutePos(left)
        val b = test.absolutePos(right)
        val start = Vec3.atCenterOf(a).add(.0, 1.5, .0)
        val end = Vec3.atCenterOf(b).add(.0, 1.5, .0)
        val up = Vec3(0.0, 1.0, 0.0)
        val axis = Vec3(1.0, 0.0, 0.0)
        val curve = BezierConnection(Couple.create(a, b), Couple.create(start, end),
            Couple.create(axis, axis.reverse()), Couple.create(up, up), true, false, WaterslideTrackMaterials.WATERSLIDE)
        fun put(pos: BlockPos, peer: BlockPos, connection: BezierConnection) {
            val data = AnchorPeerCurveDataAccess::class.java.cast(level.getBlockEntity(pos))
            data.`waterparked$anchorPeerCurves`()[peer] = connection
        }
        put(a, b, curve)
        put(b, a, curve.secondary())
        val container = checkNotNull(SubLevelContainer.getContainer(level))
        val surface = checkNotNull(WaterslideRivetSpawner.wallFrame(level, curve, .5f, 45f)).first
        val sub = checkNotNull(WaterslideRivetSpawner.tryPlaceOnWall(
            level, curve, .5f, 45f, 90, FakePlayerFactory.getMinecraft(level)
        ))
        try {
            val bounds = SubLevelSerializer.toData(sub, emptyList()).bounds()
            check(surface.x in bounds.minX()..bounds.maxX() && surface.y in bounds.minY()..bounds.maxY() &&
                surface.z in bounds.minZ()..bounds.maxZ()
            ) { "Saved rivet bounds $bounds missed the wall at $surface" }
        } finally {
            container.removeSubLevel(sub, SubLevelRemovalReason.REMOVED)
            WaterslideRivetSpawner.rivetSubIds.remove(sub.uniqueId)
        }
        test.succeed()
    }
}
