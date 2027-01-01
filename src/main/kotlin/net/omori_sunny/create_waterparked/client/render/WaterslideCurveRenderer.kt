package net.omori_sunny.create_waterparked.client.render

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.VertexFormat
import dev.engine_room.flywheel.api.visualization.VisualizationManager
import net.createmod.catnip.animation.AnimationTickHolder
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.omori_sunny.create_waterparked.client.flywheel.TubeCells
import net.omori_sunny.create_waterparked.client.flywheel.TubeLighting
import net.omori_sunny.create_waterparked.client.flywheel.PortalTubeLighting
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentGeometry
import net.omori_sunny.create_waterparked.client.flywheel.TubeTiles
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeVisual
import dev.silvergold.simulatedcoasters.client.track.BezierHandleDragManager
import dev.silvergold.simulatedcoasters.client.track.BezierHandleEditMode
import dev.silvergold.simulatedcoasters.track.CoasterOpenEndExtension
import dev.silvergold.simulatedcoasters.track.anchor.CoasterAnchorpointBlockEntity
import net.omori_sunny.create_waterparked.mixin.client.LevelRendererAccessor
import net.omori_sunny.create_waterparked.client.editor.WaterslideEditorRenderTypes
import net.omori_sunny.create_waterparked.client.editor.WaterslideRadiusEdit
import net.omori_sunny.create_waterparked.client.editor.WaterslideSectorEdit
import net.omori_sunny.create_waterparked.client.water.WaterFlowSimulation
import net.omori_sunny.create_waterparked.client.water.render.LiquidMesh
import net.omori_sunny.create_waterparked.config.ModClientConfig
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.waterslide.PlacedSector
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorLayout
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.game.AnchorSnapshotSet
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.LevelRenderer
import net.minecraft.client.renderer.culling.Frustum
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderStateShard
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.RandomSource
import net.minecraft.util.Mth
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.model.data.ModelData
import org.joml.Matrix4f
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class WaterslideCurveRenderer(context: BlockEntityRendererProvider.Context) :
    BlockEntityRenderer<WaterslideAnchorBlockEntity> {

    override fun render(
        blockEntity: WaterslideAnchorBlockEntity,
        partialTick: Float,
        poseStack: PoseStack,
        bufferSource: MultiBufferSource,
        packedLight: Int,
        packedOverlay: Int
    ) {
        val bePos = blockEntity.blockPos
        poseStack.pushPose()
        poseStack.translate(-bePos.x.toDouble(), -bePos.y.toDouble(), -bePos.z.toDouble())
        renderAllCurves(
            blockEntity, poseStack, bufferSource, mutableSetOf(),
            flywheelActive = false
        )
        poseStack.popPose()
    }

    override fun shouldRenderOffScreen(blockEntity: WaterslideAnchorBlockEntity): Boolean = true

    override fun getViewDistance(): Int = 192

    companion object {
        private const val WALL_THICKNESS = 0.1f
        private const val PIXELS_PER_BLOCK = 16f
        private const val MAX_DRAW_DISTANCE_SQ = 192.0 * 192.0
        private val CLIENT_ANCHORS = AnchorSnapshotSet<WaterslideAnchorBlockEntity>()

        @JvmStatic
        fun registerClientAnchor(be: WaterslideAnchorBlockEntity) {
            CLIENT_ANCHORS.add(be)
        }

        @JvmStatic
        fun unregisterClientAnchor(be: WaterslideAnchorBlockEntity) {
            CLIENT_ANCHORS.remove(be)
        }

        @JvmStatic
        fun clearClientAnchors() {
            CLIENT_ANCHORS.clear()
        }

        @JvmStatic
        fun clientAnchors(): Iterable<WaterslideAnchorBlockEntity> = CLIENT_ANCHORS

        @JvmStatic
        @JvmOverloads
        fun renderWorldWater(poseStack: PoseStack, bufferSource: MultiBufferSource, jetsOnly: Boolean,
                             frustum: Frustum? = null, camera: Vec3 = Minecraft.getInstance().gameRenderer.mainCamera.position) {
            val level = Minecraft.getInstance().level ?: return
            val type = if (jetsOnly) TUBE_STREAM_TRANSLUCENT else TUBE_TRANSLUCENT
            LiquidMesh.emitWorld(level,camera,poseStack.last(),bufferSource.getBuffer(type),LiquidMesh.renderSeconds(level),jetsOnly,frustum)
            if (bufferSource is MultiBufferSource.BufferSource) bufferSource.endBatch(type)
        }

        @JvmStatic
        fun renderAllInEvent(poseStack: PoseStack, bufferSource: MultiBufferSource, camera: Vec3) {
            renderDebugTrajectories(poseStack, bufferSource, camera)
            endBatches(bufferSource)
        }

        private fun renderDebugTrajectories(poseStack: PoseStack, bufferSource: MultiBufferSource, camera: Vec3) {
            val polylines = WaterFlowSimulation.debugPolylines()
            if (polylines.isEmpty()) return
            val lines = bufferSource.getBuffer(RenderType.lines())
            poseStack.pushPose()
            poseStack.translate(-camera.x, -camera.y, -camera.z)
            val pose = poseStack.last()
            var colorIdx = 0
            for (poly in polylines) {
                if (poly.size < 2) continue
                colorIdx++
                val r = if (colorIdx % 2 == 0) 0.2f else 1f
                val g = if (colorIdx % 3 == 0) 0.2f else 1f
                val b = if (colorIdx % 2 == 1) 0.2f else 1f
                for (i in 1 until poly.size) {
                    val a = poly[i - 1]
                    val c = poly[i]
                    lines.addVertex(pose, a.x.toFloat(), a.y.toFloat(), a.z.toFloat())
                        .setColor(r, g, b, 1f)
                        .setNormal(pose, 0f, 1f, 0f)
                    lines.addVertex(pose, c.x.toFloat(), c.y.toFloat(), c.z.toFloat())
                        .setColor(r, g, b, 1f)
                        .setNormal(pose, 0f, 1f, 0f)
                }
            }
            poseStack.popPose()
            if (bufferSource is MultiBufferSource.BufferSource) {
                bufferSource.endBatch(RenderType.lines())
            }
        }

        @JvmStatic
        fun endBatches(bufferSource: MultiBufferSource) {
            if (bufferSource is MultiBufferSource.BufferSource) {
                bufferSource.endBatch(TUBE_SOLID)
                bufferSource.endBatch(TUBE_CUTOUT)
                bufferSource.endBatch(GLASS_TRANSLUCENT)
                bufferSource.endBatch(TUBE_TRANSLUCENT)
                bufferSource.endBatch(TUBE_STREAM_TRANSLUCENT)
            }
        }

        private fun renderAllCurves(
            be: WaterslideAnchorBlockEntity,
            poseStack: PoseStack,
            bufferSource: MultiBufferSource,
            seenEdges: MutableSet<Pair<Long, Long>>,
            flywheelActive: Boolean
        ) {
            val level = be.level ?: return
            for ((peer, raw) in be.anchorPeerCurvesView) {
                val primary = if (raw.isPrimary) raw else raw.secondary()
                if (!WaterslideTrackMaterials.isWaterslide(primary)) continue
                if (!seenEdges.add(edgeKey(primary))) continue
                val config = WaterslideSectorEdit.previewConfigFor(
                    primary.bePositions.getFirst(), primary.bePositions.getSecond()
                ) ?: be.sectorConfigFor(peer)
                if (flywheelActive) continue
                renderCurve(level, primary, config, poseStack, bufferSource)
            }
        }

        private fun edgeKey(bc: com.simibubi.create.content.trains.track.BezierConnection): Pair<Long, Long> {
            val a = bc.bePositions.getFirst().asLong()
            val b = bc.bePositions.getSecond().asLong()
            return if (a <= b) a to b else b to a
        }

        private val TUBE_SOLID: RenderType = RenderType.create(
            "create_waterparked:waterslide_tube_solid",
            DefaultVertexFormat.BLOCK,
            VertexFormat.Mode.QUADS,
            262144,
            RenderType.CompositeState.builder()
                .setShaderState(RenderStateShard.RENDERTYPE_SOLID_SHADER)
                .setTextureState(RenderStateShard.BLOCK_SHEET_MIPPED)
                .setLightmapState(RenderStateShard.LIGHTMAP)
                .setCullState(RenderStateShard.CULL)
                .createCompositeState(true)
        )

        private val TUBE_CUTOUT: RenderType = RenderType.create(
            "create_waterparked:waterslide_tube_cutout",
            DefaultVertexFormat.BLOCK,
            VertexFormat.Mode.QUADS,
            262144,
            RenderType.CompositeState.builder()
                .setShaderState(RenderStateShard.RENDERTYPE_CUTOUT_SHADER)
                .setTextureState(RenderStateShard.BLOCK_SHEET_MIPPED)
                .setLightmapState(RenderStateShard.LIGHTMAP)
                .setCullState(RenderStateShard.CULL)
                .createCompositeState(true)
        )

        val TUBE_TRANSLUCENT = translucent("tube",262144,false)
        val GLASS_TRANSLUCENT = translucent("glass",262144,true)
        private val TUBE_STREAM_TRANSLUCENT = translucent("stream",131072,false)

        private fun translucent(name: String,size: Int,cull: Boolean): RenderType = RenderType.create(
            "create_waterparked:waterslide_${name}_translucent",
            DefaultVertexFormat.BLOCK,
            VertexFormat.Mode.QUADS,
            size,false,true,
            RenderType.CompositeState.builder()
                .setShaderState(RenderStateShard.RENDERTYPE_TRANSLUCENT_SHADER)
                .setTextureState(RenderStateShard.BLOCK_SHEET_MIPPED)
                .setLightmapState(RenderStateShard.LIGHTMAP)
                .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                .setCullState(if (cull) RenderStateShard.CULL else RenderStateShard.NO_CULL)
                .setDepthTestState(RenderStateShard.LEQUAL_DEPTH_TEST)
                .createCompositeState(false)
        )

        @JvmStatic
        fun renderFromParent(
            anchor: CoasterAnchorpointBlockEntity,
            poseStack: PoseStack,
            bufferSource: MultiBufferSource
        ) {
            // The anchor BER or its Flywheel visual owns these curves; never issue a second pass.
            if (anchor is WaterslideAnchorBlockEntity) return
            val level = anchor.level ?: return
            if (VisualizationManager.supportsVisualization(level)) return
            val bePos = anchor.blockPos
            poseStack.pushPose()
            poseStack.translate(-bePos.x.toDouble(), -bePos.y.toDouble(), -bePos.z.toDouble())

            val self = anchor as? WaterslideAnchorBlockEntity
            for ((peer, raw) in anchor.anchorPeerCurvesView) {
                val primary = if (raw.isPrimary) raw else raw.secondary()
                if (!WaterslideTrackMaterials.isWaterslide(primary)) continue
                val config = self?.sectorConfigFor(peer) ?: WaterslideSectorConfig.defaultConfig()
                renderCurve(level, primary, config, poseStack, bufferSource)
            }

            poseStack.popPose()
        }

        private fun renderCurve(
            level: Level,
            original: com.simibubi.create.content.trains.track.BezierConnection,
            config: WaterslideSectorConfig,
            poseStack: PoseStack,
            bufferSource: MultiBufferSource
        ) {
            val bc = WaterslideRadiusEdit.previewCurve(level,original)
            val placed = WaterslideSectorLayout.place(config)
            val r0 = radiusAt(level, bc.bePositions.getFirst())
            val r1 = radiusAt(level, bc.bePositions.getSecond())
            val count = bc.getSegmentCount().coerceAtLeast(1)

            val editMode = BezierHandleEditMode.isActive()
            val editAnchor = BezierHandleEditMode.getActiveAnchor()
            val translucent = editMode &&
                (editAnchor == bc.bePositions.getFirst() || editAnchor == bc.bePositions.getSecond())
            val alpha = if (translucent) 0.35f else 1f
            val forcedRenderType = if (translucent) RenderType.translucent() else null
            if (translucent && BezierHandleDragManager.isDraggingTangentHandle()) return

            val materialCache = HashMap<ResourceLocation, Pair<
                TextureAtlasSprite, RenderType>?>()

            val crossN = WaterslideTubeMesh.crossSections()

            val ts = FloatArray(count + 1) { i ->
                if (i == 0) 0f else if (i == count) 1f else bc.getSegmentT(i)
            }
            val centers = Array(count + 1) { worldPoint(bc, ts[it]) }
            val tangents = arrayOfNulls<Vec3>(count + 1)
            val lats = arrayOfNulls<Vec3>(count + 1)
            val ups = arrayOfNulls<Vec3>(count + 1)
            var prevLat: Vec3? = null
            val tangentAt = SlideCurveGeometry.TangentSampler(bc)
            for (i in 0..count) {
                val tangent = tangentAt(ts[i])

                var (lat, up) = SlideCurveGeometry.stableFrame(tangent)

                if (prevLat != null && lat.dot(prevLat) < 0.0) {
                    lat = lat.scale(-1.0)
                    up = up.scale(-1.0)
                }
                tangents[i] = tangent
                lats[i] = lat
                ups[i] = up
                prevLat = lat
            }

            val ext0 = openEndExtensionBlocks(level, bc, atFirst = true)
            val ext1 = openEndExtensionBlocks(level, bc, atFirst = false)
            val extCenters = ArrayList<Vec3>()
            val extTangents = ArrayList<Vec3>()
            val extLats = ArrayList<Vec3>()
            val extUps = ArrayList<Vec3>()
            val extRads = ArrayList<Float>()
            val sectionAt = SlideCurveGeometry.sectionSampler(level, bc)
            val extSections = ArrayList<FloatArray?>()
            if (ext0 > 0.01f) {
                val tan = tangents[0]!!
                extCenters += centers[0].subtract(tan.scale(ext0.toDouble()))
                extTangents += tan
                extLats += lats[0]!!
                extUps += ups[0]!!
                extRads += r0
                extSections += sectionAt(0f)
            }
            for (i in 0..count) {
                extCenters += centers[i]
                extTangents += tangents[i]!!
                extLats += lats[i]!!
                extUps += ups[i]!!
                extRads += Mth.lerp(ts[i], r0, r1)
                extSections += sectionAt(ts[i])
            }
            if (ext1 > 0.01f) {
                val tan = tangents[count]!!
                extCenters += centers[count].add(tan.scale(ext1.toDouble()))
                extTangents += tan
                extLats += lats[count]!!
                extUps += ups[count]!!
                extRads += r1
                extSections += sectionAt(1f)
            }

            val smooth = Minecraft.useAmbientOcclusion()
            val lighting = TubeLighting(extCenters.size - 1)
            lighting.sample(smooth) { i, t ->
                lightAt(level, TubeTiles.lerp(extCenters[i], extCenters[i + 1], t))
            }
            if (smooth) PortalTubeLighting.on(level, bc)?.let { seams ->
                val table = SlideAttachmentGeometry.arcTable(bc)
                val start = if (ext0 > .01f) 1 else 0
                lighting.join(seams) { i ->
                    when {
                        i < start -> -ext0.toDouble()
                        i > start + count -> table.distance(1.0) + ext1
                        else -> table.distance(ts[i - start].toDouble())
                    }
                }
            }
            var arcBase = 0f
            for (i in 0 until extCenters.size - 1) {
                val center0 = extCenters[i]
                val center1 = extCenters[i + 1]
                val tan0 = extTangents[i]
                val tan1 = extTangents[i + 1]
                val lat0 = extLats[i]
                val lat1 = extLats[i + 1]
                val up0 = extUps[i]
                val up1 = extUps[i + 1]
                val rad0 = extRads[i]
                val rad1 = extRads[i + 1]
                val nextArc = arcBase + WaterslideTubeMesh.bezierArcLength(center0, center1, tan0, tan1)
                val from = TubeEnd(center0, lat0, up0, rad0, extSections[i], arcBase * PIXELS_PER_BLOCK)
                val to = TubeEnd(center1, lat1, up1, rad1, extSections[i+1], nextArc * PIXELS_PER_BLOCK)
                for ((idx,p) in placed.withIndex()) {
                    if (p.sector.material == SectorMaterial.OPEN) continue
                    val blockId = p.sector.blockId ?: continue
                    val (sprite, renderType) = tubeMaterial(materialCache, blockId, forcedRenderType) ?: continue
                    val consumer = bufferSource.getBuffer(renderType)
                    val patch = Surface(consumer, poseStack.last(), sprite, lighting.start(i), alpha,
                        lighting.end(i), if (smooth) tan0 else null, if (smooth) tan1 else null)
                    renderSectorSegment(from, to, p, patch, crossN)
                    val prev = placed[(idx - 1 + placed.size) % placed.size]
                    val next = placed[(idx + 1) % placed.size]
                    if (prev.sector.material == SectorMaterial.OPEN)
                        renderSideWall(from, to, p.startAngle, true, patch)
                    if (next.sector.material == SectorMaterial.OPEN)
                        renderSideWall(from, to, p.endAngle, false, patch)
                }
                arcBase = nextArc
            }

            val lastIdx = extCenters.size - 1
            for (endIdx in intArrayOf(0, lastIdx)) {
                val center = extCenters[endIdx]
                val lat = extLats[endIdx]
                val up = extUps[endIdx]
                val radius = extRads[endIdx]
                val tangent = extTangents[endIdx]
                val capNormal = if (endIdx == 0) tangent.scale(-1.0) else tangent
                val capLight = lighting.rim(endIdx == 0) ?: lightAt(level, center)
                for (p in placed) {
                    if (p.sector.material == SectorMaterial.OPEN) continue
                    val blockId = p.sector.blockId ?: continue
                    val (sprite, renderType) = tubeMaterial(materialCache, blockId, forcedRenderType) ?: continue
                    val consumer = bufferSource.getBuffer(renderType)
                    renderEndCap(
                        center, lat, up, radius, capNormal, p, sprite,
                        poseStack, consumer, crossN, alpha, capLight,
                        reverse = endIdx == 0, section = extSections[endIdx]
                    )
                }
            }

            if (translucent && ModClientConfig.showSkeletonWhenTranslucent()) {
                for (i in 1 until lastIdx) {
                    val center = extCenters[i]
                    val lat = extLats[i]
                    val up = extUps[i]
                    val radius = extRads[i]
                    val tangent = extTangents[i]
                    val junctionLight = lightAt(level, center)
                    for (p in placed) {
                        if (p.sector.material == SectorMaterial.OPEN) continue
                        val blockId = p.sector.blockId ?: continue
                        val (sprite, renderType) = tubeMaterial(materialCache, blockId, forcedRenderType) ?: continue
                        val consumer = bufferSource.getBuffer(renderType)
                        renderEndCap(
                            center, lat, up, radius, tangent, p, sprite,
                            poseStack, consumer, crossN, alpha, junctionLight,
                            reverse = false
                        )
                        renderEndCap(
                            center, lat, up, radius, tangent, p, sprite,
                            poseStack, consumer, crossN, alpha, junctionLight,
                            reverse = true
                        )
                    }
                }
            }

            renderCrackOverlays(level, centers, lats, ups, poseStack, bufferSource)
        }

        private fun tubeMaterial(
            cache: MutableMap<ResourceLocation, Pair<
                TextureAtlasSprite, RenderType>?>,
            blockId: ResourceLocation,
            forcedRenderType: RenderType?
        ): Pair<TextureAtlasSprite, RenderType>? {
            return cache.getOrPut(blockId) {
                val block = BuiltInRegistries.BLOCK.get(blockId) ?: return@getOrPut null
                val state = block.defaultBlockState()
                val model = Minecraft.getInstance().blockRenderer.getBlockModel(state)
                val sprite = model.getParticleIcon(ModelData.EMPTY)
                val renderTypes = model.getRenderTypes(state, RandomSource.create(), ModelData.EMPTY)
                val renderType = tubeRenderType(
                    forcedRenderType,
                    renderTypes.firstOrNull() ?: RenderType.solid()
                )
                sprite to renderType
            }
        }

        private fun renderCrackOverlays(
            level: Level,
            centers: Array<Vec3>,
            lats: Array<Vec3?>,
            ups: Array<Vec3?>,
            poseStack: PoseStack,
            bufferSource: MultiBufferSource
        ) {
            val mc = Minecraft.getInstance()
            val levelRenderer = mc.levelRenderer
            if (levelRenderer !is LevelRendererAccessor) return
            val map = levelRenderer.getWaterslideDestructionProgress() ?: return
            if (map.isEmpty()) return
            val pose = poseStack.last()
            for (entry in map.long2ObjectEntrySet()) {
                val pos = BlockPos.of(entry.getLongKey())
                val set = entry.value
                val bp = set.lastOrNull() ?: continue
                val stage = bp.getProgress()
                if (stage !in 0..9) continue

                val target = Vec3.atCenterOf(pos)
                var best = -1
                var bestD = Double.MAX_VALUE
                for (i in centers.indices) {
                    val d = centers[i].distanceToSqr(target)
                    if (d < bestD) {
                        bestD = d
                        best = i
                    }
                }
                if (best < 0 || bestD > 2.25) continue

                val center = centers[best]
                val lat = lats[best] ?: continue
                val up = ups[best] ?: continue
                val tangent = when {
                    best < centers.size - 1 -> centers[best + 1].subtract(center).normalize()
                    best > 0 -> center.subtract(centers[best - 1]).normalize()
                    else -> Vec3(0.0, 1.0, 0.0)
                }
                val surface = center.add(lat.scale(0.5))
                val consumer = bufferSource.getBuffer(
                    RenderType.crumbling(TextureAtlas.LOCATION_BLOCKS)
                )
                val destroySprite = mc.getTextureAtlas(TextureAtlas.LOCATION_BLOCKS)
                    .apply(ResourceLocation.withDefaultNamespace("block/destroy_stage_$stage"))
                val hw = 0.45
                val hh = 0.45
                val tS = tangent.scale(hw)
                val uS = up.scale(hh)
                val p0 = surface.subtract(tS).subtract(uS)
                val p1 = surface.add(tS).subtract(uS)
                val p2 = surface.add(tS).add(uS)
                val p3 = surface.subtract(tS).add(uS)
                crackVertex(consumer, pose, destroySprite, p0, 0f, 1f)
                crackVertex(consumer, pose, destroySprite, p1, 1f, 1f)
                crackVertex(consumer, pose, destroySprite, p2, 1f, 0f)
                crackVertex(consumer, pose, destroySprite, p3, 0f, 0f)
            }
        }

        private fun crackVertex(
            consumer: VertexConsumer,
            pose: PoseStack.Pose,
            sprite: TextureAtlasSprite,
            p: Vec3,
            u: Float,
            v: Float
        ) {
            consumer.addVertex(pose, p.x.toFloat(), p.y.toFloat(), p.z.toFloat())
                .setColor(1f, 1f, 1f, 1f)
                .setUv(sprite.getU(u), sprite.getV(v))
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose, 0f, 1f, 0f)
        }

        private fun renderEndCap(
            center: Vec3,
            lat: Vec3,
            up: Vec3,
            radius: Float,
            normal: Vec3,
            placed: PlacedSector,
            sprite: TextureAtlasSprite,
            poseStack: PoseStack,
            consumer: VertexConsumer,
            crossN: Int,
            alpha: Float,
            light: Int,
            reverse: Boolean,
            section: FloatArray? = null
        ) {
            val inner = (radius - WALL_THICKNESS).coerceAtLeast(0.001f)
            val outer = radius + (net.omori_sunny.create_waterparked.config.ModConfig.wallThickness() - WALL_THICKNESS)
            val pose = poseStack.last()
            val width = placed.sectorWidthDegrees()
            if (width <= 0.001f) return
            val surface = Surface(consumer, pose, sprite, light, alpha)
            val capWidth = placed.sectorWidthRadians() * ((outer + inner) * .5f) * PIXELS_PER_BLOCK
            val capDepth = (outer - inner) * PIXELS_PER_BLOCK
            val startNorm = WaterslideSectorLayout.normalize(placed.startAngle)
            TubeCells.visit(startNorm, width, crossN) { s, e, u0, u1, _, _ ->
                val i0 = tubePoint(center, lat, up, inner, s, section)
                val i1 = tubePoint(center, lat, up, inner, e, section)
                val o0 = tubePoint(center, lat, up, outer, s, section)
                val o1 = tubePoint(center, lat, up, outer, e, section)
                surface.quad(i0, i1, o1, o0, u0*capWidth, u1*capWidth, 0f, capDepth,
                    !reverse, shadeFor(normal, .8f))
            }
        }

        private class TubeEnd(
            val center: Vec3, val lateral: Vec3, val up: Vec3, val radius: Float,
            val section: FloatArray?, val distance: Float
        ) {
            val inner = (radius - WALL_THICKNESS).coerceAtLeast(.001f)
            val outer = inner + ModConfig.wallThickness()

            fun point(deg: Float, inside: Boolean) =
                tubePoint(center, lateral, up, if (inside) inner else outer, deg, section)
        }

        private fun renderSectorSegment(
            from: TubeEnd, to: TubeEnd, sector: PlacedSector, surface: Surface, crossN: Int
        ) {
            val width = sector.sectorWidthDegrees()
            val start = WaterslideSectorLayout.normalize(sector.startAngle)
            val radians = sector.sectorWidthRadians()
            val outerWidth = (from.outer + to.outer) * .5f * radians * PIXELS_PER_BLOCK
            val innerWidth = (from.inner + to.inner) * .5f * radians * PIXELS_PER_BLOCK
            TubeCells.visit(start, width, crossN) { lo, hi, f0, f1, _, _ ->
                surface.quad(from.point(lo,false),from.point(hi,false),to.point(hi,false),to.point(lo,false),
                    f0*outerWidth,f1*outerWidth,from.distance,to.distance,false)
                surface.quad(from.point(lo,true),from.point(hi,true),to.point(hi,true),to.point(lo,true),
                    f0*innerWidth,f1*innerWidth,from.distance,to.distance,true)
            }
        }

        private fun renderSideWall(from: TubeEnd, to: TubeEnd, angle: Float, reverse: Boolean, surface: Surface) {
            surface.quad(from.point(angle,false),from.point(angle,true),to.point(angle,true),to.point(angle,false),
                0f, ModConfig.wallThickness()*PIXELS_PER_BLOCK, from.distance, to.distance, reverse, .7f)
        }

        private fun lightAt(level: Level, p: Vec3): Int =
            LevelRenderer.getLightColor(level, BlockPos.containing(p))

        private fun tubeRenderType(forced: RenderType?, base: RenderType): RenderType =
            if (forced != null) TUBE_TRANSLUCENT
            else when (base) {
                RenderType.translucent() -> GLASS_TRANSLUCENT
                RenderType.cutout(), RenderType.cutoutMipped() -> TUBE_CUTOUT
                else -> TUBE_SOLID
            }

        private fun shadeFor(normal: Vec3, surfaceFactor: Float): Float {
            val top = max(0f, normal.y.toFloat())
            return surfaceFactor * (0.7f + 0.3f * top)
        }

        private fun PlacedSector.sectorWidthDegrees(): Float = endAngle - startAngle

        private fun PlacedSector.sectorWidthRadians(): Float =
            Math.toRadians(sectorWidthDegrees().toDouble()).toFloat()

        private fun tubePoint(
            center: Vec3, lat: Vec3, up: Vec3, radius: Float, degrees: Float,
            section: FloatArray? = null
        ): Vec3 {
            val rad = Math.toRadians(degrees.toDouble())
            val m = if (section == null) 1.0
            else SlideProfile.multiplierAt(section, degrees).toDouble()
            val r = radius.toDouble() * m
            return center
                .add(lat.scale(Math.cos(rad) * r))
                .add(up.scale(Math.sin(rad) * r))
        }

        /** Used for uninstanced coaster anchors. Clip each face once at
         * every UV wrap, including the open sides and end caps. */
        private class Surface(
            private val consumer: VertexConsumer, private val pose: PoseStack.Pose,
            private val sprite: TextureAtlasSprite,
            private val light: Int, private val alpha: Float,
            private val endLight: Int = light,
            private val startAxis: Vec3? = null, private val endAxis: Vec3? = null
        ) {
            private val width = sprite.contents().width()
            private val height = sprite.contents().height()
            private val border = ModConfig.sectorBorderPx().toFloat()

            fun quad(a: Vec3, b: Vec3, c: Vec3, d: Vec3, x0: Float, x1: Float, y0: Float, y1: Float,
                     reverse: Boolean, overrideShade: Float? = null) {
                fun face(side: Vec3, axis: Vec3) =
                    (if (reverse) axis.cross(side) else side.cross(axis)).normalize()
                val first = face(b.subtract(a), startAxis ?: d.subtract(a))
                val last = if (endAxis == null) first else face(c.subtract(d), endAxis)
                TubeTiles.quad(a,b,c,d,x0,x1,y0,y1,width,height,border,reverse) { p,u,v,t ->
                    val normal = if (first === last) first else TubeTiles.lerp(first, last, t.toDouble()).normalize()
                    val shade = overrideShade ?: shadeFor(normal, if (reverse) .55f else 1f)
                    consumer.addVertex(pose,p.x.toFloat(),p.y.toFloat(),p.z.toFloat())
                        .setColor(shade,shade,shade,alpha)
                        .setUv(sprite.getU(u),sprite.getV(v))
                        .setLight(TubeLighting.mix(light, endLight, t))
                        .setNormal(pose,normal.x.toFloat(),normal.y.toFloat(),normal.z.toFloat())
                }
            }
        }

        private fun radiusAt(level: Level, pos: BlockPos): Float =
            WaterslideRadiusEdit.radiusAt(level, pos, ModConfig.defaultSlideRadius())

        private fun openEndExtensionBlocks(
            level: Level,
            bc: com.simibubi.create.content.trains.track.BezierConnection,
            atFirst: Boolean
        ): Float {
            val anchor = if (atFirst) bc.bePositions.getFirst() else bc.bePositions.getSecond()
            val be = level.getBlockEntity(anchor) as? CoasterAnchorpointBlockEntity ?: return 0f
            if (be.legCount() != 1) return 0f
            return CoasterOpenEndExtension.extensionBlocks(level, anchor)
        }

        private fun worldPoint(
            bc: com.simibubi.create.content.trains.track.BezierConnection,
            t: Float
        ): Vec3 = bc.getPosition(t.toDouble())

        private data class OutlineSample(val center: Vec3, val lat: Vec3, val up: Vec3, val half: Float)

        @JvmStatic
        fun renderSelectionOutline(
            poseStack: PoseStack,
            bufferSource: MultiBufferSource,
            camera: Vec3,
            level: Level,
            bc: com.simibubi.create.content.trains.track.BezierConnection,
            partialTick: Float,
            r: Float,
            g: Float,
            b: Float,
            a: Float
        ) {
            val primary = WaterslideRadiusEdit.previewCurve(level,if (bc.isPrimary) bc else bc.secondary())
            if (!WaterslideTrackMaterials.isWaterslide(primary)) return
            val r0 = radiusAt(level, primary.bePositions.getFirst())
            val r1 = radiusAt(level, primary.bePositions.getSecond())
            val samples = outlineSamples(level, primary, r0, r1)
            if (samples.size < 2) return

            val crossN = WaterslideTubeMesh.crossSections()
            val lines = bufferSource.getBuffer(RenderType.lines())
            poseStack.pushPose()
            poseStack.translate(-camera.x, -camera.y, -camera.z)
            val pose = poseStack.last()
            for (i in 1 until samples.size) {
                val prev = samples[i - 1]
                val curr = samples[i]
                for (c in 0 until crossN) {
                    val (u0, v0) = outlineCorner(c, prev.half, crossN)
                    val (u1, v1) = outlineCorner(c, curr.half, crossN)
                    outlineSegment(
                        lines, pose,
                        prev.center.add(prev.lat.scale(u0.toDouble())).add(prev.up.scale(v0.toDouble())),
                        curr.center.add(curr.lat.scale(u1.toDouble())).add(curr.up.scale(v1.toDouble())),
                        r, g, b, a
                    )
                }
            }
            outlineEndRing(lines, pose, samples.first(), crossN, r, g, b, a)
            outlineEndRing(lines, pose, samples.last(), crossN, r, g, b, a)
            poseStack.popPose()
        }

        private fun outlineSamples(
            level: Level,
            bc: com.simibubi.create.content.trains.track.BezierConnection,
            r0: Float,
            r1: Float
        ): List<OutlineSample> {
            val count = bc.getSegmentCount().coerceAtLeast(1)
            val out = ArrayList<OutlineSample>(count + 3)
            var prevLat: Vec3? = null

            val tangentAt = SlideCurveGeometry.TangentSampler(bc)
            fun addSample(center: Vec3, t: Float) {
                val tangent = tangentAt(t)
                var lat = WaterslideTubeMesh.railLateral(bc, t, tangent, level)
                var up = tangent.cross(lat).normalize()
                if (prevLat != null && lat.dot(prevLat!!) < 0.0) {
                    lat = lat.scale(-1.0)
                    up = up.scale(-1.0)
                }
                prevLat = lat
                    val outer = Mth.lerp(t, r0, r1) + net.omori_sunny.create_waterparked.config.ModConfig.wallThickness() - 0.1f + 0.05f
                out += OutlineSample(center, lat, up, outer)
            }

            val ext0 = openEndExtensionBlocks(level, bc, atFirst = true)
            val ext1 = openEndExtensionBlocks(level, bc, atFirst = false)
            if (ext0 > 0.01f) {
                val tan = tangentAt(0f)
                addSample(worldPoint(bc, 0f).subtract(tan.scale(ext0.toDouble())), 0f)
            }
            for (i in 0..count) {
                val t = if (i == 0) 0f else if (i == count) 1f else bc.getSegmentT(i)
                addSample(worldPoint(bc, t), t)
            }
            if (ext1 > 0.01f) {
                val tan = tangentAt(1f)
                addSample(worldPoint(bc, 1f).add(tan.scale(ext1.toDouble())), 1f)
            }
            return out
        }

        private fun outlineCorner(corner: Int, half: Float, crossN: Int): Pair<Float, Float> {
            val a = Math.toRadians(90.0 + corner * 360.0 / crossN)
            return cos(a).toFloat() * half to sin(a).toFloat() * half
        }

        private fun outlineEndRing(
            lines: VertexConsumer,
            pose: PoseStack.Pose,
            sample: OutlineSample,
            crossN: Int,
            r: Float,
            g: Float,
            b: Float,
            a: Float
        ) {
            for (c in 0 until crossN) {
                val (u0, v0) = outlineCorner(c, sample.half, crossN)
                val (u1, v1) = outlineCorner((c + 1) % crossN, sample.half, crossN)
                outlineSegment(
                    lines, pose,
                    sample.center.add(sample.lat.scale(u0.toDouble())).add(sample.up.scale(v0.toDouble())),
                    sample.center.add(sample.lat.scale(u1.toDouble())).add(sample.up.scale(v1.toDouble())),
                    r, g, b, a
                )
            }
        }

        private fun outlineSegment(
            lines: VertexConsumer,
            pose: PoseStack.Pose,
            p0: Vec3,
            p1: Vec3,
            r: Float,
            g: Float,
            b: Float,
            alpha: Float
        ) {
            val dx = (p1.x - p0.x).toFloat()
            val dy = (p1.y - p0.y).toFloat()
            val dz = (p1.z - p0.z).toFloat()
            val len = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
            if (len < 1.0E-6f) return
            val nx = dx / len
            val ny = dy / len
            val nz = dz / len
            lines.addVertex(pose, p0.x.toFloat(), p0.y.toFloat(), p0.z.toFloat())
                .setColor(r, g, b, alpha)
                .setNormal(pose, nx, ny, nz)
            lines.addVertex(pose, p1.x.toFloat(), p1.y.toFloat(), p1.z.toFloat())
                .setColor(r, g, b, alpha)
                .setNormal(pose, nx, ny, nz)
        }
    }
}
