package net.omori_sunny.create_waterparked.client.flywheel

import com.simibubi.create.content.trains.track.BezierConnection
import dev.engine_room.flywheel.api.instance.Instance
import dev.engine_room.flywheel.api.instance.Instancer
import dev.engine_room.flywheel.api.visual.BlockEntityVisual
import dev.engine_room.flywheel.api.visual.DynamicVisual
import dev.engine_room.flywheel.api.visual.SectionTrackedVisual
import dev.engine_room.flywheel.api.visual.ShaderLightVisual
import dev.engine_room.flywheel.api.visualization.VisualizationContext
import dev.engine_room.flywheel.lib.visual.AbstractVisual
import dev.engine_room.flywheel.lib.visual.SimpleDynamicVisual
import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.companion.math.JOMLConversion
import dev.ryanhcode.sable.sublevel.SubLevel
import dev.silvergold.simulatedcoasters.client.track.BezierHandleDragManager
import dev.silvergold.simulatedcoasters.client.track.BezierHandleEditMode
import dev.silvergold.simulatedcoasters.track.CoasterBezierRailFrames
import dev.silvergold.simulatedcoasters.track.anchor.CoasterAnchorpointBlockEntity
import it.unimi.dsi.fastutil.longs.LongArraySet
import it.unimi.dsi.fastutil.longs.LongSet
import net.createmod.catnip.animation.AnimationTickHolder
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.LevelRenderer
import net.minecraft.client.renderer.LightTexture
import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.util.Mth
import net.minecraft.world.level.Level
import net.minecraft.world.level.LightLayer
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.compat.IrisColorwheelCompat
import net.omori_sunny.create_waterparked.client.editor.SubLevelEditFocus
import net.omori_sunny.create_waterparked.client.editor.WaterslideRadiusEdit
import net.omori_sunny.create_waterparked.client.editor.WaterslideSectorEdit
import net.omori_sunny.create_waterparked.client.water.WaterFlowSimulation
import net.omori_sunny.create_waterparked.config.ModClientConfig
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSupportPart
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.physics.SlideSpace
import net.omori_sunny.create_waterparked.client.water.render.LiquidMesh
import net.omori_sunny.create_waterparked.client.water.render.LiquidInstance
import net.omori_sunny.create_waterparked.client.water.render.WetCoverage
import net.minecraft.client.multiplayer.ClientLevel
import org.joml.Vector3d
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.function.Consumer
import kotlin.math.abs
import kotlin.math.max

class WaterslideTubeVisual(
    ctx: VisualizationContext,
    private val be: WaterslideAnchorBlockEntity,
    partialTick: Float
) : AbstractVisual(ctx, be.level, partialTick),
    BlockEntityVisual<WaterslideAnchorBlockEntity>,
    ShaderLightVisual,
    SimpleDynamicVisual {

    private val subLevel: SubLevel? = Sable.HELPER.getContaining(be)
    private val curves = CopyOnWriteArrayList<TubeCurve>()
    private var lastDataSig = ""
    private var waterVersion = WaterFlowSimulation.versionAt(be.level!!,be.blockPos)
    private var seenRevision = WaterFlowSimulation.version()
    @Volatile private var retryTick = Long.MIN_VALUE
    private var supportInstances = emptyList<SupportInstance>()
    private var supportBatches = emptyList<WaterslideTubeMesh.SupportBatch>()
    private var supportRevision = Long.MIN_VALUE
    private var lightSections: SectionTrackedVisual.SectionCollector? = null

    init {
        collect()
        lastDataSig = dataSignature()
        ACTIVE.add(this)
    }

    class SupportPick(
        @JvmField val anchorPos: BlockPos,
        @JvmField val part: Int,
        @JvmField val distance: Double,
        @JvmField val outlineBox: AABB,
        @JvmField val outline: List<Vec3>,
        @JvmField val arcDistance: Double
    )

    override fun update(partialTick: Float) {
        val scale = ModClientConfig.polygonScale()
        if (scale != lastPolygonScale) {
            lastPolygonScale = scale
            WaterslideTubeMesh.clearModels()
        }
        val sig = dataSignature()
        if (sig == lastDataSig && retryTick == Long.MIN_VALUE) {
            // The primary sector mask also controls secondary supports when CTM is disabled.
            refreshSupports()
            // The staggered 10-tick audit also runs when the network revision is stationary.
            // Never use InstanceHandle.isVisible(): indirect backends store a page, not an instancer.
            refreshWaterInstances()
            return
        }
        collect()
        lastDataSig = sig
    }

    private fun dataSignature(): String {
        val sb = StringBuilder()
        sb.append(ModClientConfig.polygonScale()).append('|')
        sb.append(ModConfig.wallThickness()).append('|')
        sb.append(ModConfig.sectorBorderPx()).append('|')
        sb.append(be.radius).append('|')
        sb.append(be.supportRevision).append('|').append(be.mountingFace).append('|')
        sb.append(be.supportMaterial(WaterslideSupportPart.BRACKET)).append('|')
        sb.append(be.supportMaterial(WaterslideSupportPart.BEAM)).append('|')
        sb.append(be.isSupportVisible(WaterslideSupportPart.BRACKET)).append('|')
        sb.append(be.isSupportVisible(WaterslideSupportPart.BEAM)).append('|')
        for ((key, cfg) in be.sectorConfigs) {
            sb.append(key.asLong()).append('=')
            sb.append(cfg.startAngle).append(';')
            for (s in cfg.sectors) {
                sb.append(s.id).append(',').append(s.material).append(',').append(s.blockId)
                    .append(',').append(s.type).append(',').append(s.widthDegrees).append(';')
            }
        }
        for ((key, profile) in be.curveProfiles) {
            sb.append("p").append(key.asLong()).append('=').append(profile.signature()).append(';')
        }
        for ((key, raw) in be.anchorPeerCurvesView) {
            if (raw == null) continue
            sb.append(owner(raw, be.level!!)).append(raw.axes.first).append(raw.axes.second)
            val neighborBe = be.level?.getBlockEntity(key)
                as? net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
            if (ModClientConfig.fusionConnectedTextures()) neighborBe?.sectorConfigs?.forEach { (pos,cfg) ->
                sb.append(pos.asLong()).append(cfg.startAngle).append(cfg.sectors)
            }
            for ((nKey, nProfile) in neighborBe?.curveProfiles ?: emptyMap()) {
                sb.append("n").append(key.asLong()).append('>').append(nKey.asLong())
                    .append('=').append(nProfile.signature()).append(';')
            }
        }
        val lvl = be.level
        for ((key, raw) in be.anchorPeerCurvesView) {
            if (raw == null) continue
            val bc = if (raw.isPrimary) raw else raw.secondary()
            val h0 = bc.starts.first
            val h1 = bc.starts.second
            sb.append(key.asLong()).append('=')
                .append(bc.getSegmentCount()).append(',')
                .append(h0.x).append(',').append(h0.y).append(',').append(h0.z).append(',')
                .append(h1.x).append(',').append(h1.y).append(',').append(h1.z).append(',')
                .append(WaterslideRadiusEdit.radiusAt(
                    lvl!!, bc.bePositions.second, ModConfig.defaultSlideRadius()
                )).append(';')
        }
        return sb.toString()
    }

    override fun beginFrame(ctx: DynamicVisual.Context) {
        if (retryTick != Long.MIN_VALUE) return // scheduled on the client tick, not every draw pass
        val global = WaterFlowSimulation.version()
        if (global == seenRevision) return
        if (waterVersion != WaterFlowSimulation.versionAt(be.level ?: return,be.blockPos)) {
            refreshWaterInstances()
            if (retryTick != Long.MIN_VALUE) return
        }
        seenRevision = global
    }

    private fun refreshWaterInstances() {
        val version = WaterFlowSimulation.versionAt(be.level ?: return,be.blockPos)
        try {
            for (c in curves) c.refreshField()
            waterVersion = version
        } catch (bad: RuntimeException) { retry(bad) }
    }

    private fun retry(bad: RuntimeException) {
        val now = be.level?.gameTime ?: return
        if (now >= retryTick) CreateWaterparked.LOGGER.warn("Retrying slide visual at {} after failed bake",be.blockPos,bad)
        retryTick = now+40
    }

    private fun collect() {
        val revision = WaterFlowSimulation.version()
        val version = WaterFlowSimulation.versionAt(be.level ?: return,be.blockPos)
        val next = ArrayList<TubeCurve>()
        try {
            for ((key,raw) in be.anchorPeerCurvesView) {
                if (raw == null) continue
                val bc = if (raw.isPrimary) raw else raw.secondary()
                if (!WaterslideTrackMaterials.isWaterslide(bc)) continue
                next.add(TubeCurve(key,bc,owner(raw,be.level!!)))
            }
            for (curve in next) curve.rebuildInstances()
            refreshSupports(force = true)
        } catch (bad: RuntimeException) {
            for (curve in next) curve.delete()
            retry(bad)
            return
        }
        for (curve in curves) curve.delete()
        curves.clear(); curves.addAll(next)
        waterVersion = version
        seenRevision = revision
        retryTick = Long.MIN_VALUE
        ready[be] = this
        val sections = lightSections
        if (sections != null) {
            sections.sections(collectLightSections())
        }
    }

    private fun refreshSupports(force: Boolean = false) {
        val level = be.level ?: return
        val next = ArrayList<SupportInstance>()
        try {
            val batches = WaterslideTubeMesh.supportBatches(level, be)
            if (!force && supportBatches === batches && supportRevision == be.supportRevision) return
            val anchor = Vec3.atLowerCornerOf(be.blockPos)
            val offset = anchor.subtract(Vec3.atLowerCornerOf(renderOrigin()))
            for (batch in batches) {
                val instance = instancerProvider().instancer(SupportInstanceType.INSTANCE, batch.model).createInstance()
                next += instance
                instance.setOrigin(offset).setBounds(batch.center, batch.radius)
                instance.color(batch.tint ushr 16 and 255, batch.tint ushr 8 and 255, batch.tint and 255, 255)
                instance.light(tubeLight(level, anchor.add(batch.center))).setChanged()
            }
            supportBatches = batches
            supportRevision = be.supportRevision
        } catch (bad: RuntimeException) {
            next.forEach { it.delete() }
            if (force) throw bad
            retry(bad)
            return
        }
        supportInstances.forEach { it.delete() }
        supportInstances = next
    }

    fun collectLightSections(): LongSet {
        val out = LongArraySet()
        for (c in curves) {
            val bounds = c.curve.bounds.inflate(c.frames.maxOfOrNull { max(it.prevRadius,it.currRadius).toDouble() * 3.0 } ?: 1.0)
            val minX = Mth.floor(bounds.minX) - 1
            val minY = Mth.floor(bounds.minY) - 1
            val minZ = Mth.floor(bounds.minZ) - 1
            val maxX = Mth.ceil(bounds.maxX) + 1
            val maxY = Mth.ceil(bounds.maxY) + 1
            val maxZ = Mth.ceil(bounds.maxZ) + 1
            val minSectionX = SectionPos.blockToSectionCoord(minX)
            val minSectionY = SectionPos.blockToSectionCoord(minY)
            val minSectionZ = SectionPos.blockToSectionCoord(minZ)
            val maxSectionX = SectionPos.blockToSectionCoord(maxX)
            val maxSectionY = SectionPos.blockToSectionCoord(maxY)
            val maxSectionZ = SectionPos.blockToSectionCoord(maxZ)
            for (x in minSectionX..maxSectionX) {
                for (y in minSectionY..maxSectionY) {
                    for (z in minSectionZ..maxSectionZ) {
                        out.add(SectionPos.asLong(x, y, z))
                    }
                }
            }
        }
        return out
    }

    override fun setSectionCollector(sectionCollector: SectionTrackedVisual.SectionCollector) {
        lightSections = sectionCollector
        sectionCollector.sections(collectLightSections())
    }

    override fun collectCrumblingInstances(consumer: Consumer<Instance?>) {
        for (instance in supportInstances) consumer.accept(instance)
        for (c in curves) {
            c.collectCrumblingInstances(consumer)
        }
    }

    override fun _delete() {
        supportInstances.forEach { it.delete() }
        supportInstances = emptyList()
        supportBatches = emptyList()
        for (c in curves) {
            c.delete()
        }
        curves.clear()
        ready.remove(be,this)
        ACTIVE.remove(this)
    }

    private fun refreshAnchorCurves(anchor: BlockPos) {
        if (anchor == be.blockPos || be.anchorPeerCurvesView.containsKey(anchor)) refreshSupports()
        for (c in ArrayList(curves)) {
            if (!curves.contains(c)) continue
            if (anchor == c.curve.bePositions.first ||
                anchor == c.curve.bePositions.second
            ) {
                c.refresh()
            }
        }
    }

    private fun tubeLight(level: Level, pos: Vec3): Int =
        LevelRenderer.getLightColor(level, BlockPos.containing(toWorldPos(pos)))

    private fun toWorldPos(plotGlobal: Vec3): Vec3 {
        val sub = subLevel ?: return plotGlobal
        val out = sub.logicalPose().transformPosition(
            JOMLConversion.toJOML(plotGlobal), Vector3d()
        )
        return JOMLConversion.toMojang(out)
    }

    private fun waterLight(level: Level, pos: Vec3): Int {
        val world = toWorldPos(pos)
        val bp = BlockPos.containing(world)
        val block = level.getBrightness(LightLayer.BLOCK, bp) + 3
        val sky = level.getBrightness(LightLayer.SKY, bp) + 3
        return LightTexture.pack(Mth.clamp(block, 0, 15), Mth.clamp(sky, 0, 15))
    }

    private inner class TubeCurve(
        private val peer: BlockPos,
        val curve: BezierConnection,
        private val renderTube: Boolean
    ) {
        private val level: Level = be.level!!
        var frames: List<WaterslideTubeMesh.TubeSegmentFrame>
        private lateinit var wallPrefixArcs: FloatArray
        private var models: WaterslideTubeMesh.TubeModels
        private var config: WaterslideSectorConfig
        private val instances = ArrayList<WaterslideTubeInstance>()
        private var waterInstances = emptyList<LiquidInstance>()
        private var translucent = false
        private var showSkeleton = false
        private var mirror = 1f
        private var water: WaterFlowSimulation.CurveWater? = null
        val origin: Vec3 = Vec3.atLowerCornerOf(renderOrigin())

        init {
            val a = curve.bePositions.first
            val b = curve.bePositions.second
            val r0 = WaterslideRadiusEdit.radiusAt(
                level, a, ModConfig.defaultSlideRadius()
            )
            val r1 = WaterslideRadiusEdit.radiusAt(
                level, b, ModConfig.defaultSlideRadius()
            )
            frames = WaterslideTubeMesh.sampleSegments(
                level, curve, r0, r1, origin, subLevel != null
            )
            rebuildWallArcs()
            val sub = subLevel
            if (sub != null && CreateWaterparked.LOGGER.isDebugEnabled) {
                val raw0 = curve.getPosition(0.0)
                val raw1 = curve.getPosition(1.0)
                val loc0 = raw0.subtract(origin)
                val loc1 = raw1.subtract(origin)
                val err = max(
                    abs(loc0.x.toFloat() - loc0.x),
                    max(
                        abs(loc0.y.toFloat() - loc0.y),
                        max(
                            abs(loc0.z.toFloat() - loc0.z),
                            max(
                                abs(loc1.x.toFloat() - loc1.x),
                                max(
                                    abs(loc1.y.toFloat() - loc1.y),
                                    abs(loc1.z.toFloat() - loc1.z)
                                )
                            )
                        )
                    )
                )
                CreateWaterparked.LOGGER.debug(
                    "[TubeDiag] sub={} plotCenter={} renderOrigin={} pose={} curve={}->{} raw0={} raw1={} loc0={} loc1={} floatErr={} frames={}",
                    sub.uniqueId, sub.plot.centerBlock, renderOrigin(),
                    sub.logicalPose(),
                    curve.bePositions.first, curve.bePositions.second,
                    raw0, raw1, loc0, loc1, err,
                    if (frames.isEmpty()) "empty"
                    else "${frames[0].prevSpine}->${frames[0].currSpine}"
                )
            }
            config = be.sectorConfigFor(peer)
            models = WaterslideTubeMesh.modelsFor(
                level, config, (r0 + r1) * 0.5f
            )
        }

        private fun modelsFor(frame: WaterslideTubeMesh.TubeSegmentFrame): WaterslideTubeMesh.TubeModels =
            if (frame.midProfile == null) models
            else WaterslideTubeMesh.modelsFor(config, (frame.prevRadius + frame.currRadius) * 0.5f, frame.midProfile)

        // groups by cross-section shape only: wall uvs fold in the shader from real world arcs,
        // so the baked radius no longer influences tiling
        private fun frameShapeGroups(): List<Pair<FloatArray?, IntArray>> {
            val groups = LinkedHashMap<String, MutableList<Int>>()
            val shapes = HashMap<String, FloatArray?>()
            for (i in frames.indices) {
                val p = frames[i].midProfile
                val key = if (p == null) "circle" else SlideProfile.contentSignature(p)
                if (key !in shapes) shapes[key] = p
                groups.getOrPut(key) { mutableListOf() }.add(i)
            }
            return groups.map { (k, idx) -> shapes[k] to idx.toIntArray() }
        }

        fun refresh() {
            val a = curve.bePositions.first
            val b = curve.bePositions.second
            val r0 = WaterslideRadiusEdit.radiusAt(
                level, a, ModConfig.defaultSlideRadius()
            )
            val r1 = WaterslideRadiusEdit.radiusAt(
                level, b, ModConfig.defaultSlideRadius()
            )
            frames = WaterslideTubeMesh.sampleSegments(
                level, curve, r0, r1, origin, subLevel != null
            )
            rebuildWallArcs()
            val preview = WaterslideSectorEdit.previewConfigFor(a, b)
            config = preview ?: be.sectorConfigFor(peer)
            models = WaterslideTubeMesh.modelsFor(level, config, (r0 + r1) * 0.5f)
            refreshInstances()
        }

        private fun rebuildWallArcs() {
            wallPrefixArcs = FloatArray(frames.size + 1)
            for (i in frames.indices) {
                wallPrefixArcs[i + 1] = wallPrefixArcs[i] +
                    WaterslideTubeMesh.arcLength(frames[i])
            }
        }

        // Piggyback on the visibility tick. Probe one wet sample, not every frame on
        // every slide. Sub-level samples are not in camera space and must not leak here.
        private fun isOpenEnd(anchor: BlockPos): Boolean =
            (level.getBlockEntity(anchor) as? CoasterAnchorpointBlockEntity)?.legCount() == 1

        fun refreshField(force: Boolean = false) {
            // Ponder can pause and seek independently of flw_ticks. Its BER owns the water only.
            if (!renderTube || level is net.createmod.ponder.api.level.PonderLevel) return
            val next = WaterFlowSimulation.resultFor(level,SlideSpace.of(subLevel),curve)
            if (!force && WetCoverage.canReuse(water?.shape,next?.shape,next?.exists==true,waterInstances.isNotEmpty())) {
                water = next
                return
            }
            val built = LiquidMesh.instantiate(next, origin, instancerProvider()) { waterLight(level,it) }
            for (old in waterInstances) old.delete()
            waterInstances = built
            water = next
        }
        fun setTranslucent(value: Boolean) {
            if (translucent == value) return
            translucent = value
            refreshInstances()
        }

        fun setShowSkeleton(value: Boolean) {
            if (showSkeleton == value) return
            showSkeleton = value
            if (translucent) {
                refreshInstances()
            }
        }

        // In-place editor changes run outside collect()'s transactional rebuild.
        private fun refreshInstances() {
            try { rebuildInstances() } catch (bad: RuntimeException) { retry(bad) }
        }

        fun rebuildInstances() {
            if (!renderTube) return
            // Only refreshField can retire live water, and only after a replacement has baked.
            for (inst in instances) inst.delete()
            instances.clear()
            val wallThickness = ModConfig.wallThickness()
            val mirror = this.mirror
            val atlas = if (IrisColorwheelCompat.shadersInUse()) 1f else 0f
            val connected = net.omori_sunny.create_waterparked.client.fusion.SlideWallGrid.build(level,curve,config,frames,wallPrefixArcs)
            net.omori_sunny.create_waterparked.client.fusion.SlideWallGrid.instantiate(connected,frames,instancerProvider(),instances,translucent) { i ->
                tubeLight(level,frames[i].prevSpine.add(origin))
            }
            run {
                for ((shape, idxs) in frameShapeGroups()) {
                    val groupModels = if (shape == null) models
                    else WaterslideTubeMesh.modelsFor(config, frames[idxs[0]].let { (it.prevRadius + it.currRadius) * 0.5f }, shape)
                    for (sw in groupModels.sectorWalls) {
                        val spr = WaterslideTubeMesh.spriteInfoFor(sw.blockId) ?: continue
                        val wallInstancer: Instancer<WaterslideTubeInstance> =
                            instancerProvider().instancer(
                                WaterslideTubeInstanceType.INSTANCE, if (translucent) sw.preview else sw.model)
                        val wall = arrayOfNulls<WaterslideTubeInstance>(idxs.size)
                        wallInstancer.createInstances(wall)
                        for ((slot, i) in idxs.withIndex()) {
                            val f = frames[i]
                            val mid = f.prevSpine.add(f.currSpine).scale(0.5).add(origin)
                            val light = tubeLight(level, mid)
                            val inst = wall[slot]!!
                            inst
                                .setSegment(
                                    f.prevSpine, f.currSpine,
                                    f.prevTangent, f.currTangent,
                                    f.prevLateral, f.currLateral,
                                    f.prevRadius, f.currRadius
                                )
                                .light(light)
                                .setChanged()
                            inst.wallThickness = wallThickness
                            inst.mirror = mirror
                            inst.isWater = 0f
                            inst.spriteU0 = spr[0]; inst.spriteU1 = spr[1]
                            inst.spriteV0 = spr[2]; inst.spriteV1 = spr[3]
                            inst.texW = spr[4]; inst.texH = spr[5]; inst.borderPx = spr[6]
                            inst.sectorU0 = sw.u0
                            inst.sectorU1 = sw.u1
                            inst.arcBase = wallPrefixArcs[i]
                            inst.downstreamMix = wallPrefixArcs[frames.size]
                            inst.waterAtlasUV = atlas
                            if (translucent) inst.color(1f,1f,1f,.35f)
                            if (sw.translucent) {
                                inst.waterTileSpan = 2f
                            }
                            instances.add(inst)
                        }
                    }
                }
            }

            val first = frames[0]
            val last = frames[frames.size - 1]

            if (isOpenEnd(curve.bePositions.first)) {
                val capModels = if (first.prevProfile == null) models
                else WaterslideTubeMesh.modelsFor(config, first.prevRadius, first.prevProfile)
                val startTip = first.prevSpine
                val startTan = first.prevTangent
                val startLight = tubeLight(level, startTip.add(origin))
                // one cap instance per sector so every material keeps its own sprite
                val startTargets = capModels.sectorStartCaps.map { (if (translucent) it.preview else it.model) to WaterslideTubeMesh.spriteInfoFor(it.blockId) }
                for ((model, capSpr) in startTargets) {
                    val startCap = instancerProvider()
                        .instancer(WaterslideTubeInstanceType.INSTANCE, model).createInstance()
                    startCap
                        .setSegment(
                            startTip, startTip.add(startTan.scale(0.001)),
                            startTan, startTan,
                            first.prevLateral, first.prevLateral,
                            first.prevRadius, first.prevRadius
                        )
                        .light(startLight)
                        .setChanged()
                    startCap.wallThickness = wallThickness
                    startCap.mirror = mirror
                    startCap.isWater = 0f
                    if (capSpr != null) {
                        startCap.spriteU0 = capSpr[0]; startCap.spriteU1 = capSpr[1]
                        startCap.spriteV0 = capSpr[2]; startCap.spriteV1 = capSpr[3]
                        startCap.texW = capSpr[4]; startCap.texH = capSpr[5]; startCap.borderPx = capSpr[6]
                    }
                    startCap.waterAtlasUV = atlas
                    if (translucent) {
                        startCap.color(1f, 1f, 1f, 0.35f)
                    }
                    instances.add(startCap)
                }
            }

            if (isOpenEnd(curve.bePositions.second)) {
                val capModels = if (last.currProfile == null) models
                else WaterslideTubeMesh.modelsFor(config, last.currRadius, last.currProfile)
                val endTip = last.currSpine
                val endTan = last.currTangent
                val endLight = tubeLight(level, endTip.add(origin))
                val endTargets = capModels.sectorEndCaps.map { (if (translucent) it.preview else it.model) to WaterslideTubeMesh.spriteInfoFor(it.blockId) }
                for ((model, capSprEnd) in endTargets) {
                    val endCap = instancerProvider()
                        .instancer(WaterslideTubeInstanceType.INSTANCE, model).createInstance()
                    endCap
                        .setSegment(
                            endTip, endTip.add(endTan.scale(0.001)),
                            endTan, endTan,
                            last.currLateral, last.currLateral,
                            last.currRadius, last.currRadius
                        )
                        .light(endLight)
                        .setChanged()
                    endCap.wallThickness = wallThickness
                    endCap.mirror = mirror
                    endCap.isWater = 0f
                    if (capSprEnd != null) {
                        endCap.spriteU0 = capSprEnd[0]; endCap.spriteU1 = capSprEnd[1]
                        endCap.spriteV0 = capSprEnd[2]; endCap.spriteV1 = capSprEnd[3]
                        endCap.texW = capSprEnd[4]; endCap.texH = capSprEnd[5]; endCap.borderPx = capSprEnd[6]
                    }
                    endCap.waterAtlasUV = atlas
                    if (translucent) {
                        endCap.color(1f, 1f, 1f, 0.35f)
                    }
                    instances.add(endCap)
                }
            }

            refreshField(true)

            if (translucent && showSkeleton) {
                val ringInstancer: Instancer<WaterslideTubeInstance> =
                    instancerProvider().instancer(
                        WaterslideTubeInstanceType.INSTANCE,
                        models.ringTranslucent
                    )
                for (i in 1 until frames.size - 1) {
                    val f = frames[i]
                    val junction = f.prevSpine
                    val tan = f.prevTangent
                    val ringLight = LevelRenderer.getLightColor(
                        level, BlockPos.containing(junction.add(origin))
                    )
                    val ring = ringInstancer.createInstance()
                    ring
                        .setSegment(
                            junction, junction.add(tan.scale(0.001)),
                            tan, tan,
                            f.prevLateral, f.prevLateral,
                            f.prevRadius, f.prevRadius
                        )
                        .light(ringLight)
                        .color(1f, 1f, 1f, 0.35f)
                        .setChanged()
                    ring.wallThickness = wallThickness
                    ring.mirror = mirror
                    instances.add(ring)
                }
            }
        }

        fun delete() {
            for (inst in instances) {
                inst.delete()
            }
            for (inst in waterInstances) inst.delete()
            waterInstances = emptyList()
            instances.clear()
        }

        fun collectCrumblingInstances(consumer: Consumer<Instance?>) {
            for (inst in instances) {
                consumer.accept(inst)
            }
        }
    }

    companion object {
        val ACTIVE: MutableSet<WaterslideTubeVisual> = ConcurrentHashMap.newKeySet()
        private const val WALL_THICKNESS = 0.1f
        fun owner(raw: BezierConnection, level: Level): Boolean {
            if (raw.isPrimary) return true
            val peer = level.getBlockEntity(raw.bePositions.second) as? WaterslideAnchorBlockEntity ?: return true
            return peer.isRemoved || peer.anchorPeerCurvesView[raw.bePositions.first]?.isPrimary != true
        }
        private val ready = ConcurrentHashMap<WaterslideAnchorBlockEntity,WaterslideTubeVisual>()
        fun active(be: WaterslideAnchorBlockEntity) = ready.containsKey(be)
        private var renderOptions = 0

        var wasEditing = false
        var wasDragging = false
        var lastEditAnchor: BlockPos? = null
        var lastPolygonScale = -1f
        var lastShaderPack: String? = null
        var lastShaderShading = false

        @JvmStatic
        fun pickSupport(start: Vec3, dir: Vec3): SupportPick? {
            val level = Minecraft.getInstance().level ?: return null
            return net.omori_sunny.create_waterparked.client.renderer.WaterslideTubeBlockEntityRenderer
                .pickSupport(level, start, dir)
        }

        @JvmStatic
        fun tickVisibility() {
            val mc = Minecraft.getInstance()
            val lvl = mc.level
            if (lvl == null) {
                wasEditing = false
                wasDragging = false
                lastEditAnchor = null
                return
            }
            val pack = IrisColorwheelCompat.shaderpackName()
            val shading = IrisColorwheelCompat.waterShadingActive()
            val options = LiquidMesh.options()
            val packOrShadingChanged = pack != lastShaderPack || shading != lastShaderShading || options != renderOptions
            renderOptions = options
            if (packOrShadingChanged) {
                lastShaderPack = pack
                lastShaderShading = shading
                WaterslideTubeMesh.clearModels()
                refreshAll()
            }
            val edit = BezierHandleEditMode.isActive() || SubLevelEditFocus.isActive(lvl)
            val editAnchor = if (edit) SubLevelEditFocus.activeAnchor(lvl) else null
            val editingNow = edit && editAnchor != null
            val editExited = wasEditing && !editingNow
            val showSkeleton = ModClientConfig.showSkeletonWhenTranslucent()
            val dragging =
                WaterslideSectorEdit.isDraggingControlPoint() ||
                    WaterslideRadiusEdit.isDragging() ||
                    BezierHandleDragManager.isDraggingTangentHandle()
            val dragEnded = wasDragging && !dragging
            val refreshAnchor = if (editExited || dragEnded)
                lastEditAnchor
            else if (editingNow)
                editAnchor
            else
                null
            if ((editExited || dragEnded) && refreshAnchor != null) {
                refreshChainAfterEdit(lvl, refreshAnchor)
            }
            for (visual in ArrayList(ACTIVE)) {
                if (visual.be.isRemoved || visual.be.level !== lvl) continue
                if (visual.supportRevision != visual.be.supportRevision && lvl.gameTime >= visual.retryTick) visual.refreshSupports()
                if ((!dragging || visual.retryTick != Long.MIN_VALUE) && lvl.gameTime >= visual.retryTick &&
                    (lvl.gameTime + visual.be.blockPos.asLong()) % 10L == 0L) visual.update(0f)
                for (c in visual.curves) {
                    if (!visual.curves.contains(c)) continue
                    c.setShowSkeleton(showSkeleton)
                    val belongs = edit && editAnchor != null &&
                        (editAnchor == c.curve.bePositions.first ||
                            editAnchor == c.curve.bePositions.second)
                    c.setTranslucent(belongs)
                }
                if (refreshAnchor != null) {
                    visual.refreshAnchorCurves(refreshAnchor)
                }
            }
            wasEditing = editingNow
            wasDragging = dragging
            if (editingNow) {
                lastEditAnchor = editAnchor
            } else if (editExited) {
                lastEditAnchor = null
            }
        }

        @JvmStatic
        fun refreshAnchor(anchor: BlockPos) {
            val mc = Minecraft.getInstance()
            val lvl = mc.level ?: return
            var changed = false
            for (visual in ArrayList(ACTIVE)) {
                if (visual.be.isRemoved || visual.be.level !== lvl) continue
                if (visual.be.blockPos == anchor) {
                    val sig = visual.dataSignature()
                    if (sig == visual.lastDataSig) continue
                    visual.collect()
                    visual.lastDataSig = sig
                    changed = true
                }
            }
            if (changed) {
                refreshChainAfterEdit(lvl, anchor)
                for (visual in ArrayList(ACTIVE)) {
                    if (visual.be.isRemoved || visual.be.level !== lvl) continue
                    visual.refreshAnchorCurves(anchor)
                }
            }
        }

        @JvmStatic
        fun refreshChain(level: Level, edges: List<Pair<Long, Long>>, skipAnchor: BlockPos) {
            for (visual in ArrayList(ACTIVE)) {
                if (visual.be.isRemoved || visual.be.level !== level) continue
                visual.collect()
            }
        }

        @JvmStatic
        fun refreshChainAfterEdit(level: Level, anchor: BlockPos) {
            for (visual in ArrayList(ACTIVE)) {
                if (visual.be.isRemoved || visual.be.level !== level) continue
                visual.collect()
            }
        }

        @JvmStatic
        fun refreshWater(level: Level, anchors: LongSet) {
            for (visual in ACTIVE) {
                val be = visual.be
                if (be.level !== level || be.isRemoved || !anchors.contains(be.blockPos.asLong())) continue
                visual.refreshWaterInstances()
            }
        }

        @JvmStatic
        fun refreshAll() {
            for (visual in ArrayList(ACTIVE)) {
                if (visual.be.isRemoved) continue
                visual.collect()
            }
        }

    }
}
