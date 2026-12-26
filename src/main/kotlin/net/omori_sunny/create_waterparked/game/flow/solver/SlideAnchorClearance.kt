package net.omori_sunny.create_waterparked.game.flow.solver

import com.simibubi.create.content.trains.track.BezierConnection
import dev.silvergold.simulatedcoasters.track.CoasterPeerCurveHandleLengths
import net.minecraft.core.BlockPos
import net.minecraft.world.level.Level
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorLayout
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.SlideEditFailure
import net.omori_sunny.create_waterparked.game.SlideEditFailure.*
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.physics.SlideSpace

/** Construction and edit checks only. A slide may pass through its own seat or bracket. */
object SlideAnchorClearance {
    internal fun validControls(curve: BezierConnection): Boolean {
        val span = curve.starts.first.distanceToSqr(curve.starts.second)
        if (curve.bePositions.first == curve.bePositions.second || span !in 1e-8..4096.0 * 4096.0) return false
        return listOf(curve.axes.first, curve.axes.second, curve.normals.first, curve.normals.second).all {
            val length = it.lengthSqr()
            length.isFinite() && length > 1e-12
        }
    }

    /** Check every leg exactly once, in primary orientation. CCS tangent previews can also
     * repin a second leg at a neighboring anchor; lift and tilt never write such edges. */
    internal fun batchProblem(hub: BlockPos, legs: Map<BlockPos, BezierConnection>,
                              curves: List<BezierConnection>, repin: Boolean): SlideEditFailure? {
        val pending = legs.keys.toMutableSet()
        val seen = mutableSetOf<Pair<BlockPos, BlockPos>>()
        for (curve in curves) {
            val a = curve.bePositions.first
            val b = curve.bePositions.second
            if (!curve.isPrimary || a == b || !seen.add(if (a < b) a to b else b to a)) return STALE
            if (a == hub || b == hub) {
                val peer = if (a == hub) b else a
                if (!pending.remove(peer) || legs[peer]?.isPrimary != (a == hub)) return STALE
            } else if (!repin || a !in legs && b !in legs) return STALE
        }
        return if (pending.isEmpty()) null else MISSING
    }

    /** The peer stores Create's reversed secondary, relative to its own block position on disk. */
    internal fun reciprocal(a: BlockPos, b: BlockPos, local: BezierConnection, peer: BezierConnection?): Boolean {
        if (peer == null || local.isPrimary == peer.isPrimary || local.hasGirder != peer.hasGirder ||
            local.bePositions.first != a || local.bePositions.second != b ||
            peer.bePositions.first != b || peer.bePositions.second != a) return false
        return local.starts.first.distanceToSqr(peer.starts.second) < 1e-8 &&
            local.starts.second.distanceToSqr(peer.starts.first) < 1e-8 &&
            local.axes.first.distanceToSqr(peer.axes.second) < 1e-10 &&
            local.axes.second.distanceToSqr(peer.axes.first) < 1e-10 &&
            local.normals.first.distanceToSqr(peer.normals.second) < 1e-10 &&
            local.normals.second.distanceToSqr(peer.normals.first) < 1e-10 &&
            local.smoothing?.first == peer.smoothing?.second && local.smoothing?.second == peer.smoothing?.first
    }

    internal fun validFrame(frame: SlideCurveGeometry.Frame): Boolean =
        frame.t.isFinite() && frame.radius.isFinite() && frame.radius > 0f &&
            frame.center.lengthSqr().isFinite() && frame.tangent.lengthSqr().isFinite() &&
            frame.lateral.lengthSqr().isFinite() && frame.up.lengthSqr().isFinite() &&
            frame.profile?.all { it.isFinite() && it > 0f } != false

    fun validate(level: Level, curve: BezierConnection, radiusA: Float? = null, radiusB: Float? = null,
                 profiles: Map<BlockPos, Map<BlockPos, SlideProfile>> = emptyMap()): SlideEditFailure? {
        if (!curve.isPrimary || !WaterslideTrackMaterials.isWaterslide(curve) || !validControls(curve)) return INVALID
        val a = curve.bePositions.first
        val b = curve.bePositions.second
        if (!level.hasChunkAt(a) || !level.hasChunkAt(b)) return MISSING
        val first = level.getBlockEntity(a) as? WaterslideAnchorBlockEntity ?: return MISSING
        val second = level.getBlockEntity(b) as? WaterslideAnchorBlockEntity ?: return MISSING
        if (SlideSpace.ofLevelAndSub(level, a) != SlideSpace.ofLevelAndSub(level, b)) return SPACE
        val r0 = radiusA ?: first.radius
        val r1 = radiusB ?: second.radius
        // Check handle data before asking Create to allocate segments for the curve.
        CoasterPeerCurveHandleLengths.getCanonicalLengths(curve)?.let {
            if (it.first !in 0.0..8192.0 || it.second !in 0.0..8192.0) return INVALID
        }
        if (!r0.isFinite() || !r1.isFinite() || minOf(r0, r1) <= 0f || curve.length !in .001..4096.0) return INVALID
        val bounds = curve.bounds
        if (!bounds.minX.isFinite() || !bounds.minY.isFinite() || !bounds.minZ.isFinite() ||
            !bounds.maxX.isFinite() || !bounds.maxY.isFinite() || !bounds.maxZ.isFinite()) return INVALID
        if (!level.hasChunksAt(BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ),
                BlockPos.containing(bounds.maxX, bounds.maxY, bounds.maxZ))) return MISSING
        for (be in listOf(first, second)) {
            if (be.legCount() <= 1 && be.openEndExtensionBlocks !in 0f..256f) return INVALID
        }
        val config = first.sectorConfigs[b] ?: second.sectorConfigs[a]
        if (config != null && WaterslideSectorLayout.place(config).any {
                !it.startAngle.isFinite() || !it.endAngle.isFinite() || it.endAngle < it.startAngle
            }) return INVALID
        val frames = SlideCurveGeometry.sampleEditFrames(level, curve, r0, r1, profiles)
        return if (frames.size >= 2 && frames.all(::validFrame)) null else INVALID
    }
}
