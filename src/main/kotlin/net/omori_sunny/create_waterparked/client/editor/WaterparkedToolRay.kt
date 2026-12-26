package net.omori_sunny.create_waterparked.client.editor

import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.mixinterface.clip_overwrite.LevelPoseProviderExtension
import dev.ryanhcode.sable.sublevel.ClientSubLevel
import dev.silvergold.simulatedcoasters.client.track.CoasterAnchorClientSpace as Space
import net.createmod.catnip.animation.AnimationTickHolder
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.*
import net.omori_sunny.create_waterparked.client.editor.WaterslideSectorEdit.WallHit
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh
import net.omori_sunny.create_waterparked.client.render.WaterslideCurveRenderer
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.flow.api.SlideAnchorLiftContract
import net.omori_sunny.create_waterparked.game.flow.solver.*
import kotlin.math.*

/** One segment and pose per query. Fractions, unlike plot distances, survive scaled transforms. */
internal class WaterparkedToolRay private constructor(val level: Level, val eye: Vec3, val end: Vec3, private val partial: Float) {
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
    val editAnchor = SubLevelEditFocus.activeAnchor(level)
    private val handleObstacles = HandleObstacles(length)
    val handle by lazy(LazyThreadSafetyMode.NONE) { SlideHandles.pick(this) }
    val limit get() = minOf(length, vanilla ?: length, wall?.depth ?: length, support?.depth ?: length)
    fun visible(depth: Double) = depth <= limit + EPS

    // Only the incident tube is see-through to its own editor. Physical blocks, entities,
    // supports and unrelated slides remain opaque. Non-handle callers still use limit.
    fun handleDepth(tip: Vec3, radius: Double): Double? = ToolDepthRules.handleDepth(
        eye, end, tip, radius, minOf(handleObstacles.limit, vanilla ?: length, support?.depth ?: length))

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
            obstacle(level.clip(ClipContext(eye,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player)))
        } finally {
            provider?.`sable$popPoseSupplier`()
        }
        for (entity in level.getEntities(player,AABB(eye,end).inflate(1.0)) { it.isPickable && !it.isSpectator }) {
            val box = entity.boundingBox.inflate(entity.pickRadius.toDouble())
            val point = if (box.contains(eye)) eye else box.clip(eye,end).orElse(null) ?: continue
            obstacle(EntityHitResult(entity,point))
        }
        val seen = HashSet<Pair<BlockPos,BlockPos>>()
        for (be in WaterslideCurveRenderer.clientAnchors()) {
            if (be.isRemoved || be.level !== level) continue
            val sub = Sable.HELPER.getContaining(level,be.blockPos) as? ClientSubLevel
            val pose = sub?.renderPose(partial)
            val from = Space.toPlotLocal(pose, eye)
            val to = Space.toPlotLocal(pose, end)
            val bounds = AABB(from,to).inflate(.001)
            if (!be.getRenderBoundingBox().intersects(bounds)) continue
            if (be.isSupportVisible(WaterslideSupportPart.BEAM)) {
                val faces = WaterslideTubeMesh.supportFaces(level,be)
                val hit = SupportGeometry.pick(faces,from,to)
                if (hit != null && hit.fraction*length < (support?.depth ?: Double.MAX_VALUE)) {
                    support = Support(be,sub,faces,hit,hit.fraction*length)
                }
            }
            for ((peer,raw) in be.anchorPeerCurvesView) {
                val curve = if (raw.isPrimary) raw else raw.secondary() ?: continue
                val a = curve.bePositions.first; val b = curve.bePositions.second
                if (!seen.add(a to b) || !WaterslideTrackMaterials.isWaterslide(curve)) continue
                val incident = editAnchor == a || editAnchor == b
                val sectors = WaterslideSectorLayout.place(be.sectorConfigFor(peer))
                val frames = SlideCurveGeometry.sampleFrames(level,curve,SlideCurveGeometry.radiusAt(level,a),SlideCurveGeometry.radiusAt(level,b))
                val thickness = ModConfig.wallThickness().toDouble()
                for (i in 1..frames.lastIndex) {
                    val p = frames[i-1]; val q = frames[i]
                    val r = (max(p.radius,q.radius)+thickness)*max(p.maxMultiplier,q.maxMultiplier)
                    if (!AABB(p.center,q.center).inflate(r).intersects(bounds)) continue
                    fun test(face: SupportFace, open: Boolean) {
                        val hit = face.hit(from,to) ?: return
                        val depth = hit.fraction*length
                        if (!open) handleObstacles.wall(depth, incident)
                        if (depth >= ((if (open) opening else wall)?.depth ?: Double.MAX_VALUE)) return
                        val axis = q.center.subtract(p.center)
                        val u = (hit.point.subtract(p.center).dot(axis)/axis.lengthSqr().coerceAtLeast(1e-12)).coerceIn(0.0,1.0)
                        val v = hit.point.subtract(p.center.lerp(q.center,u))
                        val rad = atan2(v.dot(p.up.lerp(q.up,u)),v.dot(p.lateral.lerp(q.lateral,u)))
                        val angle = WaterslideSectorLayout.normalize(Math.toDegrees(rad).toFloat())
                        val target = WallHit(curve,(p.t+(q.t-p.t)*u).toFloat(),angle,hit.point,be.blockPos,depth)
                        if (open) opening = target else wall = target
                    }
                    for (sector in sectors) {
                        val open = sector.sector.material == SectorMaterial.OPEN
                        val start = Math.toRadians(sector.startAngle.toDouble())
                        val width = Math.toRadians((sector.endAngle-sector.startAngle).toDouble())
                        val count = ceil(width*24/PI).toInt().coerceIn(1,96)
                        for (k in 0 until count) {
                            val x = start+width*k/count; val y = start+width*(k+1)/count
                            val part = WaterslideSupportPart.BRACKET // face intersection only
                            val a0 = p.vertex(x,thickness); val a1 = p.vertex(y,thickness)
                            val b0 = q.vertex(x,thickness); val b1 = q.vertex(y,thickness)
                            test(SupportFace(part,a0,a1,b1,b0),open)
                            if (open) continue
                            val c0 = p.vertex(x,0.0); val c1 = p.vertex(y,0.0)
                            val d0 = q.vertex(x,0.0); val d1 = q.vertex(y,0.0)
                            test(SupportFace(part,c0,c1,d1,d0),false)
                            if (k == 0 && sectors.size > 1) test(SupportFace(part,a0,c0,d0,b0),false)
                            if (k == count-1 && sectors.size > 1) test(SupportFace(part,a1,c1,d1,b1),false)
                            if (i == 1) test(SupportFace(part,a0,a1,c1,c0),false)
                            if (i == frames.lastIndex) test(SupportFace(part,b0,b1,d1,d0),false)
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
            if (!fresh) cached?.takeIf { it.level === level && it.partial == partial && it.eye == eye && it.end == end &&
                it.editAnchor == SubLevelEditFocus.activeAnchor(level) }?.let { return it }
            return WaterparkedToolRay(level,eye,end,partial).also { it.trace(mc); cached = it }
        }
    }
}
