package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.AllEntityTypes
import com.simibubi.create.content.contraptions.ControlledContraptionEntity
import com.simibubi.create.content.contraptions.bearing.MechanicalBearingBlockEntity
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity
import com.simibubi.create.content.trains.track.BezierConnection
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper.AssemblyTransform
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason
import dev.silvergold.simulatedcoasters.track.assembly.CoasterBezierAssemblyRotationFix
import dev.silvergold.simulatedcoasters.track.CoasterPeerCurveHandleLengths as Handles
import net.createmod.catnip.data.Couple
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.NbtUtils
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket
import net.minecraft.server.level.ServerEntity
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.attachment.ModSlideAttachments
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentEntry
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentManager
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity as Anchor
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.physics.ContraptionSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.ContraptionSlideSpaces
import net.omori_sunny.create_waterparked.game.physics.SubSlideSpaceAccess
import org.joml.Vector3d

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object MovingAnchorGameTests {
    private fun edge(a: BlockPos, b: BlockPos): BezierConnection {
        val up = Vec3(0.0, 1.0, 0.0)
        val tangent = Vec3(1.0, 0.0, 0.0)
        return BezierConnection(Couple.create(a, b),
            Couple.create(Vec3.atCenterOf(a).add(.0, 4.0, .0), Vec3.atCenterOf(b).add(.0, 4.0, .0)),
            Couple.create(tangent, tangent.reverse()), Couple.create(up, up), true, false, WaterslideTrackMaterials.WATERSLIDE)
    }

    private fun tag(curve: BezierConnection, radius: Float, wall: BlockPos? = null): CompoundTag {
        val peer = curve.bePositions.second.asLong()
        val leg = CompoundTag().apply {
            putLong("Peer", peer)
            put("Bezier", curve.write(curve.bePositions.first))
            putDouble("HLo", 1.25)
            putDouble("HHi", 2.5)
        }
        val config = WaterslideSectorConfig.defaultConfig().apply { startAngle = 57f }
        val sector = CompoundTag().apply {
            putLong("Peer", peer)
            put("Config", CompoundTag().also(config::write))
        }
        return CompoundTag().apply {
            putInt("SlideGeometryVersion", 2)
            putFloat("Radius", radius)
            put("AnchorPeerCurves", ListTag().apply { add(leg) })
            put("SectorConfigs", ListTag().apply { add(sector) })
            if (wall != null) {
                val tile = Blocks.CYAN_GLAZED_TERRACOTTA.defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
                val fixed = CompoundTag().apply {
                    putLong("Peer", peer)
                    putLong("Cell", wall.asLong())
                    putInt("Id", 1)
                    put("State", NbtUtils.writeBlockState(tile))
                    putBoolean("FixedCell", true)
                }
                val old = fixed.copy().apply {
                    putLong("Cell", wall.above().asLong())
                    putInt("Id", 2)
                    remove("FixedCell")
                }
                put("GhostBlocks", ListTag().apply { add(fixed); add(old) })
            }
        }
    }

    private fun checkWall(anchor: Anchor, peer: BlockPos, cell: BlockPos, facing: Direction) {
        val entries = anchor.ghostBlocksForPeer(peer)
        check(entries.size == 2)
        val fixed = entries.single { it.fixedCell }
        check(fixed.cell == cell) { "Expected wall at $cell, got ${fixed.cell}" }
        check(fixed.state.getValue(BlockStateProperties.HORIZONTAL_FACING) == facing)
        check(!entries.single { it.id == 2 }.fixedCell)
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun movingAnchorAddressRoundTrip(test: GameTestHelper) {
        // Packed order reverses when Z crosses zero. x/y/z may already be the new
        // position (Sable), or absent entirely (Create structure data).
        val a = BlockPos(8, 40, 53)
        val b = a.south(6)
        val local = BlockPos(0, 2, -3)
        val peer = local.south(6)
        val original = tag(edge(a, b), 3.8f, a.east().above())
        val before = original.copy()
        check(Anchor.relocatedAnchorTag(original, a) === original)
        val moved = Anchor.relocatedAnchorTag(original, local)
        check(before == original)
        val leg = moved.getList("AnchorPeerCurves", 10).getCompound(0)
        check(leg.getLong("Peer") == peer.asLong())
        check(leg.getDouble("HLo") == 2.5 && leg.getDouble("HHi") == 1.25)
        check(moved.getList("SectorConfigs", 10).getCompound(0).getLong("Peer") == peer.asLong())
        val wall = moved.getList("GhostBlocks", 10)
        check(wall.getCompound(0).getLong("Cell") == local.east().above().asLong())
        check(wall.getCompound(1).getLong("Cell") == a.east().above(2).asLong())
        check(Anchor.relocatedAnchorTag(moved, local) === moved)
        check(Anchor.relocatedAnchorTag(moved, a) == original)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun movingSableSlideOnce(test: GameTestHelper) {
        val level = test.level
        val a = BlockPos(-196, 51, 905)
        val b = a.east(8)
        for ((angle, rotation) in listOf(0 to Rotation.NONE, 2 to Rotation.CLOCKWISE_180)) {
            val target = test.absolutePos(BlockPos(5 + 4 * angle, 2, 5 + 2 * angle))
            val move = AssemblyTransform(a, target, angle, rotation, level)
            val peer = move.apply(b)
            val curve = edge(a, b)
            fun place(pos: BlockPos, data: CompoundTag): Anchor {
                level.setBlockAndUpdate(pos.below(), Blocks.IRON_BLOCK.defaultBlockState())
                level.setBlockAndUpdate(pos, ModBlocks.WATERSLIDE_ANCHOR.defaultBlockState())
                return (level.getBlockEntity(pos) as Anchor).apply { loadWithComponents(data, level.registryAccess()) }
            }
            val wall = a.offset(3, 4, -2)
            val start = place(target, tag(curve, 3.8f, wall))
            val end = place(peer, tag(curve.secondary(), 1.65f, wall))
            CoasterBezierAssemblyRotationFix.afterMoveBlocks(level, move, listOf(a, b))
            val leg = start.anchorPeerCurvesView.getValue(peer)
            check(end.anchorPeerCurvesView.containsKey(target))
            check(start.sectorConfigs.getValue(peer).startAngle == 57f)
            checkWall(start, peer, move.apply(wall), rotation.rotate(Direction.NORTH))
            checkWall(end, target, move.apply(wall), rotation.rotate(Direction.NORTH))
            check(leg.bePositions.second == peer)
            check(Handles.getLengthAtEndpoint(leg, 0) == 1.25 && Handles.getLengthAtEndpoint(leg, 1) == 2.5)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun movingBearingSlide(test: GameTestHelper) {
        val level = test.level
        val base = BlockPos(9, 1, 9)
        val pivot = test.absolutePos(base.above())
        val left = BlockPos(-4, 1, 0)
        val right = BlockPos(4, 1, 0)
        val a = pivot.offset(left)
        val b = pivot.offset(right)
        fun anchor(pos: BlockPos) = level.getBlockEntity(pos) as Anchor
        test.setBlock(base, AllBlocks.MECHANICAL_BEARING.defaultState.setValue(BlockStateProperties.FACING, Direction.UP))
        val bearing = level.getBlockEntity(pivot.below()) as MechanicalBearingBlockEntity
        val glue = SuperGlueEntity(level, SuperGlueEntity.span(a.below(), b))
        try {
            for (x in -4..4) test.setBlock(base.offset(x, 1, 0), Blocks.IRON_BLOCK)
            val bc = edge(a, b)
            val wall = a.offset(3, 4, -2)
            for (pos in listOf(a, b)) {
                level.setBlockAndUpdate(pos, ModBlocks.WATERSLIDE_ANCHOR.defaultBlockState())
                anchor(pos).readCaptured(if (pos == a) tag(bc, 3.8f, wall) else tag(bc.secondary(), 1.65f, wall),
                    level.registryAccess())
            }
            check(level.addFreshEntity(glue))
            bearing.assemble()
            val entity = checkNotNull(bearing.movedContraption) { "Failed to mount anchors: ${bearing.lastAssemblyException}" }
            // A piston and a bearing share Create's controlled entity. Simulate
            // a visitor entering tracking range between two position updates.
            val tracker = ServerEntity(level, entity, 40, false) {}
            val assembled = entity.position()
            try {
                entity.setPos(assembled.add(-.125, 6.25, .0))
                val spawn = entity.getAddEntityPacket(tracker) as ClientboundAddEntityPacket
                val clientBase = BlockPos.containing(spawn.x, spawn.y, spawn.z)
                val relative = pivot.below().subtract(entity.blockPosition())
                check(clientBase.offset(relative) == pivot.below()) { "Late spawn lost the slide controller" }
                check(Vec3(spawn.x, spawn.y, spawn.z) == entity.position())
            } finally {
                entity.setPos(assembled)
            }
            val space = ContraptionSlideSpaceAccess(level, entity)
            val anchors = ContraptionSlideSpaces.decode(entity)
            val first = anchors.getValue(left)
            val last = anchors.getValue(right)
            val moving = first.anchorPeerCurvesView.getValue(right)
            check(last.anchorPeerCurvesView.containsKey(left))
            check(first.sectorConfigs.getValue(right).startAngle == 57f)
            checkWall(first, right, wall.subtract(pivot), Direction.NORTH)
            checkWall(last, left, wall.subtract(pivot), Direction.NORTH)
            val samples = SlideCurveGeometry.sampleFrames(space, moving, first.radius, last.radius, includeExtensions = false)
            check(samples.first().radius == 3.8f && kotlin.math.abs(samples.last().radius - 1.65f) < 1e-5f)
            check(space.toWorld(samples.first().center).distanceTo(bc.starts.first) < 1e-5)
            entity.setAngle(180f)
            check(space.toWorld(samples.first().center).distanceTo(bc.starts.second) < 1e-5)
            bearing.disassemble()
            val restored = anchor(b).anchorPeerCurvesView.getValue(a)
            check(restored.isPrimary && anchor(a).anchorPeerCurvesView.containsKey(b))
            check(anchor(b).sectorConfigs.getValue(a).startAngle == 57f)
            checkWall(anchor(b), a, b.offset(-3, 4, 2), Direction.SOUTH)
            checkWall(anchor(a), b, b.offset(-3, 4, 2), Direction.SOUTH)
            check(Handles.getLengthAtEndpoint(restored, 0) == 1.25 && Handles.getLengthAtEndpoint(restored, 1) == 2.5)
        } finally {
            if (bearing.isRunning) bearing.disassemble()
            glue.discard()
            for (g in level.getEntitiesOfClass(SuperGlueEntity::class.java, glue.boundingBox)) g.discard()
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun bearingReversalVelocity(test: GameTestHelper) {
        val entity = object : ControlledContraptionEntity(AllEntityTypes.CONTROLLED_CONTRAPTION.get(), test.level) {
            fun reverse() {
                prevPosInvalid = false
                // The motor switch rounds the angle before tickContraption
                // records prevAngle. The old rider position was still at 2.1.
                prevAngle = 2f
                setAngle(1.7f)
            }
        }
        entity.setRotationAxis(Direction.Axis.Y)
        entity.setPos(115.0, 64.0, 82.0)
        val tracker = ServerEntity(test.level, entity, 40, false) {}
        entity.setPos(115.0, 70.0, 82.0)
        check((entity.getAddEntityPacket(tracker) as ClientboundAddEntityPacket).y == 64.0) {
            "A controlled entity without slide anchors must keep the vanilla tracking base"
        }
        entity.setPos(115.0, 64.0, 82.0)
        entity.setAngle(2.1f)
        val access = ContraptionSlideSpaceAccess(test.level, entity)
        val point = Vec3(15.5, 4.0, .5)
        val before = access.toWorld(point)
        val oldLocal = access.worldToLocal(before)
        ContraptionSlideSpaces.remember(entity)
        try {
            entity.reverse()
            check(access.previousToWorld(point).distanceTo(before) < 1e-9)
            check(access.previousWorldToLocal(before).distanceTo(oldLocal) < 1e-9)
            val displacement = access.toWorld(point).subtract(before)
            check(access.worldVelocityAt(point).distanceTo(displacement.scale(20.0)) < 1e-8)
        } finally {
            ContraptionSlideSpaces.forget(entity.id)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun carriageSlideVelocity(test: GameTestHelper) {
        val entity = object : CarriageContraptionEntity(AllEntityTypes.CARRIAGE_CONTRAPTION.get(), test.level) {
            fun remember() {
                prevPosInvalid = false
                setServerSidePrevPosition()
                prevYaw = yaw
                prevPitch = pitch
            }
        }
        entity.setInitialOrientation(Direction.NORTH)
        entity.startAtYaw(180f)
        val space = ContraptionSlideSpaceAccess(test.level, entity)
        val p = Vec3(-15.5, 6.5, .5)
        val v = Vec3(8.25, -2.0, .25)
        entity.setPos(105.5, 70.0, 87.5)
        check(space.worldVelocityAt(p) == Vec3.ZERO)
        entity.remember()
        entity.setPos(105.85, 70.0, 87.5)
        check(space.worldVelocityAt(p).distanceTo(Vec3(7.0, .0, .0)) < 1e-5)
        val before = space.toWorld(p)
        entity.remember()
        ContraptionSlideSpaces.remember(entity)
        try {
            entity.setPos(106.2, 70.02, 87.49)
            entity.yaw = 179f
            entity.pitch = -2f
            // Server-side Carriage.alignEntity can replace both previous angles.
            entity.prevYaw = entity.yaw
            entity.prevPitch = entity.pitch
            val now = space.toWorld(p)
            check(space.previousToWorld(p).distanceTo(before) < 1e-5)
            check(space.previousWorldToLocal(before).distanceTo(p) < 1e-5)
            check(space.worldVelocityAt(p).distanceTo(now.subtract(before).scale(20.0)) < 1e-5)
            val actual = space.toWorld(p.add(v)).subtract(now)
            check(space.worldVector(p, v).distanceTo(actual) < 1e-5)
            // Create's inverse rotation samples the negative angle in Mth's
            // 65536-entry lookup table. Allow the rounding of one bin per axis.
            check(space.localVector(now, actual).distanceTo(v) < .002)
            check(space.toWorldNormal(v).distanceTo(actual.normalize()) < 1e-5)
            check(space.worldNormalToLocal(actual).distanceTo(v) < .002)
        } finally {
            ContraptionSlideSpaces.forget(entity.id)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun sableSlideVelocity(test: GameTestHelper) {
        val level = test.level
        val start = test.absolutePos(BlockPos(6, 2, 9))
        val end = start.east(6)
        val curve = edge(start, end)
        val blocks = (0..6).map { start.east(it).below() }.toMutableSet()
        for (pos in blocks) level.setBlockAndUpdate(pos, Blocks.IRON_BLOCK.defaultBlockState())
        for (pos in listOf(start, end)) {
            level.setBlockAndUpdate(pos, ModBlocks.WATERSLIDE_ANCHOR.defaultBlockState())
            (level.getBlockEntity(pos) as Anchor).readCaptured(
                if (pos == start) tag(curve, 3.8f) else tag(curve.secondary(), 1.65f), level.registryAccess())
            blocks.add(pos)
        }
        val type = ModSlideAttachments.SLIDE_ACCELERATOR
        fun brake(at: BlockPos, other: BlockPos) {
            level.setBlockAndUpdate(at, type.block.get().defaultBlockState())
            (level.getBlockEntity(at) as SlideAttachmentBlockEntity).bind(
                SlideAttachmentEntry(type.id.toString(), start, other, type.site, .375f, 270f,
                    CompoundTag().also { it.putBoolean("AccelBrake", true) }))
            blocks.add(at)
        }
        brake(start.east(2), end)
        val outside = end.east(2)
        brake(start.east(4), outside)
        val container = checkNotNull(SubLevelContainer.getContainer(level))
        val hull = SubLevelAssemblyHelper.gatherConnectedBlocks(start, level, blocks.size + 1) { _, _, to, _, _ -> to in blocks }
        check(hull.blocks() == blocks)
        val sub = SubLevelAssemblyHelper.assembleBlocks(level, start, blocks, checkNotNull(hull.boundingBox()))
        try {
            val space = SubSlideSpaceAccess(level, sub)
            val a = sub.plot.centerBlock
            val b = a.east(6)
            check((space.getBlockEntity(a) as Anchor).anchorPeerCurvesView.containsKey(b))
            check((space.getBlockEntity(b) as Anchor).anchorPeerCurvesView.containsKey(a))
            val moved = space.getBlockEntity(a.east(2)) as SlideAttachmentBlockEntity
            val binding = checkNotNull(moved.entry)
            check(binding.curveA == a && binding.curveB == b)
            check(binding.t == .375f && binding.angle == 270f && binding.data.getBoolean("AccelBrake"))
            check(SlideAttachmentManager.connected(level, moved))
            check(moved in SlideAttachmentManager.onEdge(level, a, b))
            check(moved !in SlideAttachmentManager.onEdge(level, start, end))
            // An incomplete selection must not acquire an unrelated local peer.
            val separate = checkNotNull((space.getBlockEntity(a.east(4)) as SlideAttachmentBlockEntity).entry)
            check(separate.curveA == start && separate.curveB == outside)
            val handle = checkNotNull(RigidBodyHandle.of(sub))
            check(handle.isValid)
            handle.addLinearAndAngularVelocity(Vector3d(7.0, .0, .0), Vector3d(.0, .5, .0))
            val p = Vec3.atCenterOf(a)
            val q = Vec3.atCenterOf(b)
            val span = space.toWorld(q).subtract(space.toWorld(p))
            check(space.worldVelocityAt(q).subtract(space.worldVelocityAt(p))
                .distanceTo(Vec3(.0, .5, .0).cross(span)) < 1e-4)
            check(kotlin.math.abs(space.worldVelocityAt(p).x - 7.0) < 1e-4)
            val v = Vec3(1e-6, .3, 1.15)
            check(space.localVector(space.toWorld(p), space.worldVector(p, v)).distanceTo(v) < 1e-12)
        } finally {
            container.removeSubLevel(sub, SubLevelRemovalReason.REMOVED)
        }
        test.succeed()
    }
}
