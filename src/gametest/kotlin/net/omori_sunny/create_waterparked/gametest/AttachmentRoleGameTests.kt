package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.trains.track.BezierConnection
import net.createmod.catnip.data.Couple
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.attachment.ModSlideAttachments
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentEntry
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentManager
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentType
import net.omori_sunny.create_waterparked.content.attachment.detector.DetectorAttachment
import net.omori_sunny.create_waterparked.content.attachment.logistics.PortInventory
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.game.contraption.AnchorPeerCurveDataAccess
import net.omori_sunny.create_waterparked.game.flow.api.*

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object AttachmentRoleGameTests {
    @JvmStatic
    @GameTest(template = "pool_test", batch = "attachment_roles")
    fun attachmentRebindDuringTransfer(test: GameTestHelper) {
        val level = test.level
        val manager = SlideAttachmentManager
        val row = BlockPos(0, 1, 2)
        val a = test.absolutePos(row)
        val b = a.east(4)
        for (pos in listOf(row, row.east(4))) {
            test.setBlock(pos.below(), Blocks.STONE)
            test.setBlock(pos, ModBlocks.WATERSLIDE_ANCHOR)
        }
        val dir = Vec3(1.0,.0,.0)
        val up = Vec3(.0,1.0,.0)
        fun centre(p: BlockPos) = Vec3.atCenterOf(p).add(.0,1.5,.0)
        val curve = BezierConnection(Couple.create(a,b), Couple.create(centre(a),centre(b)),
            Couple.create(dir,dir.reverse()), Couple.create(up,up), true, false, WaterslideTrackMaterials.WATERSLIDE)
        fun anchors(p: BlockPos) = AnchorPeerCurveDataAccess::class.java.cast(level.getBlockEntity(p))
            .`waterparked$anchorPeerCurves`()
        anchors(a)[b] = curve
        anchors(b)[a] = curve.secondary()
        val hosts = ArrayList<SlideAttachmentBlockEntity>()
        fun binding(type: SlideAttachmentType, t: Float) =
            SlideAttachmentEntry(type.id.toString(), a, b, type.site, t, 0f)
        fun add(type: SlideAttachmentType, p: BlockPos, t: Float): SlideAttachmentBlockEntity {
            test.setBlock(p, type.block.get())
            val host = test.getBlockEntity(p) as SlideAttachmentBlockEntity
            host.bind(binding(type,t))
            hosts.add(host)
            return host
        }
        val space = FlowSpaceKey.Main(1L, level.dimension().location())
        val edge = SlideEdgeKey(space, a, b)
        val oldLookup = manager.arcAt
        var field: SlideSurfaceField? = SlideSurfaceField(edge,4.0,1L,emptyList(),2L,3L)
        fun token(be: SlideAttachmentBlockEntity) = CargoPort(edge,be.entry!!.t*4.0,be.blockPos.asLong(),
            checkNotNull(field).geometryRev,be.bindingRev)
        try {
            val input = add(ModSlideAttachments.SLIDE_INJECTOR, row.east().above(),.25f)
            val output = add(ModSlideAttachments.SLIDE_EXTRACTOR, row.east(3).above(),.75f)
            val button = add(ModSlideAttachments.SLIDE_DETECTOR, row.east(2).above(),.5f)
            val other = add(ModSlideAttachments.SLIDE_ACCELERATOR, row.east(2).above(2),.5f)
            val player = test.makeMockPlayer(GameType.SURVIVAL)
            val detector = button.attachment() as DetectorAttachment
            detector.cross(level,button,player,.0,.0)
            detector.cross(level,button,player,.0,.0)
            check(DetectorAttachment.riders(detector.data) == 1)
            val initial = other.activeAttachment
            manager.endPass(player)
            check(other.activeAttachment === initial)
            detector.cross(level,button,player,.0,.0)
            check(DetectorAttachment.riders(detector.data) == 2)

            val seen = ArrayList<Float>()
            val view = SlideFlowReadView { if (it == edge) field else null }
            manager.arcAt = { _, t -> seen.add(t); t*4.0 }
            manager.updatePorts(level,space,view)
            val firstPass = seen.toList()
            check(firstPass.sorted() == listOf(.25f,.75f)) { "Unexpected ports $firstPass" }
            check(input.getBehaviour(PortInventory.TYPE).input)
            check(!output.getBehaviour(PortInventory.TYPE).input)
            val first = token(input)
            val second = token(output)
            check(manager.livePort(level,first) && manager.livePort(level,second))
            seen.clear()
            manager.updatePorts(level,space,view)
            check(seen == firstPass)
            val last = if (firstPass.last() == .25f) input else output
            val previous = token(last)
            // A callback replaces a later binding with a new binding on the *same* edge.
            seen.clear()
            manager.arcAt = { _, t ->
                if (seen.isEmpty()) last.bind(binding(checkNotNull(last.type()),.625f))
                seen.add(t)
                t*4.0
            }
            manager.updatePorts(level,space,view)
            check(seen == listOf(firstPass.first()) && !manager.livePort(level,previous))
            val replaced = token(last)
            check(!manager.livePort(level,replaced))
            manager.arcAt = { _, t -> t*4.0 }
            manager.updatePorts(level,space,view)
            check(manager.livePort(level,replaced))
            field = SlideSurfaceField(edge,4.0,2L,emptyList(),3L,4L)
            manager.updatePorts(level,space,view)
            check(!manager.livePort(level,replaced))
            val next = token(last)
            check(manager.livePort(level,next))
            manager.unregister(last)
            manager.updatePorts(level,space,view)
            check(!manager.livePort(level,next))
            manager.register(last)
            manager.updatePorts(level,space,view)
            check(manager.livePort(level,next))
            field = null
            manager.updatePorts(level,space,view)
            check(!manager.livePort(level,next))
        } finally {
            manager.arcAt = oldLookup
            hosts.forEach(manager::unregister)
            anchors(a).remove(b)
            anchors(b).remove(a)
        }
        test.succeed()
    }
}
