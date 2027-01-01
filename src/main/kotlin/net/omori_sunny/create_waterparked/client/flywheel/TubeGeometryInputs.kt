package net.omori_sunny.create_waterparked.client.flywheel

import com.simibubi.create.content.trains.track.BezierConnection
import com.simibubi.create.foundation.virtualWorld.VirtualRenderWorld
import dev.silvergold.simulatedcoasters.track.CoasterPeerCurveHandleLengths
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.core.BlockPos
import net.minecraft.world.level.Level
import net.omori_sunny.create_waterparked.client.editor.WaterslideRadiusEdit
import net.omori_sunny.create_waterparked.client.editor.WaterslideSectorEdit
import net.omori_sunny.create_waterparked.client.water.render.LiquidMesh
import net.omori_sunny.create_waterparked.config.ModClientConfig
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSupportPart
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry

internal fun tubeRadius(level: Level, pos: BlockPos, fallback: Float): Float =
    if (level is PonderLevel) SlideCurveGeometry.radiusAt(level, pos)
    else WaterslideRadiusEdit.radiusAt(level, pos, fallback)

// A schematic or a moving contraption can have an unrelated anchor at the
// very same coordinates as a live edit.
private fun sectorPreview(level: Level, a: BlockPos, b: BlockPos): WaterslideSectorConfig? =
    if (level is PonderLevel || level is VirtualRenderWorld) null else WaterslideSectorEdit.previewConfigFor(a, b)

internal fun tubeConfig(level: Level, be: WaterslideAnchorBlockEntity, peer: BlockPos): WaterslideSectorConfig =
    sectorPreview(level, be.blockPos, peer) ?: be.sectorConfigs[peer] ?: WaterslideSectorConfig.defaultConfig()

/** Snapshot the connection in its stored direction. No secondary Bezier is needed to detect edits. */
internal fun RenderInputs.connection(curve: BezierConnection) {
    add(curve.isPrimary)
    token(curve.material.id)
    add(curve.bePositions.first.asLong())
    add(curve.bePositions.second.asLong())
    token(curve.starts.first)
    token(curve.starts.second)
    token(curve.axes.first)
    token(curve.axes.second)
    token(curve.normals.first)
    token(curve.normals.second)
    token(curve.smoothing?.first)
    token(curve.smoothing?.second)
    add(curve.getSegmentCount())
    handleLengths(curve, CoasterPeerCurveHandleLengths.revision()) {
        CoasterPeerCurveHandleLengths.getCanonicalLengths(curve)
    }
}

private fun RenderInputs.design(anchor: WaterslideAnchorBlockEntity) {
    add(anchor.sectorConfigs.size)
    for ((key, config) in anchor.sectorConfigs) {
        add(key.asLong())
        sectors(config)
    }
    add(anchor.curveProfiles.size)
    for ((key, shape) in anchor.curveProfiles) {
        add(key.asLong())
        profile(shape)
    }
}

/** Both render paths sample the same neighboring profiles, connection geometry and live radius preview. */
internal class TubeGeometryInputs {
    private val inputs = RenderInputs()

    @Synchronized
    fun revision(level: Level, anchor: WaterslideAnchorBlockEntity): Long = inputs.record {
        val connected = ModClientConfig.fusionConnectedTextures()
        val fallback = ModConfig.defaultSlideRadius()
        add(connected)
        add(LiquidMesh.generation)
        add(ModClientConfig.polygonScale())
        add(ModConfig.wallThickness())
        add(ModConfig.sectorBorderPx())
        add(fallback)
        add(tubeRadius(level, anchor.blockPos, anchor.radius))
        add(anchor.supportRevision)
        token(anchor.mountingFace)
        token(anchor.supportMaterial(WaterslideSupportPart.BRACKET))
        token(anchor.supportMaterial(WaterslideSupportPart.BEAM))
        add(anchor.isSupportVisible(WaterslideSupportPart.BRACKET))
        add(anchor.isSupportVisible(WaterslideSupportPart.BEAM))
        design(anchor)
        add(anchor.anchorPeerCurvesView.size)
        for ((pos, raw) in anchor.anchorPeerCurvesView) {
            add(pos.asLong())
            add(raw != null)
            if (raw == null) continue
            connection(raw)
            sectors(sectorPreview(level, anchor.blockPos, pos))
            add(WaterslideTubeVisual.owner(raw, level))
            add(tubeRadius(level, pos, fallback))
            val peer = level.getBlockEntity(pos) as? WaterslideAnchorBlockEntity
            add(peer?.legCount() ?: -1)
            if (peer != null) {
                // A secondary sector edit can uncover part of the primary rim
                // with connected textures off. Its frame also fixes the winding.
                design(peer)
                for ((next,curve) in peer.anchorPeerCurvesView) if (next!=anchor.blockPos && curve!=null) {
                    connection(curve)
                    sectors(sectorPreview(level,pos,next))
                }
            }
        }
    }
}
