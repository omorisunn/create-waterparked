package net.omori_sunny.create_waterparked.ponder

import com.simibubi.create.content.trains.track.BezierConnection
import dev.engine_room.flywheel.lib.visualization.VisualizationHelper
import net.createmod.catnip.data.Couple
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.water.WaterFlowSimulation
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.game.contraption.AnchorPeerCurveDataAccess
import net.omori_sunny.create_waterparked.game.flow.api.SlideFluidSpec

internal object PonderSlideHelper {
    fun update(level: PonderLevel, a: BlockPos, b: BlockPos, edit: (BezierConnection) -> BezierConnection) {
        val first = level.getBlockEntity(a) as? WaterslideAnchorBlockEntity ?: return
        val last = level.getBlockEntity(b) as? WaterslideAnchorBlockEntity ?: return
        val left = (first as? AnchorPeerCurveDataAccess)?.`waterparked$anchorPeerCurves`() ?: return
        val right = (last as? AnchorPeerCurveDataAccess)?.`waterparked$anchorPeerCurves`() ?: return
        val base = left[b]?.takeIf { it.isPrimary } ?: return
        if (right[a] == null) return
        val result = edit(base)
        left[b] = result
        right[a] = result.secondary()
        VisualizationHelper.queueUpdate(first); VisualizationHelper.queueUpdate(last)
    }

    fun revise(src: BezierConnection, start: Vec3 = src.starts.first, axis: Vec3 = src.axes.first) =
        BezierConnection(src.bePositions,Couple.create(start,src.starts.second),Couple.create(axis,src.axes.second),
            src.normals,true,src.hasGirder,src.material).also { it.smoothing = src.smoothing?.copy() }

    fun wet(level: PonderLevel, speed: Float?, spec: SlideFluidSpec? = null, entrances: Set<BlockPos> = emptySet()) {
        val curves = ArrayList<BezierConnection>()
        for (be in level.blockEntities.filterIsInstance<WaterslideAnchorBlockEntity>()) {
            for ((peer,curve) in be.anchorPeerCurvesView) {
                if (!curve.isPrimary) continue
                curves.add(curve)
                be.setCurveWatered(peer,speed != null)
                (level.getBlockEntity(peer) as? WaterslideAnchorBlockEntity)?.setCurveWatered(be.blockPos,speed != null)
                VisualizationHelper.queueUpdate(be)
            }
        }
        WaterFlowSimulation.solveScene(level,curves,speed,spec,entrances)
    }
}
