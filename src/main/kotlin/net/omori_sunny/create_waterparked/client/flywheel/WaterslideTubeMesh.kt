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
import dev.silvergold.simulatedcoasters.track.CoasterBezierRailFrames
import dev.silvergold.simulatedcoasters.track.CoasterOpenEndExtension
import dev.silvergold.simulatedcoasters.track.anchor.CoasterAnchorpointBlockEntity
import net.omori_sunny.create_waterparked.CreateWaterparked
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
import net.omori_sunny.create_waterparked.game.flow.solver.SupportUV
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorLayout
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.block.model.BakedQuad
import net.minecraft.client.renderer.texture.SpriteContents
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

    private const val LENGTH_SUBDIVISIONS = 4
    private const val MAX_FRAME_BLOCKS = 0.5f

    @JvmField
    val BASE_WALL: Float = 0.1f
    @JvmField
    val SUPPORT_HUG_EPSILON: Float = 0.005f

    const val SUPPORT_STRIP_PX: Float = 4f

    private val modelCache = java.util.concurrent.ConcurrentHashMap<String, TubeModels>()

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
        val currProfile: FloatArray? = null
    ) {
        val midProfile: FloatArray?
            get() = SlideProfile.blendShared(prevProfile, currProfile, 0.5f)
    }

    @JvmStatic
    fun modelsFor(config: WaterslideSectorConfig, radius: Float): TubeModels {
        val key = signature(config, radius)
        return modelCache.getOrPut(key) { build(config, radius) }
    }

    @JvmStatic
    fun modelsFor(config: WaterslideSectorConfig, radius: Float, profile: FloatArray?): TubeModels {
        if (profile == null) return modelsFor(config, radius)
        val key = signature(config, radius) + "|p" + SlideProfile.contentSignature(profile)
        return modelCache.getOrPut(key) { build(config, radius, profile) }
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
        sprites.clear(); texSizeCache.clear(); translucency.clear()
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
    fun bezierArcLength(c0: Vec3, c1: Vec3, t0: Vec3, t1: Vec3): Float {
        val chord = c1.subtract(c0)
        val h = chord.length() / 3.0
        val p0 = c0
        val p1 = c0.add(t0.scale(h))
        val p2 = c1.subtract(t1.scale(h))
        val p3 = c1
        var sum = 0.0
        for (i in 0 until 8) {
            val a = i / 8.0
            val b = (i + 1) / 8.0
            sum += (bezierSpeed(p0, p1, p2, p3, a) + bezierSpeed(p0, p1, p2, p3, b)) * 0.5 * (b - a)
        }
        return sum.toFloat()
    }

    private fun bezierSpeed(p0: Vec3, p1: Vec3, p2: Vec3, p3: Vec3, t: Double): Double {
        val omt = 1.0 - t
        return p1.subtract(p0).scale(3.0 * omt * omt)
            .add(p2.subtract(p1).scale(6.0 * omt * t))
            .add(p3.subtract(p2).scale(3.0 * t * t))
            .length()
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
        val ups = arrayOfNulls<Vec3>(count + 1)
        var prevLat: Vec3? = null
        for (i in 0..count) {
            var tangent = CoasterBezierRailFrames.unitTangentAt(bc, ts[i])
            if (tangent.lengthSqr() < 1.0E-12) {
                val prevIdx = if (i > 0) i - 1 else i
                val nextIdx = if (i < count) i + 1 else i
                tangent = if (prevIdx != nextIdx) centers[nextIdx].subtract(centers[prevIdx])
                else Vec3(0.0, 1.0, 0.0)
            }
            tangent = tangent.normalize()

            var lat: Vec3
            var up: Vec3
            if (useRailFrames) {
                lat = CoasterBezierRailFrames.lateralAt(bc, ts[i], level)
                if (lat.lengthSqr() < 1.0E-12) {
                    val (fallbackLat, fallbackUp) = SlideCurveGeometry.stableFrame(tangent)
                    lat = fallbackLat
                    up = fallbackUp
                } else {
                    lat = lat.normalize()
                    up = tangent.cross(lat).normalize()
                }
            } else {
                val (stableLat, stableUp) = SlideCurveGeometry.stableFrame(tangent)
                lat = stableLat
                up = stableUp
            }
            if (prevLat != null && lat.dot(prevLat) < 0.0) {
                lat = lat.scale(-1.0)
                up = up.scale(-1.0)
            }
            tangents[i] = tangent
            lats[i] = lat
            ups[i] = up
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
                    tan, tan, lats[0]!!, lats[0]!!, r0, r0, sections[0], sections[0]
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
                sections[i], sections[i + 1]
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
                    tan, tan, lats[count]!!, lats[count]!!, r1, r1, sections[count], sections[count]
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
        for (i in 0..count) {
            var tangent = CoasterBezierRailFrames.unitTangentAt(bc, ts[i])
            if (tangent.lengthSqr() < 1.0E-12) {
                val prevIdx = if (i > 0) i - 1 else i
                val nextIdx = if (i < count) i + 1 else i
                tangent = if (prevIdx != nextIdx) centers[nextIdx].subtract(centers[prevIdx])
                else Vec3(0.0, 1.0, 0.0)
            }
            tangent = tangent.normalize()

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

    private fun signature(config: WaterslideSectorConfig, radius: Float): String =
        buildString {
            append(ModClientConfig.polygonScale())
            append('|').append(ModClientConfig.fusionConnectedTextures())
            append('|').append(radius)
            append('|').append(config.startAngle)
            for (s in config.sectors) {
                append('|').append(s.id)
                    .append(',').append(s.material)
                    .append(',').append(s.blockId)
                    .append(',').append(s.type)
                    .append(',').append(s.widthDegrees)
            }
        }

    private fun build(config: WaterslideSectorConfig, radius: Float, profile: FloatArray? = null): TubeModels {
        val placed = WaterslideSectorLayout.place(config)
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
            val c = cos(a).toFloat() * m
            val s = sin(a).toFloat() * m
            val nx = cos(a).toFloat()
            val ny = sin(a).toFloat()
            // the inner edge vertex equals the inner shell vertex exactly (same position, the
            // shader gives the marked branch the same inner-surface radius), so the fin always
            // spans precisely the wall band
            val innerR = 1f
            val markZ = 0.25f
            val markXY = kotlin.math.sqrt(1f - markZ * markZ)
            // world-arc tiling like the shells: u runs across the fin in blocks (0.001 offset
            // keeps the inner edge negative), v is the negative-z side-wall sentinel, both
            // folded by the fragment shader into exact one-block tiles
            val thickBlocks = m * net.omori_sunny.create_waterparked.config.ModConfig.wallThickness()
            val uOuter = -(thickBlocks + 1f)
            val uInner = -1f
            val sideRadians = 0.2f / 16f
            for (k in 0 until LENGTH_SUBDIVISIONS) {
                val z0 = k / (2f * LENGTH_SUBDIVISIONS)
                val z1 = (k + 1) / (2f * LENGTH_SUBDIVISIONS)
                if (dir > 0f) {
                    add(dst, c, s, z0, nx, ny, 0f, uOuter, -z0, sideRadians, texW, texH, border, su0, su1, sv0, sv1)
                    add(dst, c * innerR, s * innerR, z0, nx * markXY, ny * markXY, markZ, uInner, -z0, sideRadians, texW, texH, border, su0, su1, sv0, sv1)
                    add(dst, c * innerR, s * innerR, z1, nx * markXY, ny * markXY, markZ, uInner, -z1, sideRadians, texW, texH, border, su0, su1, sv0, sv1)
                    add(dst, c, s, z1, nx, ny, 0f, uOuter, -z1, sideRadians, texW, texH, border, su0, su1, sv0, sv1)
                } else {
                    add(dst, c, s, z0, nx, ny, 0f, uOuter, -z0, sideRadians, texW, texH, border, su0, su1, sv0, sv1)
                    add(dst, c, s, z1, nx, ny, 0f, uOuter, -z1, sideRadians, texW, texH, border, su0, su1, sv0, sv1)
                    add(dst, c * innerR, s * innerR, z1, nx * markXY, ny * markXY, markZ, uInner, -z1, sideRadians, texW, texH, border, su0, su1, sv0, sv1)
                    add(dst, c * innerR, s * innerR, z0, nx * markXY, ny * markXY, markZ, uInner, -z0, sideRadians, texW, texH, border, su0, su1, sv0, sv1)
                }
            }
        }

        for (p in placed) {
            if (p.sector.material == SectorMaterial.OPEN) continue
            val blockId = p.sector.blockId ?: continue
            val sprite = spriteFor(blockId) ?: continue
            val connected = net.omori_sunny.create_waterparked.client.fusion.FusionCompat.tiles(sprite) != null
            val bKey = blockId.toString() + "#" + placed.indexOf(p)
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
            val intervals = if (startNorm + sectorDegrees <= 360f)
                listOf(startNorm to startNorm + sectorDegrees)
            else
                listOf(startNorm to 360f, 0f to startNorm + sectorDegrees - 360f)

            for ((lo, hi) in intervals) {
                val wrap = if (lo == startNorm) 0f else 360f
                for (j in 0 until crossN) {
                    val raw0 = gridAnchor + j * degStep
                    val raw1 = gridAnchor + (j + 1) * degStep
                    // each cell carries (wrapped, raw) angles: wrapped for the interval math and
                    // geometry, raw for the arc - the seam quad must see u grow to the full ring
                    val cells = if (raw1 <= 360f) listOf((raw0 to raw1) to (raw0 to raw1))
                    else if (raw0 >= 360f) listOf((raw0 - 360f to raw1 - 360f) to (raw0 to raw1))
                    else listOf((raw0 to 360f) to (raw0 to 360f), (0f to raw1 - 360f) to (360f to raw1))
                    for ((wrapped, raw) in cells) {
                        val (cg0, cg1) = wrapped
                        val (rr0, rr1) = raw
                        val s = max(cg0, lo)
                        val e = min(cg1, hi)
                        if (e <= s) continue
                        val arcS = unitArcRaw(rr0 + (s - cg0))
                        val arcE = unitArcRaw(rr0 + (e - cg0))
                        val bounds = sectorUBounds.getOrPut(bKey) { floatArrayOf(Float.MAX_VALUE, -Float.MAX_VALUE) }
                        bounds[0] = minOf(bounds[0], arcS * radius)
                        bounds[1] = maxOf(bounds[1], arcE * radius)
                        val f0 = (s + wrap - startNorm) / sectorDegrees
                        val f1 = (e + wrap - startNorm) / sectorDegrees
                        val a0 = Math.toRadians(s.toDouble())
                        val a1 = Math.toRadians(e.toDouble())
                        val m0 = wallMultiplier(s)
                        val m1 = wallMultiplier(e)
                        val c0 = cos(a0).toFloat() * m0
                        val s0 = sin(a0).toFloat() * m0
                        val c1 = cos(a1).toFloat() * m1
                        val s1 = sin(a1).toFloat() * m1
                        val midA = a0 + (a1 - a0) / 2.0
                        val cm = cos(midA).toFloat()
                        val sm = sin(midA).toFloat()

                        // wall shells carry arc*radius (world blocks at the bake radius, one
                        // constant per curve) as negative u; v carries the frame parameter
                        val uArc0 = -(arcS * radius + 1f)
                        val uArc1 = -(arcE * radius + 1f)
                        val wallThickBlocks = net.omori_sunny.create_waterparked.config.ModConfig.wallThickness()

                        if (!connected) for (k in 0 until LENGTH_SUBDIVISIONS) {
                            val z0 = k / (2f * LENGTH_SUBDIVISIONS)
                            val z1 = (k + 1) / (2f * LENGTH_SUBDIVISIONS)
                            val v0 = k / LENGTH_SUBDIVISIONS.toFloat()
                            val v1 = (k + 1) / LENGTH_SUBDIVISIONS.toFloat()

                            add(bucket, c0, s0, z0, -cm, -sm, 0f, uArc0, z0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass)
                            add(wallVerts, c0, s0, z0, -cm, -sm, 0f, uArc0, z0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass)
                            add(bucket, c0, s0, z1, -cm, -sm, 0f, uArc0, z1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass)
                            add(wallVerts, c0, s0, z1, -cm, -sm, 0f, uArc0, z1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass)
                            add(bucket, c1, s1, z1, -cm, -sm, 0f, uArc1, z1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass)
                            add(wallVerts, c1, s1, z1, -cm, -sm, 0f, uArc1, z1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass)
                            add(bucket, c1, s1, z0, -cm, -sm, 0f, uArc1, z0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass)
                            add(wallVerts, c1, s1, z0, -cm, -sm, 0f, uArc1, z0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass)

                            add(bucket, c0, s0, z0, cm, sm, 0f, uArc0, z0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass)
                            add(wallVerts, c0, s0, z0, cm, sm, 0f, uArc0, z0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass)
                            add(bucket, c1, s1, z0, cm, sm, 0f, uArc1, z0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass)
                            add(wallVerts, c1, s1, z0, cm, sm, 0f, uArc1, z0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass)
                            add(bucket, c1, s1, z1, cm, sm, 0f, uArc1, z1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass)
                            add(wallVerts, c1, s1, z1, cm, sm, 0f, uArc1, z1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass)
                            add(bucket, c0, s0, z1, cm, sm, 0f, uArc0, z1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass)
                            add(wallVerts, c0, s0, z1, cm, sm, 0f, uArc0, z1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass)
                        }

                        // caps tile the same way as everything else: u across the wall thickness
                        // in blocks (clamped partial tile), v along the ring arc in blocks; the
                        // -(x+2) v encoding marks a cap ring for the vertex shader
                        val capUOuter = -(0.5f * (m0 + m1) * wallThickBlocks + 1f)
                        val capV0 = -(arcS * radius + 2f)
                        val capV1 = -(arcE * radius + 2f)
                        val capEnd = endCapBuckets.getOrPut(bKey) { ArrayList() }
                        val capStart = startCapBuckets.getOrPut(bKey) { ArrayList() }
                        add(endCapVerts, c0, s0, 0f, c0, s0, 1f, capUOuter, capV0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                        add(capEnd, c0, s0, 0f, c0, s0, 1f, capUOuter, capV0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                        add(endCapVerts, c1, s1, 0f, c1, s1, 1f, capUOuter, capV1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                        add(capEnd, c1, s1, 0f, c1, s1, 1f, capUOuter, capV1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                        add(endCapVerts, c1, s1, 0f, -c1, -s1, 1f, -1f, capV1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                        add(capEnd, c1, s1, 0f, -c1, -s1, 1f, -1f, capV1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                        add(endCapVerts, c0, s0, 0f, -c0, -s0, 1f, -1f, capV0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                        add(capEnd, c0, s0, 0f, -c0, -s0, 1f, -1f, capV0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)

                        add(startCapVerts, c0, s0, 0f, c0, s0, -1f, capUOuter, capV0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                        add(capStart, c0, s0, 0f, c0, s0, -1f, capUOuter, capV0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                        add(startCapVerts, c0, s0, 0f, -c0, -s0, -1f, -1f, capV0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                        add(capStart, c0, s0, 0f, -c0, -s0, -1f, -1f, capV0, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                        add(startCapVerts, c1, s1, 0f, -c1, -s1, -1f, -1f, capV1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                        add(capStart, c1, s1, 0f, -c1, -s1, -1f, -1f, capV1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                        add(startCapVerts, c1, s1, 0f, c1, s1, -1f, capUOuter, capV1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                        add(capStart, c1, s1, 0f, c1, s1, -1f, capUOuter, capV1, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1, translucent = glass, capV = glass)
                    }
                }
            }

            val idx = placed.indexOf(p)
            val prev = placed[(idx - 1 + placed.size) % placed.size]
            val next = placed[(idx + 1) % placed.size]
            val prevOpenLike = prev.sector.material == SectorMaterial.OPEN ||
                (!glass && prev.sector.blockId != null &&
                    translucentCache.getOrPut(prev.sector.blockId) { isTranslucent(prev.sector.blockId) })
            val nextOpenLike = next.sector.material == SectorMaterial.OPEN ||
                (!glass && next.sector.blockId != null &&
                    translucentCache.getOrPut(next.sector.blockId) { isTranslucent(next.sector.blockId) })
            if (prevOpenLike) {
                addSideWall(bucket, p.startAngle, -1f, arcRadians, texW, texH, effBorder, su0, su1, sv0, sv1)
            }
            if (nextOpenLike) {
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
                SingleMeshModel(mesh, if (glass) GLASS_TRANSLUCENT_MATERIAL else TUBE_CAP_CUTOUT_MATERIAL),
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
                SingleMeshModel(mesh, if (glass) GLASS_TRANSLUCENT_MATERIAL else TUBE_CAP_CUTOUT_MATERIAL),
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
        counts.entries.sortedWith(compareByDescending<Map.Entry<TextureAtlasSprite,Int>> { it.value }.thenBy { it.key.contents().name().toString() }).firstOrNull()?.let { return it.key }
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

    private val borderCache = java.util.concurrent.ConcurrentHashMap<String, Int>()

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
        val (w, h) = spriteSizeOf(s)
        return floatArrayOf(s.u0, s.u1, s.v0, s.v1, w.toFloat(), h.toFloat(), border)
    }

    private val texSizeCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Int, Int>>()

    private fun spriteSizeOf(sprite: TextureAtlasSprite): Pair<Int, Int> =
        texSizeCache.getOrPut(sprite.contents().name().toString()) {
            try {
                val c = sprite.contents()
                val wf = SpriteContents::class.java.getDeclaredField("width")
                val hf = SpriteContents::class.java.getDeclaredField("height")
                wf.isAccessible = true
                hf.isAccessible = true
                (wf.get(c) as Int) to (hf.get(c) as Int)
            } catch (t: Throwable) {
                16 to 16
            }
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
        var key: List<Any?>? = null
        var faces = emptyList<SupportFace>()
        var batches: List<SupportBatch>? = null
    }

    private val supportCache = java.util.WeakHashMap<WaterslideAnchorBlockEntity, SupportSlot>()

    private fun supportKey(level: Level, be: WaterslideAnchorBlockEntity) = buildList<Any?> {
        add(be.blockPos); add(be.mountingFace); add(be.supportRevision)
        val visible = be.isSupportVisible(WaterslideSupportPart.BEAM)
        add(visible)
        if (!visible) return@buildList
        add(be.supportMaterial(WaterslideSupportPart.BEAM))
        add(be.supportMaterial(WaterslideSupportPart.BRACKET))
        add(ModConfig.wallThickness()); add(ModConfig.defaultSlideRadius()); add(ModClientConfig.fusionConnectedTextures())
        fun endpoint(anchor: WaterslideAnchorBlockEntity) {
            add(anchor.radius)
            for (pos in anchor.anchorPeerCurvesView.keys) {
                add(pos); add(anchor.curveProfileFor(pos))
            }
        }
        endpoint(be)
        for ((peer, raw) in be.anchorPeerCurvesView) {
            add(peer); add(raw.isPrimary); add(raw.material.id)
            add(raw.starts.first); add(raw.starts.second); add(raw.axes.first); add(raw.axes.second)
            add(raw.normals.first); add(raw.normals.second); add(raw.smoothing?.first); add(raw.smoothing?.second)
            add(raw.getSegmentCount())
            val loaded = level.hasChunkAt(peer)
            add(loaded)
            if (!loaded) continue
            val neighbor = level.getBlockEntity(peer) as? WaterslideAnchorBlockEntity
            if (neighbor != null) endpoint(neighbor)
            val owner = if (raw.isPrimary) be else neighbor ?: continue
            val config = owner.sectorConfigs[if (raw.isPrimary) peer else be.blockPos]
                ?: WaterslideSectorConfig.defaultConfig()
            add(config.startAngle); addAll(config.sectors)
        }
    }

    private inline fun <T> withSupport(level: Level, be: WaterslideAnchorBlockEntity, read: (SupportSlot) -> T): T {
        val slot = synchronized(supportCache) { supportCache.getOrPut(be, ::SupportSlot) }
        return synchronized(slot) {
            val key = supportKey(level, be)
            if (slot.key != key) {
                slot.faces = SupportGeometry.build(level, be)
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
