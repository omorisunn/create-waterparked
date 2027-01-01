package net.omori_sunny.create_waterparked.content.pool

import net.createmod.catnip.math.VoxelShaper
import net.minecraft.core.Direction
import net.minecraft.util.StringRepresentable
import net.minecraft.world.level.block.Block
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/** Left and right are always relative to a builder looking uphill. */
internal enum class SkylightProfile : StringRepresentable {
    SINGLE, JOIN_LEFT, JOIN_RIGHT, THROUGH, HIP_LEFT, HIP_RIGHT, VALLEY_LEFT, VALLEY_RIGHT;

    override fun getSerializedName() = name.lowercase()

    fun reflected() = when (this) {
        JOIN_LEFT -> JOIN_RIGHT
        JOIN_RIGHT -> JOIN_LEFT
        HIP_LEFT -> HIP_RIGHT
        HIP_RIGHT -> HIP_LEFT
        VALLEY_LEFT -> VALLEY_RIGHT
        VALLEY_RIGHT -> VALLEY_LEFT
        else -> this
    }

    companion object {
        /**
         * Only the headings of direct neighbors matter. A long course takes priority over a
         * crossing one. At its end, a perpendicular neighbor can supply the other half of a corner.
         */
        fun resolve(uphill: Direction, left: Direction?, right: Direction?, high: Direction?, low: Direction?): SkylightProfile {
            val toLeft = uphill.counterClockWise
            val toRight = uphill.clockWise
            return when {
                left == uphill && right == uphill -> THROUGH
                left == uphill -> when {
                    high == toLeft -> HIP_LEFT
                    low == toRight -> VALLEY_RIGHT
                    else -> JOIN_LEFT
                }
                right == uphill -> when {
                    high == toRight -> HIP_RIGHT
                    low == toLeft -> VALLEY_LEFT
                    else -> JOIN_RIGHT
                }
                else -> SINGLE
            }
        }
    }
}

/** Eight two-pixel steps approximate each 45° pane. The hollow underside remains usable. */
internal object SkylightGeometry {
    private fun pane(profile: SkylightProfile): VoxelShaper {
        val mirror = profile == SkylightProfile.HIP_LEFT || profile == SkylightProfile.VALLEY_LEFT
        val strips = mutableListOf<VoxelShape>()
        fun add(x: Int, z: Int, endX: Int, endZ: Int, height: Int) {
            if (x == endX || z == endZ) return
            strips += Block.box(
                (if (mirror) 16 - endX else x).toDouble(), (height - 1).coerceAtLeast(0).toDouble(), z.toDouble(),
                (if (mirror) 16 - x else endX).toDouble(), (height + 3).coerceAtMost(16).toDouble(), endZ.toDouble()
            )
        }
        for (h in 0..14 step 2) {
            val z = 14 - h
            when (profile) {
                SkylightProfile.HIP_LEFT, SkylightProfile.HIP_RIGHT -> {
                    // Convex corner, height is min(x, 16 - z).
                    add(h, z, 16, z + 2, h)
                    add(h, 0, h + 2, z, h)
                }
                SkylightProfile.VALLEY_LEFT, SkylightProfile.VALLEY_RIGHT -> {
                    // Concave corner, height is max(x, 16 - z).
                    add(0, z, h + 2, z + 2, h)
                    add(h, z + 2, h + 2, 16, h)
                }
                else -> add(0, z, 16, z + 2, h)
            }
        }
        return VoxelShaper.forHorizontal(Shapes.or(Shapes.empty(), *strips.toTypedArray()), Direction.NORTH)
    }

    private val straight = pane(SkylightProfile.SINGLE)
    private val corners = listOf(SkylightProfile.HIP_LEFT, SkylightProfile.HIP_RIGHT,
        SkylightProfile.VALLEY_LEFT, SkylightProfile.VALLEY_RIGHT).associateWith(::pane)

    fun get(profile: SkylightProfile, uphill: Direction) = (corners[profile] ?: straight).get(uphill)
}
