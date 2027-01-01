package net.omori_sunny.create_waterparked.client.editor

import com.simibubi.create.AllItems
import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.mixinterface.clip_overwrite.LevelPoseProviderExtension
import dev.ryanhcode.sable.sublevel.ClientSubLevel
import dev.silvergold.simulatedcoasters.client.track.CoasterAnchorClientSpace as Space
import net.createmod.catnip.animation.AnimationTickHolder
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.world.item.AxeItem
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.*
import net.omori_sunny.create_waterparked.client.editor.WaterslideSectorEdit.WallHit
import net.omori_sunny.create_waterparked.client.editor.pliers.BrassPliersEditor
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh
import net.omori_sunny.create_waterparked.client.flywheel.TubeCells
import net.omori_sunny.create_waterparked.client.flywheel.TubeRing
import net.omori_sunny.create_waterparked.client.flywheel.tubeConfig
import net.omori_sunny.create_waterparked.client.flywheel.tubeRadius
import net.omori_sunny.create_waterparked.content.attachment.ModSlideAttachments
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockItem
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.client.render.WaterslideCurveRenderer
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.flow.api.SlideAnchorLiftContract
import net.omori_sunny.create_waterparked.game.flow.solver.*
import kotlin.math.*

/** One segment and pose per query. Fractions, unlike plot distances, survive scaled transforms. */
internal class WaterparkedToolRay private constructor(val level: Level, val eye: Vec3, val end: Vec3, private val partial: Float,
                                                     private val portal: Boolean, private val supportTool: Boolean, val editAnchor: BlockPos?,
                                                     private val attachment: net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentEntry?) {
    val length = eye.distanceTo(end)
    var vanilla: Double? = null
        private set
    var block: BlockHitResult? = null
        private set
    var support: Support? = null
        private set
    var wall: WallHit? = null
        private set
    var opening: WallHit? = null
        private set
    private val candidate = SlideHandles.pick(this)
    val traceEnd = ToolDepthRules.traceEnd(eye, end, candidate?.depth)
    private val traceLength = eye.distanceTo(traceEnd)
    private val handleObstacles = HandleObstacles(traceLength)
    val handle get() = candidate?.takeIf { handleObstacles.visible(it.depth) }
    val attachmentHandleLimit get() = if (attachment != null) handleObstacles.limit else limit
    val limit get() = minOf(length, vanilla ?: length, wall?.depth ?: length, support?.depth ?: length)
    fun visible(depth: Double) = depth <= limit + EPS

    fun surface(includeOpen: Boolean = false): WallHit? {
        val hit = if (includeOpen && (opening?.depth ?: Double.MAX_VALUE) < (wall?.depth ?: Double.MAX_VALUE)) opening else wall
        return hit?.takeIf { visible(it.depth) }
    }

    data class Support(val be: WaterslideAnchorBlockEntity, val sub: ClientSubLevel?, val faces: List<SupportFace>,
                       val hit: SupportHit, val depth: Double)

    private fun trace(mc: Minecraft) {
        val player = mc.player ?: return
        fun obstacle(result: HitResult) {
            if (result.type == HitResult.Type.MISS) return
            // Sable returns plot positions for block hits. Keep the original hit for block interactions.
            val pose = (result as? BlockHitResult)?.let { Space.renderPoseForAnchor(level, it.blockPos, partial) }
            val distance = ToolDepthRules.obstacleDepth(eye, result.location, pose)
            handleObstacles.solid(distance)
            if (distance.isFinite() && distance <= (vanilla ?: length)) {
                vanilla = distance
                block = result as? BlockHitResult
            }
        }
        mc.hitResult?.let(::obstacle)
        // Outside GameRenderer.pick Sable defaults to the logical pose. Clip against the
        // same interpolated geometry as the handles and restore the previous pose provider.
        val provider = level as? LevelPoseProviderExtension
        provider?.`sable$pushPoseSupplier` { sub -> (sub as ClientSubLevel).renderPose(partial) }
        try {
            obstacle(level.clip(ClipContext(eye,traceEnd,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player)))
        } finally {
            provider?.`sable$popPoseSupplier`()
        }
        for (entity in level.getEntities(player,AABB(eye,traceEnd).inflate(1.0)) { it.isPickable && !it.isSpectator }) {
            val box = entity.boundingBox.inflate(entity.pickRadius.toDouble())
            val point = if (box.contains(eye)) eye else box.clip(eye,traceEnd).orElse(null) ?: continue
            obstacle(EntityHitResult(entity,point))
        }
        val seen = HashSet<Pair<BlockPos,BlockPos>>()
        for (be in WaterslideCurveRenderer.clientAnchors()) {
            if (be.isRemoved || be.level !== level) continue
            val sub = Sable.HELPER.getContaining(level,be.blockPos) as? ClientSubLevel
            val pose = sub?.renderPose(partial)
            val from = Space.toPlotLocal(pose, eye)
            val to = Space.toPlotLocal(pose, traceEnd)
            val bounds = AABB(from,to).inflate(.001)
            if (!be.getRenderBoundingBox().intersects(bounds)) continue
            if (be.isSupportVisible(WaterslideSupportPart.BEAM)) {
                val faces = WaterslideTubeMesh.supportFaces(level,be)
                val hit = SupportGeometry.pick(faces,from,to)
                if (hit != null) {
                    val depth = hit.fraction * traceLength
                    handleObstacles.solid(depth)
                    if (depth <= length && depth < (support?.depth ?: Double.MAX_VALUE))
                        support = Support(be, sub, faces, hit, depth)
                }
            }
            for ((peer,raw) in be.anchorPeerCurvesView) {
                val primary = if (raw.isPrimary) raw else raw.secondary() ?: continue
                val curve = if (supportTool) WaterslideRadiusEdit.previewCurve(level, primary) else primary
                val a = curve.bePositions.first; val b = curve.bePositions.second
                if (!seen.add(a to b) || !WaterslideTrackMaterials.isWaterslide(curve)) continue
                // A distance handle lies on the tube axis, behind the selected tube's wall.
                // Unrelated tubes (including a second edge of this anchor) still occlude it.
                val incident = editAnchor == a || editAnchor == b ||
                    attachment?.let { it.curveA == a && it.curveB == b || it.curveA == b && it.curveB == a } == true
                val sectors = WaterslideSectorLayout.place(if (supportTool) tubeConfig(level, be, peer) else be.sectorConfigFor(peer))
                fun radius(pos: BlockPos) = if (supportTool) tubeRadius(level, pos, ModConfig.defaultSlideRadius())
                    else SlideCurveGeometry.radiusAt(level, pos)
                val r0 = radius(a)
                val r1 = radius(b)
                // The former circular wall proxy occluded the middle of a
                // bracket before the ray could reach its actual flat face.
                val frames = if (supportTool) SupportTube.frames(level, curve, r0, r1, sub != null, lips = true)
                else if (!portal) SlideCurveGeometry.sampleFrames(level,curve,r0,r1) else {
                    // Match the actual tapered wall, including the four longitudinal
                    // subdivisions, the two optional lips and the plot's bank angle.
                    val segments = WaterslideTubeMesh.sampleSegments(level,curve,r0,r1,Vec3.ZERO,sub != null)
                    val steps = WaterslideTubeMesh.LENGTH_SUBDIVISIONS
                    val rings = ArrayList<Frame>(segments.size*steps+1)
                    for (segment in segments) for (k in (if (rings.isEmpty()) 0 else 1)..steps) {
                        val t = k.toFloat()/steps
                        val sample = TubeRing.at(segment,t)
                        val param = segment.prevT + (segment.currT-segment.prevT)*t
                        rings.add(Frame(param,sample.spine,sample.lateral.cross(sample.faceUp),sample.lateral,
                            sample.faceUp,sample.radius,SlideProfile.blendShared(segment.prevProfile,segment.currProfile,t)))
                    }
                    rings
                }
                val thickness = ModConfig.wallThickness().toDouble()
                for (i in 1..frames.lastIndex) {
                    val p = frames[i-1]; val q = frames[i]
                    val r = (max(p.radius,q.radius)+thickness)*max(p.maxMultiplier,q.maxMultiplier)
                    if (!AABB(p.center,q.center).inflate(r).intersects(bounds)) continue
                    fun test(face: SupportFace, open: Boolean, cap: Double? = null) {
                        val hit = face.hit(from,to) ?: return
                        val depth = hit.fraction * traceLength
                        if (!open) handleObstacles.wall(depth, incident)
                        if (depth > length || depth >= ((if (open) opening else wall)?.depth ?: Double.MAX_VALUE)) return
                        val u = cap ?: hit.along
                        val v = hit.point.subtract(p.center.lerp(q.center,u))
                        val rad = atan2(v.dot(p.up.lerp(q.up,u)),v.dot(p.lateral.lerp(q.lateral,u)))
                        val angle = WaterslideSectorLayout.normalize(Math.toDegrees(rad).toFloat())
                        val target = WallHit(curve,(p.t+(q.t-p.t)*u).toFloat(),angle,hit.point,be.blockPos,depth)
                        if (open) opening = target else wall = target
                    }
                    for (sector in sectors) {
                        val open = sector.sector.material == SectorMaterial.OPEN
                        fun panel(x: Double, y: Double, first: Boolean, last: Boolean) {
                            val part = WaterslideSupportPart.BRACKET // face intersection only
                            val a0 = p.vertex(x,thickness); val a1 = p.vertex(y,thickness)
                            val b0 = q.vertex(x,thickness); val b1 = q.vertex(y,thickness)
                            test(SupportFace(part,a0,a1,b1,b0),open)
                            if (open) return
                            val c0 = p.vertex(x,0.0); val c1 = p.vertex(y,0.0)
                            val d0 = q.vertex(x,0.0); val d1 = q.vertex(y,0.0)
                            test(SupportFace(part,c0,c1,d1,d0),false)
                            if (first && sectors.size > 1) test(SupportFace(part,a0,c0,d0,b0),false)
                            if (last && sectors.size > 1) test(SupportFace(part,a1,c1,d1,b1),false)
                            if (i == 1) test(SupportFace(part,a0,a1,c1,c0),false,.0)
                            if (i == frames.lastIndex) test(SupportFace(part,b0,b1,d1,d0),false,1.0)
                        }
                        if (portal || supportTool) {
                            TubeCells.visit(WaterslideSectorLayout.normalize(sector.startAngle),
                                sector.endAngle-sector.startAngle,WaterslideTubeMesh.crossSections()) { lo,hi,t0,t1,_,_ ->
                                panel(Math.toRadians(lo.toDouble()),Math.toRadians(hi.toDouble()),t0 <= 1e-6f,t1 >= .999999f)
                            }
                        } else {
                            val start = Math.toRadians(sector.startAngle.toDouble())
                            val width = Math.toRadians((sector.endAngle-sector.startAngle).toDouble())
                            val count = ceil(width*24/PI).toInt().coerceIn(1,96)
                            for (k in 0 until count)
                                panel(start+width*k/count,start+width*(k+1)/count,k==0,k==count-1)
                        }
                    }
                }
            }
        }
    }

    private fun Frame.vertex(angle: Double, thickness: Double): Vec3 {
        val r = SlideAnchorLiftContract.outerRadius(radius.toDouble(),thickness,wallMultiplier(Math.toDegrees(angle).toFloat()).toDouble())
        return center.add(lateral.scale(cos(angle)*r)).add(up.scale(sin(angle)*r))
    }

    companion object {
        const val EPS = 1e-5
        private var cached: WaterparkedToolRay? = null
        fun reset() { cached = null }
        fun current(mc: Minecraft, fresh: Boolean = false): WaterparkedToolRay? {
            if (!WaterparkedToolArbiter.available(mc)) return null
            val level = mc.level ?: return null
            val player = mc.player ?: return null
            val eye = player.eyePosition
            val end = eye.add(player.getViewVector(1f).scale(player.blockInteractionRange()))
            if (!eye.distanceToSqr(end).isFinite() || eye == end) return null
            val partial = AnimationTickHolder.getPartialTicks(level)
            fun isPortal(stack: net.minecraft.world.item.ItemStack) =
                (stack.item as? SlideAttachmentBlockItem)?.type() === ModSlideAttachments.PORTAL
            val portal = isPortal(player.mainHandItem) || isPortal(player.offhandItem)
            val stack = if (player.mainHandItem.isEmpty) player.offhandItem else player.mainHandItem
            val supportTool = !portal && (AllItems.WRENCH.isIn(stack) || stack.item is AxeItem || WaterparkedToolArbiter.material(stack))
            val anchor = if (!SlideEditState.isEditingAttachment() &&
                (AllItems.WRENCH.isIn(player.mainHandItem) || BrassPliersEditor.isSession(mc)))
                SubLevelEditFocus.activeAnchor(level) else null
            val attachment = SlideAttachmentEdit.editingBe()?.entry
            if (!fresh) cached?.takeIf { it.attachment === attachment && it.portal == portal && it.supportTool == supportTool && it.level === level && it.partial == partial && it.eye == eye && it.end == end &&
                it.editAnchor == anchor }?.let { return it }
            return WaterparkedToolRay(level, eye, end, partial, portal, supportTool, anchor, attachment).also { it.trace(mc); cached = it }
        }
    }
}
