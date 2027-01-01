package net.omori_sunny.create_waterparked.client.renderer

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import com.simibubi.create.content.trains.track.BezierConnection
import dev.engine_room.flywheel.api.visualization.VisualizationManager
import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.companion.math.JOMLConversion
import dev.silvergold.simulatedcoasters.track.CoasterBezierRailFrames
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.LevelRenderer
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.Mth
import net.minecraft.util.RandomSource
import net.minecraft.world.level.Level
import net.minecraft.world.level.LightLayer
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.model.data.ModelData
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.compat.IrisColorwheelCompat
import net.omori_sunny.create_waterparked.client.editor.SubLevelEditFocus
import net.omori_sunny.create_waterparked.client.editor.WaterslideRadiusEdit
import net.omori_sunny.create_waterparked.client.flywheel.TubeGeometryInputs
import net.omori_sunny.create_waterparked.client.flywheel.TubeLighting
import net.omori_sunny.create_waterparked.client.flywheel.PortalTubeLighting
import net.omori_sunny.create_waterparked.client.flywheel.TubeRing
import net.omori_sunny.create_waterparked.client.flywheel.TubeRings
import net.omori_sunny.create_waterparked.client.flywheel.TubeRims
import net.omori_sunny.create_waterparked.client.flywheel.tubeRadius
import net.omori_sunny.create_waterparked.client.flywheel.tubeConfig
import net.omori_sunny.create_waterparked.client.flywheel.TubeCells
import net.omori_sunny.create_waterparked.client.flywheel.TubeTiles
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeVisual
import net.omori_sunny.create_waterparked.client.ponder.ponderBuffers
import net.omori_sunny.create_waterparked.client.render.WaterslideCurveRenderer
import net.omori_sunny.create_waterparked.client.water.WaterFlowSimulation
import net.omori_sunny.create_waterparked.client.water.render.LiquidMesh
import net.omori_sunny.create_waterparked.ponder.PonderSlideEditUiElement
import net.omori_sunny.create_waterparked.config.ModClientConfig
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorLayout
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.game.flow.solver.SupportGeometry
import net.omori_sunny.create_waterparked.game.physics.SlideSpace
import org.joml.Vector3d
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

class WaterslideTubeBlockEntityRenderer(context: BlockEntityRendererProvider.Context) :
    BlockEntityRenderer<WaterslideAnchorBlockEntity> {

    private class CurveGeometry(
        val peer: BlockPos,
        val bc: BezierConnection,
        val frames: List<WaterslideTubeMesh.TubeSegmentFrame>,
        val wallPrefixArcs: FloatArray,
        val config: WaterslideSectorConfig,
        val rims: TubeRims,
        val meshRadius: Float,
        val renderTube: Boolean,
        val patches: List<BakedPatch>
    ) {
        val lighting = TubeLighting(frames.size)
        val rings by lazy(LazyThreadSafetyMode.NONE) { TubeRings(frames, wallPrefixArcs, LENGTH_SUBDIVISIONS) }
    }

    private class CacheEntry(var tick: Long, val inputs: TubeGeometryInputs,
                             val revision: Long, val curves: List<CurveGeometry>,
                             val supportRevision: Long, val supports: List<WaterslideTubeMesh.SupportBatch>)
    private val cache = java.util.WeakHashMap<WaterslideAnchorBlockEntity, CacheEntry>()

    private val tubeCutout: RenderType = RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS)
    private val tubeTranslucent: RenderType = WaterslideCurveRenderer.GLASS_TRANSLUCENT

    private class RingPoint(val x: Float, val y: Float, val z: Float, val nx: Float, val ny: Float, val nz: Float)

    private class CellCorner(
        val lo: Float, val hi: Float,
        val f0: Float, val f1: Float,
        val c0: Float, val s0: Float,
        val c1: Float, val s1: Float,
        val cm: Float, val sm: Float
    )

    private class CornerPoint(val p: RingPoint, val u: Float, val v: Float, val t: Float = 0f)
    private class BakedPatch(val frame: Int,val glass: Boolean,val vertices: List<CornerPoint>)

    // Some Ponder buffer sources have only one shared builder. A layer switch retires the
    // previous consumer; never keep using that retired builder for a later wall or bracket.
    private class Layers(val source: MultiBufferSource) {
        private var layer: RenderType? = null
        private lateinit var out: VertexConsumer
        fun route(type: RenderType) = object : VertexConsumer {
            override fun addVertex(x: Float,y: Float,z: Float): VertexConsumer {
                if (layer !== type) { out = source.getBuffer(type); layer = type }
                return out.addVertex(x,y,z)
            }
            override fun setColor(r: Int,g: Int,b: Int,a: Int) = out.setColor(r,g,b,a)
            override fun setUv(u: Float,v: Float) = out.setUv(u,v)
            override fun setUv1(u: Int,v: Int) = out.setUv1(u,v)
            override fun setUv2(u: Int,v: Int) = out.setUv2(u,v)
            override fun setNormal(x: Float,y: Float,z: Float) = out.setNormal(x,y,z)
        }
    }

    override fun render(
        be: WaterslideAnchorBlockEntity,
        partialTick: Float,
        poseStack: PoseStack,
        buffers: MultiBufferSource,
        packedLight: Int,
        packedOverlay: Int
    ) {
        val level = be.level ?: return
        if (level !is PonderLevel) WaterslideCurveRenderer.registerClientAnchor(be)
        if (level !== Minecraft.getInstance().level) {
            try {
                net.omori_sunny.create_waterparked.client.render.WaterslideGhostRenderer
                    .renderForBlockEntity(be, poseStack, buffers)
            } catch (t: Throwable) {
                CreateWaterparked.LOGGER.error(
                    "[WaterslideBER] ghost render failed at {}", be.blockPos, t
                )
            }
        }
        // A Ponder section owns the transform and submits BERs, not the world's Flywheel draw list.
        if (level !is PonderLevel && VisualizationManager.supportsVisualization(level) && WaterslideTubeVisual.active(be)) return
        try {
            renderSafe(be, level, poseStack, ponderBuffers(level, buffers))
        } catch (t: Throwable) {
            CreateWaterparked.LOGGER.error(
                "[WaterslideBER] render failed at {}", be.blockPos, t
            )
        }
    }

    private fun renderSafe(
        be: WaterslideAnchorBlockEntity,
        level: Level,
        poseStack: PoseStack,
        buffers: MultiBufferSource
    ) {
        val geometry = geometryFor(be, level)
        val curves = geometry.curves
        if (curves.isEmpty() && geometry.supports.isEmpty()) return

        val base = Vec3.atLowerCornerOf(be.blockPos)

        poseStack.pushPose()
        lastPose = poseStack.last()
        try {
            val layers = Layers(buffers)
            val cutout = layers.route(tubeCutout)
            val translucentBuf = layers.route(tubeTranslucent)
            val now = LiquidMesh.renderSeconds(level)
            val edited = PonderSlideEditUiElement.ponderEditAnchorFor(level)
            for (c in curves) {
                if (!c.renderTube) continue
                emitWalls(be, level, c, cutout, translucentBuf)
                emitCaps(be, level, c, cutout, translucentBuf)
                emitSkeleton(be, level, c, translucentBuf)
                if (edited == c.bc.bePositions.first || edited == c.bc.bePositions.second) {
                    try {
                        emitPonderEditUi(be, level, c, poseStack, translucentBuf)
                    } catch (e: Exception) {
                        CreateWaterparked.LOGGER.error("[WaterslideBER] edit handles failed at {}", be.blockPos, e)
                    }
                }
            }
            for (batch in geometry.supports) {
                val out = if (batch.glass) translucentBuf else cutout
                val light = tubeLight(level, base.add(batch.center))
                val pose = poseStack.last()
                for (v in batch.vertices) {
                    out.addVertex(pose, v.x, v.y, v.z).setColor(batch.tint or 0xff000000.toInt())
                        .setUv(v.u, v.v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                        .setNormal(pose, v.nx, v.ny, v.nz)
                }
            }
            val space = if (level is PonderLevel) SlideSpace.Main else SlideSpace.of(Sable.HELPER.getContaining(be))
            for (c in curves) if (c.renderTube) {
                val water = WaterFlowSimulation.resultFor(level, space, c.bc) ?: continue
                if (water.exists) LiquidMesh.emit(water, base, poseStack.last(),
                    buffers.getBuffer(WaterslideCurveRenderer.TUBE_TRANSLUCENT), now, level)
            }
        } finally {
            lastPose = null
            poseStack.popPose()
        }
    }

    private var cacheGeneration = -1
    private fun geometryFor(be: WaterslideAnchorBlockEntity, level: Level): CacheEntry {
        if (cacheGeneration != LiquidMesh.generation) {
            cache.clear(); whiteUvCache = null; cacheGeneration = LiquidMesh.generation
        }
        val tick = level.gameTime
        val entry = cache[be]
        if (entry?.tick == tick && entry.supportRevision == be.supportRevision &&
            !isEditing(level, be) && level === Minecraft.getInstance().level) return entry
        val inputs = entry?.inputs ?: TubeGeometryInputs()
        val revision = inputs.revision(level, be)
        val supports = WaterslideTubeMesh.supportBatches(level, be)
        if (entry?.revision == revision && entry.supports === supports) { entry.tick = tick; return entry }
        val curves = if (entry?.revision == revision) entry.curves else buildCurves(be, level)
        return CacheEntry(tick, inputs, revision, curves, be.supportRevision, supports).also { cache[be] = it }
    }

    companion object {
        const val LENGTH_SUBDIVISIONS = 4
        private const val CONTROL_RING_OFFSET = 0.75f
        private const val BOUNDARY_RING_GAP = 0.55f

        @JvmStatic
        fun pickSupport(level: Level, rayStart: Vec3, rayDir: Vec3): WaterslideTubeVisual.SupportPick? {
            val reach = Minecraft.getInstance().player?.blockInteractionRange() ?: return null
            val end = rayStart.add(rayDir.normalize().scale(reach))
            var best: WaterslideTubeVisual.SupportPick? = null
            for (be in net.omori_sunny.create_waterparked.client.render.WaterslideCurveRenderer.clientAnchors()) {
                if (be.isRemoved || be.level !== level) continue
                val pose = Sable.HELPER.getContaining(be)?.logicalPose()
                fun local(p: Vec3) = if (pose == null) p else
                    JOMLConversion.toMojang(pose.transformPositionInverse(JOMLConversion.toJOML(p), Vector3d()))
                fun world(p: Vec3) = if (pose == null) p else
                    JOMLConversion.toMojang(pose.transformPosition(JOMLConversion.toJOML(p), Vector3d()))
                val from = local(rayStart)
                val to = local(end)
                if (!be.renderBoundingBox.intersects(AABB(from, to).inflate(.001))) continue
                val faces = WaterslideTubeMesh.supportFaces(level, be)
                val hit = SupportGeometry.pick(faces, from, to) ?: continue
                val distance = hit.fraction * reach
                if (distance >= (best?.distance ?: Double.POSITIVE_INFINITY)) continue
                val points = faces.filter { it.part == hit.face.part }.flatMap { f ->
                    listOf(world(f.a), world(f.b), world(f.c), world(f.d))
                }
                val bounds = AABB(points.minOf { it.x }, points.minOf { it.y }, points.minOf { it.z },
                    points.maxOf { it.x }, points.maxOf { it.y }, points.maxOf { it.z })
                best = WaterslideTubeVisual.SupportPick(be.blockPos, hit.face.part.ordinal, distance, bounds, points, distance)
            }
            return best
        }
    }

    // NeoForge tests the renderer bounds even for off-screen block entities.
    // An exit plane can clip the anchor block while leaving most of the tube visible.
    override fun getRenderBoundingBox(blockEntity: WaterslideAnchorBlockEntity): AABB = blockEntity.renderBoundingBox

    override fun shouldRenderOffScreen(blockEntity: WaterslideAnchorBlockEntity): Boolean = true

    override fun getViewDistance(): Int = 512
    override fun shouldRender(be: WaterslideAnchorBlockEntity, cameraPos: Vec3): Boolean {
        if (be.level is PonderLevel) return true
        val box = be.renderBoundingBox
        if (!box.inflate(256.0).contains(cameraPos)) return false
        // Sodium's global BE pass may bypass the NeoForge bounds check. Plot-local
        // bounds cannot be tested directly against a world-space camera.
        val frustum = net.omori_sunny.create_waterparked.client.portal.PortalRenderer.colorFrustum ?: return true
        return Sable.HELPER.getContaining(be) != null || frustum.isVisible(box)
    }

    // World edit previews are keyed only by BlockPos, so a schematic must read its own anchors directly.
    private fun buildCurves(be: WaterslideAnchorBlockEntity, level: Level): List<CurveGeometry> {
        val out = ArrayList<CurveGeometry>()
        val origin = Vec3.atLowerCornerOf(be.blockPos)
        val defRadius = ModConfig.defaultSlideRadius()
        for (e in be.anchorPeerCurvesView) {
            val raw = e.value ?: continue
            val bc = WaterslideRadiusEdit.previewCurve(level,if (raw.isPrimary) raw else raw.secondary())
            if (!WaterslideTrackMaterials.isWaterslide(bc)) continue
            val peer = e.key
            val r0 = tubeRadius(level, bc.bePositions.first, defRadius)
            val r1 = tubeRadius(level, bc.bePositions.second, defRadius)
            val rails = level !is PonderLevel && Sable.HELPER.getContaining(be) != null
            val frames = try {
                WaterslideTubeMesh.sampleSegments(level, bc, r0, r1, origin,rails)
            } catch (t: Throwable) {
                continue
            }
            if (frames.isEmpty()) continue
            val wallPrefix = FloatArray(frames.size + 1)
            for (i in frames.indices) {
                wallPrefix[i + 1] = wallPrefix[i] + WaterslideTubeMesh.arcLength(frames[i])
            }
            val config = tubeConfig(level, be, peer)
            val patches = net.omori_sunny.create_waterparked.client.fusion.SlideWallGrid.build(level,bc,config,frames,wallPrefix)
            val wallThickness = ModConfig.wallThickness()
            out += CurveGeometry(
                peer, bc, frames, wallPrefix, config, TubeRims.capture(level,bc,config,frames,rails),
                (r0 + r1) * 0.5f, WaterslideTubeVisual.owner(raw,level), patches.map { patch ->
                    val frame = frames[patch.frame]
                    BakedPatch(patch.frame,patch.glass,patch.vertices.map { p ->
                        val f = TubeRing.at(frame,p.z*2)
                        val inner = p.x*p.nx+p.y*p.ny < 0
                        val r = max(.001f,f.radius-WaterslideTubeMesh.BASE_WALL+if (inner) 0f else wallThickness)
                        val pos = f.spine.add(f.lateral.scale((p.x*r).toDouble())).add(f.faceUp.scale((p.y*r).toDouble()))
                        val n = f.lateral.scale(p.nx.toDouble()).add(f.faceUp.scale(p.ny.toDouble()))
                        CornerPoint(RingPoint(pos.x.toFloat(),pos.y.toFloat(),pos.z.toFloat(),n.x.toFloat(),n.y.toFloat(),n.z.toFloat()),p.u,p.v,f.t)
                    })
                }
            )
        }
        return out
    }


    private fun tubeLight(level: Level, world: Vec3): Int =
        LevelRenderer.getLightColor(level, BlockPos.containing(world))

    private fun isEditing(level: Level, be: WaterslideAnchorBlockEntity): Boolean {
        if (level is PonderLevel) {
            val anchor = PonderSlideEditUiElement.ponderEditAnchorFor(level) ?: return false
            return anchor == be.blockPos || be.anchorPeerCurvesView.containsKey(anchor)
        }
        val edit = dev.silvergold.simulatedcoasters.client.track.BezierHandleEditMode.isActive() ||
            SubLevelEditFocus.isActive(level)
        if (!edit) return false
        val anchor = SubLevelEditFocus.activeAnchor(level) ?: return false
        for (raw in be.anchorPeerCurvesView.values) {
            if (anchor == raw.bePositions.first || anchor == raw.bePositions.second) return true
        }
        return false
    }

    private fun spriteFor(blockId: ResourceLocation) = WaterslideTubeMesh.spriteFor(blockId)

    private fun isTranslucentBlock(blockId: ResourceLocation) = WaterslideTubeMesh.isTranslucent(blockId)

    private var lastPose: PoseStack.Pose? = null

    private fun vertex(v: VertexConsumer, p: RingPoint, u: Float, vt: Float, light: Int) =
        vertexColor(v, p, u, vt, light, 1f, 1f, 1f, 1f)

    private fun vertexColor(
        v: VertexConsumer, p: RingPoint, u: Float, vt: Float, light: Int,
        r: Float, g: Float, b: Float, a: Float
    ) {
        val pose = lastPose
        val builder = if (pose != null) v.addVertex(pose, p.x, p.y, p.z)
        else v.addVertex(p.x, p.y, p.z)
        builder.setColor(r, g, b, a)
            .setUv(u, vt)
            .setOverlay(OverlayTexture.NO_OVERLAY)
            .setLight(light)
        // Ponder rotates and flips the slide. Light the same face that we draw.
        if (pose != null) builder.setNormal(pose, p.nx, p.ny, p.nz)
        else builder.setNormal(p.nx, p.ny, p.nz)
    }

    private fun verts4(
        buf: VertexConsumer,
        a: RingPoint, b: RingPoint, d: RingPoint, e: RingPoint,
        ua: Float, va: Float, ub: Float, vb: Float, ud: Float, vd: Float, ue: Float, ve: Float,
        light: Int
    ) {
        vertex(buf, a, ua, va, light)
        vertex(buf, b, ub, vb, light)
        vertex(buf, d, ud, vd, light)
        vertex(buf, e, ue, ve, light)
    }

    private fun verts4ColorV(
        buf: VertexConsumer,
        a: RingPoint, b: RingPoint, d: RingPoint, e: RingPoint,
        ua: Float, va: Float, ub: Float, vb: Float, ud: Float, vd: Float, ue: Float, ve: Float,
        light: Int, r: Float, g: Float, bl: Float,
        aa: Float, ab: Float, ad: Float, ae: Float
    ) {
        vertexColor(buf, a, ua, va, light, r, g, bl, aa)
        vertexColor(buf, b, ub, vb, light, r, g, bl, ab)
        vertexColor(buf, d, ud, vd, light, r, g, bl, ad)
        vertexColor(buf, e, ue, ve, light, r, g, bl, ae)
    }

    private fun verts4Double(
        buf: VertexConsumer,
        a: RingPoint, b: RingPoint, d: RingPoint, e: RingPoint,
        ua: Float, va: Float, ub: Float, vb: Float, ud: Float, vd: Float, ue: Float, ve: Float,
        light: Int
    ) {
        verts4(buf, a, b, d, e, ua, va, ub, vb, ud, vd, ue, ve, light)
        verts4(buf, a, e, d, b, ua, va, ue, ve, ud, vd, ub, vb, light)
    }

    private fun waterQuadDouble(
        buf: VertexConsumer,
        a: RingPoint, b: RingPoint, d: RingPoint, e: RingPoint,
        ua: Float, va: Float, ub: Float, vb: Float, ud: Float, vd: Float, ue: Float, ve: Float,
        light: Int, r: Float, g: Float, bl: Float,
        aa: Float, ab: Float, ad: Float, ae: Float
    ) {
        verts4ColorV(buf, a, b, d, e, ua, va, ub, vb, ud, vd, ue, ve, light, r, g, bl, aa, ab, ad, ae)
        verts4ColorV(buf, a, e, d, b, ua, va, ue, ve, ud, vd, ub, vb, light, r, g, bl, aa, ae, ad, ab)
    }

    private fun Vec3.toRingWithN(n: Vec3): RingPoint =
        RingPoint(x.toFloat(), y.toFloat(), z.toFloat(),
            n.x.toFloat(), n.y.toFloat(), n.z.toFloat())

    private inline fun forEachCell(
        startNorm: Float, sectorDegrees: Float, crossN: Int, action: (CellCorner) -> Unit
    ) {
        TubeCells.visit(startNorm, sectorDegrees, crossN) { s, e, f0, f1, _, _ ->
            val a0 = Math.toRadians(s.toDouble())
            val a1 = Math.toRadians(e.toDouble())
            val c0 = cos(a0).toFloat()
            val s0 = sin(a0).toFloat()
            val c1 = cos(a1).toFloat()
            val s1 = sin(a1).toFloat()
            val midA = a0 + (a1 - a0) / 2.0
            val cm = cos(midA).toFloat()
            val sm = sin(midA).toFloat()
            action(CellCorner(s, e, f0, f1, c0, s0, c1, s1, cm, sm))
        }
    }

    private fun wallCorner(
        ring: TubeRing, totalArc: Float, ghost: Boolean, glass: Boolean,
        x: Float, y: Float, angle: Float, u: Float,
        inner: Boolean, wallThickness: Float,
        texW: Float, texH: Float, border: Float, centerW: Float, centerH: Float,
        su0: Float, su1: Float, sv0: Float, sv1: Float,
        uTilesRaw: Float, uTiles: Float, cm: Float, sm: Float
    ): CornerPoint {
        val t = ring.t
        val pos = ring.point(x, y, angle, inner, wallThickness)
        val nx = if (inner) -cm else cm
        val ny = if (inner) -sm else sm
        val n = ring.lateral.scale(nx.toDouble()).add(ring.faceUp.scale(ny.toDouble()))
        val uFrac: Float
        val vFrac: Float
        if (glass) {
            val sPx = u * uTilesRaw * texW
            uFrac = when {
                sPx < border -> max(sPx, 0.05f) / texW
                sPx > uTilesRaw * texW - border ->
                    min(texW - border + (sPx - (uTilesRaw * texW - border)), texW - 0.05f) / texW
                else -> (border + (sPx % centerW)) / texW
            }
            val vPx = t * 0.5f * texH
            vFrac = ((border + (vPx % centerH)) % texH) / texH
        } else {
            val sPx = u * uTiles * texW
            uFrac = ((border + (sPx % centerW)) % texW) / texW
            val vPx = t * 0.5f * texH
            vFrac = ((border + (vPx % centerH)) % texH) / texH
        }
        var uAtlas = su0 + uFrac * (su1 - su0)
        var vAtlas = sv0 + vFrac * (sv1 - sv0)
        if (glass && !ghost) {
            val arc = ring.arc
            val total = max(totalArc, 0.1f)
            val gTexH = (((sv1 - sv0) * 1024f).roundToInt().toFloat()).coerceIn(1f, 64f)
            val shaderBorder = 2f
            var vPx = -1f
            if (arc < shaderBorder / 16f) {
                vPx = max(arc * 16f, 0.05f)
            } else if (arc > total - shaderBorder / 16f) {
                vPx = min(gTexH - shaderBorder + (arc - (total - shaderBorder / 16f)) * 16f, gTexH - 0.05f)
            }
            if (vPx >= 0f) {
                vAtlas = sv0 + (vPx / gTexH) * (sv1 - sv0)
            }
        }
        return CornerPoint(
            RingPoint(pos.x.toFloat(), pos.y.toFloat(), pos.z.toFloat(),
                n.x.toFloat(), n.y.toFloat(), n.z.toFloat()),
            uAtlas, vAtlas, ring.t
        )
    }

    private fun emitWalls(
        be: WaterslideAnchorBlockEntity, level: Level, c: CurveGeometry,
        cutout: VertexConsumer, translucentBuf: VertexConsumer
    ) {
        val frames = c.frames
        val crossN = WaterslideTubeMesh.crossSections()
        val wallThickness = net.omori_sunny.create_waterparked.config.ModConfig.wallThickness()
        val radius = c.meshRadius
        val totalArc = c.wallPrefixArcs[frames.size]
        val ghost = isEditing(level, be)
        val placed = TubeRims.layout(c.config)
        val base = Vec3.atLowerCornerOf(be.blockPos)

        val lighting = c.lighting
        lighting.sample(frames, base, Minecraft.useAmbientOcclusion(), { it }) { LevelRenderer.getLightColor(level, it) }
        lighting.join(PortalTubeLighting.on(level, c.bc), c.bc, frames, c.wallPrefixArcs)
        for (patch in c.patches) {
            val buf = if (patch.glass || ghost) translucentBuf else cutout
            for (p in patch.vertices) {
                vertexColor(buf,p.p,p.u,p.v,lighting.at(patch.frame, p.t),1f,1f,1f,if (ghost) .35f else 1f)
            }
        }

        for ((idx,p) in placed.withIndex()) {
            val sec = p.sector
            if (sec.material == SectorMaterial.OPEN) continue
            val blockId = sec.blockId ?: continue
            val sprite = spriteFor(blockId) ?: continue
            val glass = isTranslucentBlock(blockId)
            val buf = if (glass || ghost) translucentBuf else cutout
            val tile = net.omori_sunny.create_waterparked.client.fusion.FusionCompat.tiles(sprite)?.isolated
            val texW = (tile?.width ?: sprite.contents().width()).toFloat()
            val texH = (tile?.height ?: sprite.contents().height()).toFloat()
            val border = if (tile != null) 0f else if (glass) WaterslideTubeMesh.borderPxOf(sprite).toFloat() else ModConfig.sectorBorderPx().toFloat()
            val su0 = tile?.u0 ?: sprite.u0
            val su1 = tile?.u1 ?: sprite.u1
            val sv0 = tile?.v0 ?: sprite.v0
            val sv1 = tile?.v1 ?: sprite.v1
            val sectorDegrees = p.endAngle - p.startAngle
            if (sectorDegrees <= 0.001f) continue
            val sectorRadians = Math.toRadians(sectorDegrees.toDouble()).toFloat()
            val uTilesRaw = (radius - WaterslideTubeMesh.BASE_WALL).coerceAtLeast(0.1f) * sectorRadians
            val uTiles = max(uTilesRaw, 1f)
            val centerW = max(texW - 2f * border, 1f)
            val centerH = max(texH - 2f * border, 1f)
            val startNorm = WaterslideSectorLayout.normalize(p.startAngle)

            if (tile == null) forEachCell(startNorm, sectorDegrees, crossN) { cell ->
                for (k in 0 until LENGTH_SUBDIVISIONS) {
                    for (fi in frames.indices) {
                        val first = c.rings[fi, k]
                        val last = c.rings[fi, k+1]
                        val light = lighting.start(fi)
                        val endLight = lighting.end(fi)
                        val alpha = if (ghost) 0.35f else 1f
                        val ia = wallCorner(first, totalArc, ghost, glass,
                            cell.c0, cell.s0, cell.lo, cell.f0, true, wallThickness,
                            texW, texH, border, centerW, centerH, su0, su1, sv0, sv1, uTilesRaw, uTiles, cell.cm, cell.sm)
                        val ib = wallCorner(last, totalArc, ghost, glass,
                            cell.c0, cell.s0, cell.lo, cell.f0, true, wallThickness,
                            texW, texH, border, centerW, centerH, su0, su1, sv0, sv1, uTilesRaw, uTiles, cell.cm, cell.sm)
                        val id = wallCorner(last, totalArc, ghost, glass,
                            cell.c1, cell.s1, cell.hi, cell.f1, true, wallThickness,
                            texW, texH, border, centerW, centerH, su0, su1, sv0, sv1, uTilesRaw, uTiles, cell.cm, cell.sm)
                        val ie = wallCorner(first, totalArc, ghost, glass,
                            cell.c1, cell.s1, cell.hi, cell.f1, true, wallThickness,
                            texW, texH, border, centerW, centerH, su0, su1, sv0, sv1, uTilesRaw, uTiles, cell.cm, cell.sm)
                        emitWallQuad(buf, ia, ib, id, ie, !glass || ghost, light, alpha, endLight)
                        val oa = wallCorner(first, totalArc, ghost, glass,
                            cell.c0, cell.s0, cell.lo, cell.f0, false, wallThickness,
                            texW, texH, border, centerW, centerH, su0, su1, sv0, sv1, uTilesRaw, uTiles, cell.cm, cell.sm)
                        val ob = wallCorner(first, totalArc, ghost, glass,
                            cell.c1, cell.s1, cell.hi, cell.f1, false, wallThickness,
                            texW, texH, border, centerW, centerH, su0, su1, sv0, sv1, uTilesRaw, uTiles, cell.cm, cell.sm)
                        val od = wallCorner(last, totalArc, ghost, glass,
                            cell.c1, cell.s1, cell.hi, cell.f1, false, wallThickness,
                            texW, texH, border, centerW, centerH, su0, su1, sv0, sv1, uTilesRaw, uTiles, cell.cm, cell.sm)
                        val oe = wallCorner(last, totalArc, ghost, glass,
                            cell.c0, cell.s0, cell.lo, cell.f0, false, wallThickness,
                            texW, texH, border, centerW, centerH, su0, su1, sv0, sv1, uTilesRaw, uTiles, cell.cm, cell.sm)
                        emitWallQuad(buf, oa, ob, od, oe, !glass || ghost, light, alpha, endLight)
                    }
                }
            }

            val prev = placed[(idx - 1 + placed.size) % placed.size]
            val next = placed[(idx + 1) % placed.size]
            if (TubeRims.exposed(glass,prev.sector,::isTranslucentBlock)) {
                emitSideWall(c.rings,lighting,buf,p.startAngle,-1f,
                    wallThickness,texW,texH,border,su0,su1,sv0,sv1,ghost)
            }
            if (TubeRims.exposed(glass,next.sector,::isTranslucentBlock)) {
                emitSideWall(c.rings,lighting,buf,p.endAngle,1f,
                    wallThickness,texW,texH,border,su0,su1,sv0,sv1,ghost)
            }
        }
    }

    private fun emitWallQuad(
        buf: VertexConsumer,
        a: CornerPoint, b: CornerPoint, d: CornerPoint, e: CornerPoint,
        doubleSided: Boolean, light: Int, alpha: Float, endLight: Int = light
    ) {
        fun corner(point: CornerPoint) {
            vertexColor(buf, point.p, point.u, point.v, TubeLighting.mix(light, endLight, point.t),
                1f, 1f, 1f, alpha)
        }
        corner(a); corner(b); corner(d); corner(e)
        if (doubleSided) {
            corner(a); corner(e); corner(d); corner(b)
        }
    }

    private fun emitSideWall(
        rings: TubeRings, lighting: TubeLighting, buf: VertexConsumer,
        angleDeg: Float, dir: Float,
        wallThickness: Float, texW: Float, texH: Float, border: Float,
        su0: Float, su1: Float, sv0: Float, sv1: Float, ghost: Boolean
    ) {
        val a = Math.toRadians(angleDeg.toDouble())
        val c = cos(a).toFloat()
        val s = sin(a).toFloat()
        val nx = -s * dir
        val ny = c * dir
        for (k in 0 until LENGTH_SUBDIVISIONS) {
            for (fi in 0 until lighting.size) {
                val first = rings[fi,k]
                val last = rings[fi,k+1]
                val a0 = first.point(c,s,angleDeg,false,wallThickness)
                val a1 = first.point(c,s,angleDeg,true,wallThickness)
                val b1 = last.point(c,s,angleDeg,true,wallThickness)
                val b0 = last.point(c,s,angleDeg,false,wallThickness)
                val width = ((a0.distanceTo(a1)+b0.distanceTo(b1))*.5).toFloat()
                val n0 = first.lateral.scale(nx.toDouble()).add(first.faceUp.scale(ny.toDouble()))
                val n1 = last.lateral.scale(nx.toDouble()).add(last.faceUp.scale(ny.toDouble()))
                fun face(reverse: Boolean) {
                    TubeTiles.quad(a0,a1,b1,b0,0f,width*texW,first.arc*texH,last.arc*texH,
                        texW.toInt(),texH.toInt(),border,reverse) { p,u,v,t ->
                        val normal = TubeTiles.lerp(n0, n1, t.toDouble()).normalize()
                        vertexColor(buf,p.toRingWithN(normal),su0+u*(su1-su0),sv0+v*(sv1-sv0),
                            lighting.at(fi, Mth.lerp(t, first.t, last.t)),1f,1f,1f,if (ghost) .35f else 1f)
                    }
                }
                face(dir < 0f)
                face(dir >= 0f)
            }
        }
    }

    private fun capCorner(
        spine: Vec3, lateral: Vec3, tangent: Vec3, radius: Float,
        x: Float, y: Float, u: Float, v: Float,
        inner: Boolean, capNormal: Vec3,
        glass: Boolean, wallThickness: Float,
        texW: Float, texH: Float, border: Float, centerW: Float, centerH: Float,
        su0: Float, su1: Float, sv0: Float, sv1: Float,
        uTilesRaw: Float, uTiles: Float
    ): CornerPoint {
        val radial = if (inner) max(radius - WaterslideTubeMesh.BASE_WALL, 0.001f)
        else max(radius + (wallThickness - WaterslideTubeMesh.BASE_WALL), 0.001f)
        val up = tangent.cross(lateral).normalize()
        val pos = spine.add(lateral.scale((x * radial).toDouble()))
            .add(up.scale((y * radial).toDouble()))
        val uFrac: Float
        val vFrac: Float
        if (glass) {
            val sPx = u * uTilesRaw * texW
            uFrac = when {
                sPx < border -> max(sPx, 0.05f) / texW
                sPx > uTilesRaw * texW - border ->
                    min(texW - border + (sPx - (uTilesRaw * texW - border)), texW - 0.05f) / texW
                else -> (border + (sPx % centerW)) / texW
            }
            val vPx = v * (wallThickness * 16f)
            vFrac = when {
                vPx < border -> max(vPx, 0.05f) / texH
                vPx > wallThickness * 16f - border ->
                    min(texH - border + (vPx - (wallThickness * 16f - border)), texH - 0.05f) / texH
                else -> (border + (vPx % centerH)) / texH
            }
        } else {
            val sPx = u * uTiles * texW
            uFrac = ((border + (sPx % centerW)) % texW) / texW
            val vPx = v * 0.5f * texH
            vFrac = ((border + (vPx % centerH)) % texH) / texH
        }
        val uAtlas = su0 + uFrac * (su1 - su0)
        val vAtlas = sv0 + vFrac * (sv1 - sv0)
        return CornerPoint(
            RingPoint(pos.x.toFloat(), pos.y.toFloat(), pos.z.toFloat(),
                capNormal.x.toFloat(), capNormal.y.toFloat(), capNormal.z.toFloat()),
            uAtlas, vAtlas
        )
    }

    private fun emitCapQuads(
        buf: VertexConsumer, level: Level, base: Vec3,
        spine: Vec3, lateral: Vec3, tangent: Vec3, radius: Float,
        config: WaterslideSectorConfig, meshRadius: Float,
        start: Boolean, ghost: Boolean, doubleSided: Boolean, light: Int,
        section: FloatArray? = null, glassBuffer: VertexConsumer = buf, cuts: List<TubeRims.Cut>? = null
    ) {
        val crossN = WaterslideTubeMesh.crossSections()
        val wallThickness = net.omori_sunny.create_waterparked.config.ModConfig.wallThickness()
        val capNormal = if (start) tangent.scale(-1.0) else tangent
        for (cut in cuts ?: TubeRims.layout(config).map { TubeRims.Cut(it) }) {
            val p = cut.span
            val sec = p.sector
            if (sec.material == SectorMaterial.OPEN) continue
            val blockId = sec.blockId ?: continue
            val sprite = spriteFor(blockId) ?: continue
            val glass = isTranslucentBlock(blockId)
            val out = if (glass) glassBuffer else buf
            val tile = net.omori_sunny.create_waterparked.client.fusion.FusionCompat.tiles(sprite)?.isolated
            val texW = (tile?.width ?: sprite.contents().width()).toFloat()
            val texH = (tile?.height ?: sprite.contents().height()).toFloat()
            val border = if (tile != null) 0f else if (glass) WaterslideTubeMesh.borderPxOf(sprite).toFloat() else ModConfig.sectorBorderPx().toFloat()
            val su0 = tile?.u0 ?: sprite.u0; val su1 = tile?.u1 ?: sprite.u1
            val sv0 = tile?.v0 ?: sprite.v0; val sv1 = tile?.v1 ?: sprite.v1
            val sectorDegrees = p.endAngle - p.startAngle
            if (sectorDegrees <= 0.001f) continue
            val sectorRadians = Math.toRadians(sectorDegrees.toDouble()).toFloat()
            val uTilesRaw = (meshRadius - WaterslideTubeMesh.BASE_WALL).coerceAtLeast(0.1f) * sectorRadians
            val uTiles = max(uTilesRaw, 1f)
            val centerW = max(texW - 2f * border, 1f)
            val centerH = max(texH - 2f * border, 1f)
            val startNorm = WaterslideSectorLayout.normalize(p.startAngle)
            forEachCell(startNorm, sectorDegrees, crossN) { cell ->
                val alpha = if (ghost) 0.35f else 1f
                val m0 = cut.multiplier(cell.lo,crossN,section)
                val m1 = cut.multiplier(cell.hi,crossN,section)
                if (start) {
                    val a = capCorner(spine, lateral, tangent, radius,
                        cell.c0 * m0, cell.s0 * m0, cell.f0, 1f, false, capNormal,
                        glass, wallThickness, texW, texH, border, centerW, centerH,
                        su0, su1, sv0, sv1, uTilesRaw, uTiles)
                    val b = capCorner(spine, lateral, tangent, radius,
                        cell.c0 * m0, cell.s0 * m0, cell.f0, 0f, true, capNormal,
                        glass, wallThickness, texW, texH, border, centerW, centerH,
                        su0, su1, sv0, sv1, uTilesRaw, uTiles)
                    val d = capCorner(spine, lateral, tangent, radius,
                        cell.c1 * m1, cell.s1 * m1, cell.f1, 0f, true, capNormal,
                        glass, wallThickness, texW, texH, border, centerW, centerH,
                        su0, su1, sv0, sv1, uTilesRaw, uTiles)
                    val e = capCorner(spine, lateral, tangent, radius,
                        cell.c1 * m1, cell.s1 * m1, cell.f1, 1f, false, capNormal,
                        glass, wallThickness, texW, texH, border, centerW, centerH,
                        su0, su1, sv0, sv1, uTilesRaw, uTiles)
                    emitWallQuad(out, a, b, d, e, doubleSided, light, alpha)
                } else {
                    val a = capCorner(spine, lateral, tangent, radius,
                        cell.c0 * m0, cell.s0 * m0, cell.f0, 1f, false, capNormal,
                        glass, wallThickness, texW, texH, border, centerW, centerH,
                        su0, su1, sv0, sv1, uTilesRaw, uTiles)
                    val b = capCorner(spine, lateral, tangent, radius,
                        cell.c1 * m1, cell.s1 * m1, cell.f1, 1f, false, capNormal,
                        glass, wallThickness, texW, texH, border, centerW, centerH,
                        su0, su1, sv0, sv1, uTilesRaw, uTiles)
                    val d = capCorner(spine, lateral, tangent, radius,
                        cell.c1 * m1, cell.s1 * m1, cell.f1, 0f, true, capNormal,
                        glass, wallThickness, texW, texH, border, centerW, centerH,
                        su0, su1, sv0, sv1, uTilesRaw, uTiles)
                    val e = capCorner(spine, lateral, tangent, radius,
                        cell.c0 * m0, cell.s0 * m0, cell.f0, 0f, true, capNormal,
                        glass, wallThickness, texW, texH, border, centerW, centerH,
                        su0, su1, sv0, sv1, uTilesRaw, uTiles)
                    emitWallQuad(out, a, b, d, e, doubleSided, light, alpha)
                }
            }
        }
    }

    private fun emitCaps(
        be: WaterslideAnchorBlockEntity, level: Level, c: CurveGeometry,
        cutout: VertexConsumer, translucentBuf: VertexConsumer
    ) {
        val frames = c.frames
        if (frames.isEmpty()) return
        val first = frames[0]
        val last = frames[frames.size - 1]
        val ghost = isEditing(level, be)
        val buf = if (ghost) translucentBuf else cutout
        val base = Vec3.atLowerCornerOf(be.blockPos)

        if (c.rims.start.isNotEmpty()) {
            val tip = first.prevSpine
            val tan = first.prevTangent
            val light = c.lighting.rim(true) ?: tubeLight(level, tip.add(base))
            emitCapQuads(buf, level, base, tip, first.prevLateral, tan, first.prevRadius,
                c.config, c.meshRadius, start = true, ghost = ghost,
                doubleSided = true, light = light, section = first.prevProfile, glassBuffer = translucentBuf,
                cuts = c.rims.start)
        }
        if (c.rims.end.isNotEmpty()) {
            val tip = last.currSpine
            val tan = last.currTangent
            val light = c.lighting.rim(false) ?: tubeLight(level, tip.add(base))
            emitCapQuads(buf, level, base, tip, last.currLateral, tan, last.currRadius,
                c.config, c.meshRadius, start = false, ghost = ghost,
                doubleSided = true, light = light, section = last.currProfile, glassBuffer = translucentBuf,
                cuts = c.rims.end)
        }
    }

    private fun emitPonderEditUi(
        be: WaterslideAnchorBlockEntity, level: Level, c: CurveGeometry,
        poseStack: PoseStack, buf: VertexConsumer
    ) {
        val mat = poseStack.last().pose()
        val uv = whiteSpriteUv()
        val crossN = WaterslideTubeMesh.crossSections()
        val ringSegs = 24
        val frames = c.frames
        val endFrames = listOf(
            Pair(frames.first(), c.bc.bePositions.first),
            Pair(frames.last(), c.bc.bePositions.second)
        )
        for ((endFrame, anchor) in endFrames) {
            val start = anchor == c.bc.bePositions.first
            val lat = if (start) endFrame.prevLateral else endFrame.currLateral
            val tan = if (start) endFrame.prevTangent else endFrame.currTangent
            if (lat.lengthSqr() < 1.0E-12) continue
            val up = tan.cross(lat).normalize()
            if (up.lengthSqr() < 1.0E-12) continue
            val centerLocal = if (start) endFrame.prevSpine else endFrame.currSpine
            val latN = lat.normalize()
            val radius = if (start) endFrame.prevRadius else endFrame.currRadius
            val light = tubeLight(level, centerLocal.add(Vec3.atLowerCornerOf(be.blockPos)))
            ringQuadsLocal(buf, mat, centerLocal, latN, up, radius, ringSegs, 0.0, uv, light,
                0.2f, 0.9f, 1.0f, 1.0f)
            val ringRadius = radius + CONTROL_RING_OFFSET
            ringQuadsLocal(buf, mat, centerLocal, latN, up, ringRadius, crossN, 90.0, uv, light,
                0.15f, 0.85f, 1.0f, 1.0f)
            val anchorBe = level.getBlockEntity(anchor) as? WaterslideAnchorBlockEntity
            val peer = if (c.bc.bePositions.first == anchor) c.bc.bePositions.second else c.bc.bePositions.first
            if (anchorBe != null) {
                val placed = WaterslideSectorLayout.place(anchorBe.sectorConfigFor(peer))
                for (p in placed) {
                    val rad = Math.toRadians(p.centerAngle.toDouble())
                    val pos = centerLocal.add(latN.scale(Math.cos(rad) * ringRadius)).add(up.scale(Math.sin(rad) * ringRadius))
                    diamondQuadLocal(buf, mat, pos, latN, up, 0.11f, uv, light, 1f, 0.9f, 0.1f)
                }
                if (placed.size >= 2) {
                    val boundaryRadius = ringRadius + BOUNDARY_RING_GAP
                    val seen = HashSet<Float>()
                    for (p in placed) {
                        val angle = WaterslideSectorLayout.normalize(p.endAngle)
                        if (!seen.add(angle)) continue
                        val rad = Math.toRadians(angle.toDouble())
                        val pos = centerLocal.add(latN.scale(Math.cos(rad) * boundaryRadius)).add(up.scale(Math.sin(rad) * boundaryRadius))
                        val normal = latN.scale(Math.cos(rad)).add(up.scale(Math.sin(rad))).normalize()
                        diamondQuadLocal(buf, mat, pos, normal, tan.cross(normal).normalize(), 0.11f, uv, light, 1f, 1f, 1f)
                    }
                }
            }
            val tip = centerLocal.add(latN.scale(radius.toDouble()))
            diamondQuadLocal(buf, mat, tip, latN, up, 0.22f, uv, light, 1f, 0.9f, 0.1f)
        }
    }

    private fun ringQuadsLocal(
        buf: VertexConsumer, mat: org.joml.Matrix4f,
        center: Vec3, lat: Vec3, up: Vec3, radius: Float, segments: Int,
        startDeg: Double, uv: FloatArray, light: Int, r: Float, g: Float, b: Float, a: Float
    ) {
        val degStep = 360.0 / segments
        for (i in 0 until segments) {
            val a0 = Math.toRadians(startDeg + i * degStep)
            val a1 = Math.toRadians(startDeg + (i + 1) * degStep)
            val p0 = center.add(lat.scale(Math.cos(a0) * radius)).add(up.scale(Math.sin(a0) * radius))
            val p1 = center.add(lat.scale(Math.cos(a1) * radius)).add(up.scale(Math.sin(a1) * radius))
            val am = (a0 + a1) / 2.0
            val w = lat.scale(Math.cos(am)).add(up.scale(Math.sin(am))).normalize().scale(0.045)
            coloredQuadLocal(buf, mat, p0.subtract(w), p0.add(w), p1.add(w), p1.subtract(w),
                uv, light, r, g, b, a)
        }
    }

    private fun diamondQuadLocal(
        buf: VertexConsumer, mat: org.joml.Matrix4f,
        center: Vec3, ax: Vec3, ay: Vec3, half: Float,
        uv: FloatArray, light: Int, r: Float, g: Float, b: Float
    ) {
        val h = half.toDouble()
        coloredQuadLocal(buf, mat,
            center.add(ax.scale(h)), center.add(ay.scale(h)),
            center.subtract(ax.scale(h)), center.subtract(ay.scale(h)),
            uv, light, r, g, b, 1f)
    }

    private fun coloredQuadLocal(
        buf: VertexConsumer, mat: org.joml.Matrix4f,
        p0: Vec3, p1: Vec3, p2: Vec3, p3: Vec3,
        uv: FloatArray, light: Int, r: Float, g: Float, b: Float, a: Float
    ) {
        // Handles must remain visible from both sides of a rotating section on the culled glass layer.
        for (p in listOf(p0, p1, p2, p3, p0, p3, p2, p1)) {
            buf.addVertex(mat, p.x.toFloat(), p.y.toFloat(), p.z.toFloat())
                .setColor(r, g, b, a)
                .setUv(uv[0], uv[1])
                .setLight(light)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setNormal(0f, 1f, 0f)
        }
    }

    private var whiteUvCache: FloatArray? = null

    private fun whiteSpriteUv(): FloatArray {
        val cached = whiteUvCache
        if (cached != null) return cached
        val sprite = Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS)
            .apply(ResourceLocation.withDefaultNamespace("block/white_concrete"))
        val uv = floatArrayOf((sprite.u0 + sprite.u1) * 0.5f, (sprite.v0 + sprite.v1) * 0.5f)
        whiteUvCache = uv
        return uv
    }

    private fun emitSkeleton(
        be: WaterslideAnchorBlockEntity, level: Level, c: CurveGeometry,
        translucentBuf: VertexConsumer
    ) {
        if (!isEditing(level, be)) return
        if (!ModClientConfig.showSkeletonWhenTranslucent()) return
        val frames = c.frames
        if (frames.size < 2) return
        val base = Vec3.atLowerCornerOf(be.blockPos)
        for (i in 0 until frames.size) {
            val f = frames[i]
            val junction = f.prevSpine
            val tan = f.prevTangent
            val light = tubeLight(level, junction.add(base))
            emitCapQuads(translucentBuf, level, base, junction, f.prevLateral, tan, f.prevRadius,
                c.config, c.meshRadius, start = false, ghost = true, doubleSided = true, light = light)
        }
    }
}
