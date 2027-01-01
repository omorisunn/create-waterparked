package net.omori_sunny.create_waterparked.content.attachment

import com.simibubi.create.content.trains.track.BezierConnection
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.SlideProfile
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

object SlideAttachmentGeometry {

    /** Retain only the primary tube's lateral samples. Holding a curve or a
     * level here would keep the weak arc-table key alive after an edit. */
    internal class BandSides(frames: List<SlideCurveGeometry.Frame>) {
        private val parameters = FloatArray(frames.size) { frames[it].t }
        private val sides = Array(frames.size) { frames[it].lateral }

        fun flipped(t: Float, lateral: Vec3, transform: SlideAttachmentRenderTransform?): Boolean {
            if (sides.isEmpty()) return false
            val i = parameters.binarySearch(t)
            val side = when {
                i >= 0 -> sides[i]
                i == -1 -> sides.first()
                -i > sides.size -> sides.last()
                else -> {
                    val k = -i - 1
                    val f = (t - parameters[k - 1]) / (parameters[k] - parameters[k - 1])
                    sides[k - 1].lerp(sides[k], f.toDouble())
                }
            }
            return lateral.dot(transform?.direction?.invoke(side) ?: side) < 0.0
        }
    }

    private val tables = java.util.WeakHashMap<BezierConnection, ArcTable>()
    fun arcTable(curve: BezierConnection) = synchronized(tables) { tables.getOrPut(curve) { ArcTable(curve) } }
    class ArcTable(curve: BezierConnection) {
        private val n = (curve.length * 8).toInt().coerceIn(64, 4096)
        private val points = Array(n + 1) { curve.getPosition(it.toDouble() / n) }
        private val arc = DoubleArray(n + 1)
        private var steep = false
        private var sides: BandSides? = null
        init {
            for (i in 1..n) {
                val ds = points[i].distanceTo(points[i - 1])
                arc[i] = arc[i - 1] + ds
                // Allow a margin around stableFrame's vertical-axis change.
                if (abs(points[i].y - points[i - 1].y) > .98 * ds) steep = true
            }
        }

        internal fun bandBasis(ctx: SlideAttachmentModelContext): Triple<Vec3, Vec3, Vec3> {
            val axes = basis(ctx)
            if (!steep) return axes
            // Pointwise stableFrame can change sign at a vertical tangent.
            // Match the solver's continuous axes without rotating a normal
            // section or moving the attachment origin.
            val reference = sides ?: BandSides(SlideCurveGeometry.sampleFrames(
                ctx.level, ctx.curve, 1f, 1f, includeExtensions = false
            )).also { sides = it }
            if (!reference.flipped(ctx.t, axes.first, ctx.renderTransform)) return axes
            return Triple(axes.first.reverse(), axes.second.reverse(), axes.third)
        }
        fun distance(t: Double): Double {
            val x = t.coerceIn(0.0, 1.0) * n; val i = x.toInt().coerceAtMost(n - 1)
            return arc[i] + (x - i) * (arc[i + 1] - arc[i])
        }
        fun parameter(s: Double): Double {
            val index = arc.binarySearch(s)
            if (index >= 0) return index.toDouble() / n
            val i = (-index - 2).coerceIn(0, n - 1)
            return ((i + (s - arc[i]) / (arc[i + 1] - arc[i]).coerceAtLeast(1e-9)) / n).coerceIn(0.0, 1.0)
        }
        fun project(p: Vec3, near: Double): Double? {
            val s = distance(near)
            var best = .35 * .35; var result: Double? = null
            for (i in (parameter(s - 10) * n).toInt()..(parameter(s + 10) * n).toInt().coerceAtMost(n - 1)) {
                val d = points[i+1].subtract(points[i]); val k = (d.dot(p.subtract(points[i])) / d.lengthSqr().coerceAtLeast(1e-12)).coerceIn(0.0, 1.0)
                val dist = points[i].add(d.scale(k)).distanceToSqr(p)
                if (dist < best) { best = dist; result = arc[i] + k * (arc[i+1] - arc[i]) }
            }
            return result
        }
    }

    class Resolved @JvmOverloads constructor(
        val anchor: WaterslideAnchorBlockEntity,
        val curve: BezierConnection,
        val context: SlideAttachmentModelContext,
        private val sampledCenter: Vec3? = null
    ) {
        val center get() = sampledCenter ?: curve.getPosition(context.t.toDouble())
    }

    fun resolve(
        level: Level,
        anchorPos: BlockPos,
        peerPos: BlockPos,
        t: Float,
        angle: Float,
        sabPos: BlockPos,
        data: CompoundTag = CompoundTag(),
        renderTransform: SlideAttachmentRenderTransform? = null
    ): Resolved? {
        if (t !in 0f..1f || !angle.isFinite() || !level.isLoaded(anchorPos) || !level.isLoaded(peerPos)) return null
        val anchor = level.getBlockEntity(anchorPos) as? WaterslideAnchorBlockEntity ?: return null
        val raw = anchor.anchorPeerCurvesView[peerPos.immutable()] ?: return null
        val curve = if (raw.isPrimary) raw else raw.secondary() ?: return null
        if (!curve.length.isFinite() || curve.length <= 1e-5) return null
        val sectors = SlideCurveGeometry.sectorConfig(level, curve.bePositions.getFirst(), curve.bePositions.getSecond())
        val ctx = contextAt(level, sabPos, curve, t, angle, data, renderTransform, sectors)
        return Resolved(anchor, curve, ctx)
    }

    fun contextAt(
        level: Level,
        sabPos: BlockPos,
        curve: BezierConnection,
        t: Float,
        angle: Float,
        data: CompoundTag = CompoundTag(),
        renderTransform: SlideAttachmentRenderTransform? = null,
        sectorConfig: WaterslideSectorConfig? = null
    ): SlideAttachmentModelContext {
        var center = curve.getPosition(t.toDouble())
        var tangent = SlideCurveGeometry.unitTangentAt(curve, t)
        var (lateral, up) = SlideCurveGeometry.stableFrame(tangent)
        if (t == 0f || t == 1f) {
            val frames = SlideCurveGeometry.sampleFrames(level, curve, SlideCurveGeometry.radiusAt(level, curve.bePositions.getFirst()),
                SlideCurveGeometry.radiusAt(level, curve.bePositions.getSecond()), spacing = 2.0)
            val frame = if (t == 0f) frames.first() else frames.last()
            center = frame.center; tangent = frame.tangent; lateral = frame.lateral; up = frame.up
        }
        if (renderTransform != null) {
            center = renderTransform.point(center)
            tangent = renderTransform.direction(tangent).normalize()
            lateral = renderTransform.direction(lateral).normalize()
            up = renderTransform.direction(up).normalize()
        } else {
            tangent = tangent.normalize()
        }
        val a = curve.bePositions.getFirst()
        val b = curve.bePositions.getSecond()
        val radius = net.minecraft.util.Mth.lerp(
            t,
            SlideCurveGeometry.radiusAt(level, a),
            SlideCurveGeometry.radiusAt(level, b)
        )
        val section = SlideCurveGeometry.sectionSampler(level, curve)(t)
        val shapedRadius = radius * (if (section == null) 1f else SlideProfile.multiplierAt(section, angle))
        val rad = Math.toRadians(angle.toDouble())
        val radialOut = lateral.scale(cos(rad)).add(up.scale(sin(rad)))
        val wall = ModConfig.wallThickness() - 0.1f
        val position = center.add(radialOut.scale((shapedRadius + wall).toDouble()))
        return SlideAttachmentModelContext(
            level, sabPos, position, tangent, lateral, up,
            radialOut, shapedRadius, ModConfig.wallThickness(), data, t, curve, sectorConfig, renderTransform,
            section, radius
        )
    }

    fun worldBounds(ctx: SlideAttachmentModelContext, local: AABB): AABB {
        val (lat, up, tan) = basis(ctx)
        val corners = listOf(
            Vec3(local.minX, local.minY, local.minZ),
            Vec3(local.maxX, local.minY, local.minZ),
            Vec3(local.minX, local.maxY, local.minZ),
            Vec3(local.maxX, local.maxY, local.minZ),
            Vec3(local.minX, local.minY, local.maxZ),
            Vec3(local.maxX, local.minY, local.maxZ),
            Vec3(local.minX, local.maxY, local.maxZ),
            Vec3(local.maxX, local.maxY, local.maxZ)
        )
        var minX = Double.MAX_VALUE; var minY = Double.MAX_VALUE; var minZ = Double.MAX_VALUE
        var maxX = -Double.MAX_VALUE; var maxY = -Double.MAX_VALUE; var maxZ = -Double.MAX_VALUE
        for (c in corners) {
            val w = ctx.position
                .add(lat.scale(c.x))
                .add(up.scale(c.y))
                .add(tan.scale(c.z))
            if (w.x < minX) minX = w.x
            if (w.y < minY) minY = w.y
            if (w.z < minZ) minZ = w.z
            if (w.x > maxX) maxX = w.x
            if (w.y > maxY) maxY = w.y
            if (w.z > maxZ) maxZ = w.z
        }
        return AABB(minX, minY, minZ, maxX, maxY, maxZ)
    }

    fun axisOffset(ctx: SlideAttachmentModelContext, outerRadius: Double): Pair<Double, Double> {
        val cosA = ctx.radialOut.dot(ctx.lateral)
        val sinA = ctx.radialOut.dot(ctx.up)
        return -cosA * outerRadius to -sinA * outerRadius
    }

    fun basis(ctx: SlideAttachmentModelContext): Triple<Vec3, Vec3, Vec3> {
        val lat = ctx.lateral.normalize()
        var up = ctx.up.normalize()
        val tan = ctx.tangent.normalize()
        if (lat.cross(up).dot(tan) < 0) up = up.scale(-1.0)
        return Triple(lat, up, tan)
    }
}
