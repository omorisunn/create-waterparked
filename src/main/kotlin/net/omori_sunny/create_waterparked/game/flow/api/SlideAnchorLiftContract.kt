package net.omori_sunny.create_waterparked.game.flow.api

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.phys.Vec3
import kotlin.math.sqrt

/** Shared by placement, saved anchor edits, handles, support picking and both renderers.
 * All offsets are in blocks along the mounting normal, never absolute world Y. */
object SlideAnchorLiftContract {
    const val GEOMETRY_VERSION = 2
    const val DEFAULT_RAW_LIFT = 0.5
    const val MIN_RAW_LIFT = 0.25
    const val HANDLE_OFFSET = 1.4
    const val BASE_INSET = 0.25
    const val SEAT_FROM_BASE = 0.75
    const val WALL_INSET = 0.1
    const val MIN_RADIUS = 0.001
    const val GAP = 0.1
    const val BRACKET_GAP = 0.005
    const val BRACKET_THICKNESS = 0.15
    // A full half-block puts the end cap flush with the outer face of
    // an infilled wall on axis-aligned slides. Leave the wall in front.
    const val BRACKET_LENGTH = 0.5 - BRACKET_GAP
    const val BEAM_SIZE = 0.4
    const val CHORD_ERROR = 1.0 / 1024.0

    @JvmStatic fun base(pos: BlockPos, facing: Direction): Vec3 = Vec3.atCenterOf(pos).relative(facing, -BASE_INSET)
    @JvmStatic fun supportFoot(pos: BlockPos, facing: Direction): Vec3 = base(pos, facing).relative(facing, SEAT_FROM_BASE)

    @JvmStatic @JvmOverloads fun innerRadius(radius: Double, multiplier: Double = 1.0): Double =
        outerRadius(radius, 0.0, multiplier)

    @JvmStatic @JvmOverloads fun outerRadius(radius: Double, wall: Double, multiplier: Double = 1.0): Double {
        require(radius > 0.0 && wall >= 0.0 && multiplier > 0.0)
        return (maxOf(MIN_RADIUS, radius + wall - WALL_INSET) * multiplier).also { require(it.isFinite()) }
    }

    /** A circular ring only. For a shaped or open section E supplies the actual projected envelope. */
    @JvmStatic fun projectedRadius(outerRadius: Double, tangentDotFacing: Double): Double {
        require(outerRadius.isFinite() && outerRadius >= 0.0 && tangentDotFacing.isFinite())
        return outerRadius * sqrt(maxOf(0.0, 1.0 - tangentDotFacing * tangentDotFacing))
    }

    @JvmStatic @JvmOverloads fun safeLift(projectedEnvelope: Double, error: Double = 0.0): Double {
        require(projectedEnvelope >= 0.0 && error >= 0.0)
        return (SEAT_FROM_BASE + GAP + projectedEnvelope + BRACKET_GAP + BRACKET_THICKNESS + error)
            .also { require(it.isFinite()) }
    }

    /** The old envelope defines the default height, not a lower bound on edits. */
    @JvmStatic fun effectiveLift(radius: Double, rawLift: Double, safeLift: Double): Double {
        require(radius > 0.0 && rawLift.isFinite() && safeLift >= 0.0)
        return (maxOf(radius + DEFAULT_RAW_LIFT, safeLift) + (rawLift - DEFAULT_RAW_LIFT))
            .also { require(it.isFinite()) }
    }

    @JvmStatic fun resolvedCenter(pos: BlockPos, facing: Direction, effectiveLift: Double): Vec3 {
        require(effectiveLift.isFinite() && effectiveLift >= 0.0)
        return base(pos, facing).relative(facing, effectiveLift)
    }

    /** In v1 raw lifts below 0.5 still placed the mouth at the default height. Normalize once,
     * before the parent BE reads its field; calling setLiftBlocks while loading would send updates. */
    internal fun tagForRead(tag: CompoundTag): CompoundTag {
        if (tag.getInt("SlideGeometryVersion") != 1 || !tag.contains("Lift", 5)) return tag
        val raw = tag.getFloat("Lift")
        if (!raw.isFinite() || raw >= DEFAULT_RAW_LIFT) return tag
        return tag.copy().apply { putFloat("Lift", DEFAULT_RAW_LIFT.toFloat()) }
    }

    @JvmStatic fun dragLift(center: Vec3, normal: Vec3, target: Vec3, raw: Float, max: Float): Float? {
        val value = raw + target.subtract(center).dot(normal) - HANDLE_OFFSET
        if (!value.isFinite() || !max.isFinite() || max < MIN_RAW_LIFT) return null
        return value.coerceIn(MIN_RAW_LIFT, max.toDouble()).toFloat()
    }

    @JvmStatic fun handleTarget(center: Vec3, normal: Vec3, target: Vec3, raw: Float, stored: Float): Vec3? {
        val delta = HANDLE_OFFSET + (stored - raw) - target.subtract(center).dot(normal)
        return target.add(normal.scale(delta)).takeIf { it.lengthSqr().isFinite() }
    }
}
