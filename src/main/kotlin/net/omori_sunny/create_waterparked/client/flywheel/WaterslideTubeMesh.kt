package net.omori_sunny.create_waterparked.client.flywheel

import com.simibubi.create.content.trains.track.BezierConnection
import dev.engine_room.flywheel.api.material.Material
import dev.engine_room.flywheel.api.material.MaterialShaders
import dev.engine_room.flywheel.api.material.Transparency
import dev.engine_room.flywheel.api.material.WriteMask
import dev.engine_room.flywheel.api.model.Model
import dev.engine_room.flywheel.api.model.Mesh
import dev.engine_room.flywheel.lib.material.Materials
import dev.engine_room.flywheel.lib.material.SimpleMaterial
import dev.engine_room.flywheel.lib.material.SimpleMaterialShaders
import dev.engine_room.flywheel.lib.memory.MemoryBlock
import dev.engine_room.flywheel.lib.model.SimpleQuadMesh
import dev.engine_room.flywheel.lib.model.SingleMeshModel
import dev.engine_room.flywheel.lib.util.ResourceUtil
import dev.engine_room.flywheel.lib.vertex.FullVertexView
import dev.silvergold.simulatedcoasters.track.CoasterOpenEndExtension
import dev.silvergold.simulatedcoasters.track.anchor.CoasterAnchorpointBlockEntity
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.editor.WaterslideRadiusEdit
import net.omori_sunny.create_waterparked.client.compat.IrisColorwheelCompat
import net.omori_sunny.create_waterparked.client.fusion.TileRect
import net.omori_sunny.create_waterparked.config.ModClientConfig
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.waterslide.PlacedSector
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSupportPart
import net.omori_sunny.create_waterparked.game.flow.solver.SupportFace
import net.omori_sunny.create_waterparked.game.flow.solver.SupportGeometry
import net.omori_sunny.create_waterparked.game.flow.solver.SupportTube
import net.omori_sunny.create_waterparked.game.TubePolygon
import net.createmod.ponder.api.level.PonderLevel
import dev.ryanhcode.sable.Sable
import net.omori_sunny.create_waterparked.game.flow.solver.SupportUV
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorLayout
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.block.model.BakedQuad
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.Mth
import net.minecraft.util.RandomSource
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.model.data.ModelData
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// shared unit-circle mesh
object WaterslideTubeMesh {

    internal const val LENGTH_SUBDIVISIONS = TubePolygon.LENGTH_SUBDIVISIONS
    private const val MAX_FRAME_BLOCKS = 0.5f

    const val BASE_WALL: Float = 0.1f
    @JvmField
    val SUPPORT_HUG_EPSILON: Float = 0.005f

    const val SUPPORT_STRIP_PX: Float = 4f

    // Each mesh owns tracked native vertex buffers. Editing a profile produces
    // many unique signatures. Evict old references while active visuals retain theirs.
    private val modelCache = com.google.common.cache.CacheBuilder.newBuilder()
        .maximumSize(256).build<TubeModelKey, TubeModels>().asMap()

    private val TUBE_SHADERS: MaterialShaders = SimpleMaterialShaders(
        ResourceUtil.rl("material/default.vert"),
        ResourceLocation.fromNamespaceAndPath("create_waterparked", "material/waterslide_tube.frag")
    )

    private val TUBE_CUTOUT_MATERIAL: Material =
        SimpleMaterial.builderOf(Materials.CUTOUT_MIPPED_BLOCK)
            .shaders(TUBE_SHADERS)
            .backfaceCulling(false)
            .build()

    private val TUBE_CAP_CUTOUT_MATERIAL: Material =
        SimpleMaterial.builderOf(Materials.CUTOUT_MIPPED_BLOCK)
            .shaders(TUBE_SHADERS)
            .backfaceCulling(false)
            .build()

    private val TUBE_TRANSLUCENT_MATERIAL: Material =
        SimpleMaterial.builder()
            .transparency(Transparency.TRANSLUCENT)
            .shaders(TUBE_SHADERS)
            .backfaceCulling(false)
            .writeMask(WriteMask.COLOR)
            .build()

    // Flywheel's OIT composite writes the nearest depth even for COLOR materials. The BER
    // waterfall follows that pass, so none of the translucent slide shells may use OIT.
    val WATER_TRANSLUCENT_MATERIAL: Material =
        SimpleMaterial.builder()
            .transparency(Transparency.TRANSLUCENT)
            .shaders(SimpleMaterialShaders(ResourceUtil.rl("material/default.vert"),
                ResourceLocation.fromNamespaceAndPath("create_waterparked","material/slide_liquid.frag")))
            .backfaceCulling(false)
            .writeMask(WriteMask.COLOR)
            .build()

    private val RING_TRANSLUCENT_MATERIAL: Material =
        SimpleMaterial.builder()
            .transparency(Transparency.TRANSLUCENT)
            .shaders(TUBE_SHADERS)
            .backfaceCulling(false)
            .writeMask(WriteMask.COLOR)
            .build()

    // Glass already has separate inward and outward faces. Keep just the facing shell.
    val GLASS_TRANSLUCENT_MATERIAL: Material =
        SimpleMaterial.builder()
            .transparency(Transparency.TRANSLUCENT)
            .shaders(TUBE_SHADERS)
            .backfaceCulling(true)
            .writeMask(WriteMask.COLOR)
            .build()

    internal class V(
        var x: Float, var y: Float, var z: Float,
        var r: Float, var g: Float, var b: Float, var a: Float,
        var u: Float, var v: Float,
        var overlay: Int, var light: Int,
        var nx: Float, var ny: Float, var nz: Float
    )

    data class SectorWall(
        val blockId: String,
        val model: Model,
        val preview: Model,
        val translucent: Boolean,
        val u0: Float,
        val u1: Float
    )

    data class SectorCap(
        val blockId: String,
        val model: Model,
        val preview: Model,
        val translucent: Boolean
    )

    data class TubeModels(
        val wall: Model,
        val sectorWalls: List<SectorWall>,
        val startCap: Model,
        val endCap: Model,
        val sectorStartCaps: List<SectorCap>,
        val sectorEndCaps: List<SectorCap>,
        val wallTranslucent: Model,
        val startCapTranslucent: Model,
        val endCapTranslucent: Model,
        val ringTranslucent: Model
    )

    data class TubeSegmentFrame(
        val prevSpine: Vec3,
        val currSpine: Vec3,
        val prevTangent: Vec3,
        val currTangent: Vec3,
        val prevLateral: Vec3,
        val currLateral: Vec3,
        val prevRadius: Float,
        val currRadius: Float,
        val prevProfile: FloatArray? = null,
        val currProfile: FloatArray? = null,
        val prevT: Float = 0f, val currT: Float = 1f
    ) {
        val midProfile: FloatArray?
            get() = SlideProfile.blendShared(prevProfile, currProfile, 0.5f)
    }

    @JvmStatic
    fun modelsFor(config: WaterslideSectorConfig, radius: Float): TubeModels =
        modelsFor(config, radius, null)

    @JvmStatic
    fun modelsFor(config: WaterslideSectorConfig, radius: Float, profile: FloatArray?): TubeModels =
        wallModels(config,radius,profile,null)

    internal fun wallModels(config: WaterslideSectorConfig, radius: Float, profile: FloatArray?,
                            wall: TubeWallProfile?): TubeModels {
        val key = TubeModelKey(config, radius, profile, ModClientConfig.polygonScale(),
            ModClientConfig.fusionConnectedTextures(), ModConfig.wallThickness(), ModConfig.sectorBorderPx(),wall)
        return modelCache.computeIfAbsent(key) { build(config,radius,profile,wall) }
    }

    internal fun capModels(config: WaterslideSectorConfig, radius: Float, profile: FloatArray?,
                           cuts: List<TubeRims.Cut>, start: Boolean): List<SectorCap> {
        if (cuts.isEmpty()) return emptyList()
        val key = TubeModelKey(config,radius,profile,ModClientConfig.polygonScale(),
            ModClientConfig.fusionConnectedTextures(),ModConfig.wallThickness(),ModConfig.sectorBorderPx(),
            TubeWallProfile.of(profile,profile)).copy(caps=java.util.List.copyOf(cuts))
        val models = modelCache.computeIfAbsent(key) { build(config,radius,profile,null,cuts) }
        return if (start) models.sectorStartCaps else models.sectorEndCaps
    }

    @JvmStatic
    fun modelsFor(config: WaterslideSectorConfig): TubeModels =
        modelsFor(config, ModConfig.defaultSlideRadius())

    @JvmStatic
    fun modelsFor(level: Level, config: WaterslideSectorConfig): TubeModels =
        modelsFor(config, ModConfig.defaultSlideRadius())

    @JvmStatic
    fun modelsFor(level: Level, config: WaterslideSectorConfig, radius: Float): TubeModels =
        modelsFor(config, radius)

    @JvmStatic
    fun clearModels() {
        modelCache.clear()
        net.omori_sunny.create_waterparked.client.fusion.FusionCompat.clear()
        sprites.clear(); translucency.clear()
        net.omori_sunny.create_waterparked.client.water.render.LiquidMesh.invalidate()
        borderCache.clear()
        synchronized(supportCache) { supportCache.clear() }
    }

    @JvmStatic
    fun crossSections(): Int =
        max(2, (16 * ModClientConfig.polygonScale()).roundToInt())


    @JvmStatic
    fun bracketArcLo(): Float {
        val d = 360f / crossSections()
        return 90f + Math.round((ModClientConfig.supportArcLo() - 90f) / d) * d
    }

    @JvmStatic
    fun bracketArcHi(): Float {
        val d = 360f / crossSections()
        return 90f + Math.round((ModClientConfig.supportArcHi() - 90f) / d) * d
    }

    @JvmStatic
    fun waterCrossSections(): Int {
        val base = crossSections()
        return if (IrisColorwheelCompat.iterationRpWaterMode()) base * 10 else base
    }

    @JvmStatic
    fun arcLength(frame: TubeSegmentFrame): Float {
        return bezierArcLength(
            frame.prevSpine, frame.currSpine,
            frame.prevTangent, frame.currTangent
        )
    }

    @JvmStatic
    fun bezierArcLength(c0: Vec3, c1: Vec3, t0: Vec3, t1: Vec3): Float =
        TubeArc.length(c0, c1, t0, t1)

    /** Supply the already sampled tangent so Coaster does not re-read the
     * handles for each lateral and up vector. Keep its banking policy. */
    internal fun railLateral(bc: BezierConnection, t: Float, tangent: Vec3, level: Level): Vec3 {
        return SlideCurveGeometry.railLateral(bc,t,tangent,level)
    }

    @JvmStatic
    fun sampleSegments(
        level: Level,
        bc: BezierConnection,
        r0: Float,
        r1: Float,
        origin: Vec3,
        useRailFrames: Boolean = false
    ): List<TubeSegmentFrame> {
        val count = bc.getSegmentCount().coerceAtLeast(1)
        val ts = FloatArray(count + 1) { i ->
            if (i == 0) 0f else if (i == count) 1f else bc.getSegmentT(i)
        }
        val centers = Array(count + 1) { bc.getPosition(ts[it].toDouble()) }
        val tangents = arrayOfNulls<Vec3>(count + 1)
        val lats = arrayOfNulls<Vec3>(count + 1)
        var prevLat: Vec3? = null
        val tangentAt = SlideCurveGeometry.TangentSampler(bc)
        for (i in 0..count) {
            val tangent = tangentAt(ts[i])

            var lat = if (useRailFrames) railLateral(bc, ts[i], tangent, level)
                else SlideCurveGeometry.stableFrame(tangent).first
            if (prevLat != null && lat.dot(prevLat) < 0.0) lat = lat.scale(-1.0)
            tangents[i] = tangent
            lats[i] = lat
            prevLat = lat
        }

        val ext0 = openEndExtension(level, bc, atFirst = true)
        val ext1 = openEndExtension(level, bc, atFirst = false)
        val sectionAt = SlideCurveGeometry.sectionSampler(level, bc)
        val sections = Array(count + 1) { sectionAt(ts[it]) }
        val frames = ArrayList<TubeSegmentFrame>()
        if (ext0 > 0.01f) {
            val tan = tangents[0]!!
            val steps = max(1, ceil((ext0 / MAX_FRAME_BLOCKS).toDouble()).toInt())
            for (i in 0 until steps) {
                val f0 = i.toFloat() / steps
                val f1 = (i + 1).toFloat() / steps
                frames += TubeSegmentFrame(
                    centers[0].subtract(tan.scale((ext0 * (1 - f0)).toDouble())).subtract(origin),
                    centers[0].subtract(tan.scale((ext0 * (1 - f1)).toDouble())).subtract(origin),
                    tan, tan, lats[0]!!, lats[0]!!, r0, r0, sections[0], sections[0], 0f, 0f
                )
            }
        }
        for (i in 0 until count) {
            frames += TubeSegmentFrame(
                centers[i].subtract(origin),
                centers[i + 1].subtract(origin),
                tangents[i]!!, tangents[i + 1]!!,
                lats[i]!!, lats[i + 1]!!,
                Mth.lerp(ts[i], r0, r1), Mth.lerp(ts[i + 1], r0, r1),
                sections[i], sections[i + 1], ts[i], ts[i + 1]
            )
        }
        if (ext1 > 0.01f) {
            val tan = tangents[count]!!
            val steps = max(1, ceil((ext1 / MAX_FRAME_BLOCKS).toDouble()).toInt())
            for (i in 0 until steps) {
                val f0 = i.toFloat() / steps
                val f1 = (i + 1).toFloat() / steps
                frames += TubeSegmentFrame(
                    centers[count].add(tan.scale((ext1 * f0).toDouble())).subtract(origin),
                    centers[count].add(tan.scale((ext1 * f1).toDouble())).subtract(origin),
                    tan, tan, lats[count]!!, lats[count]!!, r1, r1, sections[count], sections[count], 1f, 1f
                )
            }
        }
        return frames
    }


    @JvmStatic
    fun sampleSegments(
        bc: BezierConnection,
        r0: Float,
        r1: Float,
        origin: Vec3
    ): List<TubeSegmentFrame> {
        val count = bc.getSegmentCount().coerceAtLeast(1)
        val ts = FloatArray(count + 1) { i ->
            if (i == 0) 0f else if (i == count) 1f else bc.getSegmentT(i)
        }
        val centers = Array(count + 1) { bc.getPosition(ts[it].toDouble()) }
        val tangents = arrayOfNulls<Vec3>(count + 1)
        val lats = arrayOfNulls<Vec3>(count + 1)
        var prevLat: Vec3? = null
        val tangentAt = SlideCurveGeometry.TangentSampler(bc)
        for (i in 0..count) {
            val tangent = tangentAt(ts[i])

            var (lat, _) = SlideCurveGeometry.stableFrame(tangent)
            if (prevLat != null && lat.dot(prevLat) < 0.0) {
                lat = lat.scale(-1.0)
            }
            tangents[i] = tangent
            lats[i] = lat
            prevLat = lat
        }

        val frames = ArrayList<TubeSegmentFrame>(count)
        for (i in 0 until count) {
            frames += TubeSegmentFrame(
                centers[i].subtract(origin),
                centers[i + 1].subtract(origin),
                tangents[i]!!, tangents[i + 1]!!,
                lats[i]!!, lats[i + 1]!!,
                Mth.lerp(ts[i], r0, r1), Mth.lerp(ts[i + 1], r0, r1)
            )
        }
        return frames
    }

    private fun openEndExtension(level: Level, bc: BezierConnection, atFirst: Boolean): Float {
        val anchor = if (atFirst) bc.bePositions.getFirst() else bc.bePositions.getSecond()
        val be = level.getBlockEntity(anchor) as? CoasterAnchorpointBlockEntity ?: return 0f
        if (be.legCount() != 1) return 0f
        return CoasterOpenEndExtension.extensionBlocks(level, anchor)
    }

    private fun build(config: WaterslideSectorConfig, radius: Float, profile: FloatArray?, wall: TubeWallProfile?,
                      caps: List<TubeRims.Cut>? = null): TubeModels {
        val placed = caps?.map { it.span } ?: TubeRims.layout(config)
        val crossN = crossSections()
        val degStep = 360f / crossN
        val gridAnchor = 90f
        val translucentCache = java.util.HashMap<ResourceLocation, Boolean>()

        fun wallMultiplier(angleDeg: Float): Float =
            if (profile == null) 1f else SlideProfile.multiplierAt(profile, angleDeg)

        // trapezoid integral of the multiplier over an angle span, walking the profile's bins
        fun arcBetween(fromDeg: Float, toDeg: Float): Float {
            if (toDeg - fromDeg < 1.0E-4f) return 0f
            val steps = 8
            var sum = 0f
            for (i in 0 until steps) {
                val a0 = fromDeg + (toDeg - fromDeg) * i / steps
                val a1 = fromDeg + (toDeg - fromDeg) * (i + 1) / steps
                sum += 0.5f * (wallMultiplier(a0) + wallMultiplier(a1)) *
                    Math.toRadians((a1 - a0).toDouble()).toFloat()
            }
            return sum
        }

        // cumulative unit-ring arc across the section grid, integrated EXACTLY against the
        // 64-bin multiplier table (a per-cell lerp under-samples sharp section corners and
        // compresses the tiles there); scaled by the bake radius so u is already in world
        // blocks - one constant per curve, no per-frame radius steps to spiral the seams
        val gridArc = FloatArray(crossN + 1)
        for (j in 0 until crossN) {
            gridArc[j + 1] = gridArc[j] +
                arcBetween(gridAnchor + j * degStep, gridAnchor + (j + 1) * degStep)
        }
        // raw domain [gridAnchor, gridAnchor+360] with NO modulo: u must stay monotonic or the
        // one quad crossing the ring seam sweeps BACKWARDS through the whole circumference
        // compressed into a single grid cell
        fun unitArcRaw(angleDeg: Float): Float {
            val fi = ((angleDeg - gridAnchor) / degStep).coerceIn(0f, crossN.toFloat())
            val j = fi.toInt().coerceIn(0, crossN - 1)
            return gridArc[j] + arcBetween(gridAnchor + j * degStep, gridAnchor + j * degStep + (fi - j) * degStep)
        }

        val wallVerts = ArrayList<V>()
        val sectorBuckets = LinkedHashMap<String, ArrayList<V>>()
        val sectorUBounds = HashMap<String, FloatArray>()
        val startCapVerts = ArrayList<V>()
        val endCapVerts = ArrayList<V>()
        val startCapBuckets = LinkedHashMap<String, ArrayList<V>>()
        val endCapBuckets = LinkedHashMap<String, ArrayList<V>>()

        fun add(
            dst: MutableList<V>,
            x: Float, y: Float, z: Float,
            nx: Float, ny: Float, nz: Float,
            u: Float, v: Float,
            sectorRadians: Float, texW: Float, texH: Float, border: Float,
            spriteU0: Float, spriteU1: Float, spriteV0: Float, spriteV1: Float,
            sideWall: Boolean = false,
            translucent: Boolean = false,
            capV: Boolean = false
        ) {
            // negative u marks world-arc wall vertices: the shader folds them into strict
            // one-block squares from real measurements; baked atlas folding only covers u >= 0
            if (u < 0f) {
                dst += V(
                    x, y, z,
                    1f, 1f, 1f, 1f,
                    u, v,
                    0, 0x00F000F0,
                    nx, ny, nz
                )
                return
            }

            val uTilesRaw = if (sideWall)
                1f
            else {
                (radius - BASE_WALL).coerceAtLeast(0.1f) * sectorRadians
            }
        val uTiles = max(uTilesRaw, 1f)

            val centerW = max(texW - 2f * border, 1f)
            val centerH = max(texH - 2f * border, 1f)

            val px = u * uTiles * texW
            val inTile = ((px % texW) + texW) % texW
            val uFrac = if (translucent) {
                when {
                    inTile < border -> max(inTile, 0.05f) / texW
                    inTile > texW - border ->
                        min(texW - border + (inTile - (texW - border)), texW - 0.05f) / texW
                    else -> (border + (inTile % centerW)) / texW
                }
            } else if (sideWall)
                (border + u * centerW) / texW
            else
                (inTile.coerceIn(border, texW - border)) / texW
            val vFrac = if (translucent && capV) {
                val vPx = v * (net.omori_sunny.create_waterparked.config.ModConfig.wallThickness() * 16f)
                when {
                    vPx < border -> max(vPx, 0.05f) / texH
                    vPx > net.omori_sunny.create_waterparked.config.ModConfig.wallThickness() * 16f - border ->
                        min(texH - border + (vPx - (net.omori_sunny.create_waterparked.config.ModConfig.wallThickness() * 16f - border)), texH - 0.05f) / texH
                    else -> (border + (vPx % centerH)) / texH
                }
            } else ((border + (v * 0.5f * texH % centerH)) % texH) / texH
            val uAtlas = spriteU0 + uFrac * (spriteU1 - spriteU0)
            val vAtlas = spriteV0 + vFrac * (spriteV1 - spriteV0)

            dst += V(
                x, y, z,
                1f, 1f, 1f, 1f,
                uAtlas, vAtlas,
                0, 0x00F000F0,
                nx, ny, nz
            )
        }

        fun addSideWall(
            dst: MutableList<V>,
            angleDeg: Float,
            dir: Float,
            sectorRadians: Float, texW: Float, texH: Float, border: Float,
            su0: Float, su1: Float, sv0: Float, sv1: Float
        ) {
            val a = Math.toRadians(angleDeg.toDouble())
            val m = wallMultiplier(angleDeg)
            val nx = cos(a).toFloat()
            val ny = sin(a).toFloat()
            // Tangential normals light the band at the open sector's edge.
            // Signed normal-z marks both sides, including the z=0 row where
            // a negative UV alone cannot distinguish a fin from a shell.
            val markZ = .25f
            val planar = kotlin.math.sqrt(1f-markZ*markZ)*dir
            val sideX = -ny*planar
            val sideY = nx*planar
            val thickBlocks = m * net.omori_sunny.create_waterparked.config.ModConfig.wallThickness()
            val uOuter = -(thickBlocks + 1f)
            val uInner = -1f
            val sideRadians = 0.2f / 16f
            for (k in 0 until LENGTH_SUBDIVISIONS) {
                val z0 = k / (2f * LENGTH_SUBDIVISIONS)
                val z1 = (k + 1) / (2f * LENGTH_SUBDIVISIONS)
                val r0 = wall?.multiplier(angleDeg,2f*z0) ?: m
                val r1 = wall?.multiplier(angleDeg,2f*z1) ?: m
                val c0 = nx*r0
                val s0 = ny*r0
                val c1 = nx*r1
                val s1 = ny*r1
                fun edge(x: Float, y: Float, z: Float, inner: Boolean) {
                    add(dst,x,y,z,sideX,sideY,if (inner) markZ else -markZ,if (inner) uInner else uOuter,
                        -z,sideRadians,texW,texH,border,su0,su1,sv0,sv1)
                }
                edge(c0,s0,z0,false)
                if (dir>0f) edge(c0,s0,z0,true) else edge(c1,s1,z1,false)
                edge(c1,s1,z1,true)
                if (dir>0f) edge(c1,s1,z1,false) else edge(c0,s0,z0,true)
            }
        }

        for ((idx,p) in placed.withIndex()) {
            if (p.sector.material == SectorMaterial.OPEN) continue
            val blockId = p.sector.blockId ?: continue
            val sprite = spriteFor(blockId) ?: continue
            val connected = net.omori_sunny.create_waterparked.client.fusion.FusionCompat.tiles(sprite) != null
            val bKey = blockId.toString() + "#" + idx
            val bucket = sectorBuckets.getOrPut(bKey) { ArrayList() }
            val texW = sprite.contents().width().toFloat()
            val texH = sprite.contents().height().toFloat()
            val border = ModConfig.sectorBorderPx().toFloat()
            val sectorDegrees = p.endAngle - p.startAngle
            if (sectorDegrees <= 0.001f) continue
            val sectorRadians = Math.toRadians(sectorDegrees.toDouble()).toFloat()
            val mArc = wallMultiplier((p.startAngle + p.endAngle) / 2f)
            val arcRadians = sectorRadians * mArc
            val su0 = sprite.u0
            val su1 = sprite.u1
            val sv0 = sprite.v0
            val sv1 = sprite.v1
            val glass = translucentCache.getOrPut(blockId) { isTranslucent(blockId) }
            val effBorder = if (glass) borderPxOf(sprite).toFloat() else border

            val startNorm = WaterslideSectorLayout.normalize(p.startAngle)
            TubeCells.visit(startNorm, sectorDegrees, crossN) { s, e, _, _, rawS, rawE ->
                val arcS = unitArcRaw(rawS)
                val arcE = unitArcRaw(rawE)
                val bounds = sectorUBounds.getOrPut(bKey) { floatArrayOf(Float.MAX_VALUE, -Float.MAX_VALUE) }
                bounds[0] = minOf(bounds[0], arcS * radius)
                bounds[1] = maxOf(bounds[1], arcE * radius)
                val a0 = Math.toRadians(s.toDouble())
                val a1 = Math.toRadians(e.toDouble())
                val m0 = caps?.get(idx)?.multiplier(s,crossN,profile) ?: wallMultiplier(s)
                val m1 = caps?.get(idx)?.multiplier(e,crossN,profile) ?: wallMultiplier(e)
                val x0 = cos(a0).toFloat()
                val y0 = sin(a0).toFloat()
                val x1 = cos(a1).toFloat()
                val y1 = sin(a1).toFloat()
                val c0 = x0*m0
                val s0 = y0*m0
                val c1 = x1*m1
                val s1 = y1*m1
                val midA = a0 + (a1 - a0) / 2.0
                val cm = cos(midA).toFloat()
                val sm = sin(midA).toFloat()

                // wall shells carry arc*radius (world blocks at the bake radius, one
                // constant per curve) as negative u; v carries the frame parameter
                val uArc0 = -(arcS * radius + 1f)
                val uArc1 = -(arcE * radius + 1f)
                val wallThickBlocks = net.omori_sunny.create_waterparked.config.ModConfig.wallThickness()

                if (caps == null && !connected) for (k in 0 until LENGTH_SUBDIVISIONS) {
                    val z0 = k / (2f * LENGTH_SUBDIVISIONS)
                    val z1 = (k + 1) / (2f * LENGTH_SUBDIVISIONS)
                    // Bake the same four endpoint multipliers as TubeRing.point.
                    // The shader still interpolates the radius and the Bezier frame.
                    val a00 = wall?.multiplier(s,2f*z0) ?: m0
                    val a01 = wall?.multiplier(s,2f*z1) ?: m0
                    val a10 = wall?.multiplier(e,2f*z0) ?: m1
                    val a11 = wall?.multiplier(e,2f*z1) ?: m1
                    fun shell(x: Float, y: Float, m: Float, z: Float, u: Float, normal: Float) {
                        add(bucket,x*m,y*m,z,cm*normal,sm*normal,0f,u,z,arcRadians,texW,texH,
                            effBorder,su0,su1,sv0,sv1,translucent = glass)
                        wallVerts.add(bucket.last())
                    }
                    shell(x0,y0,a00,z0,uArc0,-1f)
                    shell(x0,y0,a01,z1,uArc0,-1f)
                    shell(x1,y1,a11,z1,uArc1,-1f)
                    shell(x1,y1,a10,z0,uArc1,-1f)
                    shell(x0,y0,a00,z0,uArc0,1f)
                    shell(x1,y1,a10,z0,uArc1,1f)
                    shell(x1,y1,a11,z1,uArc1,1f)
                    shell(x0,y0,a01,z1,uArc0,1f)
                }

                // caps tile the same way as everything else: u across the wall thickness
                // in blocks (clamped partial tile), v along the ring arc in blocks; the
                // -(x+2) v encoding marks a cap ring for the vertex shader
                val capUOuter = -(0.5f * (m0 + m1) * wallThickBlocks + 1f)
                val capV0 = -(arcS * radius + 2f)
                val capV1 = -(arcE * radius + 2f)
                val capEnd = endCapBuckets.getOrPut(bKey) { ArrayList() }
                val capStart = startCapBuckets.getOrPut(bKey) { ArrayList() }
                add(endCapVerts, c0, s0, 0f, x0, y0, 1f, capUOuter, capV0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                add(capEnd, c0, s0, 0f, x0, y0, 1f, capUOuter, capV0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                add(endCapVerts, c1, s1, 0f, x1, y1, 1f, capUOuter, capV1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                add(capEnd, c1, s1, 0f, x1, y1, 1f, capUOuter, capV1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                add(endCapVerts, c1, s1, 0f, -x1, -y1, 1f, -1f, capV1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                add(capEnd, c1, s1, 0f, -x1, -y1, 1f, -1f, capV1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                add(endCapVerts, c0, s0, 0f, -x0, -y0, 1f, -1f, capV0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                add(capEnd, c0, s0, 0f, -x0, -y0, 1f, -1f, capV0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)

                add(startCapVerts, c0, s0, 0f, x0, y0, -1f, capUOuter, capV0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                add(capStart, c0, s0, 0f, x0, y0, -1f, capUOuter, capV0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                add(startCapVerts, c0, s0, 0f, -x0, -y0, -1f, -1f, capV0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                add(capStart, c0, s0, 0f, -x0, -y0, -1f, -1f, capV0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                add(startCapVerts, c1, s1, 0f, -x1, -y1, -1f, -1f, capV1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                add(capStart, c1, s1, 0f, -x1, -y1, -1f, -1f, capV1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                add(startCapVerts, c1, s1, 0f, x1, y1, -1f, capUOuter, capV1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                add(capStart, c1, s1, 0f, x1, y1, -1f, capUOuter, capV1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
            }

            if (caps != null) continue
            val prev = placed[(idx - 1 + placed.size) % placed.size]
            val next = placed[(idx + 1) % placed.size]
            if (TubeRims.exposed(glass,prev.sector,::isTranslucent)) {
                addSideWall(bucket, p.startAngle, -1f, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1)
            }
            if (TubeRims.exposed(glass,next.sector,::isTranslucent)) {
                addSideWall(bucket, p.endAngle, 1f, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1)
            }
        }

        val sectorWalls = sectorBuckets.entries.filter { it.value.isNotEmpty() }.map { (k, verts) ->
            val matId = k.substringBefore('#')
            val glass = translucentCache[ResourceLocation.tryParse(matId)] == true
            val bounds = sectorUBounds[k] ?: floatArrayOf(0f, 0f)
            val mesh = meshOf(verts, "waterslide_tube_wall")
            SectorWall(
                matId,
                SingleMeshModel(
                    mesh,
                    if (glass) GLASS_TRANSLUCENT_MATERIAL else TUBE_CUTOUT_MATERIAL
                ),
                SingleMeshModel(mesh,TUBE_TRANSLUCENT_MATERIAL),
                glass,
                bounds[0],
                bounds[1]
            )
        }

        val wallMesh = meshOf(wallVerts, "waterslide_tube_wall")
        val startCapMesh = meshOf(startCapVerts, "waterslide_tube_start_cap")
        val endCapMesh = meshOf(endCapVerts, "waterslide_tube_end_cap")
        val sectorStartCaps = startCapBuckets.entries.map { (k, verts) ->
            val matId = k.substringBefore('#')
            val glass = translucentCache[ResourceLocation.tryParse(matId)] == true
            val mesh = meshOf(verts,"waterslide_tube_start_cap")
            SectorCap(
                matId,
                SingleMeshModel(mesh, if (glass) TUBE_TRANSLUCENT_MATERIAL else TUBE_CAP_CUTOUT_MATERIAL),
                SingleMeshModel(mesh,TUBE_TRANSLUCENT_MATERIAL),
                glass
            )
        }
        val sectorEndCaps = endCapBuckets.entries.map { (k, verts) ->
            val matId = k.substringBefore('#')
            val glass = translucentCache[ResourceLocation.tryParse(matId)] == true
            val mesh = meshOf(verts,"waterslide_tube_end_cap")
            SectorCap(
                matId,
                SingleMeshModel(mesh, if (glass) TUBE_TRANSLUCENT_MATERIAL else TUBE_CAP_CUTOUT_MATERIAL),
                SingleMeshModel(mesh,TUBE_TRANSLUCENT_MATERIAL),
                glass
            )
        }
        return TubeModels(
            SingleMeshModel(wallMesh, TUBE_CUTOUT_MATERIAL),
            sectorWalls,
            SingleMeshModel(startCapMesh, TUBE_CAP_CUTOUT_MATERIAL),
            SingleMeshModel(endCapMesh, TUBE_CAP_CUTOUT_MATERIAL),
            sectorStartCaps,
            sectorEndCaps,
            SingleMeshModel(wallMesh, TUBE_TRANSLUCENT_MATERIAL),
            SingleMeshModel(startCapMesh, TUBE_TRANSLUCENT_MATERIAL),
            SingleMeshModel(endCapMesh, TUBE_TRANSLUCENT_MATERIAL),
            SingleMeshModel(endCapMesh, RING_TRANSLUCENT_MATERIAL)
        )
    }

    internal fun connectedModel(verts: List<V>, glass: Boolean, ghost: Boolean): Model =
        SingleMeshModel(meshOf(verts,"waterslide_connected_wall"), when {
            ghost -> TUBE_TRANSLUCENT_MATERIAL
            glass -> GLASS_TRANSLUCENT_MATERIAL
            else -> TUBE_CUTOUT_MATERIAL
        })

    private fun meshOf(verts: List<V>, descriptor: String): Mesh {
        if (verts.isEmpty()) {
            val block = MemoryBlock.mallocTracked(36L)
            val empty = FullVertexView()
            empty.ptr(block.ptr())
            empty.nativeMemoryOwner(block)
            empty.vertexCount(1)
            empty.x(0, 0f)
            empty.y(0, 0f)
            empty.z(0, 0f)
            empty.r(0, 1f)
            empty.g(0, 1f)
            empty.b(0, 1f)
            empty.a(0, 1f)
            empty.u(0, 0f)
            empty.v(0, 0f)
            empty.overlay(0, 0)
            empty.light(0, 0)
            empty.normalX(0, 0f)
            empty.normalY(0, 0f)
            empty.normalZ(0, 0f)
            return SimpleQuadMesh(empty, descriptor)
        }
        val block = MemoryBlock.mallocTracked((verts.size * 36L))
        val view = FullVertexView()
        view.ptr(block.ptr())
        view.vertexCount(verts.size)
        view.nativeMemoryOwner(block)
        for ((i, v) in verts.withIndex()) {
            view.x(i, v.x)
            view.y(i, v.y)
            view.z(i, v.z)
            view.r(i, v.r)
            view.g(i, v.g)
            view.b(i, v.b)
            view.a(i, v.a)
            view.u(i, v.u)
            view.v(i, v.v)
            view.overlay(i, v.overlay)
            view.light(i, v.light)
            view.normalX(i, v.nx)
            view.normalY(i, v.ny)
            view.normalZ(i, v.nz)
        }
        return SimpleQuadMesh(view, descriptor)
    }

    private val sprites = java.util.concurrent.ConcurrentHashMap<ResourceLocation,TextureAtlasSprite>()
    internal fun spriteFor(blockId: ResourceLocation): TextureAtlasSprite? = sprites.computeIfAbsent(blockId,::resolveSprite)
    private fun resolveSprite(blockId: ResourceLocation): TextureAtlasSprite {
        val block = BuiltInRegistries.BLOCK.get(blockId)
        val state = block.defaultBlockState()
        val model = Minecraft.getInstance().blockRenderer.getBlockModel(state)
        val counts = java.util.HashMap<TextureAtlasSprite, Int>()
        val random = RandomSource.create(42L)
        for (dir in listOf<Direction?>(null) + Direction.entries.toList()) {
            for (quad in model.getQuads(state, dir, random, ModelData.EMPTY, null)) {
                val s = quad.sprite ?: continue
                counts.merge(s, 1, Int::plus)
            }
        }
        counts.entries.minWithOrNull(compareByDescending<Map.Entry<TextureAtlasSprite,Int>> { it.value }.thenBy { it.key.contents().name().toString() })?.let { return it.key }
        return model.getParticleIcon(ModelData.EMPTY)
    }

    private val translucency = java.util.concurrent.ConcurrentHashMap<ResourceLocation,Boolean>()
    internal fun isTranslucent(blockId: ResourceLocation): Boolean = translucency.computeIfAbsent(blockId) {
        try {
            val state = BuiltInRegistries.BLOCK.get(it).defaultBlockState()
            val model = Minecraft.getInstance().blockRenderer.getBlockModel(state)
            model.getRenderTypes(state,RandomSource.create(42L),ModelData.EMPTY).contains(RenderType.translucent()) ||
                spriteFor(it)?.let(net.omori_sunny.create_waterparked.client.fusion.FusionCompat::tiles)?.translucent == true
        } catch (_: RuntimeException) { it.path.contains("glass") }
    }

    private val borderCache = java.util.concurrent.ConcurrentHashMap<TextureAtlasSprite, Int>()

    internal fun borderPxOf(sprite: TextureAtlasSprite): Int = borderCache.computeIfAbsent(sprite) {
        val contents = it.contents()
        try {
            val image = contents.originalImage
            slideSpriteBorder(contents.width(), contents.height()) { x, y ->
                image.getPixelRGBA(x, y) ushr 24
            }
        } catch (_: IllegalStateException) {
            // A resource reload may already have closed the outgoing atlas.
            1
        } catch (_: IllegalArgumentException) {
            // Some custom atlases supply non-RGBA images.
            1
        }
    }

    @JvmStatic
    fun spriteRectFor(blockId: String): FloatArray? {
        val rl = ResourceLocation.tryParse(blockId) ?: return null
        val s = spriteFor(rl) ?: return null
        net.omori_sunny.create_waterparked.client.fusion.FusionCompat.tiles(s)?.isolated?.let {
            return floatArrayOf(it.u0,it.u1,it.v0,it.v1)
        }
        return floatArrayOf(s.u0, s.u1, s.v0, s.v1)
    }

    @JvmStatic
    fun spriteInfoFor(blockId: String): FloatArray? {
        val rl = ResourceLocation.tryParse(blockId) ?: return null
        val s = spriteFor(rl) ?: return null
        net.omori_sunny.create_waterparked.client.fusion.FusionCompat.tiles(s)?.isolated?.let {
            return floatArrayOf(it.u0,it.u1,it.v0,it.v1,it.width.toFloat(),it.height.toFloat(),0f)
        }
        val border = if (isTranslucent(rl)) borderPxOf(s).toFloat()
        else net.omori_sunny.create_waterparked.config.ModConfig.sectorBorderPx().toFloat()
        val contents = s.contents()
        return floatArrayOf(s.u0, s.u1, s.v0, s.v1, contents.width().toFloat(), contents.height().toFloat(), border)
    }

    @JvmStatic
    fun waterSpriteRect(): FloatArray {
        val s = Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS)
            .apply(ResourceLocation.withDefaultNamespace("block/water_still"))
        return floatArrayOf(s.u0, s.u1, s.v0, s.v1)
    }

    @JvmStatic
    val SUPPORT_SHADERS: MaterialShaders = SimpleMaterialShaders(
        ResourceLocation.fromNamespaceAndPath("create_waterparked", "material/support_material.vert"),
        ResourceLocation.fromNamespaceAndPath("create_waterparked", "material/support.frag")
    )

    @JvmStatic
    val SUPPORT_SHELL_MATERIAL: Material =
        SimpleMaterial.builderOf(Materials.CUTOUT_MIPPED_BLOCK)
            .shaders(SUPPORT_SHADERS)
            .backfaceCulling(true)
            .build()

    @JvmStatic
    val SUPPORT_BEAM_MATERIAL: Material =
        SimpleMaterial.builderOf(Materials.CUTOUT_MIPPED_BLOCK)
            .shaders(SUPPORT_SHADERS)
            .backfaceCulling(true)
            .build()

    private val supportGlass = SimpleMaterial.builder()
        .shaders(SUPPORT_SHADERS).transparency(Transparency.TRANSLUCENT)
        .backfaceCulling(true).writeMask(WriteMask.COLOR).build()

    // Slots never retain their BE or level. A ray can populate faces without baking any GPU data.
    private class SupportSlot {
        val inputs = RenderInputs()
        var key = Long.MIN_VALUE
        var faces = emptyList<SupportFace>()
        var batches: List<SupportBatch>? = null
    }

    private val supportCache = java.util.WeakHashMap<WaterslideAnchorBlockEntity, SupportSlot>()

    private fun RenderInputs.endpoint(anchor: WaterslideAnchorBlockEntity) {
        add(WaterslideRadiusEdit.displayedRadius(anchor))
        add(anchor.anchorPeerCurvesView.size)
        for (pos in anchor.anchorPeerCurvesView.keys) {
            add(pos.asLong())
            profile(anchor.curveProfileFor(pos))
        }
    }

    private fun supportKey(inputs: RenderInputs, level: Level, be: WaterslideAnchorBlockEntity) = inputs.record {
        add(be.blockPos.asLong())
        token(be.mountingFace)
        add(be.supportRevision)
        val visible = be.isSupportVisible(WaterslideSupportPart.BEAM)
        add(visible)
        if (!visible) return@record
        add(be.isSupportVisible(WaterslideSupportPart.BRACKET))
        token(be.supportMaterial(WaterslideSupportPart.BEAM))
        token(be.supportMaterial(WaterslideSupportPart.BRACKET))
        add(ModConfig.wallThickness())
        add(ModConfig.defaultSlideRadius())
        add(ModClientConfig.fusionConnectedTextures())
        add(crossSections())
        add(level !is PonderLevel && Sable.HELPER.getContaining(be) != null)
        endpoint(be)
        for ((peer, raw) in be.anchorPeerCurvesView) {
            add(peer.asLong())
            connection(raw)
            val loaded = level.isLoaded(peer)
            add(loaded)
            if (!loaded) continue
            val neighbor = level.getBlockEntity(peer) as? WaterslideAnchorBlockEntity
            add(neighbor != null)
            if (neighbor != null) endpoint(neighbor)
            val owner = if (raw.isPrimary) be else neighbor ?: continue
            sectors(tubeConfig(level, owner, if (raw.isPrimary) peer else be.blockPos))
        }
    }

    private inline fun <T> withSupport(level: Level, be: WaterslideAnchorBlockEntity, read: (SupportSlot) -> T): T {
        val slot = synchronized(supportCache) { supportCache.getOrPut(be, ::SupportSlot) }
        return synchronized(slot) {
            val key = supportKey(slot.inputs, level, be)
            if (slot.key != key) {
                val rail = level !is PonderLevel && Sable.HELPER.getContaining(be) != null
                slot.faces = SupportGeometry.build(level, be, crossSections(),
                    { owner, peer -> tubeConfig(level, owner, peer) }) { raw ->
                    val curve = WaterslideRadiusEdit.previewCurve(level, raw)
                    val fallback = ModConfig.defaultSlideRadius()
                    SupportTube.frames(level, curve, tubeRadius(level, curve.bePositions.first, fallback),
                        tubeRadius(level, curve.bePositions.second, fallback), rail)
                }
                slot.batches = null
                slot.key = key
            }
            read(slot)
        }
    }

    @JvmStatic
    fun supportFaces(level: Level, be: WaterslideAnchorBlockEntity): List<SupportFace> =
        withSupport(level, be) { it.faces }

    internal fun supportBatches(level: Level, be: WaterslideAnchorBlockEntity): List<SupportBatch> =
        withSupport(level, be) { slot ->
            slot.batches ?: bakeSupport(level, be, slot.faces).also { slot.batches = it }
        }

    // support.vert uses instance color, not vertex color. Keep distinct tints in distinct batches.
    internal class SupportBatch(val part: WaterslideSupportPart, val tint: Int, val glass: Boolean, val vertices: List<V>) {
        val center = Vec3(
            (vertices.minOf { it.x } + vertices.maxOf { it.x }) * .5,
            (vertices.minOf { it.y } + vertices.maxOf { it.y }) * .5,
            (vertices.minOf { it.z } + vertices.maxOf { it.z }) * .5
        )
        val radius = kotlin.math.sqrt(vertices.maxOf {
            center.distanceToSqr(it.x.toDouble(), it.y.toDouble(), it.z.toDouble())
        }).toFloat() + .001f
        val model: Model by lazy {
            SingleMeshModel(meshOf(vertices, "waterslide_support_$part"), when {
                glass -> supportGlass
                part == WaterslideSupportPart.BEAM -> SUPPORT_BEAM_MATERIAL
                else -> SUPPORT_SHELL_MATERIAL
            })
        }
    }

    private class SupportSkin(val sprite: TileRect, val tint: Int, val glass: Boolean, val swap: Boolean)

    private fun skin(level: Level, be: WaterslideAnchorBlockEntity, state: BlockState, dir: Direction): SupportSkin {
        val mc = Minecraft.getInstance()
        val model = mc.blockRenderer.getBlockModel(state)
        val seed = state.getSeed(be.blockPos)
        val quad = model.getQuads(state, dir, RandomSource.create(seed), ModelData.EMPTY, null).firstOrNull()
            ?: model.getQuads(state, null, RandomSource.create(seed), ModelData.EMPTY, null).firstOrNull { it.direction == dir }
        val raw = quad?.sprite ?: model.getParticleIcon(ModelData.EMPTY)
        val tiles = net.omori_sunny.create_waterparked.client.fusion.FusionCompat.tiles(raw)
        val sprite = tiles?.isolated ?: TileRect(raw)
        val tint = if (quad != null && quad.isTinted) mc.blockColors.getColor(state, level, be.blockPos, quad.tintIndex) else -1
        val glass = tiles?.translucent == true || model.getRenderTypes(state, RandomSource.create(seed), ModelData.EMPTY).contains(RenderType.translucent())
        // Preserve quarter-turns of a rotated copycat material, never project the actual mesh
        // onto the baked block face. Both reference faces (NORTH and UP) have horizontal X.
        val swap = quad?.vertices?.let { data ->
            val stride = data.size / 4
            fun span(i: Int, k: Int) = abs(Float.fromBits(data[i * stride + k]) - Float.fromBits(data[k]))
            (span(1, 0) > span(3, 0)) != (span(1, 4) > span(3, 4))
        } ?: false
        return SupportSkin(sprite, tint, glass, swap)
    }

    private fun bakeSupport(level: Level, be: WaterslideAnchorBlockEntity, faces: List<SupportFace>): List<SupportBatch> {
        if (faces.isEmpty()) return emptyList()
        val origin = Vec3.atLowerCornerOf(be.blockPos)
        val skins = HashMap<Pair<BlockState, Direction>, SupportSkin>()
        val groups = linkedMapOf<Triple<WaterslideSupportPart, Int, Boolean>, MutableList<V>>()
        for (face in faces) {
            val state = be.supportMaterial(face.part)
            val dir = if (face.chart?.endCap == true) Direction.UP else Direction.NORTH
            val skin = skins.getOrPut(state to dir) { skin(level, be, state, dir) }
            val sprite = skin.sprite
            val out = groups.getOrPut(Triple(face.part, skin.tint, skin.glass)) { ArrayList() }
            SupportTriangles.emit(face, origin) { p, normal, u, v ->
                out += V(p.x.toFloat(), p.y.toFloat(), p.z.toFloat(), 1f, 1f, 1f, 1f,
                    SupportTriangles.atlas(if (skin.swap) v else u, sprite.u0, sprite.u1),
                    SupportTriangles.atlas(if (skin.swap) u else v, sprite.v0, sprite.v1), 0, 0,
                    normal.x.toFloat(), normal.y.toFloat(), normal.z.toFloat())
            }
        }
        return groups.mapNotNull { (key, vertices) ->
            if (vertices.isEmpty()) null else SupportBatch(key.first, key.second, key.third, vertices)
        }
    }

    @JvmStatic
    fun supportSprite(material: BlockState): TextureAtlasSprite? =
        runCatching {
            Minecraft.getInstance().blockRenderer.getBlockModel(material)
                .getParticleIcon(ModelData.EMPTY)
        }.getOrNull()

    // Legacy signatures have no anchor and cannot resolve a support without inventing geometry.
    private val emptySupport = object : Model {
        private val bounds = org.joml.Vector4f(0f)
        override fun meshes() = emptyList<Model.ConfiguredMesh>()
        override fun boundingSphere() = bounds
    }

    @Deprecated("Use anchor-based supportFaces instead")
    @JvmStatic
    fun supportBracketModelFor(
        frame: TubeSegmentFrame,
        config: WaterslideSectorConfig,
        sprite: TextureAtlasSprite,
        tStart: Float,
        tEnd: Float,
        material: BlockState
    ): Model = emptySupport

    @Deprecated("Use anchor-based supportFaces instead")
    @JvmStatic
    fun supportBeamModelFor(
        base: Vec3,
        axisN: Vec3,
        len: Float,
        sprite: TextureAtlasSprite,
        material: BlockState,
        topOffsets: FloatArray? = null,
        bottomOffsets: FloatArray? = null
    ): Model = emptySupport
}

/** Both consumers use QUADS. Clip in chart space before folding, including for shader packs that
 * sample the atlas directly. All fragments remain on the same two AC triangles used for hits. */
internal object SupportTriangles {
    private class Vertex(val p: Vec3, val n: Vec3, val u: Double, val v: Double) {
        fun lerp(q: Vertex, t: Double) = Vertex(p.lerp(q.p, t), n.lerp(q.n, t),
            u + (q.u - u) * t, v + (q.v - v) * t)
    }

    fun atlas(t: Float, lo: Float, hi: Float): Float {
        // Keep the integer fold just inside the sprite even after GPU interpolation/rounding.
        val pad = (hi - lo) / 4096f
        return Mth.lerp(t, lo, hi).coerceIn(max(lo + pad, Math.nextUp(lo)), min(hi - pad, Math.nextDown(hi)))
    }

    private fun mirror(s: Double): Float = abs(s - 2.0 * floor((s + 1.0) * .5)).toFloat().coerceIn(0f, 1f)

    private fun split(poly: List<Vertex>, value: (Vertex) -> Double, visit: (List<Vertex>) -> Unit) {
        var border = floor(poly.minOf(value) + 1e-8) + 1.0
        val max = poly.maxOf(value)
        var rest = poly
        while (border < max - 1e-8) {
            val left = ArrayList<Vertex>(5)
            val right = ArrayList<Vertex>(5)
            fun distance(v: Vertex) = (value(v) - border).let { if (abs(it) < 1e-8) 0.0 else it }
            var p = rest.last()
            var d = distance(p)
            for (q in rest) {
                val e = distance(q)
                if (d * e < 0.0) {
                    val cut = p.lerp(q, d / (d - e))
                    left += cut; right += cut
                }
                if (e <= 0.0) left += q
                if (e >= 0.0) right += q
                p = q; d = e
            }
            if (left.size >= 3) visit(left)
            rest = right
            border += 1.0
        }
        if (rest.size >= 3) visit(rest)
    }

    fun emit(face: SupportFace, origin: Vec3, emit: (Vec3, Vec3, Float, Float) -> Unit) {
        val chart = requireNotNull(face.chart)
        val normal = face.c.subtract(face.a).cross(face.d.subtract(face.b))
        val size = normal.length()
        if (!size.isFinite() || size < 1e-12) return
        val flat = normal.scale(1.0 / size)
        fun corner(p: Vec3, uv: SupportUV) = Vertex(p.subtract(origin), uv.normal ?: flat, uv.u, uv.v)
        val a = corner(face.a, chart.a); val b = corner(face.b, chart.b)
        val c = corner(face.c, chart.c); val d = corner(face.d, chart.d)
        fun vertex(p: Vertex) = emit(p.p, p.n.normalize(), mirror(p.u), mirror(p.v))
        fun sameTile(lo: Double, hi: Double) = hi <= floor(lo + 1e-8) + 1.0 + 1e-8
        if (sameTile(minOf(a.u,b.u,c.u,d.u), maxOf(a.u,b.u,c.u,d.u)) &&
            sameTile(minOf(a.v,b.v,c.v,d.v), maxOf(a.v,b.v,c.v,d.v))) {
            vertex(a); vertex(b); vertex(c); vertex(d)
            return
        }
        fun triangle(y: Vertex, z: Vertex) {
            split(listOf(a, y, z), { it.u }) { strip ->
                split(strip, { it.v }) { polygon ->
                    for (i in 1 until polygon.lastIndex) {
                        val p = polygon[0]; val q = polygon[i]; val r = polygon[i+1]
                        if (q.p.subtract(p.p).cross(r.p.subtract(p.p)).lengthSqr() < 1e-24) continue
                        // Two real triangles, not a duplicated vertex. Colorwheel computes tangents
                        // from the first three vertices; Iris also sees a well-defined quad normal.
                        vertex(p); vertex(q); vertex(q.lerp(r, .5)); vertex(r)
                    }
                }
            }
        }
        triangle(b, c)
        triangle(c, d)
    }
}
