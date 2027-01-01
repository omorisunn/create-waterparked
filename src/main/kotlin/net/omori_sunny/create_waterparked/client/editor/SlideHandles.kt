package net.omori_sunny.create_waterparked.client.editor

import dev.silvergold.simulatedcoasters.client.track.BezierHandleDragManager as DragManager
import dev.silvergold.simulatedcoasters.client.track.BezierHandleEditMode
import dev.silvergold.simulatedcoasters.client.track.CoasterAnchorClientSpace as Space
import dev.silvergold.simulatedcoasters.track.BezierHandleEditPayload
import dev.silvergold.simulatedcoasters.track.BezierLiftEditPayload
import dev.silvergold.simulatedcoasters.track.BezierOpenEndExtensionEditPayload
import dev.silvergold.simulatedcoasters.track.BezierTiltEditPayload
import dev.silvergold.simulatedcoasters.track.CoasterBezierHandleEdit as Edit
import dev.silvergold.simulatedcoasters.track.CoasterOpenEndExtension
import dev.silvergold.simulatedcoasters.track.CoasterPeerCurveHandleLengths
import dev.silvergold.simulatedcoasters.track.CoasterTrackPlacement
import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.network.SlideEditStamp
import net.omori_sunny.create_waterparked.network.WaterslideHandleEditPayload
import net.omori_sunny.create_waterparked.network.WaterslideHandleEditPayload.Kind

/** Keep the actual picked endpoint/sector, not just the name of a tool that must pick again. */
internal sealed class SlideHandle(val tip: Vec3) {
    class Tangent(val pick: DragManager.HandlePick) : SlideHandle(pick.handleTipWorld())
    class Tilt(val pick: DragManager.TiltHover) : SlideHandle(pick.tipWorld())
    class Lift(val pick: DragManager.LiftHover) : SlideHandle(pick.tipWorld())
    class OpenEnd(val pick: DragManager.OpenEndpointHover) : SlideHandle(pick.tipWorld())
    class Radius(tip: Vec3) : SlideHandle(tip)
    class Sector(tip: Vec3, val point: WaterslideSectorEdit.ControlPoint) : SlideHandle(tip)

    fun endpoint(anchor: BlockPos): BlockPos = if (this is Tangent) {
        if (pick.endpointIndex() == 0) pick.primaryHost() else pick.remoteEnd()
    } else anchor

    fun isLibrary(pliers: Boolean): Boolean = when (this) {
        is Radius, is Sector -> false
        is OpenEnd -> true
        else -> !pliers
    }
}

internal object SlideHandles {
    data class Hit(val handle: SlideHandle, val depth: Double)

    /** Reject a changed handle instead of lending it the version of the original press. */
    fun forRelease(slide: Boolean, handle: SlideHandle?, stamp: SlideEditStamp?, packet: CustomPacketPayload): CustomPacketPayload? {
        if (!slide) return packet
        if (stamp == null) return null
        return when {
            handle is SlideHandle.Lift && packet is BezierLiftEditPayload && handle.pick.anchorPos() == packet.anchorPos() ->
                WaterslideHandleEditPayload(Kind.LIFT, packet.anchorPos(), packet.virtualTargetWorld(), stamp)
            handle is SlideHandle.Tilt && packet is BezierTiltEditPayload && handle.pick.anchorPos() == packet.anchorPos() ->
                WaterslideHandleEditPayload(Kind.TILT, packet.anchorPos(), packet.virtualTargetWorld(), stamp)
            handle is SlideHandle.OpenEnd && packet is BezierOpenEndExtensionEditPayload && handle.pick.anchorPos() == packet.anchorPos() ->
                WaterslideHandleEditPayload(Kind.OPEN_END, packet.anchorPos(), packet.virtualTargetWorld(), stamp)
            handle is SlideHandle.Tangent && packet is BezierHandleEditPayload &&
                handle.pick.primaryHost() == packet.primaryHost() && handle.pick.remoteEnd() == packet.remoteEnd() &&
                handle.pick.endpointIndex() == packet.endpointIndex() ->
                WaterslideHandleEditPayload(Kind.TANGENT, packet.primaryHost(), packet.handleOffsetWorld(), stamp,
                    packet.remoteEnd(), packet.endpointIndex())
            else -> null
        }
    }

    @JvmStatic fun validPreview(preview: Edit.PreviewResult?): Boolean =
        preview != null && preview.valid() && preview.edited() != null && !preview.allUpdated().isNullOrEmpty()

    /** Offset in plot space before the render transform; the drag target is converted back to that space. */
    @JvmStatic fun liftTip(be: WaterslideAnchorBlockEntity): Vec3 {
        val pos = be.blockPos
        val center = DragManager.livePreviewedAnchorFrame(pos)?.center() ?: be.resolvedSlideCenter(be.rawSlideLift())
        return Space.pathCenterlineRenderWorld(be.level!!, pos, ToolDepthRules.liftTip(center, be.slideLiftNormal()))
    }

    // All handles share the same occluders. Find the nearest potential hit
    // first, then WaterparkedToolRay clips the segment up to that hit once.
    fun pick(ray: WaterparkedToolRay): Hit? {
        val anchor = ray.editAnchor ?: return null
        val end = ToolDepthRules.handleEnd(ray.eye, ray.end)
        val level = ray.level
        val ctx = SableClientEdit.resolve(level, anchor) ?: return null
        val pos = ctx.globalPos
        val be = ctx.be
        var best: Hit? = null
        fun offer(handle: SlideHandle, radius: Double = (ray.eye.distanceTo(handle.tip) * .052).coerceIn(.16, 2.25)) {
            val depth = ToolDepthRules.handleDepth(ray.eye, end, handle.tip, radius, Double.POSITIVE_INFINITY) ?: return
            if (depth < (best?.depth ?: Double.POSITIVE_INFINITY)) best = Hit(handle, depth)
        }

        // Coasters renders both ends of each incident edge, but only the active joint's tilt and lift.
        if (BezierHandleEditMode.getActiveAnchor() == pos) {
            for (raw in be.anchorPeerCurvesView.values) {
                val curve = if (raw.isPrimary) raw else raw.secondary() ?: continue
                if (!WaterslideTrackMaterials.isWaterslide(curve)) continue
                val a = curve.bePositions.first
                val b = curve.bePositions.second
                for (index in 0..1) {
                    val control = CoasterPeerCurveHandleLengths.controlPointWorld(curve, index) ?: continue
                    val tip = Space.pathCenterlineRenderWorld(level, pos, control)
                    offer(SlideHandle.Tangent(DragManager.HandlePick(a, b, index, tip)))
                }
            }
            val first = Edit.incidentPrimaryCoasterCurves(level, be).firstOrNull()
            val tangent = first?.let { Edit.tangentIntoFromAnchor(it, pos) }
            if (tangent != null && Edit.anchorEligibleForTiltEdit(level, pos)) {
                val center = Space.pathCenterlineRenderWorld(level, pos, be.resolvedSlideCenter(be.rawSlideLift()))
                val normal = Space.toRenderDirection(level, pos, CoasterTrackPlacement.anchorFaceNormalForAxis(level, pos, tangent))
                offer(SlideHandle.Tilt(DragManager.TiltHover(pos, center.add(normal.normalize().scale(.75)))))
            }
            if (tangent != null && Edit.anchorEligibleForLiftEdit(level, pos)) {
                offer(SlideHandle.Lift(DragManager.LiftHover(pos, liftTip(be))))
            }
            if (first != null && Edit.anchorEligibleForOpenEndExtensionEdit(level, pos)) {
                val tip = CoasterOpenEndExtension.tipPlotLocalAt(level, pos, first)
                offer(SlideHandle.OpenEnd(DragManager.OpenEndpointHover(pos, Space.pathCenterlineRenderWorld(level, pos, tip))))
            }
        }
        offer(SlideHandle.Radius(Space.toRenderWorld(level, pos, WaterslideRadiusEdit.pliersHandleTip(level, pos))), .35)
        for (point in WaterslideSectorEdit.controlPoints(level, be)) {
            offer(SlideHandle.Sector(Space.toRenderWorld(level, pos, point.world), point), .2)
        }
        return best
    }
}
