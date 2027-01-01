package net.omori_sunny.create_waterparked.gametest

import com.mojang.authlib.GameProfile
import dev.silvergold.simulatedcoasters.track.anchor.CoasterAnchorpointBlock
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.util.FakePlayerFactory
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.attachment.ModSlideAttachments
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentEntry
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentGeometry
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.withSlideCenters
import net.omori_sunny.create_waterparked.game.WaterslideTrackPlacement
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.flow.solver.SlideAnchorClearance
import net.omori_sunny.create_waterparked.game.physics.MainSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation as Water
import net.omori_sunny.create_waterparked.network.SlideEditStamp
import net.omori_sunny.create_waterparked.network.WaterslideHandleEditPayload
import java.util.UUID

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object SlidePlacementGameTests {
    internal fun connect(player: ServerPlayer, from: BlockPos, to: BlockPos) {
        val track = ModItems.WATERSLIDE_TRACK
        player.setItemInHand(MAIN_HAND, ItemStack(track))
        for (p in listOf(from, to)) {
            player.setPos(Vec3.atCenterOf(p.above()))
            val hit = BlockHitResult(Vec3.atBottomCenterOf(p.above()), Direction.UP, p, false)
            check(track.useOn(UseOnContext(player, MAIN_HAND, hit)).consumesAction()) { "Track refused $p" }
            check(WaterslideTrackPlacement.hasAnchorFirstSelection(player.mainHandItem) == (p == from))
        }
        player.setItemInHand(MAIN_HAND, ItemStack.EMPTY)
        val source = player.level().getBlockEntity(from) as WaterslideAnchorBlockEntity
        check(to in source.anchorPeerCurvesView) { "Failed to connect $from to $to" }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "slide_editor")
    fun straightSlideEditAfterSync(test: GameTestHelper) {
        val level = test.level
        val player = FakePlayerFactory.get(level, GameProfile(UUID(873, 847), "StraightEditor"))
        val a = test.absolutePos(BlockPos(3, 4, 9))
        val b = a.east(10)
        val anchors = listOf(a, b)
        fun at(p: BlockPos) = level.getBlockEntity(p) as WaterslideAnchorBlockEntity
        fun stamps() = anchors.flatMap { pos ->
            listOf(
                checkNotNull(SlideEditStamp.capture(level, pos)),
                checkNotNull(SlideEditStamp.captureEdge(level, pos, if (pos == a) b else a)),
                checkNotNull(WaterslideHandleEditPayload.capture(level, pos, true))
            )
        }
        try {
            for (pos in anchors) {
                level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState())
                level.setBlockAndUpdate(pos, ModBlocks.WATERSLIDE_ANCHOR.defaultBlockState()
                    .setValue(CoasterAnchorpointBlock.FACING, Direction.UP))
            }
            connect(player, b, a)
            val fresh = stamps()
            // On a straight leg the reversed handle has two negative zeros.
            // Create serializes them as positive zeros in the anchor update.
            val registries = level.registryAccess()
            val updates = anchors.map { at(it).saveWithFullMetadata(registries) }
            anchors.forEachIndexed { i, pos -> at(pos).loadWithComponents(updates[i], registries) }
            check(stamps() == fresh) { "Sending the straight leg to the editor invalidated its handles" }
            val radius = if (at(a).radius == 1.35f) 1.45f else 1.35f
            val raw = at(a).anchorPeerCurvesView.getValue(b)
            val primary = if (raw.isPrimary) raw else at(b).anchorPeerCurvesView.getValue(a)
            val center = at(a).centerForRadius(radius)
            val preview = if (raw.isPrimary) primary.withSlideCenters(center, null)
                else primary.withSlideCenters(null, center)
            check(stamps() == fresh) { "Rendering a new radius changed the stored slide" }
            check(at(a).editRadius(radius) == null && at(a).radius == radius)
            val committed = at(preview.bePositions.first).anchorPeerCurvesView.getValue(preview.bePositions.second)
            for (index in 0..8) {
                val t = index / 8.0
                check(preview.getPosition(t).distanceToSqr(committed.getPosition(t)) < 1e-10) {
                    "Radius preview jumped on release at t=$t"
                }
            }
            check(fresh.zip(stamps()).none { (old, now) -> SlideEditStamp.matches(old, now) }) {
                "A genuine radius edit must invalidate stale handles at both ends"
            }
        } finally {
            anchors.forEach { level.removeBlock(it, false) }
        }
        test.succeed()
    }

    /** Both legs run west. The downhill end owns the primary, so water
     * travels towards decreasing t on the entire two-leg slide. */
    @JvmStatic
    @GameTest(template = "current_basin", batch = "reverse_slide_placement", timeoutTicks = 260)
    fun reverseSlidePlacement(test: GameTestHelper) {
        val level = test.level
        val player = FakePlayerFactory.get(level, GameProfile(UUID(873, 845), "ReverseSlide"))
        val high = test.absolutePos(BlockPos(13, 4, 9))
        val hub = high.west(5).below()
        val low = hub.west(5).below()
        val mount = hub.east().south(2)
        val anchors = listOf(high, hub, low)
        fun at(p: BlockPos) = level.getBlockEntity(p) as WaterslideAnchorBlockEntity
        fun verify(a: BlockPos, b: BlockPos) {
            val primary = at(a).anchorPeerCurvesView.getValue(b)
            val other = at(b).anchorPeerCurvesView.getValue(a)
            check(primary.isPrimary && !other.isPrimary && SlideAnchorClearance.reciprocal(a, b, primary, other)) {
                "Mismatched curve endpoints $a and $b"
            }
            check(b in at(a).sectorConfigs && a in at(b).sectorConfigs)
        }
        fun clear() {
            level.removeBlock(mount, false)
            for (p in anchors) level.removeBlock(p, false)
        }

        val up = ModBlocks.WATERSLIDE_ANCHOR.defaultBlockState().setValue(CoasterAnchorpointBlock.FACING, Direction.UP)
        for (p in anchors) {
            level.setBlockAndUpdate(p.below(), Blocks.STONE.defaultBlockState())
            level.setBlockAndUpdate(p, up)
        }
        // A reversed primary must never excuse a stale selection.
        val stale = ItemStack(ModItems.WATERSLIDE_TRACK)
        WaterslideTrackPlacement.setAnchorFirstSelection(stale, high)
        player.setItemInHand(MAIN_HAND, stale)
        check(!WaterslideTrackPlacement.commitSecondAnchorOnServer(player, MAIN_HAND, hub, high))
        check(anchors.all { at(it).legCount() == 0 })
        connect(player, high, hub)
        verify(hub, high)
        val type = ModSlideAttachments.SLIDE_DETECTOR
        level.setBlockAndUpdate(mount, type.block.get().defaultBlockState())
        val host = level.getBlockEntity(mount) as SlideAttachmentBlockEntity
        host.bind(SlideAttachmentEntry(type.id.toString(), hub, high, type.site, .25f, 0f))
        fun point(): Vec3 {
            val entry = checkNotNull(host.entry)
            check(entry.curveA == hub && entry.curveB == high && entry.t == .25f)
            fun resolve(a: BlockPos, b: BlockPos) = checkNotNull(
                SlideAttachmentGeometry.resolve(level, a, b, entry.t, entry.angle, mount)
            ).context
            val direct = resolve(hub, high)
            val reverse = resolve(high, hub)
            check(direct.t == entry.t && reverse.t == entry.t && direct.tangent.x > 0)
            check(direct.position.distanceToSqr(reverse.position) < 1e-8)
            check(direct.position.x < hub.x + 3.0) { "Quarter-point detector moved to the opposite end" }
            return direct.position
        }
        point()
        connect(player, hub, low)
        verify(low, hub)
        verify(hub, high)
        val before = point()
        val registries = level.registryAccess()
        for (be in anchors.map(::at) + host) {
            val data = be.saveWithFullMetadata(registries)
            be.loadWithComponents(data, registries)
        }
        verify(low, hub)
        verify(hub, high)
        check(before.distanceToSqr(point()) < 1e-8) { "Detector moved after reloading the slide" }

        at(high).refillWater()
        Water.refresh(level)
        val space = Water.spaceKey(MainSlideSpaceAccess(level))
        fun checkWater(elapsed: Int) {
            val upper = Water.field(SlideEdgeKey(space, hub, high))
            val lower = Water.field(SlideEdgeKey(space, low, hub))
            if (elapsed < 180 && (upper?.wetSpans.isNullOrEmpty() || lower?.wetSpans.isNullOrEmpty())) {
                test.runAfterDelay(2) { checkWater(elapsed + 2) }
                return
            }
            try {
                for (field in listOfNotNull(upper, lower)) {
                    check(field.wetSpans.isNotEmpty() && field.wetSpans.all { it.flowSign == -1 })
                }
                check(upper != null && lower != null && lower.exits.single().velocity.x < 0) {
                    "No westbound jet after reloading reverse-placed anchors"
                }
            } finally {
                clear()
            }
            test.succeed()
        }
        test.runAfterDelay(2) { checkWater(2) }
    }
}
