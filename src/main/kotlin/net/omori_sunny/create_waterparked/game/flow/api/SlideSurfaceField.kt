package net.omori_sunny.create_waterparked.game.flow.api

import net.minecraft.world.phys.Vec3

/** Blocks from the extended primary lip. Adjacent cells share a boundary, not a sample. */
data class ArcSpan(val s0: Double, val s1: Double) {
    init { require(s0 >= 0.0 && s0 < s1 && s1.isFinite()) }
    val length get() = s1 - s0
    fun contains(s: Double, includeEnd: Boolean = false) = s >= s0 && (s < s1 || includeEnd && s == s1)
}

/** A continuous, single-material run. Speeds are magnitudes in blocks/s. Split at reversals. */
class WetSpan(
    val s0: Double, val s1: Double, val flowSign: Int, val fluid: SlideFluidSpec, val avgSpeed: Double,
    val minSpeed: Double = avgSpeed, val maxSpeed: Double = avgSpeed, val fluxQ: Double = 0.0,
    val runId: Long = 0L, val sourceId: Long = 0L, sections: List<SurfaceCrossSection> = emptyList()
) {
    val arc = ArcSpan(s0, s1)
    val fluidKey get() = fluid.key
    val signedV get() = flowSign * avgSpeed
    val sections: List<SurfaceCrossSection> = java.util.List.copyOf(sections)

    init {
        require(flowSign in -1..1 && (flowSign != 0 || maxSpeed == 0.0))
        require(minSpeed >= 0.0 && minSpeed <= avgSpeed && avgSpeed <= maxSpeed && maxSpeed.isFinite())
        require(fluxQ.isFinite() && fluxQ >= 0.0)
        this.sections.forEachIndexed { i, section ->
            require(arc.contains(section.s, true) && (i == 0 || this.sections[i - 1].s < section.s))
            require(flowSign != 0 || section.speed == 0.0)
        }
    }

    /** Interpolate only between this run's own samples. Never extrapolate from another wet cell. */
    fun signedSpeedAt(s: Double): Double? {
        if (!arc.contains(s, true)) return null
        val i = sections.sectionIndex(s)
        if (i >= 0) return flowSign * sections[i].speed
        val right = -i - 1
        if (right == 0 || right == sections.size) return signedV
        val a = sections[right - 1]
        val b = sections[right]
        return flowSign * (a.speed + (b.speed - a.speed) * ((s - a.s) / (b.s - a.s)))
    }
}

/** Same insertion points and duplicate choices as binarySearchBy. A direct
 * Double comparison avoids boxing the key and creating a selector per probe. */
internal fun List<SurfaceCrossSection>.sectionIndex(s: Double): Int {
    var low = 0
    var high = lastIndex
    while (low <= high) {
        val mid = (low+high) ushr 1
        val order = this[mid].s.compareTo(s)
        when {
            order < 0 -> low = mid+1
            order > 0 -> high = mid-1
            else -> return mid
        }
    }
    return -(low+1)
}

/** Angles in radians from L towards U=T×L. Center is unwrapped. Bank is signed; slope is downhill-positive. */
data class SurfaceCrossSection(
    val s: Double, val centerAngle: Double, val halfAngle: Double, val surfaceRadius: Double,
    val wallClearance: Double, val speed: Double, val slope: Double, val bankIntensity: Double,
    val clippedLeft: Boolean = false, val clippedRight: Boolean = false,
    val thickness: Double = 0.0, val travelTime: Double = 0.0
) {
    init {
        require(s.isFinite() && s >= 0.0 && centerAngle.isFinite() && halfAngle in 0.0..Math.PI)
        require(surfaceRadius.isFinite() && surfaceRadius >= 0.0 && wallClearance.isFinite() && wallClearance >= 0.0)
        require(speed.isFinite() && speed >= 0.0 && slope in -1.0..1.0 && bankIntensity in -1.0..1.0)
        require(thickness.isFinite() && thickness >= 0.0 && travelTime.isFinite())
    }
    val wallClipped get() = clippedLeft || clippedRight
}

internal fun Vec3.finite() = x.isFinite() && y.isFinite() && z.isFinite()

/** Local basis; tangent always points in increasing s, even in reverse flow. */
data class FlowFrame(val center: Vec3, val tangent: Vec3, val left: Vec3, val up: Vec3) {
    init {
        require(center.finite() && tangent.finite() && left.finite() && up.finite())
        require(tangent.cross(left).dot(up) > 0.0)
    }
}

/** Both derivatives use a common downstream arc, not either edge's t parameter. */
data class RingVertex(val surface: Vec3, val bottom: Vec3, val normal: Vec3, val dSurfaceDs: Vec3, val dBottomDs: Vec3) {
    init { require(surface.finite() && bottom.finite() && normal.finite() && dSurfaceDs.finite() && dBottomDs.finite()) }
}

class JunctionRing(
    val space: FlowSpaceKey, val anchor: Long, val runId: Long, val geometryRev: Long,
    val frame: FlowFrame, val section: SurfaceCrossSection, val fluidKey: FluidKey,
    vertices: List<RingVertex>, val dTimeDs: Double, val phase: Double = 0.0
) {
    val vertices: List<RingVertex> = java.util.List.copyOf(vertices)
    init { require(this.vertices.size >= 2 && dTimeDs.isFinite() && phase.isFinite()) }
}

enum class JetImpact { NONE, POOL, WALL, SLIDE, UNKNOWN }

/** Seconds since launch and cumulative flight distance. Flight samples use world coordinates. */
data class JetPoint(val time: Double, val distance: Double, val position: Vec3, val velocity: Vec3, val normal: Vec3? = null) {
    init {
        require(time >= 0.0 && time.isFinite() && distance >= 0.0 && distance.isFinite())
        require(position.finite() && velocity.finite() && normal?.finite() != false)
    }
}

/** Frame, origin and velocity are local at the lip. Add carrier velocity once on launch. */
class JetExitInfo(
    val edge: SlideEdgeKey, val s: Double, val origin: Vec3, val velocity: Vec3, val frame: FlowFrame,
    val fluid: SlideFluidSpec, val fluxQ: Double, val runId: Long = 0L, val target: SlideEdgeKey? = null,
    flight: List<JetPoint> = emptyList(), val impact: JetImpact = JetImpact.NONE
) {
    val flight: List<JetPoint> = java.util.List.copyOf(flight)
    init {
        require(s.isFinite() && s >= 0.0 && origin.finite() && velocity.finite() && fluxQ.isFinite() && fluxQ >= 0.0)
        if (target != null) {
            val from = edge.space
            val to = target.space
            require(from == to || (from is FlowSpaceKey.World && to is FlowSpaceKey.World &&
                from.epoch == to.epoch && from.dimension == to.dimension))
        }
        for (i in 1 until this.flight.size) {
            require(this.flight[i].time > this.flight[i - 1].time && this.flight[i].distance >= this.flight[i - 1].distance)
        }
    }
}

/** One published revision. Empty wetSpans is confirmed dry; a missing field is unknown. */
class SlideSurfaceField(
    val edge: SlideEdgeKey, val length: Double, val generation: Long, wetSpans: List<WetSpan>,
    val geometryRev: Long = 0L, val sourceRev: Long = 0L,
    junctions: List<JunctionRing> = emptyList(), exits: List<JetExitInfo> = emptyList()
) {
    val wetSpans: List<WetSpan> = java.util.List.copyOf(wetSpans)
    val junctions: List<JunctionRing> = java.util.List.copyOf(junctions)
    val exits: List<JetExitInfo> = java.util.List.copyOf(exits)
    val primaryDirection get() = edge.primaryDirection

    init {
        require(length.isFinite() && length > 0.0)
        this.wetSpans.forEachIndexed { i, span ->
            require(span.s1 <= length && (i == 0 || this.wetSpans[i - 1].s1 <= span.s0))
        }
        require(this.junctions.all { it.space == edge.space && it.geometryRev == geometryRev &&
            (it.anchor == edge.primaryStart || it.anchor == edge.primaryEnd) })
        require(this.exits.all { it.edge == edge && it.edge.primaryDirection == primaryDirection && it.s <= length })
    }

    fun sample(s: Double): WetSpan? {
        if (s !in 0.0..length) return null
        var lo = 0
        var hi = wetSpans.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (wetSpans[mid].s0 <= s) lo = mid + 1 else hi = mid
        }
        return wetSpans.getOrNull(lo - 1)?.takeIf { it.arc.contains(s, includeEnd = s == length) }
    }

    fun signedSpeedAt(s: Double): Double? = sample(s)?.signedSpeedAt(s)
}
