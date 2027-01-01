package net.omori_sunny.create_waterparked.client.flywheel

import com.simibubi.create.content.trains.track.BezierConnection
import dev.engine_room.flywheel.api.instance.Instance
import dev.engine_room.flywheel.api.instance.Instancer
import dev.engine_room.flywheel.api.visual.BlockEntityVisual
import dev.engine_room.flywheel.api.visual.DynamicVisual
import dev.engine_room.flywheel.api.visual.LightUpdatedVisual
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
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.physics.SlideSpace
import net.omori_sunny.create_waterparked.client.water.render.LiquidMesh
import net.omori_sunny.create_waterparked.client.water.render.LiquidInstance
import net.omori_sunny.create_waterparked.client.water.render.WetCoverage
import net.minecraft.client.multiplayer.ClientLevel
import org.joml.Vector3d
import java.util.concurrent.ConcurrentHashMap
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
    LightUpdatedVisual,
    SimpleDynamicVisual {

    private val subLevel: SubLevel? = Sable.HELPER.getContaining(be)
    private val lifetime = TubeVisualLifetime()
    // Neighbour searches only read the immutable curve endpoints. Publish all
    // replacements at once so a search never needs to lock a second visual.
    @Volatile private var curves: List<TubeCurve> = emptyList()
    private val geometryInputs = TubeGeometryInputs()
    private var previewAt: BlockPos? = null
    private var previewSkeleton = false
    private var smoothLighting = Minecraft.useAmbientOcclusion()
    private var lastDataSig = Long.MIN_VALUE
    private var waterVersion = WaterFlowSimulation.versionAt(be.level!!,be.blockPos)
    @Volatile private var seenRevision = WaterFlowSimulation.version()
    @Volatile private var retryTick = Long.MIN_VALUE
    private var supportInstances = emptyList<SupportInstance>()
    private var supportBatches = emptyList<WaterslideTubeMesh.SupportBatch>()
    private var supportRevision = Long.MIN_VALUE
    private var lightSections: SectionTrackedVisual.SectionCollector? = null

    init {
        rebuild()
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

    override fun update(partialTick: Float) = lifetime.whileLive { refresh() }

    private fun refresh() {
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
        rebuild(sig)
    }

    private fun rebuild(signature: Long = dataSignature()) {
        collect()
        lastDataSig = signature
    }

    private fun dataSignature(): Long =
        be.level?.let { geometryInputs.revision(it, be) } ?: Long.MIN_VALUE

    override fun beginFrame(ctx: DynamicVisual.Context) {
        if (retryTick != Long.MIN_VALUE) return // scheduled on the client tick, not every draw pass
        if (WaterFlowSimulation.version() == seenRevision) return
        lifetime.whileLive {
            val global = WaterFlowSimulation.version()
            if (global == seenRevision || retryTick != Long.MIN_VALUE) return
            if (waterVersion != WaterFlowSimulation.versionAt(be.level ?: return,be.blockPos)) {
                refreshWaterInstances()
                if (retryTick != Long.MIN_VALUE) return
            }
            seenRevision = global
        }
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
                next.add(TubeCurve(key,WaterslideRadiusEdit.previewCurve(be.level!!,bc),owner(raw,be.level!!)))
            }
            for (curve in next) curve.rebuildInstances()
            refreshSupports(force = true)
        } catch (bad: RuntimeException) {
            for (curve in next) curve.delete()
            retry(bad)
            return
        }
        for (curve in curves) curve.delete()
        curves = next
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

    override fun setSectionCollector(sectionCollector: SectionTrackedVisual.SectionCollector) = lifetime.whileLive {
        lightSections = sectionCollector
        sectionCollector.sections(collectLightSections())
    }

    // The remote curve can bake before its light packet arrives. The tube
    // shader has a per-instance light attribute, so updating Flywheel's light
    // volume alone would leave the far wall dark until a geometry rebuild.
    override fun updateLight(partialTick: Float) = lifetime.whileLive {
        val level = be.level ?: return@whileLive
        for (curve in curves) curve.relight()
        val anchor = Vec3.atLowerCornerOf(be.blockPos)
        for (i in supportInstances.indices) {
            val instance = supportInstances[i]
            val light = tubeLight(level,anchor.add(supportBatches[i].center))
            if (instance.light != light) instance.light(light).setChanged()
        }
    }

    override fun collectCrumblingInstances(consumer: Consumer<Instance?>) = lifetime.whileLive {
        for (instance in supportInstances) consumer.accept(instance)
        for (c in curves) {
            c.collectCrumblingInstances(consumer)
        }
    }

    override fun _delete() = lifetime.retire {
        ready.remove(be,this)
        ACTIVE.remove(this)
        lightSections = null
        supportInstances.forEach { it.delete() }
        supportInstances = emptyList()
        supportBatches = emptyList()
        for (c in curves) {
            c.delete()
        }
        curves = emptyList()
    }

    private fun inputsChanged(): Boolean {
        lifetime.whileLive { return dataSignature() != lastDataSig }
        return false
    }

    private fun updateEditor(anchor: BlockPos?, skeleton: Boolean, audit: Boolean) {
        val selected = anchor?.takeIf { it == be.blockPos || be.anchorPeerCurvesView.containsKey(it) }
        val focusChanged = selected != previewAt
        val appearanceChanged = focusChanged || (selected != null && skeleton != previewSkeleton)
        previewAt = selected
        previewSkeleton = skeleton
        if (audit) {
            refresh()
        } else if ((selected != null || focusChanged) && retryTick == Long.MIN_VALUE) {
            val signature = dataSignature()
            if (signature != lastDataSig) rebuild(signature)
        }
        if (appearanceChanged) for (curve in curves) curve.updateAppearance()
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
        val frames: List<WaterslideTubeMesh.TubeSegmentFrame>
        private val wallPrefixArcs: FloatArray
        private val lighting: TubeLighting
        private var seams: List<TubeSeam>? = null
        private val models: WaterslideTubeMesh.TubeModels
        private val config: WaterslideSectorConfig
        private val instances = ArrayList<WaterslideTubeInstance>()
        private var waterInstances = emptyList<LiquidInstance>()
        private fun selected() = previewAt != null &&
            (previewAt == curve.bePositions.first || previewAt == curve.bePositions.second)
        private var translucent = selected()
        private var showSkeleton = previewSkeleton
        private var mirror = 1f
        private var water: WaterFlowSimulation.CurveWater? = null
        val origin: Vec3 = Vec3.atLowerCornerOf(renderOrigin())

        init {
            val a = curve.bePositions.first
            val b = curve.bePositions.second
            val r0 = tubeRadius(level, a, ModConfig.defaultSlideRadius())
            val r1 = tubeRadius(level, b, ModConfig.defaultSlideRadius())
            frames = WaterslideTubeMesh.sampleSegments(
                level, curve, r0, r1, origin, subLevel != null
            )
            lighting = TubeLighting(frames.size)
            wallPrefixArcs = FloatArray(frames.size + 1)
            for (i in frames.indices) {
                wallPrefixArcs[i + 1] = wallPrefixArcs[i] + WaterslideTubeMesh.arcLength(frames[i])
            }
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
            config = tubeConfig(level, be, peer)
            models = WaterslideTubeMesh.modelsFor(
                level, config, (r0 + r1) * 0.5f
            )
        }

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
        fun updateAppearance() {
            val selected = selected()
            val changed = translucent != selected || (selected && showSkeleton != previewSkeleton)
            translucent = selected
            showSkeleton = previewSkeleton
            if (changed) refreshInstances()
        }

        // In-place editor changes run outside collect()'s transactional rebuild.
        private fun refreshInstances() {
            try { rebuildInstances() } catch (bad: RuntimeException) { retry(bad) }
        }

        private fun sampleLight() {
            lighting.sample(frames, origin, smoothLighting, ::toWorldPos) {
                LevelRenderer.getLightColor(level, it)
            }
            seams = if (smoothLighting) PortalTubeLighting.on(level, curve) else null
            lighting.join(seams, curve, frames, wallPrefixArcs)
        }

        fun refreshSeams() {
            if (seams != PortalTubeLighting.on(level, curve)) relight()
        }

        fun relight() {
            if (instances.isEmpty()) return
            sampleLight()
            val pos = BlockPos.MutableBlockPos()
            var previous = Long.MIN_VALUE
            var light = 0
            for (instance in instances) {
                val frame = instance.lightingFrame
                if (frame >= 0) {
                    if (instance.light != lighting.start(frame) || instance.endLight != lighting.end(frame)) {
                        instance.lightSegment(frame, lighting)
                        instance.setChanged()
                    }
                    continue
                }
                if (frame == TubeRims.START_LIGHT || frame == TubeRims.END_LIGHT) {
                    val rim = lighting.rim(frame == TubeRims.START_LIGHT)
                    if (rim != null) {
                        if (instance.light != rim) instance.light(rim).setChanged()
                        continue
                    }
                }
                val a = instance.prevSpine
                val b = instance.currSpine
                val x = origin.x + (a.x + b.x)*.5
                val y = origin.y + (a.y + b.y)*.5
                val z = origin.z + (a.z + b.z)*.5
                if (subLevel == null) pos.set(x,y,z)
                else {
                    val world = toWorldPos(Vec3(x,y,z))
                    pos.set(world.x,world.y,world.z)
                }
                val key = pos.asLong()
                if (key != previous) {
                    light = LevelRenderer.getLightColor(level,pos)
                    previous = key
                }
                if (instance.light != light) instance.light(light).setChanged()
            }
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
            sampleLight()
            net.omori_sunny.create_waterparked.client.fusion.SlideWallGrid.instantiate(
                connected,frames,instancerProvider(),instances,translucent,lighting)
            run {
                val uvProfile = frames.getOrNull(frames.size/2)?.midProfile
                for ((shape,idxs) in tubeShapeGroups(frames)) {
                    val groupModels = if (shape == null) models
                    else WaterslideTubeMesh.wallModels(config, (frames.first().prevRadius+frames.last().currRadius)*.5f, uvProfile,shape)
                    for (sw in groupModels.sectorWalls) {
                        val spr = WaterslideTubeMesh.spriteInfoFor(sw.blockId) ?: continue
                        val wallInstancer: Instancer<WaterslideTubeInstance> =
                            instancerProvider().instancer(
                                WaterslideTubeInstanceType.INSTANCE, if (translucent) sw.preview else sw.model)
                        val wall = arrayOfNulls<WaterslideTubeInstance>(idxs.size)
                        wallInstancer.createInstances(wall)
                        for (slot in 0 until idxs.size) {
                            val i = idxs.getInt(slot)
                            val f = frames[i]
                            val inst = wall[slot]!!
                            inst
                                .setSegment(
                                    f.prevSpine, f.currSpine,
                                    f.prevTangent, f.currTangent,
                                    f.prevLateral, f.currLateral,
                                    f.prevRadius, f.currRadius
                                )
                            inst.lightSegment(i, lighting)
                            inst.setChanged()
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

            TubeRims.capture(level,curve,config,frames,subLevel!=null).instantiate(
                config,frames,instancerProvider(),instances,translucent,mirror,atlas
            ) { first, tip -> lighting.rim(first) ?: tubeLight(level,tip.add(origin)) }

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
            val smooth = Minecraft.useAmbientOcclusion()
            val portalsChanged = PortalTubeLighting.refresh(lvl, smooth)
            for (visual in ACTIVE) {
                if (visual.be.isRemoved || visual.be.level !== lvl) continue
                visual.lifetime.whileLive {
                    if (smooth != visual.smoothLighting) {
                        visual.smoothLighting = smooth
                        for (curve in visual.curves) curve.relight()
                    } else if (portalsChanged) {
                        for (curve in visual.curves) curve.refreshSeams()
                    }
                    if (visual.supportRevision != visual.be.supportRevision && lvl.gameTime >= visual.retryTick)
                        visual.refreshSupports()
                    val audit = (!dragging || visual.retryTick != Long.MIN_VALUE) &&
                        lvl.gameTime >= visual.retryTick && (lvl.gameTime + visual.be.blockPos.asLong()) % 10L == 0L
                    visual.updateEditor(editAnchor, showSkeleton, audit)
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
            val level = Minecraft.getInstance().level ?: return
            for (visual in ACTIVE) {
                if (visual.be.isRemoved || visual.be.level !== level || visual.be.blockPos != anchor) continue
                if (!visual.inputsChanged()) continue
                refreshChainAfterEdit(level, anchor)
                return
            }
        }

        @JvmStatic
        fun refreshChain(level: Level, edges: List<Pair<Long, Long>>, skipAnchor: BlockPos) {
            val edited = HashSet<BlockPos>()
            for ((a, b) in edges) {
                edited.add(BlockPos.of(a))
                edited.add(BlockPos.of(b))
            }
            if (edited.isNotEmpty()) refreshRegion(level, edited, skipAnchor)
        }

        @JvmStatic
        fun refreshChainAfterEdit(level: Level, anchor: BlockPos) {
            refreshRegion(level, setOf(anchor), null)
        }

        private fun refreshRegion(level: Level, edited: Set<BlockPos>, skip: BlockPos?) {
            // A join can use the neighbor's profile, frame and connected texture. Include
            // previous curves as well, since the edited connection may just have been cut.
            val active = ACTIVE.filter { !it.be.isRemoved && it.be.level === level }
            val region = TubeEditRegion(edited)
            for (visual in active) {
                val here = visual.be.blockPos
                for (peer in visual.be.anchorPeerCurvesView.keys) region.observe(here, peer)
                for (c in visual.curves) region.observe(c.curve.bePositions.first, c.curve.bePositions.second)
            }
            for (visual in active) {
                val here = visual.be.blockPos
                if (here == skip || visual.be.isRemoved) continue
                if (region.includes(here) || visual.be.anchorPeerCurvesView.keys.any(region::includes) ||
                    visual.curves.any { region.includes(it.curve.bePositions.first) || region.includes(it.curve.bePositions.second) }) {
                    visual.lifetime.whileLive { visual.rebuild() }
                }
            }
        }

        @JvmStatic
        fun refreshWater(level: Level, anchors: LongSet) {
            for (visual in ACTIVE) {
                val be = visual.be
                if (be.level !== level || be.isRemoved || !anchors.contains(be.blockPos.asLong())) continue
                visual.lifetime.whileLive { visual.refreshWaterInstances() }
            }
        }

        @JvmStatic
        fun refreshAll() {
            for (visual in ACTIVE) {
                if (visual.be.isRemoved) continue
                visual.lifetime.whileLive { visual.rebuild() }
            }
        }

    }
}
