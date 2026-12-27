package net.omori_sunny.create_waterparked.client.renderer

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import com.simibubi.create.content.trains.track.BezierConnection
import dev.engine_room.flywheel.api.visualization.VisualizationManager
import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.companion.math.JOMLConversion
import dev.silvergold.simulatedcoasters.track.CoasterBezierRailFrames
import dev.silvergold.simulatedcoasters.track.anchor.CoasterAnchorpointBlockEntity
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.LevelRenderer
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.client.renderer.texture.SpriteContents
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.client.renderer.texture.TextureAtlasSprite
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
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSupportPart
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.flow.solver.SupportGeometry
import net.omori_sunny.create_waterparked.game.SlideProfile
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
        val meshRadius: Float,
        val renderTube: Boolean,
        val patches: List<BakedPatch>
    )

    private class CacheEntry(var tick: Long, val signature: String, val curves: List<CurveGeometry>,
                             val supportRevision: Long, val supports: List<WaterslideTubeMesh.SupportBatch>)
    private val cache = java.util.WeakHashMap<WaterslideAnchorBlockEntity, CacheEntry>()

    private val tubeCutout: RenderType = RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS)
    private val tubeTranslucent: RenderType = WaterslideCurveRenderer.GLASS_TRANSLUCENT

    private class RingPoint(val x: Float, val y: Float, val z: Float, val nx: Float, val ny: Float, val nz: Float)

    private class FrameEval(
        val spine: Vec3, val tangent: Vec3, val lateral: Vec3, val faceUp: Vec3, val radius: Float
    )

    private class CellCorner(
        val lo: Float, val hi: Float,
        val f0: Float, val f1: Float,
        val c0: Float, val s0: Float,
        val c1: Float, val s1: Float,
        val cm: Float, val sm: Float
    )

    private class CornerPoint(val p: RingPoint, val u: Float, val v: Float)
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
            cache.clear(); borderCache.clear(); whiteUvCache = null; cacheGeneration = LiquidMesh.generation
        }
        val tick = level.gameTime
        val entry = cache[be]
        if (entry?.tick == tick && entry.supportRevision == be.supportRevision &&
            !isEditing(level, be) && level === Minecraft.getInstance().level) return entry
        val sig = signature(be, level)
        val supports = WaterslideTubeMesh.supportBatches(level, be)
        if (entry?.signature == sig && entry.supports === supports) { entry.tick = tick; return entry }
        val curves = if (entry?.signature == sig) entry.curves else buildCurves(be, level)
        return CacheEntry(tick, sig, curves, be.supportRevision, supports).also { cache[be] = it }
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

    override fun shouldRenderOffScreen(blockEntity: WaterslideAnchorBlockEntity): Boolean = true

    override fun getViewDistance(): Int = 512
    override fun shouldRender(be: WaterslideAnchorBlockEntity, cameraPos: Vec3): Boolean =
        be.level is PonderLevel || be.renderBoundingBox.inflate(256.0).contains(cameraPos)

    // World edit previews are keyed only by BlockPos, so a schematic must read its own anchors directly.
    private fun radiusAt(level: Level, pos: BlockPos, fallback: Float): Float =
        if (level is PonderLevel) SlideCurveGeometry.radiusAt(level, pos) else WaterslideRadiusEdit.radiusAt(level, pos, fallback)

    private fun buildCurves(be: WaterslideAnchorBlockEntity, level: Level): List<CurveGeometry> {
        val out = ArrayList<CurveGeometry>()
        val origin = Vec3.atLowerCornerOf(be.blockPos)
        val defRadius = ModConfig.defaultSlideRadius()
        for (e in be.anchorPeerCurvesView) {
            val raw = e.value ?: continue
            val bc = if (raw.isPrimary) raw else raw.secondary()
            if (!WaterslideTrackMaterials.isWaterslide(bc)) continue
            val peer = e.key
            val r0 = radiusAt(level, bc.bePositions.first, defRadius)
            val r1 = radiusAt(level, bc.bePositions.second, defRadius)
            val frames = try {
                WaterslideTubeMesh.sampleSegments(level, bc, r0, r1, origin)
            } catch (t: Throwable) {
                continue
            }
            if (frames.isEmpty()) continue
            val wallPrefix = FloatArray(frames.size + 1)
            for (i in frames.indices) {
                wallPrefix[i + 1] = wallPrefix[i] + WaterslideTubeMesh.arcLength(frames[i])
            }
            val config = be.sectorConfigFor(peer)
            val patches = net.omori_sunny.create_waterparked.client.fusion.SlideWallGrid.build(level,bc,config,frames,wallPrefix)
            val wallThickness = ModConfig.wallThickness()
            out += CurveGeometry(
                peer, bc, frames, wallPrefix, config,
                (r0 + r1) * 0.5f, WaterslideTubeVisual.owner(raw,level), patches.map { patch ->
                    val frame = frames[patch.frame]
                    BakedPatch(patch.frame,patch.glass,patch.vertices.map { p ->
                        val f = evalFrame(frame,p.z*2)
                        val inner = p.x*p.nx+p.y*p.ny < 0
                        val r = max(.001f,f.radius-WaterslideTubeMesh.BASE_WALL+if (inner) 0f else wallThickness)
                        val pos = f.spine.add(f.lateral.scale((p.x*r).toDouble())).add(f.faceUp.scale((p.y*r).toDouble()))
                        val n = f.lateral.scale(p.nx.toDouble()).add(f.faceUp.scale(p.ny.toDouble()))
                        CornerPoint(RingPoint(pos.x.toFloat(),pos.y.toFloat(),pos.z.toFloat(),n.x.toFloat(),n.y.toFloat(),n.z.toFloat()),p.u,p.v)
                    })
                }
            )
        }
        return out
    }


    private fun signature(be: WaterslideAnchorBlockEntity, level: Level): String {
        val sb = StringBuilder()
        sb.append(ModClientConfig.fusionConnectedTextures()).append('|').append(LiquidMesh.generation)
        for (raw in be.anchorPeerCurvesView.values) sb.append(WaterslideTubeVisual.owner(raw,level))
        sb.append(ModClientConfig.polygonScale()).append('|')
            .append(net.omori_sunny.create_waterparked.config.ModConfig.wallThickness()).append('|')
            .append(radiusAt(level, be.blockPos, be.radius)).append('|')
            .append(be.supportRevision).append('|').append(be.mountingFace).append('|')
            .append(be.supportMaterial(WaterslideSupportPart.BRACKET)).append('|')
            .append(be.supportMaterial(WaterslideSupportPart.BEAM)).append('|')
            .append(be.isSupportVisible(WaterslideSupportPart.BEAM)).append('|')
        for ((peer, cfg) in be.sectorConfigs) {
            sb.append(peer.asLong()).append('=').append(cfg.startAngle).append(';')
            for (s in cfg.sectors) {
                sb.append(s.id).append(',').append(s.material).append(',').append(s.blockId)
                    .append(',').append(s.type).append(',').append(s.widthDegrees).append(';')
            }
        }
        for ((peer, profile) in be.curveProfiles) {
            sb.append("p").append(peer.asLong()).append('=').append(profile.signature()).append(';')
        }
        for (e in be.anchorPeerCurvesView) {
            val raw = e.value ?: continue
            val neighborBe = level.getBlockEntity(e.key) as? WaterslideAnchorBlockEntity
            if (ModClientConfig.fusionConnectedTextures()) neighborBe?.sectorConfigs?.forEach { (pos,cfg) ->
                sb.append(pos.asLong()).append(cfg.startAngle).append(cfg.sectors)
            }
            sb.append(radiusAt(level, e.key, ModConfig.defaultSlideRadius()))
                .append('|').append(neighborBe?.legCount()).append('|')
            for ((nKey, nProfile) in neighborBe?.curveProfiles ?: emptyMap()) {
                sb.append("n").append(e.key.asLong()).append('>').append(nKey.asLong())
                    .append('=').append(nProfile.signature()).append(';')
            }
        }
        for (e in be.anchorPeerCurvesView) {
            val raw = e.value ?: continue
            val bc = if (raw.isPrimary) raw else raw.secondary()
            sb.append(e.key.asLong()).append('=')
                .append(raw.isPrimary).append(',')
                .append(bc.bePositions.first.asLong()).append(',')
                .append(bc.bePositions.second.asLong()).append(',')
                .append(bc.getSegmentCount()).append(';')
            sb.append(bc.starts.first.x).append(',').append(bc.starts.first.y).append(',').append(bc.starts.first.z).append(',')
                .append(bc.starts.second.x).append(',').append(bc.starts.second.y).append(',').append(bc.starts.second.z).append(',')
                .append(bc.axes.first.x).append(',').append(bc.axes.first.y).append(',').append(bc.axes.first.z).append(',')
                .append(bc.axes.second.x).append(',').append(bc.axes.second.y).append(',').append(bc.axes.second.z).append(';')
        }
        return sb.toString()
    }

    private fun arcLenTo(c0: Vec3, c1: Vec3, c2: Vec3, c3: Vec3, v: Float): Float {
        var sum = 0.0
        for (i in 0 until 8) {
            val t0 = v * i / 8f
            val t1 = v * (i + 1) / 8f
            val m0 = 1f - t0
            val m1 = 1f - t1
            val d0 = c1.subtract(c0).scale(3.0 * m0 * m0)
                .add(c2.subtract(c1).scale(6.0 * m0 * t0))
                .add(c3.subtract(c2).scale(3.0 * t0 * t0))
            val d1 = c1.subtract(c0).scale(3.0 * m1 * m1)
                .add(c2.subtract(c1).scale(6.0 * m1 * t1))
                .add(c3.subtract(c2).scale(3.0 * t1 * t1))
            sum += (d0.length() + d1.length()) * 0.5 * (t1 - t0).toDouble()
        }
        return sum.toFloat()
    }

    private fun evalFrame(f: WaterslideTubeMesh.TubeSegmentFrame, t: Float): FrameEval {
        val td = t.toDouble()
        val omt = 1.0 - td
        val chord = f.currSpine.subtract(f.prevSpine)
        val chordLen = chord.length()
        val handle = chordLen / 3.0
        val c0 = f.prevSpine
        val c1 = f.prevSpine.add(f.prevTangent.scale(handle))
        val c2 = f.currSpine.subtract(f.currTangent.scale(handle))
        val c3 = f.currSpine
        val spine = c0.scale(omt * omt * omt)
            .add(c1.scale(3.0 * omt * omt * td))
            .add(c2.scale(3.0 * omt * td * td))
            .add(c3.scale(td * td * td))
        val deriv = c1.subtract(c0).scale(3.0 * omt * omt)
            .add(c2.subtract(c1).scale(6.0 * omt * td))
            .add(c3.subtract(c2).scale(3.0 * td * td))
        val dLenSq = deriv.lengthSqr()
        val tangent = if (dLenSq > 1.0E-12) deriv.scale(1.0 / sqrt(dLenSq))
        else if (chord.lengthSqr() > 1.0E-12) chord.normalize()
        else Vec3(0.0, 0.0, 1.0)
        val latLin = f.prevLateral.scale(omt).add(f.currLateral.scale(td))
        val latPerp = latLin.subtract(tangent.scale(latLin.dot(tangent)))
        val lateral = if (latPerp.lengthSqr() > 1.0E-12) latPerp.normalize()
        else {
            val fallback = if (abs(tangent.y) < 0.9) Vec3(0.0, 1.0, 0.0)
            else Vec3(1.0, 0.0, 0.0)
            fallback.subtract(tangent.scale(fallback.dot(tangent))).normalize()
        }
        val faceUp = tangent.cross(lateral).normalize()
        val radius = max(Mth.lerp(t, f.prevRadius, f.currRadius), 0.001f)
        return FrameEval(spine, tangent, lateral, faceUp, radius)
    }

    private fun tubeLight(level: Level, world: Vec3): Int =
        LevelRenderer.getLightColor(level, BlockPos.containing(world))

    private fun isOpenEnd(level: Level, anchor: BlockPos): Boolean {
        val anchorBe = level.getBlockEntity(anchor) as? CoasterAnchorpointBlockEntity ?: return false
        return anchorBe.legCount() == 1
    }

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
            val bc = if (raw.isPrimary) raw else raw.secondary() ?: continue
            if (anchor == bc.bePositions.first || anchor == bc.bePositions.second) return true
        }
        return false
    }

    private fun spriteFor(blockId: ResourceLocation) = WaterslideTubeMesh.spriteFor(blockId)

    private fun isTranslucentBlock(blockId: ResourceLocation) = WaterslideTubeMesh.isTranslucent(blockId)

    private fun borderPxOf(sprite: TextureAtlasSprite): Int {
        val key = sprite.contents().name().toString()
        return borderCache.getOrPut(key) {
            try {
                val field = SpriteContents::class.java.getDeclaredField("mipmapLevelsImages")
                field.isAccessible = true
                val img = (field.get(sprite.contents()) as? Array<*>)?.firstOrNull()
                    ?: return@getOrPut 1
                val cls = img.javaClass
                val w = cls.getMethod("getWidth").invoke(img) as Int
                val h = cls.getMethod("getHeight").invoke(img) as Int
                val rgba = cls.getMethod("getPixelRGBA", Int::class.java, Int::class.java)
                fun alpha(x: Int, y: Int): Int =
                    ((rgba.invoke(img, x, y) as Int) ushr 24) and 0xFF
                var left = Int.MAX_VALUE
                var right = Int.MAX_VALUE
                var top = Int.MAX_VALUE
                var bottom = Int.MAX_VALUE
                for (y in 0 until h) {
                    var l = 0
                    for (x in 0 until w) { if (alpha(x, y) >= 128) l++ else break }
                    var r = 0
                    for (x in w - 1 downTo 0) { if (alpha(x, y) >= 128) r++ else break }
                    if (l < left) left = l
                    if (r < right) right = r
                }
                for (x in 0 until w) {
                    var t = 0
                    for (y in 0 until h) { if (alpha(x, y) >= 128) t++ else break }
                    var b = 0
                    for (y in h - 1 downTo 0) { if (alpha(x, y) >= 128) b++ else break }
                    if (t < top) top = t
                    if (b < bottom) bottom = b
                }
                maxOf(left, right, top, bottom).coerceIn(1, 8)
            } catch (e: Throwable) {
                1
            }
        }
    }

    private val borderCache = java.util.concurrent.ConcurrentHashMap<String, Int>()

    private var lastPose: PoseStack.Pose? = null

    private fun vertex(v: VertexConsumer, p: RingPoint, u: Float, vt: Float, light: Int) {
        val pose = lastPose
        val builder = if (pose != null) v.addVertex(pose, p.x, p.y, p.z)
        else v.addVertex(p.x, p.y, p.z)
        builder.setColor(1f, 1f, 1f, 1f)
            .setUv(u, vt)
            .setOverlay(OverlayTexture.NO_OVERLAY)
            .setLight(light)
            .setNormal(p.nx, p.ny, p.nz)
    }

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
            .setNormal(p.nx, p.ny, p.nz)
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

    private fun verts4Color(
        buf: VertexConsumer,
        a: RingPoint, b: RingPoint, d: RingPoint, e: RingPoint,
        ua: Float, va: Float, ub: Float, vb: Float, ud: Float, vd: Float, ue: Float, ve: Float,
        light: Int, r: Float, g: Float, bl: Float, al: Float
    ) {
        vertexColor(buf, a, ua, va, light, r, g, bl, al)
        vertexColor(buf, b, ub, vb, light, r, g, bl, al)
        vertexColor(buf, d, ud, vd, light, r, g, bl, al)
        vertexColor(buf, e, ue, ve, light, r, g, bl, al)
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

    private fun forEachCell(
        startNorm: Float, sectorDegrees: Float,
        crossN: Int, degStep: Float, gridAnchor: Float,
        clipLo: Float, clipHi: Float,
        action: (CellCorner) -> Unit
    ) {
        val intervals = if (startNorm + sectorDegrees <= 360f)
            listOf(startNorm to startNorm + sectorDegrees)
        else
            listOf(startNorm to 360f, 0f to startNorm + sectorDegrees - 360f)
        for ((lo, hi) in intervals) {
            val wrap = if (lo == startNorm) 0f else 360f
            for (j in 0 until crossN) {
                val raw0 = gridAnchor + j * degStep
                val raw1 = gridAnchor + (j + 1) * degStep
                val cells = if (raw1 <= 360f) listOf(raw0 to raw1)
                else if (raw0 >= 360f) listOf(raw0 - 360f to raw1 - 360f)
                else listOf(raw0 to 360f, 0f to raw1 - 360f)
                for ((cg0, cg1) in cells) {
                    val s = max(max(cg0, lo), clipLo)
                    val e = min(min(cg1, hi), clipHi)
                    if (e <= s) continue
                    val f0 = (s + wrap - startNorm) / sectorDegrees
                    val f1 = (e + wrap - startNorm) / sectorDegrees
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
        }
    }

    private fun wallCorner(
        frame: WaterslideTubeMesh.TubeSegmentFrame, frameIndex: Int,
        wallPrefixArcs: FloatArray, totalArc: Float,
        ghost: Boolean, glass: Boolean, t: Float, x: Float, y: Float, u: Float,
        inner: Boolean, wallThickness: Float,
        texW: Float, texH: Float, border: Float, centerW: Float, centerH: Float,
        su0: Float, su1: Float, sv0: Float, sv1: Float,
        uTilesRaw: Float, uTiles: Float, cm: Float, sm: Float
    ): CornerPoint {
        val ev = evalFrame(frame, t)
        val radial = if (inner) max(ev.radius - WaterslideTubeMesh.BASE_WALL, 0.001f)
        else max(ev.radius + (wallThickness - WaterslideTubeMesh.BASE_WALL), 0.001f)
        val section = SlideProfile.blend(frame.prevProfile, frame.currProfile, t)
        val m = if (section == null) 1f
        else SlideProfile.multiplierAt(section, Math.toDegrees(kotlin.math.atan2(y.toDouble(), x.toDouble())).toFloat())
        val xs = x * m
        val ys = y * m
        val nx = if (inner) -cm else cm
        val ny = if (inner) -sm else sm
        val pos = ev.spine.add(ev.lateral.scale((xs * radial).toDouble()))
            .add(ev.faceUp.scale((ys * radial).toDouble()))
        val n = ev.lateral.scale(nx.toDouble()).add(ev.faceUp.scale(ny.toDouble()))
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
            val chord = frame.currSpine.subtract(frame.prevSpine)
            val handle = chord.length() / 3.0
            val c0 = frame.prevSpine
            val c1 = frame.prevSpine.add(frame.prevTangent.scale(handle))
            val c2 = frame.currSpine.subtract(frame.currTangent.scale(handle))
            val c3 = frame.currSpine
            val arc = wallPrefixArcs[frameIndex] + arcLenTo(c0, c1, c2, c3, t)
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
            uAtlas, vAtlas
        )
    }

    private fun emitWalls(
        be: WaterslideAnchorBlockEntity, level: Level, c: CurveGeometry,
        cutout: VertexConsumer, translucentBuf: VertexConsumer
    ) {
        val frames = c.frames
        val crossN = WaterslideTubeMesh.crossSections()
        val degStep = 360f / crossN
        val gridAnchor = 90f
        val wallThickness = net.omori_sunny.create_waterparked.config.ModConfig.wallThickness()
        val radius = c.meshRadius
        val totalArc = c.wallPrefixArcs[frames.size]
        val ghost = isEditing(level, be)
        val placed = WaterslideSectorLayout.place(c.config)
        val base = Vec3.atLowerCornerOf(be.blockPos)

        val frameLights = IntArray(frames.size)
        for (i in frames.indices) {
            val f = frames[i]
            val mid = f.prevSpine.add(f.currSpine).scale(0.5)
            frameLights[i] = tubeLight(level, mid.add(base))
        }
        for (patch in c.patches) {
            val buf = if (patch.glass || ghost) translucentBuf else cutout
            for (p in patch.vertices) {
                vertexColor(buf,p.p,p.u,p.v,frameLights[patch.frame],1f,1f,1f,if (ghost) .35f else 1f)
            }
        }

        for (p in placed) {
            val sec = p.sector
            if (sec.material == SectorMaterial.OPEN) continue
            val blockId = sec.blockId ?: continue
            val sprite = spriteFor(blockId) ?: continue
            val glass = isTranslucentBlock(blockId)
            val buf = if (glass || ghost) translucentBuf else cutout
            val tile = net.omori_sunny.create_waterparked.client.fusion.FusionCompat.tiles(sprite)?.isolated
            val texW = (tile?.width ?: sprite.contents().width()).toFloat()
            val texH = (tile?.height ?: sprite.contents().height()).toFloat()
            val border = if (tile != null) 0f else if (glass) borderPxOf(sprite).toFloat() else ModConfig.sectorBorderPx().toFloat()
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

            if (tile == null) forEachCell(startNorm, sectorDegrees, crossN, degStep, gridAnchor, 0f, 360f) { cell ->
                for (k in 0 until LENGTH_SUBDIVISIONS) {
                    val z0 = k / (2f * LENGTH_SUBDIVISIONS)
                    val z1 = (k + 1) / (2f * LENGTH_SUBDIVISIONS)
                    val t0 = z0 * 2f
                    val t1 = z1 * 2f
                    for (fi in frames.indices) {
                        val frame = frames[fi]
                        val light = frameLights[fi]
                        val alpha = if (ghost) 0.35f else 1f
                        val ia = wallCorner(frame, fi, c.wallPrefixArcs, totalArc, ghost, glass,
                            t0, cell.c0, cell.s0, cell.f0, true, wallThickness,
                            texW, texH, border, centerW, centerH, su0, su1, sv0, sv1, uTilesRaw, uTiles, cell.cm, cell.sm)
                        val ib = wallCorner(frame, fi, c.wallPrefixArcs, totalArc, ghost, glass,
                            t1, cell.c0, cell.s0, cell.f0, true, wallThickness,
                            texW, texH, border, centerW, centerH, su0, su1, sv0, sv1, uTilesRaw, uTiles, cell.cm, cell.sm)
                        val id = wallCorner(frame, fi, c.wallPrefixArcs, totalArc, ghost, glass,
                            t1, cell.c1, cell.s1, cell.f1, true, wallThickness,
                            texW, texH, border, centerW, centerH, su0, su1, sv0, sv1, uTilesRaw, uTiles, cell.cm, cell.sm)
                        val ie = wallCorner(frame, fi, c.wallPrefixArcs, totalArc, ghost, glass,
                            t0, cell.c1, cell.s1, cell.f1, true, wallThickness,
                            texW, texH, border, centerW, centerH, su0, su1, sv0, sv1, uTilesRaw, uTiles, cell.cm, cell.sm)
                        emitWallQuad(buf, ia, ib, id, ie, !glass || ghost, light, alpha)
                        val oa = wallCorner(frame, fi, c.wallPrefixArcs, totalArc, ghost, glass,
                            t0, cell.c0, cell.s0, cell.f0, false, wallThickness,
                            texW, texH, border, centerW, centerH, su0, su1, sv0, sv1, uTilesRaw, uTiles, cell.cm, cell.sm)
                        val ob = wallCorner(frame, fi, c.wallPrefixArcs, totalArc, ghost, glass,
                            t0, cell.c1, cell.s1, cell.f1, false, wallThickness,
                            texW, texH, border, centerW, centerH, su0, su1, sv0, sv1, uTilesRaw, uTiles, cell.cm, cell.sm)
                        val od = wallCorner(frame, fi, c.wallPrefixArcs, totalArc, ghost, glass,
                            t1, cell.c1, cell.s1, cell.f1, false, wallThickness,
                            texW, texH, border, centerW, centerH, su0, su1, sv0, sv1, uTilesRaw, uTiles, cell.cm, cell.sm)
                        val oe = wallCorner(frame, fi, c.wallPrefixArcs, totalArc, ghost, glass,
                            t1, cell.c0, cell.s0, cell.f0, false, wallThickness,
                            texW, texH, border, centerW, centerH, su0, su1, sv0, sv1, uTilesRaw, uTiles, cell.cm, cell.sm)
                        emitWallQuad(buf, oa, ob, od, oe, !glass || ghost, light, alpha)
                    }
                }
            }

            if (!ghost) {
                val idx = placed.indexOf(p)
                val prev = placed[(idx - 1 + placed.size) % placed.size]
                val next = placed[(idx + 1) % placed.size]
                val prevOpenLike = prev.sector.material == SectorMaterial.OPEN ||
                    (!glass && prev.sector.blockId != null &&
                        isTranslucentBlock(prev.sector.blockId))
                val nextOpenLike = next.sector.material == SectorMaterial.OPEN ||
                    (!glass && next.sector.blockId != null &&
                        isTranslucentBlock(next.sector.blockId))
                if (prevOpenLike) {
                    emitSideWall(frames, frameLights, buf, p.startAngle, -1f,
                        wallThickness, radius, texW, texH, border, su0, su1, sv0, sv1,
                        centerW, centerH, glass)
                }
                if (nextOpenLike) {
                    emitSideWall(frames, frameLights, buf, p.endAngle, 1f,
                        wallThickness, radius, texW, texH, border, su0, su1, sv0, sv1,
                        centerW, centerH, glass)
                }
            }
        }
    }

    private fun emitWallQuad(
        buf: VertexConsumer,
        a: CornerPoint, b: CornerPoint, d: CornerPoint, e: CornerPoint,
        doubleSided: Boolean, light: Int, alpha: Float
    ) {
        if (doubleSided) {
            verts4Color(buf, a.p, b.p, d.p, e.p,
                a.u, a.v, b.u, b.v, d.u, d.v, e.u, e.v, light, 1f, 1f, 1f, alpha)
            verts4Color(buf, a.p, e.p, d.p, b.p,
                a.u, a.v, e.u, e.v, d.u, d.v, b.u, b.v, light, 1f, 1f, 1f, alpha)
        } else {
            verts4Color(buf, a.p, b.p, d.p, e.p,
                a.u, a.v, b.u, b.v, d.u, d.v, e.u, e.v, light, 1f, 1f, 1f, alpha)
        }
    }

    private fun emitSideWall(
        frames: List<WaterslideTubeMesh.TubeSegmentFrame>, frameLights: IntArray, buf: VertexConsumer,
        angleDeg: Float, dir: Float,
        wallThickness: Float, radius: Float,
        texW: Float, texH: Float, border: Float, su0: Float, su1: Float, sv0: Float, sv1: Float,
        centerW: Float, centerH: Float, glass: Boolean
    ) {
        val a = Math.toRadians(angleDeg.toDouble())
        val c = cos(a).toFloat()
        val s = sin(a).toFloat()
        val nx = c
        val ny = s
        val innerR = 0.92f
        val sideRadians = 0.2f / 16f
        val uTilesS = max((radius - WaterslideTubeMesh.BASE_WALL).coerceAtLeast(0.1f) * sideRadians, 1f)

        fun uAtlas(u: Float): Float {
            val sPx = u * uTilesS * texW
            val f = ((border + (sPx % centerW)) % texW) / texW
            return su0 + f * (su1 - su0)
        }

        fun vAtlas(v: Float): Float {
            val vPx = v * 0.5f * texH
            val f = ((border + (vPx % centerH)) % texH) / texH
            return sv0 + f * (sv1 - sv0)
        }

        for (k in 0 until LENGTH_SUBDIVISIONS) {
            val z0 = k / (2f * LENGTH_SUBDIVISIONS)
            val z1 = (k + 1) / (2f * LENGTH_SUBDIVISIONS)
            val v0 = k / LENGTH_SUBDIVISIONS.toFloat()
            val v1 = (k + 1) / LENGTH_SUBDIVISIONS.toFloat()
            for (fi in frames.indices) {
                val frame = frames[fi]
                val light = frameLights[fi]
                fun pt(t: Float, rFactor: Float): RingPoint {
                    val ev = evalFrame(frame, t)
                    val radial = if (rFactor < 1f) max(ev.radius - WaterslideTubeMesh.BASE_WALL, 0.001f)
                    else max(ev.radius + (wallThickness - WaterslideTubeMesh.BASE_WALL), 0.001f)
                    val section = SlideProfile.blend(frame.prevProfile, frame.currProfile, t)
                    val m = if (section == null) 1f else SlideProfile.multiplierAt(section, angleDeg)
                    val x = c * rFactor * m
                    val y = s * rFactor * m
                    val pos = ev.spine.add(ev.lateral.scale((x * radial).toDouble()))
                        .add(ev.faceUp.scale((y * radial).toDouble()))
                    val n = ev.lateral.scale(nx.toDouble()).add(ev.faceUp.scale(ny.toDouble()))
                    return RingPoint(pos.x.toFloat(), pos.y.toFloat(), pos.z.toFloat(),
                        n.x.toFloat(), n.y.toFloat(), n.z.toFloat())
                }
                if (dir > 0f) {
                    val p0 = pt(z0 * 2f, 1f)
                    val p1 = pt(z0 * 2f, innerR)
                    val p2 = pt(z1 * 2f, innerR)
                    val p3 = pt(z1 * 2f, 1f)
                    verts4(buf, p0, p1, p2, p3,
                        uAtlas(0f), vAtlas(v0), uAtlas(1f), vAtlas(v0),
                        uAtlas(1f), vAtlas(v1), uAtlas(0f), vAtlas(v1), light)
                    if (!glass) {
                        verts4(buf, p0, p3, p2, p1,
                            uAtlas(0f), vAtlas(v0), uAtlas(0f), vAtlas(v1),
                            uAtlas(1f), vAtlas(v1), uAtlas(1f), vAtlas(v0), light)
                    }
                } else {
                    val p0 = pt(z0 * 2f, 1f)
                    val p1 = pt(z1 * 2f, 1f)
                    val p2 = pt(z1 * 2f, innerR)
                    val p3 = pt(z0 * 2f, innerR)
                    verts4(buf, p0, p1, p2, p3,
                        uAtlas(0f), vAtlas(v0), uAtlas(0f), vAtlas(v1),
                        uAtlas(1f), vAtlas(v1), uAtlas(1f), vAtlas(v0), light)
                    if (!glass) {
                        verts4(buf, p0, p3, p2, p1,
                            uAtlas(0f), vAtlas(v0), uAtlas(1f), vAtlas(v0),
                            uAtlas(1f), vAtlas(v1), uAtlas(0f), vAtlas(v1), light)
                    }
                }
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
        section: FloatArray? = null, glassBuffer: VertexConsumer = buf
    ) {
        val crossN = WaterslideTubeMesh.crossSections()
        val degStep = 360f / crossN
        val gridAnchor = 90f
        val wallThickness = net.omori_sunny.create_waterparked.config.ModConfig.wallThickness()
        val placed = WaterslideSectorLayout.place(config)
        val capNormal = if (start) tangent.scale(-1.0) else tangent
        fun capMultiplier(x: Float, y: Float): Float =
            if (section == null) 1f
            else SlideProfile.multiplierAt(section, Math.toDegrees(kotlin.math.atan2(y.toDouble(), x.toDouble())).toFloat())
        for (p in placed) {
            val sec = p.sector
            if (sec.material == SectorMaterial.OPEN) continue
            val blockId = sec.blockId ?: continue
            val sprite = spriteFor(blockId) ?: continue
            val glass = isTranslucentBlock(blockId)
            val out = if (glass) glassBuffer else buf
            val tile = net.omori_sunny.create_waterparked.client.fusion.FusionCompat.tiles(sprite)?.isolated
            val texW = (tile?.width ?: sprite.contents().width()).toFloat()
            val texH = (tile?.height ?: sprite.contents().height()).toFloat()
            val border = if (tile != null) 0f else if (glass) borderPxOf(sprite).toFloat() else ModConfig.sectorBorderPx().toFloat()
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
            forEachCell(startNorm, sectorDegrees, crossN, degStep, gridAnchor, 0f, 360f) { cell ->
                val alpha = if (ghost) 0.35f else 1f
                val m0 = capMultiplier(cell.c0, cell.s0)
                val m1 = capMultiplier(cell.c1, cell.s1)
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
        if (frames.size < 2) return
        val first = frames[0]
        val last = frames[frames.size - 1]
        val ghost = isEditing(level, be)
        val buf = if (ghost) translucentBuf else cutout
        val glass = if (level is PonderLevel) translucentBuf else buf
        val base = Vec3.atLowerCornerOf(be.blockPos)

        if (isOpenEnd(level, c.bc.bePositions.first)) {
            val tip = first.prevSpine
            val tan = first.prevTangent
            val light = tubeLight(level, tip.add(base))
            emitCapQuads(buf, level, base, tip, first.prevLateral, tan, first.prevRadius,
                c.config, c.meshRadius, start = true, ghost = ghost,
                doubleSided = ghost, light = light, section = first.prevProfile, glassBuffer = glass)
        }
        if (isOpenEnd(level, c.bc.bePositions.second)) {
            val tip = last.currSpine
            val tan = last.currTangent
            val light = tubeLight(level, tip.add(base))
            emitCapQuads(buf, level, base, tip, last.currLateral, tan, last.currRadius,
                c.config, c.meshRadius, start = false, ghost = ghost,
                doubleSided = ghost, light = light, section = last.currProfile, glassBuffer = glass)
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
